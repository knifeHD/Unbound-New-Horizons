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
 * 「工业真空冷冻机」—— MBD2 多方块 HV 机器（2026-12-28 用户定稿后实装；替代旧 MMCR 真空冷冻机）。
 *
 * <p><b>结构</b> 7×3×5 双柜机（图纸 {@code tmp_vacuum_freezer/industrial_vacuum_freezer_blueprint.png}）：
 * <ul>
 *   <li>左 3×3×5 真空抽取柜（x=0..2）：718 机壳箱体 + 718 框架立柱/包角/檐口，正面 L2 一排 718 框架桁架格栅；</li>
 *   <li>中 x=3 仅 L2 一排 3 格隔热夹层（z=0..2 贯通）：隔热包裹的真空管道段；</li>
 *   <li>右 3×3×5 冷机柜（x=4..6）：隔热夹层做柜壁 + 718 框架包角/门楣/檐口，正面 L1~L2 3×2 防爆玻璃面，
 *       玻璃后 (x=5,z=1) 竖 2 格 718 框架冷排格栅。</li>
 * </ul>
 *
 * <p><b>接口（只认 HV 通用口，占 718 机壳 / 隔热夹层格；无强制下限）</b>：
 * 电源输入 {@code hv_energy_port_in} 0~2、物品输入/输出 0~2、流体输入/输出 0~2。
 *
 * <p><b>功率</b>：配方基值 1536 FE/t（HV 1024 × 1.5）；HV 电源输入口走 2026-12-26 规则：
 * 每个 HV 输入口默认 +1 级超频（功率×2、时长×0.5）→ 单口实际 3072 FE/t；第 2 个 HV 口再叠加（见
 * {@link IndustrialVacuumFreezerEvents}）。
 *
 * <p><b>配方</b>：旧 MMCR 真空冷冻机的 5 条配方已按用户要求全部删除，新配方待后续定制。
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class IndustrialVacuumFreezerMachine {

    /** 主控。 */
    public static final ResourceLocation ID = rl("industrial_vacuum_freezer");
    /** 配方类型 {@code new_horizoncore:industrial_vacuum_freezer}。 */
    public static final ResourceLocation RECIPE_TYPE_ID = rl("industrial_vacuum_freezer");

    /** 718 机壳 / 718 框架 / 防爆玻璃 / 隔热夹层。 */
    public static final ResourceLocation CASING = rl("common_alloy718_casing");
    public static final ResourceLocation FRAME = rl("alloy718_casing_frame");
    public static final ResourceLocation GLASS = rl("blast_glass");
    public static final ResourceLocation INSULATION = rl("thermal_insulation");

    /** 配方基值功率（FE/t）= HV 1024 × 1.5；单 HV 电源输入口默认超频后 ×2 → 3072 FE/t。 */
    public static final int BASE_FE_PER_TICK = 1536;

    /** 接口上限（图纸 v1，均无强制下限）：电源入 / 物品入 / 物品出 / 流体入 / 流体出 各 0~2。 */
    public static final int MAX_ENERGY_IN = 2;
    public static final int MAX_ITEM_IN = 2;
    public static final int MAX_ITEM_OUT = 2;
    public static final int MAX_FLUID_IN = 2;
    public static final int MAX_FLUID_OUT = 2;

    private static final ResourceLocation DEVICES_TAB =
            ResourceLocation.fromNamespaceAndPath("unbound", "devices");

    /**
     * 结构：5 层（L0→L4）× 3 行（z=0 正面 → z=2 背面）× 7 列（x=0..6，左→右）。
     * 字符：M 718 机壳 · J 隔热夹层 · F 718 框架 · G 防爆玻璃 · C 主控 · {@code .} 不检查。
     * M / J 谓词同时接受 HV 通用口。
     */
    private static final String[] LAYERS = {
            // L0 基座
            "FMF.FJF|MMM.JJJ|FMF.FJF",
            // L1：真空柜正面主控 C；冷机柜正面防爆玻璃（下排）
            "FCF.GGG|M.M.JFJ|FMF.FJF",
            // L2：真空柜正面 3 格桁架格栅；x=3 隔热夹层真空管道（3 深贯通）；冷机柜玻璃（上排）
            "FFFJGGG|M.MJJFJ|FMFJFJF",
            // L3：真空柜机壳面板；冷机柜隔热夹层门楣
            "FMF.FJF|M.M.J.J|FMF.FJF",
            // L4 顶盖
            "FFF.FFF|FMF.FJF|FFF.FFF",
    };

    private IndustrialVacuumFreezerMachine() {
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
        // 配方页：物品入 2 / 物品出 2 / 流体入 2 / 流体出 2（与端口上限一致）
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
                        "block.new_horizoncore.industrial_vacuum_freezer",
                        "gui.new_horizoncore.industrial_vacuum_freezer.hint"))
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
                                Component.translatable("tooltip.new_horizoncore.industrial_vacuum_freezer.line1"),
                                Component.translatable("tooltip.new_horizoncore.industrial_vacuum_freezer.line2"),
                                Component.translatable("tooltip.new_horizoncore.industrial_vacuum_freezer.line3"),
                                Component.translatable("tooltip.new_horizoncore.industrial_vacuum_freezer.line4")))
                        .build())
                .machineSettings(() -> settings)
                .recipeLogicSettings(recipeLogic);
        MultiblockMachineDefinition def = builder.build();

        def.blockPatternFactory(IndustrialVacuumFreezerMachine::buildPattern);
        def.shapeInfoFactory(IndustrialVacuumFreezerMachine::buildShapeInfos);
        return def;
    }

    private static BlockPattern buildPattern(MBDMultiblockMachine machine) {
        Block casing = BuiltInRegistries.BLOCK.get(CASING);
        Block insulation = BuiltInRegistries.BLOCK.get(INSULATION);
        Block frame = BuiltInRegistries.BLOCK.get(FRAME);
        Block glass = BuiltInRegistries.BLOCK.get(GLASS);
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
