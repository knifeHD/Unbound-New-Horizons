package me.moltea.newhorizon.ltx.client;

import liedge.limacore.client.gui.LimaMenuScreen;
import liedge.limacore.menu.LimaMenu;
import me.moltea.newhorizon.ltx.LTXCircuitHolder;
import me.moltea.newhorizon.ltx.LTXCircuitMenuSupport;
import me.moltea.newhorizon.network.SetCircuitPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ScreenEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * LTX 两台机器（电路芯片装配机 AssemblerBlockEntity / 精英电路芯片自动装配机
 * AutoFabricatorBlockEntity）界面上的「同款编程电路」控件：
 * 左下外缘 20x20 标签（右下角深色角标 + 黄色数字）+ 点击弹出 6x6 共 34 格（0~33）选号面板。
 *
 * <p>直接画在屏幕事件层，不依赖 LimaCore 的控件系统；选号通过菜单 custom button
 * 数据（id 77）发给服务端，电路号本身由菜单 watcher 从服务端同步回客户端方块实体。</p>
 */
@EventBusSubscriber(modid = "new_horizoncore", value = Dist.CLIENT)
public final class LTXCircuitOverlay {

    private static final ResourceLocation TAB = tex("nh_circuit_tab");
    private static final ResourceLocation TAB_HOVER = tex("nh_circuit_tab_hover");
    private static final ResourceLocation CELL_BASE = tex("nh_circuit_cell_base");
    private static final ResourceLocation CELL_HOVER = tex("nh_circuit_cell_hover");

    private static final int TAB_SIZE = 20;
    private static final int POPUP_W = 142;
    private static final int POPUP_H = 141;
    private static final int COLS = 6;
    private static final int CELL_COUNT = 34; // 0..33
    private static final int CELL_X0 = 6;
    private static final int CELL_Y0 = 17;
    private static final int CELL_W = 20;
    private static final int CELL_H = 18;
    private static final int GAP_X = 2;
    private static final int GAP_Y = 2;

    private static Screen trackedScreen;
    private static boolean popupOpen;
    private static boolean loggedOnce;
    private static boolean errorLogged;
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();

    private LTXCircuitOverlay() {
    }

    private static ResourceLocation tex(String name) {
        return ResourceLocation.fromNamespaceAndPath("new_horizoncore", "textures/gui/" + name + ".png");
    }

    private static Object activeContext(Screen screen) {
        if (!(screen instanceof LimaMenuScreen<?> lms)) {
            return null;
        }
        LimaMenu<?> menu = lms.getMenu();
        if (menu == null) {
            return null;
        }
        Object ctx = menu.menuContext();
        return LTXCircuitMenuSupport.isSupported(ctx) ? ctx : null;
    }

    private static boolean inRect(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    /**
     * 选号面板放在主面板左外侧：全程避开背包/快捷栏槽位区，
     * 不管物品层在什么时机被绘制都不会互相遮挡。
     */
    private static int popupX(int left) {
        return Math.max(2, left - POPUP_W - 2);
    }

    /** 面板底边抬到左下标签上方，不盖住开关标签；上方空间不足时夹在屏内。 */
    private static int popupY(int bottom) {
        return Math.max(2, bottom - TAB_SIZE - 6 - POPUP_H);
    }

    /** 无阴影居中文字（与原版 drawCenteredString 相比仅去掉右下投影）。 */
    private static void drawCentered(GuiGraphics g, Font font, String text, int cx, int y, int color) {
        g.drawString(font, text, cx - font.width(text) / 2, y, color, false);
    }

    private static void drawCentered(GuiGraphics g, Font font, Component text, int cx, int y, int color) {
        g.drawString(font, text, cx - font.width(text) / 2, y, color, false);
    }

    @SubscribeEvent
    public static void onInit(ScreenEvent.Init.Post event) {
        trackedScreen = null;
        popupOpen = false;
    }

    /**
     * 选号层挂在 ScreenEvent.Render.Post：NeoForge 在 ClientHooks.drawScreenInternal 里
     * 先 renderWithTooltip（完整屏幕：背景→控件→槽位物品→原版提示）再 post 本事件，
     * 是屏幕内容的最末端。
     */
    @SubscribeEvent
    public static void onRender(ScreenEvent.Render.Post event) {
        if (event.getScreen() instanceof LimaMenuScreen<?> lms) {
            renderOverlay(lms, event.getGuiGraphics(), event.getMouseX(), event.getMouseY());
        }
    }

    /**
     * 由 {@code ScreenEvent.Render.Post} 在整帧屏幕内容（背景/控件/槽位物品/原版提示）全部画完后调用：
     * 必须在原版容器层全部画完之后再画，否则选号面板会被物品栏的物品图标盖住。
     */
    public static void renderOverlay(LimaMenuScreen<?> lms, GuiGraphics g, int mouseX, int mouseY) {
        try {
            // 先把此前缓冲的 GUI 绘制（槽位、物品图标、物品数量文字）强制刷出，
            // 避免任何批处理/延迟提交把物品盖到选号层上面。
            g.flush();
            if (!loggedOnce) {
                loggedOnce = true;
                LOGGER.info("[NH-Circuit] LTX 选号层已执行（ScreenEvent.Render.Post，screen={}）",
                        lms.getClass().getName());
            }
            Object ctx = activeContext(lms);
            if (ctx == null) {
                if (trackedScreen == lms) {
                    trackedScreen = null;
                    popupOpen = false;
                }
                return;
            }
            if (trackedScreen != lms) {
                trackedScreen = lms;
                popupOpen = false;
            }

            final Font font = Minecraft.getInstance().font;
            final int left = lms.getGuiLeft();
            final int top = lms.getGuiTop();
            final int bottom = top + lms.getYSize();
            final int tabX = left - TAB_SIZE;
            final int tabY = bottom - TAB_SIZE - 1;
            final int cur = ((LTXCircuitHolder) ctx).nh$getCircuit();

            // ── 标签（面板左下外缘） ──
            final boolean overTab = inRect(mouseX, mouseY, tabX, tabY, TAB_SIZE, TAB_SIZE);
            g.blit(overTab ? TAB_HOVER : TAB, tabX, tabY, 0, 0, TAB_SIZE, TAB_SIZE, TAB_SIZE, TAB_SIZE);
            g.fill(tabX + 9, tabY + 9, tabX + 20, tabY + 20, 0xE0101010);
            drawCentered(g, font, String.valueOf(cur), tabX + 14, tabY + 11, 0xFFFFE95C);

            int hoverCell = -1;
            if (popupOpen) {
                final int px = popupX(left);
                final int py = popupY(bottom);

                // 面板底 + 立体灰框
                g.fill(px, py, px + POPUP_W, py + POPUP_H, 0xFF373737);
                g.fill(px + 1, py + 1, px + POPUP_W - 1, py + POPUP_H - 1, 0xFFC6C6C6);
                g.fill(px + 1, py + 1, px + POPUP_W - 1, py + 2, 0xFFFFFFFF);
                g.fill(px + 1, py + 1, px + 2, py + POPUP_H - 1, 0xFFFFFFFF);
                g.fill(px + 1, py + POPUP_H - 2, px + POPUP_W - 1, py + POPUP_H - 1, 0xFF555555);
                g.fill(px + POPUP_W - 2, py + 1, px + POPUP_W - 1, py + POPUP_H - 1, 0xFF555555);

                // 标题 + 右侧“0 = 不限”
                final Component title = Component.translatable("gui.new_horizoncore.circuit.title");
                g.drawString(font, title, px + POPUP_W / 2 - font.width(title) / 2, py + 4, 0xFF262626, false);
                final Component zero = Component.translatable("gui.new_horizoncore.circuit.zero_any");
                g.drawString(font, zero, px + POPUP_W - 6 - font.width(zero), py + 4, 0xFF555555, false);

                // 34 个格子（0~33）
                for (int n = 0; n < CELL_COUNT; n++) {
                    final int col = n % COLS;
                    final int row = n / COLS;
                    final int cx = px + CELL_X0 + col * (CELL_W + GAP_X);
                    final int cy = py + CELL_Y0 + row * (CELL_H + GAP_Y);
                    final boolean over = inRect(mouseX, mouseY, cx, cy, CELL_W, CELL_H);
                    if (over) {
                        hoverCell = n;
                    }
                    g.blit(over ? CELL_HOVER : CELL_BASE, cx, cy, 0, 0, CELL_W, CELL_H, CELL_W, CELL_H);
                    drawCentered(g, font, String.valueOf(n), cx + CELL_W / 2, cy + 4,
                            n == cur ? 0xFFB01717 : 0xFF262626);
                }
            }

            // ── 悬停提示 ──
            if (popupOpen && hoverCell >= 0) {
                final Component tip = hoverCell == 0
                        ? Component.translatable("gui.new_horizoncore.circuit.cell_zero")
                        : Component.translatable("gui.new_horizoncore.circuit.cell_n", hoverCell);
                g.renderTooltip(font, tip, mouseX, mouseY);
            } else if (overTab) {
                final List<Component> lines = new ArrayList<>();
                lines.add(cur <= 0
                        ? Component.translatable("gui.new_horizoncore.circuit.tooltip.off")
                        : Component.translatable("gui.new_horizoncore.circuit.tooltip.on", cur));
                lines.add(Component.translatable("gui.new_horizoncore.circuit.tooltip.hint"));
                g.renderComponentTooltip(font, lines, mouseX, mouseY);
            }
            // 画完立刻提交，避免与同帧其它延迟批次错序
            g.flush();
        } catch (Throwable t) {
            // 渲染链路不能因为本控件异常而崩；但首次异常要留日志便于排查
            if (!errorLogged) {
                errorLogged = true;
                LOGGER.error("[NH-Circuit] LTX 选号层渲染异常", t);
            }
        }
    }

    @SubscribeEvent
    public static void onClick(ScreenEvent.MouseButtonPressed.Pre event) {
        try {
            final Screen screen = event.getScreen();
            if (event.getButton() != 0 || !(screen instanceof LimaMenuScreen<?> lms)) {
                return;
            }
            Object ctx = activeContext(screen);
            if (ctx == null || trackedScreen != screen) {
                return;
            }
            final int mx = (int) Math.floor(event.getMouseX());
            final int my = (int) Math.floor(event.getMouseY());
            final int left = lms.getGuiLeft();
            final int top = lms.getGuiTop();
            final int bottom = top + lms.getYSize();
            final int tabX = left - TAB_SIZE;
            final int tabY = bottom - TAB_SIZE - 1;

            if (inRect(mx, my, tabX, tabY, TAB_SIZE, TAB_SIZE)) {
                popupOpen = !popupOpen;
                event.setCanceled(true);
                return;
            }
            if (!popupOpen) {
                return;
            }
            // 必须与 renderOverlay 用同一套 popupX / popupY：之前这里沿用了面板内坐标，
            // 点画在面板左外侧的格子根本命中不了，选号从未发出去。
            final int px = popupX(left);
            final int py = popupY(bottom);
            if (!inRect(mx, my, px, py, POPUP_W, POPUP_H)) {
                // 点面板外：收起选号面板并吃掉这次点击，避免误点后面的背包槽位
                popupOpen = false;
                event.setCanceled(true);
                return;
            }
            // 点选格子：用独立选号包通知服务端（不再经 LimaCore 菜单数据通道）
            for (int n = 0; n < CELL_COUNT; n++) {
                final int col = n % COLS;
                final int row = n / COLS;
                final int cx = px + CELL_X0 + col * (CELL_W + GAP_X);
                final int cy = py + CELL_Y0 + row * (CELL_H + GAP_Y);
                if (inRect(mx, my, cx, cy, CELL_W, CELL_H)) {
                    if (ctx instanceof BlockEntity be) {
                        SetCircuitPayload.send(be.getBlockPos(), n);
                    }
                    popupOpen = false;
                    break;
                }
            }
            // 点面板内空白也吃掉，避免穿透点到后面的槽位
            event.setCanceled(true);
        } catch (Throwable ignored) {
        }
    }
}
