package me.moltea.newhorizon.mixin;

import me.moltea.newhorizon.client.fx.VoidRocketView;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 虚空飞行自由镜头 · 鼠标输入接管。
 *
 * <p>正常游玩时鼠标移动经 {@code MouseHandler.turnPlayer} 旋转玩家视角；进入虚空表现层后
 * 玩家本体冻结、视角由三渲二场景接管，这里在 {@code turnPlayer} 开头截获累计的鼠标增量
 * （{@code accumulatedDX/DY}）转发给 {@link VoidRocketView} 做镜头环绕，并取消原版转头，
 * 避免玩家视角与镜头互相干扰。打开界面（星图/聊天/暂停）时原版不会走到 turnPlayer 分支，
 * 界面内的鼠标操作不受影响。</p>
 */
@Mixin(MouseHandler.class)
public abstract class MouseHandlerMixin {

    @Shadow
    private double accumulatedDX;

    @Shadow
    private double accumulatedDY;

    @Inject(method = "turnPlayer", at = @At("HEAD"), cancellable = true)
    private void nh$voidFreeLook(double turnAmount, CallbackInfo ci) {
        if (VoidRocketView.isActive()) {
            double dx = this.accumulatedDX;
            double dy = this.accumulatedDY;
            if (dx != 0.0 || dy != 0.0) {
                VoidRocketView.onMouseDelta(dx, dy);
            }
            ci.cancel();
        }
    }
}
