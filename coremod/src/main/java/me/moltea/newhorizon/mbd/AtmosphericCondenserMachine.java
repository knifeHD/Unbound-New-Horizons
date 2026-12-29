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
 * 「地面大气冷凝器」—— MBD2 多方块 HV 机器（2026-12-28 用户图纸定稿后实装）。
 *
 * <p><b>结构</b> 5×5×7 立式冷凝塔（图纸 {@code tmp_atm_condenser/atmospheric_condenser_blueprint.png}）：
 * <ul>
 *   <li>L0 基座：5×5 718 合金机壳，四角框架包角；</li>
 *   <li>L1 腰线（接口层）：四角框架 + 每面 3 格机壳，正面中央主控，内部中央 1×1 框架芯柱起点；</li>
 *   <li>L2~L4 塔身：四角框架立柱 + 每面 1 格宽防爆玻璃竖窗 + 中央芯柱贯通；</li>
 *   <li>L5 上腰线：同 L1 无主控；L6 顶盖：框架檐口 + 3×3 防爆玻璃天窗 + 中心框架排气帽。</li>
 * </ul>
 *
 * <p><b>接口（只认 HV 通用口）</b>：M 谓词 = 718 机壳 或 HV 通用口：
 * 电源输入 {@code hv_energy_port_in} 1~2 个、化学品输出 {@code hv_chemical_port_out} 1~8 个、
 * 流体输出 {@code hv_fluid_port_out} 0~4 个（预留）。主控/接口全部占结构里的机壳位。
 *
 * <p><b>玩法</b>：只需通电，从所在星球维度抽取大气气体。主控编程电路选号切换气体
 * （0 = 停机；每号对应「维度 + 一种气体」，见 {@code kubejs/server_scripts/unbound_atmospheric_condenser.js}）。
 * 配方 {@code data.dimension} 与机器所在维度不符时不启动（{@link AtmosphericCondenserEvents}）。
 *
 * <p><b>功率</b>：配方基值 1024 FE/t、200t；HV 电源输入口走 2026-12-26 规则：每个 HV 输入口
 * 默认 +1 级超频（功率×2、时长×0.5），单口实际 2048 FE/t、100t（5s/批）；双 HV 口再叠加。
 *
 * <p><b>配方/界面</b>：配方类型 {@code new_horizoncore:atmospheric_condenser}，JEI 仅 1 化学品输出槽；
 * 主控 GUI 走通用纯状态页（{@link MachineUiBuilder#mbdStatusPage}）。
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class AtmosphericCondenserMachine {

    /** 主控。 */
    public static final ResourceLocation ID = rl("atmospheric_condenser");
    /** 配方类型 {@code new_horizoncore:atmospheric_condenser}。 */
    public static final ResourceLocation RECIPE_TYPE_ID = rl("atmospheric_condenser");

    /** 机壳：通用 镍铌基塔（718）合金机壳（M 谓词）。 */
    public static final ResourceLocation CASING = rl("common_alloy718_casing");
    /** 框架：镍铌基塔（718）合金机壳框架。 */
    public static final ResourceLocation FRAME = rl("alloy718_casing_frame");
    /** 防爆玻璃（竖窗 / 天窗）。 */
    public static final ResourceLocation GLASS = rl("blast_glass");

    /** 配方 data 里的维度键；缺省 = 任意维度可跑。 */
    public static final String DATA_DIMENSION = "dimension";
    /** 配方基值功率（FE/t）：HV 电源输入口默认 +1 级超频后 ×2 → 单口 2048 FE/t。 */
    public static final int BASE_FE_PER_TICK = 1024;

    /** 接口上限（图纸 v1 定稿）：E 电源 1~2、K 化学品输出 1~8、R 流体输出 0~4。 */
    public static final int MAX_ENERGY_IN = 2;
    public static final int MIN_ENERGY_IN = 1;
    public static final int MAX_CHEM_OUT = 8;
    public static final int MIN_CHEM_OUT = 1;
    public static final int MAX_FLUID_OUT = 4;

    private static final ResourceLocation DEVICES_TAB =
            ResourceLocation.fromNamespaceAndPath("unbound", "devices");

    /**
     * 结构：7 层（L0→L6）× 5 行 × 5 列。行序：每层首行 = 正面（z=0，主控所在一侧）→ 末行 = 背面（z=4）。
     * 字符：M 718 机壳（或 HV 通用口）· F 718 框架 · G 防爆玻璃 · C 主控 · {@code .} 不检查。
     */
    private static final String[] LAYERS = {
            // L0 基座（5×5 实心 718 机壳，四角框架包角）
            "FMMMF|MMMMM|MMMMM|MMMMM|FMMMF",
            // L1 腰线（正面中央主控；内部中央芯柱 F 起点）
            "FMCMF|M...M|M.F.M|M...M|FMMMF",
            // L2 塔身（四角 F + 每面 M G M 竖窗 + 中心芯柱）
            "FMGMF|M...M|G.F.G|M...M|FMGMF",
            // L3 塔身
            "FMGMF|M...M|G.F.G|M...M|FMGMF",
            // L4 塔身
            "FMGMF|M...M|G.F.G|M...M|FMGMF",
            // L5 上腰线（同 L1，无主控）
            "FMMMF|M...M|M.F.M|M...M|FMMMF",
            // L6 顶盖（外圈框架檐口 + 内 3×3 天窗 + 中心排气帽）
            "FFFFF|FGGGF|FGFGF|FGGGF|FFFFF",
    };

    private AtmosphericCondenserMachine() {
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
        // 配方页：无物品/流体输入，只出 1 种 Mek 化学品
        event.register(new MBDRecipeType(RECIPE_TYPE_ID)
                .setUiTemplate(MBDRecipeUi.page(new MBDRecipeUi.Spec(0, 0, 0, 0, 0, 1))));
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
                        "block.new_horizoncore.atmospheric_condenser",
                        "gui.new_horizoncore.atmospheric_condenser.hint"))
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
                                Component.translatable("tooltip.new_horizoncore.atmospheric_condenser.line1"),
                                Component.translatable("tooltip.new_horizoncore.atmospheric_condenser.line2"),
                                Component.translatable("tooltip.new_horizoncore.atmospheric_condenser.line3"),
                                Component.translatable("tooltip.new_horizoncore.atmospheric_condenser.line4")))
                        .build())
                .machineSettings(() -> settings)
                .recipeLogicSettings(recipeLogic);
        MultiblockMachineDefinition def = builder.build();

        def.blockPatternFactory(AtmosphericCondenserMachine::buildPattern);
        def.shapeInfoFactory(AtmosphericCondenserMachine::buildShapeInfos);
        return def;
    }

    private static BlockPattern buildPattern(MBDMultiblockMachine machine) {
        Block casing = BuiltInRegistries.BLOCK.get(CASING);
        Block frame = BuiltInRegistries.BLOCK.get(FRAME);
        Block glass = BuiltInRegistries.BLOCK.get(GLASS);
        Block controller = BuiltInRegistries.BLOCK.get(ID);

        // 只认 HV 通用口（不接 MV/LV）：电源输入 1~2、化学品输出 1~8、流体输出 0~4
        Block hvEnergyIn = BuiltInRegistries.BLOCK.get(NHHvPorts.ENERGY_IN);
        Block hvChemOut = BuiltInRegistries.BLOCK.get(NHHvPorts.CHEM_OUT);
        Block hvFluidOut = BuiltInRegistries.BLOCK.get(NHHvPorts.FLUID_OUT);

        TraceabilityPredicate e = Predicates.blocks(hvEnergyIn)
                .setMaxGlobalLimited(MAX_ENERGY_IN).setMinGlobalLimited(MIN_ENERGY_IN);
        TraceabilityPredicate k = Predicates.blocks(hvChemOut)
                .setMaxGlobalLimited(MAX_CHEM_OUT).setMinGlobalLimited(MIN_CHEM_OUT);
        TraceabilityPredicate r = Predicates.blocks(hvFluidOut)
                .setMaxGlobalLimited(MAX_FLUID_OUT);

        // M = 718 机壳 或 HV 通用口（L1 正面两侧 / L5 上腰线为推荐接口位；其余机壳位同样可换）
        TraceabilityPredicate m = Predicates.blocks(casing).or(e).or(k).or(r).or(NHParallelChamber.predicate());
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
