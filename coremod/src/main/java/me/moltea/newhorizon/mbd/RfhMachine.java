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
 * 转底炉（Rotary Hearth Furnace，2026-12-29 实装）—— MBD2 纵向多方块高温炉。
 *
 * <p><b>结构 7(X) × 7(Z) × 13(Y) 下大上小三级阶梯塔</b>（图纸 {@code tmp_rotary_hearth_furnace/rotary_hearth_furnace_blueprint.png}）：
 * 7×7 八边形底座段（L0~L4）→ 5×5 八边形中段（L5~L9）→ 3×3 收口顶段（L10~L12）；
 * 中心 (3,3) 全高为 5N 机壳压实密封芯柱，L4/L9 为机壳压实密封隔板；
 * 5N 框架只做外围四根承重棱柱（共 52 块，左右/前后镜像对称，逐段收拢稳定筒体）；
 * 四段加热环（L1/L3/L6/L8 每层 8 枚线圈，共 32 枚）；主控位于 L1 正面中央 (x=3, z=0, y=1)。
 *
 * <p><b>线圈仅支持 MK4 及以上</b>：{@code htr_coil_mk6}（5N 超强集热线圈，等效 4 档，继承已移除的
 * MK4 托林线圈功率与性能）与 {@code htr_coil_mk5}（深渊钽线圈，5 档），任意混放；
 * 判档取结构内最低线圈档（4 或 5），5 档烫深渊之锭需 32 枚全为 MK5。
 *
 * <p><b>配方 / 功率</b>：独立配方类型 {@link #RECIPE_TYPE_ID}，由 startup 桥
 * {@code global.UB_RFH} 把 HTR 全部配方逐条复制并直接落盘为
 * <b>每 tick FE ×3、配方时间 ×0.5</b>（JEI 直接显示实值，不叠加 HTR 超档曲线）。
 * 线圈仅做档位门槛校验（见 {@link RfhEvents}）；档位 ≥3 的配方需 ≥2 个 HV 能量输入口。
 *
 * <p><b>接口</b>：仅 HV 通用口（{@link NHHvPorts}），可替换 5N 机壳 M 或外壁隔热夹层 J 格，
 * 各型 0~2；K 线圈 / F 框架 / G 玻璃 / C 主控 / I 隔热炉底不可换口。
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class RfhMachine {

    /** 主控 {@code new_horizoncore:rotary_hearth_furnace}。 */
    public static final ResourceLocation ID = rl("rotary_hearth_furnace");
    /** 独立配方类型 {@code new_horizoncore:rfh}（全部配方落盘为 HTR 的 ×3 功率 / ×0.5 时间）。 */
    public static final ResourceLocation RECIPE_TYPE_ID = rl("rfh");

    /** 结构方块。 */
    public static final ResourceLocation CASING = rl("common_5n_composite_alloy_casing");
    public static final ResourceLocation FRAME = rl("5n_composite_alloy_frame");
    public static final ResourceLocation GLASS = rl("blast_glass");
    public static final ResourceLocation INSULATION = rl("thermal_insulation");

    /** 仅支持 MK4 及以上线圈：5N 超强集热线圈（等效 4 档）+ MK5 深渊钽线圈。 */
    public static final ResourceLocation[] COILS = {
            HtrMachine.COIL_MK6, HtrMachine.COILS[3]};

    /** 转底炉相对 HTR 的强化倍率：每 tick 能耗 ×3、配方时长 ×0.5。 */
    public static final double POWER_MULTIPLIER = 3.0;
    public static final double DURATION_MULTIPLIER = 0.5;

    private static final ResourceLocation DEVICES_TAB =
            ResourceLocation.fromNamespaceAndPath("unbound", "devices");

    private RfhMachine() {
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
        // 与 HTR 相同的槽位模板，保证 JEI / 主控配方页一致
        event.register(new MBDRecipeType(RECIPE_TYPE_ID)
                .setUiTemplate(MBDRecipeUi.page(new MBDRecipeUi.Spec(4, 3, 4, 3, 0, 0))));
    }

    // ---------------- 主控 ----------------

    private static MultiblockMachineDefinition controllerDefinition() {
        MachineState rootState = MachineState.baseBuilder()
                .modelRenderer(rl("block/" + ID.getPath()))
                .shape(Shapes.block())
                .lightLevel(0)
                .child("working", w -> w
                        .modelRenderer(rl("block/" + ID.getPath() + "_active"))
                        .lightLevel(9))
                .child("waiting", w -> w
                        .modelRenderer(rl("block/" + ID.getPath()))
                        .lightLevel(0))
                .child("suspend", w -> w
                        .modelRenderer(rl("block/" + ID.getPath()))
                        .lightLevel(0))
                .build();

        ConfigMachineSettings settings = ConfigMachineSettings.builder()
                .machineLevel(0)
                .hasUI(true)
                .uiTemplate(MachineUiBuilder.mbdStatusPage(
                        "block.new_horizoncore.rotary_hearth_furnace",
                        "gui.new_horizoncore.rotary_hearth_furnace.hint"))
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
                                Component.translatable("tooltip.new_horizoncore.rfh.line1"),
                                Component.translatable("tooltip.new_horizoncore.rfh.line2"),
                                Component.translatable("tooltip.new_horizoncore.rfh.line3"),
                                Component.translatable("tooltip.new_horizoncore.rfh.line4")))
                        .build())
                .machineSettings(() -> settings)
                .recipeLogicSettings(recipeLogic);
        MultiblockMachineDefinition def = builder.build();

        def.blockPatternFactory(RfhMachine::buildPattern);
        def.shapeInfoFactory(RfhMachine::buildShapeInfos);
        return def;
    }

    // ---------------- 结构 pattern ----------------

    /**
     * aisles 自下而上（UP，L0→L12），rows 自后向前（FRONT，z=6→0），chars 自左向右（LEFT，x=0→6）。
     * 整体为 7×7×13 下大上小三级阶梯塔：7×7 八边形（L0~L4）→ 5×5 八边形（L5~L9）→ 3×3（L10~L12）。
     * 中心 (3,3) 全高 M 机壳压实密封芯柱；四段加热环共 32 枚 MK4+ 线圈；
     * L4/L9 为机壳压实密封隔板；F 仅作外围四根承重棱柱（共 52 块，全镜像对称、逐段收拢）。
     *
     * <pre>
     * L0  ：..MMM.. / .MMMMM. / FMIIIMF / MMIMIMM / FMIIIMF / .MMMMM. / ..MMM..   底座（中心 M 芯柱 + 8 隔热炉底）
     * L1  ：..MGM.. / .MKGKM. / FKMMMKF / GGMMMGG / FKMMMKF / .MKGKM. / ..GCG..   加热环 I · 转底炉床（主控 C）
     * L2  ：..MMM.. / .JJJJJ. / FJ...JF / MJ.M.JM / FJ...JF / .JJJJJ. / ..MMM..   隔热夹层圈 A
     * L3  ：..MGM.. / .MKGKM. / FKMMMKF / GGMMMGG / FKMMMKF / .MKGKM. / ..GGG..   加热环 II
     * L4  ：..MMM.. / .MMMMM. / FMMMMMF / MMMMMMM / FMMMMMF / .MMMMM. / ..MMM..   机壳压实密封隔板 A
     * L5  ：....... / ..MMM.. / .FMMMF. / .MMMMM. / .FMMMF. / ..MMM.. / .......   收窄过渡 7x7 → 5x5
     * L6  ：....... / ..KKK.. / .F...F. / .K.M.K. / .F...F. / ..KKK.. / .......   加热环 III
     * L7  ：....... / ..JJJ.. / .F...F. / .J.M.J. / .F...F. / ..JJJ.. / .......   隔热夹层圈 B
     * L8  ：....... / ..KKK.. / .F...F. / .K.M.K. / .F...F. / ..KKK.. / .......   加热环 IV
     * L9  ：....... / ..MMM.. / .FMMMF. / .MMMMM. / .FMMMF. / ..MMM.. / .......   机壳压实密封隔板 B
     * L10 ：....... / ....... / ..FMF.. / ..MMM.. / ..FMF.. / ....... / .......   收窄过渡 5x5 → 3x3
     * L11 ：....... / ....... / ..FGF.. / ..GMG.. / ..FGF.. / ....... / .......   玻璃天窗收口
     * L12 ：....... / ....... / ..FMF.. / ..MMM.. / ..FMF.. / ....... / .......   顶盖
     * </pre>
     *
     * M = 5N 机壳（可换 HV 口），J = 外壁隔热夹层（可换 HV 口），I = 隔热炉底（固定），
     * F = 5N 框架，K = MK4+ 线圈，G = 防爆玻璃，C = 主控，`.` = 空腔 / 收窄外部不校验。
     */
    private static BlockPattern buildPattern(MBDMultiblockMachine machine) {
        Block casing = BuiltInRegistries.BLOCK.get(CASING);
        Block frame = BuiltInRegistries.BLOCK.get(FRAME);
        Block glass = BuiltInRegistries.BLOCK.get(GLASS);
        Block insulation = BuiltInRegistries.BLOCK.get(INSULATION);
        Block coil6 = BuiltInRegistries.BLOCK.get(HtrMachine.COIL_MK6);
        Block coil5 = BuiltInRegistries.BLOCK.get(HtrMachine.COILS[3]);
        Block controller = BuiltInRegistries.BLOCK.get(ID);

        // 仅 HV 通用口，可替换 M 或 J；同一 predicate 对象在两处复用 → 合计上限 2
        TraceabilityPredicate itemIn = Predicates.blocks(
                BuiltInRegistries.BLOCK.get(NHHvPorts.ITEM_IN)).setMaxGlobalLimited(2, 0);
        TraceabilityPredicate itemOut = Predicates.blocks(
                BuiltInRegistries.BLOCK.get(NHHvPorts.ITEM_OUT)).setMaxGlobalLimited(2, 0);
        TraceabilityPredicate fluidIn = Predicates.blocks(
                BuiltInRegistries.BLOCK.get(NHHvPorts.FLUID_IN)).setMaxGlobalLimited(2, 0);
        TraceabilityPredicate fluidOut = Predicates.blocks(
                BuiltInRegistries.BLOCK.get(NHHvPorts.FLUID_OUT)).setMaxGlobalLimited(2, 0);
        TraceabilityPredicate energyIn = Predicates.blocks(
                BuiltInRegistries.BLOCK.get(NHHvPorts.ENERGY_IN)).setMaxGlobalLimited(2, 0);

        TraceabilityPredicate m = Predicates.blocks(casing)
                .or(itemIn).or(itemOut).or(fluidIn).or(fluidOut).or(energyIn).or(NHParallelChamber.predicate());
        TraceabilityPredicate j = Predicates.blocks(insulation)
                .or(itemIn).or(itemOut).or(fluidIn).or(fluidOut).or(energyIn).or(NHParallelChamber.predicate());
        TraceabilityPredicate k = Predicates.blocks(coil6, coil5);

        FactoryBlockPattern factory = FactoryBlockPattern.start(
                RelativeDirection.LEFT, RelativeDirection.FRONT, RelativeDirection.UP);
        factory = factory
                // L0
                .aisle("..MMM..", ".MMMMM.", "FMIIIMF", "MMIMIMM", "FMIIIMF", ".MMMMM.", "..MMM..")
                // L1
                .aisle("..MGM..", ".MKGKM.", "FKMMMKF", "GGMMMGG", "FKMMMKF", ".MKGKM.", "..GCG..")
                // L2
                .aisle("..MMM..", ".JJJJJ.", "FJ...JF", "MJ.M.JM", "FJ...JF", ".JJJJJ.", "..MMM..")
                // L3
                .aisle("..MGM..", ".MKGKM.", "FKMMMKF", "GGMMMGG", "FKMMMKF", ".MKGKM.", "..GGG..")
                // L4
                .aisle("..MMM..", ".MMMMM.", "FMMMMMF", "MMMMMMM", "FMMMMMF", ".MMMMM.", "..MMM..")
                // L5
                .aisle(".......", "..MMM..", ".FMMMF.", ".MMMMM.", ".FMMMF.", "..MMM..", ".......")
                // L6
                .aisle(".......", "..KKK..", ".F...F.", ".K.M.K.", ".F...F.", "..KKK..", ".......")
                // L7
                .aisle(".......", "..JJJ..", ".F...F.", ".J.M.J.", ".F...F.", "..JJJ..", ".......")
                // L8
                .aisle(".......", "..KKK..", ".F...F.", ".K.M.K.", ".F...F.", "..KKK..", ".......")
                // L9
                .aisle(".......", "..MMM..", ".FMMMF.", ".MMMMM.", ".FMMMF.", "..MMM..", ".......")
                // L10
                .aisle(".......", ".......", "..FMF..", "..MMM..", "..FMF..", ".......", ".......")
                // L11
                .aisle(".......", ".......", "..FGF..", "..GMG..", "..FGF..", ".......", ".......")
                // L12
                .aisle(".......", ".......", "..FMF..", "..MMM..", "..FMF..", ".......", ".......");
        return factory
                .where('C', Predicates.controller(Predicates.blocks(controller)))
                .where('M', m)
                .where('J', j)
                .where('I', Predicates.blocks(insulation))
                .where('F', Predicates.blocks(frame))
                .where('K', k)
                .where('G', Predicates.blocks(glass))
                .where('.', Predicates.any())
                .build();
    }

    private static MultiblockShapeInfo[] buildShapeInfos(MultiblockMachineDefinition def) {
        BlockPattern pattern = buildPattern(null);
        int[] repetition = new int[13];
        java.util.Arrays.fill(repetition, 1);
        return new MultiblockShapeInfo[]{new MultiblockShapeInfo(pattern.getPreview(repetition))};
    }
}
