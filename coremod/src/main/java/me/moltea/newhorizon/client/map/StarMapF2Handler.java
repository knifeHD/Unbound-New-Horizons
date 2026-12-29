package me.moltea.newhorizon.client.map;

import me.moltea.newhorizon.NewHorizonCore;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.lwjgl.glfw.GLFW;

/**
 * 星图界面 F2 截图（2026-12-23 用户要求）：原版 F2 只在无界面时由 Minecraft.handleKeybinds 处理，
 * 打开星图（Screen）后不触发。这里在 NeoForge ScreenEvent.KeyPressed 阶段统一接管：星图界面按 F2
 * 即截取主渲染目标（星图 + HUD 完整画面）并弹原版聊天提示；多人联机客户端本地执行，各玩家各自截图。
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, value = Dist.CLIENT)
public final class StarMapF2Handler {

    private StarMapF2Handler() {
    }

    @SubscribeEvent
    public static void onKeyPressed(ScreenEvent.KeyPressed.Pre event) {
        if (!(event.getScreen() instanceof StarMapScreen)) {
            return;
        }
        if (event.getKeyCode() != GLFW.GLFW_KEY_F2) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        Screenshot.grab(mc.gameDirectory, mc.getMainRenderTarget(),
                msg -> mc.execute(() -> {
                    if (mc.gui != null) {
                        mc.gui.getChat().addMessage(msg);
                    }
                }));
        NewHorizonCore.LOG.info("[StarMap] F2 截图已触发");
    }
}
