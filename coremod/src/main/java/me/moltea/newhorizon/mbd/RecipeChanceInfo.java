package me.moltea.newhorizon.mbd;

import com.lowdragmc.mbd2.api.capability.recipe.RecipeCapability;
import com.lowdragmc.mbd2.api.recipe.MBDRecipe;
import com.lowdragmc.mbd2.api.recipe.content.Content;
import mekanism.api.recipes.ingredients.ChemicalStackIngredient;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.neoforged.neoforge.common.crafting.SizedIngredient;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.crafting.SizedFluidIngredient;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 概率产出汇总（2026-12-28 用户要求）：
 * <ul>
 *   <li>JEI 配方页底部列出每个概率产物的百分比；</li>
 *   <li>机器工作时主控 GUI 的提示行显示当前配方的概率；</li>
 *   <li>Jade（玉）在准星指向运行中的机器时显示同一条概率。</li>
 * </ul>
 * 只读 MBD2 {@link MBDRecipe#outputs} 中 chance &lt; 1 的输出项；判定由 MBD2 原生完成
 * （{@code MBDRecipe.handleRecipe} 对每个输出按 chance+tier*boost 掷骰）。
 */
public final class RecipeChanceInfo {

    public record Entry(String name, String percent) {
    }

    private RecipeChanceInfo() {
    }

    public static List<Entry> entries(MBDRecipe recipe) {
        List<Entry> out = new ArrayList<>();
        if (recipe == null || recipe.outputs == null) {
            return out;
        }
        for (Map.Entry<RecipeCapability<?>, List<Content>> e : recipe.outputs.entrySet()) {
            RecipeCapability<?> cap = e.getKey();
            if (cap == null || e.getValue() == null) {
                continue;
            }
            String capName = cap.name == null ? "" : cap.name;
            if ("forge_energy".equals(capName) || "energy".equals(capName) || "fe".equals(capName)) {
                continue;
            }
            for (Content c : e.getValue()) {
                if (c == null || c.content == null) {
                    continue;
                }
                if (c.chance >= 0.9999F || c.chance <= 0.0F) {
                    continue;
                }
                String name = nameOf(capName, c.content);
                if (name == null || name.isEmpty()) {
                    name = "?";
                }
                out.add(new Entry(name, percentText(c.chance * 100.0F)));
            }
        }
        return out;
    }

    /** 用于 GUI / Jade 的单行组件：前缀 + 「名称 85%」并列。 */
    public static Component asComponent(MBDRecipe recipe) {
        List<Entry> es = entries(recipe);
        if (es.isEmpty()) {
            return null;
        }
        net.minecraft.network.chat.MutableComponent text =
                Component.translatable("gui.new_horizoncore.chance.prefix");
        for (int i = 0; i < es.size(); i++) {
            if (i > 0) {
                text.append(Component.literal(" / "));
            }
            text.append(Component.literal(es.get(i).name() + " " + es.get(i).percent()));
        }
        return text;
    }

    /**
     * 返回折行后的若干行（供 JEI 底栏用）。
     * 宽度按「半角单位」估算：中日韩字符与全角符号记 2，其余记 1；{@code prefix} 计入首行宽度。
     * 文本全部使用客户端当前语言（组件 getString 已本地化），不再输出翻译键或英文。
     */
    public static List<Component> lines(MBDRecipe recipe, int maxUnits, int maxLines, String prefix) {
        List<Entry> es = entries(recipe);
        List<Component> out = new ArrayList<>();
        if (es.isEmpty()) {
            return out;
        }
        StringBuilder cur = new StringBuilder(prefix == null ? "" : prefix);
        boolean hasEntry = false;
        for (Entry e : es) {
            String seg = (hasEntry ? " / " : "") + e.name() + " " + e.percent();
            if (hasEntry && units(cur.toString()) + units(seg) > maxUnits) {
                out.add(Component.literal(cur.toString()));
                if (out.size() >= maxLines) {
                    return out;
                }
                cur.setLength(0);
                seg = e.name() + " " + e.percent();
                hasEntry = false;
            }
            cur.append(seg);
            hasEntry = true;
        }
        if (hasEntry) {
            out.add(Component.literal(cur.toString()));
        }
        return out;
    }

    /** 百分比文案：整数直接显示（85%），非整数保留 1 位小数（7.5%），不丢失精度。 */
    private static String percentText(float raw) {
        int rounded = Math.round(raw);
        if (Math.abs(raw - rounded) < 0.05F) {
            return rounded + "%";
        }
        return String.format(java.util.Locale.ROOT, "%.1f%%", raw);
    }

    /** 终端显示宽度估算（半角单位）。 */
    private static int units(String s) {
        if (s == null) {
            return 0;
        }
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            n += (c >= 0x2E80) ? 2 : 1;
        }
        return n;
    }

    private static String nameOf(String capName, Object content) {
        try {
            if (content instanceof SizedIngredient sized) {
                Ingredient ing = sized.ingredient();
                if (ing != null) {
                    ItemStack[] items = ing.getItems();
                    if (items.length > 0 && !items[0].isEmpty()) {
                        return items[0].getHoverName().getString();
                    }
                }
            } else if (content instanceof SizedFluidIngredient sizedFluid) {
                FluidStack[] fs = sizedFluid.getFluids();
                if (fs.length > 0 && !fs[0].isEmpty()) {
                    return fs[0].getHoverName().getString();
                }
            } else if (content instanceof ChemicalStackIngredient chem) {
                List<Holder<mekanism.api.chemical.Chemical>> hs = chem.ingredient().getChemicalHolders();
                if (!hs.isEmpty() && hs.get(0).value() != null) {
                    return hs.get(0).value().getTextComponent().getString();
                }
            }
        } catch (Throwable ignored) {
        }
        return capName;
    }
}
