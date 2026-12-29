package me.moltea.newhorizon.mbd;

import com.lowdragmc.mbd2.api.recipe.MBDRecipe;
import com.lowdragmc.mbd2.common.machine.MBDMultiblockMachine;
import com.lowdragmc.mbd2.common.machine.definition.config.event.MachineRecipeModifyEvent;
import com.lowdragmc.mbd2.common.machine.definition.config.event.MachineTickEvent;
import com.lowdragmc.mbd2.common.trait.item.ItemSlotCapabilityTrait;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.block.TurbineSupportFrameBlock;
import me.moltea.newhorizon.item.Alloy718RotorItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

/**
 * 火箭燃料涡轮发电机运行规则（2026-12-28）：
 * <ul>
 *   <li><b>无转子不工作</b>：{@link MachineRecipeModifyEvent.Before} 取消配方；</li>
 *   <li><b>耐久</b>：工作时每 tick 扣 1 点（满 1,728,000 tick = 24 小时现实时间），
 *       耗尽后转子消失并中断配方；</li>
 *   <li><b>外观</b>：转子有无 → 正面 5×5 涡轮支撑架在空/有涡轮槽贴图之间切换；
 *       配方运行态（允许配方）→ 正面有叶涡轮切到 6 帧旋转动画，停机/缺料即静止。</li>
 * </ul>
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID)
public final class RocketFuelTurbineGeneratorEvents {

    /** 上次同步给支撑架的「有转子」外观状态（键 = 维度 + 主控坐标）。 */
    private static final Map<String, Boolean> LAST_FILLED = new ConcurrentHashMap<>();
    /** 上次同步给支撑架的「工作旋转」外观状态（键 = 维度 + 主控坐标）。 */
    private static final Map<String, Boolean> LAST_SPINNING = new ConcurrentHashMap<>();

    private RocketFuelTurbineGeneratorEvents() {
    }

    private static boolean isTarget(MBDMultiblockMachine machine) {
        return machine != null
                && machine.getDefinition() != null
                && RocketFuelTurbineGeneratorMachine.ID.equals(machine.getDefinition().id());
    }

    @SubscribeEvent
    public static void onRecipeModify(MachineRecipeModifyEvent.Before event) {
        if (!(event.getMachine() instanceof MBDMultiblockMachine mm) || !isTarget(mm)) {
            return;
        }
        MBDRecipe recipe = event.getRecipe();
        if (recipe == null || !mm.isFormedValid()) {
            return;
        }
        if (!RocketFuelTurbineGeneratorMachine.hasWorkingRotor(mm)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onMachineTick(MachineTickEvent event) {
        if (!(event.machine instanceof MBDMultiblockMachine mm) || !isTarget(mm)) {
            return;
        }
        final Level level = mm.getLevel();
        if (level == null || level.isClientSide) {
            return;
        }
        final boolean formed = mm.isFormedValid();
        ItemSlotCapabilityTrait slot = UiBind.controllerTrait(
                mm, ItemSlotCapabilityTrait.class, RocketFuelTurbineGeneratorMachine.TRAIT_ROTOR);

        boolean working = mm.getRecipeLogic() != null && mm.getRecipeLogic().isWorking();
        boolean rotorOk = RocketFuelTurbineGeneratorMachine.hasWorkingRotor(mm);

        if (slot != null && slot.storage != null) {
            ItemStack stack = slot.storage.getStackInSlot(0);
            if (working && !rotorOk) {
                // 运行中转子失效/被拔走 → 立刻停机
                if (mm.getRecipeLogic() != null) {
                    mm.getRecipeLogic().interruptRecipe();
                }
                working = false;
            } else if (working && formed) {
                // 每工作 1 tick 扣 1 点耐久
                int damage = stack.getDamageValue() + 1;
                if (damage >= stack.getMaxDamage()) {
                    slot.storage.setStackInSlot(0, ItemStack.EMPTY);
                    if (mm.getRecipeLogic() != null) {
                        mm.getRecipeLogic().interruptRecipe();
                    }
                    rotorOk = false;
                    working = false;
                } else {
                    stack.setDamageValue(damage);
                    if (level.getGameTime() % 20L == 0L) {
                        // 每秒同步一次耐久条/提示（原地改 damage 不会自动同步槽位）
                        slot.storage.setStackInSlot(0, stack.copy());
                    }
                }
            }
        }

        // 正面 5×5 大面贴图：有转子=有叶涡轮，无转子=空涡轮槽
        boolean filled = formed && RocketFuelTurbineGeneratorMachine.hasWorkingRotor(mm);
        // 配方运行态才旋转：停机 / 缺料等待 / 无转子 / 耐久耗尽均静止
        boolean spinning = working && formed && rotorOk;
        String key = level.dimension().location() + "@" + mm.getPos().asLong();
        Boolean last = LAST_FILLED.get(key);
        if (last == null || last != filled) {
            LAST_FILLED.put(key, filled);
            applyFaceVisual(mm, level, filled, spinning);
        }
        Boolean lastSpin = LAST_SPINNING.get(key);
        if (lastSpin == null || lastSpin != spinning) {
            LAST_SPINNING.put(key, spinning);
            applySpinVisual(mm, level, spinning);
        }
    }

    /** 把主控前方同一平面的 5×5 涡轮支撑架切到指定「有/无转子」外观。 */
    private static void applyFaceVisual(MBDMultiblockMachine mm, Level level, boolean filled, boolean spinning) {
        Direction facing = mm.getFrontFacing().orElse(Direction.NORTH);
        Direction lateral = facing.getClockWise();
        BlockPos base = mm.getPos();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = 1; dy <= 5; dy++) {
                BlockPos p = base.relative(lateral, dx).above(dy);
                if (TurbineSupportFrameBlock.isFrame(level.getBlockState(p))) {
                    TurbineSupportFrameBlock.setTurbineVisual(level, p, filled);
                    if (filled) {
                        TurbineSupportFrameBlock.setSpinVisual(level, p, spinning);
                    }
                }
            }
        }
    }

    /** 单独切换 5×5 大面的工作旋转动画（不动 TURBINE 属性）。 */
    private static void applySpinVisual(MBDMultiblockMachine mm, Level level, boolean spinning) {
        Direction facing = mm.getFrontFacing().orElse(Direction.NORTH);
        Direction lateral = facing.getClockWise();
        BlockPos base = mm.getPos();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dy = 1; dy <= 5; dy++) {
                BlockPos p = base.relative(lateral, dx).above(dy);
                if (TurbineSupportFrameBlock.isFrame(level.getBlockState(p))) {
                    TurbineSupportFrameBlock.setSpinVisual(level, p, spinning);
                }
            }
        }
    }

    /** 机器被移除时清理缓存（保持静态表不膨胀）。 */
    public static void forget(Level level, BlockPos pos) {
        if (level != null && pos != null) {
            String key = level.dimension().location() + "@" + pos.asLong();
            LAST_FILLED.remove(key);
            LAST_SPINNING.remove(key);
        }
    }
}
