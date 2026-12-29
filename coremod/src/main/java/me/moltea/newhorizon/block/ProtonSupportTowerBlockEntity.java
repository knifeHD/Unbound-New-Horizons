package me.moltea.newhorizon.block;

import me.moltea.newhorizon.registry.NHBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 质子号火箭支撑塔（方块在 {@code (-1, 0, 2)}，塔身由 {@code ProtonSupportTowerRenderer} 画）。
 *
 * <p>方块本体只占 1 格（L0 层），塔身网格按局部坐标跨到相邻格并向上延伸 28 格；
 * 无状态、无 tick，仅作为 BER 的载体。
 */
public class ProtonSupportTowerBlockEntity extends BlockEntity {

    public ProtonSupportTowerBlockEntity(BlockPos pos, BlockState state) {
        super(NHBlockEntities.PROTON_SUPPORT_TOWER.get(), pos, state);
    }
}
