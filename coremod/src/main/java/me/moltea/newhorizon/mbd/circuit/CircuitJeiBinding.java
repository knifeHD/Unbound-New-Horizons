package me.moltea.newhorizon.mbd.circuit;

import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.mbd2.api.recipe.MBDRecipe;
import me.moltea.newhorizon.mbd.RecipeChanceInfo;
import com.lowdragmc.mbd2.api.recipe.MBDRecipeType;
import com.lowdragmc.mbd2.api.recipe.event.RecipeUIEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.crafting.RecipeManager;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.appliedenergistics.yoga.YogaPositionType;

/**
 * 在 JEI 的 MBD2 配方页底部加一条「编程电路 N」说明栏（2026-12-20）。
 *
 * <p>MBD2 的 JEI 分类（{@code MBDRecipeTypeCategory}）用
 * {@code recipe.recipeType.createRecipeUI(recipe)} 现搭页面，并在末尾 post
 * {@link RecipeUIEvent}。我们借此事件把模板根面板往下加高 {@link #FOOTER_H} 像素、
 * 在底部贴一条深色栏写明本配方被分配的电路号；同时由 {@code MBDRecipeJeiCategoryMixin}
 * 把 JEI 分类高度也加同样的像素，避免底栏被裁掉。</p>
 *
 * <p>编号来源与机器侧完全同一套：{@link CircuitAssignments#numberOf}（客户端用
 * 连接自带的 {@link RecipeManager} 现算，同一配方双端编号一致）。</p>
 */
@EventBusSubscriber(modid = "new_horizoncore", value = Dist.CLIENT)
public final class CircuitJeiBinding {

    /** 底部说明栏高度（像素），与 MBDRecipeJeiCategoryMixin 保持一致。 */
    public static final int FOOTER_H = 56;

    /** 配方页底栏元素 id（防重复挂载）。 */
    public static final String FOOTER_ID = "ui:nh_circuit_jei_footer";

    private static final float PANEL_WIDTH = 176.0F;

    private CircuitJeiBinding() {
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onRecipeUi(RecipeUIEvent event) {
        try {
            final UI ui = event.getUi();
            final MBDRecipe recipe = event.getRecipe();
            final MBDRecipeType type = event.getRecipeType();
            if (ui == null || recipe == null || type == null) {
                return;
            }
            final UIElement root = ui.getRootElement();
            if (root == null || ui.selectId(FOOTER_ID).findAny().isPresent()) {
                return;
            }

            final int baseH = type.getUiSize().height;
            // 宽版配方页（火箭组装车间 204px）：底栏宽度跟随分类实际宽度，不再写死 176
            final float uiWidth = Math.max(PANEL_WIDTH, type.getUiSize().width);
            final int number = lookupNumber(type, recipe);

            // 根面板加高，底栏贴在原面板下沿（绝对定位）
            root.layout(l -> l.width(uiWidth).height((float) (baseH + FOOTER_H)));

            final UIElement footer = new UIElement();
            footer.setId(FOOTER_ID);
            footer.layout(l -> l.positionType(YogaPositionType.ABSOLUTE)
                    .left(0.0F).top((float) baseH).width(uiWidth).height((float) FOOTER_H));
            footer.style(s -> s.backgroundTexture(new ColorRectTexture(0xFF262626)).zIndex(300));
            footer.setAllowHitTest(false);

            // 左侧琥珀色小竖条，提示这是电路信息而不是机器槽位
            footer.addChild(rect(3.0F, 2.0F, 2.0F, FOOTER_H - 4.0F, 0xFFFFC83D));

            final Label line = new Label();
            if (number > 0) {
                line.setValue(Component.translatable("gui.new_horizoncore.circuit.jei_line", number, number));
            } else {
                line.setValue(Component.translatable("gui.new_horizoncore.circuit.jei_unknown"));
            }
            line.textStyle(ts -> ts.fontSize(8.0F).textColor(0xFFFFE082).textShadow(false)
                    .textAlignHorizontal(Horizontal.LEFT));
            line.layout(l -> l.positionType(YogaPositionType.ABSOLUTE)
                    .left(8.0F).top(2.0F).width(uiWidth - 11.0F).height(9.0F));
            line.setAllowHitTest(false);
            footer.addChild(line);

            // 2026-12-28：概率产出汇总（全部列出，自动折行；中文前缀 + 中文物品/流体名）
            // 底栏固定 56px：电路行 y=2，后续信息自 y=12 起每行 10px，最多 4 行（概率 ≤4 条）。
            final String chancePrefix = Component.translatable("gui.new_horizoncore.chance.jei_prefix").getString();
            java.util.List<Component> plines = RecipeChanceInfo.lines(
                    recipe, uiWidth > 190.0F ? 50 : 38, 4, chancePrefix);
            int infoY = 12;
            for (Component lineText : plines) {
                final int rowY = infoY;
                final Label pl = new Label();
                pl.setValue(lineText);
                pl.textStyle(ts -> ts.fontSize(8.0F).textColor(0xFFFFD27A).textShadow(false)
                        .textAlignHorizontal(Horizontal.LEFT));
                pl.layout(l -> l.positionType(YogaPositionType.ABSOLUTE)
                        .left(8.0F).top((float) rowY).width(uiWidth - 11.0F).height(9.0F));
                pl.setAllowHitTest(false);
                footer.addChild(pl);
                infoY += 10;
            }

            // 地面大气冷凝器：JEI 每页标注对应星球（中文名），取自配方 data.dimension
            final String dim = dimensionOf(recipe);
            if (!dim.isEmpty()) {
                final String dimName = planetName(dim);
                final int rowY = infoY;
                final Label dl = new Label();
                dl.setValue(Component.translatable("gui.new_horizoncore.jei.dimension", dimName));
                dl.textStyle(ts -> ts.fontSize(8.0F).textColor(0xFF9BD7FF).textShadow(false)
                        .textAlignHorizontal(Horizontal.LEFT));
                dl.layout(l -> l.positionType(YogaPositionType.ABSOLUTE)
                        .left(8.0F).top((float) rowY).width(uiWidth - 11.0F).height(9.0F));
                dl.setAllowHitTest(false);
                footer.addChild(dl);
                infoY += 10;
            }

            root.addChild(footer);
        } catch (Throwable t) {
            // JEI 渲染链路不能被我们打断：任何异常都静默跳过底栏
        }
    }

    /** 读取配方 data.dimension（大气冷凝器等按星球区分的配方）；无则返回空串。 */
    private static String dimensionOf(MBDRecipe recipe) {
        try {
            if (recipe != null && recipe.data != null && recipe.data.contains("dimension", 8)) {
                return recipe.data.getString("dimension");
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    /** 维度 id → 中文星球名（地球 / 火星 / 金星），未知维度回退原始 id。 */
    private static String planetName(String dim) {
        String path = dim;
        int idx = dim.indexOf(':');
        if (idx >= 0) {
            path = dim.substring(idx + 1);
        }
        if ("overworld".equals(path) || "mars".equals(path) || "venus".equals(path)) {
            return Component.translatable("gui.new_horizoncore.dimension." + path).getString();
        }
        return dim;
    }

    private static int lookupNumber(MBDRecipeType type, MBDRecipe recipe) {
        try {
            final ClientPacketListener conn = Minecraft.getInstance().getConnection();
            if (conn == null) {
                return 0;
            }
            final RecipeManager manager = conn.getRecipeManager();
            return CircuitAssignments.numberOf(type, recipe, manager);
        } catch (Throwable t) {
            return 0;
        }
    }

    private static UIElement rect(float x, float y, float w, float h, int color) {
        UIElement el = new UIElement();
        el.layout(l -> l.positionType(YogaPositionType.ABSOLUTE).left(x).top(y).width(w).height(h));
        el.style(s -> s.backgroundTexture(new ColorRectTexture(color)));
        el.setAllowHitTest(false);
        return el;
    }
}
