package me.moltea.newhorizon.mixin;

import me.moltea.newhorizon.client.AtmosphereState;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 主世界高空天空渐变（不改变原版天体运动与尺寸，只改颜色/可见度权重）：
 * <ul>
 *   <li>{@code getSkyColor}：随高度把天穹颜色从原版天色渐变到深蓝紫→近黑太空色；</li>
 *   <li>{@code getStarBrightness}：高空白天也让星空渐显（原版逻辑保留、取较大值）；</li>
 *   <li>{@code getCloudColor}：云色随大气稀薄渐隐到深空色（配合高空取消云渲染）；</li>
 * </ul>
 */
@Mixin(ClientLevel.class)
public abstract class ClientLevelSkyMixin {

    @Inject(method = "getSkyColor", at = @At("RETURN"), cancellable = true)
    private void nh$altitudeSkyColor(Vec3 cameraPos, float partialTick, CallbackInfoReturnable<Vec3> cir) {
        ClientLevel self = (ClientLevel) (Object) this;
        if (!Level.OVERWORLD.equals(self.dimension())) {
            return;
        }
        float f = AtmosphereState.spaceFactor();
        if (f <= 0.0001F) {
            return;
        }
        Vec3 c = cir.getReturnValue();
        // 深空残余色：极暗的蓝黑（保留一丝高层大气/星光底色）
        double sr = 0.006;
        double sg = 0.009;
        double sb = 0.020;
        cir.setReturnValue(new Vec3(
                Mth.lerp((double) f, c.x, sr),
                Mth.lerp((double) f, c.y, sg),
                Mth.lerp((double) f, c.z, sb)));
    }

    @Inject(method = "getStarBrightness", at = @At("RETURN"), cancellable = true)
    private void nh$altitudeStarBrightness(float partialTick, CallbackInfoReturnable<Float> cir) {
        ClientLevel self = (ClientLevel) (Object) this;
        if (!Level.OVERWORLD.equals(self.dimension())) {
            return;
        }
        float f = AtmosphereState.spaceFactor();
        if (f <= 0.0001F) {
            return;
        }
        float orig = cir.getReturnValueF();
        // 原版白天为 0，高空按高度给星空加亮度（夜晚在原版基础上略增），保底取较大值
        float boost = f * (0.62F + 0.38F * Mth.clamp(orig * 1.6F, 0.0F, 1.0F));
        cir.setReturnValue(Mth.clamp(Math.max(orig, boost), 0.0F, 1.0F));
    }

    @Inject(method = "getCloudColor", at = @At("RETURN"), cancellable = true)
    private void nh$altitudeCloudColor(float partialTick, CallbackInfoReturnable<Vec3> cir) {
        ClientLevel self = (ClientLevel) (Object) this;
        if (!Level.OVERWORLD.equals(self.dimension())) {
            return;
        }
        float k = AtmosphereState.cloudFade();
        if (k <= 0.0001F) {
            return;
        }
        Vec3 c = cir.getReturnValue();
        cir.setReturnValue(new Vec3(
                Mth.lerp((double) k, c.x, 0.010),
                Mth.lerp((double) k, c.y, 0.013),
                Mth.lerp((double) k, c.z, 0.022)));
    }
}
