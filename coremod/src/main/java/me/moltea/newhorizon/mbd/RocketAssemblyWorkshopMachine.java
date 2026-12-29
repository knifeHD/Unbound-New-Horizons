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
 * 「火箭组装车间」—— MBD2 多方块（2026-12-27 用户图纸定稿后开工）。
 *
 * <p><b>结构</b> 13×7×7 高架厂房（图纸见 {@code tmp_rocket_workshop/rocket_assembly_workshop_blueprint.png}）：
 * <ul>
 *   <li>L0 底部支撑框架：718 合金机壳框架（前后桁架 + 三条纵梁）把甲板架空 1 格，主控嵌正面桁架中央；</li>
 *   <li>L1 甲板：13×7 整面通用 镍铌基塔（718）合金机壳；<b>M 谓词 = 机壳或任意 MV/HV 通用接口</b>；</li>
 *   <li>L2 设备层 + 实心墙裙：机械臂 ×3 / 传送带 ×11 / 焊枪 ×2；</li>
 *   <li>L3~L5 防爆玻璃幕墙 + 718 框架立柱；L6 屋顶（718 框架檐口/桁架肋 + 718 机壳屋面板 + 正中防爆玻璃天窗）。</li>
 * </ul>
 *
 * <p><b>接口（用户 2026-12-27 定稿）</b>：无强制要求（每种至少 0 个），<b>只认 MV / HV 通用接口</b>；
 * 上限：物品输入 4 / 物品输出 4、流体输入 2 / 流体输出 2、化学品输入 1 / 化学品输出 1、
 * 能量输入 2（双电源超频）。接口不满足配方输出时主控显示「输出堵塞」（由
 * {@link RocketAssemblyEvents} 把等待原因改成中文提示，GUI 状态页红字显示）。
 *
 * <p><b>配方/界面</b>：配方类型 {@code new_horizoncore:rocket_assembly}；主控 GUI 用通用纯状态页
 * （{@link MachineUiBuilder#mbdStatusPage}，同 HTR / 电子束炉等月球多方块），不画物品/流体格。
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class RocketAssemblyWorkshopMachine {

    /** 主控。 */
    public static final ResourceLocation ID = rl("rocket_assembly_workshop");
    /** 配方类型 {@code new_horizoncore:rocket_assembly}。 */
    public static final ResourceLocation RECIPE_TYPE_ID = rl("rocket_assembly");

    /** 机壳（甲板 / 墙裙 / 屋面板）：通用 镍铌基塔（718）合金机壳。 */
    public static final ResourceLocation CASING = rl("common_alloy718_casing");
    /** 框架（支撑腿 / 立柱 / 屋顶桁架）：镍铌基塔（718）合金机壳框架。 */
    public static final ResourceLocation FRAME = rl("alloy718_casing_frame");
    /** 防爆玻璃（幕墙 / 天窗）。 */
    public static final ResourceLocation GLASS = rl("blast_glass");
    /** 内部设备（未成型方块，成型后 3D）。 */
    public static final ResourceLocation ARM = rl("rocket_assembly_arm");
    public static final ResourceLocation CONVEYOR = rl("rocket_assembly_conveyor");
    public static final ResourceLocation WELDER = rl("rocket_assembly_welder");

    /** 输出堵塞的等待原因文案 key（GUI 状态页 hint 行红字 + 机器悬停提示）。 */
    public static final String OUTPUT_BLOCKED_KEY = "gui.new_horizoncore.rocket_assembly_workshop.output_blocked";

    private static final ResourceLocation DEVICES_TAB =
            ResourceLocation.fromNamespaceAndPath("unbound", "devices");

    /**
     * 结构：7 层（L0→L6）× 7 行 × 13 列。
     *
     * <p>行序：每层首行 = 正面（z=0，主控所在一侧）→ 末行 = 背面（z=6）。
     * 注意 MBD2 的 {@code aisle} 行序是「从后到前」，因此 {@link #buildPattern} 里逐层反转后再喂。
     *
     * <p>字符：M 718 机壳（或 MV/HV 通用接口）· F 718 框架 · G 防爆玻璃
     * · A 机械臂 · V 传送带 · W 焊枪 · C 主控 · {@code .} 不检查。
     */
    private static final String[] LAYERS = {
            // L0 底部支撑框架（718 框架桁架 + 主控座；其余留空 = 架空腿间）
            "F..F..C..F..F|F.....F.....F|F.....F.....F|F.....F.....F|F.....F.....F|F.....F.....F|F..F..F..F..F",
            // L1 甲板（13×7 整面 718 机壳；M 谓词可换接口）
            "MMMMMMMMMMMMM|MMMMMMMMMMMMM|MMMMMMMMMMMMM|MMMMMMMMMMMMM|MMMMMMMMMMMMM|MMMMMMMMMMMMM|MMMMMMMMMMMMM",
            // L2 设备层 + 实心墙裙（机械臂 z=2 ×3 / 传送带 z=3 ×11 / 焊枪 z=4 ×2）
            "FMMMFMMMFMMMF|M...........M|M..A..A..A..M|FVVVVVVVVVVVF|M...W...W...M|M...........M|FMMMFMMMFMMMF",
            // L3 防爆玻璃幕墙
            "FGGGFGGGFGGGF|G...........G|G...........G|F...........F|G...........G|G...........G|FGGGFGGGFGGGF",
            // L4 防爆玻璃幕墙
            "FGGGFGGGFGGGF|G...........G|G...........G|F...........F|G...........G|G...........G|FGGGFGGGFGGGF",
            // L5 防爆玻璃幕墙
            "FGGGFGGGFGGGF|G...........G|G...........G|F...........F|G...........G|G...........G|FGGGFGGGFGGGF",
            // L6 屋顶（718 框架檐口/桁架肋 + 718 机壳屋面板 + z=3 防爆玻璃天窗）
            "FFFFFFFFFFFFF|FMMMFMMMFMMMF|FMMMFMMMFMMMF|FGGGFGGGFGGGF|FMMMFMMMFMMMF|FMMMFMMMFMMMF|FFFFFFFFFFFFF",
    };

    private RocketAssemblyWorkshopMachine() {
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
        // 配方页（2026-12-27 宽版专用布局）：物品输入格数按最复杂的配方定：
        // 火星载荷驾驶舱（25 号电路）要 13 种物品输入，故为 13 格（4 列 4 行：4+4+4+1）；
        // 输出 4 / 流体 2+2 / 化学品 1+1 与接口上限一致。
        // 并把该宽度登记给 MBDRecipeTypeWideUiMixin，让 JEI 分类尺寸与模板一致（否则点击热区错位）。
        MBDRecipeUi.Spec spec = new MBDRecipeUi.Spec(13, 4, 2, 2, 1, 1);
        int wideWidth = MBDRecipeUi.widePageWidth(spec, 4);
        MBDRecipeUi.registerWideJeiWidth(RECIPE_TYPE_ID, wideWidth);
        event.register(new MBDRecipeType(RECIPE_TYPE_ID)
                .setUiTemplate(MBDRecipeUi.pageWide(spec, 4, wideWidth)));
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
                        "block.new_horizoncore.rocket_assembly_workshop",
                        "gui.new_horizoncore.rocket_assembly_workshop.hint"))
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
                                Component.translatable("tooltip.new_horizoncore.rocket_assembly_workshop.line1"),
                                Component.translatable("tooltip.new_horizoncore.rocket_assembly_workshop.line2"),
                                Component.translatable("tooltip.new_horizoncore.rocket_assembly_workshop.line3"),
                                Component.translatable("tooltip.new_horizoncore.rocket_assembly_workshop.line4")))
                        .build())
                .machineSettings(() -> settings)
                .recipeLogicSettings(recipeLogic);
        MultiblockMachineDefinition def = builder.build();

        def.blockPatternFactory(RocketAssemblyWorkshopMachine::buildPattern);
        def.shapeInfoFactory(RocketAssemblyWorkshopMachine::buildShapeInfos);
        return def;
    }

    private static BlockPattern buildPattern(MBDMultiblockMachine machine) {
        Block casing = BuiltInRegistries.BLOCK.get(CASING);
        Block frame = BuiltInRegistries.BLOCK.get(FRAME);
        Block glass = BuiltInRegistries.BLOCK.get(GLASS);
        Block arm = BuiltInRegistries.BLOCK.get(ARM);
        Block conveyor = BuiltInRegistries.BLOCK.get(CONVEYOR);
        Block welder = BuiltInRegistries.BLOCK.get(WELDER);
        Block controller = BuiltInRegistries.BLOCK.get(ID);

        // 接口只认 MV / HV 等级通用口（不接 LV），且无强制下限（每种最多上限、最少 0 个）
        Block mvItemIn = BuiltInRegistries.BLOCK.get(NHMvPorts.ITEM_IN);
        Block mvItemOut = BuiltInRegistries.BLOCK.get(NHMvPorts.ITEM_OUT);
        Block mvFluidIn = BuiltInRegistries.BLOCK.get(NHMvPorts.FLUID_IN);
        Block mvFluidOut = BuiltInRegistries.BLOCK.get(NHMvPorts.FLUID_OUT);
        Block mvChemIn = BuiltInRegistries.BLOCK.get(NHMvPorts.CHEM_IN);
        Block mvChemOut = BuiltInRegistries.BLOCK.get(NHMvPorts.CHEM_OUT);
        Block mvEnergyIn = BuiltInRegistries.BLOCK.get(NHMvPorts.ENERGY_IN);
        Block hvItemIn = BuiltInRegistries.BLOCK.get(NHHvPorts.ITEM_IN);
        Block hvItemOut = BuiltInRegistries.BLOCK.get(NHHvPorts.ITEM_OUT);
        Block hvFluidIn = BuiltInRegistries.BLOCK.get(NHHvPorts.FLUID_IN);
        Block hvFluidOut = BuiltInRegistries.BLOCK.get(NHHvPorts.FLUID_OUT);
        Block hvChemIn = BuiltInRegistries.BLOCK.get(NHHvPorts.CHEM_IN);
        Block hvChemOut = BuiltInRegistries.BLOCK.get(NHHvPorts.CHEM_OUT);
        Block hvEnergyIn = BuiltInRegistries.BLOCK.get(NHHvPorts.ENERGY_IN);

        TraceabilityPredicate m = Predicates.blocks(casing)
                .or(Predicates.blocks(mvItemIn, hvItemIn).setMaxGlobalLimited(4, 0))
                .or(Predicates.blocks(mvItemOut, hvItemOut).setMaxGlobalLimited(4, 0))
                .or(Predicates.blocks(mvFluidIn, hvFluidIn).setMaxGlobalLimited(2, 0))
                .or(Predicates.blocks(mvFluidOut, hvFluidOut).setMaxGlobalLimited(2, 0))
                .or(Predicates.blocks(mvChemIn, hvChemIn).setMaxGlobalLimited(1, 0))
                .or(Predicates.blocks(mvChemOut, hvChemOut).setMaxGlobalLimited(1, 0))
                .or(Predicates.blocks(mvEnergyIn, hvEnergyIn).setMaxGlobalLimited(2, 0)).or(NHParallelChamber.predicate());
        TraceabilityPredicate f = Predicates.blocks(frame);
        TraceabilityPredicate g = Predicates.blocks(glass);
        TraceabilityPredicate a = Predicates.blocks(arm);
        TraceabilityPredicate v = Predicates.blocks(conveyor);
        TraceabilityPredicate w = Predicates.blocks(welder);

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
                .where('F', f)
                .where('G', g)
                .where('A', a)
                .where('V', v)
                .where('W', w)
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
