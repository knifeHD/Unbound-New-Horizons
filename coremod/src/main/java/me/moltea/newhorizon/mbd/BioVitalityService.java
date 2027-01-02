package me.moltea.newhorizon.mbd;

import appeng.api.config.Actionable;
import appeng.api.networking.GridHelper;
import appeng.api.networking.IInWorldGridNodeHost;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.storage.IStorageService;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import me.moltea.newhorizon.NewHorizonCore;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * 生物活体「保温 / 失活」服务（2026-12-28 用户定稿，机制逐条核验两遍）。
 *
 * <h2>机制规格（唯一真值来源）</h2>
 * <ol>
 *   <li><b>唯一免计条件</b>：物品位于<b>通电</b>的 {@code new_horizoncore:electric_freezer}
 *       的 32 格存储内（每 tick 成功扣除 1408 FE/t）→ 处于保温状态，<b>不累计任何失活时间</b>。
 *       除此以外，<b>只要不在通电冰柜里，任何位置都开始失活倒计时</b>。</li>
 *   <li><b>受保护物品</b>共 13 件，分两档：
 *     <ul>
 *       <li>普通档 {@link #NORMAL_LIMIT_SECONDS} = 300 秒（5 分钟）：3 种菌种管 culture_vial_*、
 *           种子管 seed_vial、3 种纯菌种 pure_culture_*、3 种工程菌 engineered_*、低温酶 cryo_enzyme；</li>
 *       <li>冻干档 {@link #FREEZE_DRIED_LIMIT_SECONDS} = 1800 秒（30 分钟）：
 *           冻干菌粉 freeze_dried_culture、冻干低温酶 freeze_dried_enzyme。</li>
 *     </ul>
 *   </li>
 *   <li><b>计时清零与重启</b>：采用「位置级计时」，不写物品 NBT/组件：
 *     <ul>
 *       <li>物品进入通电冰柜 → 该冰柜位置条目被清除，不计时；原位置（背包/AE2/箱子/掉落物/断电冰柜）
 *           上该物品消失后条目同步清除；</li>
 *       <li>从通电冰柜取出到任意位置时，该位置首次见到该物品，倒计时从 0 秒重新开始；</li>
 *       <li>冰柜断电 → 冰柜位置首次以「断电态」参与倒计时，从 0 秒重新开始；恢复通电即清除条目，
 *           再断电仍从 0 开始。</li>
 *     </ul>
 *   </li>
 *   <li><b>监控位置</b>（每 20 tick = 1 秒扫描一次，覆盖全部可能位置）：
 *     ① 所有在线玩家背包（含副手与盔甲槽）；
 *     ② 所有已加载区块内一切暴露 {@code IItemHandler} 的方块实体（箱子/机器/管道/抽屉/冰柜断电态等，
 *        通电冰柜跳过）；
 *     ③ 所有已加载的地面掉落物 {@link ItemEntity}；
 *     ④ 所有已加载 AE2 网格的 {@code IStorageService.getInventory()}（含跨维度/未加载区块的 ME 网络存储）。</li>
 *   <li><b>失活结果</b>：累计时间 ≥ 档位上限时，该位置内该物品的所有堆叠整堆替换为对应专用废料，
 *       数量不变；废料不参与计时。AE2 侧先 {@code SIMULATE} 校验插入空间，避免丢物。</li>
 *   <li><b>为什么不用物品 NBT 时间戳</b>：AE2 19.2 的 {@code AEItemKey.equals} 使用
 *       {@code ItemStack.isSameItemSameComponents}，任何自定义组件都会让 AE2 视为不同物品，
 *       破坏自动合成配方匹配与堆叠。位置级计时保持 ItemStack 原样，AE2 存储总线可把冰柜
 *       当普通箱子接入，自动合成抽取材料也完全兼容。</li>
 * </ol>
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID)
public final class BioVitalityService {

    /** 普通活体失活上限（秒）。 */
    public static final int NORMAL_LIMIT_SECONDS = 300;
    /** 冻干活体失活上限（秒）。 */
    public static final int FREEZE_DRIED_LIMIT_SECONDS = 1800;
    /** 扫描间隔（tick）。 */
    private static final int SCAN_INTERVAL = 20;
    /** 位置条目清理阈值（tick）：30 分钟未见即清。 */
    private static final long ENTRY_TTL = 36_000L;

    private static final String NS = "new_horizoncore:";

    /** 普通档：物品 ID → 失活废料 ID。 */
    private static final Map<String, String> NORMAL_WASTE = Map.ofEntries(
            Map.entry(NS + "culture_vial_methanogen", NS + "inactivated_culture_vial"),
            Map.entry(NS + "culture_vial_enzyme", NS + "inactivated_culture_vial"),
            Map.entry(NS + "culture_vial_fiber", NS + "inactivated_culture_vial"),
            Map.entry(NS + "seed_vial", NS + "inactivated_culture_vial"),
            Map.entry(NS + "pure_culture_methanogen", NS + "inactivated_pure_culture"),
            Map.entry(NS + "pure_culture_enzyme", NS + "inactivated_pure_culture"),
            Map.entry(NS + "pure_culture_fiber", NS + "inactivated_pure_culture"),
            Map.entry(NS + "engineered_methanogen", NS + "inactivated_engineered_culture"),
            Map.entry(NS + "engineered_enzyme", NS + "inactivated_engineered_culture"),
            Map.entry(NS + "engineered_fiber", NS + "inactivated_engineered_culture"),
            Map.entry(NS + "cryo_enzyme", NS + "inactivated_cryo_enzyme"));

    /** 冻干档：物品 ID → 失活废料 ID。 */
    private static final Map<String, String> DRIED_WASTE = Map.of(
            NS + "freeze_dried_culture", NS + "inactivated_freeze_dried_culture",
            NS + "freeze_dried_enzyme", NS + "inactivated_freeze_dried_enzyme");

    /** 位置 key → (物品 ID → 已暴露秒数)。仅服务端内存，重启清零重计。 */
    private static final Map<String, Map<String, Integer>> EXPOSURE = new HashMap<>();
    /** 位置 key → 最近一次出现时的游戏 tick。 */
    private static final Map<String, Long> LAST_SEEN = new HashMap<>();

    /** 反射缓存：ChunkMap.getChunks()（protected）。 */
    private static Method getChunksMethod;
    private static boolean getChunksFailed;

    private static final Direction[] SIDES = Direction.values();

    private BioVitalityService() {
    }

    /** 是否受保温机制保护。 */
    public static boolean isProtected(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        String id = itemId(stack.getItem());
        return id != null && (NORMAL_WASTE.containsKey(id) || DRIED_WASTE.containsKey(id));
    }

    /** 对应失活废料 ID；不受保护返回 null。 */
    public static String wasteId(ItemStack stack) {
        if (stack.isEmpty()) {
            return null;
        }
        String id = itemId(stack.getItem());
        if (id == null) {
            return null;
        }
        String waste = DRIED_WASTE.get(id);
        return waste != null ? waste : NORMAL_WASTE.get(id);
    }

    /** 该物品的失活上限（秒）；不受保护返回 -1。 */
    public static int limitSeconds(ItemStack stack) {
        if (stack.isEmpty()) {
            return -1;
        }
        String id = itemId(stack.getItem());
        if (id == null) {
            return -1;
        }
        return DRIED_WASTE.containsKey(id) ? FREEZE_DRIED_LIMIT_SECONDS
                : NORMAL_WASTE.containsKey(id) ? NORMAL_LIMIT_SECONDS : -1;
    }

    private static String itemId(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }

    /** 移除某位置的计时（物品进入通电冰柜 / 冰柜恢复通电时调用）。 */
    public static void clearContext(String contextKey) {
        EXPOSURE.remove(contextKey);
        LAST_SEEN.remove(contextKey);
    }

    /** 方块实体位置 key。 */
    public static String blockContext(Level level, net.minecraft.core.BlockPos pos) {
        return "block:" + level.dimension().location() + ":" + pos.toShortString();
    }

    /** AE2 网格的位置 key（以实例身份为准，网格重启/合并后自然重计）。 */
    private static String gridContext(IGrid grid) {
        return "ae2grid:" + System.identityHashCode(grid);
    }

    /** 玩家背包的位置 key。 */
    private static String playerContext(ServerPlayer player) {
        return "player:" + player.getUUID();
    }

    /** 地面掉落物的位置 key。 */
    private static String entityContext(ItemEntity entity) {
        return "itementity:" + entity.getUUID();
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        long tick = server.getTickCount();
        if (tick % SCAN_INTERVAL != 0) {
            return;
        }
        try {
            scan(server, tick);
        } catch (Throwable t) {
            // 扫描异常绝不阻断服务器 tick
            NewHorizonCore.LOG.warn("[NH-Vitality] 保温扫描异常，已跳过本轮", t);
        }
    }

    private static void scan(MinecraftServer server, long tick) {
        // 1) 收集已加载区块中的 AE2 网格与全部非通电容器的 item handler
        Set<IGrid> grids = Collections.newSetFromMap(new IdentityHashMap<>());
        Map<IGrid, List<BlockEntity>> chilledByGrid = new IdentityHashMap<>();
        List<BlockEntity> containers = new ArrayList<>();
        for (ServerLevel level : server.getAllLevels()) {
            for (LevelChunk chunk : loadedChunks(level)) {
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    // 通电冰柜 = 唯一免计位置：直接清条目，既不计时也不替换；
                    // 同时登记与之相邻的 AE2 网格，防止存储总线把通电冰柜内的活体抽走销毁
                    if (ElectricFreezerMachine.isChilledFreezer(be)) {
                        clearContext(blockContext(level, be.getBlockPos()));
                        registerChilledFreezerGrids(be, level, chilledByGrid);
                        continue;
                    }
                    // AE2 方块内部存储由网格扫描统一覆盖，避免重复计时
                    if (be.getClass().getName().startsWith("appeng.")) {
                        collectGrid(be, level, grids);
                        continue;
                    }
                    collectGrid(be, level, grids);
                    containers.add(be);
                }
            }
        }

        // 2) 所有已加载方块实体的物品 handler（箱子/机器/管道/抽屉/断电冰柜……）
        for (BlockEntity be : containers) {
            Level level = be.getLevel();
            if (level == null) {
                continue;
            }
            String key = blockContext(level, be.getBlockPos());
            Set<IItemHandler> seen = Collections.newSetFromMap(new IdentityHashMap<>());
            for (Direction side : SIDES) {
                IItemHandler handler = level.getCapability(
                        Capabilities.ItemHandler.BLOCK, be.getBlockPos(), side);
                if (handler != null) {
                    seen.add(handler);
                }
            }
            if (seen.isEmpty()) {
                // 该位置已无容器，清理旧计时
                clearContext(key);
                continue;
            }
            List<IItemHandler> list = new ArrayList<>(seen);
            step(key, tick, () -> {
                Map<String, Integer> counts = new HashMap<>();
                for (IItemHandler h : list) {
                    for (int i = 0; i < h.getSlots(); i++) {
                        accumulate(counts, h.getStackInSlot(i));
                    }
                }
                return counts;
            }, (id, count) -> {
                int remaining = count;
                for (IItemHandler h : list) {
                    if (remaining <= 0) {
                        break;
                    }
                    remaining -= replaceInHandler(h, id, wasteFor(id), remaining);
                }
            });
        }

        // 3) 所有在线玩家背包（含副手与盔甲槽）
        for (ServerLevel level : server.getAllLevels()) {
            for (ServerPlayer player : level.players()) {
                step(playerContext(player), tick, () -> {
                    Map<String, Integer> counts = new HashMap<>();
                    Inventory inv = player.getInventory();
                    for (int i = 0; i < inv.items.size(); i++) {
                        accumulate(counts, inv.items.get(i));
                    }
                    for (int i = 0; i < inv.offhand.size(); i++) {
                        accumulate(counts, inv.offhand.get(i));
                    }
                    for (int i = 0; i < inv.armor.size(); i++) {
                        accumulate(counts, inv.armor.get(i));
                    }
                    return counts;
                }, (id, count) -> {
                    Inventory inv = player.getInventory();
                    int remaining = replaceInList(inv.items, id, wasteFor(id), count);
                    remaining = replaceInList(inv.offhand, id, wasteFor(id), remaining);
                    replaceInList(inv.armor, id, wasteFor(id), remaining);
                    inv.setChanged();
                });
            }
        }

        // 4) 所有已加载的地面掉落物
        for (ServerLevel level : server.getAllLevels()) {
            for (ItemEntity entity : level.getEntities(
                    EntityTypeTest.forClass(ItemEntity.class), e -> true)) {
                step(entityContext(entity), tick, () -> {
                    Map<String, Integer> counts = new HashMap<>();
                    accumulate(counts, entity.getItem());
                    return counts;
                }, (id, count) -> {
                    ItemStack stack = entity.getItem();
                    if (id.equals(itemId(stack.getItem()))) {
                        Item waste = BuiltInRegistries.ITEM.get(tryParse(wasteFor(id)));
                        if (waste != null && waste != net.minecraft.world.item.Items.AIR) {
                            entity.setItem(new ItemStack(waste, Math.min(stack.getCount(), count)));
                        }
                    }
                });
            }
        }

        // 5) 所有已加载 AE2 网格（含未加载区块 / 跨维度 ME 网络存储）
        for (IGrid grid : grids) {
            IStorageService storage = grid.getService(IStorageService.class);
            if (storage == null || storage.getInventory() == null) {
                continue;
            }
            var inventory = storage.getInventory();
            List<BlockEntity> chilledFreezers = chilledByGrid.getOrDefault(grid, List.of());
            step(gridContext(grid), tick, () -> {
                Map<String, Integer> protectedCounts = countProtectedInFreezers(chilledFreezers);
                Map<String, Integer> counts = new HashMap<>();
                KeyCounter available = inventory.getAvailableStacks();
                for (Map.Entry<AEKey, Long> entry : available) {
                    if (entry.getKey() instanceof AEItemKey itemKey && entry.getValue() > 0) {
                        ItemStack probe = itemKey.toStack(1);
                        if (!isProtected(probe)) {
                            continue;
                        }
                        String id = itemId(probe.getItem());
                        int qty = (int) Math.min(Integer.MAX_VALUE, entry.getValue());
                        counts.merge(id, qty, Integer::sum);
                    }
                }
                // 扣除挂载在通电电力冷冻柜上的低温保护数量，防止存储总线被误杀
                if (!protectedCounts.isEmpty()) {
                    counts.entrySet().removeIf(e -> {
                        int safe = protectedCounts.getOrDefault(e.getKey(), 0);
                        int exposed = e.getValue() - safe;
                        if (exposed <= 0) {
                            return true;
                        }
                        e.setValue(exposed);
                        return false;
                    });
                }
                return counts;
            }, (id, count) -> {
                // 若该菌种存在于通电冷冻柜中，跳过 AE2 全局抽取以避免存储总线优先级高于硬盘时误抽冷冻柜
                Map<String, Integer> protectedCounts = countProtectedInFreezers(chilledFreezers);
                if (protectedCounts.getOrDefault(id, 0) > 0) {
                    return;
                }
                replaceInAe2(inventory, id, wasteFor(id), count);
            });
        }

        // 6) 清理长期不出现的位置
        LAST_SEEN.entrySet().removeIf(e -> tick - e.getValue() > ENTRY_TTL);
        EXPOSURE.keySet().retainAll(LAST_SEEN.keySet());
    }

    private static void collectGrid(BlockEntity be, Level level, Set<IGrid> grids) {
        IInWorldGridNodeHost host = GridHelper.getNodeHost(level, be.getBlockPos());
        if (host == null) {
            return;
        }
        for (Direction side : SIDES) {
            IGridNode node = host.getGridNode(side);
            if (node != null && node.isOnline()) {
                grids.add(node.getGrid());
                break;
            }
        }
    }

    /** 查找与通电冷冻柜六面相邻的 AE2 网格（例如存储总线），将其登记为低温保护容器。 */
    private static void registerChilledFreezerGrids(
            BlockEntity freezer, Level level, Map<IGrid, List<BlockEntity>> chilledByGrid) {
        for (Direction dir : Direction.values()) {
            IInWorldGridNodeHost host = GridHelper.getNodeHost(level, freezer.getBlockPos().relative(dir));
            if (host == null) {
                continue;
            }
            for (Direction side : SIDES) {
                IGridNode node = host.getGridNode(side);
                if (node != null && node.isOnline()) {
                    List<BlockEntity> list = chilledByGrid.computeIfAbsent(
                            node.getGrid(), k -> new ArrayList<>());
                    if (!list.contains(freezer)) {
                        list.add(freezer);
                    }
                    break;
                }
            }
        }
    }

    /** 统计给定通电冷冻柜列表中受保护活体菌种的总数量。 */
    private static Map<String, Integer> countProtectedInFreezers(List<BlockEntity> freezers) {
        if (freezers.isEmpty()) {
            return Map.of();
        }
        Map<String, Integer> counts = new HashMap<>();
        for (BlockEntity be : freezers) {
            Level level = be.getLevel();
            if (level == null || !ElectricFreezerMachine.isChilledFreezer(be)) {
                continue;
            }
            Set<IItemHandler> seen = Collections.newSetFromMap(new IdentityHashMap<>());
            for (Direction side : SIDES) {
                IItemHandler h = level.getCapability(
                        Capabilities.ItemHandler.BLOCK, be.getBlockPos(), side);
                if (h != null) {
                    seen.add(h);
                }
            }
            for (IItemHandler h : seen) {
                for (int i = 0; i < h.getSlots(); i++) {
                    accumulate(counts, h.getStackInSlot(i));
                }
            }
        }
        return counts;
    }

    /**
     * 单个位置的计时推进：首次扫描记 1 秒，之后每秒 +1；
     * 达到上限时把该位置该物品的 {@code count} 个替换为废料。
     */
    private static void step(String key, long tick,
                             java.util.function.Supplier<Map<String, Integer>> snapshot,
                             java.util.function.BiConsumer<String, Integer> replace) {
        Map<String, Integer> counts = snapshot.get();
        if (counts.isEmpty()) {
            EXPOSURE.remove(key);
            LAST_SEEN.remove(key);
            return;
        }
        LAST_SEEN.put(key, tick);
        Map<String, Integer> times = EXPOSURE.computeIfAbsent(key, k -> new HashMap<>());
        // 上次存在、本次不存在 → 计时清零
        times.keySet().retainAll(counts.keySet());
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            String id = e.getKey();
            int limit = DRIED_WASTE.containsKey(id) ? FREEZE_DRIED_LIMIT_SECONDS
                    : NORMAL_WASTE.containsKey(id) ? NORMAL_LIMIT_SECONDS : -1;
            if (limit < 0) {
                continue;
            }
            int prev = times.getOrDefault(id, -1);
            // 首次扫描即计 1 秒；每 20 tick 再 +1，达到 300 / 1800 秒即失活
            int now = prev < 0 ? 1 : prev + 1;
            if (now >= limit) {
                replace.accept(id, e.getValue());
                times.remove(id);
            } else {
                times.put(id, now);
            }
        }
    }

    private static void accumulate(Map<String, Integer> counts, ItemStack stack) {
        if (!isProtected(stack)) {
            return;
        }
        counts.merge(itemId(stack.getItem()), stack.getCount(), Integer::sum);
    }

    private static String wasteFor(String id) {
        String waste = DRIED_WASTE.get(id);
        return waste != null ? waste : NORMAL_WASTE.get(id);
    }

    /** 返回实际替换掉的数量。 */
    private static int replaceInList(List<ItemStack> slots, String id, String wasteId, int count) {
        Item wasteItem = BuiltInRegistries.ITEM.get(tryParse(wasteId));
        if (wasteItem == null || wasteItem == net.minecraft.world.item.Items.AIR) {
            return 0;
        }
        int remaining = count;
        int done = 0;
        for (int i = 0; i < slots.size() && remaining > 0; i++) {
            ItemStack s = slots.get(i);
            if (!s.isEmpty() && id.equals(itemId(s.getItem()))) {
                int take = Math.min(s.getCount(), remaining);
                slots.set(i, new ItemStack(wasteItem, take));
                remaining -= take;
                done += take;
            }
        }
        return done;
    }

    /** 返回实际替换掉的数量（先提取原物品再插入废料，失败时回滚，修复非空槽恒拒绝插入的缺陷）。 */
    private static int replaceInHandler(
            IItemHandler handler, String id, String wasteId, int count) {
        Item wasteItem = BuiltInRegistries.ITEM.get(tryParse(wasteId));
        if (wasteItem == null || wasteItem == net.minecraft.world.item.Items.AIR) {
            return 0;
        }
        int remaining = count;
        int done = 0;
        for (int i = 0; i < handler.getSlots() && remaining > 0; i++) {
            ItemStack s = handler.getStackInSlot(i);
            if (!s.isEmpty() && id.equals(itemId(s.getItem()))) {
                int take = Math.min(s.getCount(), remaining);
                ItemStack extracted = handler.extractItem(i, take, false);
                if (extracted.isEmpty()) {
                    continue;
                }
                ItemStack waste = new ItemStack(wasteItem, extracted.getCount());
                ItemStack left = handler.insertItem(i, waste, false);
                if (!left.isEmpty()) {
                    for (int j = 0; j < handler.getSlots() && !left.isEmpty(); j++) {
                        if (j != i) {
                            left = handler.insertItem(j, left, false);
                        }
                    }
                }
                int replaced = extracted.getCount() - left.getCount();
                if (!left.isEmpty()) {
                    // 回滚未能替换为废料的原物品，防止丢物
                    ItemStack rollback = extracted.copyWithCount(left.getCount());
                    ItemStack unreturned = handler.insertItem(i, rollback, false);
                    for (int j = 0; j < handler.getSlots() && !unreturned.isEmpty(); j++) {
                        if (j != i) {
                            unreturned = handler.insertItem(j, unreturned, false);
                        }
                    }
                }
                remaining -= replaced;
                done += replaced;
            }
        }
        return done;
    }

    /** AE2 网格内整堆替换：先 SIMULATE 确认能放下废料，避免丢物。 */
    private static void replaceInAe2(appeng.api.storage.MEStorage inventory,
                                     String id, String wasteId, int count) {
        if (count <= 0 || wasteId == null) {
            return;
        }
        Item origItem = BuiltInRegistries.ITEM.get(tryParse(id));
        Item wasteItem = BuiltInRegistries.ITEM.get(tryParse(wasteId));
        if (origItem == null || wasteItem == null
                || origItem == net.minecraft.world.item.Items.AIR
                || wasteItem == net.minecraft.world.item.Items.AIR) {
            return;
        }
        AEItemKey origKey = AEItemKey.of(origItem);
        AEItemKey wasteKey = AEItemKey.of(wasteItem);
        if (inventory.insert(wasteKey, count, Actionable.SIMULATE, IActionSource.empty()) != 0) {
            return; // 空间不足，本轮不动，下一轮重试
        }
        long extracted = inventory.extract(origKey, count, Actionable.MODULATE, IActionSource.empty());
        if (extracted <= 0) {
            return;
        }
        long inserted = inventory.insert(wasteKey, extracted, Actionable.MODULATE, IActionSource.empty());
        if (inserted < extracted) {
            // 保险：未能写入废料的原物放回网络
            inventory.insert(origKey, extracted - inserted, Actionable.MODULATE, IActionSource.empty());
        }
    }

    private static net.minecraft.resources.ResourceLocation tryParse(String id) {
        return net.minecraft.resources.ResourceLocation.tryParse(id);
    }

    /** 反射获取已加载区块集合，兼容 ChunkMap.getChunks() 的 protected 可见性。 */
    private static Iterable<LevelChunk> loadedChunks(ServerLevel level) {
        List<LevelChunk> result = new ArrayList<>();
        try {
            if (getChunksMethod == null && !getChunksFailed) {
                Method m = level.getChunkSource().chunkMap.getClass().getDeclaredMethod("getChunks");
                m.setAccessible(true);
                getChunksMethod = m;
            }
            if (getChunksMethod == null) {
                return result;
            }
            Object holders = getChunksMethod.invoke(level.getChunkSource().chunkMap);
            if (!(holders instanceof Iterable<?> iterable)) {
                return result;
            }
            for (Object holder : iterable) {
                Method getChunk = holder.getClass().getMethod("getChunkIfComplete");
                getChunk.setAccessible(true);
                Object chunk = getChunk.invoke(holder);
                if (chunk instanceof LevelChunk lc) {
                    result.add(lc);
                }
            }
        } catch (Throwable t) {
            getChunksFailed = true;
            NewHorizonCore.LOG.warn("[NH-Vitality] 已加载区块枚举失败，已跳过本轮区块扫描", t);
        }
        return result;
    }
}
