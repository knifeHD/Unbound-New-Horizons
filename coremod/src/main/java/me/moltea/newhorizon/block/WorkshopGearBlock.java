package me.moltea.newhorizon.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

/**
 * 「火箭组装车间」内部设备方块（2026-12-27 用户定稿）：组装机械臂 / 组装传送带 / 焊枪。
 *
 * <p>与汽轮机转子（{@link RotorBlock}）同一套成型切换：
 * <ul>
 *   <li>未成型（{@code assembled=false}）：普通 cube 模型，玩家摆结构时能看清放的是什么；</li>
 *   <li>已成型（{@code assembled=true}）：本体方块不渲染，改由 {@code client.WorkshopGearRenderer}
 *       画 3D 模型；机器工作时按类型播动画（机械臂伸抓回摆 / 传送带滚动 / 焊枪摆臂扫描）；</li>
 *   <li>散架或主控心跳超时（100t）：自动退回未成型方块外观。</li>
 * </ul>
 * 朝向不写进方块状态（只在主控成型时由主控按传送带相对位置算好写进方块实体），
 * 因此本方块没有 facing 属性，摆放时也不怕朝向摆反。
 */
public class WorkshopGearBlock extends Block implements EntityBlock {

    /** 设备种类：机械臂 / 传送带 / 焊枪。 */
    public enum Kind {
        ARM, CONVEYOR, WELDER
    }

    /** 是否已被多方块结构认领（认领后本体模型隐藏，改画 3D）。 */
    public static final BooleanProperty ASSEMBLED = BooleanProperty.create("assembled");

    private final Kind kind;

    public WorkshopGearBlock(Kind kind, Properties properties) {
        super(properties);
        this.kind = kind;
        registerDefaultState(stateDefinition.any().setValue(ASSEMBLED, Boolean.FALSE));
    }

    public Kind kind() {
        return kind;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(ASSEMBLED);
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return state.getValue(ASSEMBLED) ? RenderShape.INVISIBLE : RenderShape.MODEL;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new WorkshopGearBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state,
                                                                 BlockEntityType<T> type) {
        return (lvl, pos, st, be) -> {
            if (be instanceof WorkshopGearBlockEntity gear) {
                gear.tick();
            }
        };
    }
}
