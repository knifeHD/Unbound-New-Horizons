package me.moltea.newhorizon.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 通用 5N 复合合金机壳（2026-12-29 rev2：全方向连续）。
 *
 * <p><b>rev1 的问题</b>：只按上下邻块把方块拆成 isolated/top/mid/bottom 四套贴图后，
 * 一整面同高墙/整根竖柱看似连续，但只要结构里出现「同一高度上竖向状态不同的相邻方块」
 * （横臂接在竖柱中间、台阶、屋檐、顶面/底面外露等），就会在交界处出现硬切的断面；
 * 顶面与底面又沿南北向铺竖渐变，水平面上每块都重新白→黑，断面更多。
 *
 * <p><b>rev2 方案</b>：把竖向渐变提升为「整个相连机壳结构统一的世界 Y 渐变」。
 * 每个机壳保存 {@link #TOP_LEVEL} / {@link #BOTTOM_LEVEL} 两个 0..16 的色调级：
 * <ul>
 *   <li>放置 / 破坏机壳后，在服务端做一次连通域 BFS（六向、只走同方块），求出整个结构的
 *       {@code minY .. maxY}；对高度为 H 的结构，第 i 层（从 0 起）取
 *       {@code bottom = round(i * 16 / H)}、{@code top = round((i + 1) * 16 / H)}；</li>
 *   <li>于是<b>同一高度</b>的所有机壳（不管上方/下方连的是什么）色调完全相同 →
 *       左右、前后拼接的侧面零色差，真正没有横向断面；</li>
 *   <li>竖向上，下层块的 {@code top} 与上层块的 {@code bottom} 用同一个公式 →
 *       严格相等，竖向边界零色差；每加高一层，整条渐变按比例下移；</li>
 *   <li>顶面用 {@code TOP_LEVEL} 的纯色、底面用 {@code BOTTOM_LEVEL} 的纯色 →
 *       与侧面最上/最下一行同色，台阶、挑檐、横臂的棱边都接得上，不再出现白/黑切面；</li>
 *   <li>六面全部走 Fusion {@code fusion:connecting}（pieced 五图块），同一平面内
 *       相邻机壳自动去掉边框，只有真正暴露的棱边才显示倒角高光/暗边。</li>
 * </ul>
 *
 * <p>{@link #UP} / {@link #DOWN} 仍保留（兼容旧存档已有 blockstate 属性，并供外部按需读取），
 * 但模型选择只由 TOP_LEVEL / BOTTOM_LEVEL 决定。旧档里没有这两个属性的机壳会按默认
 * 16/0 加载，在附近有方块变动或重新放置时自动修正；也可用 /setblock 或破坏重放刷新。
 */
public class VerticalCasingBlock extends Block {

    /** 兼容保留：上方为同类机壳。 */
    public static final BooleanProperty UP = BooleanProperty.create("up");
    /** 兼容保留：下方为同类机壳。 */
    public static final BooleanProperty DOWN = BooleanProperty.create("down");
    /** 本块顶边对应的渐变级 0（黑）..16（白）。 */
    public static final IntegerProperty TOP_LEVEL = IntegerProperty.create("top", 0, 16);
    /** 本块底边对应的渐变级 0（黑）..16（白）。 */
    public static final IntegerProperty BOTTOM_LEVEL = IntegerProperty.create("bottom", 0, 16);

    /** 单次 BFS 上限，防止巨型结构卡服。 */
    private static final int MAX_CLUSTER = 8192;

    private static final ThreadLocal<Boolean> RECOMPUTING = ThreadLocal.withInitial(() -> Boolean.FALSE);

    public VerticalCasingBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any()
                .setValue(UP, false)
                .setValue(DOWN, false)
                .setValue(TOP_LEVEL, 16)
                .setValue(BOTTOM_LEVEL, 0));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return simpleCodec(VerticalCasingBlock::new);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(UP, DOWN, TOP_LEVEL, BOTTOM_LEVEL);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockPos pos = context.getClickedPos();
        return defaultBlockState()
                .setValue(UP, connectsTo(context.getLevel().getBlockState(pos.above())))
                .setValue(DOWN, connectsTo(context.getLevel().getBlockState(pos.below())));
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (!level.isClientSide && !RECOMPUTING.get()) {
            // 延后 1 tick 统一重算：连续摆放/结构生成时同一 tick 的多次变化只做一轮。
            level.scheduleTick(pos, this, 1);
        }
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!level.isClientSide && !state.is(newState.getBlock())) {
            // 断开的结构可能拆成多个连通域，各自从残留邻块发起一次重算。
            for (Direction direction : Direction.values()) {
                BlockPos neighborPos = pos.relative(direction);
                BlockState neighbor = level.getBlockState(neighborPos);
                if (connectsTo(neighbor)) {
                    level.scheduleTick(neighborPos, neighbor.getBlock(), 1);
                }
            }
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        recomputeCluster(level, pos);
    }

    /** 重新计算 pos 所在连通机壳结构的统一竖向色调。 */
    private static void recomputeCluster(ServerLevel level, BlockPos start) {
        if (RECOMPUTING.get()) {
            return;
        }
        BlockState startState = level.getBlockState(start);
        if (!connectsTo(startState)) {
            return;
        }
        RECOMPUTING.set(Boolean.TRUE);
        try {
            Set<BlockPos> visited = new HashSet<>();
            List<BlockPos> cluster = new ArrayList<>();
            ArrayDeque<BlockPos> queue = new ArrayDeque<>();
            queue.add(start);
            visited.add(start);
            int minY = start.getY();
            int maxY = start.getY();
            while (!queue.isEmpty() && cluster.size() < MAX_CLUSTER) {
                BlockPos current = queue.poll();
                cluster.add(current);
                if (current.getY() < minY) minY = current.getY();
                if (current.getY() > maxY) maxY = current.getY();
                for (Direction direction : Direction.values()) {
                    BlockPos next = current.relative(direction);
                    if (visited.contains(next) || !level.hasChunkAt(next)) {
                        continue;
                    }
                    if (connectsTo(level.getBlockState(next))) {
                        visited.add(next);
                        queue.add(next);
                    }
                }
            }
            int height = maxY - minY + 1;
            for (BlockPos pos : cluster) {
                BlockState state = level.getBlockState(pos);
                if (!connectsTo(state)) {
                    continue;
                }
                int layer = pos.getY() - minY;
                int bottom = (int) Math.round(layer * 16.0 / height);
                int top = (int) Math.round((layer + 1) * 16.0 / height);
                if (top < bottom) {
                    top = bottom;
                }
                boolean up = connectsTo(level.getBlockState(pos.above()));
                boolean down = connectsTo(level.getBlockState(pos.below()));
                BlockState updated = state
                        .setValue(TOP_LEVEL, Math.max(0, Math.min(16, top)))
                        .setValue(BOTTOM_LEVEL, Math.max(0, Math.min(16, bottom)))
                        .setValue(UP, up)
                        .setValue(DOWN, down);
                if (!updated.equals(state)) {
                    // 只同步客户端并重画，不触发邻居更新，避免连锁重算。
                    level.setBlock(pos, updated, Block.UPDATE_CLIENTS);
                }
            }
        } finally {
            RECOMPUTING.set(Boolean.FALSE);
        }
    }

    private static boolean connectsTo(BlockState state) {
        return state.getBlock() instanceof VerticalCasingBlock;
    }
}
