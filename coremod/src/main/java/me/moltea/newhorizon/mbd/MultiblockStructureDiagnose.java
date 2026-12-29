package me.moltea.newhorizon.mbd;

import com.lowdragmc.lowdraglib2.utils.data.BlockInfo;
import com.lowdragmc.mbd2.api.block.ProxyPartBlock;
import com.lowdragmc.mbd2.api.machine.IMachine;
import com.lowdragmc.mbd2.api.pattern.BlockPattern;
import com.lowdragmc.mbd2.api.pattern.MultiblockState;
import com.lowdragmc.mbd2.api.pattern.TraceabilityPredicate;
import com.lowdragmc.mbd2.api.pattern.error.PatternError;
import com.lowdragmc.mbd2.api.pattern.predicates.PatternPredicate;
import com.lowdragmc.mbd2.api.pattern.util.RelativeDirection;
import com.lowdragmc.mbd2.common.machine.MBDMultiblockMachine;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import me.moltea.newhorizon.NewHorizonCore;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * 多方块结构诊断（2026-12-14，2026-12-21 全面本地化）——右键任意【未成型】的 MBD2 多方块主控，
 * 在聊天栏用红字逐格报出「哪一格错 / 缺什么 / 期望什么方块」。
 *
 * <p>为什么需要：MBD2 原生的 shift+右键只画「幽灵方块预览」，它展示的是该格候选列表
 * 的<b>第一项</b>（例如线圈位第一项 = 板岩钢线圈 MK1），并不代表只收这一种；而且
 * {@code BlockPattern.checkPatternAt} 在某格 {@code predicate.test()} 失败时只是
 * {@code continue}，最后落一个不带坐标的通用 {@code PatternError}。玩家和开发者都
 * 看不到「到底哪一格出了错」。本类逐格复刻 MBD2 的坐标锚点算法并调用它自己的
 * {@code TraceabilityPredicate.test}，因此判定结果与真实成型校验完全一致，同时带上
 * 每格的相对坐标、实际方块、期望候选。</p>
 *
 * <p><b>2026-12-21 用户要求</b>：方块名一律用本地化显示名（中文「钢机壳」「板岩钢线圈 MK1」），
 * 不再打印 {@code new_horizoncore:xxx} 这类注册名——玩家看不懂。所有行改为可翻译组件
 * （{@code message.new_horizoncore.struct.*}），由客户端按玩家语言渲染。</p>
 *
 * <p>只读诊断：不改动结构、不 cancel 右键事件、不影响 MBD2 原本的预览/GUI 行为。
 * 对所有 MBD2 多方块机器通用（HTR、聚爆压缩机等都能用）。</p>
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, bus = EventBusSubscriber.Bus.GAME)
public final class MultiblockStructureDiagnose {

    /** 右键防抖（毫秒）：避免长按右键刷屏。 */
    private static final long COOLDOWN_MS = 400L;
    /** 单次最多打印多少条问题格，防止结构全错时刷爆聊天栏。 */
    private static final int MAX_PRINT = 40;

    private static final Map<UUID, Long> LAST_DIAGNOSE = new HashMap<>();

    // MBD2 内部字段：blockMatches / centerOffset 是 protected，update 是 protected。
    // 反射取一次缓存起来；字段名来自 21.1.267 反编译，版本锁定不会变。
    private static final Field F_BLOCK_MATCHES;
    private static final Field F_CENTER_OFFSET;
    private static final Method M_UPDATE;

    static {
        try {
            F_BLOCK_MATCHES = BlockPattern.class.getDeclaredField("blockMatches");
            F_BLOCK_MATCHES.setAccessible(true);
            F_CENTER_OFFSET = BlockPattern.class.getDeclaredField("centerOffset");
            F_CENTER_OFFSET.setAccessible(true);
            M_UPDATE = MultiblockState.class.getDeclaredMethod("update", BlockPos.class, TraceabilityPredicate.class);
            M_UPDATE.setAccessible(true);
        } catch (ReflectiveOperationException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private MultiblockStructureDiagnose() {
    }

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        Level level = event.getLevel();
        if (level.isClientSide()) {
            return;
        }
        BlockPos pos = event.getPos();
        BlockEntity be = level.getBlockEntity(pos);
        Optional<IMachine> machineOpt = IMachine.ofMachine(be);
        if (machineOpt.isEmpty() || !(machineOpt.get() instanceof MBDMultiblockMachine machine)) {
            return;
        }
        // 已成型的不诊断（让它正常开 GUI）
        if (machine.isFormed()) {
            return;
        }
        Player player = event.getEntity();
        long now = System.currentTimeMillis();
        Long last = LAST_DIAGNOSE.get(player.getUUID());
        if (last != null && now - last < COOLDOWN_MS) {
            return;
        }
        LAST_DIAGNOSE.put(player.getUUID(), now);
        diagnose(machine, player);
    }

    private static void diagnose(MBDMultiblockMachine machine, Player player) {
        Level level = machine.getLevel();
        if (!(level instanceof ServerLevel)) {
            return;
        }
        BlockPattern pattern;
        TraceabilityPredicate[][][] matches;
        int[] centerOffset;
        try {
            pattern = machine.getPattern();
            if (pattern == null) {
                return;
            }
            matches = (TraceabilityPredicate[][][]) F_BLOCK_MATCHES.get(pattern);
            centerOffset = (int[]) F_CENTER_OFFSET.get(pattern);
        } catch (Exception e) {
            NewHorizonCore.LOG.warn("[结构诊断] 读取 pattern 失败：{}", e.toString());
            return;
        }
        if (matches == null || matches.length == 0 || centerOffset == null || centerOffset.length < 5) {
            return;
        }

        final int finger = matches.length;                 // 层数（aisle / depth）
        final int thumb = matches[0].length;               // 每层行数
        final int palm = matches[0][0].length;             // 每行格数
        final int[][] reps = pattern.aisleRepetitions;     // 各层重复次数
        final RelativeDirection[] structureDir = pattern.structureDir;
        final BlockPos controllerPos = machine.getPos();
        final Direction facing = machine.getFrontFacing().orElse(Direction.NORTH);

        List<Component> problems = new ArrayList<>();
        int checked = 0;

        // 复刻 BlockPattern.checkPatternAt 的坐标生成：每个 aisle（层）默认重复 1 次。
        int z = -centerOffset[4];
        for (int c = 0; c < finger; c++) {
            int repeat = (reps != null && c < reps.length) ? reps[c][0] : 1;
            for (int r = 0; r < Math.max(1, repeat); r++) {
                for (int b = 0; b < thumb; b++) {
                    int y = -centerOffset[1] + b;
                    for (int a = 0; a < palm; a++) {
                        TraceabilityPredicate pred = matches[c][b][a];
                        if (pred == null || pred.isAny()) {
                            continue;
                        }
                        checked++;
                        int x = -centerOffset[0] + a;
                        BlockPos rel = relativeOffset(x, y, z, facing, structureDir);
                        BlockPos pos = rel.offset(controllerPos);

                        boolean ok = testCell(level, controllerPos, pattern, facing, pos, pred);
                        if (!ok) {
                            BlockPos delta = pos.subtract(controllerPos);
                            problems.add(Component.translatable("message.new_horizoncore.struct.cell",
                                    delta.getX(), delta.getY(), delta.getZ(),
                                    actualName(level, pos), expectedNames(pred)));
                        }
                    }
                }
                z++;
            }
        }

        // ---- 输出（全部组件化：方块名/机器名由客户端按语言渲染） ----
        MutableComponent title = Component.translatable("message.new_horizoncore.struct.title",
                        Component.translatable(machine.getDefinition().getDescriptionId()),
                        controllerPos.getX(), controllerPos.getY(), controllerPos.getZ(),
                        directionName(facing), checked, problems.size())
                .withStyle(ChatFormatting.RED, ChatFormatting.BOLD);
        player.sendSystemMessage(title);

        if (problems.isEmpty()) {
            // 每格都匹配却仍未成型 → 多半是接口【数量】约束或 part 共享冲突，
            // 借 MBD2 自己的校验拿一条官方错误补上。
            String official = officialError(machine, pattern);
            if (official != null) {
                player.sendSystemMessage(Component.translatable(
                                "message.new_horizoncore.struct.all_match_with_error", official)
                        .withStyle(ChatFormatting.YELLOW));
            } else {
                player.sendSystemMessage(Component.translatable(
                                "message.new_horizoncore.struct.all_match_ok")
                        .withStyle(ChatFormatting.YELLOW));
            }
            return;
        }

        int shown = Math.min(problems.size(), MAX_PRINT);
        for (int i = 0; i < shown; i++) {
            player.sendSystemMessage(problems.get(i).copy().withStyle(ChatFormatting.RED));
        }
        if (problems.size() > shown) {
            player.sendSystemMessage(Component.translatable(
                            "message.new_horizoncore.struct.more", problems.size() - shown)
                    .withStyle(ChatFormatting.DARK_RED));
        }
        player.sendSystemMessage(Component.translatable("message.new_horizoncore.struct.tip")
                .withStyle(ChatFormatting.GRAY));
    }

    /** 用 MBD2 自己的 TraceabilityPredicate.test 判定单格，保证与真实成型校验一致。 */
    private static boolean testCell(Level level, BlockPos controllerPos, BlockPattern pattern,
                                    Direction facing, BlockPos pos, TraceabilityPredicate pred) {
        try {
            MultiblockState ws = new MultiblockState(level, controllerPos);
            ws.setCheckingPattern(pattern);
            ws.setCheckingFacing(facing);
            M_UPDATE.invoke(ws, pos, pred);
            return pred.test(ws);
        } catch (Exception e) {
            // 反射若失败，退化成「方块身份是否在候选里」的静态判断，宁可少报也不误报。
            return staticMatch(level, pos, pred);
        }
    }

    private static boolean staticMatch(Level level, BlockPos pos, TraceabilityPredicate pred) {
        Set<String> expected = expectedIdSet(pred);
        if (expected.isEmpty()) {
            return true;
        }
        BlockState state = level.getBlockState(pos);
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return expected.contains(id.toString());
    }

    /** 复刻 BlockPattern.setActualRelativeOffset（private）的相对坐标换算。 */
    private static BlockPos relativeOffset(int x, int y, int z, Direction facing, RelativeDirection[] structureDir) {
        int[] c0 = {x, y, z};
        int[] c1 = new int[3];
        for (int i = 0; i < 3; i++) {
            Direction actual = structureDir[i].getActualFacing(facing);
            switch (actual) {
                case UP -> c1[1] = c0[i];
                case DOWN -> c1[1] = -c0[i];
                case WEST -> c1[0] = -c0[i];
                case EAST -> c1[0] = c0[i];
                case NORTH -> c1[2] = -c0[i];
                case SOUTH -> c1[2] = c0[i];
            }
        }
        return new BlockPos(c1[0], c1[1], c1[2]);
    }

    /** 朝向的本地化名（北/南/东/西/上/下）。 */
    private static Component directionName(Direction dir) {
        return Component.translatable("message.new_horizoncore.struct.dir." + dir.getSerializedName());
    }

    /** 期望候选的可读文本（去重，本地化方块名）：机壳 / 各档线圈 / 各接口。 */
    private static Component expectedNames(TraceabilityPredicate pred) {
        Map<String, Component> names = new LinkedHashMap<>();
        for (List<PatternPredicate> group : Arrays.asList(pred.common, pred.limited)) {
            for (PatternPredicate pp : group) {
                BlockInfo[] infos = pp.getCandidates();
                if (infos == null) {
                    continue;
                }
                for (BlockInfo bi : infos) {
                    Block blk = bi.getBlockState().getBlock();
                    if (blk == Blocks.AIR) {
                        names.putIfAbsent("minecraft:air",
                                Component.translatable("message.new_horizoncore.struct.expected.air"));
                    } else {
                        ResourceLocation key = BuiltInRegistries.BLOCK.getKey(blk);
                        names.putIfAbsent(key.toString(), Component.translatable(blk.getDescriptionId()));
                    }
                }
            }
        }
        if (names.isEmpty()) {
            return Component.translatable("message.new_horizoncore.struct.expected.any");
        }
        MutableComponent out = Component.empty();
        boolean first = true;
        for (Component c : names.values()) {
            if (!first) {
                out.append(" / ");
            }
            out.append(c);
            first = false;
        }
        return out;
    }

    private static Set<String> expectedIdSet(TraceabilityPredicate pred) {
        Set<String> ids = new LinkedHashSet<>();
        for (List<PatternPredicate> group : Arrays.asList(pred.common, pred.limited)) {
            for (PatternPredicate pp : group) {
                BlockInfo[] infos = pp.getCandidates();
                if (infos == null) {
                    continue;
                }
                for (BlockInfo bi : infos) {
                    Block blk = bi.getBlockState().getBlock();
                    if (blk != Blocks.AIR) {
                        ids.add(BuiltInRegistries.BLOCK.getKey(blk).toString());
                    }
                }
            }
        }
        return ids;
    }

    /** 实际方块的可读文本（本地化显示名）：空气 / 机器部件 / 方块名。 */
    private static Component actualName(Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        Block block = state.getBlock();
        if (block == Blocks.AIR) {
            return Component.translatable("message.new_horizoncore.struct.actual.air");
        }
        if (block == ProxyPartBlock.BLOCK) {
            // part 方块在世界里统一是 ProxyPartBlock：显示为「机器部件」，具体身份由 MBD2 判定
            return Component.translatable("message.new_horizoncore.struct.actual.part");
        }
        return Component.translatable(block.getDescriptionId());
    }

    private static String officialError(MBDMultiblockMachine machine, BlockPattern pattern) {
        try {
            MultiblockState ws = machine.getMultiblockState();
            pattern.checkPatternAt(ws, false);
            PatternError err = ws.error;
            if (err != null) {
                return err.getErrorInfo().getString();
            }
        } catch (Exception ignored) {
        }
        return null;
    }
}
