package me.moltea.newhorizon.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 精英水冰熔水器 {@code elite_ice_melter} —— 单方块，精英高端外壳 + 青蓝熔冰视窗。
 *
 * <p>交互、朝向、ticker、拆掉吐物品全部复用 {@link IceMelterBlock}，
 * 只把方块实体换成 {@link EliteIceMelterBlockEntity}（4 路并行 / 1408 FE/t·路）。
 */
public final class EliteIceMelterBlock extends IceMelterBlock {

    public EliteIceMelterBlock(Properties properties) {
        super(properties);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new EliteIceMelterBlockEntity(pos, state);
    }
}
