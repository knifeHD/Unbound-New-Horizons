package me.moltea.newhorizon.mixin;

import com.mojang.blaze3d.platform.InputConstants;

import me.moltea.newhorizon.client.LunarSeatClient;
import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 驾驶/乘坐火箭时屏蔽其它模组经 {@link KeyMapping} 抢占键位。
 *
 * <p>原版 {@code handleKeybinds} 已被 {@link MinecraftInputMixin} 取消，但按键事件仍会往
 * {@code KeyMapping} 的按下状态/点击队列里写值，其它模组（如 Xaero 小地图的 M 键全屏地图）
 * 在自己 tick 轮询 {@code consumeClick()} / {@code isDown()} 时照样能触发。这里在乘坐火箭期间
 * 直接阻断 {@code set / click / consumeClick}；飞行键位由 {@link LunarSeatClient} 走 GLFW 裸轮询，
 * 不依赖 {@code KeyMapping}，不受影响。</p>
 */
@Mixin(KeyMapping.class)
public abstract class KeyMappingGuardMixin {

    @Inject(method = "set", at = @At("HEAD"), cancellable = true)
    private static void nh$blockSet(InputConstants.Key key, boolean down, CallbackInfo ci) {
        if (LunarSeatClient.ridingLunar() && !me.moltea.newhorizon.client.VoidEvaClient.isEva()) {
            ci.cancel();
        }
    }

    @Inject(method = "click", at = @At("HEAD"), cancellable = true)
    private static void nh$blockClick(InputConstants.Key key, CallbackInfo ci) {
        if (LunarSeatClient.ridingLunar() && !me.moltea.newhorizon.client.VoidEvaClient.isEva()) {
            ci.cancel();
        }
    }

    @Inject(method = "consumeClick", at = @At("HEAD"), cancellable = true)
    private void nh$blockConsumeClick(CallbackInfoReturnable<Boolean> cir) {
        if (LunarSeatClient.ridingLunar() && !me.moltea.newhorizon.client.VoidEvaClient.isEva()) {
            cir.setReturnValue(false);
        }
    }
}
