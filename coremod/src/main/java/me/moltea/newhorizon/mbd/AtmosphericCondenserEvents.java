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
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

/**
 * 地面大气冷凝器运行规则（2026-12-28）：
 * <ul>
 *   <li><b>维度门槛</b>：配方 {@code data.dimension} 与机器所在维度不一致 → 取消该配方
 *       （选错星球编号 / 换维度就不启动；不靠 recipe conditions，便于 KubeJS 脚本一端维护）。</li>
 *   <li><b>HV 电源输入口超频</b>（沿用 2026-12-26 口径、同 {@link RocketAssemblyEvents}）：
 *       每个 HV 电源输入口默认 +1 级超频（功率×2、配方时长×0.5）；第 2 个电源口起每多 1 口再 +1 级。
 *       配方基值 1024 FE/t / 200t → 单 HV 口实际 2048 FE/t / 100t（5s 一批）。</li>
 * </ul>
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID)
public final class AtmosphericCondenserEvents {

    private AtmosphericCondenserEvents() {
    }

    private static boolean isCondenser(MBDMachine machine) {
        return machine != null && machine.getDefinition().id().equals(AtmosphericCondenserMachine.ID);
    }

    @SubscribeEvent
    public static void onRecipeModify(MachineRecipeModifyEvent.Before event) {
        if (!(event.getMachine() instanceof MBDMultiblockMachine mm) || !isCondenser(mm)) {
            return;
        }
        MBDRecipe recipe = event.getRecipe();
        if (recipe == null || !mm.isFormedValid()) {
            return;
        }

        // ── 维度门槛：配方只能在对应星球维度运行 ──
        String dim = recipe.data.getString(AtmosphericCondenserMachine.DATA_DIMENSION);
        if (!dim.isEmpty()) {
            Level level = mm.getLevel();
            ResourceLocation want = ResourceLocation.tryParse(dim);
            if (level == null || want == null || !want.equals(level.dimension().location())) {
                event.setCanceled(true);
                return;
            }
        }

        // ── HV 电源输入口超频 ──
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
