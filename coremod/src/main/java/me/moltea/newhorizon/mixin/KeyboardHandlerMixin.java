package me.moltea.newhorizon.mixin;

import org.lwjgl.glfw.GLFW;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import me.moltea.newhorizon.client.LunarSeatClient;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.Minecraft;

/**
 * 驾驶/乘坐火箭时，在原始键盘事件层拦截按键：无打开界面时只放行 ESC，其余按键
 * （含 KeyMapping 写入与 NeoForge {@code InputEvent.Key} 裸事件）全部不再下发，
 * 其它模组（YSM 动画轮盘 Z 键、FTB 地图 M、精致背包 C 等）在飞行中不会触发。
 *
 * <p>飞行键位由 {@link LunarSeatClient} 走 GLFW 裸轮询（{@code InputConstants.isKeyDown}），
 * 不经过 keyPress，不受本拦截影响；打开星图等界面（{@code mc.screen != null}）时放行，
 * 保证界面内按键/关闭操作正常。</p>
 */
@Mixin(KeyboardHandler.class)
public abstract class KeyboardHandlerMixin {

    @Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
    private void nh$blockRawKeysWhilePiloting(long window, int key, int scanCode, int action, int modifiers,
            CallbackInfo ci) {
        Minecraft mc = Minecraft.getInstance();
        // 飞行中也开放原版 F2 截图与 F11 全屏（方便反馈 bug）；这里显式执行，不依赖被屏蔽的 KeyMapping
        if (key == GLFW.GLFW_KEY_F2) {
            // 星图界面：放行到 Screen.keyPressed，由 StarMapF2Handler（ScreenEvent.KeyPressed.Pre）截取完整星图画面
            if (mc.screen instanceof me.moltea.newhorizon.client.map.StarMapScreen) {
                return;
            }
            // 2026-12-26 修：原实现无条件 cancel F2，导致「任何 GUI/JEI 打开时都截不了图」。
            // 凡是有界面打开（含 JEI、背包、机器 GUI、暂停菜单），或根本不在驾驶状态 → 直接放行给原版
            // （原版 keyPress 里的 keyScreenshot 分支不依赖界面状态，任何 Screen 下都能截图）。
            if (mc.screen != null || !LunarSeatClient.ridingLunar() || me.moltea.newhorizon.client.VoidEvaClient.isEva()) {
                return;
            }
            if (action == GLFW.GLFW_PRESS && mc.player != null) {
                net.minecraft.client.Screenshot.grab(mc.gameDirectory, mc.getMainRenderTarget(),
                        component -> mc.execute(() -> {
                            if (mc.player != null) {
                                mc.player.displayClientMessage(component, false);
                            }
                        }));
            }
            ci.cancel();
            return;
        }
        if (key == GLFW.GLFW_KEY_F11) {
            if (action == GLFW.GLFW_PRESS) {
                mc.getWindow().toggleFullScreen();
            }
            ci.cancel();
            return;
        }
        if (key == GLFW.GLFW_KEY_ESCAPE || !LunarSeatClient.ridingLunar()
                || me.moltea.newhorizon.client.VoidEvaClient.isEva()) {
            return;
        }
        if (mc.screen == null) {
            ci.cancel();
        }
    }
}
