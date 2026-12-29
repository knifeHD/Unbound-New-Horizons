package me.moltea.newhorizon.mixin;

import liedge.ltxindustries.blockentity.template.ProductionMachineBlockEntity;
import me.moltea.newhorizon.ltx.LTXCircuitHolder;
import me.moltea.newhorizon.ltx.LTXCircuitReactable;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 给 LTX 机器的公共基类 {@link ProductionMachineBlockEntity} 加上「编程电路」字段与存档读写。
 * 只有 AssemblerBlockEntity / AutoFabricatorBlockEntity 会使用它（见 LTXCircuitMenuSupport）。
 *
 * <p>2026-12-20：编号算法改为“抢料冲突”模型后，旧存档里按旧方案存的编号（如 14）含义已变，
 * 因此写入 {@link #nh$VER_KEY} 版本键；缺版本键或版本不符的旧值一律按 0（不限）处理。</p>
 */
@Mixin(value = ProductionMachineBlockEntity.class, remap = false)
public abstract class LTXProductionMachineMixin implements LTXCircuitHolder {

    @Unique
    private static final String nh$VER_KEY = "programmed_circuit_ver";
    @Unique
    private static final int nh$VER = 2;

    @Unique
    private int nh$circuit = 0;

    @Unique
    private int nh$circuitVer = 0;

    @Override
    public int nh$getCircuit() {
        return this.nh$circuit;
    }

    @Override
    public void nh$setCircuit(int value) {
        int v = Mth.clamp(value, 0, LTXCircuitHolder.MAX);
        if (v == nh$getCircuit()) {
            return;
        }
        this.nh$circuit = v;
        this.nh$circuitVer = nh$VER;
        Level level = ((BlockEntity) (Object) this).getLevel();
        if (level != null && level.isClientSide) {
            return; // 客户端只接收 watcher 同步，不触发重查/标记改动
        }
        ((BlockEntity) (Object) this).setChanged();
        if (this instanceof LTXCircuitReactable reactable) {
            reactable.nh$onCircuitChanged();
        }
    }

    @Inject(method = "loadAdditional", at = @At("TAIL"))
    private void nh$loadCircuit(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo ci) {
        this.nh$circuitVer = nh$VER;
        this.nh$circuit = Mth.clamp(tag.getInt(LTXCircuitHolder.NBT_KEY), 0, LTXCircuitHolder.MAX);
    }

    @Inject(method = "saveAdditional", at = @At("TAIL"))
    private void nh$saveCircuit(CompoundTag tag, HolderLookup.Provider registries, CallbackInfo ci) {
        tag.putInt(nh$VER_KEY, nh$VER);
        if (this.nh$circuit > 0) {
            tag.putInt(LTXCircuitHolder.NBT_KEY, this.nh$circuit);
        } else {
            tag.remove(LTXCircuitHolder.NBT_KEY);
        }
    }
}
