package me.moltea.newhorizon.item;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

import java.util.List;

/**
 * 航天飞行员手册（2026-12-25）：蓝皮飞行员教材。
 *
 * <p>右键打开全屏动态 HUD 手册（{@code PilotManualScreen}）：开普勒轨道 / Δv / 转移窗口 /
 * 手操与程序 HUD / 部件 / 星图 / 机动节点 / 宇航员操作，内含可交互演示。Esc 或右上角 ✕ 关闭。</p>
 */
public class PilotManualItem extends Item {

    public PilotManualItem(Properties props) {
        super(props);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide) {
            new me.moltea.newhorizon.client.gui.PilotManualScreen().open();
            return InteractionResultHolder.success(stack);
        }
        return InteractionResultHolder.sidedSuccess(stack, false);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.new_horizoncore.pilot_manual").withStyle(ChatFormatting.GRAY));
    }
}
