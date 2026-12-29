package me.moltea.newhorizon.mbd;

import com.lowdragmc.mbd2.api.machine.IMultiPart;
import com.lowdragmc.mbd2.api.recipe.MBDRecipe;
import com.lowdragmc.mbd2.api.recipe.RecipeLogic;
import com.lowdragmc.mbd2.api.recipe.content.Content;
import com.lowdragmc.mbd2.common.capability.recipe.ForgeEnergyRecipeCapability;
import com.lowdragmc.mbd2.common.machine.MBDMachine;
import com.lowdragmc.mbd2.common.machine.MBDMultiblockMachine;
import com.lowdragmc.mbd2.common.machine.definition.config.event.MachineRecipeModifyEvent;
import com.lowdragmc.mbd2.common.machine.definition.config.event.MachineTickEvent;
import me.moltea.newhorizon.NewHorizonCore;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

/**
 * 火箭组装车间运行规则（2026-12-27）：
 * <ul>
 *   <li><b>双电源超频</b>（用户定稿）：第 1 个电源口正常运行；第 2 个电源口起每多 1 口
 *       = 配方时长 ×0.5、功率 ×2（总耗电不变），逐口叠加；HV 电源输入口沿用 2026-12-26 口径
 *       每个再 +1 级超频。本机电源口上限 2（MV/HV），最多 1 基础级 + 2 个 HV 加成。</li>
 *   <li><b>设备驱动</b>：成型后由 {@link WorkshopGearDrive} 认领机械臂 / 传送带 / 焊枪，
 *       切 3D 模型并按是否工作中驱动动画；散架释放。</li>
 *   <li><b>输出堵塞</b>（用户定稿）：配方做完但输出口塞不下时 MBD 配方逻辑停在满进度等待，
 *       这里把等待原因统一改成中文「输出堵塞」，主控 GUI 状态页与悬停提示直接显示红字。</li>
 * </ul>
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID)
public final class RocketAssemblyEvents {

    private RocketAssemblyEvents() {
    }

    private static boolean isWorkshop(MBDMachine machine) {
        return machine != null && machine.getDefinition().id().equals(RocketAssemblyWorkshopMachine.ID);
    }

    // ---------------- 电源口超频（配方启动前） ----------------

    @SubscribeEvent
    public static void onRecipeModify(MachineRecipeModifyEvent.Before event) {
        if (!(event.getMachine() instanceof MBDMultiblockMachine mm) || !isWorkshop(mm)) {
            return;
        }
        MBDRecipe recipe = event.getRecipe();
        if (recipe == null || !mm.isFormedValid()) {
            return;
        }
        int energyPorts = 0;
        int hvInputs = 0;
        for (IMultiPart part : mm.getParts()) {
            if (!(part instanceof MBDMachine pm)) {
                continue;
            }
            ResourceLocation pid = pm.getDefinition().id();
            if (pid.equals(NHMvPorts.ENERGY_IN) || pid.equals(NHHvPorts.ENERGY_IN)) {
                energyPorts++;
                if (pid.equals(NHHvPorts.ENERGY_IN)) {
                    hvInputs++;
                }
            }
        }
        int extra = Math.max(0, energyPorts - 1) + hvInputs;
        if (extra > 0) {
            event.setRecipe(applyOverclock(recipe, extra));
        }
    }

    /** 逐口超频：时长 ×0.5^extra，tick 功率 ×2^extra（总耗电不变）。 */
    private static MBDRecipe applyOverclock(MBDRecipe recipe, int extra) {
        MBDRecipe copy = recipe.deepCopied(recipe.id);
        copy.duration = Math.max(1, (int) Math.round(recipe.duration * Math.pow(0.5, extra)));
        double feMul = Math.pow(2, extra);
        var energyInputs = copy.inputs.get(ForgeEnergyRecipeCapability.CAP);
        if (energyInputs != null) {
            for (int i = 0; i < energyInputs.size(); i++) {
                Content c = energyInputs.get(i);
                if (c.content instanceof Number) {
                    energyInputs.set(i, new Content(
                            Math.min(Integer.MAX_VALUE,
                                    (int) Math.min(Integer.MAX_VALUE, Math.round(((Number) c.content).intValue() * feMul))),
                            c.perTick, c.chance, c.tierChanceBoost, c.slotName, c.uiName));
                }
            }
        }
        return copy;
    }

    // ---------------- 设备驱动 + 输出堵塞提示 ----------------

    @SubscribeEvent
    public static void onMachineTick(MachineTickEvent event) {
        if (!(event.machine instanceof MBDMultiblockMachine mm) || !isWorkshop(mm)) {
            return;
        }
        final Level level = mm.getLevel();
        if (level == null || level.isClientSide) {
            return;
        }
        WorkshopGearDrive.tick(mm);

        final RecipeLogic logic = mm.getRecipeLogic();
        if (logic != null && mm.isFormedValid() && logic.isWaiting()
                && logic.getProgressPercent() >= 0.999F) {
            final Component cur = logic.getWaitingReason();
            final boolean ours = cur != null
                    && cur.getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tc
                    && RocketAssemblyWorkshopMachine.OUTPUT_BLOCKED_KEY.equals(tc.getKey());
            if (!ours) {
                logic.setWaiting(Component.translatable(RocketAssemblyWorkshopMachine.OUTPUT_BLOCKED_KEY));
            }
        }
    }
}
