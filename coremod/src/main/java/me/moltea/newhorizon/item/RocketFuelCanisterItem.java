package me.moltea.newhorizon.item;

import java.util.List;

import me.moltea.newhorizon.rocket.RocketFuel;
import me.moltea.newhorizon.rocket.VoidDimension;
import me.moltea.newhorizon.rocket.VoidService;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;

/**
 * 火箭燃料加注器（2026-12-22 用户定稿）：手持道具，30 B（30,000 mB）容量。
 *
 * <ul>
 *   <li>空加注器在基础/高级灌装机中装入火箭燃料：煤油(RP-1) {@code unbound:rocket_fuel} 或氢氧燃料
 *       {@code kubejs:hydrolox}（同一加注器同一时间只能装一种）；</li>
 *   <li>地面/主世界：手持右键火箭实体直接加注（见 {@code LunarRocketEntity.interact}）；</li>
 *   <li>太空（虚空维度）：驾驶员按两下 Shift 离舱进入太空 EVA，靠近火箭并面向箭体右键加注；</li>
 *   <li>加注器内的燃料按 1000 mB = 1 桶 = 1 个燃料槽单位换算；火箭加满 / 种类不同时不会消耗。</li>
 * </ul>
 */
public class RocketFuelCanisterItem extends Item {

    public static final String TAG_FUEL = "Fuel";
    public static final String TAG_TYPE = "FuelType";

    public RocketFuelCanisterItem(Properties properties) {
        super(properties.stacksTo(1));
    }

    private static CompoundTag data(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
    }

    private static void write(ItemStack stack, CompoundTag tag) {
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    public static int getFuelMb(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !(stack.getItem() instanceof RocketFuelCanisterItem)) {
            return 0;
        }
        return Math.max(0, Math.min(RocketFuel.CANISTER_CAPACITY_MB, data(stack).getInt(TAG_FUEL)));
    }

    public static int getFuelType(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return RocketFuel.KEROSENE;
        }
        return RocketFuel.clampType(data(stack).getInt(TAG_TYPE));
    }

    public static void setFuel(ItemStack stack, int fuelType, int mb) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        CompoundTag tag = data(stack);
        int v = Math.max(0, Math.min(RocketFuel.CANISTER_CAPACITY_MB, mb));
        if (v <= 0) {
            tag.remove(TAG_FUEL);
            tag.remove(TAG_TYPE);
        } else {
            tag.putInt(TAG_FUEL, v);
            tag.putInt(TAG_TYPE, RocketFuel.clampType(fuelType));
        }
        write(stack, tag);
    }

    /**
     * 向加注器灌入燃料（灌装机调用）。
     *
     * @return 实际接收 mB；种类不同或已满返回 0
     */
    public static int fill(ItemStack stack, int fuelType, int mb) {
        if (stack == null || stack.isEmpty() || !(stack.getItem() instanceof RocketFuelCanisterItem) || mb <= 0) {
            return 0;
        }
        int cur = getFuelMb(stack);
        int type = RocketFuel.clampType(fuelType);
        if (cur > 0 && getFuelType(stack) != type) {
            return 0; // 不能混装两种燃料
        }
        int accept = Math.min(mb, RocketFuel.CANISTER_CAPACITY_MB - cur);
        if (accept <= 0) {
            return 0;
        }
        setFuel(stack, type, cur + accept);
        return accept;
    }

    /** 消耗加注器内燃料，返回实际消耗量。 */
    public static int drain(ItemStack stack, int mb) {
        if (stack == null || stack.isEmpty() || mb <= 0) {
            return 0;
        }
        int cur = getFuelMb(stack);
        int take = Math.min(mb, cur);
        if (take <= 0) {
            return 0;
        }
        setFuel(stack, getFuelType(stack), cur - take);
        return take;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide) {
            // 客户端：虚空里手持加注器右键交给服务端做 EVA 面向/距离判定；主世界右键实体走实体交互
            return InteractionResultHolder.success(stack);
        }
        if (VoidDimension.isVoid(level) && player instanceof net.minecraft.server.level.ServerPlayer sp
                && VoidService.isDoingEva(sp)) {
            boolean ok = VoidService.refuelFromEva(sp, stack);
            return ok ? InteractionResultHolder.success(stack)
                    : InteractionResultHolder.consume(stack);
        }
        if (VoidDimension.isVoid(level)) {
            player.sendSystemMessage(Component.literal(
                    "太空中加注燃料需要先按两下 Shift 离舱进入太空 EVA，靠近火箭并面向箭体右键使用加注器"));
        }
        return InteractionResultHolder.pass(stack);
    }

    @Override
    public boolean isBarVisible(ItemStack stack) {
        return getFuelMb(stack) > 0;
    }

    @Override
    public int getBarWidth(ItemStack stack) {
        return Math.round(13.0F * getFuelMb(stack) / (float) RocketFuel.CANISTER_CAPACITY_MB);
    }

    @Override
    public int getBarColor(ItemStack stack) {
        return getFuelType(stack) == RocketFuel.HYDROLOX ? 0x7FD8FF : 0xFFB04A;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        int mb = getFuelMb(stack);
        int type = getFuelType(stack);
        tooltip.add(Component.literal(String.format("燃料：%.2f B / 30.00 B（%s）",
                mb / 1000.0, mb > 0 ? RocketFuel.nameZh(type) : "空")).withStyle(mb > 0 ? ChatFormatting.AQUA : ChatFormatting.GRAY));
        tooltip.add(Component.literal("在 基础/高级灌装机 中装入：煤油(RP-1) 或 氢氧燃料").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.literal("氢氧燃料：太空段续航 +30%（真空比冲 ×1.30）").withStyle(ChatFormatting.DARK_AQUA));
        tooltip.add(Component.literal("地面：右键火箭加注；太空：两下 Shift 离舱 EVA 后靠近并面向火箭右键").withStyle(ChatFormatting.DARK_GRAY));
        tooltip.add(Component.literal("1 桶（1000 mB）= 火箭 1 个燃料槽单位；不同燃料不可混加").withStyle(ChatFormatting.DARK_GRAY));
    }
}
