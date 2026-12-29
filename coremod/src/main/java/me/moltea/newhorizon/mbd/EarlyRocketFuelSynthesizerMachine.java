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
import com.lowdragmc.mbd2.api.recipe.MBDRecipeType;
import com.lowdragmc.mbd2.common.event.MBDRegistryEvent;
import com.lowdragmc.mbd2.common.machine.MBDMachine;
import com.lowdragmc.mbd2.common.machine.definition.MBDMachineDefinition;
import com.lowdragmc.mbd2.common.machine.definition.config.ConfigBlockProperties;
import com.lowdragmc.mbd2.common.machine.definition.config.ConfigItemProperties;
import com.lowdragmc.mbd2.common.machine.definition.config.ConfigMachineSettings;
import com.lowdragmc.mbd2.common.machine.definition.config.ConfigRecipeLogicSettings;
import com.lowdragmc.mbd2.common.machine.definition.config.MachineState;
import com.lowdragmc.mbd2.common.machine.definition.config.toggle.ToggleCreativeTab;
import com.lowdragmc.mbd2.common.trait.ToggleAutoIO;
import com.lowdragmc.mbd2.common.trait.fluid.FluidTankCapabilityTrait;
import com.lowdragmc.mbd2.common.trait.fluid.FluidTankCapabilityTraitDefinition;
import com.lowdragmc.mbd2.common.trait.forgeenergy.ForgeEnergyCapabilityTrait;
import com.lowdragmc.mbd2.common.trait.forgeenergy.ForgeEnergyCapabilityTraitDefinition;
import com.lowdragmc.mbd2.common.trait.item.ItemSlotCapabilityTrait;
import com.lowdragmc.mbd2.common.trait.item.ItemSlotCapabilityTraitDefinition;
import com.lowdragmc.mbd2.integration.mekanism.ChemicalSlot;
import com.lowdragmc.mbd2.integration.mekanism.trait.chemical.ChemicalTankCapabilityTrait;
import com.lowdragmc.mbd2.integration.mekanism.trait.chemical.ChemicalTankCapabilityTraitDefinition;
import java.util.Arrays;
import java.util.List;
import java.util.function.IntSupplier;
import me.moltea.newhorizon.NewHorizonCore;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.shapes.Shapes;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.appliedenergistics.yoga.YogaOverflow;

/**
 * 「初代火箭燃料合成机」—— MBD2 单方块机器（2026-12-25 用户定稿，COREMOD 自有实现）。
 *
 * <p><b>注册</b>：方块/物品 ID = {@code new_horizoncore:early_rocket_fuel_synthesizer}，
 * 创造页挂 {@code unbound:devices}（UNBOUND-新视野：设备）；
 * 配方类型 = {@code new_horizoncore:rocket_fuel_synthesis}。</p>
 *
 * <p><b>模板</b>：走「高级机器模板」（AdvancedCircuitMachines 高级档规格）——
 * 储电 150,000 FE、进电 5,120 FE/t，高级现代化机器外壳，五面机壳 + 正面方形窗口，
 * 工作态正面播放 6 帧动画（注入器持续吐液 + 搅拌桨旋转）。</p>
 *
 * <p><b>接口（用户 2026-12-25 定稿）</b>：物品输入×1、流体输入×3、化学品输入×2、
 * 化学品输出×1、流体输出×1、能量×1；所有输入/输出从任意面接入/抽出，
 * 输出自动弹出固定走<b>背面</b>（沿高级机器统一规则 {@link NHIoLayout#ejectBack}）。</p>
 *
 * <p><b>GUI</b>：176×212 面板（同高级电解分离器/高级化学氧化机骨架）——
 * 左侧能量条；输入区 物品×1 + 流体×3 + 化学品×2；中间进度箭头；
 * 输出区 流体×1 + 化学品×1；电量行 / 进度行；底部原版背包。
 * JEI 配方页槽位数同样按 {@code Spec(1, 0, 3, 1, 2, 1)} 配置。</p>
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class EarlyRocketFuelSynthesizerMachine {

    /** 方块 / 物品 ID。 */
    public static final ResourceLocation ID = rl("early_rocket_fuel_synthesizer");
    /** 配方类型 {@code new_horizoncore:rocket_fuel_synthesis}。 */
    public static final ResourceLocation RECIPE_TYPE_ID = rl("rocket_fuel_synthesis");

    private static final ResourceLocation MODEL_IDLE = rl("block/early_rocket_fuel_synthesizer");
    private static final ResourceLocation MODEL_WORKING = rl("block/early_rocket_fuel_synthesizer_working");
    private static final ResourceLocation DEVICES_TAB =
            ResourceLocation.fromNamespaceAndPath("unbound", "devices");
    private static final ResourceLocation GUI_PANEL = rl("textures/gui/nh_panel_tall.png");
    private static final ResourceLocation SLOT_TEX =
            ResourceLocation.fromNamespaceAndPath("ldlib2", "textures/gui/slot.png");
    private static final ResourceLocation ARROW_EMPTY =
            ResourceLocation.fromNamespaceAndPath("unbound", "textures/gui/assembler_arrow_empty.png");
    private static final ResourceLocation ARROW_FULL =
            ResourceLocation.fromNamespaceAndPath("unbound", "textures/gui/assembler_arrow_full.png");

    /** 高级机器统一储电 / 接收规格。 */
    private static final int FE_CAPACITY = 150_000;
    private static final int FE_RECEIVE = 5_120;
    /** 流体 / 化学品单罐容量（一桶流体 1000mB，留足预灌与缓冲余量）。 */
    private static final int FLUID_TANK_CAPACITY = 32_000;
    private static final long CHEM_TANK_CAPACITY = 32_000L;

    public static final String TRAIT_ITEM_IN = "rf_item_input";
    public static final String TRAIT_FLUID_IN = "rf_fluid_input";
    public static final String TRAIT_FLUID_OUT = "rf_fluid_output";
    public static final String TRAIT_CHEM_IN = "rf_chemical_input";
    public static final String TRAIT_CHEM_OUT = "rf_chemical_output";
    public static final String TRAIT_ENERGY = "rf_energy";

    /** GUI 绑定 id（避开 MBD2 按 trait 名抢绑的规则）。 */
    public static final String ENERGY_BAR = "ui:rf_energy_bar";
    public static final String PROGRESS_BAR = "ui:rf_progress_bar";
    public static final String ROW_ENERGY = "ui:rf_energy_text";
    public static final String ROW_PROGRESS = "ui:rf_progress_text";
    public static final String ITEM_IN_PREFIX = "ui:rf_item_in_";
    public static final String FLUID_IN_PREFIX = "ui:rf_fluid_in_";
    public static final String FLUID_OUT_PREFIX = "ui:rf_fluid_out_";
    public static final String CHEM_IN_PREFIX = "ui:rf_chem_in_";
    public static final String CHEM_OUT_PREFIX = "ui:rf_chem_out_";

    private static final int ENERGY_FILL = 0xFFC62C2C;

    private EarlyRocketFuelSynthesizerMachine() {
    }

    private static ResourceLocation rl(String path) {
        return ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, path);
    }

    @SubscribeEvent
    public static void onMachineRegistry(MBDRegistryEvent.Machine event) {
        event.register(buildDefinition());
    }

    @SubscribeEvent
    public static void onRecipeTypeRegistry(MBDRegistryEvent.MBDRecipeType event) {
        // JEI 配方页：物品进 1 / 流体进 3 / 流体出 1 / 化学品进 2 / 化学品出 1（无物品出）
        event.register(new MBDRecipeType(RECIPE_TYPE_ID)
                .setUiTemplate(MBDRecipeUi.page(new MBDRecipeUi.Spec(1, 0, 3, 1, 2, 1))));
    }

    private static MBDMachineDefinition buildDefinition() {
        MachineState root = MachineState.baseBuilder()
                .modelRenderer(MODEL_IDLE)
                .shape(Shapes.block())
                .lightLevel(0)
                .child("working", working -> working.modelRenderer(MODEL_WORKING).lightLevel(2))
                .build();

        // ── 接口 trait（2026-12-25 定稿数量）──────────────────────────────
        // 输入：物品×1、流体×3（3 罐）、化学品×2（2 罐）——六面任意角度可接入；
        // 输出：流体×1、化学品×1——任意角度可抽 + 自动弹出固定走背面。
        ItemSlotCapabilityTraitDefinition itemIn = new ItemSlotCapabilityTraitDefinition();
        itemIn.setName(TRAIT_ITEM_IN);
        itemIn.setSlotSize(1);
        itemIn.setDropItems(true);
        itemIn.setRecipeHandlerIO(IO.IN);
        itemIn.setGuiIO(IO.BOTH);
        itemIn.getCapabilityIO().setAllIO(IO.IN);

        FluidTankCapabilityTraitDefinition fluidIn = new FluidTankCapabilityTraitDefinition();
        fluidIn.setName(TRAIT_FLUID_IN);
        fluidIn.setTankSize(3);
        fluidIn.setCapacity(FLUID_TANK_CAPACITY);
        fluidIn.setRecipeHandlerIO(IO.IN);
        fluidIn.setGuiIO(IO.BOTH);
        fluidIn.getCapabilityIO().setAllIO(IO.IN);

        FluidTankCapabilityTraitDefinition fluidOut = new FluidTankCapabilityTraitDefinition();
        fluidOut.setName(TRAIT_FLUID_OUT);
        fluidOut.setTankSize(1);
        fluidOut.setCapacity(FLUID_TANK_CAPACITY);
        fluidOut.setRecipeHandlerIO(IO.OUT);
        fluidOut.setGuiIO(IO.OUT);
        fluidOut.getCapabilityIO().setAllIO(IO.OUT);
        ToggleAutoIO fluidAuto = fluidOut.getAutoIO();
        fluidAuto.setInterval(1);
        NHIoLayout.ejectBack(fluidAuto);

        ChemicalTankCapabilityTraitDefinition chemIn = new ChemicalTankCapabilityTraitDefinition();
        chemIn.setName(TRAIT_CHEM_IN);
        chemIn.setTankSize(2);
        chemIn.setCapacity(CHEM_TANK_CAPACITY);
        chemIn.setRecipeHandlerIO(IO.IN);
        chemIn.setGuiIO(IO.BOTH);
        chemIn.getCapabilityIO().setAllIO(IO.IN);

        ChemicalTankCapabilityTraitDefinition chemOut = new ChemicalTankCapabilityTraitDefinition();
        chemOut.setName(TRAIT_CHEM_OUT);
        chemOut.setTankSize(1);
        chemOut.setCapacity(CHEM_TANK_CAPACITY);
        chemOut.setRecipeHandlerIO(IO.OUT);
        chemOut.setGuiIO(IO.OUT);
        chemOut.getCapabilityIO().setAllIO(IO.OUT);
        ToggleAutoIO chemAuto = chemOut.getAutoIO();
        chemAuto.setInterval(1);
        NHIoLayout.ejectBack(chemAuto);

        ForgeEnergyCapabilityTraitDefinition energy = new ForgeEnergyCapabilityTraitDefinition();
        energy.setName(TRAIT_ENERGY);
        energy.setCapacity(FE_CAPACITY);
        energy.setMaxReceive(FE_RECEIVE);
        energy.setMaxExtract(0);
        energy.setRecipeHandlerIO(IO.IN);
        energy.getCapabilityIO().setAllIO(IO.IN);

        ConfigMachineSettings settings = ConfigMachineSettings.builder()
                .machineLevel(0)
                .hasUI(true)
                .uiTemplate(buildUI())
                .build();
        settings.addTraitDefinition(itemIn);
        settings.addTraitDefinition(fluidIn);
        settings.addTraitDefinition(fluidOut);
        settings.addTraitDefinition(chemIn);
        settings.addTraitDefinition(chemOut);
        settings.addTraitDefinition(energy);

        ConfigRecipeLogicSettings logic = ConfigRecipeLogicSettings.builder()
                .recipeType(RECIPE_TYPE_ID)
                .threads(1)
                .consumeInputsAfterWorking(false)
                .enable(true)
                .build();

        return MBDMachineDefinition.builder()
                .id(ID)
                .rootState(root)
                .blockProperties(ConfigBlockProperties.builder()
                        // 铁律：只允许水平朝向（UP 会让 MBD2 相对朝向崩）
                        .rotationState(RotationState.NON_Y_AXIS)
                        .destroyTime(5.0F)
                        .explosionResistance(10.0F)
                        .build())
                .itemProperties(ConfigItemProperties.builder()
                        .useBlockLight(true)
                        .isGui3d(true)
                        .creativeTab(new ToggleCreativeTab(DEVICES_TAB))
                        .itemTooltips(List.of(
                                Component.translatable("tooltip.new_horizoncore.early_rocket_fuel_synthesizer.line1"),
                                Component.translatable("tooltip.new_horizoncore.early_rocket_fuel_synthesizer.line2"),
                                Component.translatable("tooltip.new_horizoncore.early_rocket_fuel_synthesizer.line3"),
                                Component.translatable("tooltip.new_horizoncore.early_rocket_fuel_synthesizer.line4")))
                        .build())
                .machineSettings(() -> settings)
                .recipeLogicSettings(logic)
                .build();
    }

    /** 176×212 面板：能量条 + 物品进1 / 流体进3 / 化学品进2 → 箭头 → 流体出1 / 化学品出1。 */
    private static UITemplate buildUI() {
        UIElement root = new UIElement();
        root.layout(l -> l.width(176.0F).height(212.0F));
        root.style(s -> s.backgroundTexture(SpriteTexture.of(GUI_PANEL)));

        Label title = UiBind.label("gui.new_horizoncore.early_rocket_fuel_synthesizer.title", 0xFF404040, Horizontal.LEFT);
        UiBind.absolute(title, 6.0F, 3.0F, 160.0F, 10.0F);
        root.addChild(title);
        root.addChild(UiBind.rect(6.0F, 14.0F, 164.0F, 1.0F, 0xFF8B8B8B));
        root.addChild(UiBind.rect(6.0F, 15.0F, 164.0F, 1.0F, 0xFFFFFFFF));

        // 能量条（左侧竖条，自带凹槽；悬停白边与电量文字由绑定端挂）
        UiBind.verticalBar(root, ENERGY_BAR, 8.0F, 20.0F, ENERGY_FILL);

        // ── 输入区（左）：物品×1（y=26）、流体×3（y=48）、化学品×2（y=70）──
        Label inLabel = UiBind.label("jei.unbound.label.input", 0xFF2E4C6B, Horizontal.LEFT);
        UiBind.absolute(inLabel, 26.0F, 16.0F, 50.0F, 8.0F);
        root.addChild(inLabel);
        root.addChild(UiBind.itemSlot(ITEM_IN_PREFIX + "0", 26.0F, 26.0F));
        for (int i = 0; i < 3; i++) {
            FluidSlot fluid = UiBind.fluidSlot(FLUID_IN_PREFIX + i, 26.0F + i * 20.0F, 48.0F, 18.0F, 18.0F);
            fluid.amountLabel.setDisplay(false);
            root.addChild(fluid);
        }
        for (int i = 0; i < 2; i++) {
            ChemicalSlot chem = UiBind.chemSlot(CHEM_IN_PREFIX + i, 26.0F + i * 20.0F, 70.0F);
            chem.amountLabel.setDisplay(false);
            root.addChild(chem);
        }

        // 进度箭头（输入/输出之间）
        ProgressBar progress = arrowBar(PROGRESS_BAR);
        UiBind.absolute(progress, 92.0F, 46.0F, 20.0F, 20.0F);
        root.addChild(progress);

        // ── 输出区（右）：流体×1（y=26）、化学品×1（y=48）──
        Label outLabel = UiBind.label("jei.unbound.label.output", 0xFF6B3A1E, Horizontal.LEFT);
        UiBind.absolute(outLabel, 118.0F, 16.0F, 50.0F, 8.0F);
        root.addChild(outLabel);
        FluidSlot fluidOut = UiBind.fluidSlot(FLUID_OUT_PREFIX + "0", 124.0F, 26.0F, 18.0F, 18.0F);
        fluidOut.amountLabel.setDisplay(false);
        root.addChild(fluidOut);
        ChemicalSlot chemOut = UiBind.chemSlot(CHEM_OUT_PREFIX + "0", 124.0F, 48.0F);
        chemOut.amountLabel.setDisplay(false);
        root.addChild(chemOut);

        // 电量行 / 进度行（与高级机同位置，避免压到槽位）
        Label energyText = new Label();
        energyText.setId(ROW_ENERGY);
        energyText.textStyle(s -> s.fontSize(8.0F).textColor(0xFF404040).textShadow(false)
                .textAlignHorizontal(Horizontal.LEFT));
        UiBind.absolute(energyText, 8.0F, 92.0F, 160.0F, 9.0F);
        root.addChild(energyText);

        Label progressText = new Label();
        progressText.setId(ROW_PROGRESS);
        progressText.textStyle(s -> s.fontSize(8.0F).textColor(0xFF404040)
                .textShadow(false).textAlignHorizontal(Horizontal.LEFT));
        UiBind.absolute(progressText, 8.0F, 104.0F, 160.0F, 9.0F);
        root.addChild(progressText);

        // 原版背包 3 行 + 快捷栏
        Label inv = UiBind.label("gui.unbound.advanced_assembler.inventory", 0xFF404040, Horizontal.LEFT);
        UiBind.absolute(inv, 8.0F, 120.0F, 60.0F, 9.0F);
        root.addChild(inv);
        InventorySlots inventory = new InventorySlots();
        inventory.apply(EarlyRocketFuelSynthesizerMachine::vanillaSlot);
        UiBind.absolute(inventory, 8.0F, 130.0F, 162.0F, 76.0F);
        root.addChild(inventory);

        return UITemplate.of(root);
    }

    /** GUI 进度箭头：灰底 + 固定白箭头由 scissor 揭开，不被压扁。 */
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

    // ── GUI 数据绑定入口（由 NHUiBinding 调用）────────────────────────────

    /** 绑定电量条（含悬停白框与电量文字）、各输入/输出槽与进度文字。 */
    public static void bindMachineUi(com.lowdragmc.lowdraglib2.gui.ui.UI ui, MBDMachine machine) {
        ForgeEnergyCapabilityTrait energy = UiBind.controllerTrait(
                machine, ForgeEnergyCapabilityTrait.class, TRAIT_ENERGY);
        IntSupplier stored = () -> energy == null ? 0 : energy.storage.getEnergyStored();
        IntSupplier capacity = () -> energy == null ? 0 : energy.storage.getMaxEnergyStored();
        UiBind.bindBar(ui, ENERGY_BAR, stored, capacity);
        UiBind.bindHoverLines(ui, ENERGY_BAR);
        UiBind.bindTooltip(ui, ENERGY_BAR, new IntSupplier[] {stored, capacity},
                v -> List.of(Component.translatable(
                        "gui.new_horizoncore.early_rocket_fuel_synthesizer.energy",
                        UiBind.fmt(v[0]), UiBind.fmt(v[1]))));
        UiBind.bindRow(ui, ROW_ENERGY, new IntSupplier[] {stored, capacity},
                v -> Component.translatable("gui.new_horizoncore.early_rocket_fuel_synthesizer.energy",
                        UiBind.fmt(v[0]), UiBind.fmt(v[1])));

        ItemSlotCapabilityTrait itemIn = UiBind.controllerTrait(
                machine, ItemSlotCapabilityTrait.class, TRAIT_ITEM_IN);
        UiBind.bindItemSlots(ui, ITEM_IN_PREFIX,
                itemIn == null ? List.of() : List.of(itemIn));

        FluidTankCapabilityTrait fluidIn = UiBind.controllerTrait(
                machine, FluidTankCapabilityTrait.class, TRAIT_FLUID_IN);
        UiBind.bindFluidSlots(ui, FLUID_IN_PREFIX,
                fluidIn == null ? List.of() : Arrays.asList(fluidIn.storages));

        FluidTankCapabilityTrait fluidOut = UiBind.controllerTrait(
                machine, FluidTankCapabilityTrait.class, TRAIT_FLUID_OUT);
        UiBind.bindFluidSlots(ui, FLUID_OUT_PREFIX,
                fluidOut == null ? List.of() : Arrays.asList(fluidOut.storages), true);

        ChemicalTankCapabilityTrait chemIn = UiBind.controllerTrait(
                machine, ChemicalTankCapabilityTrait.class, TRAIT_CHEM_IN);
        UiBind.bindChemSlots(ui, CHEM_IN_PREFIX,
                chemIn == null ? List.of() : List.of(chemIn));

        ChemicalTankCapabilityTrait chemOut = UiBind.controllerTrait(
                machine, ChemicalTankCapabilityTrait.class, TRAIT_CHEM_OUT);
        UiBind.bindChemSlots(ui, CHEM_OUT_PREFIX,
                chemOut == null ? List.of() : List.of(chemOut));

        UiBind.bindRow(ui, ROW_PROGRESS, new IntSupplier[] {
                () -> {
                    var logic = machine.getRecipeLogic();
                    return logic == null ? 0 : Math.round(logic.getProgressPercent() * 100.0F);
                }
        }, v -> Component.translatable("gui.new_horizoncore.early_rocket_fuel_synthesizer.progress", v[0]));
    }
}
