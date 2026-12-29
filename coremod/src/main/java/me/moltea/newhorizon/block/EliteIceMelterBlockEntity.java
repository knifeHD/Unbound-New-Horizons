package me.moltea.newhorizon.block;

import me.moltea.newhorizon.registry.NHBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 精英水冰熔水器 {@code elite_ice_melter} 的方块实体。
 *
 * <p>只切档位到 {@link IceMelterBlockEntity.Tier#ELITE}：
 * 600,000 FE / 20,480 FE·t⁻¹ 接收、1408 FE/t·路、70t/块、32,000 mB 罐、4 路并行、
 * 编程电路 0~8（1~8 号配方见 {@link IceMelterBlockEntity#eliteRecipes()}），
 * 其余逻辑与菜单/能力/存档完全复用基础款骨架。
 */
public final class EliteIceMelterBlockEntity extends IceMelterBlockEntity {

    public EliteIceMelterBlockEntity(BlockPos pos, BlockState state) {
        super(pos, state, Tier.ELITE, NHBlockEntities.ELITE_ICE_MELTER.get());
    }
}
