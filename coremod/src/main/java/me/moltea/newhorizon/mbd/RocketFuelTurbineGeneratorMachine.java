package me.moltea.newhorizon.mbd;

import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.SpriteTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.UITemplate;
import com.lowdragmc.lowdraglib2.gui.ui.data.FillDirection;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.elements.FluidSlot;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ItemSlot;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ProgressBar;
import com.lowdragmc.lowdraglib2.gui.ui.elements.inventory.InventorySlots;
import com.lowdragmc.mbd2.api.block.RotationState;
import com.lowdragmc.mbd2.api.capability.recipe.IO;
import com.lowdragmc.mbd2.api.pattern.BlockPattern;
import com.lowdragmc.mbd2.api.pattern.FactoryBlockPattern;
import com.lowdragmc.mbd2.api.pattern.MultiblockShapeInfo;
import com.lowdragmc.mbd2.api.pattern.Predicates;
import com.lowdragmc.mbd2.api.pattern.TraceabilityPredicate;
import com.lowdragmc.mbd2.api.pattern.util.RelativeDirection;
import com.lowdragmc.mbd2.api.recipe.MBDRecipeType;
import com.lowdragmc.mbd2.common.event.MBDRegistryEvent;
import com.lowdragmc.mbd2.common.machine.MBDMachine;
import com.lowdragmc.mbd2.common.machine.MBDMultiblockMachine;
import com.lowdragmc.mbd2.common.machine.definition.MultiblockMachineDefinition;
import com.lowdragmc.mbd2.common.machine.definition.config.ConfigBlockProperties;
import com.lowdragmc.mbd2.common.machine.definition.config.ConfigItemProperties;
import com.lowdragmc.mbd2.common.machine.definition.config.ConfigMachineSettings;
import com.lowdragmc.mbd2.common.machine.definition.config.ConfigRecipeLogicSettings;
import com.lowdragmc.mbd2.common.machine.definition.config.MachineState;
import com.lowdragmc.mbd2.common.machine.definition.config.toggle.ToggleCreativeTab;
import com.lowdragmc.mbd2.common.trait.forgeenergy.ForgeEnergyCapabilityTrait;
import com.lowdragmc.mbd2.common.trait.item.ItemSlotCapabilityTrait;
import com.lowdragmc.mbd2.common.trait.item.ItemSlotCapabilityTraitDefinition;
import java.util.List;
import java.util.function.IntSupplier;
import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.block.TurbineSupportFrameBlock;
import me.moltea.newhorizon.item.Alloy718RotorItem;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.Shapes;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.appliedenergistics.yoga.YogaOverflow;

/**
 * 「火箭燃料涡轮发电机」—— MBD2 多方块 HV 发电机（2026-12-28 实装）。
 *
 * <p><b>结构</b>：6×7×6（X×Z×Y，195 格）：L0 底座 + 正面 5×5 涡轮支撑架大面 + 内部三级 3×3
 * 涡轮方块盘 + 右侧 3×3 发电机舱，主控在正面最底层中央 (2,0,0)。
 *
 * <p><b>转子</b>：主控界面内 1 格转子槽。默认无转子 → 不工作；放入
 * {@code new_horizoncore:alloy718_rotor} 后开始工作，每工作 1 tick 扣 1 点耐久
 * （满耐久 1,728,000 tick = 24 小时现实时间），耗尽后转子损坏消失、机器停机；
 * 正面 5×5 大面同步切换「空涡轮槽 / 有叶涡轮」贴图。
 *
 * <p><b>能量</b>：所有配方输出 2048 FE/t，经结构内 HV 电源输出口对外供电。
 * <b>燃料</b>：两种火箭燃料（煤油 {@code unbound:rocket_fuel} / 氢氧 {@code kubejs:hydrolox}）
 * + 氧化剂（氧气 {@code c:oxygen} / 烟气 {@code kubejs:flue_gas}）；
 * 烟气作辅助燃烧时燃料消耗更低（燃料利用率更高）。
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class RocketFuelTurbineGeneratorMachine {

    public static final ResourceLocation ID = rl("rocket_fuel_turbine_generator");
    public static final ResourceLocation RECIPE_TYPE_ID = rl("rocket_fuel_turbine_generator");

    /** 718 机壳 / 718 框架 / 涡轮支撑架 / 涡轮方块。 */
    public static final ResourceLocation CASING = rl("common_alloy718_casing");
    public static final ResourceLocation FRAME = rl("alloy718_casing_frame");
    public static final ResourceLocation SUPPORT_FRAME = rl("turbine_support_frame");
    public static final ResourceLocation TURBINE_BLOCK = rl("turbine_block");

    /** 额定发电功率（FE/t）：所有配方固定输出。 */
    public static final int POWER_PER_TICK = 2_048;

    /** 主控内部转子槽 trait 名。 */
    public static final String TRAIT_ROTOR = "rft_rotor";
    /** 主控转子槽 GUI 绑定前缀/ID。 */
    public static final String ROTOR_PREFIX = "ui:rft_rotor_";

    public static final String ENERGY_BAR = "ui:rft_energy_bar";
    public static final String ROW_ENERGY = "ui:rft_energy_text";
    public static final String ROW_ROTOR = "ui:rft_rotor_text";
    public static final String ROW_STATUS = "ui:rft_status_text";
    public static final String FLUID_PREFIX = "ui:rft_fluid_";
    public static final String PROGRESS_BAR = "ui:rft_progress_bar";
    public static final String ROW_PROGRESS = "ui:rft_progress_text";

    private static final int ENERGY_FILL = 0xFFC62C2C;
    private static final int ROTOR_SLOT_INDEX = 0;

    private static final ResourceLocation DEVICES_TAB =
            ResourceLocation.fromNamespaceAndPath("unbound", "devices");
    private static final ResourceLocation GUI_PANEL = rl("textures/gui/nh_panel_tall.png");
    private static final ResourceLocation SLOT_TEX =
            ResourceLocation.fromNamespaceAndPath("ldlib2", "textures/gui/slot.png");
    private static final ResourceLocation ARROW_EMPTY =
            ResourceLocation.fromNamespaceAndPath("unbound", "textures/gui/assembler_arrow_empty.png");
    private static final ResourceLocation ARROW_FULL =
            ResourceLocation.fromNamespaceAndPath("unbound", "textures/gui/assembler_arrow_full.png");

    /**
     * 设计坐标 6 层（Y=0..5）× 7 行（z=0 正面 → z=6 背面）× 6 列（x=0..5）。
     * 严格按结构设计 v5：S=涡轮支撑架（正面 5×5 大面 + 支承环承重），
     * T=涡轮方块（机身内部三级 3×3 涡轮盘 + 涡轮轴），M/F=718 机壳/框架，
     * G=防爆玻璃（背面 3×3 观察窗封口），C=主控，{@code .}=不检查。
     * 正面 5×5 用 0..9/a..o 逐格指定 PIECE 切片，预览与自动搭建直接拼出完整大面。
     */
    private static final String[] LAYERS = {
            // y=0 底座，正面中央主控
            "FMCMF.|SMMMS.|FMMMF.|FMMMF.|FMMMF.|SMMMS.|FMMMF.",
            // y=1 正面大面第 5 行（piece 20..24，左→右）+ 筒底
            "klmno.|SMMMS.|FMMMF.|FMMMF.|FMMMF.|SMMMS.|FMMMF.",
            // y=2 正面大面第 4 行（piece 15..19）+ 下腔/一级盘 + 背面防爆玻璃
            "fghij.|S...S.|STTTSF|STTTSM|STTTSF|S...S.|MGGGM.",
            // y=3 正面大面第 3 行（piece 10..14）+ 涡轮轴/二级盘 + 背面防爆玻璃
            "abcde.|M.T.M.|MTTTMM|MTTTMM|MTTTMM|S.T.S.|MGGGM.",
            // y=4 正面大面第 2 行（piece 5..9）+ 上腔/三级盘 + 背面防爆玻璃
            "56789.|S...S.|STTTSF|STTTSM|STTTSF|S...S.|MGGGM.",
            // y=5 正面大面第 1 行（piece 0..4）+ 筒顶
            "01234.|SMMMS.|FMMMF.|FMMMF.|FMMMF.|SMMMS.|FMMMF.",
    };

    /** 正面 5×5 切片字符表：索引 = PIECE 0..24（row*5 + col）。 */
    private static final String PIECE_CHARS = "0123456789abcdefghijklmno";

    private RocketFuelTurbineGeneratorMachine() {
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
        // 配方页：2 流体输入（燃料 + 氧化剂）+ 能量输出（MBD 自动显示）
        event.register(new MBDRecipeType(RECIPE_TYPE_ID)
                .setUiTemplate(MBDRecipeUi.page(new MBDRecipeUi.Spec(0, 0, 2, 0, 0, 0))));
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
                .uiTemplate(buildUI())
                .build();
        settings.addTraitDefinition(rotorTrait());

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
                                Component.translatable("tooltip.new_horizoncore.rocket_fuel_turbine_generator.line1"),
                                Component.translatable("tooltip.new_horizoncore.rocket_fuel_turbine_generator.line2"),
                                Component.translatable("tooltip.new_horizoncore.rocket_fuel_turbine_generator.line3"),
                                Component.translatable("tooltip.new_horizoncore.rocket_fuel_turbine_generator.line4")))
                        .build())
                .machineSettings(() -> settings)
                .recipeLogicSettings(recipeLogic);
        MultiblockMachineDefinition def = builder.build();

        def.blockPatternFactory(RocketFuelTurbineGeneratorMachine::buildPattern);
        def.shapeInfoFactory(RocketFuelTurbineGeneratorMachine::buildShapeInfos);
        return def;
    }

    /** 主控内部转子槽：仅 GUI 可放/取，不参与配方、不走管道。 */
    private static ItemSlotCapabilityTraitDefinition rotorTrait() {
        ItemSlotCapabilityTraitDefinition trait = new ItemSlotCapabilityTraitDefinition();
        trait.setName(TRAIT_ROTOR);
        trait.setSlotSize(1);
        trait.setSlotLimit(1);
        trait.setDropItems(true);
        trait.setRecipeHandlerIO(IO.NONE);
        trait.setGuiIO(IO.BOTH);
        trait.getCapabilityIO().setAllIO(IO.NONE);
        return trait;
    }

    private static BlockPattern buildPattern(MBDMultiblockMachine machine) {
        Block casing = BuiltInRegistries.BLOCK.get(CASING);
        Block frame = BuiltInRegistries.BLOCK.get(FRAME);
        Block support = BuiltInRegistries.BLOCK.get(SUPPORT_FRAME);
        Block turbine = BuiltInRegistries.BLOCK.get(TURBINE_BLOCK);
        Block glass = BuiltInRegistries.BLOCK.get(rl("blast_glass"));
        Block controller = BuiltInRegistries.BLOCK.get(ID);

        Block hvEnergyOut = BuiltInRegistries.BLOCK.get(NHHvPorts.ENERGY_OUT);
        Block hvFluidIn = BuiltInRegistries.BLOCK.get(NHHvPorts.FLUID_IN);
        Block hvFluidOut = BuiltInRegistries.BLOCK.get(NHHvPorts.FLUID_OUT);

        // 电源输出口 1~4 个；流体输入口 2~4 个（燃料 + 氧化剂各至少 1 罐）；流体输出口 0~2 个
        TraceabilityPredicate eOut = Predicates.blocks(hvEnergyOut).setMaxGlobalLimited(4, 1);
        TraceabilityPredicate fIn = Predicates.blocks(hvFluidIn).setMaxGlobalLimited(4, 2);
        TraceabilityPredicate fOut = Predicates.blocks(hvFluidOut).setMaxGlobalLimited(2, 0);

        TraceabilityPredicate m = Predicates.blocks(casing).or(eOut).or(fIn).or(fOut).or(NHParallelChamber.predicate());
        TraceabilityPredicate f = Predicates.blocks(frame).or(eOut).or(fIn).or(fOut).or(NHParallelChamber.predicate());
        // 涡轮支撑架：autoBuild 时按主控朝向旋转（正面朝向与机器一致）
        TraceabilityPredicate s = Predicates.blocks(support).rotateFollowController();
        TraceabilityPredicate t = Predicates.blocks(turbine);
        TraceabilityPredicate g = Predicates.blocks(glass);

        // 整机朝向与行序保持原样（不翻转）：start(LEFT, FRONT, UP)，aisle 行序从后到前，
        // 因此 LAYERS 每层「首行=正面」需逐层反转后传入。
        FactoryBlockPattern factory = FactoryBlockPattern.start(
                RelativeDirection.LEFT, RelativeDirection.FRONT, RelativeDirection.UP);
        for (String layer : LAYERS) {
            String[] rows = layer.split("\\|");
            String[] backToFront = new String[rows.length];
            for (int i = 0; i < rows.length; i++) {
                backToFront[i] = rows[rows.length - 1 - i];
            }
            factory = factory.aisle(backToFront);
        }
        factory.where('C', Predicates.controller(Predicates.blocks(controller)))
                .where('M', m)
                .where('F', f)
                .where('S', s)
                .where('T', t)
                .where('G', g)
                .where('.', Predicates.any());
        // 正面 5×5 大面：逐格绑定 PIECE 切片，TURBINE 不参与成型校验（运行时随转子切换）
        for (int piece = 0; piece < PIECE_CHARS.length(); piece++) {
            BlockState slice = support.defaultBlockState()
                    .setValue(TurbineSupportFrameBlock.PIECE, piece);
            factory.where(PIECE_CHARS.charAt(piece),
                    Predicates.partialState(slice, TurbineSupportFrameBlock.PIECE)
                            .rotateFollowController());
        }
        return factory.build();
    }

    private static MultiblockShapeInfo[] buildShapeInfos(MultiblockMachineDefinition def) {
        BlockPattern pattern = buildPattern(null);
        int[] repetition = new int[LAYERS.length];
        java.util.Arrays.fill(repetition, 1);
        return new MultiblockShapeInfo[]{new MultiblockShapeInfo(pattern.getPreview(repetition))};
    }

    // ── GUI：176×212 面板（能量条 / 4 个输入口流体显示 / 转子槽 / 进度箭头 / 3 行状态 / 背包） ──

    private static UITemplate buildUI() {
        UIElement root = new UIElement();
        root.layout(l -> l.width(176.0F).height(212.0F));
        root.style(s -> s.backgroundTexture(SpriteTexture.of(GUI_PANEL)));

        Label title = UiBind.label("gui.new_horizoncore.rocket_fuel_turbine_generator.title", 0xFF404040, Horizontal.LEFT);
        UiBind.absolute(title, 6.0F, 3.0F, 164.0F, 10.0F);
        root.addChild(title);
        root.addChild(UiBind.rect(6.0F, 14.0F, 164.0F, 1.0F, 0xFF8B8B8B));
        root.addChild(UiBind.rect(6.0F, 15.0F, 164.0F, 1.0F, 0xFFFFFFFF));

        UiBind.verticalBar(root, ENERGY_BAR, 8.0F, 26.0F, ENERGY_FILL);

        Label inLabel = UiBind.label("jei.unbound.label.input", 0xFF2E4C6B, Horizontal.LEFT);
        UiBind.absolute(inLabel, 26.0F, 16.0F, 70.0F, 8.0F);
        root.addChild(inLabel);

        // 输入口流体显示（最多 4 个 HV 流体输入口，各 1 罐）
        float[][] fluidPos = {{26.0F, 30.0F}, {46.0F, 30.0F}, {26.0F, 52.0F}, {46.0F, 52.0F}};
        for (int i = 0; i < fluidPos.length; i++) {
            FluidSlot slot = UiBind.fluidSlot(FLUID_PREFIX + i, fluidPos[i][0], fluidPos[i][1], 18.0F, 20.0F);
            slot.amountLabel.setDisplay(false);
            root.addChild(slot);
        }

        Label rotorLabel = UiBind.label("gui.new_horizoncore.rocket_fuel_turbine_generator.rotor", 0xFF2E4C6B, Horizontal.LEFT);
        UiBind.absolute(rotorLabel, 74.0F, 16.0F, 40.0F, 8.0F);
        root.addChild(rotorLabel);
        ItemSlot rotorSlot = UiBind.itemSlot(ROTOR_PREFIX + ROTOR_SLOT_INDEX, 84.0F, 32.0F);
        root.addChild(rotorSlot);

        ProgressBar progress = arrowBar(PROGRESS_BAR);
        UiBind.absolute(progress, 108.0F, 44.0F, 20.0F, 20.0F);
        root.addChild(progress);

        Label energyText = new Label();
        energyText.setId(ROW_ENERGY);
        energyText.textStyle(s -> s.fontSize(8.0F).textColor(0xFF404040).textShadow(false)
                .textAlignHorizontal(Horizontal.LEFT));
        UiBind.absolute(energyText, 8.0F, 92.0F, 160.0F, 9.0F);
        root.addChild(energyText);

        Label rotorText = new Label();
        rotorText.setId(ROW_ROTOR);
        rotorText.textStyle(s -> s.fontSize(8.0F).textColor(0xFF404040).textShadow(false)
                .textAlignHorizontal(Horizontal.LEFT));
        UiBind.absolute(rotorText, 8.0F, 104.0F, 160.0F, 9.0F);
        root.addChild(rotorText);

        Label statusText = new Label();
        statusText.setId(ROW_STATUS);
        statusText.textStyle(s -> s.fontSize(8.0F).textColor(0xFF404040).textShadow(false)
                .textAlignHorizontal(Horizontal.LEFT));
        UiBind.absolute(statusText, 8.0F, 116.0F, 160.0F, 9.0F);
        root.addChild(statusText);

        Label inv = UiBind.label("gui.unbound.advanced_assembler.inventory", 0xFF404040, Horizontal.LEFT);
        UiBind.absolute(inv, 8.0F, 128.0F, 60.0F, 9.0F);
        root.addChild(inv);
        InventorySlots inventory = new InventorySlots();
        inventory.apply(RocketFuelTurbineGeneratorMachine::vanillaSlot);
        UiBind.absolute(inventory, 8.0F, 138.0F, 162.0F, 68.0F);
        root.addChild(inventory);

        return UITemplate.of(root);
    }

    private static ProgressBar arrowBar(String id) {
        ProgressBar bar = new ProgressBar();
        bar.setId(id);
        bar.barContainer(container -> container
                .layout(layout -> layout.paddingAll(0.0F))
                .style(style -> style.background(IGuiTexture.EMPTY)));
        bar.progressBarStyle(style -> style.fillDirection(FillDirection.LEFT_TO_RIGHT));
        bar.barBackground.style(style -> style.backgroundTexture(SpriteTexture.of(ARROW_EMPTY)));
        bar.label(label -> label.setDisplay(false));
        bar.bar(fillBar -> {
            fillBar.style(style -> style.background(IGuiTexture.EMPTY));
            fillBar.setOverflow(YogaOverflow.HIDDEN);
            fillBar.setOverflowVisible(false);
            UIElement white = new UIElement();
            white.style(style -> style.backgroundTexture(SpriteTexture.of(ARROW_FULL)));
            UiBind.absolute(white, 0.0F, 0.0F, 20.0F, 20.0F);
            fillBar.addChild(white);
        });
        return bar;
    }

    private static void vanillaSlot(ItemSlot slot) {
        slot.style(s -> s.backgroundTexture(SpriteTexture.of(SLOT_TEX)));
    }

    /** 主控转子槽当前物品（无槽/空返回 ItemStack.EMPTY）。 */
    public static net.minecraft.world.item.ItemStack rotorStack(MBDMachine machine) {
        if (machine == null) {
            return net.minecraft.world.item.ItemStack.EMPTY;
        }
        var trait = UiBind.controllerTrait(machine, ItemSlotCapabilityTrait.class, TRAIT_ROTOR);
        if (trait == null || trait.storage == null) {
            return net.minecraft.world.item.ItemStack.EMPTY;
        }
        return trait.storage.getStackInSlot(ROTOR_SLOT_INDEX);
    }

    /** 主控转子槽是否是满耐久 > 0 的合金转子。 */
    public static boolean hasWorkingRotor(MBDMachine machine) {
        var stack = rotorStack(machine);
        return !stack.isEmpty()
                && stack.getItem() instanceof Alloy718RotorItem
                && Alloy718RotorItem.remainingTicks(stack) > 0;
    }

    // ── GUI 数据绑定入口 ───────────────────────────────────────────────────

    public static void bindMachineUi(com.lowdragmc.lowdraglib2.gui.ui.UI ui, MBDMachine machine) {
        // 能量：结构内 HV 电源输出口合计
        List<ForgeEnergyCapabilityTrait> energy = UiBind.energyTraits(machine, NHHvPorts.ENERGY_OUT);
        IntSupplier stored = () -> (int) Math.min(Integer.MAX_VALUE, UiBind.sumStored(energy));
        IntSupplier capacity = () -> (int) Math.min(Integer.MAX_VALUE, UiBind.sumCapacity(energy));
        UiBind.bindBar(ui, ENERGY_BAR, stored, capacity);
        UiBind.bindHoverLines(ui, ENERGY_BAR);
        UiBind.bindTooltip(ui, ENERGY_BAR, new IntSupplier[] {stored, capacity},
                v -> List.of(Component.translatable(
                        "gui.new_horizoncore.rocket_fuel_turbine_generator.energy",
                        UiBind.fmt(v[0]), UiBind.fmt(v[1]))));
        UiBind.bindRow(ui, ROW_ENERGY, new IntSupplier[] {stored, capacity},
                v -> Component.translatable("gui.new_horizoncore.rocket_fuel_turbine_generator.energy",
                        UiBind.fmt(v[0]), UiBind.fmt(v[1])));

        // 流体：结构内 HV 流体输入口（最多显示 4 罐）
        UiBind.bindFluidSlots(ui, FLUID_PREFIX, UiBind.fluidTanks(machine, NHHvPorts.FLUID_IN));

        // 转子槽
        ItemSlotCapabilityTrait rotor = UiBind.controllerTrait(machine, ItemSlotCapabilityTrait.class, TRAIT_ROTOR);
        UiBind.bindItemSlots(ui, ROTOR_PREFIX, rotor == null ? List.of() : List.of(rotor));

        // 进度
        UiBind.bindRow(ui, ROW_PROGRESS, new IntSupplier[] {
                () -> {
                    var logic = machine.getRecipeLogic();
                    return logic == null ? 0 : Math.round(logic.getProgressPercent() * 100.0F);
                }
        }, v -> Component.translatable("gui.new_horizoncore.rocket_fuel_turbine_generator.progress", v[0]));

        // 转子耐久行
        UiBind.bindRow(ui, ROW_ROTOR, new IntSupplier[] {
                () -> Alloy718RotorItem.remainingTicks(rotorStack(machine)),
                () -> Alloy718RotorItem.MAX_DURABILITY
        }, v -> {
            if (v[0] <= 0) {
                return Component.translatable("gui.new_horizoncore.rocket_fuel_turbine_generator.no_rotor");
            }
            int pct = (int) Math.round(100.0 * v[0] / Math.max(1, v[1]));
            return Component.translatable("gui.new_horizoncore.rocket_fuel_turbine_generator.rotor_text",
                    Alloy718RotorItem.formatRemaining(v[0]), pct);
        });

        // 状态行：0 无转子 / 1 发电中 / 2 缺料 / 3 待机
        UiBind.bindRow(ui, ROW_STATUS, new IntSupplier[] {
                () -> hasWorkingRotor(machine) ? 1 : 0,
                () -> {
                    var logic = machine.getRecipeLogic();
                    if (logic == null) {
                        return 0;
                    }
                    if (logic.isWorking()) {
                        return 1;
                    }
                    return logic.isWaiting() ? 2 : 3;
                }
        }, v -> {
            if (v[0] == 0) {
                return Component.translatable("gui.new_horizoncore.rocket_fuel_turbine_generator.status.no_rotor");
            }
            if (v[1] == 1) {
                return Component.translatable("gui.new_horizoncore.rocket_fuel_turbine_generator.status.running",
                        POWER_PER_TICK);
            }
            if (v[1] == 2) {
                return Component.translatable("gui.new_horizoncore.rocket_fuel_turbine_generator.status.waiting");
            }
            return Component.translatable("gui.new_horizoncore.rocket_fuel_turbine_generator.status.idle");
        });
    }
}
