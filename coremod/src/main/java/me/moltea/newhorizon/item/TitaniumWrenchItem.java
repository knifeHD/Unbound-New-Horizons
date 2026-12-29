package me.moltea.newhorizon.item;

import java.util.List;

import me.moltea.newhorizon.block.ProtonPadArmBlock;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Tier;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 钛扳手（{@code new_horizoncore:titanium_wrench}）。
 *
 * <p>除保留机械扳手的镐类挖掘行为外（拆机器），负责质子号发射台夹臂的全部调整：
 * <ul>
 *   <li>普通右键 {@link ProtonPadArmBlock} → 切换开合（松开 / 复原夹紧）；</li>
 *   <li>潜行 + 右键夹臂 → 夹臂 {@code FACING} 顺时针旋转 90°（依次 N→E→S→W）。</li>
 * </ul>
 * 夹臂必须臂身朝向火箭且夹紧才算固定，否则起飞被拒。
 */
public class TitaniumWrenchItem extends PickaxeItem {

    public TitaniumWrenchItem(Tier tier, Properties properties) {
        super(tier, properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        final Level level = ctx.getLevel();
        final BlockPos pos = ctx.getClickedPos();
        final BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof ProtonPadArmBlock) {
            if (!level.isClientSide) {
                final Player player = ctx.getPlayer();
                if (player != null && player.isShiftKeyDown()) {
                    // 潜行右键：旋转夹臂朝向（顺时针 90°）
                    final Direction cur = state.getValue(ProtonPadArmBlock.FACING);
                    level.setBlock(pos, state.setValue(ProtonPadArmBlock.FACING, cur.getClockWise()), 3);
                    player.displayClientMessage(
                            Component.translatable("message.new_horizoncore.titanium_wrench.rotated"), true);
                } else {
                    // 普通右键：切换夹臂开合（松开 / 复原夹紧）
                    ProtonPadArmBlock.toggleClamp(level, pos, player);
                }
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        return super.useOn(ctx);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip,
                                TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.new_horizoncore.titanium_wrench")
                .withStyle(ChatFormatting.GRAY));
    }
}
