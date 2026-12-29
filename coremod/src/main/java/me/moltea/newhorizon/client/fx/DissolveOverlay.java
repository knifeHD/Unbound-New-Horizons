package me.moltea.newhorizon.client.fx;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.client.VoidClient;
import me.moltea.newhorizon.network.DissolveAckPayload;
import me.moltea.newhorizon.rocket.VoidDimension;
import net.minecraft.Util;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 太空飞行无缝转场（2026-12-27 重做：实时太空场景桥）。
 *
 * <p>既不用纯色遮罩（近黑=中间黑屏），也不用冻结帧（观感卡住），而是让<b>真实、持续运动的太空场景</b>
 * （{@link VoidSceneRenderer#renderBridge}）本身充当两个维度之间的过渡画面：</p>
 * <ul>
 *   <li><b>进入虚空</b>（主世界高空入轨 → 虚空）：服务端先发一份航程预览快照再发 OUT；客户端用同一套实时
 *       虚空场景着色器把太空画面在 {@code ~340 ms} 内从透明淡入（0→1）盖在主世界高空画面上——自然叠化；
 *       全遮住后回执，服务端在画面之下切维度；切进虚空后真实 {@code VoidSceneRenderer} 在同一状态上继续画
 *       完全相同的场景（星野闪烁、行星自转、尾焰、姿态全连续），因此揭幕零跳变；转场屏透明不画任何东西。</li>
 *   <li><b>退出虚空</b>（虚空 → 主世界/星球）：旧画面本来就是实时太空场景，不需要额外淡入——回执后服务端
 *       切维度；在新区块加载期间，客户端保留最后一份航程快照作为桥（{@link VoidClient#beginBridge()}），
 *       继续由同一实时着色器渲染太空场景（星图时间继续推进，行星自转/星野/尾焰一直在动，不是静止画面），
 *       完全盖住加载期；转场屏关闭（新区块渲染就绪）后，再把太空场景 alpha 从 1→0 淡出，自然交叉到主世界
 *       高空或星球地表。</li>
 *   <li>转场屏 {@link NHDimensionTransitionScreen}（经 {@link NHTransitionScreens} 以 NeoForge 转场屏管理器
 *       注册）只负责把原版「正在加载地形」界面替掉并等区块就绪后退出，本身全透明。</li>
 * </ul>
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, value = Dist.CLIENT)
public final class DissolveOverlay {

    private DissolveOverlay() {
    }

    private enum Stage {
        /** 空闲。 */
        IDLE,
        /** 收到 OUT：太空场景淡入（进入虚空）或直接准备回执（退出虚空）。 */
        FADE_IN,
        /** 已回执 / 切维度中 / 转场屏等待区块：太空场景保持全屏不透明（或虚空内由真实场景接管）。 */
        HOLD,
        /** 转场屏已关闭：太空场景 alpha 1→0 淡出，交叉揭幕新世界。 */
        REVEAL
    }

    private static Stage stage = Stage.IDLE;
    private static long stageStartMs;
    private static int fadeInDurMs = 340;
    private static int revealDurMs = 420;
    private static int ticksWaited;
    private static Object transitionScreen;
    /** 进入虚空需要淡入太空画面；退出虚空旧画面已是太空画面，无需淡入。 */
    private static boolean needRamp;

    /** 服务端发来 OUT：进入虚空则淡入太空场景，退出虚空直接准备回执。 */
    public static void beginOut(int ticks) {
        Minecraft mc = Minecraft.getInstance();
        boolean inVoid = mc != null && mc.level != null && VoidDimension.isVoid(mc.level) && VoidClient.active();
        stage = Stage.FADE_IN;
        needRamp = !inVoid;
        fadeInDurMs = Mth.clamp(ticks * 50 + 40, 180, 420);
        stageStartMs = Util.getMillis();
        ticksWaited = 0;
        NewHorizonCore.LOG.info("[SpaceFade] OUT：实时太空桥（inVoid={} 淡入={} {}ms）", inVoid, needRamp, fadeInDurMs);
    }

    /** 服务端发来 RELEASE：维度已切换；等转场屏关闭后再按新维度决定交叉揭幕或直接交还真实场景。 */
    public static void release(int ticks) {
        revealDurMs = Mth.clamp(ticks * 50 + 40, 180, 520);
        if (transitionScreen != null) {
            if (stage != Stage.IDLE) {
                stage = Stage.HOLD;
            }
            return;
        }
        if (stage == Stage.FADE_IN || stage == Stage.HOLD) {
            finishOrReveal();
        }
    }

    /** {@link NHDimensionTransitionScreen} 构造时调用：接管全屏（屏本身透明，画面由本类叠加）。 */
    public static void onTransitionScreenShown(Object screen) {
        transitionScreen = screen;
        if (stage != Stage.IDLE) {
            stage = Stage.HOLD;
        }
    }

    /** 转场屏移除（区块就绪/被替换）：切入新世界揭幕。 */
    public static void onTransitionScreenRemoved(Object screen) {
        if (transitionScreen != screen) {
            return;
        }
        transitionScreen = null;
        if (stage == Stage.HOLD || stage == Stage.FADE_IN) {
            finishOrReveal();
        }
    }

    /**
     * 退出虚空时服务端 CLEAR 到达：若正处在无缝转场中，保留最后一份快照作实时太空桥
     * （由 {@link VoidClient#beginBridge()} 标记），等揭幕结束再清。返回 true = 已接管，不要清。
     */
    public static boolean keepVoidForBridge() {
        if (stage == Stage.IDLE) {
            return false;
        }
        VoidClient.beginBridge();
        return true;
    }

    private static void sendAck() {
        PacketDistributor.sendToServer(new DissolveAckPayload());
        stage = Stage.HOLD;
        ticksWaited = 0;
        NewHorizonCore.LOG.info("[SpaceFade] 已回执，服端在太空画面之下切维度");
    }

    private static void finishOrReveal() {
        Minecraft mc = Minecraft.getInstance();
        boolean nowVoid = mc != null && mc.level != null && VoidDimension.isVoid(mc.level) && VoidClient.active();
        if (nowVoid) {
            // 已进入虚空：真实 VoidSceneRenderer 已在画同一场景（同状态、同相机），直接交还，无需淡出
            finish();
            return;
        }
        if (!VoidClient.active()) {
            finish();
            return;
        }
        // 主世界 / 星球：把实时太空场景交叉淡出到新世界
        stageStartMs = Util.getMillis();
        stage = Stage.REVEAL;
        NewHorizonCore.LOG.info("[SpaceFade] 转场屏关闭：太空场景淡出揭幕 {} ms", revealDurMs);
    }

    private static void finish() {
        Minecraft mc = Minecraft.getInstance();
        boolean nowVoid = mc != null && mc.level != null && VoidDimension.isVoid(mc.level) && VoidClient.active();
        stage = Stage.IDLE;
        transitionScreen = null;
        VoidClient.stopBridge();
        if (!nowVoid) {
            // 已离开虚空（或进入失败）：清掉桥快照/预览快照；仍在虚空则保留服端实时状态
            VoidClient.clear();
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (VoidClient.isBridging()) {
            VoidClient.tickBridge();
        }
        if (stage == Stage.IDLE) {
            return;
        }
        long now = Util.getMillis();
        if (stage == Stage.FADE_IN) {
            ticksWaited++;
            Minecraft mc = Minecraft.getInstance();
            boolean inVoid = mc != null && mc.level != null && VoidDimension.isVoid(mc.level);
            if (needRamp && VoidClient.active() && !inVoid) {
                // 进入虚空：太空场景淡入到完全盖住旧画面再回执
                if (now - stageStartMs >= fadeInDurMs) {
                    sendAck();
                }
            } else if (!VoidClient.active()) {
                // 等预览/航程状态包最多 5 tick，仍无则按普通切换放行（非太空桥转场）
                if (ticksWaited >= 5) {
                    sendAck();
                }
            } else if (ticksWaited >= 2) {
                // 退出虚空（真实场景本身已是太空画面）或已在虚空：稍候即回执
                sendAck();
            }
        } else if (stage == Stage.REVEAL) {
            if (now - stageStartMs >= revealDurMs) {
                finish();
            }
        }
    }

    /** 退出世界/断线复位。 */
    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        stage = Stage.IDLE;
        transitionScreen = null;
        VoidClient.stopBridge();
        VoidClient.clear();
    }

    private static float bridgeAlpha(long now) {
        return switch (stage) {
            case FADE_IN -> needRamp
                    ? smooth(Mth.clamp((now - stageStartMs) / (float) fadeInDurMs, 0.0F, 1.0F))
                    : 1.0F;
            case HOLD -> 1.0F;
            case REVEAL -> 1.0F - smooth(Mth.clamp((now - stageStartMs) / (float) revealDurMs, 0.0F, 1.0F));
            case IDLE -> 0.0F;
        };
    }

    private static float smooth(float t) {
        return t * t * (3.0F - 2.0F * t);
    }

    /**
     * GUI 最顶层渲染：实时太空场景桥（非冻结帧、非纯色）——淡入、保持、或淡出交叉到新世界。
     * 画面由 {@link VoidSceneRenderer#renderBridge} 用与虚空内完全相同的着色器/状态实时渲染，
     * 星野闪烁、行星自转、尾焰与任务时间持续推进。
     */
    public static void render(GuiGraphics graphics, DeltaTracker delta) {
        if (stage == Stage.IDLE) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || mc.player == null) {
            return;
        }
        float a = bridgeAlpha(Util.getMillis());
        if (a <= 0.003F) {
            return;
        }
        if (!VoidClient.active()) {
            return;
        }
        // 先刷掉此前 GUI 批次，再叠原始全屏着色器
        graphics.flush();
        try {
            VoidSceneRenderer.renderBridge(mc, a);
        } catch (Throwable t) {
            NewHorizonCore.LOG.warn("[SpaceFade] 太空桥绘制失败", t);
        }
    }
}
