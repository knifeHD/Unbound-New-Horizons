package me.moltea.newhorizon.client.fx;

import java.util.function.BooleanSupplier;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;

/**
 * 太空飞行无缝转场专用的维度切换加载屏（由 {@link NHTransitionScreens} 注册到 NeoForge 维度转场屏管理器）。
 * <p>
 * 整体替换原版 {@code ReceivingLevelScreen}（泥土/模糊背景 + 「正在加载地形」文字），但<b>自身完全透明</b>：
 * 不画文字、不画泥土、不画模糊、不画纯色遮罩。切维度期间的实际画面由 {@link DissolveOverlay} 在顶层
 * 用实时太空场景（{@link VoidSceneRenderer#renderBridge}）持续叠加，进入/退出虚空都不中断、不黑屏、不冻结。
 * 本屏只负责挡住原版加载界面，并等新维度玩家所在区块收到编译完成（父类 {@code tick()}）后自动关闭。
 */
public class NHDimensionTransitionScreen extends ReceivingLevelScreen {

    public NHDimensionTransitionScreen(BooleanSupplier levelReceived, ReceivingLevelScreen.Reason reason) {
        super(levelReceived, reason);
        DissolveOverlay.onTransitionScreenShown(this);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // 透明：不调用 super，什么都不画（画面由 DissolveOverlay 的太空桥层提供）
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        // 透明：屏蔽原版泥土/模糊/全景背景
    }

    @Override
    public void onClose() {
        super.onClose();
        DissolveOverlay.onTransitionScreenRemoved(this);
    }

    @Override
    public void removed() {
        super.removed();
        DissolveOverlay.onTransitionScreenRemoved(this);
    }
}
