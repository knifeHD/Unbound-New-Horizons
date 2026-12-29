package me.moltea.newhorizon.mbd;

import com.google.common.collect.Table;
import com.lowdragmc.mbd2.api.capability.recipe.IO;
import com.lowdragmc.mbd2.api.capability.recipe.IRecipeHandler;
import com.lowdragmc.mbd2.api.capability.recipe.RecipeCapability;
import com.lowdragmc.mbd2.api.recipe.MBDRecipe;
import com.lowdragmc.mbd2.api.recipe.MBDRecipeType;
import com.lowdragmc.mbd2.api.recipe.RecipeLogic;
import com.lowdragmc.mbd2.api.recipe.content.Content;
import com.lowdragmc.mbd2.common.capability.recipe.FluidRecipeCapability;
import com.lowdragmc.mbd2.common.capability.recipe.ForgeEnergyRecipeCapability;
import com.lowdragmc.mbd2.common.capability.recipe.ItemRecipeCapability;
import com.lowdragmc.mbd2.common.machine.MBDMachine;
import com.lowdragmc.mbd2.common.trait.RecipeHandlerTrait;
import com.lowdragmc.mbd2.common.trait.item.ItemSlotCapabilityTrait;
import com.lowdragmc.mbd2.integration.mekanism.MekanismChemicalRecipeCapability;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import mekanism.api.chemical.Chemical;
import mekanism.api.recipes.ingredients.ChemicalStackIngredient;
import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.mbd.circuit.CircuitAssignments;
import me.moltea.newhorizon.mbd.circuit.MachineCircuit;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.neoforged.neoforge.common.crafting.SizedIngredient;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.crafting.SizedFluidIngredient;

/**
 * 配方搜索「静默失败」诊断（2026-12-21 全面重写，覆盖所有 MBD2 配方类型）。
 *
 * <p><b>背景（2026-12-21 玩家实机反馈）</b>：编程电路 v2 上线后，机器「选了电路号也跑不了
 * 配方」却毫无提示——原因是 MBD2 的搜索路径（{@code checkMatchedRecipeAvailable}）在
 * {@code checkConditions} / {@code matchRecipe} 失败时直接丢弃原因、不写等待状态，
 * 玩家在界面里只能看到机器待机，分不清是「电路号选错」「原料没摆齐」还是「缺端口」。</p>
 *
 * <p>本诊断在配方搜索结束（没有任何配方启动）后补一段解释，按优先级给出<b>唯一确定的等待原因</b>：
 * <ol>
 *   <li><b>电路 0</b>：提示「未选择编程电路（0）：机器不运行（请选 1~32 号）」；</li>
 *   <li><b>电路号下没有配方</b>：列出本配方类型实际用到的全部编号及条数
 *       （如 1×41、2×23、3×7），玩家直接照着改号；</li>
 *   <li><b>缺输入/输出口</b>：电路号匹配、其余原料已摆齐，但结构里没有对应能力的端口
 *       ——提示缺哪类口（物品/流体/化学品/能源），说明未消耗任何原料；</li>
 *   <li><b>输出口存在但空间不足</b>：沿用 MBD2 自己的失败原因；</li>
 *   <li><b>输入槽不足（2026-12-21 补）</b>：玩家已放入的原料与某条配方部分吻合，但该配方需要的
 *       物品原料种类数 &gt; 机器全部物品输入槽数（如单方块电弧炉只有 3 个物品进槽，
 *       而耐热合金锭需要铁+铜+红砖+下界砖 4 种）——这配方永远摆不下，专门点明「需要 N 种 / 只有 M 槽」；</li>
 *   <li><b>电路号正确但原料未摆齐</b>：从该编号的配方里挑「与已放物品最吻合、且机器摆得下」的那条
 *       作示例（不再固定取字典序第一条），给出完整原料清单，玩家照单补料即可。</li>
 * </ol>
 * 诊断绝不启动配方、绝不消耗原料；被玩家主动挂起的机器（isSuspend）不会被打扰。</p>
 */
public final class ReactorPortGuard {

    /** 已提示过的机器+原因（每台每原因只打一次日志，避免刷屏；等待原因本身每次都刷新）。 */
    private static final Set<String> LOGGED = ConcurrentHashMap.newKeySet();

    private ReactorPortGuard() {
    }

    /** 配方搜索结束（没启动任何配方）后调用。 */
    public static void afterSearch(RecipeLogic logic) {
        try {
            if (logic == null || logic.getMachine() == null) {
                return;
            }
            if (logic.isWorking() || logic.getLastRecipe() != null) {
                return;
            }
            if (!(logic.getMachine() instanceof MBDMachine machine)) {
                return;
            }
            MBDRecipeType type = logic.getRecipeType();
            if (type == null || type == MBDRecipeType.DUMMY) {
                return;
            }
            RecipeManager manager = logic.getRecipeManager();
            Table<IO, RecipeCapability<?>, List<IRecipeHandler<?>>> table = logic.getRecipeCapabilitiesProxy();
            if (manager == null || table == null) {
                return;
            }

            Component notice;
            int circuit = MachineCircuit.get(machine);
            if (circuit <= 0) {
                // 电路 0：把拦截原因显式写出来（原来 checkConditions 失败原因会被 MBD2 丢弃）
                notice = Component.translatable("message.new_horizoncore.circuit_zero");
            } else {
                notice = diagnose(logic, machine, type, manager, table, circuit);
            }
            if (notice == null) {
                return;
            }
            if (logic.isWaiting() && logic.getWaitingReason() != null
                    && logic.getWaitingReason().getString().equals(notice.getString())) {
                return; // 原因没变，不重复刷
            }
            String logKey = machine.getPos() + "|" + type.getRegistryName() + "|" + notice.getString();
            if (LOGGED.size() > 600) {
                LOGGED.clear();
            }
            if (LOGGED.add(logKey)) {
                NewHorizonCore.LOG.info("[NH-Port] 配方静默失败诊断：type={} machine={} 电路={} 提示={}",
                        type.getRegistryName(), machine.getPos(), circuit, notice.getString());
            }
            logic.setWaiting(notice);
        } catch (Throwable t) {
            NewHorizonCore.LOG.warn("[NH-Port] 静默失败诊断异常（不影响机器运行）", t);
        }
    }

    /** 电路号 1..32 时的分层诊断；返回 null 表示无需提示（例如电路号匹配且原料已摆齐但被其它条件拦下）。 */
    private static Component diagnose(RecipeLogic logic, MBDMachine machine, MBDRecipeType type,
                                      RecipeManager manager,
                                      Table<IO, RecipeCapability<?>, List<IRecipeHandler<?>>> table,
                                      int circuit) {
        final List<RecipeHolder<MBDRecipe>> all;
        try {
            all = manager.getAllRecipesFor(type);
        } catch (Throwable t) {
            return null;
        }
        if (all == null || all.isEmpty()) {
            return null;
        }

        // ── 编号普查：本类型实际用到了哪些电路号、各多少条 ──
        Map<Integer, Integer> census = new TreeMap<>();
        List<RecipeHolder<MBDRecipe>> matching = new ArrayList<>();
        for (RecipeHolder<MBDRecipe> holder : all) {
            if (holder == null || holder.value() == null) {
                continue;
            }
            int n = CircuitAssignments.numberOf(type, holder.value(), manager);
            if (n <= 0) {
                continue;
            }
            census.merge(n, 1, Integer::sum);
            if (n == circuit) {
                matching.add(holder);
            }
        }

        // ── 1) 电路号下没有配方：直接列出可用编号 ──
        if (matching.isEmpty()) {
            return Component.translatable("message.new_horizoncore.circuit_no_recipe",
                    circuit, summarize(census));
        }

        // ── 2) 逐条检查电路号匹配的配方：缺端口 / 输出空间 ──
        //    同时收集两类候选：槽位不足但玩家正尝试的配方；摆得下且与已放物品最吻合的示例配方。
        List<ItemSlotCapabilityTrait> itemIns = itemInputTraits(table);
        int itemSlots = 0;
        for (ItemSlotCapabilityTrait t : itemIns) {
            itemSlots += t.storage.getSlots();
        }
        MBDRecipe shortRecipe = null;
        int shortNeed = 0;
        int shortPresent = -1;
        MBDRecipe bestSample = null;
        int bestPresent = -1;
        int bestKinds = Integer.MAX_VALUE;
        MBDRecipe minUnplaceable = null;
        int minUnplaceableNeed = Integer.MAX_VALUE;
        Component notice = null;
        for (RecipeHolder<MBDRecipe> holder : matching) {
            MBDRecipe recipe = holder.value();
            List<Component> missingIn = missingPorts(recipe.inputs, table, IO.IN, true);
            boolean inputReady;
            if (missingIn.isEmpty()) {
                inputReady = recipe.matchRecipe(false, IO.IN, logic, recipe.inputs, false).isSuccess();
            } else {
                Map<RecipeCapability<?>, List<Content>> reachable = reachableInputs(recipe, table);
                inputReady = recipe.matchRecipe(false, IO.IN, logic, reachable, false).isSuccess();
            }
            if (!inputReady) {
                // 原料还没摆齐（或都不匹配）：按槽位容量与部分吻合度归类，供兜底提示选最合适的一条
                int need = itemInputKinds(recipe);
                int present = presentKinds(recipe, itemIns);
                if (need > itemSlots) {
                    if (need < minUnplaceableNeed) {
                        minUnplaceableNeed = need;
                        minUnplaceable = recipe;
                    }
                    if (present > 0 || itemSlots <= 0) {
                        if (present > shortPresent || (present == shortPresent && (shortRecipe == null || need < shortNeed))) {
                            shortRecipe = recipe;
                            shortNeed = need;
                            shortPresent = present;
                        }
                    }
                } else {
                    String id = recipe.id == null ? "" : recipe.id.toString();
                    boolean better;
                    if (present != bestPresent) {
                        better = present > bestPresent;
                    } else if (need != bestKinds) {
                        better = need < bestKinds;
                    } else {
                        String bestId = bestSample == null || bestSample.id == null ? "" : bestSample.id.toString();
                        better = bestSample == null || id.compareTo(bestId) < 0;
                    }
                    if (better) {
                        bestSample = recipe;
                        bestPresent = present;
                        bestKinds = need;
                    }
                }
                continue;
            }
            if (!missingIn.isEmpty()) {
                notice = missingIn.size() == 1
                        ? Component.translatable("message.new_horizoncore.missing_input_port", missingIn.get(0))
                        : Component.translatable("message.new_horizoncore.missing_input_port.multi",
                                missingIn.get(0), missingIn.get(1));
                break;
            }
            List<Component> missingOut = missingPorts(recipe.outputs, table, IO.OUT, false);
            if (!missingOut.isEmpty()) {
                notice = missingOut.size() == 1
                        ? Component.translatable("message.new_horizoncore.missing_output_port", missingOut.get(0))
                        : Component.translatable("message.new_horizoncore.missing_output_port.multi",
                                missingOut.get(0), missingOut.get(1));
                break;
            }
            MBDRecipe.ActionResult out = recipe.matchRecipe(false, IO.OUT, logic, recipe.outputs, false);
            if (!out.isSuccess() && out.reason() != null) {
                notice = out.reason().get();
                break;
            }
        }

        // ── 3) 兜底：电路号正确但原料未摆齐 ──
        //     2026-12-21 用户要求：不再列 recipe id / 注册名，直接说「缺什么材料（中文名）」。
        if (notice == null) {
            // 3a) 玩家已放了部分原料，且它对应的配方需要的物品种类数 > 机器全部物品输入槽
            //     → 这配方永远摆不下（如 3 槽电弧炉撞上 4 种输入的耐热合金锭），专门点明槽位不足
            if (shortRecipe != null && shortPresent >= Math.max(bestPresent, 0)) {
                notice = Component.translatable("message.new_horizoncore.item_slots_short",
                        shortNeed, describeInputs(shortRecipe), itemSlots);
            } else {
                // 3b) 示例配方：优先摆得下且与已放物品最吻合的那条；没有就取最简单的槽位不足配方，
                //     再不济才退回第一条（旧行为）
                MBDRecipe sample = bestSample != null ? bestSample
                        : (minUnplaceable != null ? minUnplaceable : matching.get(0).value());
                if (sample == null) {
                    sample = matching.get(0).value();
                }
                Component missing = missingInputs(sample, itemIns);
                if (missing == null) {
                    missing = describeInputs(sample); // 物品都够了（缺流体/化学品/电力）→ 列整条配方需求
                }
                notice = Component.translatable("message.new_horizoncore.circuit_inputs", circuit, missing);
            }
        }
        return notice;
    }

    /** 机器全部物品输入类 trait（recipe handler IO 为 IN 或 BOTH），模具槽等专用输入槽同样计入。 */
    private static List<ItemSlotCapabilityTrait> itemInputTraits(
            Table<IO, RecipeCapability<?>, List<IRecipeHandler<?>>> table) {
        List<ItemSlotCapabilityTrait> out = new ArrayList<>();
        for (IO io : new IO[]{IO.IN, IO.BOTH}) {
            List<IRecipeHandler<?>> handlers;
            try {
                if (!table.contains(io, ItemRecipeCapability.CAP)) {
                    continue;
                }
                handlers = table.get(io, ItemRecipeCapability.CAP);
            } catch (Throwable t) {
                continue;
            }
            if (handlers == null) {
                continue;
            }
            for (IRecipeHandler<?> h : handlers) {
                if (h instanceof RecipeHandlerTrait<?> rht && rht.trait instanceof ItemSlotCapabilityTrait ist
                        && !out.contains(ist)) {
                    out.add(ist);
                }
            }
        }
        return out;
    }

    /** 配方需要的物品输入「种类数」（每个 SizedIngredient 条目算一种，物品槽是逐条抽取的）。 */
    private static int itemInputKinds(MBDRecipe recipe) {
        if (recipe == null || recipe.inputs == null) {
            return 0;
        }
        List<Content> items;
        try {
            items = recipe.inputs.get(ItemRecipeCapability.CAP);
        } catch (Throwable t) {
            return 0;
        }
        if (items == null) {
            return 0;
        }
        int n = 0;
        for (Content c : items) {
            if (c != null && c.content instanceof SizedIngredient) {
                n++;
            }
        }
        return n;
    }

    /** 配方要求的物品种类中，有几类在机器输入槽里已经放了（用于判断玩家正在试哪条配方）。 */
    private static int presentKinds(MBDRecipe recipe, List<ItemSlotCapabilityTrait> itemIns) {
        if (recipe == null || recipe.inputs == null || itemIns.isEmpty()) {
            return 0;
        }
        List<Content> items;
        try {
            items = recipe.inputs.get(ItemRecipeCapability.CAP);
        } catch (Throwable t) {
            return 0;
        }
        if (items == null) {
            return 0;
        }
        int present = 0;
        for (Content c : items) {
            if (c == null || !(c.content instanceof SizedIngredient sized)) {
                continue;
            }
            boolean found = false;
            for (ItemSlotCapabilityTrait t : itemIns) {
                try {
                    for (int s = 0; s < t.storage.getSlots(); s++) {
                        ItemStack stack = t.storage.getStackInSlot(s);
                        if (stack != null && !stack.isEmpty() && sized.ingredient().test(stack)) {
                            found = true;
                            break;
                        }
                    }
                } catch (Throwable ignored) {
                }
                if (found) {
                    break;
                }
            }
            if (found) {
                present++;
            }
        }
        return present;
    }

    /** 编号普查摘要：「1×41, 2×23, 3×7」。 */
    private static String summarize(Map<Integer, Integer> census) {
        if (census.isEmpty()) {
            return "-";
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<Integer, Integer> e : census.entrySet()) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(e.getKey()).append("×").append(e.getValue());
        }
        return sb.toString();
    }

    /**
     * 缺料清单（2026-12-21 用户要求：直接显示缺什么材料，用本地化中文名，不显示注册名）。
     *
     * <p>按「该配方每种物品原料的需求数 − 机器输入槽里已放的可匹配数量」算缺口，
     * 只列出缺口 &gt; 0 的材料（如「下界砖×4」）。全部物品都够（缺的是流体/化学品/电力）时返回 null。</p>
     */
    private static Component missingInputs(MBDRecipe recipe, List<ItemSlotCapabilityTrait> itemIns) {
        if (recipe == null || recipe.inputs == null) {
            return null;
        }
        List<Content> items;
        try {
            items = recipe.inputs.get(ItemRecipeCapability.CAP);
        } catch (Throwable t) {
            return null;
        }
        if (items == null) {
            return null;
        }
        MutableComponent out = null;
        for (Content c : items) {
            if (c == null || !(c.content instanceof SizedIngredient sized)) {
                continue;
            }
            int need = Math.max(1, sized.count());
            int have = 0;
            for (ItemSlotCapabilityTrait t : itemIns) {
                try {
                    for (int s = 0; s < t.storage.getSlots(); s++) {
                        ItemStack stack = t.storage.getStackInSlot(s);
                        if (stack != null && !stack.isEmpty() && sized.ingredient().test(stack)) {
                            have += stack.getCount();
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
            int deficit = need - have;
            if (deficit > 0) {
                if (out == null) {
                    out = Component.empty();
                } else {
                    out.append("、");
                }
                out.append(ingredientName(sized)).append("×" + deficit);
            }
        }
        return out;
    }

    /** 物品原料的本地化名称（客户端按玩家语言渲染）；拿不到物品时退回 "?"。 */
    private static Component ingredientName(SizedIngredient sized) {
        try {
            ItemStack[] st = sized.ingredient().getItems();
            if (st != null && st.length > 0 && st[0] != null && !st[0].isEmpty()) {
                return st[0].getHoverName();
            }
        } catch (Throwable ignored) {
        }
        return Component.literal("?");
    }

    /** 配方完整原料清单（物品/流体/化学品/电力，全部用本地化名称，最多约 8 项）。 */
    private static Component describeInputs(MBDRecipe recipe) {
        MutableComponent sb = Component.empty();
        int approxLen = 0;
        try {
            if (recipe.inputs != null) {
                for (Map.Entry<RecipeCapability<?>, List<Content>> e : recipe.inputs.entrySet()) {
                    if (e.getKey() == null || e.getValue() == null) {
                        continue;
                    }
                    for (Content c : e.getValue()) {
                        if (c == null || c.content == null) {
                            continue;
                        }
                        String capName = e.getKey().name == null ? "" : e.getKey().name;
                        boolean energyCap = "forge_energy".equals(capName) || "energy".equals(capName) || "fe".equals(capName);
                        if (c.perTick && !energyCap) {
                            continue;
                        }
                        Component piece = describeOne(e.getKey(), c.content);
                        if (piece == null) {
                            continue;
                        }
                        if (approxLen > 0) {
                            sb.append(" + ");
                        }
                        sb.append(piece);
                        approxLen += piece.getString().length() + 3;
                        if (approxLen > 100) {
                            sb.append(" …");
                            return sb;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return approxLen == 0 ? Component.literal("?") : sb;
    }

    private static Component describeOne(RecipeCapability<?> cap, Object obj) {
        String capName = cap.name == null ? "" : cap.name;
        boolean energy = "forge_energy".equals(capName) || "energy".equals(capName) || "fe".equals(capName);
        if (energy && obj instanceof Number n) {
            return Component.translatable("message.new_horizoncore.energy_per_tick", n);
        }
        if (obj instanceof SizedIngredient sized) {
            return Component.empty().append(ingredientName(sized))
                    .append("×" + Math.max(1, sized.count()));
        }
        if (obj instanceof SizedFluidIngredient fluid) {
            Component name = Component.literal("?");
            long amount = Math.max(0, fluid.amount());
            try {
                FluidStack[] st = fluid.getFluids();
                if (st != null && st.length > 0 && st[0] != null && !st[0].isEmpty()) {
                    name = st[0].getHoverName();
                }
            } catch (Throwable ignored) {
            }
            return Component.empty().append(name).append("×" + amount + "mB");
        }
        if (obj instanceof ChemicalStackIngredient chem) {
            Component name = Component.literal("?");
            long amount = Math.max(0, chem.amount());
            try {
                for (var h : chem.ingredient().getChemicalHolders()) {
                    if (h != null) {
                        try {
                            Component comp = h.value().getTextComponent();
                            if (comp != null) {
                                name = comp;
                                break;
                            }
                        } catch (Throwable ignored) {
                        }
                        if (h.unwrapKey().isPresent()) {
                            name = Component.literal(h.unwrapKey().get().location().getPath());
                            break;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
            return Component.empty().append(name).append("×" + amount);
        }
        return Component.literal((cap.name == null ? "?" : cap.name) + "×1");
    }

    /** 配方需要、但结构里没有对应方向能力的接口种类（input=true 查 IN/BOTH；false 查 OUT/BOTH）。 */
    private static List<Component> missingPorts(
            Map<RecipeCapability<?>, List<Content>> contentsMap,
            Table<IO, RecipeCapability<?>, List<IRecipeHandler<?>>> table,
            IO io, boolean input) {
        List<Component> missing = new ArrayList<>();
        if (contentsMap == null || contentsMap.isEmpty()) {
            return missing;
        }
        for (var entry : contentsMap.entrySet()) {
            RecipeCapability<?> cap = entry.getKey();
            List<Content> contents = entry.getValue();
            if (cap == null || contents == null || contents.isEmpty()) {
                continue;
            }
            boolean has = hasHandler(table, io, cap) || hasHandler(table, IO.BOTH, cap);
            if (!has) {
                missing.add(portName(cap, input));
            }
        }
        return missing;
    }

    /** 只保留结构里有 IN/BOTH handler 的输入能力（用来忽略「缺该输入口」后比对其余材料）。 */
    private static Map<RecipeCapability<?>, List<Content>> reachableInputs(
            MBDRecipe recipe, Table<IO, RecipeCapability<?>, List<IRecipeHandler<?>>> table) {
        Map<RecipeCapability<?>, List<Content>> filtered = new LinkedHashMap<>();
        if (recipe.inputs == null) {
            return filtered;
        }
        for (var entry : recipe.inputs.entrySet()) {
            RecipeCapability<?> cap = entry.getKey();
            if (cap == null || entry.getValue() == null || entry.getValue().isEmpty()) {
                continue;
            }
            if (hasHandler(table, IO.IN, cap) || hasHandler(table, IO.BOTH, cap)) {
                filtered.put(cap, entry.getValue());
            }
        }
        return filtered;
    }

    private static boolean hasHandler(
            Table<IO, RecipeCapability<?>, List<IRecipeHandler<?>>> table, IO io, RecipeCapability<?> cap) {
        if (!table.contains(io, cap)) {
            return false;
        }
        List<IRecipeHandler<?>> handlers = table.get(io, cap);
        return handlers != null && !handlers.isEmpty();
    }

    private static Component portName(RecipeCapability<?> cap, boolean input) {
        String kind;
        if (cap instanceof ItemRecipeCapability) {
            kind = "item";
        } else if (cap instanceof FluidRecipeCapability) {
            kind = "fluid";
        } else if (cap instanceof MekanismChemicalRecipeCapability) {
            kind = "chemical";
        } else if (cap instanceof ForgeEnergyRecipeCapability) {
            kind = "energy";
        } else {
            return cap.getTraslateComponent();
        }
        return Component.translatable("gui.new_horizoncore.port."
                + (input ? "in" : "out") + "." + kind);
    }
}
