package me.moltea.newhorizon.client.gui;

import me.moltea.newhorizon.block.IceMelterBlockEntity;
import me.moltea.newhorizon.menu.IceMelterMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;

/**
 * 水冰熔水器 / 精英水冰熔水器界面 —— 与装配机 / 流体固化机 / 电极成型机同一套 GT 风格 176×166。
 *
 * <p>本机只有流体产出，所以水罐放在箭头右边当「产出位置」：
 * 左能量条 (8,18) 10×50 ／ 中输入槽（基础 1 格，精英 2×2 四格）→ 进度（基础 1 箭头，
 * 精英 4 条并行进度）／ 右水罐 (104,18) 20×50，两根竖表等高对称，工作区中点 = 88 = 面板中线。
 */
public class IceMelterScreen extends AbstractContainerScreen<IceMelterMenu> {

    private static final String NS = "unbound";

    private static final ResourceLocation PANEL = id("textures/gui/machine_panel.png");
    private static final ResourceLocation SLOT =
            ResourceLocation.fromNamespaceAndPath("ldlib2", "textures/gui/slot.png");
    private static final ResourceLocation ARROW_EMPTY = id("textures/gui/assembler_arrow_empty.png");
    private static final ResourceLocation ARROW_FULL = id("textures/gui/assembler_arrow_full.png");

    private static final int W = 176;
    private static final int H = 166;

    private static final int INK = 0x404040;
    private static final int INK_DIM = 0x606060;

    private static final int FE_X = 8;
    private static final int FE_Y = 18;
    private static final int FE_W = 10;
    private static final int FE_H = 50;

    private static final int TANK_X = 104;
    private static final int TANK_Y = 18;
    private static final int TANK_W = 20;
    private static final int TANK_H = 50;

    private static final int ARROW_X = 76;
    private static final int ARROW_Y = 22;

    private static final int STATUS_X = 46;
    private static final int STATUS_Y = 56;

    private static final int INV_TITLE_Y = 72;

    private static final int TROUGH_OUTLINE = 0xFF0D0D11;
    private static final int TROUGH_RING = 0xFF231C26;
    private static final int TROUGH_FILL = 0xFF2F2A34;

    /** 水：体 / 中 / 液面高光。 */
    private static final int WAT_BODY = 0xFF24547C;
    private static final int WAT_MID = 0xFF38709F;
    private static final int WAT_TOP = 0xFF8CC6E2;
    /** 融水（kubejs:meltwater，色调 0x6E9CB8）：体 / 中 / 液面高光。 */
    private static final int MELT_BODY = 0xFF3E6B88;
    private static final int MELT_MID = 0xFF6194B2;
    private static final int MELT_TOP = 0xFFB3D8E8;
    /** 能量：红（与固化机 / 电极成型机同色）。 */
    private static final int FE_BODY = 0xFFC62C2C;
    /** 精英并行进度：青蓝（与精英高端外壳一致）。 */
    private static final int ELITE_LANE_FILL = 0xFF35D6E8;
    private static final int ELITE_LANE_LIT = 0xFF9CF6FF;

    protected final boolean elite;

    public IceMelterScreen(IceMelterMenu menu, Inventory inventory, Component title) {
        this(menu, inventory, title, menu.isElite());
    }

    protected IceMelterScreen(IceMelterMenu menu, Inventory inventory, Component title, boolean elite) {
        super(menu, inventory, title);
        this.elite = elite;
        this.imageWidth = W;
        this.imageHeight = H;
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(NS, path);
    }

    private String langPrefix() {
        return elite ? "gui.new_horizoncore.elite_ice_melter." : "gui.new_horizoncore.ice_melter.";
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        int x = this.leftPos;
        int y = this.topPos;

        graphics.blit(PANEL, x, y, 0, 0, W, H, W, H);
        graphics.fill(x + 6, y + 14, x + 170, y + 15, 0xFF8B8B8B);
        graphics.fill(x + 6, y + 15, x + 170, y + 16, 0xFFFFFFFF);

        for (Slot slot : this.menu.slots) {
            graphics.blit(SLOT, x + slot.x - 1, y + slot.y - 1, 0, 0, 18, 18, 18, 18);
        }

        this.renderEnergy(graphics, x, y, mouseX, mouseY);
        this.renderTank(graphics, x, y, mouseX, mouseY);
        if (elite) {
            this.renderLanes(graphics, x, y);
        } else {
            this.renderArrow(graphics, x, y);
        }
    }

    private void renderArrow(GuiGraphics graphics, int x, int y) {
        int ax = x + ARROW_X;
        int ay = y + ARROW_Y;
        graphics.blit(ARROW_EMPTY, ax, ay, 0, 0, 20, 20, 20, 20);

        int max = Math.max(1, this.menu.value(IceMelterBlockEntity.DATA_MAX_PROGRESS));
        int percent = Mth.clamp(this.menu.value(IceMelterBlockEntity.DATA_PROGRESS) * 100 / max, 0, 100);
        int w = 20 * percent / 100;
        if (w > 0) {
            graphics.blit(ARROW_FULL, ax, ay, 0, 0, w, 20, 20, 20);
        }
    }

    /** 精英档 4 路并行进度条：x=76..96，y=18/28/38/48，每路 20×8。 */
    private void renderLanes(GuiGraphics graphics, int x, int y) {
        int max = Math.max(1, this.menu.value(IceMelterBlockEntity.DATA_MAX_PROGRESS));
        for (int lane = 0; lane < 4; lane++) {
            int ly = y + 18 + lane * 10;
            graphics.fill(x + ARROW_X, ly, x + ARROW_X + 20, ly + 8, TROUGH_OUTLINE);
            graphics.fill(x + ARROW_X + 1, ly + 1, x + ARROW_X + 19, ly + 7, TROUGH_FILL);
            int p = this.menu.value(IceMelterBlockEntity.DATA_LANE0 + lane);
            int filled = 18 * Mth.clamp(p, 0, max) / max;
            if (filled > 0) {
                graphics.fill(x + ARROW_X + 1, ly + 1, x + ARROW_X + 1 + filled, ly + 7, ELITE_LANE_FILL);
                graphics.fill(x + ARROW_X + 1, ly + 1, x + ARROW_X + 1 + filled, ly + 2, ELITE_LANE_LIT);
            }
        }
    }

    private void renderEnergy(GuiGraphics graphics, int x, int y, int mouseX, int mouseY) {
        int ex = x + FE_X;
        int ey = y + FE_Y;
        trough(graphics, ex, ey, FE_W, FE_H);

        int capacity = Math.max(1, this.menu.value(IceMelterBlockEntity.DATA_ENERGY_CAP));
        int inner = FE_H - 4;
        int filled = inner * Mth.clamp(this.menu.value(IceMelterBlockEntity.DATA_ENERGY), 0, capacity) / capacity;
        if (filled > 0) {
            int top = ey + 2 + (inner - filled);
            graphics.fill(ex + 2, top, ex + FE_W - 2, ey + 2 + inner, FE_BODY);
        }
        if (hovering(mouseX, mouseY, ex, ey, FE_W, FE_H)) {
            outline(graphics, ex - 1, ey - 1, FE_W + 2, FE_H + 2, 0xFFFFFFFF);
        }
    }

    private void renderTank(GuiGraphics graphics, int x, int y, int mouseX, int mouseY) {
        int tx = x + TANK_X;
        int ty = y + TANK_Y;
        trough(graphics, tx, ty, TANK_W, TANK_H);

        int capacity = Math.max(1, this.menu.value(IceMelterBlockEntity.DATA_FLUID_CAP));
        int inner = TANK_H - 4;
        int filled = inner * Mth.clamp(this.menu.value(IceMelterBlockEntity.DATA_FLUID), 0, capacity) / capacity;
        boolean melt = this.menu.value(IceMelterBlockEntity.DATA_FLUID_KIND) == 1;
        if (filled > 0) {
            int top = ty + 2 + (inner - filled);
            graphics.fill(tx + 2, top, tx + TANK_W - 2, ty + 2 + inner, melt ? MELT_BODY : WAT_BODY);
            graphics.fill(tx + 2, top, tx + TANK_W - 2, top + Math.max(2, filled / 3), melt ? MELT_MID : WAT_MID);
            graphics.fill(tx + 2, top, tx + TANK_W - 2, top + 1, melt ? MELT_TOP : WAT_TOP);
        }
        if (hovering(mouseX, mouseY, tx, ty, TANK_W, TANK_H)) {
            outline(graphics, tx - 1, ty - 1, TANK_W + 2, TANK_H + 2, 0xFFFFFFFF);
        }
    }

    private static void trough(GuiGraphics graphics, int x, int y, int w, int h) {
        graphics.fill(x, y, x + w, y + h, TROUGH_OUTLINE);
        graphics.fill(x + 1, y + 1, x + w - 1, y + h - 1, TROUGH_RING);
        graphics.fill(x + 2, y + 2, x + w - 2, y + h - 2, TROUGH_FILL);
    }

    private static void outline(GuiGraphics graphics, int x, int y, int w, int h, int color) {
        graphics.fill(x, y, x + w, y + 1, color);
        graphics.fill(x, y + h - 1, x + w, y + h, color);
        graphics.fill(x, y, x + 1, y + h, color);
        graphics.fill(x + w - 1, y, x + w, y + h, color);
    }

    private static boolean hovering(int mouseX, int mouseY, int x, int y, int w, int h) {
        return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(this.font, this.title, 6, 3, INK, false);

        String key = switch (this.menu.value(IceMelterBlockEntity.DATA_STATE)) {
            case IceMelterBlockEntity.STATE_WORKING -> "working";
            case IceMelterBlockEntity.STATE_NO_POWER -> "no_power";
            case IceMelterBlockEntity.STATE_NO_INPUT -> "no_input";
            case IceMelterBlockEntity.STATE_OUTPUT_FULL -> "output_full";
            case IceMelterBlockEntity.STATE_NO_CIRCUIT -> "no_circuit";
            case IceMelterBlockEntity.STATE_WRONG_INPUT -> "wrong_input";
            case IceMelterBlockEntity.STATE_FLUID_MISMATCH -> "fluid_mismatch";
            default -> "idle";
        };
        graphics.drawString(this.font,
                Component.translatable(langPrefix() + key),
                STATUS_X, elite ? 60 : STATUS_Y, INK, false);

        if (!elite) {
            int max = Math.max(1, this.menu.value(IceMelterBlockEntity.DATA_MAX_PROGRESS));
            String pct = Mth.clamp(this.menu.value(IceMelterBlockEntity.DATA_PROGRESS) * 100 / max, 0, 100) + "%";
            graphics.drawString(this.font, pct,
                    ARROW_X + (20 - this.font.width(pct)) / 2, ARROW_Y + 24, INK_DIM, false);
        }

        graphics.drawString(this.font, this.playerInventoryTitle, 8, INV_TITLE_Y, INK, false);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);

        if (hovering(mouseX, mouseY, this.leftPos + TANK_X, this.topPos + TANK_Y, TANK_W, TANK_H)) {
            boolean melt = this.menu.value(IceMelterBlockEntity.DATA_FLUID_KIND) == 1;
            graphics.renderTooltip(this.font,
                    Component.translatable(langPrefix() + (melt ? "tank_melt" : "tank"),
                            this.menu.value(IceMelterBlockEntity.DATA_FLUID),
                            this.menu.value(IceMelterBlockEntity.DATA_FLUID_CAP)),
                    mouseX, mouseY);
        } else if (hovering(mouseX, mouseY, this.leftPos + FE_X, this.topPos + FE_Y, FE_W, FE_H)) {
            graphics.renderTooltip(this.font,
                    Component.translatable(langPrefix() + "power",
                            this.menu.value(IceMelterBlockEntity.DATA_ENERGY),
                            this.menu.value(IceMelterBlockEntity.DATA_ENERGY_CAP)),
                    mouseX, mouseY);
        }
    }
}
