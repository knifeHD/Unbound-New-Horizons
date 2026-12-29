package me.moltea.newhorizon.mbd.circuit;

import com.lowdragmc.mbd2.api.capability.recipe.RecipeCapability;
import com.lowdragmc.mbd2.api.recipe.MBDRecipe;
import com.lowdragmc.mbd2.api.recipe.MBDRecipeType;
import com.lowdragmc.mbd2.api.recipe.content.Content;
import me.moltea.newhorizon.NewHorizonCore;
import mekanism.api.chemical.Chemical;
import mekanism.api.recipes.ingredients.ChemicalStackIngredient;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.neoforge.common.crafting.SizedIngredient;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.crafting.SizedFluidIngredient;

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
 * 给所有 MBD2 配方自动分配编程电路号（每个配方类型独立编号 1..34）。
 *
 * <p><b>核心保证（“抢料冲突”模型，2026-12-20 重写）</b>：两条配方同号时，玩家摆出其中一条的
 * 原料（数量也刚好够），另一条绝不能也能开起来。判定方式不是“材料种类有交集”，而是直接做
 * 一次带数量的匹配：如果 B 的全部非 perTick 输入能从 A 的全部输入里凑齐（物品/流体/化学品
 * 各自带数量，标签按可取物品集合做二分匹配），则 B 能抢 A（有向）；任一方向能抢即连边，
 * 必须染不同号。这样 34 个号能覆盖绝大多数配方类型；溢出的情况在日志里明确报告。</p>
 *
 * <p>染色用确定性的 DSATUR 贪心，按配方 id 字典序建索引，重启/重载编号不变。</p>
 *
 * <p>结果按 {@link RecipeManager} 身份 + {@link MBDRecipeType#getLookupGeneration()} 双键缓存；
 * 客户端与服务端各有自己的 RecipeManager，绝不共用一张表（否则每次调用都会重建、
 * 甚至拿客户端配方编号去校验服务端机器）。</p>
 *
 * <p>编号同时写入配方对象本体的 {@link CircuitTagged} 字段（副本经复制继承），
 * 运行期优先读字段，查表只作为兼容兜底。</p>
 */
public final class CircuitAssignments {

    /**
     * 配方 JSON 的 {@code data.nh_circuit} 显式指定电路号（1..34）；另外内置两条固定号（见下）。
     * 2026-12-25：自动染色只把「一方输入能被另一方完全凑齐」判为冲突；但两条共享同一原料的配方
     * （如 硝酸/环己酮 共用氧气、环氧树脂/聚乙烯 共用乙烯+氧气）在机器里同时备齐原料时仍会抢方，
     * 需要把其中一条钉到单独的电路号上，避免同号互抢。
     * 直接改配方 JSON 会改变 KubeJS 自动生成的 recipe id 进而可能扰动其他配方的自动编号，
     * 所以内置规则按「产物 + 关键输入」精确命中，不动 KubeJS 配方 JSON / 其余配方号不变。
     */
    public static final String DATA_CIRCUIT = "nh_circuit";

    /**
     * 读取固定电路号：data 显式指定 > 方案 B 内置固定号；0=未指定/非法。
     * 2026-12-25 方案 B（保留自动编号，不动其他配方号）：只把「氧/乙烯/苯」冲突组与两组强冲突钉到 #5..#19。
     */
    private static int pinnedOf(MBDRecipe recipe) {
        try {
            if (recipe == null) {
                return 0;
            }
            if (recipe.data != null && recipe.data.contains(DATA_CIRCUIT)) {
                int v = recipe.data.getInt(DATA_CIRCUIT);
                if (v >= 1 && v <= MachineCircuit.MAX) {
                    return v;
                }
            }
            java.util.Set<String> in = materialKeys(recipe.inputs);
            java.util.Set<String> out = materialKeys(recipe.outputs);

            // ── 2026-12-25：初代火箭燃料合成机本体（高级装配机 unbound:advanced_assembling）──
            // 用户指定编程电路 #15（该机本体配方唯一，不影响其余配方编号）。
            if (out.contains("item:new_horizoncore:early_rocket_fuel_synthesizer")) {
                return 15;
            }

            // ── 已有固定（2026-12-25 第一轮，用户现场反馈的两处）──
            // 硝酸（氨 + 氧 → 硝酸）与环己酮共用氧气 → #3
            if (out.contains("fluid:kubejs:nitric_acid") && in.contains("fluid:kubejs:ammonia")) {
                return 3;
            }
            // 环氧树脂（树脂 + 乙烯 + 氧）与聚乙烯共用乙烯/氧气 → #4
            if (out.contains("fluid:kubejs:epoxy_resin")) {
                return 4;
            }

            // ── 2026-12-25：初代火箭燃料合成机 new_horizoncore:rocket_fuel_synthesis ──
            // 用户定稿：两条配方固定编号（煤油 #1、氢氧燃料 #2），互不抢号。
            // #1 煤油 RP-1（煤焦油 600 流体 + 氢 1500 化学品 → 火箭燃料 600 流体）
            if (out.contains("fluid:unbound:rocket_fuel") && in.contains("fluid:kubejs:coal_tar")) {
                return 1;
            }
            // #2 氢氧燃料（液氢 750 流体 + 液氧 250 流体 → 氢氧燃料 1000 流体）
            if (out.contains("fluid:kubejs:hydrolox")) {
                return 2;
            }

            // ── 方案 B：强冲突（共享≥2 种原料）──
            // #5 制氨（苯 250 + 氢 500 → 氨 500）vs 制环己烷（苯 500 + 氢 1500，留在 #1）
            if (out.contains("fluid:kubejs:ammonia") && in.contains("fluid:kubejs:benzene")
                    && in.contains("chem:mekanism:hydrogen")) {
                return 5;
            }
            // #6 镜面镀膜·活水银廉价版（活水银+玻璃瓶+铁粒 → ×4）vs 标准版（留在 #1）
            if (out.contains("item:unbound:mirror_coating") && in.contains("item:unbound:living_quicksilver")) {
                return 6;
            }

            // ── 方案 B：氧气组（原 9 条全在 #1，这里移走 8 条；环己酮留在 #1，互相不同号即不再互抢）──
            // #7 聚乙烯（乙烯 + 氧 → 液态聚乙烯）
            if (out.contains("fluid:kubejs:molten_polyethylene")) {
                return 7;
            }
            // #8 酚醛树脂（苯 + 氧 + 乙醛；原冲突度最高 14）
            if (out.contains("fluid:immersiveengineering:phenolic_resin")) {
                return 8;
            }
            // #9 乙醛（乙醇 + 氧）
            if (out.contains("fluid:immersiveengineering:acetaldehyde")) {
                return 9;
            }
            // #10 环己酮肟（环己酮 + 氨 + 氧）
            if (out.contains("fluid:kubejs:cyclohexanone_oxime")) {
                return 10;
            }
            // #11 钛氧化（TiCl4 + 氧 → 金红石 + 氯气）
            if (out.contains("fluid:mekanism:chlorine") && in.contains("fluid:kubejs:titanium_tetrachloride")) {
                return 11;
            }
            // #12 三氧化硫（氧 + 二氧化硫，灌注复制）
            if (out.contains("chem:mekanism:sulfur_trioxide")) {
                return 12;
            }
            // #13 二氧化氮（一氧化氮 + 氧，灌注复制）
            if (out.contains("chem:mekanismelements:nitrogen_dioxide")) {
                return 13;
            }
            // #14 一氧化氮（氨 + 氧，灌注复制）
            if (out.contains("chem:mekanismelements:nitric_oxide")) {
                return 14;
            }

            // ── 方案 B：乙烯组 ──
            // #15 四氟乙烯（乙烯 + 氢氟酸；制乙醇留在 #1、聚乙烯已 #7）
            if (out.contains("chem:unbound:tetrafluoroethylene")) {
                return 15;
            }

            // ── 方案 B：苯组（制环己烷留在 #1，其余 4 条移走）──
            // #16 PI 树脂（苯 + 乙烯流体）  注：输出为物品 kubejs:pi_resin
            if (out.contains("item:kubejs:pi_resin")) {
                return 16;
            }
            // #17 硝基苯（苯 + 硝酸）
            if (out.contains("fluid:kubejs:nitrobenzene")) {
                return 17;
            }
            // #18 暗水（荧光黑曜石粉 + 苯 → enderio 暗水）
            if (out.contains("fluid:enderio:fluid_liquid_darkness_still")) {
                return 18;
            }
            // #19 火水（火药 + 苯 → enderio 火水）
            if (out.contains("fluid:enderio:fluid_fire_water_still")) {
                return 19;
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }

    /** 配方产物是否包含指定流体（用于固定电路号规则判定）。 */
    private static boolean outputsFluid(MBDRecipe recipe, String fluidId) {
        try {
            return recipe != null && materialKeys(recipe.outputs).contains("fluid:" + fluidId);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 每个 RecipeManager 一份类型→表；IdentityHashMap 避免不同 manager 互相覆盖。 */
    private static final Map<RecipeManager, Map<MBDRecipeType, Table>> CACHE = new IdentityHashMap<>();
    /** 每个 RecipeManager 最近一次全量扫描的代际。 */
    private static final Map<RecipeManager, Integer> AUDITED = new IdentityHashMap<>();

    private CircuitAssignments() {
    }

    private record Need(long count, Set<String> keys) {
    }

    private record Entry(ResourceLocation id, MBDRecipe recipe, Set<String> in, Set<String> out,
                         List<Need> pool) {
    }

    private static final class Table {
        final int generation;
        final RecipeManager manager;
        final int count;
        final int colors;
        final String tier;
        final Map<ResourceLocation, Integer> byId;
        final Map<MBDRecipe, Integer> byInstance;
        final Map<String, Integer> bySig;

        Table(int generation, RecipeManager manager, int count, int colors, String tier,
              Map<ResourceLocation, Integer> byId, Map<MBDRecipe, Integer> byInstance, Map<String, Integer> bySig) {
            this.generation = generation;
            this.manager = manager;
            this.count = count;
            this.colors = colors;
            this.tier = tier;
            this.byId = byId;
            this.byInstance = byInstance;
            this.bySig = bySig;
        }

        int lookup(MBDRecipe recipe) {
            if (recipe == null) {
                return 0;
            }
            // 0) 配方 JSON 显式指定的固定号（data.nh_circuit）最高优先
            int pin = pinnedOf(recipe);
            if (pin > 0) {
                return pin;
            }
            // 0b) 配方本体携带的编号（包括 modifier/并行复制出来的副本）
            if (recipe instanceof CircuitTagged tagged && tagged.nh$getCircuitTag() > 0) {
                return tagged.nh$getCircuitTag();
            }
            // 1) 按配方 id
            if (recipe.id != null) {
                Integer v = byId.get(recipe.id);
                if (v != null) {
                    return v;
                }
            }
            // 2) 按对象身份
            Integer v = byInstance.get(recipe);
            if (v != null) {
                return v;
            }
            // 3) 兜底：材料种类签名
            Integer s = bySig.get(signatureOf(recipe));
            return s == null || s < 0 ? 0 : s;
        }
    }

    /** 材料种类签名（用于兜底查找，不含数量/时长）。 */
    private static String signatureOf(MBDRecipe recipe) {
        try {
            List<String> in = new ArrayList<>(materialKeys(recipe.inputs));
            List<String> out = new ArrayList<>(materialKeys(recipe.outputs));
            Collections.sort(in);
            Collections.sort(out);
            return String.join(",", in) + "=>" + String.join(",", out);
        } catch (Throwable t) {
            return "?";
        }
    }

    /** 查询某配方被分配的电路号（0 = 未收录/未分配）。 */
    public static int numberOf(MBDRecipeType type, MBDRecipe recipe, RecipeManager manager) {
        if (type == null || recipe == null || manager == null || type == MBDRecipeType.DUMMY) {
            return 0;
        }
        synchronized (CACHE) {
            int gen = MBDRecipeType.getLookupGeneration();
            auditAllTypes(manager, gen);
            Map<MBDRecipeType, Table> byType = CACHE.computeIfAbsent(manager, k -> new HashMap<>());
            Table t = byType.get(type);
            if (t != null && t.generation == gen) {
                return t.lookup(recipe);
            }
            t = build(type, manager, gen);
            if (t != null) {
                byType.put(type, t);
                return t.lookup(recipe);
            }
            return 0;
        }
    }

    /** 每个 (RecipeManager, 代际) 只做一次全类型扫描并打日志。 */
    private static void auditAllTypes(RecipeManager manager, int gen) {
        Integer prev = AUDITED.get(manager);
        if (prev != null && prev == gen) {
            return;
        }
        AUDITED.put(manager, gen);
        try {
            int total = 0;
            int built = 0;
            List<String> empty = new ArrayList<>();
            Map<MBDRecipeType, Table> byType = CACHE.computeIfAbsent(manager, k -> new HashMap<>());
            for (RecipeType<?> rt : BuiltInRegistries.RECIPE_TYPE) {
                if (rt instanceof MBDRecipeType mt && mt != MBDRecipeType.DUMMY) {
                    total++;
                    Table t = byType.get(mt);
                    if (t == null || t.generation != gen) {
                        t = build(mt, manager, gen);
                        if (t != null) {
                            byType.put(mt, t);
                            built++;
                        }
                    }
                    if (t != null && t.count == 0) {
                        empty.add(String.valueOf(mt));
                    }
                }
            }
            NewHorizonCore.LOG.info("[NH-Circuit] 注册表扫描({}): MBD 配方类型 {} 个，本次索引 {} 个，0 配方类型: {}",
                    sideOf(manager), total, built, empty.isEmpty() ? "无" : empty);
        } catch (Throwable t) {
            NewHorizonCore.LOG.warn("[NH-Circuit] 扫描注册表 MBD 配方类型失败", t);
        }
    }

    /** 判断该 RecipeManager 属于服务端还是客户端（不直接引用客户端类，避免专用服务端加载失败）。 */
    private static String sideOf(RecipeManager manager) {
        try {
            var server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
            if (server != null && server.getRecipeManager() == manager) {
                return "server";
            }
            return server == null ? "client-only" : "client";
        } catch (Throwable t) {
            return "unknown";
        }
    }

    private static Table build(MBDRecipeType type, RecipeManager manager, int generation) {
        final List<RecipeHolder<MBDRecipe>> raw;
        try {
            @SuppressWarnings({"unchecked", "rawtypes"})
            List<RecipeHolder<MBDRecipe>> list = (List) manager.getAllRecipesFor((RecipeType) type);
            raw = list;
        } catch (Throwable t) {
            NewHorizonCore.LOG.error("[NH-Circuit] 读取配方失败 type={}", type, t);
            return null;
        }

        final List<Entry> entries = new ArrayList<>();
        for (RecipeHolder<MBDRecipe> holder : raw) {
            if (holder == null || holder.value() == null) {
                continue;
            }
            MBDRecipe recipe = holder.value();
            ResourceLocation id = holder.id() != null ? holder.id() : recipe.id;
            entries.add(new Entry(id, recipe, materialKeys(recipe.inputs), materialKeys(recipe.outputs),
                    needsOf(recipe.inputs)));
        }
        entries.sort((a, b) -> {
            String ia = a.id == null ? "" : a.id.toString();
            String ib = b.id == null ? "" : b.id.toString();
            return ia.compareTo(ib);
        });

        final int n = entries.size();
        Map<ResourceLocation, Integer> byId = new HashMap<>();
        Map<MBDRecipe, Integer> byInstance = new IdentityHashMap<>();
        Map<String, Integer> bySig = new HashMap<>();
        if (n == 0) {
            logTable(type, entries, new int[0], 0, "-");
            return new Table(generation, manager, 0, 0, "-", byId, byInstance, bySig);
        }

        boolean[] hijack = buildHijackMatrix(entries);
        int[] color = colorGraph(n, hijack);
        // 2026-12-25：应用 data.nh_circuit 固定电路号（只改被固定配方自己的号，不影响其余配方编号）
        int pinnedCount = 0;
        boolean[] pinned = new boolean[n];
        for (int i = 0; i < n; i++) {
            int pin = pinnedOf(entries.get(i).recipe);
            if (pin > 0) {
                if (color[i] != pin) {
                    NewHorizonCore.LOG.info("[NH-Circuit] {} 固定电路号：{} 自动#{} → 指定#{}",
                            type, entries.get(i).id, color[i], pin);
                }
                color[i] = pin;
                pinned[i] = true;
                pinnedCount++;
            }
        }
        if (pinnedCount > 0) {
            NewHorizonCore.LOG.info("[NH-Circuit] {} 共 {} 条配方按 data.{} 固定电路号",
                    type, pinnedCount, DATA_CIRCUIT);
        }
        // 2026-12-27：固定号落位后的防冲突修正（用户铁律：同电路号内不得出现「一份材料能开两条配方」的互抢）
        // 固定号是用户指定的优先级最高；若某未固定配方恰好被自动染到同一号且与固定配方存在抢料边，
        // 把它挪到不与该号任何配方互抢的最小编号。
        int rescued = 0;
        for (int i = 0; i < n; i++) {
            if (pinned[i]) {
                continue;
            }
            final int want = color[i];
            boolean clash = false;
            for (int j = 0; j < n; j++) {
                if (j != i && pinned[j] && color[j] == want && hasEdge(hijack, n, i, j)) {
                    clash = true;
                    break;
                }
            }
            if (!clash) {
                continue;
            }
            int newC = -1;
            for (int c = 1; c <= MachineCircuit.MAX; c++) {
                if (c == want) {
                    continue;
                }
                boolean ok = true;
                for (int j = 0; j < n; j++) {
                    if (j != i && color[j] == c && hasEdge(hijack, n, i, j)) {
                        ok = false;
                        break;
                    }
                }
                if (ok) {
                    newC = c;
                    break;
                }
            }
            if (newC > 0) {
                NewHorizonCore.LOG.info("[NH-Circuit] 固定号防冲突改号：{} 自动#{} → 避让#{}（与固定号配方同号可互抢）",
                        entries.get(i).id, want, newC);
                color[i] = newC;
                rescued++;
            } else {
                NewHorizonCore.LOG.error("[NH-Circuit][严重] 固定号防冲突失败：{} 与固定号电路#{} 可互抢，且 1..{} 已无空闲无冲突编号",
                        entries.get(i).id, want, MachineCircuit.MAX);
            }
        }
        if (rescued > 0) {
            NewHorizonCore.LOG.info("[NH-Circuit] {} 固定号防冲突：已为 {} 条未固定配方改号避让", type, rescued);
        }
        // 两个固定号配方若互相可抢料（双方都是用户指定，不能自动挪）：显式报错，必须人工改号
        for (int i = 0; i < n; i++) {
            if (!pinned[i]) {
                continue;
            }
            for (int j = i + 1; j < n; j++) {
                if (pinned[j] && color[j] == color[i] && hasEdge(hijack, n, i, j)) {
                    NewHorizonCore.LOG.error("[NH-Circuit][严重] 两个固定号配方电路#{} 可互抢：{} <-> {}（请人工改号）",
                            color[i], entries.get(i).id, entries.get(j).id);
                }
            }
        }
        int k = maxOf(color);
        boolean overflow = k > MachineCircuit.MAX;
        NewHorizonCore.LOG.info("[NH-Circuit] {} 抢料冲突色数={}（n={}，边=带数量可凑齐）",
                type, k, n);
        auditGroups(type, entries, hijack, color);

        int idMismatch = 0;
        for (int i = 0; i < n; i++) {
            int c = Math.min(color[i], MachineCircuit.MAX);
            Entry e = entries.get(i);
            if (e.id != null) {
                byId.put(e.id, c);
            }
            ResourceLocation rid = e.recipe.id;
            if (rid != null) {
                byId.put(rid, c);
                if (e.id != null && !rid.equals(e.id)) {
                    idMismatch++;
                }
            }
            byInstance.put(e.recipe, c);
            if (e.recipe instanceof CircuitTagged tagged) {
                tagged.nh$setCircuitTag(c);
            }
            String sig = signatureOf(e.recipe);
            Integer prev = bySig.putIfAbsent(sig, c);
            if (prev != null && prev != c) {
                bySig.put(sig, -1);
            }
        }
        if (idMismatch > 0) {
            NewHorizonCore.LOG.info("[NH-Circuit] {} 有 {}/{} 条配方 recipe.id 与 holder.id 不同（已双键收录）",
                    type, idMismatch, n);
        }
        if (overflow) {
            NewHorizonCore.LOG.warn("[NH-Circuit] type={} 抢料冲突需要 {} 色 > 34，超出部分已并入 34 号（仍会在下方自检列出）",
                    type, k);
        }
        logTable(type, entries, color, k, overflow ? "H+overflow" : "H");
        // 2026-12-25：同号「共享输入材料」冲突扫描（用户口径：两条配方有相同材料却同一电路号，机器同时备料会互抢）
        auditSharedInputs(type, entries, color);
        return new Table(generation, manager, n, k, overflow ? "H+overflow" : "H", byId, byInstance, bySig);
    }

    // ── 抢料矩阵：B 的全部非 perTick 输入能否从 A 的输入里按数量凑齐 ──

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
                    // 同产物且输入种类有交集时也分开，避免同号并产出归属含糊
                    e = !Collections.disjoint(a.in, b.in);
                }
                edge[pairIndex(n, i, j)] = e;
            }
        }
        return edge;
    }

    /**
     * 返回是否能用 {@code available} 里的材料按数量凑齐 {@code requirements} 的全部需求。
     * 每种 capability 的 Content 已展开为可接受材料键集合 + 数量，标签/多选一用二分图最大流判定。
     */
    private static boolean canSatisfy(List<Need> available, List<Need> requirements) {
        int n = available.size();
        int m = requirements.size();
        if (m == 0) {
            return true;
        }
        if (n == 0) {
            return false;
        }
        // 快速剪枝：总量不足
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
        // 每种 cap 前缀分开匹配（item:/fluid:/chem:）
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

    /** 提取某侧（inputs）的非 perTick、非能量需求列表。 */
    private static List<Need> needsOf(Map<RecipeCapability<?>, List<Content>> map) {
        List<Need> out = new ArrayList<>();
        if (map == null) {
            return out;
        }
        for (Map.Entry<RecipeCapability<?>, List<Content>> e : map.entrySet()) {
            RecipeCapability<?> cap = e.getKey();
            List<Content> contents = e.getValue();
            if (cap == null || contents == null) {
                continue;
            }
            String capName = cap.name == null ? "" : cap.name;
            if (isEnergyCap(capName)) {
                continue;
            }
            for (Content content : contents) {
                if (content == null || content.perTick || content.content == null) {
                    continue;
                }
                Need need = needOf(capName, content.content);
                if (need != null) {
                    out.add(need);
                }
            }
        }
        return out;
    }

    private static Need needOf(String capName, Object obj) {
        if (obj instanceof SizedIngredient sized) {
            return new Need(Math.max(0, sized.count()), itemKeys(sized.ingredient()));
        }
        if (obj instanceof SizedFluidIngredient sizedFluid) {
            return new Need(Math.max(0, sizedFluid.amount()), fluidKeys(sizedFluid));
        }
        if (obj instanceof ChemicalStackIngredient chem) {
            return new Need(Math.max(0, chem.amount()), chemKeys(chem));
        }
        Set<String> keys = new HashSet<>();
        keys.add(capName + ":" + stableRaw(capName, obj));
        return new Need(1, keys);
    }

    private static Set<String> itemKeys(Ingredient ingredient) {
        Set<String> keys = new HashSet<>();
        if (ingredient == null) {
            keys.add("item-unknown");
            return keys;
        }
        try {
            for (ItemStack st : ingredient.getItems()) {
                if (st != null && !st.isEmpty()) {
                    keys.add("item:" + BuiltInRegistries.ITEM.getKey(st.getItem()));
                }
            }
        } catch (Throwable ignored) {
        }
        if (keys.isEmpty()) {
            keys.add("item-unknown");
        }
        return keys;
    }

    private static Set<String> fluidKeys(SizedFluidIngredient sized) {
        Set<String> keys = new HashSet<>();
        try {
            for (FluidStack st : sized.getFluids()) {
                if (st != null && !st.isEmpty()) {
                    keys.add("fluid:" + BuiltInRegistries.FLUID.getKey(st.getFluid()));
                }
            }
        } catch (Throwable ignored) {
        }
        if (keys.isEmpty()) {
            try {
                for (FluidStack st : sized.ingredient().getStacks()) {
                    if (st != null && !st.isEmpty()) {
                        keys.add("fluid:" + BuiltInRegistries.FLUID.getKey(st.getFluid()));
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        if (keys.isEmpty()) {
            keys.add("fluid-unknown");
        }
        return keys;
    }

    private static Set<String> chemKeys(ChemicalStackIngredient chem) {
        Set<String> keys = new HashSet<>();
        try {
            List<Holder<Chemical>> holders = chem.ingredient().getChemicalHolders();
            for (Holder<Chemical> h : holders) {
                if (h == null) {
                    continue;
                }
                ResourceLocation key = h.unwrapKey().map(k -> k.location()).orElse(null);
                if (key != null) {
                    keys.add("chem:" + key);
                }
            }
        } catch (Throwable ignored) {
        }
        if (keys.isEmpty()) {
            keys.add("chem-unknown");
        }
        return keys;
    }

    // ── DSATUR 染色 ──────────────────────────────────────────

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

    // ── 同号共享材料冲突扫描（2026-12-25）─────────────────────

    /**
     * 用户口径的「相似配方冲突」：同电路号组内，两条配方的输入材料（物品/流体/化学品，标签已展开）
     * 有交集即算冲突（不限数量是否够互相凑齐——机器里同时备着两种原料时两条都能匹配，先命中者抢料）。
     * 只打日志、不改编号（固定号由 data.nh_circuit / 内置规则处理）。
     */
    private static void auditSharedInputs(MBDRecipeType type, List<Entry> entries, int[] color) {
        try {
            final int n = entries.size();
            Map<Integer, List<Integer>> groups = new HashMap<>();
            for (int i = 0; i < n; i++) {
                groups.computeIfAbsent(Math.min(color[i], MachineCircuit.MAX), x -> new ArrayList<>()).add(i);
            }
            int totalPairs = 0;
            List<String> lines = new ArrayList<>();
            java.util.Set<String> seenPairs = new java.util.HashSet<>();
            for (Map.Entry<Integer, List<Integer>> ge : groups.entrySet()) {
                List<Integer> idx = ge.getValue();
                if (idx == null || idx.size() < 2) {
                    continue;
                }
                Collections.sort(idx);
                for (int a = 0; a < idx.size(); a++) {
                    for (int b = a + 1; b < idx.size(); b++) {
                        Entry ea = entries.get(idx.get(a));
                        Entry eb = entries.get(idx.get(b));
                        if (ea.in == null || eb.in == null || ea.in.isEmpty() || eb.in.isEmpty()) {
                            continue;
                        }
                        List<String> shared = new ArrayList<>();
                        for (String k : ea.in) {
                            if (k == null || k.endsWith("-unknown")) {
                                continue;
                            }
                            if (eb.in.contains(k)) {
                                shared.add(k);
                            }
                        }
                        if (shared.isEmpty()) {
                            continue;
                        }
                        Collections.sort(shared);
                        totalPairs++;
                        String pairKey = ge.getKey() + "|" + ea.id + "|" + eb.id + "|" + shared;
                        if (!seenPairs.add(pairKey)) {
                            continue;
                        }
                        lines.add("[NH-Circuit][冲突] " + type + " 电路#" + ge.getKey()
                                + " 共享" + shared + "：" + ea.id + " <-> " + eb.id);
                    }
                }
            }
            if (totalPairs <= 0) {
                return;
            }
            // 2026-12-27 GitHub issue #1：同号共享材料冲突明细动辄数万条（每次资源重载重新审计一次，
            // 4 次加载就刷出 30 MB 日志）。审计本身保留，但明细只输出前 12 条，其余合并成一行计数；
            // 需要完整列表时把日志级别调 DEBUG 也不会再逐条打印（避免再次撑爆日志）。
            final int maxDetail = 12;
            int shown = Math.min(maxDetail, lines.size());
            NewHorizonCore.LOG.warn("[NH-Circuit][冲突] {} 同号共享材料冲突共 {} 对（仅列前 {} 条，其余合并省略，避免刷屏）",
                    type, totalPairs, shown);
            for (int i = 0; i < shown; i++) {
                NewHorizonCore.LOG.warn(lines.get(i));
            }
            if (lines.size() > shown) {
                NewHorizonCore.LOG.warn("[NH-Circuit][冲突] {} 其余 {} 对同号共享材料冲突已省略（仅审计提示，不影响电路编号）",
                        type, lines.size() - shown);
            }
        } catch (Throwable t) {
            NewHorizonCore.LOG.warn("[NH-Circuit][冲突] {} 扫描异常", type, t);
        }
    }

    // ── 同号自检 ─────────────────────────────────────────────

    private static void auditGroups(MBDRecipeType type, List<Entry> entries, boolean[] edge, int[] color) {
        try {
            final int n = entries.size();
            int hardPairs = 0;
            List<String> samples = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                int ci = Math.min(color[i], MachineCircuit.MAX);
                for (int j = i + 1; j < n; j++) {
                    if (Math.min(color[j], MachineCircuit.MAX) != ci) {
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
                NewHorizonCore.LOG.info("[NH-Circuit]   {} 同号自检通过：同号配方之间不存在可互相抢料（含数量）对", type);
                return;
            }
            NewHorizonCore.LOG.warn("[NH-Circuit] ⚠ {} 同号自检未过：{} 对同号配方可互相抢料（超过34号溢出）", type, hardPairs);
            for (String s : samples) {
                NewHorizonCore.LOG.warn("[NH-Circuit]     {}", s);
            }
        } catch (Throwable ignored) {
        }
    }

    // ── 材料种类键（日志/兜底签名用） ─────────────────────────

    private static Set<String> materialKeys(Map<RecipeCapability<?>, List<Content>> map) {
        Set<String> keys = new HashSet<>();
        if (map == null) {
            return keys;
        }
        for (Map.Entry<RecipeCapability<?>, List<Content>> e : map.entrySet()) {
            RecipeCapability<?> cap = e.getKey();
            List<Content> contents = e.getValue();
            if (cap == null || contents == null) {
                continue;
            }
            String capName = cap.name == null ? "" : cap.name;
            if (isEnergyCap(capName)) {
                continue;
            }
            for (Content content : contents) {
                if (content == null || content.content == null) {
                    continue;
                }
                Object obj = content.content;
                if (obj instanceof SizedIngredient sized) {
                    keys.addAll(itemKeys(sized.ingredient()));
                } else if (obj instanceof SizedFluidIngredient sizedFluid) {
                    keys.addAll(fluidKeys(sizedFluid));
                } else if (obj instanceof ChemicalStackIngredient chem) {
                    keys.addAll(chemKeys(chem));
                } else {
                    keys.add(capName + ":" + stableRaw(capName, obj));
                }
            }
        }
        return keys;
    }

    private static boolean isEnergyCap(String capName) {
        return "forge_energy".equals(capName) || "energy".equals(capName) || "fe".equals(capName);
    }

    private static String stableRaw(String capName, Object obj) {
        return capName + "{?" + obj.getClass().getSimpleName() + "}";
    }

    // ── 日志 ─────────────────────────────────────────────────

    private static void logTable(MBDRecipeType type, List<Entry> entries, int[] color, int colors, String tier) {
        try {
            NewHorizonCore.LOG.info("[NH-Circuit] {} 配方 {} 条 -> {} 色（{} 档）",
                    type, entries.size(), colors, tier);
            Map<Integer, List<String>> groups = new HashMap<>();
            for (int i = 0; i < entries.size() && i < color.length; i++) {
                int c = Math.min(color[i], MachineCircuit.MAX);
                groups.computeIfAbsent(c, x -> new ArrayList<>()).add(String.valueOf(entries.get(i).id));
            }
            for (int c = 1; c <= MachineCircuit.MAX; c++) {
                List<String> ids = groups.get(c);
                if (ids == null || ids.isEmpty()) {
                    continue;
                }
                Collections.sort(ids);
                StringBuilder sb = new StringBuilder();
                sb.append("[NH-Circuit]   #").append(c).append(" (").append(ids.size()).append("): ");
                for (String id : ids) {
                    if (sb.length() > 900) {
                        NewHorizonCore.LOG.info(sb.toString());
                        sb.setLength(0);
                        sb.append("[NH-Circuit]      ");
                    }
                    sb.append(id).append(", ");
                }
                NewHorizonCore.LOG.info(sb.toString());
            }
        } catch (Throwable ignored) {
        }
    }
}
