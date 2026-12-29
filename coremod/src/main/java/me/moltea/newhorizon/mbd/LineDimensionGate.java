package me.moltea.newhorizon.mbd;

import com.lowdragmc.mbd2.api.recipe.MBDRecipe;
import com.lowdragmc.mbd2.common.machine.MBDMachine;
import com.lowdragmc.mbd2.common.machine.definition.config.event.MachineRecipeModifyEvent;
import me.moltea.newhorizon.NewHorizonCore;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

/**
 * 产线机器的维度门（2026-12-28 用户口径）：
 * <ul>
 *   <li><b>生物两台（生物培养温室 bio_greenhouse / 生物培养罐 bio_reactor）</b>：仅 {user {@code unbound:mars}}；</li>
 *   <li><b>产线用到的月球三台（真空燃气轮机 / 铝热还原炉 / 电子束熔炼炉）</b>：{@code unbound:moon} 与 {@code unbound:mars} 均放行；</li>
 * </ul>
 * 不满足时在 {@link MachineRecipeModifyEvent.Before} 取消配方（不启动），GUI hint 行红字提示。
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID)
public final class LineDimensionGate {

    public static final ResourceLocation MARS = ResourceLocation.fromNamespaceAndPath("unbound", "mars");
    public static final ResourceLocation MOON = ResourceLocation.fromNamespaceAndPath("unbound", "moon");

    public static final String DENY_MARS_KEY = "gui.new_horizoncore.dim_gate.deny_mars";
    public static final String DENY_MOON_OR_MARS_KEY = "gui.new_horizoncore.dim_gate.deny_moon_or_mars";

    private LineDimensionGate() {
    }

    public static boolean isMarsOnly(MBDMachine m) {
        if (m == null || m.getDefinition() == null) {
            return false;
        }
        ResourceLocation id = m.getDefinition().id();
        return id.equals(BioGreenhouseMachine.ID) || id.equals(BioReactorMachine.ID);
    }

    public static boolean isMoonMachine(MBDMachine m) {
        if (m == null || m.getDefinition() == null) {
            return false;
        }
        ResourceLocation id = m.getDefinition().id();
        return id.equals(ElectronBeamMelterMachine.ID)
                || id.equals(AluminothermicReactorMachine.ID)
                || id.equals(VacuumGasTurbineMachine.ID);
    }

    public static boolean isGated(MBDMachine m) {
        return isMarsOnly(m) || isMoonMachine(m);
    }

    /** 当前维度是否放行（两端都能本地求值）。 */
    public static boolean isAllowed(MBDMachine m) {
        if (m == null) {
            return false;
        }
        Level level = m.getLevel();
        if (level == null) {
            return false;
        }
        ResourceLocation dim = level.dimension().location();
        if (isMarsOnly(m)) {
            return MARS.equals(dim);
        }
        if (isMoonMachine(m)) {
            return MOON.equals(dim) || MARS.equals(dim);
        }
        return true;
    }

    /** 被门拦下时的提示文本；放行返回 null。 */
    public static Component denyComponent(MBDMachine m) {
        if (m == null || isAllowed(m)) {
            return null;
        }
        if (isMarsOnly(m)) {
            return Component.translatable(DENY_MARS_KEY).withStyle(ChatFormatting.RED);
        }
        return Component.translatable(DENY_MOON_OR_MARS_KEY).withStyle(ChatFormatting.RED);
    }

    @SubscribeEvent
    public static void onRecipeModify(MachineRecipeModifyEvent.Before event) {
        MBDMachine m = event.getMachine();
        if (m == null || !isGated(m)) {
            return;
        }
        MBDRecipe recipe = event.getRecipe();
        if (recipe == null) {
            return;
        }
        Level level = m.getLevel();
        if (level == null || level.isClientSide) {
            return;
        }
        if (!isAllowed(m)) {
            event.setCanceled(true);
        }
    }
}
