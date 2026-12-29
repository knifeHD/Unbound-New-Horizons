package me.moltea.newhorizon.compat;

import com.lowdragmc.mbd2.api.blockentity.IMachineBlockEntity;
import com.lowdragmc.mbd2.api.capability.recipe.IO;
import com.lowdragmc.mbd2.common.machine.MBDMachine;
import com.lowdragmc.mbd2.common.trait.ITrait;
import com.lowdragmc.mbd2.common.trait.forgeenergy.ForgeEnergyCapabilityTrait;
import com.lowdragmc.mbd2.common.trait.fluid.FluidTankCapabilityTrait;
import com.lowdragmc.mbd2.common.trait.item.ItemSlotCapabilityTrait;
import com.lowdragmc.mbd2.integration.mekanism.trait.chemical.ChemicalTankCapabilityTrait;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.mbd.IndoorPorts;
import me.moltea.newhorizon.mbd.NHHvPorts;
import me.moltea.newhorizon.mbd.NHLvPorts;
import me.moltea.newhorizon.mbd.NHMvPorts;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * 端口方块能力桥（2026-12-13 紧急修复，2026-12-16 加固）。
 *
 * <p>此前 LV / MV / 通用室内端口只靠 MBD2 自己的 {@code registerBlockEntity} 暴露能力，
 * 实测 Mekanism 线缆 / 流体管无法识别这些端口。这里额外用 NeoForge 的
 * {@code registerBlock} 给同样的方块挂标准能力，直接读取端口机器内部的 trait 容器，
 * 不改变端口 id、配方、外观或 MBD2 的结构插口逻辑。
 *
 * <p>2026-12-16 加固：
 * <ul>
 *   <li>解析方块时显式排除 {@link Blocks#AIR}（{@code DefaultedRegistry#get} 对未注册 id 返回 AIR，
 *       否则能力会被静默挂到空气上，日志却照样打印成功）；</li>
 *   <li>trait 先按名字查，查不到再按类型在 {@code additionalTraits} 里兜底（防名字/序列化差异）；</li>
 *   <li>查询异常捕获并只记一次日志，避免影响管道/线缆自身的请求线程；</li>
 *   <li>每个端口方块首次查询成功/失败各打一条诊断日志，便于实测确认能力确实被管道看到。</li>
 * </ul>
 *
 * <p>只挂我们自己的端口方块，不碰任何原版 / 其他 mod 的方块。
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class PortCapabilityBridge {

    private static final Set<String> LOGGED = ConcurrentHashMap.newKeySet();

    private PortCapabilityBridge() {
    }

    @SubscribeEvent
    public static void register(RegisterCapabilitiesEvent event) {
        // ---- 能量口：LV / MV / HV / T1 变电站 ----
        energy(event, NHLvPorts.ENERGY_IN, IO.IN);
        energy(event, NHLvPorts.ENERGY_OUT, IO.OUT);
        energy(event, NHMvPorts.ENERGY_IN, IO.IN);
        energy(event, NHMvPorts.ENERGY_OUT, IO.OUT);
        energy(event, NHHvPorts.ENERGY_IN, IO.IN);
        energy(event, NHHvPorts.ENERGY_OUT, IO.OUT);
        energy(event, NHMvPorts.T1_ENERGY_IN, IO.IN);
        energy(event, NHMvPorts.T1_ENERGY_OUT, IO.OUT);

        // ---- 流体口：LV / MV / HV / 通用室内 ----
        fluid(event, NHLvPorts.FLUID_IN, IO.IN);
        fluid(event, NHLvPorts.FLUID_OUT, IO.OUT);
        fluid(event, NHMvPorts.FLUID_IN, IO.IN);
        fluid(event, NHMvPorts.FLUID_OUT, IO.OUT);
        fluid(event, NHHvPorts.FLUID_IN, IO.IN);
        fluid(event, NHHvPorts.FLUID_OUT, IO.OUT);
        fluid(event, IndoorPorts.FLUID_IN, IO.IN);
        fluid(event, IndoorPorts.FLUID_OUT, IO.OUT);
        fluid(event, NHHvPorts.INDOOR_FLUID_IN, IO.IN);
        fluid(event, NHHvPorts.INDOOR_FLUID_OUT, IO.OUT);

        // ---- 化学品口：LV / MV / 通用室内 ----
        chemical(event, NHLvPorts.CHEM_IN, IO.IN);
        chemical(event, NHLvPorts.CHEM_OUT, IO.OUT);
        chemical(event, NHMvPorts.CHEM_IN, IO.IN);
        chemical(event, NHMvPorts.CHEM_OUT, IO.OUT);
        chemical(event, NHHvPorts.CHEM_IN, IO.IN);
        chemical(event, NHHvPorts.CHEM_OUT, IO.OUT);
        chemical(event, IndoorPorts.CHEM_IN, IO.IN);
        chemical(event, IndoorPorts.CHEM_OUT, IO.OUT);
        chemical(event, NHHvPorts.INDOOR_CHEM_IN, IO.IN);
        chemical(event, NHHvPorts.INDOOR_CHEM_OUT, IO.OUT);

        // ---- 物品口：LV / MV ----
        item(event, NHLvPorts.ITEM_IN, IO.IN);
        item(event, NHLvPorts.ITEM_OUT, IO.OUT);
        item(event, NHMvPorts.ITEM_IN, IO.IN);
        item(event, NHMvPorts.ITEM_OUT, IO.OUT);
        item(event, NHHvPorts.ITEM_IN, IO.IN);
        item(event, NHHvPorts.ITEM_OUT, IO.OUT);
    }

    private static void energy(RegisterCapabilitiesEvent event, ResourceLocation id, IO io) {
        bind(event, id, Capabilities.EnergyStorage.BLOCK,
                (machine, side) -> {
                    ForgeEnergyCapabilityTrait trait =
                            findTrait(machine, ForgeEnergyCapabilityTrait.class, "port_energy");
                    return trait == null ? null : trait.getCapContent(io);
                });
    }

    private static void fluid(RegisterCapabilitiesEvent event, ResourceLocation id, IO io) {
        bind(event, id, Capabilities.FluidHandler.BLOCK,
                (machine, side) -> {
                    FluidTankCapabilityTrait trait =
                            findTrait(machine, FluidTankCapabilityTrait.class, "port_fluid");
                    return trait == null ? null : trait.getCapContent(io);
                });
    }

    private static void chemical(RegisterCapabilitiesEvent event, ResourceLocation id, IO io) {
        bind(event, id, mekanism.common.capabilities.Capabilities.CHEMICAL.block(),
                (machine, side) -> {
                    ChemicalTankCapabilityTrait trait =
                            findTrait(machine, ChemicalTankCapabilityTrait.class, "port_chemical");
                    return trait == null ? null : trait.getCapContent(io);
                });
    }

    private static void item(RegisterCapabilitiesEvent event, ResourceLocation id, IO io) {
        bind(event, id, Capabilities.ItemHandler.BLOCK,
                (machine, side) -> {
                    ItemSlotCapabilityTrait trait =
                            findTrait(machine, ItemSlotCapabilityTrait.class, "port_items");
                    return trait == null ? null : trait.getCapContent(io);
                });
    }

    /** 先按约定名字找 trait；找不到时退化为按类型找第一个匹配 trait。 */
    private static <T extends ITrait> T findTrait(MBDMachine machine, Class<T> clazz, String name) {
        T trait = machine.getTraitByName(clazz, name);
        if (trait != null) {
            return trait;
        }
        for (ITrait candidate : machine.getAdditionalTraits()) {
            if (clazz.isInstance(candidate)) {
                return clazz.cast(candidate);
            }
        }
        return null;
    }

    private static <T> void bind(RegisterCapabilitiesEvent event, ResourceLocation id,
                                 net.neoforged.neoforge.capabilities.BlockCapability<T, Direction> capability,
                                 BiFunction<MBDMachine, Direction, T> getter) {
        Block block = BuiltInRegistries.BLOCK.get(id);
        if (block == null || block == Blocks.AIR) {
            NewHorizonCore.LOG.error("[端口能力桥] 方块 {} 尚未注册（解析为 {}），能力未挂载！", id, block);
            return;
        }
        event.registerBlock(capability,
                (Level level, BlockPos pos, BlockState state, BlockEntity be, Direction side) -> {
                    try {
                        BlockEntity actual = be != null ? be : (level == null ? null : level.getBlockEntity(pos));
                        if (!(actual instanceof IMachineBlockEntity mbe)) {
                            logOnce(id, "no-be", () -> NewHorizonCore.LOG.warn(
                                    "[端口能力桥] {} 查询时 BE 不是机器方块实体: {}",
                                    id, actual == null ? "null" : actual.getClass().getName()));
                            return null;
                        }
                        if (!(mbe.getMetaMachine() instanceof MBDMachine machine)) {
                            logOnce(id, "no-machine", () -> NewHorizonCore.LOG.warn(
                                    "[端口能力桥] {} 查询时 metaMachine 不是 MBDMachine: {}",
                                    id, mbe.getMetaMachine()));
                            return null;
                        }
                        T value = getter.apply(machine, side);
                        if (value == null) {
                            logOnce(id, "null-cap", () -> NewHorizonCore.LOG.warn(
                                    "[端口能力桥] {} 查询返回 null（未找到 trait 或 trait 内容为空），附加 trait={}",
                                    id, machine.getAdditionalTraits()));
                        } else {
                            logOnce(id, "ok", () -> NewHorizonCore.LOG.info(
                                    "[端口能力桥] {} 能力查询成功 -> {}（side={}）",
                                    id, value.getClass().getName(), side));
                        }
                        return value;
                    } catch (Throwable t) {
                        logOnce(id, "error", () -> NewHorizonCore.LOG.error(
                                "[端口能力桥] {} 能力查询异常", id, t));
                        return null;
                    }
                },
                block);
        NewHorizonCore.LOG.info("[端口能力桥] {} 已挂标准方块能力（block={}）",
                id, block.getClass().getName());
    }

    private static void logOnce(ResourceLocation id, String tag, Runnable action) {
        if (LOGGED.add(id + ":" + tag)) {
            action.run();
        }
    }
}
