package me.moltea.newhorizon.mbd;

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
import java.util.List;
import me.moltea.newhorizon.NewHorizonCore;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.shapes.Shapes;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

/**
 * 「化学反应釜」—— MBD2 多方块，3×3×3 封闭盒（2026-12-10 用户定稿：从 MMCR 完整移植）。
 *
 * <p><b>移植来源</b>：MMCR {@code unboundmm:chem_reactor}（结构 / 配方 / 定位完全搬过来，
 * 旧版 MMCR 机器在移植完成后删除）。结构、外壳材质、配方语义一律对齐旧版，只把
 * 配方承载从 MMCR 的 recipe pool 换成 MBD2 的 {@code new_horizoncore:chemical_reactor}。
 *
 * <p><b>结构 = 3×3×3（27 格）</b>：
 * <ul>
 *   <li>封闭盒：内部仅中央 1 格空腔；</li>
 *   <li>控制器嵌在「后墙中排中央」（外露可点，与 MMCR 原版一致）；</li>
 *   <li>外壳 = 聚四氟乙烯方块 {@code kubejs:tetrafluoroethylene_block}（沿用旧版外观）。</li>
 * </ul>
 *
 * <p><b>接口自由摆放（格雷式，用户 2026-12-12 再次定稿）</b>：与 MMCR 原版一致 ——
 * <b>除主控位置外，机身任意一格都可以把机壳换成任意接口</b>。实现上把「机壳」与
 * 「各接口」用 {@link TraceabilityPredicate#or(TraceabilityPredicate)} 合并成一个通配谓词，
 * 机壳进 {@code common}、各接口带全局限制进 {@code limited}。
 *
 * <p><b>接口等级</b>（2026-12-12 用户定稿）：物品/流体/化学品/电源的所有进出口一律
 * <b>LV 与 MV 通用</b>， {@code Predicates.blocks(LV, MV)} 两种都认；本机不另注册端口。
 * 其中<b>电源进 / 流体进 / 流体出各强制至少 1 个</b>（用户明确要求固定必须有）；
 * 物品进出、化学品进出保留支持但不强制（现有十几条 MEK 灌注配方靠化学品口运行）。
 *
 * <p><b>2026-12-20 修复玩家反馈「LV 接口怎么搭都不成型」</b>：12-15 的模板规则把
 * 物品进出/化学品进出也改成了 min 1，等于强制玩家一个 3×3×3 里必须摆齐 7 类接口
 * （物品进/出、流体进/出、化学品进/出、电源进），少任何一类就永远不成型；而物品/化学品
 * 接口在许多配方里根本用不上。现改为<b>所有接口均不设下限</b>（只限上限：电源 4 个、
 * 其余每种 2 个），机壳 + 主控摆对即成型，缺哪种接口只影响对应配方能否运行；
 * LV / MV 两套接口任一都认（{@code Predicates.blocks(LV, MV)}）。
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class ChemicalReactorMachine {

    /** 主控。 */
    public static final ResourceLocation ID = rl("chemical_reactor");
    /** 配方类型 {@code new_horizoncore:chemical_reactor}。 */
    public static final ResourceLocation RECIPE_TYPE_ID = rl("chemical_reactor");

    /** 外壳：聚四氟乙烯方块（kubejs 命名空间，沿用旧版 MMCR 化学釜外观）。 */
    public static final ResourceLocation CASING =
            ResourceLocation.fromNamespaceAndPath("kubejs", "tetrafluoroethylene_block");

    private static final ResourceLocation DEVICES_TAB =
            ResourceLocation.fromNamespaceAndPath("unbound", "devices");

    /**
     * 结构：3 层（Y）× 3 行（Z，第 0 行 = 背面、第 2 行 = 正面）× 3 列（X）。
     *
     * <p>字符：H 通配（机壳 或 任意接口）· C 主控 · {@code .} 不检查（中央空腔 / 外部空气）。
     */
    private static final String[] LAYERS = {
            // L0 底板：3×3 满铺（通配）
            "HHH|HHH|HHH",
            // L1 中层：外圈通配，中央 1 格空腔
            "HHH|H.H|HHH",
            // L2 顶盖：顶盖前缘（正面一侧）中央 = 主控，其余通配
            "HHH|HHH|HCH",
    };

    private ChemicalReactorMachine() {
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
        // 机器界面 / JEI 模板按用户要求「全部机器做完再统一做」，这里只登记配方类型。
        event.register(new MBDRecipeType(RECIPE_TYPE_ID)
                .setUiTemplate(MBDRecipeUi.page(new MBDRecipeUi.Spec(3, 2, 3, 3, 3, 2))));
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
                .uiTemplate(MachineUiBuilder.mbdStatusPage("block.new_horizoncore.chemical_reactor", "gui.new_horizoncore.chemical_reactor.hint"))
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
                                Component.translatable("tooltip.new_horizoncore.chemical_reactor.line1"),
                                Component.translatable("tooltip.new_horizoncore.chemical_reactor.line2"),
                                Component.translatable("tooltip.new_horizoncore.chemical_reactor.line3"),
                                Component.translatable("tooltip.new_horizoncore.chemical_reactor.line4")))
                        .build())
                .machineSettings(() -> settings)
                .recipeLogicSettings(recipeLogic);
        MultiblockMachineDefinition def = builder.build();

        def.blockPatternFactory(ChemicalReactorMachine::buildPattern);
        def.shapeInfoFactory(ChemicalReactorMachine::buildShapeInfos);
        return def;
    }

    private static BlockPattern buildPattern(MBDMultiblockMachine machine) {
        Block casing = BuiltInRegistries.BLOCK.get(CASING);
        Block controller = BuiltInRegistries.BLOCK.get(ID);

        // 2026-12-12 用户定稿：所有接口一律 LV / MV 通用，机身任意格（主控除外）都能放。
        // 每个谓词用 Predicates.blocks(LV块, MV块) 同时认两种等级。
        Block itemIn = BuiltInRegistries.BLOCK.get(NHMvPorts.ITEM_IN);
        Block itemOut = BuiltInRegistries.BLOCK.get(NHMvPorts.ITEM_OUT);
        Block fluidIn = BuiltInRegistries.BLOCK.get(NHMvPorts.FLUID_IN);
        Block fluidOut = BuiltInRegistries.BLOCK.get(NHMvPorts.FLUID_OUT);
        Block chemIn = BuiltInRegistries.BLOCK.get(NHMvPorts.CHEM_IN);
        Block chemOut = BuiltInRegistries.BLOCK.get(NHMvPorts.CHEM_OUT);
        Block energyIn = BuiltInRegistries.BLOCK.get(NHMvPorts.ENERGY_IN);
        Block lvItemIn = BuiltInRegistries.BLOCK.get(NHLvPorts.ITEM_IN);
        Block lvItemOut = BuiltInRegistries.BLOCK.get(NHLvPorts.ITEM_OUT);
        Block lvFluidIn = BuiltInRegistries.BLOCK.get(NHLvPorts.FLUID_IN);
        Block lvFluidOut = BuiltInRegistries.BLOCK.get(NHLvPorts.FLUID_OUT);
        Block lvChemIn = BuiltInRegistries.BLOCK.get(NHLvPorts.CHEM_IN);
        Block lvChemOut = BuiltInRegistries.BLOCK.get(NHLvPorts.CHEM_OUT);
        Block lvEnergyIn = BuiltInRegistries.BLOCK.get(NHLvPorts.ENERGY_IN);
        // 2026-12-26：HV 通用接口兼容（LV/MV/HV 三套通用口都认）
        Block hvItemIn = BuiltInRegistries.BLOCK.get(NHHvPorts.ITEM_IN);
        Block hvItemOut = BuiltInRegistries.BLOCK.get(NHHvPorts.ITEM_OUT);
        Block hvFluidIn = BuiltInRegistries.BLOCK.get(NHHvPorts.FLUID_IN);
        Block hvFluidOut = BuiltInRegistries.BLOCK.get(NHHvPorts.FLUID_OUT);
        Block hvChemIn = BuiltInRegistries.BLOCK.get(NHHvPorts.CHEM_IN);
        Block hvChemOut = BuiltInRegistries.BLOCK.get(NHHvPorts.CHEM_OUT);
        Block hvEnergyIn = BuiltInRegistries.BLOCK.get(NHHvPorts.ENERGY_IN);

        // 机壳（进 common，无数量上限）
        TraceabilityPredicate x = Predicates.blocks(casing);
        // 每种接口 LV+MV 都认；带全局数量上限，与机壳 or 合并 → 任意一格可换接口。
        // 2026-12-20 修正（玩家反馈 LV 接口怎么搭都不成型）：
        //   所有接口都不设下限（minCount=-1），只保留每种接口的数量上限：
        //   电源输入最多 4 个（按工具提示），其余每种最多 2 个。
        //   机壳 + 主控摆对即可成型；缺哪类接口只会导致需要它的配方跑不了，不会卡成型。
        //   这样 LV 玩家按自己手头有的接口随便摆（哪怕只放电源/只放流体）都能成型。
        TraceabilityPredicate ii = Predicates.blocks(itemIn, lvItemIn, hvItemIn)
                .setMaxGlobalLimited(2, 1);
        TraceabilityPredicate io = Predicates.blocks(itemOut, lvItemOut, hvItemOut)
                .setMaxGlobalLimited(2, 1);
        TraceabilityPredicate fi = Predicates.blocks(fluidIn, lvFluidIn, hvFluidIn)
                .setMaxGlobalLimited(2, 1);
        TraceabilityPredicate fo = Predicates.blocks(fluidOut, lvFluidOut, hvFluidOut)
                .setMaxGlobalLimited(2, 1);
        TraceabilityPredicate ci = Predicates.blocks(chemIn, lvChemIn, hvChemIn)
                .setMaxGlobalLimited(2, 1);
        TraceabilityPredicate co = Predicates.blocks(chemOut, lvChemOut, hvChemOut)
                .setMaxGlobalLimited(2, 1);
        TraceabilityPredicate ei = Predicates.blocks(energyIn, lvEnergyIn, hvEnergyIn)
                .setMaxGlobalLimited(4, 1);

        // H = 机壳 或 任意接口（格雷式自由摆放：除主控外任何位置都能换接口）
        TraceabilityPredicate h = x
                .or(ii).or(io)
                .or(fi).or(fo)
                .or(ci).or(co)
                .or(ei).or(NHParallelChamber.predicate());

        FactoryBlockPattern factory = FactoryBlockPattern.start(
                RelativeDirection.LEFT, RelativeDirection.FRONT, RelativeDirection.UP);
        for (String layer : LAYERS) {
            factory = factory.aisle(layer.split("\\|"));
        }
        return factory
                .where('C', Predicates.controller(Predicates.blocks(controller)))
                .where('H', h)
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
