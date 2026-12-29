package me.moltea.newhorizon.mixin;

import me.moltea.unbound.mc.render.LightLook;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.world.level.dimension.DimensionType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 统一火星/月球/金星平滑光照：强制 LightLook.brightness 走原版曲线
 * {@code Mth.lerp(dimension.ambientLight(), f/(4-3f), 1)}，覆盖全部维度与全部亮度级。
 *
 * <p>unbound 自研分支 {@code f/(4-3f)} 丢掉了 ambientLight 底光，导致低亮级直接压黑、
 * 不同方块之间阴影发硬；这里在 HEAD 处直接返回原版值，确保任何方块、任何群系、
 * 任何光照级都拿到与设计一致的平滑过渡。仅改客户端光贴图，不触碰世界数据。
 */
@Mixin(LightLook.class)
public abstract class LightLookBrightnessMixin {

    @Inject(method = "brightness", at = @At("HEAD"), cancellable = true)
    private static void nh$vanillaSmoothBrightness(DimensionType dimension, int level, boolean own,
                                                   CallbackInfoReturnable<Float> cir) {
        cir.setReturnValue(LightTexture.getBrightness(dimension, level));
    }
}
