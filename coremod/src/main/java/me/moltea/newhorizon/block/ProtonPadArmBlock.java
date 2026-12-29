package me.moltea.newhorizon.block;

import me.moltea.newhorizon.item.TitaniumWrenchItem;
import me.moltea.unbound.block.rocket.RocketBlock;
import me.moltea.unbound.entity.RocketEntity;
import me.moltea.unbound.rocket.RocketTier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;

/**
 * 质子号发射台四角折臂（v33 几何）。
 *
 * <p>放在 6×6 台板 (`unbound:launch_pad`) 的四个角格上：
 * 相对结构锚点（核心格 + coreShift）{@code (dx, dz) ∈ {(-2,-3),(3,-3),(3,2),(-2,2)}}、{@code y = 锚点 − 24}。
 * 方块本身<b>不进</b> {@code RocketStructure.pieces}，只作台面附属件。
 *
 * <p>状态：
 * <ul>
 *   <li>{@link #FACING}：四个角位各对一个朝向（NW→north、NE→east、SE→south、SW→west），
 *       模型基准朝 north 建，其余由 blockstate 的 y 旋转 90/180/270 复用。</li>
 *   <li>{@link #STAGE} 0..4：折臂折下角度 0 / 22.5 / 45 / 67.5 / 90°，0 = 闭合夹住芯级、4 = 折到底让出净空。</li>
 * </ul>
 *
 * <p>发射强校验（由 unbound 侧 {@code Flight.canLift / launch} 调用）：
 * 四角齐全、每台 FACING 必须指向火箭（角位对应朝向，不自动掰正）、且全部 {@code STAGE==0}
 * 才放行；否则起飞被拒并提示「当前发射状态不安全，无法起飞，需要将火箭固定！」。
 * 点火时由 {@link #openAround} 自动松开。
 *
 * <p>朝向调整：手持钛扳手（{@code new_horizoncore:titanium_wrench}）右键夹臂 → 朝向顺时针转 90°。
 *
 * <p>交互（v46 用户要求：必须钛扳手才能改变开合）：
 * 手持钛扳手右键夹臂 → 切换开合（闭合时松开、打开时复原夹紧）；空手右键只提示需要钛扳手。
 * 复原夹紧时 6 格内不能有火箭实体（正在起飞/停靠的火箭），否则提示无法收回。
 * 动画由 BE 每 tick 逐档推进（约 1 秒）。
 */
public class ProtonPadArmBlock extends Block implements EntityBlock {

    public static final EnumProperty<Direction> FACING = HorizontalDirectionalBlock.FACING;
    public static final IntegerProperty STAGE = IntegerProperty.create("stage", 0, 4);

    /**
     * 四个角格相对<b>结构锚点格</b>（核心格 + coreShift）的 (dx, dz)；y 恒为 {@link #ARM_Y_OFFSET}。
     * 2026-12-24：随整箭 27 层紧凑结构（X 整体 +1）同步修正，必须与实际台面夹臂格完全一致，
     * 否则 readyState/openAround 会看错位置导致「永远未夹紧」或夹臂不松开。
     */
    public static final int[][] CORNERS = {{-2, -3}, {3, -3}, {3, 2}, {-2, 2}};
    /** 夹臂相对结构锚点格（核心格 + coreShift）的 Y 偏移：台面层（锚点 91 → 夹臂 67，即 base+0）。 */
    public static final int ARM_Y_OFFSET = -24;
    /** 与 {@link #CORNERS} 一一对应的朝向。 */
    public static final Direction[] FACINGS = {
            Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};

    public ProtonPadArmBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(STAGE, 0));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, STAGE);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState()
                .setValue(FACING, context.getHorizontalDirection())
                .setValue(STAGE, 0);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.setValue(FACING, mirror.mirror(state.getValue(FACING)));
    }

    @Override
    protected net.minecraft.world.level.block.RenderShape getRenderShape(BlockState state) {
        // 折臂与角柱是跨格 + 带铰轴旋转的 3D 网格，JSON 模型（元素坐标限 -16..32）装不下，
        // 改由 BER（ProtonPadArmRenderer）按 FACING + STAGE 现画；方块本体不渲染模型。
        return net.minecraft.world.level.block.RenderShape.INVISIBLE;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ProtonPadArmBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state,
                                                                             BlockEntityType<T> type) {
        if (level.isClientSide) {
            return null;
        }
        return (lvl, pos, st, be) -> {
            if (be instanceof ProtonPadArmBlockEntity arm) {
                ProtonPadArmBlockEntity.serverTick(lvl, pos, st, arm);
            }
        };
    }

    /**
     * 放置时自动对准角位朝向：若附近（下方 25 格处）已存在行星际火箭核心，直接按角位修正 FACING。
     * 玩家先放夹臂后放核心时，{@link #readyState} 也会顺手把朝向掰正。
     */
    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer,
                            ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level.isClientSide) {
            return;
        }
        for (int i = 0; i < 4; i++) {
            BlockPos guess = pos.offset(-CORNERS[i][0], -ARM_Y_OFFSET, -CORNERS[i][1]);
            for (int dx = -3; dx <= 3; dx++) {
                for (int dz = -3; dz <= 3; dz++) {
                    BlockState cs = level.getBlockState(guess.offset(dx, 0, dz));
                    if (cs.getBlock() instanceof RocketBlock rb && rb.tier() == RocketTier.INTERPLANETARY) {
                        if (state.getValue(FACING) != FACINGS[i]) {
                            level.setBlock(pos, state.setValue(FACING, FACINGS[i]), 3);
                        }
                        return;
                    }
                }
            }
        }
    }

    /**
     * 空手右键不再能改变夹臂开合（2026-12-16 用户要求：必须手持钛扳手）。
     * 仅提示需要钛扳手。
     *
     * <p>注意：NeoForge 的交互顺序是先 {@code BlockState.useItemOn} → 再 {@code useWithoutItem}，
     * 只有 {@code useWithoutItem} 不消费事件时才轮到 {@code ItemStack.useOn}。
     * 手持钛扳手时必须返回 {@link InteractionResult#PASS}（或任何不消费的结果），
     * 让 {@link TitaniumWrenchItem#useOn} 真正执行开合 / 旋转逻辑；
     * 旧实现在这里无条件返回 SUCCESS，导致扳手永远点不动夹臂。
     */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hitResult) {
        if (player.getMainHandItem().getItem() instanceof TitaniumWrenchItem
                || player.getOffhandItem().getItem() instanceof TitaniumWrenchItem) {
            // 交给 TitaniumWrenchItem.useOn 处理（客户端也走同一条路径，由 item 内 !isClientSide 门控）。
            return InteractionResult.PASS;
        }
        if (!level.isClientSide) {
            player.displayClientMessage(
                    Component.translatable("message.new_horizoncore.proton_pad_arm.need_titanium"), true);
        }
        return InteractionResult.SUCCESS;
    }

    /**
     * 钛扳手右键切换夹臂开合（服务端调用）：
     * 夹紧（target=0）时松开（target=1）；打开时复原夹紧（target=0），
     * 但 6 格内若有火箭实体（起飞/停靠中）则拒绝并提示，避免夹臂穿过火箭。
     */
    public static boolean toggleClamp(Level level, BlockPos pos, Player player) {
        if (!(level.getBlockEntity(pos) instanceof ProtonPadArmBlockEntity be)) {
            return false;
        }
        if (be.target() == 0) {
            be.setTarget(1);
            if (player != null) {
                player.displayClientMessage(
                        Component.translatable("message.new_horizoncore.proton_pad_arm.released"), true);
            }
            return true;
        }
        if (!level.getEntitiesOfClass(RocketEntity.class, new AABB(pos).inflate(6.0D)).isEmpty()) {
            if (player != null) {
                player.displayClientMessage(
                        Component.translatable("message.new_horizoncore.proton_pad_arm.blocked"), true);
            }
            return true;
        }
        be.setTarget(0);
        if (player != null) {
            player.displayClientMessage(
                    Component.translatable("message.new_horizoncore.proton_pad_arm.clamped"), true);
        }
        return true;
    }

    // ------------------------------------------------------------------
    // 供 unbound 侧（jarpatch 的 Flight）调用的静态助手
    // ------------------------------------------------------------------

    /**
     * 第 i 个角位（0..3）相对<b>结构锚点格</b>的世界坐标。
     * 锚点格 = 核心格 {@code corePos} 加上 {@code RocketBlockEntity.coreShift}（未偏移时为自身）。
     */
    public static BlockPos cornerPos(BlockPos corePos, int i) {
        return corePos.offset(CORNERS[i][0], ARM_Y_OFFSET, CORNERS[i][1]);
    }

    /**
     * 校验四角夹臂状态。
     *
     * @param corePos 结构锚点格（= 火箭核心方块坐标 + {@code coreShift}）
     * @return 0 = 四臂齐全且全部闭合可直接发射；1 = 缺臂或朝向不对；2 = 有臂未全部复位（STAGE != 0）
     */
    public static int readyState(Level level, BlockPos corePos) {
        boolean anyOpen = false;
        for (int i = 0; i < 4; i++) {
            BlockPos p = cornerPos(corePos, i);
            BlockState st = level.getBlockState(p);
            if (!(st.getBlock() instanceof ProtonPadArmBlock)) {
                return 1;
            }
            // 用户 12-16 定稿：夹臂必须臂身朝向火箭（角位正确朝向）才算夹紧；
            // 朝向不对不自动掰正，直接判为未夹紧（不安全，禁止起飞）。
            if (st.getValue(FACING) != FACINGS[i]) {
                return 1;
            }
            if (st.getValue(STAGE) != 0) {
                anyOpen = true;
            }
            // target 已设为打开但动画还没走出第 0 档时，STAGE 仍是 0 —— 同样视为未夹紧
            if (level.getBlockEntity(p) instanceof ProtonPadArmBlockEntity be && be.target() != 0) {
                anyOpen = true;
            }
        }
        return anyOpen ? 2 : 0;
    }

    /** 四角齐全、朝向正确、全部闭合（STAGE==0）→ true。参数为结构锚点格（核心 + coreShift）。 */
    public static boolean ready(Level level, BlockPos corePos) {
        return readyState(level, corePos) == 0;
    }

    /** 起飞流程调用：把四个角位的夹臂全部打开（target=1；BE 每 5 tick 推进一档 stage，共 20 tick = 1.0 s）。参数为结构锚点格。 */
    public static void openAround(Level level, BlockPos corePos) {
        for (int i = 0; i < 4; i++) {
            BlockPos p = cornerPos(corePos, i);
            if (level.getBlockState(p).getBlock() instanceof ProtonPadArmBlock
                    && level.getBlockEntity(p) instanceof ProtonPadArmBlockEntity be) {
                be.open();
            }
        }
    }

    /** 夹臂提示文案（由 unbound 侧拼进 Notice）。 */
    public static Component message(int readyState) {
        return Component.translatable("message.new_horizoncore.proton_pad_arm.unsafe");
    }
}
