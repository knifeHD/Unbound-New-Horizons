package me.moltea.newhorizon.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import me.moltea.newhorizon.rocket.FuelTypeAccess;
import me.moltea.newhorizon.rocket.RocketFuel;
import me.moltea.unbound.block.rocket.RocketBlockEntity;
import me.moltea.unbound.mc.data.DataIn;
import me.moltea.unbound.mc.data.DataOut;

/** 实体化前火箭核心方块记录「燃料种类」（0 煤油 / 1 氢氧燃料），随方块实体存档读写。 */
@Mixin(RocketBlockEntity.class)
public abstract class RocketBlockFuelTypeMixin implements FuelTypeAccess {

    @Unique
    private int nhFuelType = RocketFuel.KEROSENE;

    @Override
    public int nhFuelType() {
        return this.nhFuelType;
    }

    @Override
    public void nhSetFuelType(int type) {
        this.nhFuelType = RocketFuel.clampType(type);
    }

    @Inject(method = "saveData", at = @At("TAIL"))
    private void nh$saveFuelType(DataOut out, CallbackInfo ci) {
        out.putInt("nhFuelType", this.nhFuelType);
    }

    @Inject(method = "loadData", at = @At("TAIL"))
    private void nh$loadFuelType(DataIn in, CallbackInfo ci) {
        this.nhFuelType = RocketFuel.clampType(in.getIntOr("nhFuelType", 0));
    }
}
