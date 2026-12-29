package me.moltea.newhorizon.mbd;

import com.lowdragmc.mbd2.api.block.RotationState;
import com.lowdragmc.mbd2.api.recipe.MBDRecipeType;
import com.lowdragmc.mbd2.common.event.MBDRegistryEvent;
import com.lowdragmc.mbd2.common.machine.definition.MBDMachineDefinition;
import com.lowdragmc.mbd2.common.machine.definition.config.ConfigBlockProperties;
import com.lowdragmc.mbd2.common.machine.definition.config.ConfigItemProperties;
import com.lowdragmc.mbd2.common.machine.definition.config.ConfigMachineSettings;
import com.lowdragmc.mbd2.common.machine.definition.config.MachineState;
import com.lowdragmc.mbd2.common.machine.definition.config.toggle.ToggleCreativeTab;
import java.util.Arrays;
import me.moltea.newhorizon.NewHorizonCore;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.shapes.Shapes;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

/**
 * 「精英高端系列」五台单方块机器（2026-12-26 用户定稿，沿用精英高端装配机同一套标准）。
 *
 * <p>标准（2026-12-26）：
 * <ul>
 *   <li>整体性能（储电 / 进电）为高级款 ×4：600,000 FE / 20,480 FE·t
 *       （高级 150,000 / 5,120）。</li>
 *   <li>拥有对应高级机全部配方，时长比高级再短 40%（duration ×0.6）、功耗 ×4
 *       （配方由 zzzz_elite_high_bridge.js 运行时复制）。</li>
 *   <li>其余输入输出数据与高级款一致：trait、槽位数、容量、GUI 布局全部复用高级款。</li>
 * </ul>
 *
 * <p>五台：
 * <ul>
 *   <li><b>精英高端车床</b> {@code unbound:elite_high_lathe}（配方类型 {@code unbound:elite_lathe}）</li>
 *   <li><b>精英高端冲压机</b> {@code unbound:elite_high_press}（配方类型 {@code unbound:elite_pressing}）</li>
 *   <li><b>精英高端流体固化机</b> {@code unbound:elite_high_fluid_solidifier}
 *       （配方类型 {@code unbound:elite_fluid_solidifying}）</li>
 *   <li><b>精英高端电弧炉</b> {@code unbound:elite_high_arc_furnace}
 *       （配方类型 {@code unbound:elite_arc_furnacing}，2026-12-26 追加）</li>
 *   <li><b>精英高端激光切割机</b> {@code unbound:elite_high_laser_cutter}
 *       （配方类型 {@code unbound:elite_laser_cutting}，2026-12-26 追加）</li>
 * </ul>
 *
 * <p>外观：五面与正面基底使用精英高端机器外壳（new_horizoncore:block/elite_high_casing_*），
 * 正面窗口与基础/高级款逐像素相同（见 tools/gen_elite_high_machines_front.py）；
 * 模型/方块状态/贴图在 kubejs 的 unbound 命名空间。
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class EliteHighMachines {

    private static final String NS = "unbound";

    // ── 机器 id ────────────────────────────────────────────────────────────
    public static final ResourceLocation LATHE_ID = rl("elite_high_lathe");
    public static final ResourceLocation PRESS_ID = rl("elite_high_press");
    public static final ResourceLocation SOLIDIFIER_ID = rl("elite_high_fluid_solidifier");
    public static final ResourceLocation ARC_ID = rl("elite_high_arc_furnace");
    public static final ResourceLocation LASER_ID = rl("elite_high_laser_cutter");

    // ── 配方类型 ───────────────────────────────────────────────────────────
    public static final ResourceLocation LATHE_RECIPE = rl("elite_lathe");
    public static final ResourceLocation PRESS_RECIPE = rl("elite_pressing");
    public static final ResourceLocation SOLIDIFIER_RECIPE = rl("elite_fluid_solidifying");
    public static final ResourceLocation ARC_RECIPE = rl("elite_arc_furnacing");
    public static final ResourceLocation LASER_RECIPE = rl("elite_laser_cutting");

    /** 精英高端标准：储电 / 进电 = 高级款 ×4（高级 150,000 / 5,120）。 */
    public static final int FE_CAPACITY = 600_000;
    public static final int FE_MAX_IN = 20_480;

    /** 创造页：UNBOUND-新视野：设备。 */
    private static final ResourceLocation DEVICES_TAB =
            ResourceLocation.fromNamespaceAndPath("unbound", "devices");

    private EliteHighMachines() {
    }

    private static ResourceLocation rl(String path) {
        return ResourceLocation.fromNamespaceAndPath(NS, path);
    }

    // ── 注册 ───────────────────────────────────────────────────────────────

    @SubscribeEvent
    public static void onMachineRegistry(MBDRegistryEvent.Machine event) {
        event.register(lathe());
        event.register(press());
        event.register(solidifier());
        event.register(arcFurnace());
        event.register(laserCutter());
    }

    @SubscribeEvent
    public static void onRecipeTypeRegistry(MBDRegistryEvent.MBDRecipeType event) {
        // JEI 页模板与对应高级款完全相同
        event.register(new MBDRecipeType(LATHE_RECIPE)
                .setUiTemplate(MBDRecipeUi.page(new MBDRecipeUi.Spec(1, 2, 0, 0, 0, 0))));
        event.register(new MBDRecipeType(PRESS_RECIPE)
                .setUiTemplate(MBDRecipeUi.page(new MBDRecipeUi.Spec(4, 1, 0, 0, 0, 0))));
        event.register(new MBDRecipeType(SOLIDIFIER_RECIPE)
                .setUiTemplate(MBDRecipeUi.page(new MBDRecipeUi.Spec(1, 1, 1, 0, 1, 0))));
        event.register(new MBDRecipeType(ARC_RECIPE)
                .setUiTemplate(MBDRecipeUi.page(new MBDRecipeUi.Spec(4, 1, 1, 0, 0, 0))));
        event.register(new MBDRecipeType(LASER_RECIPE)
                .setUiTemplate(MBDRecipeUi.page(new MBDRecipeUi.Spec(1, 1, 1, 1, 1, 0))));
    }

    // ── 公共骨架（同高级系列 baseBuilder，仅模型命名空间换成 unbound） ─────────

    private static MBDMachineDefinition.Builder builder(ResourceLocation id, String model,
                                                        String... tooltipKeys) {
        MachineState rootState = MachineState.baseBuilder()
                .modelRenderer(rl("block/" + model))
                .shape(Shapes.block())
                .lightLevel(0)
                .child("working", working -> working
                        .modelRenderer(rl("block/" + model + "_active"))
                        .lightLevel(7))
                .build();

        ConfigMachineSettings settings = ConfigMachineSettings.builder()
                .machineLevel(0)
                .hasUI(true)
                .build();

        return MBDMachineDefinition.builder()
                .id(id)
                .rootState(rootState)
                .blockProperties(ConfigBlockProperties.builder()
                        // 铁律：只允许水平朝向，否则 RelativeDirection 崩
                        .rotationState(RotationState.NON_Y_AXIS)
                        .canOcclude(false)
                        .destroyTime(5.0F)
                        .explosionResistance(10.0F)
                        .build())
                .itemProperties(ConfigItemProperties.builder()
                        .useBlockLight(true)
                        .isGui3d(true)
                        .creativeTab(new ToggleCreativeTab(DEVICES_TAB))
                        .itemTooltips(Arrays.stream(tooltipKeys)
                                .<Component>map(Component::translatable)
                                .toList())
                        .build())
                .machineSettings(() -> settings);
    }

    // ── 1. 精英高端车床 ────────────────────────────────────────────────────

    private static MBDMachineDefinition lathe() {
        MBDMachineDefinition.Builder builder = builder(LATHE_ID, "elite_high_lathe",
                "tooltip.unbound.elite_high_lathe.line1",
                "tooltip.unbound.elite_high_lathe.line2",
                "tooltip.unbound.elite_high_lathe.line3");
        ConfigMachineSettings settings = ConfigMachineSettings.builder()
                .machineLevel(0)
                .hasUI(true)
                .uiTemplate(MachineUiBuilder.eliteHighLathe())
                .build();
        settings.addTraitDefinition(AdvancedCircuitMachines.itemsIn(3));
        settings.addTraitDefinition(AdvancedCircuitMachines.itemsOut(3));
        settings.addTraitDefinition(AdvancedCircuitMachines.energyIn(FE_CAPACITY, FE_MAX_IN));
        return builder.machineSettings(() -> settings)
                .recipeLogicSettings(AdvancedCircuitMachines.recipeLogic(LATHE_RECIPE))
                .build();
    }

    // ── 2. 精英高端冲压机 ──────────────────────────────────────────────────

    private static MBDMachineDefinition press() {
        MBDMachineDefinition.Builder builder = builder(PRESS_ID, "elite_high_press",
                "tooltip.unbound.elite_high_press.line1",
                "tooltip.unbound.elite_high_press.line2",
                "tooltip.unbound.elite_high_press.line3",
                "tooltip.unbound.elite_high_press.line4");
        ConfigMachineSettings settings = ConfigMachineSettings.builder()
                .machineLevel(0)
                .hasUI(true)
                .uiTemplate(MachineUiBuilder.eliteHighPress())
                .build();
        settings.addTraitDefinition(AdvancedCircuitMachines.itemsIn(4));
        settings.addTraitDefinition(AdvancedCircuitMachines.moldSlot());
        settings.addTraitDefinition(AdvancedCircuitMachines.itemsOut(3));
        settings.addTraitDefinition(AdvancedCircuitMachines.energyIn(FE_CAPACITY, FE_MAX_IN));
        return builder.machineSettings(() -> settings)
                .recipeLogicSettings(AdvancedCircuitMachines.recipeLogic(PRESS_RECIPE))
                .build();
    }

    // ── 3. 精英高端流体固化机 ──────────────────────────────────────────────

    private static MBDMachineDefinition solidifier() {
        MBDMachineDefinition.Builder builder = builder(SOLIDIFIER_ID, "elite_high_fluid_solidifier",
                "tooltip.unbound.elite_high_fluid_solidifier.line1",
                "tooltip.unbound.elite_high_fluid_solidifier.line2",
                "tooltip.unbound.elite_high_fluid_solidifier.line3",
                "tooltip.unbound.elite_high_fluid_solidifier.line4");
        ConfigMachineSettings settings = ConfigMachineSettings.builder()
                .machineLevel(0)
                .hasUI(true)
                .uiTemplate(MachineUiBuilder.eliteHighFluidSolidifier())
                .build();
        settings.addTraitDefinition(AdvancedCircuitMachines.moldSlot());
        settings.addTraitDefinition(AdvancedCircuitMachines.itemsOut(1));
        settings.addTraitDefinition(AdvancedCircuitMachines.fluidIn(1));
        settings.addTraitDefinition(AdvancedCircuitMachines.chemIn());
        settings.addTraitDefinition(AdvancedCircuitMachines.energyIn(FE_CAPACITY, FE_MAX_IN));
        return builder.machineSettings(() -> settings)
                .recipeLogicSettings(AdvancedCircuitMachines.recipeLogic(SOLIDIFIER_RECIPE))
                .build();
    }

    // ── 4. 精英高端电弧炉（2026-12-26 追加）────────────────────────────────

    private static MBDMachineDefinition arcFurnace() {
        MBDMachineDefinition.Builder builder = builder(ARC_ID, "elite_high_arc_furnace",
                "tooltip.unbound.elite_high_arc_furnace.line1",
                "tooltip.unbound.elite_high_arc_furnace.line2",
                "tooltip.unbound.elite_high_arc_furnace.line3",
                "tooltip.unbound.elite_high_arc_furnace.line4");
        ConfigMachineSettings settings = ConfigMachineSettings.builder()
                .machineLevel(0)
                .hasUI(true)
                .uiTemplate(MachineUiBuilder.eliteHighArcFurnace())
                .build();
        settings.addTraitDefinition(AdvancedCircuitMachines.itemsIn(6));
        settings.addTraitDefinition(AdvancedCircuitMachines.itemsOut(3));
        settings.addTraitDefinition(AdvancedCircuitMachines.fluidIn(3));
        settings.addTraitDefinition(AdvancedCircuitMachines.energyIn(FE_CAPACITY, FE_MAX_IN));
        return builder.machineSettings(() -> settings)
                .recipeLogicSettings(AdvancedCircuitMachines.recipeLogic(ARC_RECIPE))
                .build();
    }

    // ── 5. 精英高端激光切割机（2026-12-26 追加）────────────────────────────

    private static MBDMachineDefinition laserCutter() {
        MBDMachineDefinition.Builder builder = builder(LASER_ID, "elite_high_laser_cutter",
                "tooltip.unbound.elite_high_laser_cutter.line1",
                "tooltip.unbound.elite_high_laser_cutter.line2",
                "tooltip.unbound.elite_high_laser_cutter.line3",
                "tooltip.unbound.elite_high_laser_cutter.line4",
                "tooltip.unbound.elite_high_laser_cutter.line5");
        ConfigMachineSettings settings = ConfigMachineSettings.builder()
                .machineLevel(0)
                .hasUI(true)
                .uiTemplate(MachineUiBuilder.eliteHighLaserCutter())
                .build();
        settings.addTraitDefinition(AdvancedCircuitMachines.itemsIn(3));
        settings.addTraitDefinition(AdvancedCircuitMachines.itemsOut(3));
        settings.addTraitDefinition(AdvancedCircuitMachines.fluidIn(1));
        settings.addTraitDefinition(AdvancedCircuitMachines.fluidOut(1));
        settings.addTraitDefinition(AdvancedCircuitMachines.chemIn());
        settings.addTraitDefinition(AdvancedCircuitMachines.energyIn(FE_CAPACITY, FE_MAX_IN));
        return builder.machineSettings(() -> settings)
                .recipeLogicSettings(AdvancedCircuitMachines.recipeLogic(LASER_RECIPE))
                .build();
    }
}
