package me.moltea.newhorizon.mixin;

import me.moltea.newhorizon.client.AtmosphereState;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 主世界日出/日落霞光：随高度升高大气变薄，霞光透明度逐渐归零（进入太空后不再有大气散射），
 * 其余天体（太阳/月亮/星空）的几何与运动完全沿用原版。
 */
@Mixin(DimensionSpecialEffects.class)
public abstract class DimensionSpecialEffectsSunriseMixin {

    @Inject(method = "getSunriseColor", at = @At("RETURN"), cancellable = true)
    private void nh$altitudeSunrise(float partialTick, float sunAngle, CallbackInfoReturnable<float[]> cir) {
        float f = AtmosphereState.spaceFactor();
        if (f <= 0.0001F) {
            return;
        }
        float[] col = cir.getReturnValue();
        if (col == null) {
            return;
        }
        float[] copy = col.clone();
        copy[3] *= (1.0F - f);
        if (copy[3] <= 0.02F) {
            cir.setReturnValue(null);
        } else {
            cir.setReturnValue(copy);
        }
    }
}
