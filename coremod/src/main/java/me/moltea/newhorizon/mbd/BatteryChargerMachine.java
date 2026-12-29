package me.moltea.newhorizon.mbd;

import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.texture.IGuiTexture;
import com.lowdragmc.lowdraglib2.gui.texture.SpriteTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.UITemplate;
import com.lowdragmc.lowdraglib2.gui.ui.data.FillDirection;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ItemSlot;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.elements.ProgressBar;
import com.lowdragmc.lowdraglib2.gui.ui.elements.inventory.InventorySlots;
import com.lowdragmc.mbd2.api.block.RotationState;
import com.lowdragmc.mbd2.api.capability.recipe.IO;
import com.lowdragmc.mbd2.common.event.MBDRegistryEvent;
import com.lowdragmc.mbd2.common.machine.MBDMachine;
import com.lowdragmc.mbd2.common.machine.definition.MBDMachineDefinition;
import com.lowdragmc.mbd2.common.machine.definition.config.ConfigBlockProperties;
import com.lowdragmc.mbd2.common.machine.definition.config.ConfigItemProperties;
import com.lowdragmc.mbd2.common.machine.definition.config.ConfigMachineSettings;
import com.lowdragmc.mbd2.common.machine.definition.config.MachineState;
import com.lowdragmc.mbd2.common.machine.definition.config.toggle.ToggleCreativeTab;
import com.lowdragmc.mbd2.common.trait.forgeenergy.ForgeEnergyCapabilityTrait;
import com.lowdragmc.mbd2.common.trait.forgeenergy.ForgeEnergyCapabilityTraitDefinition;
import com.lowdragmc.mbd2.common.trait.item.ItemSlotCapabilityTrait;
import com.lowdragmc.mbd2.common.trait.item.ItemSlotCapabilityTraitDefinition;
import me.moltea.newhorizon.NewHorizonCore;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.shapes.Shapes;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.IEnergyStorage;
import org.appliedenergistics.yoga.YogaPositionType;

/**
 * 「基础充电盒 / 高级充电盒」—— MBD2 单方块机（2026-12-18 用户定稿）。
 *
 * <p>功能：GUI 只有一个充电槽 + 一条能量条。把中/大型电池、电动钻头、电动链锯
 * （凡暴露标准 {@code Capabilities.EnergyStorage.ITEM} 且 {@code canReceive()} 的物品）
 * 放进充电槽，机器每 tick 从自身 FE 缓冲抽电灌进槽内物品，直到物品满电或机器掏空。
 *
 * <p>机身：基础款复用「现代化机器外壳」材质，高级款复用「高级现代化机器外壳」材质；
 * 正面窗口贴图为「一颗电池夹在充电桩里」。
 *
 * <p>能量：基础 1,000,000 FE（1 MFE），高级 3,000,000 FE（3 MFE）；
 * 六面均可输入 FE（{@code getCapabilityIO().setAllIO(IO.IN)}），机器本身不对外输出
 * （{@code maxExtract=0}），电只走「充电槽 → 物品」这条路。
 *
 * <p>创造页：UNBOUND-新视野：设备（{@code unbound:devices}），与其余 MBD 机器一致。
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class BatteryChargerMachine {

    public static final ResourceLocation BASIC_ID = rl("basic_charger");
    public static final ResourceLocation ADVANCED_ID = rl("advanced_charger");

    /** 容量：基础 1 MFE / 高级 3 MFE。 */
    public static final int BASIC_CAPACITY = 1_000_000;
    public static final int ADVANCED_CAPACITY = 3_000_000;
    /** 每 tick 最大 FE 输入（六面）；也是每 tick 给槽内物品充电的速率上限。 */
    private static final int BASIC_RATE = 16_384;
    private static final int ADVANCED_RATE = 32_768;

    /** trait 名（GUI 控件 id 与之对应：ui:energy / ui:charge_slot_0）。 */
    private static final String TRAIT_ENERGY = "energy";
    private static final String TRAIT_SLOT = "charge_slot";

    private static final ResourceLocation DEVICES_TAB =
            ResourceLocation.fromNamespaceAndPath("unbound", "devices");
    private static final ResourceLocation GUI_PANEL =
            ResourceLocation.fromNamespaceAndPath("unbound", "textures/gui/machine_panel.png");
    private static final ResourceLocation SLOT_TEX =
            ResourceLocation.fromNamespaceAndPath("ldlib2", "textures/gui/slot.png");

    private static final int TROUGH_OUTLINE = 0xFF0D0D11;
    private static final int TROUGH_RING = 0xFF231C26;
    private static final int TROUGH_FILL = 0xFF2F2A34;

    private BatteryChargerMachine() {
    }

    private static ResourceLocation rl(String path) {
        return ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, path);
    }

    @SubscribeEvent
    public static void onMachineRegistry(MBDRegistryEvent.Machine event) {
        event.register(build(BASIC_ID, "basic_charger", BASIC_CAPACITY, BASIC_RATE,
                "现代化机器外壳机身 · 1 MFE 容量",
                "充电槽放入中型/大型电池、电动钻头、电动链锯；六面 FE 输入"));
        event.register(build(ADVANCED_ID, "advanced_charger", ADVANCED_CAPACITY, ADVANCED_RATE,
                "高级现代化机器外壳机身 · 3 MFE 容量",
                "充电槽放入中型/大型电池、电动钻头、电动链锯；六面 FE 输入"));
    }

    private static MBDMachineDefinition build(ResourceLocation id, String model,
                                               int capacity, int rate,
                                               String line1, String line2) {
        MachineState root = MachineState.baseBuilder()
                .modelRenderer(rl("block/" + model))
                .shape(Shapes.block())
                .lightLevel(0)
                .build();

        // 能量：六面输入，机器本身不对外输出（只把电灌进充电槽里的物品）
        ForgeEnergyCapabilityTraitDefinition energy = new ChargerEnergyDefinition(capacity, rate);
        // 充电槽：GUI 可放可取；不走管道自动进出，避免物品被误抽走
        ItemSlotCapabilityTraitDefinition slot = new ChargerSlotDefinition(rate);

        ConfigMachineSettings settings = ConfigMachineSettings.builder()
                .machineLevel(0)
                .hasUI(true)
                .uiTemplate(buildUI("block.new_horizoncore." + model))
                .build();
        settings.addTraitDefinition(energy);
        settings.addTraitDefinition(slot);

        return MBDMachineDefinition.builder()
                .id(id)
                .rootState(root)
                .blockProperties(ConfigBlockProperties.builder()
                        .rotationState(RotationState.NON_Y_AXIS)
                        .canOcclude(false)
                        .destroyTime(5.0F)
                        .explosionResistance(10.0F)
                        .build())
                .itemProperties(ConfigItemProperties.builder()
                        .useBlockLight(true)
                        .isGui3d(true)
                        .creativeTab(new ToggleCreativeTab(DEVICES_TAB))
                        .itemTooltips(java.util.List.of(
                                Component.literal("§7" + line1),
                                Component.literal("§8" + line2),
                                Component.literal("§8把电池 / 电动钻头 / 电动链锯放进充电槽即可补电")))
                        .build())
                .machineSettings(() -> settings)
                .build();
    }

    // ==================== trait 定义 ====================

    private static final class ChargerEnergyDefinition extends ForgeEnergyCapabilityTraitDefinition {
        ChargerEnergyDefinition(int capacity, int rate) {
            setName(TRAIT_ENERGY);
            setCapacity(capacity);
            setMaxReceive(rate);
            setMaxExtract(0);
            setRecipeHandlerIO(IO.NONE);
            setGuiIO(IO.NONE);
            // 任意角度（六面）FE 输入
            getCapabilityIO().setAllIO(IO.IN);
        }

        @Override
        public ForgeEnergyCapabilityTrait createTrait(MBDMachine machine) {
            return new ChargerEnergyTrait(machine, this);
        }
    }

    private static final class ChargerSlotDefinition extends ItemSlotCapabilityTraitDefinition {
        private final int rate;

        ChargerSlotDefinition(int rate) {
            this.rate = rate;
            setName(TRAIT_SLOT);
            setSlotSize(1);
            setDropItems(true);
            setRecipeHandlerIO(IO.NONE);
            setGuiIO(IO.BOTH);
            getCapabilityIO().setAllIO(IO.NONE);
        }

        @Override
        public ItemSlotCapabilityTrait createTrait(MBDMachine machine) {
            return new ChargerSlotTrait(machine, this, rate);
        }
    }

    // ==================== 自定义 trait：充电 ====================

    /** 能量 trait：仅持有 storage，供充电槽 trait 取电。 */
    private static final class ChargerEnergyTrait extends ForgeEnergyCapabilityTrait {
        ChargerEnergyTrait(MBDMachine machine, ForgeEnergyCapabilityTraitDefinition definition) {
            super(machine, definition);
        }
    }

    /**
     * 充电槽 trait：每 tick 检查槽内物品，若暴露标准 FE 能力且可接收，
     * 就从机器能量缓冲抽电灌进去（每 tick 上限 = 机器档位速率）。
     */
    private static final class ChargerSlotTrait extends ItemSlotCapabilityTrait {
        private final int rate;

        ChargerSlotTrait(MBDMachine machine, ItemSlotCapabilityTraitDefinition definition, int rate) {
            super(machine, definition);
            this.rate = rate;
        }

        @Override
        public void serverTick() {
            super.serverTick();
            MBDMachine machine = getMachine();
            if (machine == null || machine.getLevel() == null || machine.getLevel().isClientSide) {
                return;
            }
            ForgeEnergyCapabilityTrait energy =
                    machine.getTraitByName(ForgeEnergyCapabilityTrait.class, TRAIT_ENERGY);
            if (energy == null || energy.storage == null) {
                return;
            }

            for (int slot = 0; slot < storage.getSlots(); slot++) {
                ItemStack stack = storage.getStackInSlot(slot);
                if (stack.isEmpty()) {
                    continue;
                }
                IEnergyStorage target = stack.getCapability(Capabilities.EnergyStorage.ITEM);
                if (target == null || !target.canReceive()) {
                    continue;
                }
                int available = energy.storage.extractEnergy(rate, true);
                if (available <= 0) {
                    break;
                }
                int accepted = target.receiveEnergy(available, false);
                if (accepted > 0) {
                    energy.storage.extractEnergy(accepted, false);
                    onContentsChanged();
                }
            }
        }
    }

    // ==================== GUI ====================

    /** 176x166：左侧能量条 + 中间充电槽 + 底部背包，控件 id 与 trait 名对应，MBD2 自动绑定。 */
    private static UITemplate buildUI(String titleKey) {
        UIElement root = new UIElement();
        root.layout(layout -> layout.width(176.0F).height(166.0F));
        root.style(style -> style.backgroundTexture(SpriteTexture.of(GUI_PANEL)));

        Label title = new Label();
        title.setValue(Component.translatable(titleKey));
        title.textStyle(style -> style.fontSize(8.0F).textColor(0xFF404040)
                .textShadow(false).textAlignHorizontal(Horizontal.LEFT));
        absolute(title, 6.0F, 3.0F, 150.0F, 10.0F);
        root.addChild(title);
        root.addChild(rect(6.0F, 14.0F, 164.0F, 1.0F, 0xFF8B8B8B));
        root.addChild(rect(6.0F, 15.0F, 164.0F, 1.0F, 0xFFFFFFFF));

        // 能量条凹槽（8,20 起，10x54）
        final float fx = 8.0F, fy = 20.0F, fw = 10.0F, fh = 54.0F;
        root.addChild(rect(fx, fy, fw, fh, TROUGH_OUTLINE));
        root.addChild(rect(fx + 1.0F, fy + 1.0F, fw - 2.0F, fh - 2.0F, TROUGH_RING));
        ProgressBar energyBar = new ProgressBar();
        energyBar.setId("ui:" + TRAIT_ENERGY);
        energyBar.progressBarStyle(style -> style.fillDirection(FillDirection.DOWN_TO_UP));
        energyBar.barContainer(container -> container
                .layout(layout -> layout.paddingAll(2.0F))
                .style(style -> style.background(IGuiTexture.EMPTY)));
        energyBar.barBackground.style(style -> style.backgroundTexture(new ColorRectTexture(TROUGH_FILL)));
        energyBar.bar.style(style -> style.backgroundTexture(new ColorRectTexture(0xFFC62C2C)));
        // 隐藏 MBD2 自动渲染的数值 label（默认会横穿能量条，造成文字错位）
        energyBar.label(label -> label.setDisplay(false));
        absolute(energyBar, fx, fy, fw, fh);
        root.addChild(energyBar);

        // 充电槽（id 与 trait 名对应）
        ItemSlot slot = new ItemSlot();
        slot.setId("ui:" + TRAIT_SLOT + "_0");
        slot.style(style -> style.backgroundTexture(SpriteTexture.of(SLOT_TEX)));
        absolute(slot, 40.0F, 36.0F, 18.0F, 18.0F);
        root.addChild(slot);

        Label hint = new Label();
        hint.setValue(Component.translatable("gui.new_horizoncore.charger.hint"));
        hint.textStyle(style -> style.fontSize(8.0F).textColor(0xFF606060)
                .textShadow(false).textAlignHorizontal(Horizontal.LEFT));
        absolute(hint, 62.0F, 41.0F, 100.0F, 10.0F);
        root.addChild(hint);

        // 背包
        Label invLabel = new Label();
        invLabel.setValue(Component.translatable("gui.new_horizoncore.inventory"));
        invLabel.textStyle(style -> style.fontSize(8.0F).textColor(0xFF404040)
                .textShadow(false).textAlignHorizontal(Horizontal.LEFT));
        absolute(invLabel, 8.0F, 74.0F, 60.0F, 9.0F);
        root.addChild(invLabel);
        InventorySlots inventory = new InventorySlots();
        inventory.apply(s -> s.style(style -> style.backgroundTexture(SpriteTexture.of(SLOT_TEX))));
        absolute(inventory, 8.0F, 84.0F, 162.0F, 76.0F);
        root.addChild(inventory);

        return UITemplate.of(root);
    }

    private static UIElement rect(float x, float y, float w, float h, int color) {
        UIElement e = new UIElement();
        e.style(style -> style.backgroundTexture(new ColorRectTexture(color)));
        absolute(e, x, y, w, h);
        return e;
    }

    private static void absolute(UIElement element, float x, float y, float w, float h) {
        element.layout(layout -> layout.positionType(YogaPositionType.ABSOLUTE)
                .left(x).top(y).width(w).height(h));
    }
}
