package me.moltea.newhorizon.mixin;

import liedge.ltxindustries.integration.jei.LTXIJeiCategory;
import me.moltea.newhorizon.ltx.LTXCircuitAssignments;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.recipe.category.IRecipeCategory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * LTX JEI 配方页底部补「编程电路 N」说明栏（仅 {@code ltxi:assembling} 与
 * {@code ltxi:fabricating} 两个分类）：
 * <ul>
 *   <li>把分类高度加高，避免底栏裁切：assembling 需要额外 26px（12px 底栏 + 下方原本的
 *       耗时文字行 14px），fabricating 只需 12px（原本内容只到 66 高）；</li>
 *   <li>在 draw 末尾画深色底栏 + 琥珀竖条 + 黄字，编号与机器侧同一套
 *       {@link LTXCircuitAssignments} 计算（双端一致）。</li>
 * </ul>
 */
@Mixin(value = LTXIJeiCategory.class, remap = false)
public abstract class LTXIJeiCategoryMixin {

    private static final ResourceLocation NH_ASSEMBLING = ResourceLocation.fromNamespaceAndPath("ltxi", "assembling");
    private static final ResourceLocation NH_FABRICATING = ResourceLocation.fromNamespaceAndPath("ltxi", "fabricating");
    private static final int FOOTER_H = 12;

    private int nh$extraForUid() {
        try {
            ResourceLocation id = ((IRecipeCategory<?>) (Object) this).getRecipeType().getUid();
            if (NH_ASSEMBLING.equals(id)) {
                return FOOTER_H + 14; // 给下方原本的「耗时」文字行留位
            }
            if (NH_FABRICATING.equals(id)) {
                return FOOTER_H;
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }

    @Inject(method = "getHeight", at = @At("RETURN"), cancellable = true)
    private void nh$extraHeight(CallbackInfoReturnable<Integer> cir) {
        int extra = this.nh$extraForUid();
        if (extra > 0) {
            cir.setReturnValue(cir.getReturnValueI() + extra);
        }
    }

    @Inject(method = "draw(Lnet/minecraft/world/item/crafting/RecipeHolder;Lmezz/jei/api/gui/ingredient/IRecipeSlotsView;Lnet/minecraft/client/gui/GuiGraphics;DD)V", at = @At("TAIL"))
    private void nh$drawCircuitBar(RecipeHolder<?> holder, IRecipeSlotsView slotsView, GuiGraphics g,
                                   double mouseX, double mouseY, CallbackInfo ci) {
        int extra = this.nh$extraForUid();
        if (extra <= 0 || holder == null) {
            return;
        }
        try {
            IRecipeCategory<?> cat = (IRecipeCategory<?>) (Object) this;
            final int w = cat.getWidth();
            final int fullH = cat.getHeight();
            final int origH = fullH - extra;

            // 先把加高出来的区域补上 JEI 底色（原本内容只铺到 origH）
            g.fill(0, origH, w, fullH, -13750738);
            // 底栏
            g.fill(0, origH, w, origH + FOOTER_H, 0xFF262626);
            g.fill(3, origH + 2, 5, origH + FOOTER_H - 2, 0xFFFFC83D);

            int num = 0;
            var level = Minecraft.getInstance().level;
            if (level != null) {
                num = LTXCircuitAssignments.numberOf(holder.value().getType(), holder, level.getRecipeManager());
            }
            Component line = num > 0
                    ? Component.translatable("gui.new_horizoncore.circuit.jei_short_line", num, num)
                    : Component.translatable("gui.new_horizoncore.circuit.jei_short_unknown");
            Font font = Minecraft.getInstance().font;
            final float scale = 0.8F;
            g.pose().pushPose();
            g.pose().scale(scale, scale, 1.0F);
            g.drawString(font, line, (int) (8.0F / scale), (int) ((origH + 3) / scale), 0xFFFFE082, false);
            g.pose().popPose();
        } catch (Throwable ignored) {
        }
    }
}
