package me.moltea.newhorizon.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import me.moltea.newhorizon.rocket.FuelTypeAccess;
import me.moltea.newhorizon.rocket.HydroloxGantryAccess;
import me.moltea.newhorizon.rocket.RocketFuel;
import me.moltea.unbound.block.rocket.RocketBlockEntity;
import me.moltea.unbound.machine.air.AirDeviceBlockEntity;
import me.moltea.unbound.machine.fuel.GantryBlockEntity;
import me.moltea.unbound.mc.data.DataIn;
import me.moltea.unbound.mc.data.DataOut;
import me.moltea.unbound.registry.ModSounds;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;

/**
 * UNBOUND MK1~MK4 加注塔（Gantry）兼容氢氧燃料（2026-12-23 重做，符合加注塔统一流程）：
 * <ul>
 *   <li>氢氧燃料和煤油等一样，先由玩家用管道/直接右键<b>存入加注塔自身的储罐</b>
 *       （复用塔本体 tank / oxygen 储罐，占用容量与界面显示一致，不再另开隐藏侧罐）；</li>
 *   <li>塔内只有「氢氧模式」标志 {@code nhHydroloxMode}；真正泵入火箭仍由塔的 work 逐罐泵送
 *       （1000 mB → +1 罐，按泵速带节拍与加注音效），写入火箭燃料种类 HYDROLOX；</li>
 *   <li>塔内已有煤油时拒绝氢氧（不可混装）；火箭内已是煤油时也不混加；</li>
 *   <li>空罐后自动退回原版逻辑；旧存档的 nhHydrolox 侧罐数值自动并回本体储罐。</li>
 * </ul>
 * 外部流体能力由 {@code UnboundFluidPortHydroloxMixin} 接到 NeoForge 端口（MK 塔的 Port）。
 */
@Mixin(GantryBlockEntity.class)
public abstract class GantryHydroloxMixin implements HydroloxGantryAccess {

    @Shadow private BlockPos rocketPos;
    @Shadow private int search;

    @Shadow private BlockPos find(ServerLevel level) {
        throw new AbstractMethodError();
    }

    @Shadow private RocketBlockEntity rocket(Level level) {
        throw new AbstractMethodError();
    }

    @Shadow private boolean charges() {
        throw new AbstractMethodError();
    }

    @Unique private boolean nhHydroloxMode;
    @Unique private int nhHydroloxPause;

    @Unique private AirDeviceBlockEntity nhTank() {
        return (AirDeviceBlockEntity) (Object) this;
    }

    @Override
    public boolean nhHydroloxMode() {
        return this.nhHydroloxMode && !this.charges();
    }

    @Override
    public int nhHydroloxAmount() {
        return this.nhHydroloxMode && !this.charges() ? Math.max(0, Math.min(nhTank().oxygen(), nhTank().tank())) : 0;
    }

    @Override
    public int nhHydroloxCapacity() {
        if (this.charges()) {
            return 0;
        }
        try {
            return Math.max(0, nhTank().tank());
        } catch (Throwable t) {
            return 4000;
        }
    }

    @Override
    public boolean nhCanAcceptHydrolox() {
        if (this.charges()) {
            return false;
        }
        int cur = nhTank().oxygen();
        int cap = nhHydroloxCapacity();
        // 塔本体储罐里已有煤油（未处于氢氧模式）时拒绝氢氧，防止混装
        return cur < cap && (this.nhHydroloxMode || cur <= 0);
    }

    @Override
    public int nhFillHydrolox(int amount, boolean execute) {
        if (amount <= 0 || !this.nhCanAcceptHydrolox()) {
            return 0;
        }
        int cur = nhTank().oxygen();
        int cap = nhHydroloxCapacity();
        int room = Math.max(0, cap - cur);
        int take = Math.min(amount, room);
        if (take <= 0) {
            return 0;
        }
        if (execute) {
            nhTank().setHeld(cur + take);
            this.nhHydroloxMode = true;
            ((net.minecraft.world.level.block.entity.BlockEntity) (Object) this).setChanged();
        }
        return take;
    }

    /**
     * 氢氧模式下的泵送：与原生 work 相同的流程（搜火箭 → 对准燃料种类/防混装 → 每 1000 mB 泵 1 罐，
     * 带泵速节拍与 refuel 音效）。储罐就是塔本体储罐（oxygen）；空罐后自动回到原版煤油逻辑。
     */
    @Inject(method = "work", at = @At("HEAD"), cancellable = true)
    private void nh$workHydrolox(ServerLevel level, CallbackInfoReturnable<Boolean> cir) {
        if (this.charges() || !this.nhHydroloxMode) {
            return;
        }
        if (nhTank().oxygen() <= 0) {
            this.nhHydroloxMode = false;
            return; // 空罐：交回原版煤油逻辑
        }
        if (--this.search <= 0) {
            this.search = 40;
            BlockPos found = this.find(level);
            if (found == null ? this.rocketPos != null : !found.equals(this.rocketPos)) {
                this.rocketPos = found;
                ((net.minecraft.world.level.block.entity.BlockEntity) (Object) this).setChanged();
            }
        }
        RocketBlockEntity rb = this.rocket(level);
        if (rb == null) {
            cir.setReturnValue(false);
            cir.cancel();
            return;
        }
        if (rb.fuelFull()) {
            cir.setReturnValue(false);
            cir.cancel();
            return;
        }
        int rtype = ((Object) rb) instanceof FuelTypeAccess fa ? fa.nhFuelType() : RocketFuel.KEROSENE;
        if (rb.fuel() > 0 && rtype != RocketFuel.HYDROLOX) {
            cir.setReturnValue(false); // 火箭里是煤油，不混加
            cir.cancel();
            return;
        }
        if (this.nhHydroloxPause > 0) {
            this.nhHydroloxPause--;
            cir.setReturnValue(!rb.fuelFull() && nhTank().oxygen() >= 1000);
            cir.cancel();
            return;
        }
        if (nhTank().oxygen() >= 1000) {
            if (((Object) rb) instanceof FuelTypeAccess fa) {
                fa.nhSetFuelType(RocketFuel.HYDROLOX);
            }
            nhTank().setHeld(nhTank().oxygen() - 1000);
            rb.setFuel(rb.fuel() + 1);
            float pitch = 0.8F + 0.4F * (float) rb.fuel() / (float) Math.max(1, rb.tank());
            level.playSound(null, rb.getBlockPos(), ModSounds.of("act.rocket.refuel"),
                    SoundSource.BLOCKS, 0.6F, pitch);
            this.nhHydroloxPause = 4;
            if (nhTank().oxygen() <= 0) {
                this.nhHydroloxMode = false;
            }
            ((net.minecraft.world.level.block.entity.BlockEntity) (Object) this).setChanged();
        }
        cir.setReturnValue(!rb.fuelFull() && nhTank().oxygen() >= 1000);
        cir.cancel();
    }

    @Inject(method = "saveData", at = @At("TAIL"))
    private void nh$saveHydrolox(DataOut out, CallbackInfo ci) {
        out.putBoolean("nhHydroloxMode", this.nhHydroloxMode);
    }

    @Inject(method = "loadData", at = @At("TAIL"))
    private void nh$loadHydrolox(DataIn in, CallbackInfo ci) {
        this.nhHydroloxMode = in.getBooleanOr("nhHydroloxMode", false);
        // 旧版本隐藏侧罐数值迁移回塔本体储罐
        int legacy = Math.max(0, in.getIntOr("nhHydrolox", 0));
        if (legacy > 0 && nhTank().oxygen() <= 0) {
            nhTank().setHeld(Math.min(nhHydroloxCapacity(), legacy));
            this.nhHydroloxMode = true;
        }
        if (nhTank().oxygen() <= 0) {
            this.nhHydroloxMode = false;
        }
    }
}
