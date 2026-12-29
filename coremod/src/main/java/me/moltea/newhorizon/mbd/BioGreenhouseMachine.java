package me.moltea.newhorizon.mbd;

import java.util.List;

import com.lowdragmc.mbd2.api.block.RotationState;
import com.lowdragmc.mbd2.api.pattern.BlockPattern;
import com.lowdragmc.mbd2.api.pattern.FactoryBlockPattern;
import com.lowdragmc.mbd2.api.pattern.MultiblockShapeInfo;
import com.lowdragmc.mbd2.api.pattern.Predicates;
import com.lowdragmc.mbd2.api.pattern.TraceabilityPredicate;
import com.lowdragmc.mbd2.api.pattern.util.RelativeDirection;
import com.lowdragmc.mbd2.api.recipe.MBDRecipeType;
import com.lowdragmc.mbd2.common.event.MBDRegistryEvent;
import com.lowdragmc.mbd2.common.machine.MBDMultiblockMachine;
import com.lowdragmc.mbd2.common.machine.definition.MultiblockMachineDefinition;
import com.lowdragmc.mbd2.common.machine.definition.config.ConfigBlockProperties;
import com.lowdragmc.mbd2.common.machine.definition.config.ConfigItemProperties;
import com.lowdragmc.mbd2.common.machine.definition.config.ConfigMachineSettings;
import com.lowdragmc.mbd2.common.machine.definition.config.ConfigRecipeLogicSettings;
import com.lowdragmc.mbd2.common.machine.definition.config.MachineState;
import com.lowdragmc.mbd2.common.machine.definition.config.toggle.ToggleCreativeTab;
import me.moltea.newhorizon.NewHorizonCore;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.shapes.Shapes;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

/**
 * 「生物培养温室」—— MBD2 多方块 HV 机器（2026-12-28 用户定稿后实装）。
 *
 * <p><b>结构</b> 7×5×5 玻璃温室（图纸 {@code tmp_bio_greenhouse/bio_greenhouse_blueprint.png}）：
 * <ul>
 *   <li>L0 台基：整面隔热夹层，四角 718 框架包角；</li>
 *   <li>L1 设备层：四面 718 机壳墙，正面中央主控；内部四角铌线圈立柱起点；</li>
 *   <li>L2~L3 玻璃温室层：四角 718 框架立柱 + 四面防爆玻璃幕墙，内部四根铌线圈立柱贯通；</li>
 *   <li>L4 顶盖：外圈 20 格 718 框架檐口 + 5×3 天窗（12 格玻璃 + 中央 x=3 一列 3 格铌线圈顶脊）。</li>
 * </ul>
 *
 * <p><b>接口（只认 HV 通用口，占 718 机壳 / 隔热夹层格；各 0~2、无强制下限）</b>：
 * 电源输入 {@code hv_energy_port_in}、物品输入/输出、流体输入/输出。
 *
 * <p><b>功率</b>：HV 常规功率——配方基值 1024 FE/t、200t；HV 电源输入口默认 +1 级超频
 * （功率×2、时长×0.5）→ 单口实际 2048 FE/t、100t（5 秒/批），见 {@link BioGreenhouseEvents}。
 *
 * <p><b>配方</b>：暂未定制（JEI 配方页为空），配方类型 {@code new_horizoncore:bio_greenhouse}。
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class BioGreenhouseMachine {

    /** 主控。 */
    public static final ResourceLocation ID = rl("bio_greenhouse");
    /** 配方类型 {@code new_horizoncore:bio_greenhouse}。 */
    public static final ResourceLocation RECIPE_TYPE_ID = rl("bio_greenhouse");

    /** 718 机壳 / 718 框架 / 防爆玻璃 / 隔热夹层 / 铌线圈（htr_coil_mk3）。 */
    public static final ResourceLocation CASING = rl("common_alloy718_casing");
    public static final ResourceLocation FRAME = rl("alloy718_casing_frame");
    public static final ResourceLocation GLASS = rl("blast_glass");
    public static final ResourceLocation INSULATION = rl("thermal_insulation");
    public static final ResourceLocation COIL = rl("htr_coil_mk3");

    /** 配方基值功率（FE/t）：HV 常规 1024；单 HV 电源输入口默认超频后 ×2 → 2048 FE/t。 */
    public static final int BASE_FE_PER_TICK = 1024;

    /** 接口上限（图纸 v1，均无强制下限）：电源入 / 物品入 / 物品出 / 流体入 / 流体出 各 0~2。 */
    public static final int MAX_ENERGY_IN = 2;
    public static final int MAX_ITEM_IN = 2;
    public static final int MAX_ITEM_OUT = 2;
    public static final int MAX_FLUID_IN = 2;
    public static final int MAX_FLUID_OUT = 2;

    private static final ResourceLocation DEVICES_TAB =
            ResourceLocation.fromNamespaceAndPath("unbound", "devices");

    /**
     * 结构：5 层（L0→L4）× 5 行（z=0 正面 → z=4 背面）× 7 列（x=0..6，左→右）。
     * 字符：M 718 机壳 · J 隔热夹层 · F 718 框架 · G 防爆玻璃 · N 铌线圈 · C 主控 · {@code .} 不检查。
     * M / J 谓词同时接受 HV 通用口；F / G / N 不可换口。
     */
    private static final String[] LAYERS = {
            // L0 隔热夹层台基（四角 718 框架包角）
            "FJJJJJF|JJJJJJJ|JJJJJJJ|JJJJJJJ|FJJJJJF",
            // L1 718 机壳设备层（正面中央主控；内部四角铌线圈柱起点）
            "FMMCMMF|MN...NM|M.....M|MN...NM|FMMMMMF",
            // L2 防爆玻璃墙下段 + 内部 4 根线圈柱
            "FGGGGGF|GN...NG|G.....G|GN...NG|FGGGGGF",
            // L3 防爆玻璃墙上段 + 内部 4 根线圈柱
            "FGGGGGF|GN...NG|G.....G|GN...NG|FGGGGGF",
            // L4 顶盖：718 框架檐口 + 玻璃天窗 + 中央 x=3 一列 3 格铌线圈顶脊
            "FFFFFFF|FGGNGGF|FGGNGGF|FGGNGGF|FFFFFFF",
    };

    private BioGreenhouseMachine() {
    }

    private static ResourceLocation rl(String path) {
        return ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, path);
    }

    @SubscribeEvent
    public static void onMachineRegistry(MBDRegistryEvent.Machine event) {
        event.register(controllerDefinition());
    }

    @SubscribeEvent
    public static void onRecipeTypeRegistry(MBDRegistryEvent.MBDRecipeType event) {
        // 配方页：物品入 2 / 物品出 2 / 流体入 2 / 流体出 2（与端口上限一致；具体配方待定制）
        event.register(new MBDRecipeType(RECIPE_TYPE_ID)
                .setUiTemplate(MBDRecipeUi.page(new MBDRecipeUi.Spec(2, 2, 2, 2, 0, 0))));
    }

    private static MultiblockMachineDefinition controllerDefinition() {
        MachineState rootState = MachineState.baseBuilder()
                .modelRenderer(rl("block/" + ID.getPath()))
                .shape(Shapes.block())
                .lightLevel(0)
                .build();

        ConfigMachineSettings settings = ConfigMachineSettings.builder()
                .machineLevel(0)
                .hasUI(true)
                .uiTemplate(MachineUiBuilder.mbdStatusPage(
                        "block.new_horizoncore.bio_greenhouse",
                        "gui.new_horizoncore.bio_greenhouse.hint"))
                .build();

        ConfigRecipeLogicSettings recipeLogic = ConfigRecipeLogicSettings.builder()
                .recipeType(RECIPE_TYPE_ID)
                .threads(1)
                .consumeInputsAfterWorking(false)
                .enable(true)
                .build();

        MultiblockMachineDefinition.Builder builder = MultiblockMachineDefinition.builder();
        builder.id(ID)
                .rootState(rootState)
                .blockProperties(ConfigBlockProperties.builder()
                        .rotationState(RotationState.NON_Y_AXIS)
                        .build())
                .itemProperties(ConfigItemProperties.builder()
                        .creativeTab(new ToggleCreativeTab(DEVICES_TAB))
                        .itemTooltips(List.of(
                                Component.translatable("tooltip.new_horizoncore.bio_greenhouse.line1"),
                                Component.translatable("tooltip.new_horizoncore.bio_greenhouse.line2"),
                                Component.translatable("tooltip.new_horizoncore.bio_greenhouse.line3"),
                                Component.translatable("tooltip.new_horizoncore.bio_greenhouse.line4")))
                        .build())
                .machineSettings(() -> settings)
                .recipeLogicSettings(recipeLogic);
        MultiblockMachineDefinition def = builder.build();

        def.blockPatternFactory(BioGreenhouseMachine::buildPattern);
        def.shapeInfoFactory(BioGreenhouseMachine::buildShapeInfos);
        return def;
    }

    private static BlockPattern buildPattern(MBDMultiblockMachine machine) {
        Block casing = BuiltInRegistries.BLOCK.get(CASING);
        Block insulation = BuiltInRegistries.BLOCK.get(INSULATION);
        Block frame = BuiltInRegistries.BLOCK.get(FRAME);
        Block glass = BuiltInRegistries.BLOCK.get(GLASS);
        Block coil = BuiltInRegistries.BLOCK.get(COIL);
        Block controller = BuiltInRegistries.BLOCK.get(ID);

        // 只认 HV 通用口（不接 MV/LV）；各 0~2，无强制下限
        Block hvEnergyIn = BuiltInRegistries.BLOCK.get(NHHvPorts.ENERGY_IN);
        Block hvItemIn = BuiltInRegistries.BLOCK.get(NHHvPorts.ITEM_IN);
        Block hvItemOut = BuiltInRegistries.BLOCK.get(NHHvPorts.ITEM_OUT);
        Block hvFluidIn = BuiltInRegistries.BLOCK.get(NHHvPorts.FLUID_IN);
        Block hvFluidOut = BuiltInRegistries.BLOCK.get(NHHvPorts.FLUID_OUT);

        TraceabilityPredicate e = Predicates.blocks(hvEnergyIn).setMaxGlobalLimited(MAX_ENERGY_IN);
        TraceabilityPredicate pi = Predicates.blocks(hvItemIn).setMaxGlobalLimited(MAX_ITEM_IN);
        TraceabilityPredicate po = Predicates.blocks(hvItemOut).setMaxGlobalLimited(MAX_ITEM_OUT);
        TraceabilityPredicate fi = Predicates.blocks(hvFluidIn).setMaxGlobalLimited(MAX_FLUID_IN);
        TraceabilityPredicate fo = Predicates.blocks(hvFluidOut).setMaxGlobalLimited(MAX_FLUID_OUT);

        // M = 718 机壳 或 HV 通用口；J = 隔热夹层 或 HV 通用口（端口计数在 M/J 间全局共享）
        TraceabilityPredicate m = Predicates.blocks(casing).or(e).or(pi).or(po).or(fi).or(fo).or(NHParallelChamber.predicate());
        TraceabilityPredicate j = Predicates.blocks(insulation).or(e).or(pi).or(po).or(fi).or(fo).or(NHParallelChamber.predicate());
        TraceabilityPredicate f = Predicates.blocks(frame);
        TraceabilityPredicate g = Predicates.blocks(glass);
        TraceabilityPredicate n = Predicates.blocks(coil);

        FactoryBlockPattern factory = FactoryBlockPattern.start(
                RelativeDirection.LEFT, RelativeDirection.FRONT, RelativeDirection.UP);
        // ⚠ MBD2 aisle 行序 = 从后到前（末行才是正面）；LAYERS 按图纸「首行=正面」书写，这里逐层反转。
        for (String layer : LAYERS) {
            String[] rows = layer.split("\\|");
            String[] backToFront = new String[rows.length];
            for (int i = 0; i < rows.length; i++) {
                backToFront[i] = rows[rows.length - 1 - i];
            }
            factory = factory.aisle(backToFront);
        }
        return factory
                .where('C', Predicates.controller(Predicates.blocks(controller)))
                .where('M', m)
                .where('J', j)
                .where('F', f)
                .where('G', g)
                .where('N', n)
                .where('.', Predicates.any())
                .build();
    }

    private static MultiblockShapeInfo[] buildShapeInfos(MultiblockMachineDefinition def) {
        BlockPattern pattern = buildPattern(null);
        int[] repetition = new int[LAYERS.length];
        java.util.Arrays.fill(repetition, 1);
        return new MultiblockShapeInfo[]{new MultiblockShapeInfo(pattern.getPreview(repetition))};
    }
}
