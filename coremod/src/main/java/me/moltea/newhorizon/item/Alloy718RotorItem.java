package me.moltea.newhorizon.item;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

/**
 * 镍铌基塔合金转子（2026-12-28）：火箭燃料涡轮发电机的耗材。
 *
 * <p>满耐久可连续工作 <b>24 小时现实时间</b>（20 tps × 86400 s = 1,728,000 tick），
 * 装入火箭燃料涡轮发电机主控槽后，机器每工作 1 tick 消耗 1 点耐久；
 * 耐久归零转子损坏消失，机器停机。
 *
 * <p>不带转子 → 涡轮发电机不工作；放入转子 → 开始发电并切换「有转子」正面贴图。
 */
public class Alloy718RotorItem extends Item {

    /** 满耐久可工作的 tick 数：24 小时现实时间。 */
    public static final int MAX_DURABILITY = 24 * 60 * 60 * 20;

    public Alloy718RotorItem(Properties properties) {
        super(properties);
    }

    /** 剩余可工作 tick 数。 */
    public static int remainingTicks(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !(stack.getItem() instanceof Alloy718RotorItem)) {
            return 0;
        }
        return Math.max(0, stack.getMaxDamage() - stack.getDamageValue());
    }

    /** 把剩余 tick 格式化为「XX小时XX分」。 */
    public static String formatRemaining(int ticks) {
        int totalMinutes = ticks / (20 * 60);
        int hours = totalMinutes / 60;
        int minutes = totalMinutes % 60;
        return hours + "小时" + minutes + "分";
    }

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return stack.isDamaged();
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        int max = Math.max(1, stack.getMaxDamage());
        return Math.round(13.0F * remainingTicks(stack) / (float) max);
    }

    @Override
    public int getBarColor(ItemStack stack) {
        float ratio = remainingTicks(stack) / (float) Math.max(1, stack.getMaxDamage());
        if (ratio > 0.5F) {
            return 0x6FC7FF;
        }
        if (ratio > 0.2F) {
            return 0xFFC24A;
        }
        return 0xFF5A4A;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        int left = remainingTicks(stack);
        tooltip.add(Component.literal("火箭燃料涡轮发电机转子（消耗品）").withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.literal("剩余可用：" + formatRemaining(left) + "（" + left + " / " + MAX_DURABILITY + " tick）")
                .withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.literal("装入火箭燃料涡轮发电机主控：默认无转子不工作").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.literal("每工作 1 tick 消耗 1 点耐久，满耐久可用现实时间 24 小时").withStyle(ChatFormatting.DARK_AQUA));
        tooltip.add(Component.literal("耐久耗尽后转子损坏消失，需换新转子").withStyle(ChatFormatting.DARK_GRAY));
    }
}
