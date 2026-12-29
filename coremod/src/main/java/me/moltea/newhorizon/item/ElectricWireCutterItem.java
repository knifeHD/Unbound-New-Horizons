package me.moltea.newhorizon.item;

import java.util.List;

import me.moltea.newhorizon.NewHorizonCore;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.Tier;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 电动剪线钳（HV，2026-12-27 用户定稿）：电动工具系列剪线钳档，沿用电动扳手同一套 HV 口径。
 *
 * <p><b>范围</b>：等级 4（见 {@link CutterTier#ELECTRIC}），兼容钛剪线钳及以下全部等级
 * （t1~t3 通吃），并额外覆盖 t4 专属档（精英通用线缆）；EIO 全系导管照旧可剪，
 * 但「充能银能量导管」变体仅本钳可破坏（由 {@code WrenchBlockSpeedMixin} 按导管组件门禁）。
 * 下界合金级挖掘 + 20% 速度（10.8），钳头耐久 6087（3 × 高级 MV 2029），电量 29400 次
 * （3 × 高级 MV 9800），1 次 = 1 FE。
 *
 * <p><b>两条耐久</b>（与电钻/链锯/电动扳手一致）：
 * <ol>
 *   <li>钳头耐久 = 标准 damage，上限 6087；归零 → 工具永久损毁，返还一枚电动剪线钳单元。</li>
 *   <li>电量 = CustomData 整数 {@code Charge}，上限 29400 次（每剪 1 个方块/导线扣 1 次）；
 *       归零剪不动（速度归零），可标准 FE 充电续用。</li>
 * </ol>
 * 合成出来默认没电（同电钻/链锯/电动扳手）。继承 {@link WireCutterItem}，保留 IE 剪线钳
 * 「参与合成扣 1 点耐久、工具不消耗」的行为。
 */
public class ElectricWireCutterItem extends WireCutterItem {

    /** 1 次操作电量换算 FE：1 次 = 1 FE。 */
    public static final int FE_PER_CHARGE = 1;
    /** 电量上限：3 × 高级(MV)电动工具 9800 = 29400 次（HV 档，对齐电动扳手）。 */
    public static final int CHARGE_USES = 29_400;

    private static final String TAG_CHARGE = "Charge";

    /** 损毁时返还的电动剪线钳单元（由 NHItems 注册后注入）。 */
    private final Item returnedUnit;

    public ElectricWireCutterItem(Tier tier, Item.Properties props, Item returnedUnit) {
        super(tier, props.attributes(PickaxeItem.createAttributes(tier, 1.0f, -2.8f)));
        this.returnedUnit = returnedUnit;
    }

    /** 损毁时返还的电动单元物品（给 mixin 缓存用）。 */
    public Item refundUnit() {
        return returnedUnit;
    }

    // ── 挖掘：扣电量（耐久由 DiggerItem.mineBlock 走原生 damage）────────────────
    @Override
    public boolean mineBlock(ItemStack stack, Level level, BlockState state, BlockPos pos,
                             LivingEntity entity) {
        boolean result = super.mineBlock(stack, level, state, pos, entity);
        if (!entity.hasInfiniteMaterials()) {
            consumeCharge(stack);
        }
        return result;
    }

    // ── 电量（CustomData Charge，同电钻/链锯/电动扳手口径）────────────────────
    private static CompoundTag data(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
    }

    /** 当前电量（可剪次数）；缺省 0（合成品没电，需 FE 充能）。 */
    public static int getCharge(ItemStack stack) {
        CompoundTag tag = data(stack);
        if (!tag.contains(TAG_CHARGE)) {
            return 0;
        }
        return Mth.clamp(tag.getInt(TAG_CHARGE), 0, CHARGE_USES);
    }

    public static void setCharge(ItemStack stack, int value) {
        CompoundTag tag = data(stack);
        tag.putInt(TAG_CHARGE, Mth.clamp(value, 0, CHARGE_USES));
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    public static int getMaxCharge(ItemStack stack) {
        return stack.getItem() instanceof ElectricWireCutterItem ? CHARGE_USES : 0;
    }

    public static boolean consumeCharge(ItemStack stack) {
        int cur = getCharge(stack);
        if (cur <= 0) {
            return false;
        }
        setCharge(stack, cur - 1);
        return true;
    }

    public static int receiveFE(ItemStack stack, int maxReceive, boolean simulate) {
        int chargeMax = getMaxCharge(stack);
        if (chargeMax <= 0) {
            return 0;
        }
        int capFE = chargeMax * FE_PER_CHARGE;
        int cur = getCharge(stack) * FE_PER_CHARGE;
        int accepted = Math.max(0, Math.min(maxReceive, capFE - cur));
        int whole = (accepted / FE_PER_CHARGE) * FE_PER_CHARGE;
        if (!simulate && whole > 0) {
            setCharge(stack, getCharge(stack) + whole / FE_PER_CHARGE);
        }
        return whole;
    }

    public static int extractFE(ItemStack stack, int maxExtract, boolean simulate) {
        return 0;
    }

    public static int getFEStored(ItemStack stack) {
        return getCharge(stack) * FE_PER_CHARGE;
    }

    public static int getFECapacity(ItemStack stack) {
        return getMaxCharge(stack) * FE_PER_CHARGE;
    }

    public static boolean isDepleted(ItemStack stack) {
        return stack.getItem() instanceof ElectricWireCutterItem && getCharge(stack) <= 0;
    }

    public static float chargeRatio(ItemStack stack) {
        int max = getMaxCharge(stack);
        return max > 0 ? Mth.clamp(getCharge(stack) / (float) max, 0f, 1f) : 0f;
    }

    // ── 损毁返还电动剪线钳单元 ─────────────────────────────────────────────────
    public static void refundOnRealBreak(Item brokenItem, LivingEntity holder) {
        if (!(brokenItem instanceof ElectricWireCutterItem cutter) || holder == null) {
            return;
        }
        Item unit = cutter.refundUnit();
        if (unit == null || unit == net.minecraft.world.item.Items.AIR) {
            return;
        }
        ItemStack refund = new ItemStack(unit);
        if (holder instanceof Player player) {
            if (!player.getInventory().add(refund)) {
                player.drop(refund, false);
            }
        } else {
            holder.spawnAtLocation(refund);
        }
        NewHorizonCore.LOG.info("[UB-CUTTER-REFUND] 电动剪线钳 {} 耐久耗尽，已返还电动剪线钳单元 {} 给 {}",
                net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(brokenItem),
                net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(unit),
                holder.getName().getString());
    }

    // ── 工具提示 ─────────────────────────────────────────────────────────────
    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context,
                                List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, context, tooltip, flag);
        int charge = getCharge(stack);
        int max = getMaxCharge(stack);
        tooltip.add(Component.translatable("tooltip.new_horizoncore.electric_wire_cutter.head",
                stack.getMaxDamage() - stack.getDamageValue(), stack.getMaxDamage())
                .withStyle(ChatFormatting.GRAY));
        ChatFormatting cc = charge > max * 0.5f ? ChatFormatting.AQUA
                : (charge > max * 0.2f ? ChatFormatting.YELLOW : ChatFormatting.RED);
        tooltip.add(Component.translatable("tooltip.new_horizoncore.electric_wire_cutter.charge",
                charge, max).withStyle(cc));
        tooltip.add(Component.translatable("tooltip.new_horizoncore.electric_wire_cutter.recharge",
                FE_PER_CHARGE, max * FE_PER_CHARGE).withStyle(ChatFormatting.DARK_GRAY));
        tooltip.add(Component.translatable("tooltip.new_horizoncore.electric_wire_cutter.tier")
                .withStyle(ChatFormatting.GREEN));
    }
}
