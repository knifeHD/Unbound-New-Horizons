package me.moltea.newhorizon.item;

import java.util.List;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.block.ProtonPadArmBlock;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.Tier;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;

/**
 * 电动扳手（HV，2026-12-27 用户定稿）。
 *
 * <p><b>定位</b>：电动工具系列最高档，等级 5（高于钛扳手 4），兼容钛扳手及以下所有扳手等级
 * （t1~t4 通吃），并是唯一能拆/旋转 t5 方块（精英高端机器[装配机除外]、HV 接口、
 * MEK 全部管道、精英 MEK 工厂）的扳手。工具等级见 {@link WrenchTier#ELECTRIC}：
 * 下界合金级挖掘 + 20% 速度（10.8），扳手头耐久 6087（3× 高级 MV 2029 = 6087）。
 *
 * <p><b>两条耐久</b>（与电钻/链锯一致）：
 * <ol>
 *   <li>扳手头耐久 = 标准 damage，上限 6087；归零 → 工具永久损毁，返还一枚电动扳手单元。</li>
 *   <li>电量 = CustomData 整数 {@code Charge}，上限 29400 次（3× 高级 MV 9800）；
 *       拆 1 台机器或旋转 1 次扣 1 次；归零拆不动/转不动（速度归零），可标准 FE 充电续用。</li>
 * </ol>
 * 换率 1 次 = 1 FE。默认合成出来是没电款（同电钻/链锯）。
 *
 * <p><b>旋转</b>：下蹲 + 右键受管机器方块，按顺时针旋转 facing / horizontal_facing 90°（扣 1 次电量）。
 * 普通扳手在 KubeJS 的旋转事件里被要求 wt &gt;= need，电动扳手改由本类 {@link #useOn} 处理
 * （KubeJS 里显式跳过电动扳手），从而实现「t5 只能由电动扳手旋转 / 拆」。
 */
public class ElectricWrenchItem extends TitaniumWrenchItem {

    /** 1 次操作电量换算 FE：1 次 = 1 FE。 */
    public static final int FE_PER_CHARGE = 1;
    /** 电量上限：3 × 高级(MV)电动工具 9800 = 29400 次（HV 档，2026-12-27 用户定稿）。 */
    public static final int CHARGE_USES = 29_400;

    private static final String TAG_CHARGE = "Charge";

    /** 损毁时返还的电动扳手单元（由 NHItems 注册后注入）。 */
    private final Item returnedUnit;

    public ElectricWrenchItem(Tier tier, Item.Properties props, Item returnedUnit) {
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

    // ── 下蹲 + 右键：旋转受管机器（含 t5；KubeJS 已跳过电动扳手的旋转）───────────
    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Level level = ctx.getLevel();
        BlockPos pos = ctx.getClickedPos();
        BlockState state = level.getBlockState(pos);
        // 发射台夹臂：沿用钛扳手行为（开合 / 潜行旋转）
        if (state.getBlock() instanceof ProtonPadArmBlock) {
            return super.useOn(ctx);
        }
        Player player = ctx.getPlayer();
        if (player == null || !player.isShiftKeyDown()) {
            return super.useOn(ctx);
        }
        int need = requiredTier(state);
        if (need <= 0) {
            return super.useOn(ctx);
        }
        ItemStack stack = ctx.getItemInHand();
        if (!level.isClientSide) {
            if (getCharge(stack) <= 0) {
                player.displayClientMessage(Component.translatable(
                                "message.new_horizoncore.electric_wrench.no_charge")
                        .withStyle(ChatFormatting.RED), true);
                return InteractionResult.SUCCESS;
            }
            Property<?> target = facingProperty(state);
            if (target != null) {
                BlockState rotated = rotateFacing(state, target);
                if (rotated != null) {
                    level.setBlock(pos, rotated, 3);
                    if (!player.hasInfiniteMaterials()) {
                        consumeCharge(stack);
                    }
                    return InteractionResult.CONSUME;
                }
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    /** 由 KubeJS 写入的 t1..t5 标签判断方块所需扳手等级（0=非受管方块）。 */
    private static int requiredTier(BlockState state) {
        if (state.is(WrenchTier.WRENCH_MINEABLE_T5)) return 5;
        if (state.is(WrenchTier.WRENCH_MINEABLE_T4)) return 4;
        if (state.is(WrenchTier.WRENCH_MINEABLE_T3)) return 3;
        if (state.is(WrenchTier.WRENCH_MINEABLE_T2)) return 2;
        if (state.is(WrenchTier.WRENCH_MINEABLE_T1)) return 1;
        return 0;
    }

    private static Property<?> facingProperty(BlockState state) {
        for (Property<?> p : state.getProperties()) {
            String n = p.getName();
            if ("facing".equals(n) || "horizontal_facing".equals(n)) {
                return p;
            }
        }
        return null;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static BlockState rotateFacing(BlockState state, Property<?> prop) {
        Object cur = state.getValue((Property) prop);
        if (cur instanceof Direction d) {
            return state.setValue((Property) prop, d.getClockWise());
        }
        return null;
    }

    // ── 电量（CustomData Charge，同电钻/链锯口径）────────────────────────────
    private static CompoundTag data(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
    }

    /** 当前电量（可操作次数）；缺省 0（合成品没电，需 FE 充能）。 */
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
        return stack.getItem() instanceof ElectricWrenchItem ? CHARGE_USES : 0;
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
        return stack.getItem() instanceof ElectricWrenchItem && getCharge(stack) <= 0;
    }

    public static float chargeRatio(ItemStack stack) {
        int max = getMaxCharge(stack);
        return max > 0 ? Mth.clamp(getCharge(stack) / (float) max, 0f, 1f) : 0f;
    }

    // ── 损毁返还电动扳手单元 ──────────────────────────────────────────────────
    public static void refundOnRealBreak(Item brokenItem, LivingEntity holder) {
        if (!(brokenItem instanceof ElectricWrenchItem wrench) || holder == null) {
            return;
        }
        Item unit = wrench.refundUnit();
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
        NewHorizonCore.LOG.info("[UB-WRENCH-REFUND] 电动扳手 {} 耐久耗尽，已返还电动扳手单元 {} 给 {}",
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
        tooltip.add(Component.translatable("tooltip.new_horizoncore.electric_wrench.head",
                stack.getMaxDamage() - stack.getDamageValue(), stack.getMaxDamage())
                .withStyle(ChatFormatting.GRAY));
        ChatFormatting cc = charge > max * 0.5f ? ChatFormatting.AQUA
                : (charge > max * 0.2f ? ChatFormatting.YELLOW : ChatFormatting.RED);
        tooltip.add(Component.translatable("tooltip.new_horizoncore.electric_wrench.charge",
                charge, max).withStyle(cc));
        tooltip.add(Component.translatable("tooltip.new_horizoncore.electric_wrench.recharge",
                FE_PER_CHARGE, max * FE_PER_CHARGE).withStyle(ChatFormatting.DARK_GRAY));
        tooltip.add(Component.translatable("tooltip.new_horizoncore.electric_wrench.tier")
                .withStyle(ChatFormatting.GREEN));
    }
}
