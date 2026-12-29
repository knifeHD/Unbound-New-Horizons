package me.moltea.newhorizon.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

/**
 * 5N 超强集热线圈（2026-12-29）。
 *
 * <p>与既有 5 档 HTR 线圈（{@code new_horizoncore:htr_coil_mk1..5}，MBD2 部件）不同，
 * 本方块是普通 {@link Block}：MBD2 部件走自己的 BER 渲染路径，永远拿不到 Fusion connecting
 * 需要的 ModelData（含世界/坐标），所以用 MBD2 部件做不了连接纹理；普通方块走原版
 * blockstate 渲染，可以完整使用 Fusion {@code fusion:connecting} 的 pieced 五图块连接纹理。
 *
 * <p>{@link #LIT} 由 {@code HtrEvents} 在 HTR 配方状态切换 / 结构失效时同步：
 * 位于成型 HTR 中且机器实际工作时切到炽热态（模型切到发光图集、亮度 13），否则回冷态。
 * 它同时被 {@code HtrMachine} 的结构线圈位接受，接替已移除的 MK4 托林线圈，
 * 判档按第 4 档计算（拥有原托林线圈的功率与性能）。
 */
public class HeatCollectorCoilBlock extends Block {

    /** 炽热态（HTR 工作中）。 */
    public static final BooleanProperty LIT = BlockStateProperties.LIT;

    public HeatCollectorCoilBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(LIT, false));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return simpleCodec(HeatCollectorCoilBlock::new);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(LIT);
    }
}
