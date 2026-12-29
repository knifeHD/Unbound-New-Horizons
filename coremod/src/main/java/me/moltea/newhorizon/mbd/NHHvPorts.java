package me.moltea.newhorizon.mbd;

import com.lowdragmc.mbd2.api.block.RotationState;
import com.lowdragmc.mbd2.api.capability.recipe.IO;
import com.lowdragmc.mbd2.common.event.MBDRegistryEvent;
import com.lowdragmc.mbd2.common.machine.definition.MBDMachineDefinition;
import com.lowdragmc.mbd2.common.machine.definition.config.ConfigBlockProperties;
import com.lowdragmc.mbd2.common.machine.definition.config.ConfigItemProperties;
import com.lowdragmc.mbd2.common.machine.definition.config.ConfigMachineSettings;
import com.lowdragmc.mbd2.common.machine.definition.config.ConfigPartSettings;
import com.lowdragmc.mbd2.common.machine.definition.config.MachineState;
import com.lowdragmc.mbd2.common.machine.definition.config.toggle.ToggleCreativeTab;
import com.lowdragmc.mbd2.common.trait.ToggleAutoIO;
import com.lowdragmc.mbd2.common.machine.MBDMachine;
import com.lowdragmc.mbd2.common.trait.fluid.FluidTankCapabilityTrait;
import com.lowdragmc.mbd2.common.trait.fluid.FluidTankCapabilityTraitDefinition;
import com.lowdragmc.mbd2.common.trait.forgeenergy.ForgeEnergyCapabilityTrait;
import com.lowdragmc.mbd2.common.trait.forgeenergy.ForgeEnergyCapabilityTraitDefinition;
import com.lowdragmc.mbd2.common.trait.item.ItemSlotCapabilityTraitDefinition;
import com.lowdragmc.mbd2.integration.mekanism.trait.chemical.ChemicalTankCapabilityTraitDefinition;
import com.lowdragmc.lowdraglib2.misc.FluidStorage;
import java.util.function.Consumer;
import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.rocket.FuelTypeAccess;
import me.moltea.newhorizon.rocket.RocketFuel;
import me.moltea.unbound.block.rocket.RocketBlockEntity;
import me.moltea.unbound.registry.ModSounds;
import me.moltea.unbound.rocket.RocketTier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.minecraft.world.phys.shapes.Shapes;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

/**
 * HV 通用接口族（2026-12-26 用户定稿）：性能 = MV 接口族的 <b>3 倍</b>，
 * 基底材质用「通用 718 合金机壳」，正面口材质与 MV 通用接口相同。
 *
 * <p><b>架构铁律</b>（同 {@link NHMvPorts} / {@link NHLvPorts}）：多方块一律复用通用接口，
 * 不许单独注册自己的端口。2026-12-26 起所有使用通用接口的多方块机器同时兼容
 * LV / MV / HV 三套接口。
 *
 * <p>12 个方块（容量全部 = MV × 3，能量容量按用户定稿 4M FE）：
 * <ul>
 *   <li>{@code hv_item_port_in} / {@code hv_item_port_out} —— 物品，各 <b>18 格</b>（单格 64）</li>
 *   <li>{@code hv_fluid_port_in} / {@code hv_fluid_port_out} —— 流体，各 <b>48B</b>（48000mB）</li>
 *   <li>{@code hv_energy_port_in} / {@code hv_energy_port_out} —— FE，各 <b>4M FE</b>（4,000,000），
 *       每 tick 传输上限 24,576 FE/t（MV 8192 × 3）</li>
 *   <li>{@code hv_chemical_port_in} / {@code hv_chemical_port_out} —— Mek 气体，
 *       各 <b>2 罐 × 7200mB</b>（总 14400mB = MV 4800 × 3）</li>
 *   <li>{@code hv_indoor_fluid_port_in/out}、{@code hv_indoor_chemical_port_in/out} ——
 *       室内传输口，各 <b>48B</b>（48000mB = MV 室内 16000 × 3）</li>
 * </ul>
 *
 * <p><b>方向语义</b>与 LV / MV / 室内完全一致（见 {@link NHIoLayout}）：
 * 对外 capabilityIO 只走正面（图案面）；输出口正面主动推；能源输入口背面推。
 *
 * <p><b>HV 电源输入口特殊规则</b>（2026-12-26 用户定稿）：只要机器使用了 HV 电源输入口，
 * 每个 HV 输入口默认在基础超频之上再叠加 1 级超频：<b>功率 ×2、配方时间 ×0.5</b>，
 * 逐口叠加（只算输入口，输出口不算；见 {@link ImplosionEvents}）。
 *
 * <p><b>朝向铁律</b>：{@code NON_Y_AXIS}（NONE 会让结构校验抛异常，方块消失）。
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class NHHvPorts {

    /** 物品输入口（18 格）。 */
    public static final ResourceLocation ITEM_IN = rl("hv_item_port_in");
    /** 物品输出口（18 格）。 */
    public static final ResourceLocation ITEM_OUT = rl("hv_item_port_out");
    /** 流体输入口（48B）。 */
    public static final ResourceLocation FLUID_IN = rl("hv_fluid_port_in");
    /** 流体输出口（48B）。 */
    public static final ResourceLocation FLUID_OUT = rl("hv_fluid_port_out");
    /** 电源输入口（4M FE）。 */
    public static final ResourceLocation ENERGY_IN = rl("hv_energy_port_in");
    /** 电源输出口（4M FE）。 */
    public static final ResourceLocation ENERGY_OUT = rl("hv_energy_port_out");
    /** 化学品输入口（Mek 气体，2 罐 × 7200mB）。 */
    public static final ResourceLocation CHEM_IN = rl("hv_chemical_port_in");
    /** 化学品输出口（Mek 气体，2 罐 × 7200mB）。 */
    public static final ResourceLocation CHEM_OUT = rl("hv_chemical_port_out");

    // ── 室内传输口（48B）────────────────────────────────────────────────
    /** 室内流体输入口。 */
    public static final ResourceLocation INDOOR_FLUID_IN = rl("hv_indoor_fluid_port_in");
    /** 室内流体输出口。 */
    public static final ResourceLocation INDOOR_FLUID_OUT = rl("hv_indoor_fluid_port_out");
    /** 室内化学品输入口。 */
    public static final ResourceLocation INDOOR_CHEM_IN = rl("hv_indoor_chemical_port_in");
    /** 室内化学品输出口。 */
    public static final ResourceLocation INDOOR_CHEM_OUT = rl("hv_indoor_chemical_port_out");

    /** 物品格数（MV 6 格 × 3 = 18）。 */
    public static final int ITEM_SLOTS = 18;
    /** 单格堆叠上限（同 MV）。 */
    public static final int SLOT_LIMIT = 64;
    /** 流体容量 48B = 48000mB（MV 16000 × 3）。 */
    public static final int FLUID_CAPACITY = 48_000;
    /** 室内流体 / 化学品容量 48B = 48000mB（MV 室内 16000 × 3）。 */
    public static final int INDOOR_CAPACITY = 48_000;
    /** 能量容量 4M FE（用户定稿）。 */
    public static final int ENERGY_CAPACITY = 4_000_000;
    /** 能量口每 tick 传输上限：MV 8192 × 3 = 24576 FE/t。 */
    public static final int ENERGY_RATE = 24_576;
    /** 化学品口罐数（与 MV 相同 2 罐：一罐氢一罐氧）。 */
    public static final int CHEM_TANKS = 2;
    /** 单罐容量：MV 2400mB × 3 = 7200mB（2 罐合计 14400 = MV 4800 × 3）。 */
    public static final long CHEM_CAPACITY = 7_200L;

    /** 目标创造页：UNBOUND-新视野「设备」页。 */
    private static final ResourceLocation DEVICES_TAB =
            ResourceLocation.fromNamespaceAndPath("unbound", "devices");

    private NHHvPorts() {
    }

    private static ResourceLocation rl(String path) {
        return ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, path);
    }

    // ── 质子号 HV 端口加注/充电（2026-12-27）──────────────────────────────
    private static final int ROCKET_FUEL_MB = 1_000;
    private static final int ROCKET_FE_PER_CHARGE = 8_000;
    private static final int ROCKET_PAUSE = 4;

    private static final class RocketFuelFluidDefinition extends FluidTankCapabilityTraitDefinition {
        @Override
        public FluidTankCapabilityTrait createTrait(MBDMachine machine) {
            return new RocketFuelTrait(machine, this);
        }
    }

    /** 流体输入口：除普通储罐功能外，若在未起飞的行星际火箭旁，每 1000mB 燃料 → 火箭 +1 罐。 */
    private static final class RocketFuelTrait extends FluidTankCapabilityTrait {
        private final RocketFinder finder = new RocketFinder();
        private int pause;

        RocketFuelTrait(MBDMachine machine, FluidTankCapabilityTraitDefinition def) {
            super(machine, def);
        }

        @Override
        public void serverTick() {
            super.serverTick();
            MBDMachine machine = getMachine();
            if (machine == null || this.storages == null || this.storages.length == 0) {
                return;
            }
            if (this.pause > 0) {
                this.pause--;
                return;
            }
            FluidStorage tank = this.storages[0];
            if (tank.getFluidAmount() < ROCKET_FUEL_MB) {
                return;
            }
            FluidStack fs = tank.getFluid();
            if (fs.isEmpty()) {
                return;
            }
            ResourceLocation fid = BuiltInRegistries.FLUID.getKey(fs.getFluid());
            int fuelType = RocketFuel.typeOfFluidId(fid == null ? null : fid.toString());
            if (fuelType < 0) {
                return;
            }
            RocketBlockEntity rocket = this.finder.get(machine);
            if (rocket == null || rocket.fuelFull()) {
                return;
            }
            Object rObj = (Object) rocket;
            if (rObj instanceof FuelTypeAccess fta) {
                if (rocket.fuel() > 0 && fta.nhFuelType() != fuelType) {
                    return;
                }
                fta.nhSetFuelType(fuelType);
            }
            BlockEntity holder = machine.getHolder();
            if (holder == null || !(holder.getLevel() instanceof ServerLevel level)) {
                return;
            }
            tank.drain(ROCKET_FUEL_MB, IFluidHandler.FluidAction.EXECUTE);
            rocket.setFuel(rocket.fuel() + 1);
            float pitch = 0.8F + 0.4F * (float) rocket.fuel() / (float) Math.max(1, rocket.tank());
            level.playSound(null, rocket.getBlockPos(), ModSounds.of("act.rocket.refuel"),
                    SoundSource.BLOCKS, 0.6F, pitch);
            this.pause = ROCKET_PAUSE;
        }
    }

    private static final class RocketFeedEnergyDefinition extends ForgeEnergyCapabilityTraitDefinition {
        @Override
        public ForgeEnergyCapabilityTrait createTrait(MBDMachine machine) {
            return new RocketFeedEnergyTrait(machine, this);
        }
    }

    /** 电源输入口：除普通 FE 缓冲外，若在未起飞的行星际火箭旁，每 8000 FE → 火箭 +1 格电。 */
    private static final class RocketFeedEnergyTrait extends ForgeEnergyCapabilityTrait {
        private final RocketFinder finder = new RocketFinder();
        private int pause;

        RocketFeedEnergyTrait(MBDMachine machine, ForgeEnergyCapabilityTraitDefinition def) {
            super(machine, def);
        }

        @Override
        public void serverTick() {
            super.serverTick();
            MBDMachine machine = getMachine();
            if (machine == null || this.storage == null) {
                return;
            }
            if (this.pause > 0) {
                this.pause--;
                return;
            }
            if (this.storage.getEnergyStored() < ROCKET_FE_PER_CHARGE) {
                return;
            }
            RocketBlockEntity rocket = this.finder.get(machine);
            if (rocket == null || rocket.chargeFull()) {
                return;
            }
            BlockEntity holder = machine.getHolder();
            if (holder == null || !(holder.getLevel() instanceof ServerLevel level)) {
                return;
            }
            this.storage.extractEnergy(ROCKET_FE_PER_CHARGE, false);
            rocket.setCharge(rocket.charge() + 1);
            level.playSound(null, rocket.getBlockPos(), ModSounds.of("act.rocket.recharge"),
                    SoundSource.BLOCKS, 0.4F, 1.4F);
            this.pause = ROCKET_PAUSE;
        }
    }

    /** 找附近未起飞的行星际火箭核心（±6 / -2..+28 / ±6）。 */
    private static final class RocketFinder {
        private BlockPos rocketPos;
        private int search;

        RocketBlockEntity get(MBDMachine machine) {
            BlockEntity holder = machine.getHolder();
            if (holder == null || !(holder.getLevel() instanceof ServerLevel level)) {
                return null;
            }
            if (this.rocketPos != null) {
                if (level.getBlockEntity(this.rocketPos) instanceof RocketBlockEntity be && isTarget(be)) {
                    return be;
                }
                this.rocketPos = null;
            }
            if (this.search > 0) {
                this.search--;
                return null;
            }
            this.search = 10;
            BlockPos p = holder.getBlockPos();
            for (BlockPos q : BlockPos.betweenClosed(p.offset(-6, -2, -6), p.offset(6, 28, 6))) {
                if (level.getBlockEntity(q) instanceof RocketBlockEntity be && isTarget(be)) {
                    this.rocketPos = q.immutable();
                    return be;
                }
            }
            return null;
        }

        private static boolean isTarget(RocketBlockEntity be) {
            return be.tier() == RocketTier.INTERPLANETARY && !be.landed();
        }
    }

    @SubscribeEvent
    public static void onMachineRegistry(MBDRegistryEvent.Machine event) {
        event.register(itemPort(ITEM_IN, IO.IN));
        event.register(itemPort(ITEM_OUT, IO.OUT));
        event.register(fluidPort(FLUID_IN, IO.IN));
        event.register(fluidPort(FLUID_OUT, IO.OUT));
        event.register(energyPort(ENERGY_IN, IO.IN));
        event.register(energyPort(ENERGY_OUT, IO.OUT));
        event.register(chemicalPort(CHEM_IN, IO.IN));
        event.register(chemicalPort(CHEM_OUT, IO.OUT));
        event.register(indoorFluidPort(INDOOR_FLUID_IN, IO.IN));
        event.register(indoorFluidPort(INDOOR_FLUID_OUT, IO.OUT));
        event.register(indoorChemicalPort(INDOOR_CHEM_IN, IO.IN));
        event.register(indoorChemicalPort(INDOOR_CHEM_OUT, IO.OUT));
    }

    // ---------------- 通用接口（骨架同 NHMvPorts，容量 ×3） ----------------

    /** 物品接口：18 格 × 64。 */
    private static MBDMachineDefinition itemPort(ResourceLocation id, IO io) {
        return machine(id, settings -> {
            ItemSlotCapabilityTraitDefinition items = new ItemSlotCapabilityTraitDefinition();
            items.setName("port_items");
            items.setSlotSize(ITEM_SLOTS);
            items.setSlotLimit(SLOT_LIMIT);
            items.setRecipeHandlerIO(io);
            NHIoLayout.frontOnly(items.getCapabilityIO(), io);
            items.setGuiIO(IO.BOTH);
            if (io == IO.OUT) {
                ToggleAutoIO autoIO = items.getAutoIO();
                autoIO.setInterval(1);
                NHIoLayout.pushFront(autoIO);
            }
            settings.addTraitDefinition(items);
        });
    }

    /** 流体接口：48B 单罐。 */
    private static MBDMachineDefinition fluidPort(ResourceLocation id, IO io) {
        return machine(id, settings -> {
            // 2026-12-27：质子号结构改用 HV 通用口；HV 流体输入口在质子号旁边（塔位）时
            // 兼作火箭加注口：每 1000mB 火箭燃料 → 附近未起飞行星际火箭 +1 罐。
            FluidTankCapabilityTraitDefinition fluid = io == IO.IN ? new RocketFuelFluidDefinition() : new FluidTankCapabilityTraitDefinition();
            fluid.setName("port_fluid");
            fluid.setTankSize(1);
            fluid.setCapacity(FLUID_CAPACITY);
            fluid.setRecipeHandlerIO(io);
            NHIoLayout.frontOnly(fluid.getCapabilityIO(), io);
            fluid.setGuiIO(IO.BOTH);
            if (io == IO.OUT) {
                ToggleAutoIO autoIO = fluid.getAutoIO();
                autoIO.setInterval(1);
                NHIoLayout.pushFront(autoIO);
            }
            settings.addTraitDefinition(fluid);
        });
    }

    /**
     * 电源接口：4M FE 缓冲、24576 FE/t。主动推送固定方向（输入口背面推、输出口正面推），
     * 对外 capabilityIO 只走正面 —— 语义同 {@link NHMvPorts#energyPort}（已核实字节码）。
     */
    private static MBDMachineDefinition energyPort(ResourceLocation id, IO io) {
        return machine(id, settings -> {
            // 2026-12-27：HV 电源输入口在质子号旁边（塔位）时兼作火箭充电口：
            // 每 8000 FE → 附近未起飞行星际火箭 +1 格电。
            ForgeEnergyCapabilityTraitDefinition energy = io == IO.IN ? new RocketFeedEnergyDefinition() : new ForgeEnergyCapabilityTraitDefinition();
            energy.setName("port_energy");
            energy.setCapacity(ENERGY_CAPACITY);
            energy.setMaxReceive(ENERGY_RATE);
            energy.setMaxExtract(ENERGY_RATE);
            energy.setRecipeHandlerIO(io);
            NHIoLayout.frontOnly(energy.getCapabilityIO(), io);
            energy.setGuiIO(IO.BOTH);
            if (io == IO.IN) {
                NHIoLayout.pushBack(energy.getAutoIO());
            } else {
                NHIoLayout.pushFront(energy.getAutoIO());
            }
            settings.addTraitDefinition(energy);
        });
    }

    /** 化学品接口：Mek 气体 2 罐 × 7200mB，罐间互斥（同 MV 机制）。 */
    private static MBDMachineDefinition chemicalPort(ResourceLocation id, IO io) {
        return machine(id, settings -> {
            ChemicalTankCapabilityTraitDefinition chem = new ChemicalTankCapabilityTraitDefinition();
            chem.setName("port_chemical");
            chem.setTankSize(CHEM_TANKS);
            chem.setCapacity(CHEM_CAPACITY);
            chem.setAllowSameChemicals(false);
            chem.setRecipeHandlerIO(io);
            NHIoLayout.frontOnly(chem.getCapabilityIO(), io);
            chem.setGuiIO(IO.BOTH);
            if (io == IO.OUT) {
                ToggleAutoIO autoIO = chem.getAutoIO();
                autoIO.setInterval(1);
                NHIoLayout.pushFront(autoIO);
            }
            settings.addTraitDefinition(chem);
        });
    }

    // ---------------- 室内传输口（同 IndoorPorts，容量 ×3） ----------------

    /** 室内流体口：单罐 48B。 */
    private static MBDMachineDefinition indoorFluidPort(ResourceLocation id, IO io) {
        return machine(id, settings -> {
            FluidTankCapabilityTraitDefinition fluid = new FluidTankCapabilityTraitDefinition();
            fluid.setName("port_fluid");
            fluid.setTankSize(1);
            fluid.setCapacity(INDOOR_CAPACITY);
            fluid.setRecipeHandlerIO(io);
            NHIoLayout.frontOnly(fluid.getCapabilityIO(), io);
            fluid.setGuiIO(IO.BOTH);
            if (io == IO.OUT) {
                ToggleAutoIO autoIO = fluid.getAutoIO();
                autoIO.setInterval(1);
                NHIoLayout.pushFront(autoIO);
            }
            settings.addTraitDefinition(fluid);
        });
    }

    /** 室内化学品口：单罐 48B（Mek 气体）。 */
    private static MBDMachineDefinition indoorChemicalPort(ResourceLocation id, IO io) {
        return machine(id, settings -> {
            ChemicalTankCapabilityTraitDefinition chem = new ChemicalTankCapabilityTraitDefinition();
            chem.setName("port_chemical");
            chem.setTankSize(1);
            chem.setCapacity(INDOOR_CAPACITY);
            chem.setAllowSameChemicals(false);
            chem.setRecipeHandlerIO(io);
            NHIoLayout.frontOnly(chem.getCapabilityIO(), io);
            chem.setGuiIO(IO.BOTH);
            if (io == IO.OUT) {
                ToggleAutoIO autoIO = chem.getAutoIO();
                autoIO.setInterval(1);
                NHIoLayout.pushFront(autoIO);
            }
            settings.addTraitDefinition(chem);
        });
    }

    // ---------------- 公共装配（同 NHMvPorts.machine） ----------------

    private static MBDMachineDefinition machine(ResourceLocation id, Consumer<ConfigMachineSettings> traits) {
        MachineState rootState = MachineState.baseBuilder()
                .modelRenderer(ResourceLocation.fromNamespaceAndPath(
                        NewHorizonCore.MODID, "block/" + id.getPath()))
                .shape(Shapes.block())
                .lightLevel(0)
                .build();

        ConfigMachineSettings settings = ConfigMachineSettings.builder()
                .machineLevel(0)
                .hasUI(false)
                .build();
        traits.accept(settings);

        ConfigPartSettings partSettings = ConfigPartSettings.builder()
                .enable(true)
                .canShare(true)
                .build();

        return MBDMachineDefinition.builder()
                .id(id)
                .rootState(rootState)
                .blockProperties(ConfigBlockProperties.builder()
                        .rotationState(RotationState.NON_Y_AXIS)
                        .build())
                .itemProperties(ConfigItemProperties.builder()
                        .creativeTab(new ToggleCreativeTab(DEVICES_TAB))
                        .build())
                .machineSettings(() -> settings)
                .partSettings(() -> partSettings)
                .build();
    }
}
