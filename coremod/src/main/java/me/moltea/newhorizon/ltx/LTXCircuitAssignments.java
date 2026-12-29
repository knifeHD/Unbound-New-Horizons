package me.moltea.newhorizon.ltx;

import com.lowdragmc.mbd2.api.recipe.MBDRecipeType;
import liedge.limacore.recipe.LimaCustomRecipe;
import liedge.limacore.recipe.ingredient.LimaSizedFluidIngredient;
import liedge.limacore.recipe.ingredient.LimaSizedItemIngredient;
import liedge.limacore.recipe.result.FluidResult;
import liedge.limacore.recipe.result.ItemResult;
import me.moltea.newhorizon.NewHorizonCore;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.crafting.FluidIngredient;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 给 LTX 两台机器的配方分配编程电路号（与 MBD2 {@code CircuitAssignments} 同一套“抢料冲突”模型）。
 *
 * <p>覆盖配方类型：{@code ltxi:assembling}（电路芯片装配机）与
 * {@code ltxi:fabricating}（精英电路芯片自动装配机；以及共用该类型的手动装配机，
 * 手动装配机由玩家在网格里点选配方，不受电路号限制，只给 JEI 标号）。</p>
 *
 * <p><b>2026-12-20 重写</b>：此前只收 {@code LTXIRecipe}，导致直接继承 {@code LimaCustomRecipe} 的
 * {@code FabricatingRecipe} 全部漏收（编号 0 -> 机器侧一律放行）；冲突图只看“材料种类有交集”，
 * 一个远离实际配方的交集就会把大量配方挤到同一档。现在：</p>
 * <ul>
 *   <li>收全部 {@link LimaCustomRecipe}（含 FabricatingRecipe）；</li>
 *   <li>按“带数量的材料池互相能否凑齐”判定抢料冲突，DSATUR 染色；</li>
 *   <li>缓存按 {@link RecipeManager} 身份隔离，客户端/服务端各算各的；</li>
 *   <li>同号自检把任何仍可互相抢料的同号对列为严重警告。</li>
 * </ul>
 */
public final class LTXCircuitAssignments {

    private static final ResourceLocation ID_ASSEMBLING = ResourceLocation.fromNamespaceAndPath("ltxi", "assembling");
    private static final ResourceLocation ID_FABRICATING = ResourceLocation.fromNamespaceAndPath("ltxi", "fabricating");

    /** 每个 RecipeManager 一份类型→表；IdentityHashMap 避免双端/换服互相覆盖。 */
    private static final Map<RecipeManager, Map<RecipeType<?>, Table>> CACHE = new IdentityHashMap<>();

    private LTXCircuitAssignments() {
    }

    public static boolean isSupportedType(RecipeType<?> type) {
        if (type == null) {
            return false;
        }
        try {
            ResourceLocation key = BuiltInRegistries.RECIPE_TYPE.getKey(type);
            return ID_ASSEMBLING.equals(key) || ID_FABRICATING.equals(key);
        } catch (Throwable t) {
            return false;
        }
    }

    /** 查询 LTX 配方被分配的电路号（0 = 未收录/未分配；选了电路号时调用方必须当作拦截）。 */
    public static int numberOf(RecipeType<?> type, RecipeHolder<?> holder, RecipeManager manager) {
        if (type == null || holder == null || manager == null || !isSupportedType(type)) {
            return 0;
        }
        synchronized (CACHE) {
            int gen = MBDRecipeType.getLookupGeneration();
            Map<RecipeType<?>, Table> byType = CACHE.computeIfAbsent(manager, k -> new HashMap<>());
            Table t = byType.get(type);
            if (t != null && t.generation == gen) {
                return t.lookup(holder);
            }
            t = build(type, manager, gen);
            if (t == null) {
                return 0;
            }
            byType.put(type, t);
            return t.lookup(holder);
        }
    }

    private record Need(long count, Set<String> keys) {
    }

    private record Entry(ResourceLocation id, Recipe<?> recipe, Set<String> in, Set<String> out,
                         List<Need> pool) {
    }

    private static final class Table {
        final int generation;
        final RecipeManager manager;
        final int count;
        final int colors;
        final String tier;
        final Map<ResourceLocation, Integer> byId;
        final Map<Recipe<?>, Integer> byInstance;

        Table(int generation, RecipeManager manager, int count, int colors, String tier,
              Map<ResourceLocation, Integer> byId, Map<Recipe<?>, Integer> byInstance) {
            this.generation = generation;
            this.manager = manager;
            this.count = count;
            this.colors = colors;
            this.tier = tier;
            this.byId = byId;
            this.byInstance = byInstance;
        }

        int lookup(RecipeHolder<?> holder) {
            if (holder == null) {
                return 0;
            }
            if (holder.id() != null) {
                Integer v = byId.get(holder.id());
                if (v != null) {
                    return v;
                }
            }
            Integer v = byInstance.get(holder.value());
            return v == null ? 0 : v;
        }
    }

    private static Table build(RecipeType<?> type, RecipeManager manager, int generation) {
        final List<RecipeHolder<?>> raw;
        try {
            @SuppressWarnings({"unchecked", "rawtypes"})
            List<RecipeHolder<?>> list = (List) manager.getAllRecipesFor((RecipeType) type);
            raw = list;
        } catch (Throwable t) {
            NewHorizonCore.LOG.error("[NH-Circuit] 读取 LTX 配方失败 type={}", type, t);
            return null;
        }
        final String typeName = String.valueOf(BuiltInRegistries.RECIPE_TYPE.getKey(type));
        final List<Entry> entries = new ArrayList<>();
        for (RecipeHolder<?> holder : raw) {
            if (holder == null || !(holder.value() instanceof LimaCustomRecipe<?> recipe)) {
                continue;
            }
            entries.add(new Entry(holder.id(), recipe, materialKeysIn(recipe), materialKeysOut(recipe),
                    needsIn(recipe)));
        }
        entries.sort((a, b) -> {
            String ia = a.id == null ? "" : a.id.toString();
            String ib = b.id == null ? "" : b.id.toString();
            return ia.compareTo(ib);
        });

        final int n = entries.size();
        Map<ResourceLocation, Integer> byId = new HashMap<>();
        Map<Recipe<?>, Integer> byInstance = new IdentityHashMap<>();
        if (n == 0) {
            NewHorizonCore.LOG.info("[NH-Circuit] LTX {} 配方 0 条 -> 0 色（-)", typeName);
            return new Table(generation, manager, 0, 0, "-", byId, byInstance);
        }

        boolean[] hijack = buildHijackMatrix(entries);
        int[] color = colorGraph(n, hijack);
        applyPinFollow(typeName, entries, hijack, color);
        int k = maxOf(color);
        boolean overflow = k > LTXCircuitHolder.MAX;
        NewHorizonCore.LOG.info("[NH-Circuit] LTX {} 抢料冲突色数={}（n={}，边=带数量可凑齐）", typeName, k, n);
        auditGroups(typeName, entries, hijack, color);

        for (int i = 0; i < n; i++) {
            Entry e = entries.get(i);
            int c = effectiveColor(typeName, e, color[i]);
            if (e.id != null) {
                byId.put(e.id, c);
            }
            byInstance.put(e.recipe, c);
        }
        if (overflow) {
            NewHorizonCore.LOG.warn("[NH-Circuit] LTX {} 抢料冲突需要 {} 色 > 32，超出部分已并入 32 号（见下方自检）", typeName, k);
        }
        logTable(typeName, entries, color, k, overflow ? "H+overflow" : "H");
        return new Table(generation, manager, n, k, overflow ? "H+overflow" : "H", byId, byInstance);
    }

    // ── 固定编号（2026-12-27 用户定：科研控与计算集成电脑 = 机箱编号 +1）──
    private static final String PIN_TYPE = "ltxi:fabricating";
    private static final String PIN_TARGET_ID = "kubejs:fabricating/space_research_computer";
    private static final String PIN_BASE_ID = "kubejs:fabricating/advanced_computer_chassis";
    /** 2026-12-27：HV 自动驾驶火箭电脑固定 33 号（33 号从自动染色溢出里腾出，专给它）。 */
    private static final String PIN33_ID = "kubejs:fabricating/module_autopilot_computer_hv";
    /** 自动染色超过此号（含 33 本身）全部并入 32 号溢出桶；33 号只留给 PIN33_ID。 */
    private static final int OVERFLOW_BUCKET = 32;

    private static boolean isPinned33(String typeName, Entry e) {
        return PIN_TYPE.equals(typeName) && e.id != null && PIN33_ID.equals(e.id.toString());
    }

    /** 原始 DSATUR 颜色 → 实际电路号：>32 的全部并 32 号；固定 33 号的配方保留 33。 */
    private static int effectiveColor(String typeName, Entry e, int raw) {
        if (isPinned33(typeName, e) && raw == LTXCircuitHolder.MAX) {
            return LTXCircuitHolder.MAX;
        }
        return raw > OVERFLOW_BUCKET ? OVERFLOW_BUCKET : raw;
    }

    /** 把目标配方的染色改成「基准配方色 +1」（若该色与目标配方的冲突邻居同色则继续 +1 找空位）。 */
    private static void applyPinFollow(String typeName, List<Entry> entries, boolean[] hijack, int[] color) {
        if (!PIN_TYPE.equals(typeName)) {
            return;
        }
        int n = entries.size();
        // HV 自动驾驶火箭电脑固定 33 号（其他配方的 raw 33+ 会被 effectiveColor 并入 32 号）
        for (int i = 0; i < n; i++) {
            Entry e = entries.get(i);
            if (isPinned33(typeName, e)) {
                int old = color[i];
                color[i] = LTXCircuitHolder.MAX;
                NewHorizonCore.LOG.info("[NH-Circuit] 固定编号：{} = {} 号（原自动色 {}）",
                        PIN33_ID, LTXCircuitHolder.MAX, old);
                break;
            }
        }
        int base = -1;
        int tgt = -1;
        for (int i = 0; i < n; i++) {
            ResourceLocation id = entries.get(i).id;
            if (id == null) {
                continue;
            }
            String s = id.toString();
            if (PIN_BASE_ID.equals(s)) {
                base = i;
            } else if (PIN_TARGET_ID.equals(s)) {
                tgt = i;
            }
        }
        if (base < 0 || tgt < 0) {
            return;
        }
        int b = color[base];
        if (b <= 0) {
            return;
        }
        int desired = Math.min(b + 1, LTXCircuitHolder.MAX);
        while (desired <= LTXCircuitHolder.MAX) {
            boolean clash = false;
            for (int j = 0; j < n; j++) {
                if (j != tgt && color[j] == desired && hasEdge(hijack, n, tgt, j)) {
                    clash = true;
                    break;
                }
            }
            if (!clash) {
                int old = color[tgt];
                color[tgt] = desired;
                NewHorizonCore.LOG.info("[NH-Circuit] 固定编号：{} 跟随 {}（{} 号 → {} 号）",
                        PIN_TARGET_ID, PIN_BASE_ID, b, desired);
                return;
            }
            desired++;
        }
        NewHorizonCore.LOG.warn("[NH-Circuit] 固定编号失败：{} 无法取 {}（基准 {} 号）的 +1 位置，保留自动色 {}",
                PIN_TARGET_ID, PIN_BASE_ID, b, color[tgt]);
    }

    // ── 抢料矩阵 / 最大流 ──────────────────────────────────────

    private static boolean[] buildHijackMatrix(List<Entry> entries) {
        int n = entries.size();
        int pairs = n * (n - 1) / 2;
        boolean[] edge = new boolean[pairs];
        for (int i = 0; i < n; i++) {
            Entry a = entries.get(i);
            for (int j = i + 1; j < n; j++) {
                Entry b = entries.get(j);
                boolean e = canSatisfy(a.pool, b.pool) || canSatisfy(b.pool, a.pool);
                if (!e && !Collections.disjoint(a.out, b.out)) {
                    e = !Collections.disjoint(a.in, b.in);
                }
                edge[pairIndex(n, i, j)] = e;
            }
        }
        return edge;
    }

    private static boolean canSatisfy(List<Need> available, List<Need> requirements) {
        int m = requirements.size();
        if (m == 0) {
            return true;
        }
        if (available.isEmpty()) {
            return false;
        }
        long totalAvail = 0;
        for (Need a : available) {
            totalAvail += a.count;
        }
        long totalReq = 0;
        for (Need r : requirements) {
            totalReq += r.count;
        }
        if (totalAvail < totalReq) {
            return false;
        }
        return flowSatisfy(available, requirements);
    }

    private static boolean flowSatisfy(List<Need> pool, List<Need> reqs) {
        int n = pool.size();
        int m = reqs.size();
        int s = n + m;
        int t = s + 1;
        long[][] cap = new long[t + 1][t + 1];
        long need = 0;
        for (int i = 0; i < n; i++) {
            cap[s][i] = Math.max(0, pool.get(i).count);
        }
        for (int j = 0; j < m; j++) {
            long d = Math.max(0, reqs.get(j).count);
            need += d;
            cap[n + j][t] = d;
            if (d <= 0) {
                continue;
            }
            Set<String> keys = reqs.get(j).keys;
            if (keys.isEmpty()) {
                return false;
            }
            for (int i = 0; i < n; i++) {
                if (pool.get(i).count > 0 && intersects(pool.get(i).keys, keys)) {
                    cap[i][n + j] = Long.MAX_VALUE / 4;
                }
            }
        }
        if (need <= 0) {
            return true;
        }
        long flow = 0;
        int nodes = t + 1;
        int[] parent = new int[nodes];
        while (true) {
            Arrays.fill(parent, -1);
            parent[s] = s;
            int[] queue = new int[nodes];
            int head = 0, tail = 0;
            queue[tail++] = s;
            while (head < tail && parent[t] == -1) {
                int u = queue[head++];
                for (int v = 0; v < nodes; v++) {
                    if (parent[v] == -1 && cap[u][v] > 0) {
                        parent[v] = u;
                        queue[tail++] = v;
                        if (v == t) {
                            break;
                        }
                    }
                }
            }
            if (parent[t] == -1) {
                break;
            }
            long aug = Long.MAX_VALUE;
            for (int v = t; v != s; v = parent[v]) {
                aug = Math.min(aug, cap[parent[v]][v]);
            }
            for (int v = t; v != s; v = parent[v]) {
                int u = parent[v];
                cap[u][v] -= aug;
                cap[v][u] += aug;
            }
            flow += aug;
            if (flow >= need) {
                return true;
            }
        }
        return flow >= need;
    }

    private static boolean intersects(Set<String> a, Set<String> b) {
        if (a == null || b == null || a.isEmpty() || b.isEmpty()) {
            return false;
        }
        if (a.size() > b.size()) {
            Set<String> tmp = a;
            a = b;
            b = tmp;
        }
        for (String s : a) {
            if (b.contains(s)) {
                return true;
            }
        }
        return false;
    }

    // ── DSATUR 染色 ────────────────────────────────────────────

    private static int pairIndex(int n, int i, int j) {
        return i * (2 * n - i - 1) / 2 + (j - i - 1);
    }

    private static boolean hasEdge(boolean[] edge, int n, int i, int j) {
        if (i == j) {
            return false;
        }
        int a = Math.min(i, j);
        int b = Math.max(i, j);
        return edge[pairIndex(n, a, b)];
    }

    private static int[] colorGraph(int n, boolean[] edge) {
        final int[] color = new int[n];
        final int[] satCount = new int[n];
        final boolean[][] used = new boolean[n][n + 2];
        final int[] degree = new int[n];
        for (int i = 0; i < n; i++) {
            int d = 0;
            for (int j = 0; j < n; j++) {
                if (hasEdge(edge, n, i, j)) {
                    d++;
                }
            }
            degree[i] = d;
        }
        int colored = 0;
        while (colored < n) {
            int pick = -1;
            for (int v = 0; v < n; v++) {
                if (color[v] != 0) {
                    continue;
                }
                if (pick == -1
                        || satCount[v] > satCount[pick]
                        || (satCount[v] == satCount[pick] && degree[v] > degree[pick])) {
                    pick = v;
                }
            }
            int c = 1;
            while (c <= n + 1 && used[pick][c]) {
                c++;
            }
            color[pick] = c;
            colored++;
            for (int u = 0; u < n; u++) {
                if (color[u] == 0 && hasEdge(edge, n, pick, u) && !used[u][c]) {
                    used[u][c] = true;
                    satCount[u]++;
                }
            }
        }
        return color;
    }

    private static int maxOf(int[] color) {
        int k = 0;
        for (int c : color) {
            k = Math.max(k, c);
        }
        return k;
    }

    // ── LTX 配方材料 ───────────────────────────────────────────

    private static List<Need> needsIn(LimaCustomRecipe<?> recipe) {
        List<Need> out = new ArrayList<>();
        try {
            for (LimaSizedItemIngredient ing : recipe.getItemIngredients()) {
                if (ing == null) {
                    continue;
                }
                Set<String> keys = new HashSet<>();
                collectItem(ing.getIngredient(), keys);
                out.add(new Need(Math.max(0, ing.getSize()), keys));
            }
        } catch (Throwable ignored) {
        }
        try {
            for (LimaSizedFluidIngredient ing : recipe.getFluidIngredients()) {
                if (ing == null) {
                    continue;
                }
                Set<String> keys = new HashSet<>();
                collectFluid(ing.getIngredient(), keys);
                out.add(new Need(Math.max(0, ing.getSize()), keys));
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static Set<String> materialKeysIn(LimaCustomRecipe<?> recipe) {
        Set<String> keys = new HashSet<>();
        for (Need need : needsIn(recipe)) {
            keys.addAll(need.keys);
        }
        return keys;
    }

    private static Set<String> materialKeysOut(LimaCustomRecipe<?> recipe) {
        Set<String> keys = new HashSet<>();
        try {
            for (ItemResult res : recipe.getItemResults()) {
                ItemStack stack = res.getMaxStack();
                if (stack != null && !stack.isEmpty()) {
                    keys.add("item:" + BuiltInRegistries.ITEM.getKey(stack.getItem()));
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            for (FluidResult res : recipe.getFluidResults()) {
                FluidStack stack = res.getMaxStack();
                if (stack != null && !stack.isEmpty()) {
                    keys.add("fluid:" + BuiltInRegistries.FLUID.getKey(stack.getFluid()));
                }
            }
        } catch (Throwable ignored) {
        }
        return keys;
    }

    private static void collectItem(Ingredient ingredient, Set<String> out) {
        if (ingredient == null) {
            out.add("item-unknown");
            return;
        }
        int before = out.size();
        try {
            for (ItemStack st : ingredient.getItems()) {
                if (st != null && !st.isEmpty()) {
                    out.add("item:" + BuiltInRegistries.ITEM.getKey(st.getItem()));
                }
            }
        } catch (Throwable ignored) {
        }
        if (out.size() == before) {
            try {
                for (var v : ingredient.getValues()) {
                    if (v == null) {
                        continue;
                    }
                    for (ItemStack st : v.getItems()) {
                        if (st != null && !st.isEmpty()) {
                            out.add("item:" + BuiltInRegistries.ITEM.getKey(st.getItem()));
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        if (out.size() == before) {
            out.add("item-unknown");
        }
    }

    private static void collectFluid(FluidIngredient ingredient, Set<String> out) {
        if (ingredient == null) {
            out.add("fluid-unknown");
            return;
        }
        int before = out.size();
        try {
            for (FluidStack st : ingredient.getStacks()) {
                if (st != null && !st.isEmpty()) {
                    out.add("fluid:" + BuiltInRegistries.FLUID.getKey(st.getFluid()));
                }
            }
        } catch (Throwable ignored) {
        }
        if (out.size() == before) {
            out.add("fluid-unknown");
        }
    }

    // ── 同号自检 / 日志 ────────────────────────────────────────

    private static void auditGroups(String typeName, List<Entry> entries, boolean[] edge, int[] color) {
        try {
            final int n = entries.size();
            int hardPairs = 0;
            List<String> samples = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                int ci = effectiveColor(typeName, entries.get(i), color[i]);
                for (int j = i + 1; j < n; j++) {
                    if (effectiveColor(typeName, entries.get(j), color[j]) != ci) {
                        continue;
                    }
                    if (hasEdge(edge, n, i, j)) {
                        hardPairs++;
                        if (samples.size() < 12) {
                            samples.add(entries.get(i).id + " <-> " + entries.get(j).id);
                        }
                    }
                }
            }
            if (hardPairs == 0) {
                NewHorizonCore.LOG.info("[NH-Circuit] LTX  {} 同号自检通过：同号配方之间不存在可互相抢料（含数量）对", typeName);
                return;
            }
            NewHorizonCore.LOG.warn("[NH-Circuit] ⚠ LTX {} 同号自检未过：{} 对同号配方可互相抢料（超过32号溢出）", typeName, hardPairs);
            for (String s : samples) {
                NewHorizonCore.LOG.warn("[NH-Circuit]     {}", s);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void logTable(String typeName, List<Entry> entries, int[] color, int colors, String tier) {
        try {
            NewHorizonCore.LOG.info("[NH-Circuit] LTX {} 配方 {} 条 -> {} 色（{} 档）", typeName, entries.size(), colors, tier);
            Map<Integer, List<String>> groups = new HashMap<>();
            for (int i = 0; i < entries.size() && i < color.length; i++) {
                int c = effectiveColor(typeName, entries.get(i), color[i]);
                groups.computeIfAbsent(c, x -> new ArrayList<>()).add(String.valueOf(entries.get(i).id));
            }
            for (int c = 1; c <= LTXCircuitHolder.MAX; c++) {
                List<String> ids = groups.get(c);
                if (ids == null || ids.isEmpty()) {
                    continue;
                }
                Collections.sort(ids);
                StringBuilder sb = new StringBuilder();
                sb.append("[NH-Circuit] LTX  #").append(c).append(" (").append(ids.size()).append("): ");
                for (String id : ids) {
                    if (sb.length() > 900) {
                        NewHorizonCore.LOG.info(sb.toString());
                        sb.setLength(0);
                        sb.append("[NH-Circuit] LTX     ");
                    }
                    sb.append(id).append(", ");
                }
                NewHorizonCore.LOG.info(sb.toString());
            }
        } catch (Throwable ignored) {
        }
    }
}
