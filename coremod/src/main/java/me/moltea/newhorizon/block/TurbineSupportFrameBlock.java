package me.moltea.newhorizon.block;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

import com.mojang.serialization.MapCodec;
import me.moltea.newhorizon.NewHorizonCore;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;

/**
 * 涡轮支撑架（2026-12-28）：火箭燃料涡轮发电机正面 5×5 大面 + 机身支承环。
 *
 * <p><b>外观</b>：
 * <ul>
 *   <li>正面（facing）：5×5 拼成一张 80×80 巨型涡轮大面，按 {@link #PIECE} 0..24
 *       取 {@code textures/block/support_frame_front/{empty,filled}/tile_rX_cY.png}
 *       25 张切片之一；{@link #TURBINE} = false 为空涡轮槽（默认），true 为装入转子后的有叶涡轮；</li>
 *   <li>其余五面：718 合金连接纹理（Hilt {@code hilt:connected} cornerless_full）。</li>
 * </ul>
 *
 * <p><b>切片定位</b>：同朝向、同平面的支撑架连通块自动计算行列（以观察者视角左上为 0,0），
 * 放置 / 破坏邻块时整个连通块重算；因此手动搭建与结构构建器自动搭建都能收敛到正确大面。
 */
public class TurbineSupportFrameBlock extends HorizontalDirectionalBlock {

    /** 大面切片编号：row*5 + col（row 自观察者视角顶部数，col 自左侧数，0..24）。 */
    public static final IntegerProperty PIECE = IntegerProperty.create("piece", 0, 24);
    /** 是否装入转子（有叶涡轮）：false=空涡轮槽（默认），true=有转子。 */
    public static final BooleanProperty TURBINE = BooleanProperty.create("turbine");
    /** 是否处于配方运行态（叶片旋转动画）：false=静止，true=6 帧循环旋转贴图。 */
    public static final BooleanProperty SPINNING = BooleanProperty.create("spinning");

    /** 单个连通块最多扫描格数（正常 5×5=25，留余量）。 */
    private static final int MAX_CLUSTER = 64;

    public TurbineSupportFrameBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(PIECE, 12)
                .setValue(TURBINE, false)
                .setValue(SPINNING, false));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return simpleCodec(TurbineSupportFrameBlock::new);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, PIECE, TURBINE, SPINNING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (!level.isClientSide) {
            refreshCluster(level, pos);
        }
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block neighbor,
                                   BlockPos neighborPos, boolean movedByPiston) {
        super.neighborChanged(state, level, pos, neighbor, neighborPos, movedByPiston);
        if (!level.isClientSide) {
            refreshCluster(level, pos);
        }
    }

    /** 重算以 origin 所在连通块的全部切片编号（客户端世界更新但不触发邻块更新，避免递归）。 */
    public static void refreshCluster(Level level, BlockPos origin) {
        BlockState originState = level.getBlockState(origin);
        if (!(originState.getBlock() instanceof TurbineSupportFrameBlock)) {
            return;
        }
        Direction facing = originState.getValue(FACING);
        boolean zPlane = facing.getAxis() == Direction.Axis.Z;
        Direction lateralA = zPlane ? Direction.EAST : Direction.NORTH;
        Direction lateralB = lateralA.getOpposite();

        List<BlockPos> cluster = new ArrayList<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(origin);
        while (!queue.isEmpty() && cluster.size() < MAX_CLUSTER) {
            BlockPos p = queue.poll();
            if (cluster.contains(p)) {
                continue;
            }
            BlockState s = level.getBlockState(p);
            if (!(s.getBlock() instanceof TurbineSupportFrameBlock) || s.getValue(FACING) != facing) {
                continue;
            }
            cluster.add(p);
            for (Direction d : new Direction[] {Direction.UP, Direction.DOWN, lateralA, lateralB}) {
                BlockPos n = p.relative(d);
                if (!cluster.contains(n)) {
                    queue.add(n);
                }
            }
        }
        if (cluster.isEmpty()) {
            return;
        }

        int lx = 0;
        int lz = 0;
        int maxL = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int[] ls = new int[cluster.size()];
        for (int i = 0; i < cluster.size(); i++) {
            BlockPos p = cluster.get(i);
            // 观察者站在正面外侧看向方块：其「左」方向随朝向变化
            switch (facing) {
                case NORTH -> lx = 1;   // 面向南看 → 左 = 东(+x)
                case SOUTH -> lx = -1;  // 面向北看 → 左 = 西(-x)
                case EAST -> lz = 1;    // 面向西看 → 左 = 南(+z)
                case WEST -> lz = -1;   // 面向东看 → 左 = 北(-z)
                default -> lx = 1;
            }
            int l = p.getX() * lx + p.getZ() * lz;
            ls[i] = l;
            if (l > maxL) {
                maxL = l;
            }
            if (p.getY() > maxY) {
                maxY = p.getY();
            }
        }
        for (int i = 0; i < cluster.size(); i++) {
            BlockPos p = cluster.get(i);
            int col = Math.max(0, Math.min(4, maxL - ls[i]));
            int row = Math.max(0, Math.min(4, maxY - p.getY()));
            int piece = row * 5 + col;
            BlockState s = level.getBlockState(p);
            if (s.getValue(PIECE) != piece) {
                level.setBlock(p, s.setValue(PIECE, piece), Block.UPDATE_CLIENTS);
            }
        }
    }

    /** 设置一组支撑架的「有/无转子」外观（控制器调用；UPDATE_CLIENTS 不触发邻块更新）。 */
    public static void setTurbineVisual(LevelAccessor level, BlockPos pos, boolean filled) {
        BlockState s = level.getBlockState(pos);
        if (s.getBlock() instanceof TurbineSupportFrameBlock) {
            boolean changed = false;
            if (s.getValue(TURBINE) != filled) {
                s = s.setValue(TURBINE, filled);
                changed = true;
            }
            if (!filled && s.getValue(SPINNING)) {
                s = s.setValue(SPINNING, false);
                changed = true;
            }
            if (changed) {
                level.setBlock(pos, s, Block.UPDATE_CLIENTS);
            }
        }
    }

    /** 设置一组支撑架的「工作旋转动画」外观（配方运行时开，停机/缺料/无转子时关）。 */
    public static void setSpinVisual(LevelAccessor level, BlockPos pos, boolean spinning) {
        BlockState s = level.getBlockState(pos);
        if (s.getBlock() instanceof TurbineSupportFrameBlock && s.getValue(SPINNING) != spinning) {
            level.setBlock(pos, s.setValue(SPINNING, spinning), Block.UPDATE_CLIENTS);
        }
    }

    /** 供外部检查：是否为本模组的涡轮支撑架。 */
    public static boolean isFrame(BlockState state) {
        return state.getBlock() instanceof TurbineSupportFrameBlock;
    }

    /** 模组 id 常量引用（避免常量折叠告警）。 */
    public static final String MODID = NewHorizonCore.MODID;
}
