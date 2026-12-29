package me.moltea.newhorizon.client.gui;

import me.moltea.newhorizon.block.IceMelterBlockEntity;
import me.moltea.newhorizon.menu.IceMelterMenu;
import me.moltea.newhorizon.network.SetCircuitPayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Inventory;

/**
 * 精英水冰熔水器界面 —— 复用 {@link IceMelterScreen} 的 176×166 骨架，
 * 只切精英档（2×2 并行输入 + 4 路独立进度 + 精英文案），并在面板左下外缘加
 * <b>编程电路 0~8</b> 选号标签与 3×3 弹出面板（沿用包内 MBD2/LTX 的同款控件外观）。
 */
public final class EliteIceMelterScreen extends IceMelterScreen {

    private static final ResourceLocation TAB = tex("nh_circuit_tab");
    private static final ResourceLocation TAB_HOVER = tex("nh_circuit_tab_hover");
    private static final ResourceLocation CELL_BASE = tex("nh_circuit_cell_base");
    private static final ResourceLocation CELL_HOVER = tex("nh_circuit_cell_hover");

    private static final int TAB_SIZE = 20;
    private static final int POPUP_W = 74;
    private static final int POPUP_H = 82;
    private static final int COLS = 3;
    private static final int CELLS = IceMelterBlockEntity.CIRCUIT_MAX + 1; // 0..8
    private static final int CELL_X0 = 6;
    private static final int CELL_Y0 = 17;
    private static final int CELL_W = 20;
    private static final int CELL_H = 18;
    private static final int GAP_X = 2;
    private static final int GAP_Y = 2;

    private boolean popupOpen;

    public EliteIceMelterScreen(IceMelterMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title, true);
    }

    private static ResourceLocation tex(String name) {
        return ResourceLocation.fromNamespaceAndPath("new_horizoncore", "textures/gui/" + name + ".png");
    }

    private static boolean inRect(int mx, int my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private int tabX() {
        return this.leftPos - TAB_SIZE;
    }

    private int tabY() {
        return this.topPos + this.imageHeight - TAB_SIZE - 1;
    }

    private int popupX() {
        return Math.max(2, this.leftPos - POPUP_W - 2);
    }

    private int popupY() {
        return Math.max(2, this.tabY() - 6 - POPUP_H);
    }

    private int cellX(int n) {
        return this.popupX() + CELL_X0 + (n % COLS) * (CELL_W + GAP_X);
    }

    private int cellY(int n) {
        return this.popupY() + CELL_Y0 + (n / COLS) * (CELL_H + GAP_Y);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        try {
            graphics.flush();
            final int cur = this.menu.value(IceMelterBlockEntity.DATA_CIRCUIT);
            final int tx = tabX();
            final int ty = tabY();
            final boolean overTab = inRect(mouseX, mouseY, tx, ty, TAB_SIZE, TAB_SIZE);

            graphics.blit(overTab ? TAB_HOVER : TAB, tx, ty, 0, 0, TAB_SIZE, TAB_SIZE, TAB_SIZE, TAB_SIZE);
            graphics.fill(tx + 9, ty + 9, tx + 20, ty + 20, 0xE0101010);
            drawCentered(graphics, String.valueOf(cur), tx + 14, ty + 11, 0xFFFFE95C);

            int hoverCell = -1;
            if (popupOpen) {
                final int px = popupX();
                final int py = popupY();
                graphics.fill(px, py, px + POPUP_W, py + POPUP_H, 0xFF373737);
                graphics.fill(px + 1, py + 1, px + POPUP_W - 1, py + POPUP_H - 1, 0xFFC6C6C6);
                graphics.fill(px + 1, py + 1, px + POPUP_W - 1, py + 2, 0xFFFFFFFF);
                graphics.fill(px + 1, py + 1, px + 2, py + POPUP_H - 1, 0xFFFFFFFF);
                graphics.fill(px + 1, py + POPUP_H - 2, px + POPUP_W - 1, py + POPUP_H - 1, 0xFF555555);
                graphics.fill(px + POPUP_W - 2, py + 1, px + POPUP_W - 1, py + POPUP_H - 1, 0xFF555555);

                Component title = Component.translatable("gui.new_horizoncore.circuit.title");
                graphics.drawString(this.font, title, px + POPUP_W / 2 - this.font.width(title) / 2,
                        py + 4, 0xFF262626, false);

                for (int n = 0; n < CELLS; n++) {
                    final int cx = cellX(n);
                    final int cy = cellY(n);
                    final boolean over = inRect(mouseX, mouseY, cx, cy, CELL_W, CELL_H);
                    if (over) {
                        hoverCell = n;
                    }
                    graphics.blit(over ? CELL_HOVER : CELL_BASE, cx, cy, 0, 0, CELL_W, CELL_H, CELL_W, CELL_H);
                    drawCentered(graphics, String.valueOf(n), cx + CELL_W / 2, cy + 4,
                            n == cur ? 0xFFB01717 : 0xFF262626);
                }
            }

            if (popupOpen && hoverCell >= 0) {
                graphics.renderTooltip(this.font,
                        Component.translatable("gui.new_horizoncore.elite_ice_melter.cell_" + hoverCell),
                        mouseX, mouseY);
            } else if (overTab) {
                graphics.renderTooltip(this.font,
                        Component.translatable("gui.new_horizoncore.elite_ice_melter.circuit_tab", cur),
                        mouseX, mouseY);
            }
            graphics.flush();
        } catch (Throwable ignored) {
            // 选号控件绝不阻断容器界面
        }
    }

    private void drawCentered(GuiGraphics graphics, String text, int cx, int y, int color) {
        graphics.drawString(this.font, text, cx - this.font.width(text) / 2, y, color, false);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            final int mx = (int) Math.floor(mouseX);
            final int my = (int) Math.floor(mouseY);
            if (inRect(mx, my, tabX(), tabY(), TAB_SIZE, TAB_SIZE)) {
                popupOpen = !popupOpen;
                return true;
            }
            if (popupOpen) {
                final int px = popupX();
                final int py = popupY();
                if (!inRect(mx, my, px, py, POPUP_W, POPUP_H)) {
                    popupOpen = false;
                    return true;
                }
                for (int n = 0; n < CELLS; n++) {
                    if (inRect(mx, my, cellX(n), cellY(n), CELL_W, CELL_H)) {
                        SetCircuitPayload.send(this.menu.pos(), n);
                        popupOpen = false;
                        break;
                    }
                }
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }
}
