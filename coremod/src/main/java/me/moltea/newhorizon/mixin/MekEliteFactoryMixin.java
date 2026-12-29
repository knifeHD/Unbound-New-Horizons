package me.moltea.newhorizon.mixin;

import me.moltea.newhorizon.mek.MekEliteFactoryRule;
import mekanism.common.capabilities.energy.MachineEnergyContainer;
import mekanism.common.content.blocktype.FactoryType;
import mekanism.common.tier.FactoryTier;
import mekanism.common.tile.base.TileEntityMekanism;
import mekanism.common.tile.factory.TileEntityFactory;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(TileEntityFactory.class)
abstract class MekEliteFactorySpeedMixin {

    @Inject(method = "getTicksRequired", at = @At("RETURN"), cancellable = true)
    private void newHorizon$eliteFasterTicks(CallbackInfoReturnable<Integer> cir) {
        if (MekEliteFactoryRule.isTarget((TileEntityFactory<?>) (Object) this)) {
            int base = cir.getReturnValue();
            cir.setReturnValue(Math.max(1,
                    (int) Math.round(base * MekEliteFactoryRule.TIME_MULTIPLIER)));
        }
    }

    @Inject(method = "getScaledProgress", at = @At("RETURN"), cancellable = true)
    private void newHorizon$eliteFasterProgress(int i, int process, CallbackInfoReturnable<Double> cir) {
        if (MekEliteFactoryRule.isTarget((TileEntityFactory<?>) (Object) this)) {
            cir.setReturnValue(cir.getReturnValue() / MekEliteFactoryRule.TIME_MULTIPLIER);
        }
    }
}

@Mixin(MachineEnergyContainer.class)
abstract class MekEliteFactoryEnergyMixin {

    @Shadow
    @Final
    protected TileEntityMekanism tile;

    @Inject(method = "getEnergyPerTick", at = @At("RETURN"), cancellable = true)
    private void newHorizon$eliteMorePower(CallbackInfoReturnable<Long> cir) {
        if (this.tile instanceof TileEntityFactory<?> factory
                && MekEliteFactoryRule.isTarget(factory)) {
            cir.setReturnValue(Math.round(cir.getReturnValue() * MekEliteFactoryRule.ENERGY_MULTIPLIER));
        }
    }
}
