package me.moltea.newhorizon.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import me.moltea.newhorizon.client.AtmosphereState;
import me.moltea.newhorizon.client.MarsSkyRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.LevelRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 高空天气/云层衰减：
 * <ul>
 *   <li>云渲染：以主世界真实高度为准 —— 相机 Y 一旦越过原版云层高度（{@code CLOUD_Y}=192）就取消云层绘制，
 *       与下方动态地球/太空天空统一（不再区分「高空」与「太空」两套阈值）；</li>
 *   <li>雨雪：相机高于云层后不再绘制雨雪线。</li>
 * </ul>
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererSkyMixin {

    @Inject(method = "renderClouds", at = @At("HEAD"), cancellable = true)
    private void nh$fadeCloudsAtAltitude(PoseStack poseStack, Matrix4f modelView, Matrix4f projection,
                                         float partialTick, double camX, double camY, double camZ,
                                         CallbackInfo ci) {
        if (AtmosphereState.aboveClouds()) {
            ci.cancel();
        }
        // 2026-12-24：火星天空盒由全屏自定义 shader 接管 → 不叠加原版云层（比照月球/地球自定义天空）
        if (MarsSkyRenderer.isMarsDimension(net.minecraft.client.Minecraft.getInstance())) {
            ci.cancel();
        }
    }

    @Inject(method = "renderSnowAndRain", at = @At("HEAD"), cancellable = true)
    private void nh$stopWeatherAtAltitude(LightTexture lightTexture, float partialTick,
                                          double camX, double camY, double camZ, CallbackInfo ci) {
        if (AtmosphereState.inOverworld() && AtmosphereState.camY() > AtmosphereState.CLOUD_Y) {
            ci.cancel();
        }
        if (MarsSkyRenderer.isMarsDimension(net.minecraft.client.Minecraft.getInstance())) {
            ci.cancel();
        }
    }
}
