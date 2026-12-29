package me.moltea.newhorizon.mixin;

import com.mojang.blaze3d.pipeline.RenderTarget;
import java.util.List;
import me.moltea.newhorizon.client.RealityFilterToggle;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * ESC 按钮关掉全局「现实」滤镜时，同时拦住请求与执行两处入口。
 *
 * <p>{@code request} 被取消 → 后处理管线列表里不会出现 {@code unbound:reality}，
 * 6 个离屏 pass 全部跳过；{@code apply} 也拦一道，防止管线被缓存时漏网。
 */
@Mixin(targets = "me.moltea.unbound.client.space.RealityFilter")
public abstract class RealityFilterToggleMixin {

    @Inject(method = "request", at = @At("HEAD"), cancellable = true)
    private static void nh$skipRealityRequest(List<ResourceLocation> out, CallbackInfo ci) {
        if (!RealityFilterToggle.enabled()) {
            ci.cancel();
        }
    }

    @Inject(method = "apply", at = @At("HEAD"), cancellable = true)
    private static void nh$skipRealityApply(List<ResourceLocation> ids, RenderTarget main, CallbackInfo ci) {
        if (!RealityFilterToggle.enabled()) {
            ci.cancel();
        }
    }
}
