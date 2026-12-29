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
 * 「尾气洗涤塔」—— MBD2 多方块 HV 机器（2026-12-28 用户定稿后实装）。
 *
 * <p><b>结构</b> 3×3×11 细高逆流洗涤塔（图纸 {@code tmp_tail_scrubber/tail_scrubber_blueprint.png}）：
 * <ul>
 *   <li>L0 集液槽基座（四角框架 + 实心 718 机壳）；</li>
 *   <li>L1 设备层（正面中央主控）；L2 喷淋层（正面 1 格玻璃视窗）；</li>
 *   <li>L3~L4 下填料段（正面 3×2 玻璃观察窗）；L5 加强箍（四角框架）；</li>
 *   <li>L6~L7 上喷淋/除雾段（正面 3×2 玻璃观察窗）；L8 顶盖（中心玻璃视镜）；</li>
 *   <li>L9~L10 中心 1×1×2 烟囱（718 机壳）；内部 L1~L7 中心 1×1×7 塔内气道。</li>
 * </ul>
 *
 * <p><b>接口（只认 HV 通用口，占 718 机壳格；7 类各 0~4、无强制下限，最多 28 口）</b>：
 * 电源输入 / 电源输出 / 物品输入 / 物品输出 / 流体输入 / 流体输出 / 化学品输入 / 化学品输出。
 * 逆流推荐：E 背面 L1、P 背面 L2、K 背面 L3、Q 背面 L4、V 背面 L7、L 左 L6、R 右 L0。
 *
 * <p><b>功率</b>：HV 常规 ×1.5——配方基值 1536 FE/t（1024×1.5）；HV 电源输入口默认 +1 级超频
 * （功率×2、时长×0.5）→ 单口实际 3072 FE/t（见 {@link TailGasScrubberEvents}）。
 *
 * <p><b>配方</b>：暂未定制（JEI 配方页为空），配方类型 {@code new_horizoncore:tail_gas_scrubber}。
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class TailGasScrubberMachine {

    /** 主控。 */
    public static final ResourceLocation ID = rl("tail_gas_scrubber");
    /** 配方类型 {@code new_horizoncore:tail_gas_scrubber}。 */
    public static final ResourceLocation RECIPE_TYPE_ID = rl("tail_gas_scrubber");

    /** 718 机壳 / 718 框架 / 防爆玻璃。 */
    public static final ResourceLocation CASING = rl("common_alloy718_casing");
    public static final ResourceLocation FRAME = rl("alloy718_casing_frame");
    public static final ResourceLocation GLASS = rl("blast_glass");

    /** 配方基值功率（FE/t）：HV 常规 1024；单 HV 电源输入口默认超频后 ×2 → 2048 FE/t。 */
    public static final int BASE_FE_PER_TICK = 1536;

    /** 接口上限：只认 HV 通用口，7 类口各 0~4、无强制下限（端口计数共享）。 */
    public static final int MAX_PER_PORT = 4;

    private static final ResourceLocation DEVICES_TAB =
            ResourceLocation.fromNamespaceAndPath("unbound", "devices");

    /**
     * 结构：5 层（L0→L4）× 5 行（z=0 正面 → z=4 背面）× 7 列（x=0..6，左→右）。
     * 字符：M 718 机壳 · J 隔热夹层 · F 718 框架 · G 防爆玻璃 · N 铌线圈 · C 主控 · {@code .} 不检查。
     * M / J 谓词同时接受 HV 通用口；F / G / N 不可换口。
     */
    private static final String[] LAYERS = {
            "FMF|MMM|FMF",
            "MCM|M.M|MMM",
            "MGM|M.M|MMM",
            "GGG|M.M|MMM",
            "GGG|M.M|MMM",
            "FMF|M.M|FMF",
            "GGG|M.M|MMM",
            "GGG|M.M|MMM",
            "FMF|MGM|FMF",
            "...|.M.|...",
            "...|.M.|...",
    };

    private TailGasScrubberMachine() {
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
                .setUiTemplate(MBDRecipeUi.page(new MBDRecipeUi.Spec(1, 1, 2, 2, 2, 2))));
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
                        "block.new_horizoncore.tail_gas_scrubber",
                        "gui.new_horizoncore.tail_gas_scrubber.hint"))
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
                                Component.translatable("tooltip.new_horizoncore.tail_gas_scrubber.line1"),
                                Component.translatable("tooltip.new_horizoncore.tail_gas_scrubber.line2"),
                                Component.translatable("tooltip.new_horizoncore.tail_gas_scrubber.line3"),
                                Component.translatable("tooltip.new_horizoncore.tail_gas_scrubber.line4")))
                        .build())
                .machineSettings(() -> settings)
                .recipeLogicSettings(recipeLogic);
        MultiblockMachineDefinition def = builder.build();

        def.blockPatternFactory(TailGasScrubberMachine::buildPattern);
        def.shapeInfoFactory(TailGasScrubberMachine::buildShapeInfos);
        return def;
    }

    private static BlockPattern buildPattern(MBDMultiblockMachine machine) {
        Block casing = BuiltInRegistries.BLOCK.get(CASING);
        Block frame = BuiltInRegistries.BLOCK.get(FRAME);
        Block glass = BuiltInRegistries.BLOCK.get(GLASS);
        Block controller = BuiltInRegistries.BLOCK.get(ID);

        // 只认 HV 通用口（不接 MV/LV）；7 类口各 0~4（无强制下限）
        Block hvEnergyIn = BuiltInRegistries.BLOCK.get(NHHvPorts.ENERGY_IN);
        Block hvItemIn = BuiltInRegistries.BLOCK.get(NHHvPorts.ITEM_IN);
        Block hvItemOut = BuiltInRegistries.BLOCK.get(NHHvPorts.ITEM_OUT);
        Block hvFluidIn = BuiltInRegistries.BLOCK.get(NHHvPorts.FLUID_IN);
        Block hvFluidOut = BuiltInRegistries.BLOCK.get(NHHvPorts.FLUID_OUT);
        Block hvChemIn = BuiltInRegistries.BLOCK.get(NHHvPorts.CHEM_IN);
        Block hvChemOut = BuiltInRegistries.BLOCK.get(NHHvPorts.CHEM_OUT);

        TraceabilityPredicate e = Predicates.blocks(hvEnergyIn).setMaxGlobalLimited(MAX_PER_PORT);
        TraceabilityPredicate pi = Predicates.blocks(hvItemIn).setMaxGlobalLimited(MAX_PER_PORT);
        TraceabilityPredicate po = Predicates.blocks(hvItemOut).setMaxGlobalLimited(MAX_PER_PORT);
        TraceabilityPredicate fi = Predicates.blocks(hvFluidIn).setMaxGlobalLimited(MAX_PER_PORT);
        TraceabilityPredicate fo = Predicates.blocks(hvFluidOut).setMaxGlobalLimited(MAX_PER_PORT);
        TraceabilityPredicate ci = Predicates.blocks(hvChemIn).setMaxGlobalLimited(MAX_PER_PORT);
        TraceabilityPredicate co = Predicates.blocks(hvChemOut).setMaxGlobalLimited(MAX_PER_PORT);

        // 机壳位（及隔热夹层位）= 结构方块 或 HV 通用口（端口计数在这些谓词间共享）
        TraceabilityPredicate m = Predicates.blocks(casing).or(e).or(pi).or(po).or(fi).or(fo).or(ci).or(co).or(NHParallelChamber.predicate());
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
