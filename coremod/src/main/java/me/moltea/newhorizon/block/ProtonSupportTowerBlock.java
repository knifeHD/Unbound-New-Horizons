package me.moltea.newhorizon.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 质子号火箭支撑塔（v41）。
 *
 * <p>放在发射台 +z 边沿 {@code (-1, 0, 2)}（相对核心格 {@code (0,25,0)}）。
 * 塔身 2 格宽 × 28 格高，元素模型（坐标限 0..16）装不下 → 方块本体
 * {@link RenderShape#INVISIBLE}，由 {@code client.ProtonSupportTowerRenderer} 按 BER 画钢格构塔 + 顶部红色航标灯。
 */
public class ProtonSupportTowerBlock extends Block implements EntityBlock {

    public ProtonSupportTowerBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new ProtonSupportTowerBlockEntity(pos, state);
    }
}
