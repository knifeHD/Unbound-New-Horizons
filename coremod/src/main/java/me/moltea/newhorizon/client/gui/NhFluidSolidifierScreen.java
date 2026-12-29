package me.moltea.newhorizon.client.gui;

import me.moltea.newhorizon.block.NhFluidSolidifierBlockEntity;
import me.moltea.newhorizon.menu.NhFluidSolidifierMenu;
import mekanism.api.MekanismAPI;
import mekanism.api.chemical.Chemical;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.Locale;

/**
 * 基础流体固化机界面（2026-12-25 重做）——
 * <b>完全弃用旧面板，改用与高级流体固化机同款 LDLib2 模板（176×212）</b>：
 * 面板 nh_panel_tall、标题+分隔线、竖直能量条 (8,20) 10×54、模具槽 (26,20)、
 * 流体/化学品显示槽 (66,20)/(66,42)、进度箭头 (92,34)、产物槽 (120,30)、
 * 电量行 (8,78)/进度行 (8,88)、物品栏标签 (8,120) + 背包 (8,130)。
 * 槽位、素材、颜色、行文本格式与高级机（MachineUiBuilder.advancedFluidSolidifier）对齐。
 */
public class NhFluidSolidifierScreen extends AbstractContainerScreen<NhFluidSolidifierMenu> {

    private static final ResourceLocation PANEL =
            ResourceLocation.fromNamespaceAndPath("new_horizoncore", "textures/gui/nh_panel_tall.png");
    private static final ResourceLocation SLOT =
            ResourceLocation.fromNamespaceAndPath("ldlib2", "textures/gui/slot.png");
    private static final ResourceLocation ARROW_EMPTY =
            ResourceLocation.fromNamespaceAndPath("new_horizoncore", "textures/gui/nh_asm_arrow_empty.png");
    private static final ResourceLocation ARROW_FULL =
            ResourceLocation.fromNamespaceAndPath("new_horizoncore", "textures/gui/nh_asm_arrow_full.png");

    private static final int W = 176;
    private static final int H = 212;

    private static final int INK = 0x404040;
    private static final int INK2 = 0x606060;

    // 与 MachineUiBuilder.advancedFluidSolidifier 同一坐标系
    private static final int FE_X = 8, FE_Y = 20, FE_W = 10, FE_H = 54;
    private static final int MOLD_X = 26, MOLD_Y = 20;
    private static final int FLUID_X = 66, FLUID_Y = 20;
    private static final int CHEM_X = 66, CHEM_Y = 42;
    private static final int ARROW_X = 92, ARROW_Y = 34;
    private static final int OUT_X = 120, OUT_Y = 30;
    private static final int ROW_ENERGY_Y = 78;
    private static final int ROW_PROGRESS_Y = 88;
    private static final int INV_LABEL_Y = 120;

    private static final int TROUGH_OUTLINE = 0xFF0D0D11;
    private static final int TROUGH_RING = 0xFF231C26;
    private static final int TROUGH_FILL = 0xFF1A1A20;
    private static final int FILL_ENERGY = 0xFF4FA8E0;

    public NhFluidSolidifierScreen(NhFluidSolidifierMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        this.imageWidth = W;
        this.imageHeight = H;
    }

    private static String fmt(int v) {
        return String.format(Locale.ROOT, "%,d", v);
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = leftPos, y = topPos;
        g.blit(PANEL, x, y, 0, 0, W, H, W, H);
        // 标题下分隔线（与高级机 frame() 一致）
        g.fill(x + 6, y + 14, x + 170, y + 15, 0xFF8B8B8B);
        g.fill(x + 6, y + 15, x + 170, y + 16, 0xFFFFFFFF);
        // 所有菜单槽（模具/产物/背包/快捷栏）统一 ldlib2 slot 贴图
        for (Slot slot : this.menu.slots) {
            g.blit(SLOT, x + slot.x - 1, y + slot.y - 1, 0, 0, 18, 18, 18, 18);
        }
        // 流体/化学品显示槽（不是可交互物品槽）
        g.blit(SLOT, x + FLUID_X, y + FLUID_Y, 0, 0, 18, 18, 18, 18);
        g.blit(SLOT, x + CHEM_X, y + CHEM_Y, 0, 0, 18, 18, 18, 18);
        renderSource(g, x, y, true);
        renderSource(g, x, y, false);
        renderEnergy(g, x, y, mouseX, mouseY);
        renderArrow(g, x, y);
    }

    private void renderEnergy(GuiGraphics g, int x, int y, int mouseX, int mouseY) {
        int ex = x + FE_X, ey = y + FE_Y;
        // trough：深描边 + 滤镜 + 槽底（与 UiBind.verticalBar 一致）
        g.fill(ex, ey, ex + FE_W, ey + FE_H, TROUGH_OUTLINE);
        g.fill(ex + 1, ey + 1, ex + FE_W - 1, ey + FE_H - 1, TROUGH_RING);
        g.fill(ex + 2, ey + 2, ex + FE_W - 2, ey + FE_H - 2, TROUGH_FILL);
        int capacity = Math.max(1, NhFluidSolidifierBlockEntity.ENERGY_CAPACITY);
        int inner = FE_H - 4;
        int filled = inner * Mth.clamp(menu.energy(), 0, capacity) / capacity;
        if (filled > 0) {
            int top = ey + 2 + (inner - filled);
            g.fill(ex + 2, top, ex + FE_W - 2, ey + 2 + inner, FILL_ENERGY);
        }
        if (hovering(mouseX, mouseY, ex, ey, FE_W, FE_H)) {
            outline(g, ex, ey, FE_W, FE_H, 0xFFFFFFFF);
        }
    }

    private void renderArrow(GuiGraphics g, int x, int y) {
        int ax = x + ARROW_X, ay = y + ARROW_Y;
        g.blit(ARROW_EMPTY, ax, ay, 0, 0, 20, 20, 20, 20);
        int pct = Mth.clamp(menu.progressPercent(), 0, 100);
        int w = 20 * pct / 100;
        if (w > 0) {
            g.blit(ARROW_FULL, ax, ay, 0, 0, w, 20, 20, 20);
        }
    }

    /** 流体槽（fluidSlot=true）或化学品槽：绘制对应内容色块/贴图。 */
    private void renderSource(GuiGraphics g, int x, int y, boolean fluidSlot) {
        int sx = x + (fluidSlot ? FLUID_X : CHEM_X);
        int sy = y + (fluidSlot ? FLUID_Y : CHEM_Y);
        int ix = sx + 1, iy = sy + 1;
        if (fluidSlot && menu.kind() == 1) {
            int id = menu.fluidRawId();
            if (id >= 0) {
                Fluid f = BuiltInRegistries.FLUID.byId(id);
                if (f != null && f != Fluids.EMPTY) {
                    try {
                        IClientFluidTypeExtensions ext = IClientFluidTypeExtensions.of(f);
                        ResourceLocation tex = ext.getStillTexture();
                        int tint = ext.getTintColor();
                        float a = ((tint >>> 24) & 0xFF) / 255.0F;
                        float r = ((tint >> 16) & 0xFF) / 255.0F;
                        float gg = ((tint >> 8) & 0xFF) / 255.0F;
                        float b = (tint & 0xFF) / 255.0F;
                        g.setColor(r, gg, b, a <= 0.01F ? 1.0F : a);
                        g.blit(tex, ix, iy, 0, 0, 16, 16, 16, 16);
                        g.setColor(1.0F, 1.0F, 1.0F, 1.0F);
                    } catch (Throwable ignored) {
                        g.fill(ix, iy, ix + 16, iy + 16, 0xFF58A6D8);
                    }
                }
            }
        } else if (!fluidSlot && menu.kind() == 2) {
            int id = menu.chemicalRawId();
            if (id >= 0) {
                try {
                    Chemical c = MekanismAPI.CHEMICAL_REGISTRY.byId(id);
                    if (c != null) {
                        int col = 0xFF000000 | (c.getTint() & 0xFFFFFF);
                        g.fill(ix, iy, ix + 16, iy + 16, col);
                        g.fill(ix, iy, ix + 16, iy + 2, (col & 0x00FFFFFF) | 0x66000000);
                    }
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static boolean hovering(int mouseX, int mouseY, int x, int y, int w, int h) {
        return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
    }

    private static void outline(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h, color);
        g.fill(x + w - 1, y, x + w, y + h, color);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, title, 6, 4, INK, false);
        g.drawString(font, Component.translatable("gui.new_horizoncore.row.buffer",
                fmt(menu.energy()), fmt(NhFluidSolidifierBlockEntity.ENERGY_CAPACITY)),
                8, ROW_ENERGY_Y, INK, false);
        g.drawString(font, Component.translatable("gui.new_horizoncore.row.progress",
                String.valueOf(Mth.clamp(menu.progressPercent(), 0, 100))),
                8, ROW_PROGRESS_Y, INK, false);
        g.drawString(font, playerInventoryTitle, 8, INV_LABEL_Y, INK, false);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);

        int x = leftPos, y = topPos;
        // 能量条悬停
        if (hovering(mouseX, mouseY, x + FE_X, y + FE_Y, FE_W, FE_H)) {
            g.renderTooltip(font, Component.translatable("gui.new_horizoncore.row.buffer",
                    fmt(menu.energy()), fmt(NhFluidSolidifierBlockEntity.ENERGY_CAPACITY)), mouseX, mouseY);
            return;
        }
        // 进度/状态悬停
        if (hovering(mouseX, mouseY, x + ARROW_X, y + ARROW_Y, 20, 20)) {
            g.renderTooltip(font, Component.translatable("gui.new_horizoncore.solidifier.tooltip",
                    Component.translatable("gui.new_horizoncore.solidifier.state." + menu.state()),
                    String.valueOf(Mth.clamp(menu.progressPercent(), 0, 100))), mouseX, mouseY);
            return;
        }
        // 流体/化学品槽悬停
        if (hovering(mouseX, mouseY, x + FLUID_X, y + FLUID_Y, 18, 18)) {
            g.renderTooltip(font, sourceTooltip(true), mouseX, mouseY);
            return;
        }
        if (hovering(mouseX, mouseY, x + CHEM_X, y + CHEM_Y, 18, 18)) {
            g.renderTooltip(font, sourceTooltip(false), mouseX, mouseY);
            return;
        }
    }

    private Component sourceTooltip(boolean fluidSlot) {
        int kind = menu.kind();
        if (kind == 0) {
            return Component.translatable("gui.new_horizoncore.solidifier.empty");
        }
        if (fluidSlot && kind == 1) {
            int id = menu.fluidRawId();
            if (id >= 0) {
                Fluid f = BuiltInRegistries.FLUID.byId(id);
                if (f != null && f != Fluids.EMPTY) {
                    return Component.translatable("gui.new_horizoncore.solidifier.amount",
                            new FluidStack(f, 1).getHoverName(),
                            String.valueOf(menu.stored()),
                            String.valueOf(NhFluidSolidifierBlockEntity.FLUID_CAPACITY));
                }
            }
        }
        if (!fluidSlot && kind == 2) {
            int id = menu.chemicalRawId();
            if (id >= 0) {
                Chemical c = MekanismAPI.CHEMICAL_REGISTRY.byId(id);
                if (c != null) {
                    return Component.translatable("gui.new_horizoncore.solidifier.amount",
                            Component.translatable(c.getTranslationKey()),
                            String.valueOf(menu.stored()),
                            String.valueOf(NhFluidSolidifierBlockEntity.FLUID_CAPACITY));
                }
            }
        }
        return Component.translatable("gui.new_horizoncore.solidifier.empty");
    }
}
