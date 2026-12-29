package me.moltea.newhorizon.mbd;

import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.SpriteTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.UITemplate;
import com.lowdragmc.lowdraglib2.gui.ui.data.FillDirection;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ItemSlot;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ProgressBar;
import com.lowdragmc.lowdraglib2.gui.ui.elements.inventory.InventorySlots;
import com.lowdragmc.mbd2.api.block.RotationState;
import com.lowdragmc.mbd2.api.capability.recipe.IO;
import com.lowdragmc.mbd2.api.machine.IMachine;
import com.lowdragmc.mbd2.common.event.MBDRegistryEvent;
import com.lowdragmc.mbd2.common.machine.MBDMachine;
import com.lowdragmc.mbd2.common.machine.definition.MBDMachineDefinition;
import com.lowdragmc.mbd2.common.machine.definition.config.ConfigBlockProperties;
import com.lowdragmc.mbd2.common.machine.definition.config.ConfigItemProperties;
import com.lowdragmc.mbd2.common.machine.definition.config.ConfigMachineSettings;
import com.lowdragmc.mbd2.common.machine.definition.config.MachineState;
import com.lowdragmc.mbd2.common.machine.definition.config.toggle.ToggleCreativeTab;
import com.lowdragmc.mbd2.common.trait.ToggleAutoIO;
import com.lowdragmc.mbd2.common.trait.forgeenergy.ForgeEnergyCapabilityTrait;
import com.lowdragmc.mbd2.common.trait.forgeenergy.ForgeEnergyCapabilityTraitDefinition;
import com.lowdragmc.mbd2.common.trait.item.ItemSlotCapabilityTrait;
import com.lowdragmc.mbd2.common.trait.item.ItemSlotCapabilityTraitDefinition;
import com.lowdragmc.mbd2.common.trait.fluid.FluidTankCapabilityTraitDefinition;
import com.lowdragmc.mbd2.integration.mekanism.trait.chemical.ChemicalTankCapabilityTraitDefinition;
import java.util.List;
import me.moltea.newhorizon.NewHorizonCore;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.shapes.Shapes;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.appliedenergistics.yoga.YogaPositionType;

/**
 * 「电力冷冻柜」—— HV 单方块 MBD2 机器（2026-12-28 用户定稿）。
 *
 * <p><b>定位</b>：生物活体（菌种管 / 种子管 / 纯菌种 / 工程菌 / 低温酶 / 冻干品）的保温存储柜。
 * 冰冻柜材质，内部 <b>32 格</b>物品存储，六面可接、可直接当普通箱子被 AE2 存储总线接入，
 * AE2 自动合成也可从中抽取材料（物品不改 NBT/组件，见 {@link BioVitalityService}）。
 *
 * <p><b>HV 标准</b>（与精英高端单方块一致）：储电 600,000 FE / 最大进电 20,480 FE·t⁻¹；
 * 保温功耗 1408 FE·t⁻¹（HV 平均功率）。通电且扣电成功 = 保温状态，柜内活体计时清零并停止；
 * 断电时柜内活体从 0 秒重新开始计时，超时由 {@link BioVitalityService} 替换为专用废料。
 *
 * <p><b>IO</b>：物品 32 格双向（不主动外推，避免把保温物品推出柜外）；
 * 流体 2 进 / 2 出（各 16B）；化学品 2 进 / 2 出（各 2400mB）；
 * 所有输出 trait 的自动外推方向固定走背面（{@code NHIoLayout.ejectBack}）。
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class ElectricFreezerMachine {

    public static final ResourceLocation ID = rl("electric_freezer");

    private static final ResourceLocation MODEL_IDLE = rl("block/electric_freezer");
    private static final ResourceLocation MODEL_CHILLED = rl("block/electric_freezer_chilled");
    private static final ResourceLocation DEVICES_TAB =
            ResourceLocation.fromNamespaceAndPath("unbound", "devices");
    private static final ResourceLocation GUI_PANEL_TALL = rl("textures/gui/nh_panel_tall.png");
    private static final ResourceLocation SLOT_TEX =
            ResourceLocation.fromNamespaceAndPath("ldlib2", "textures/gui/slot.png");

    /** 状态码（GUI 行与 Jade 悬停共用）。 */
    public static final int ST_CHILLED = 0;
    public static final int ST_NO_POWER = 1;
    public static final int ST_CHILLED_EMPTY = 2;

    /** HV 单方块标准。 */
    public static final int FE_CAPACITY = 600_000;
    public static final int FE_RECEIVE = 20_480;
    /** 保温功耗 = HV 平均功率 1408 FE/t。 */
    public static final int FE_KEEP_COLD = 1408;

    public static final int STORAGE_SLOTS = 32;
    public static final int TANK_CAPACITY = 16_000;    // 16B
    public static final int CHEM_CAPACITY = 2_400;     // 2.4B

    public static final String TRAIT_ENERGY = "freezer_energy";
    public static final String TRAIT_STORAGE = "freezer_storage";
    public static final String TRAIT_ITEM_IN = "freezer_item_in";
    public static final String TRAIT_ITEM_OUT = "freezer_item_out";
    public static final String TRAIT_FLUID_IN = "freezer_fluid_in";
    public static final String TRAIT_FLUID_OUT = "freezer_fluid_out";
    public static final String TRAIT_CHEM_IN = "freezer_chem_in";
    public static final String TRAIT_CHEM_OUT = "freezer_chem_out";

    private ElectricFreezerMachine() {
    }

    private static ResourceLocation rl(String path) {
        return ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, path);
    }

    @SubscribeEvent
    public static void onMachineRegistry(MBDRegistryEvent.Machine event) {
        event.register(buildDefinition());
    }

    private static MBDMachineDefinition buildDefinition() {
        MachineState root = MachineState.baseBuilder()
                .modelRenderer(MODEL_IDLE)
                .shape(Shapes.block())
                .lightLevel(0)
                .child("chilled", c -> c.modelRenderer(MODEL_CHILLED).lightLevel(3))
                .build();

        // 32 格双向存储：供玩家手动放取、管道双向、AE2 存储总线当箱子读写与自动合成抽取
        ItemSlotCapabilityTraitDefinition storage = new ItemSlotCapabilityTraitDefinition();
        storage.setName(TRAIT_STORAGE);
        storage.setSlotSize(STORAGE_SLOTS);
        storage.setRecipeHandlerIO(IO.BOTH);
        storage.setGuiIO(IO.BOTH);
        storage.getCapabilityIO().setAllIO(IO.BOTH);

        // 其余 6 个标准 IO trait（物品/流体/化学品各进出），与 HV 同档机器口径一致
        ItemSlotCapabilityTraitDefinition itemIn = itemTrait(TRAIT_ITEM_IN, 4, IO.IN);
        ItemSlotCapabilityTraitDefinition itemOut = itemTrait(TRAIT_ITEM_OUT, 4, IO.OUT);
        FluidTankCapabilityTraitDefinition fluidIn = fluidTrait(TRAIT_FLUID_IN, IO.IN);
        FluidTankCapabilityTraitDefinition fluidOut = fluidTrait(TRAIT_FLUID_OUT, IO.OUT);
        ChemicalTankCapabilityTraitDefinition chemIn = chemTrait(TRAIT_CHEM_IN, IO.IN);
        ChemicalTankCapabilityTraitDefinition chemOut = chemTrait(TRAIT_CHEM_OUT, IO.OUT);

        ForgeEnergyCapabilityTraitDefinition energy = new FreezerEnergyDefinition();

        ConfigMachineSettings settings = ConfigMachineSettings.builder()
                .machineLevel(0)
                .hasUI(true)
                .uiTemplate(buildUI())
                .build();
        settings.addTraitDefinition(storage);
        settings.addTraitDefinition(itemIn);
        settings.addTraitDefinition(itemOut);
        settings.addTraitDefinition(fluidIn);
        settings.addTraitDefinition(fluidOut);
        settings.addTraitDefinition(chemIn);
        settings.addTraitDefinition(chemOut);
        settings.addTraitDefinition(energy);

        return MBDMachineDefinition.builder()
                .id(ID)
                .rootState(root)
                .blockProperties(ConfigBlockProperties.builder()
                        .rotationState(RotationState.NON_Y_AXIS)
                        .build())
                .itemProperties(ConfigItemProperties.builder()
                        .creativeTab(new ToggleCreativeTab(DEVICES_TAB))
                        .itemTooltips(List.of(
                                Component.literal("§7HV 单方块：冰冻柜材质，32 格保温存储，可作箱子接入 AE2"),
                                Component.literal("§8通电 1408 FE/t 即保温：柜内活体计时清零并停止"),
                                Component.literal("§8取出或断电重新计时：普通 5 分钟 / 冻干 30 分钟，超时变废料"),
                                Component.literal("§8物品/流体/化学品各进出，输出面固定背面；600,000 FE / 20,480 FE·t⁻¹")))
                        .build())
                .machineSettings(() -> settings)
                .build();
    }

    private static ItemSlotCapabilityTraitDefinition itemTrait(String name, int size, IO io) {
        ItemSlotCapabilityTraitDefinition trait = new ItemSlotCapabilityTraitDefinition();
        trait.setName(name);
        trait.setSlotSize(size);
        trait.setRecipeHandlerIO(io);
        trait.setGuiIO(io == IO.IN ? IO.BOTH : io);
        trait.getCapabilityIO().setAllIO(io);
        if (io == IO.OUT) {
            ToggleAutoIO autoIO = trait.getAutoIO();
            autoIO.setInterval(1);
            NHIoLayout.ejectBack(autoIO);
        }
        return trait;
    }

    private static FluidTankCapabilityTraitDefinition fluidTrait(String name, IO io) {
        FluidTankCapabilityTraitDefinition trait = new FluidTankCapabilityTraitDefinition();
        trait.setName(name);
        trait.setTankSize(1);
        trait.setCapacity(TANK_CAPACITY);
        trait.setRecipeHandlerIO(io);
        trait.setGuiIO(io == IO.IN ? IO.BOTH : io);
        trait.getCapabilityIO().setAllIO(io);
        if (io == IO.OUT) {
            ToggleAutoIO autoIO = trait.getAutoIO();
            autoIO.setInterval(1);
            NHIoLayout.ejectBack(autoIO);
        }
        return trait;
    }

    private static ChemicalTankCapabilityTraitDefinition chemTrait(String name, IO io) {
        ChemicalTankCapabilityTraitDefinition trait = new ChemicalTankCapabilityTraitDefinition();
        trait.setName(name);
        trait.setTankSize(1);
        trait.setCapacity(CHEM_CAPACITY);
        trait.setRecipeHandlerIO(io);
        trait.setGuiIO(io == IO.IN ? IO.BOTH : io);
        trait.getCapabilityIO().setAllIO(io);
        if (io == IO.OUT) {
            ToggleAutoIO autoIO = trait.getAutoIO();
            autoIO.setInterval(1);
            NHIoLayout.ejectBack(autoIO);
        }
        return trait;
    }

    // ---------------- 保温能量 trait ----------------

    private static final class FreezerEnergyDefinition extends ForgeEnergyCapabilityTraitDefinition {
        FreezerEnergyDefinition() {
            setName(TRAIT_ENERGY);
            setCapacity(FE_CAPACITY);
            setMaxReceive(FE_RECEIVE);
            setMaxExtract(0);
            setRecipeHandlerIO(IO.IN);
            setGuiIO(IO.IN);
            getCapabilityIO().setAllIO(IO.IN);
        }

        @Override
        public ForgeEnergyCapabilityTrait createTrait(MBDMachine machine) {
            return new FreezerEnergyTrait(machine, this);
        }
    }

    private static final class FreezerEnergyTrait extends ForgeEnergyCapabilityTrait {
        /** 当前是否处于保温状态（通电并成功扣电）。 */
        private boolean chilled = false;
        private int status = ST_NO_POWER;

        FreezerEnergyTrait(MBDMachine machine, ForgeEnergyCapabilityTraitDefinition definition) {
            super(machine, definition);
        }

        boolean isChilled() {
            return chilled;
        }

        int status() {
            return status;
        }

        @Override
        public void serverTick() {
            super.serverTick();
            final MBDMachine machine = getMachine();
            if (machine == null || storage == null) {
                return;
            }
            ItemSlotCapabilityTrait inv = machine.getTraitByName(
                    ItemSlotCapabilityTrait.class, TRAIT_STORAGE);
            boolean hasProtected = false;
            if (inv != null) {
                for (int i = 0; i < inv.storage.getSlots(); i++) {
                    if (BioVitalityService.isProtected(inv.storage.getStackInSlot(i))) {
                        hasProtected = true;
                        break;
                    }
                }
            }
            boolean powered = storage.getEnergyStored() >= FE_KEEP_COLD
                    && storage.extractEnergy(FE_KEEP_COLD, true) >= FE_KEEP_COLD;
            if (powered) {
                storage.extractEnergy(FE_KEEP_COLD, false);
                chilled = true;
                status = hasProtected ? ST_CHILLED : ST_CHILLED_EMPTY;
                if (!"chilled".equals(machine.getMachineStateName())) {
                    machine.setMachineState("chilled");
                }
            } else {
                chilled = false;
                status = ST_NO_POWER;
                // 断电即视同「从冰柜取出」：BioVitalityService 以断电态首次见到该位置，从 0 秒重计
                if ("chilled".equals(machine.getMachineStateName())) {
                    machine.setMachineState("base");
                }
            }
        }
    }

    /** 供 BioVitalityService 判断通电保温中（唯一免计位置）。 */
    public static boolean isChilledFreezer(BlockEntity be) {
        MBDMachine machine = machineOf(be);
        if (machine == null) {
            return false;
        }
        ForgeEnergyCapabilityTrait energy =
                machine.getTraitByName(ForgeEnergyCapabilityTrait.class, TRAIT_ENERGY);
        return energy instanceof FreezerEnergyTrait t && t.isChilled();
    }

    /** 供 BioVitalityService 判断该方块实体是否为「断电中的电力冷冻柜」。 */
    public static boolean isUnpoweredFreezer(BlockEntity be) {
        MBDMachine machine = machineOf(be);
        if (machine == null) {
            return false;
        }
        ForgeEnergyCapabilityTrait energy =
                machine.getTraitByName(ForgeEnergyCapabilityTrait.class, TRAIT_ENERGY);
        return energy instanceof FreezerEnergyTrait t && !t.isChilled();
    }

    /** 供 BioVitalityService 取断电冷冻柜的机器实例。 */
    public static MBDMachine machineOf(BlockEntity be) {
        if (be == null) {
            return null;
        }
        IMachine machine = IMachine.ofMachine(be).orElse(null);
        return machine instanceof MBDMachine mbd && ID.equals(mbd.getDefinition().id()) ? mbd : null;
    }

    public static int status(MBDMachine machine) {
        if (machine == null) {
            return ST_NO_POWER;
        }
        ForgeEnergyCapabilityTrait energy =
                machine.getTraitByName(ForgeEnergyCapabilityTrait.class, TRAIT_ENERGY);
        return energy instanceof FreezerEnergyTrait t ? t.status() : ST_NO_POWER;
    }

    public static Component statusText(int status) {
        String key = switch (status) {
            case ST_CHILLED -> "gui.new_horizoncore.electric_freezer.state.chilled";
            case ST_CHILLED_EMPTY -> "gui.new_horizoncore.electric_freezer.state.chilled_empty";
            default -> "gui.new_horizoncore.electric_freezer.state.no_power";
        };
        return Component.translatable(key);
    }

    /** 状态说明行（第二行，短文案，避免超出 176 宽面板）。 */
    public static Component statusDetailText(int status) {
        String key = switch (status) {
            case ST_CHILLED -> "gui.new_horizoncore.electric_freezer.detail.chilled";
            case ST_CHILLED_EMPTY -> "gui.new_horizoncore.electric_freezer.detail.chilled_empty";
            default -> "gui.new_horizoncore.electric_freezer.detail.no_power";
        };
        return Component.translatable(key);
    }

    // ---------------- GUI：176×212，能量条 + 32 格（8×4）+ 状态行 + 背包 ----------------

    private static UITemplate buildUI() {
        UIElement root = new UIElement();
        root.layout(l -> l.width(176.0F).height(212.0F));
        root.style(s -> s.backgroundTexture(SpriteTexture.of(GUI_PANEL_TALL)));

        Label title = new Label();
        title.setValue(Component.translatable("block.new_horizoncore.electric_freezer"));
        title.textStyle(s -> s.fontSize(8.0F).textColor(0xFF404040).textShadow(false));
        abs(title, 6.0F, 3.0F, 150.0F, 10.0F);
        root.addChild(title);

        // 能量条
        root.addChild(rect(8.0F, 20.0F, 10.0F, 54.0F, 0xFF0D0D11));
        root.addChild(rect(9.0F, 21.0F, 8.0F, 52.0F, 0xFF2F2A34));
        ProgressBar energy = new ProgressBar();
        energy.setId("ui:" + TRAIT_ENERGY);
        energy.progressBarStyle(s -> s.fillDirection(FillDirection.DOWN_TO_UP));
        energy.barContainer(c -> c.layout(l -> l.paddingAll(2.0F))
                .style(s -> s.background(IGuiTexture.EMPTY)));
        energy.barBackground.style(s -> s.backgroundTexture(new ColorRectTexture(0xFF2F2A34)));
        energy.bar.style(s -> s.backgroundTexture(new ColorRectTexture(0xFF4BA8DC)));
        energy.label(l -> l.setDisplay(false));
        abs(energy, 8.0F, 20.0F, 10.0F, 54.0F);
        root.addChild(energy);

        // 32 格存储（8×4）
        for (int i = 0; i < STORAGE_SLOTS; i++) {
            ItemSlot slot = new ItemSlot();
            slot.setId("ui:" + TRAIT_STORAGE + "_" + i);
            slot.style(s -> s.backgroundTexture(SpriteTexture.of(SLOT_TEX)));
            abs(slot, 26.0F + (i % 8) * 18.0F, 20.0F + (i / 8) * 18.0F, 18.0F, 18.0F);
            root.addChild(slot);
        }

        // 状态行拆两行短文案，确保 160px 宽度内不溢出
        Label status = new Label();
        status.setId(ElectricFreezerUiBinding.STATUS_LABEL_ID);
        status.textStyle(s -> s.fontSize(8.0F).textShadow(false));
        abs(status, 8.0F, 95.0F, 160.0F, 10.0F);
        root.addChild(status);

        Label statusDetail = new Label();
        statusDetail.setId(ElectricFreezerUiBinding.STATUS_DETAIL_ID);
        statusDetail.textStyle(s -> s.fontSize(8.0F).textShadow(false));
        abs(statusDetail, 8.0F, 104.0F, 160.0F, 10.0F);
        root.addChild(statusDetail);

        Label inv = new Label();
        inv.setValue(Component.translatable("gui.unbound.advanced_assembler.inventory"));
        inv.textStyle(s -> s.fontSize(8.0F).textColor(0xFF404040).textShadow(false));
        abs(inv, 8.0F, 115.0F, 60.0F, 9.0F);
        root.addChild(inv);
        InventorySlots inventory = new InventorySlots();
        inventory.apply(ElectricFreezerMachine::vanillaSlot);
        abs(inventory, 8.0F, 124.0F, 162.0F, 76.0F);
        root.addChild(inventory);

        return UITemplate.of(root);
    }

    private static void vanillaSlot(ItemSlot slot) {
        slot.style(s -> s.backgroundTexture(SpriteTexture.of(SLOT_TEX)));
    }

    private static UIElement rect(float x, float y, float w, float h, int color) {
        UIElement e = new UIElement();
        e.style(s -> s.backgroundTexture(new ColorRectTexture(color)));
        abs(e, x, y, w, h);
        return e;
    }

    private static void abs(UIElement e, float x, float y, float w, float h) {
        e.layout(l -> l.positionType(YogaPositionType.ABSOLUTE)
                .left(x).top(y).width(w).height(h));
    }
}
