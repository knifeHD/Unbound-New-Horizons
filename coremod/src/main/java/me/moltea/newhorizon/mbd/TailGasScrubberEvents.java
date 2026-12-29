package me.moltea.newhorizon.mbd;

import com.lowdragmc.mbd2.api.machine.IMultiPart;
import com.lowdragmc.mbd2.api.recipe.MBDRecipe;
import com.lowdragmc.mbd2.api.recipe.content.Content;
import com.lowdragmc.mbd2.common.capability.recipe.ForgeEnergyRecipeCapability;
import com.lowdragmc.mbd2.common.machine.MBDMachine;
import com.lowdragmc.mbd2.common.machine.MBDMultiblockMachine;
import com.lowdragmc.mbd2.common.machine.definition.config.event.MachineRecipeModifyEvent;
import me.moltea.newhorizon.NewHorizonCore;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

/**
 * 尾气洗涤塔运行规则（2026-12-28）：HV 电源输入口超频（沿用 2026-12-26 口径、同车间/冷凝器/冷冻机）：
 * 每个 HV 电源输入口默认 +1 级超频（功率 ×2、配方时长 ×0.5）；第 2 个电源口起每多 1 口再 +1 级。
 * 配方基值 1536 FE/t（HV 1024 × 1.5）、200t → 单 HV 口实际 3072 FE/t、100t（5 秒/批）。
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID)
public final class TailGasScrubberEvents {

    private TailGasScrubberEvents() {
    }

    private static boolean isTarget(MBDMachine machine) {
        return machine != null
                && machine.getDefinition().id().equals(TailGasScrubberMachine.ID);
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
        int energyPorts = 0;
        int hvInputs = 0;
        for (IMultiPart part : mm.getParts()) {
            if (!(part instanceof MBDMachine pm)) {
                continue;
            }
            ResourceLocation pid = pm.getDefinition().id();
            if (pid.equals(NHHvPorts.ENERGY_IN) || pid.equals(NHMvPorts.ENERGY_IN)) {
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
}
