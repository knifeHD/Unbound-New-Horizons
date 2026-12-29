package me.moltea.newhorizon.block;

import me.moltea.unbound.block.rocket.RocketBlock;
import me.moltea.unbound.rocket.RocketTier;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 质子号核心舱（火星主舱 / 金星克隆舱，2026-12-16 用户要求）。
 *
 * <p>继承 unbound 的 {@link RocketBlock}（tier 固定 {@link RocketTier#INTERPLANETARY}）：
 * <ul>
 *   <li>放下的那一格就是核心格 {@code (0,25,0)}（28 层结构里保存下来的一块 = 载荷段 L25 的 4×4 中心之一）；</li>
 *   <li>自带 {@code RocketBlockEntity}（BE 类型仍走 unbound 的 INTERPLANETARY 火箭 BE，
 *       由 jarpatch 在 {@code ModBlockEntities.rocketBlocks()} 里把本模组两个舱室方块并入有效方块集合）；</li>
 *   <li>右键 / 自动成型 / 飞行 / 落地 / 返航全部沿用 {@code RocketBlock} 体系；</li>
 *   <li>方块 ID 决定 A/B 变体：{@code proton_cabin_mars} → A（火星载荷），
 *       {@code proton_cabin_venus} → B（金星载荷），见 {@code RocketBlockEntity.resolveVariant}。</li>
 * </ul>
 *
 * <p><b>渲染（用户 2026-12-16 纠偏：核心舱未成形时也是方块形态，不要整箭/球体占位）</b>：
 * <ul>
 *   <li>{@code assembled=false}（未成形，单块放置/搭建期）→ {@link RenderShape#MODEL}：
 *       由自己的方块模型画独立舱体（火星钟形返回舱 / 金星上升级乘员舱），物品栏同模型（立体）；
 *       BER 由 jarpatch 在 {@code ClientHooks$6.visible} 里按 RenderShape.MODEL 跳过；</li>
 *   <li>{@code assembled=true}（成型后）→ {@link RenderShape#INVISIBLE}：
 *       由核心 BE 画一整枚质子号（{@code proton_ship_mars_assembled} / {@code proton_lander_venus_assembled}）。</li>
 * </ul>
 */
public class ProtonCabinBlock extends RocketBlock {

    public ProtonCabinBlock(BlockBehaviour.Properties properties) {
        super(RocketTier.INTERPLANETARY, properties);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return Boolean.TRUE.equals(state.getValue(ASSEMBLED)) ? RenderShape.INVISIBLE : RenderShape.MODEL;
    }

    /**
     * 成型后整箭由核心 BE 的模型表现；核心舱方块本体藏进模型内部（无选取框/无碰撞），
     * 避免它作为 1×1 方块在整流罩里“露馅”（其角落半径 1.414 格大于整流罩半径）。
     * 未成型时保持完整方块形状（可选取、可支撑玩家搭建）。
     */
    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Boolean.TRUE.equals(state.getValue(ASSEMBLED)) ? Shapes.empty() : Shapes.block();
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Boolean.TRUE.equals(state.getValue(ASSEMBLED)) ? Shapes.empty() : Shapes.block();
    }

    @Override
    protected VoxelShape getOcclusionShape(BlockState state, BlockGetter level, BlockPos pos) {
        return Boolean.TRUE.equals(state.getValue(ASSEMBLED)) ? Shapes.empty() : Shapes.block();
    }
}
