package me.moltea.newhorizon.registry;

import me.moltea.newhorizon.item.CargoDroneLightItem;
import me.moltea.newhorizon.item.ElectricDrillItem;
import me.moltea.newhorizon.item.ElectricChainsawItem;
import me.moltea.newhorizon.item.ElectricWrenchItem;
import me.moltea.newhorizon.item.ElectricWireCutterItem;
import me.moltea.newhorizon.item.MobileBatteryItem;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.energy.IEnergyStorage;

/**
 * 本模组内容的 capability 暴露（原 unbound {@code ModCapabilities} 中与船坞相关的部分）。
 *
 * <p>这里只注册<b>货运无人机的物品侧 FE 存储</b>——船坞通过标准
 * {@code Capabilities.EnergyStorage.ITEM} 充放电，不需要专门的接口。
 * 原文件里流体固化机的方块能力属于 unbound 本体机器，不随本次迁移。
 */
@EventBusSubscriber(modid = "new_horizoncore", bus = EventBusSubscriber.Bus.MOD)
public final class NHCapabilities {

    private NHCapabilities() {
    }

    @SubscribeEvent
    public static void register(RegisterCapabilitiesEvent event) {
        event.registerItem(
                Capabilities.EnergyStorage.ITEM,
                (stack, context) -> new IEnergyStorage() {
                    @Override
                    public int receiveEnergy(int maxReceive, boolean simulate) {
                        return CargoDroneLightItem.insert(stack, maxReceive, simulate);
                    }

                    @Override
                    public int extractEnergy(int maxExtract, boolean simulate) {
                        return CargoDroneLightItem.extract(stack, maxExtract, simulate);
                    }

                    @Override
                    public int getEnergyStored() {
                        return CargoDroneLightItem.getEnergy(stack);
                    }

                    @Override
                    public int getMaxEnergyStored() {
                        return CargoDroneLightItem.CAPACITY;
                    }

                    @Override
                    public boolean canExtract() {
                        return true;
                    }

                    @Override
                    public boolean canReceive() {
                        return true;
                    }
                },
                NHItems.CARGO_DRONE_LIGHT.get()
        );

        // 电动钻头 ×2（2026-12-13）：电量条走标准 FE 能力，任意充能设备可续电。
        // 1 次可挖电量 = 1000 FE；capacity = chargeUses × 1000。
        event.registerItem(Capabilities.EnergyStorage.ITEM,
                (stack, context) -> new IEnergyStorage() {
                    @Override public int receiveEnergy(int maxReceive, boolean simulate) {
                        return ElectricDrillItem.receiveFE(stack, maxReceive, simulate);
                    }
                    @Override public int extractEnergy(int maxExtract, boolean simulate) {
                        return ElectricDrillItem.extractFE(stack, maxExtract, simulate);
                    }
                    @Override public int getEnergyStored() {
                        return ElectricDrillItem.getFEStored(stack);
                    }
                    @Override public int getMaxEnergyStored() {
                        return ElectricDrillItem.getFECapacity(stack);
                    }
                    @Override public boolean canExtract() { return false; }
                    @Override public boolean canReceive() { return true; }
                },
                NHItems.BASIC_ELECTRIC_DRILL.get(), NHItems.ADVANCED_ELECTRIC_DRILL.get()
        );

        // 电动链锯 ×2（2026-12-13）：电量条走标准 FE 能力，1 次可挖电量 = 1 FE。
        event.registerItem(Capabilities.EnergyStorage.ITEM,
                (stack, context) -> new IEnergyStorage() {
                    @Override public int receiveEnergy(int maxReceive, boolean simulate) {
                        return ElectricChainsawItem.receiveFE(stack, maxReceive, simulate);
                    }
                    @Override public int extractEnergy(int maxExtract, boolean simulate) {
                        return ElectricChainsawItem.extractFE(stack, maxExtract, simulate);
                    }
                    @Override public int getEnergyStored() {
                        return ElectricChainsawItem.getFEStored(stack);
                    }
                    @Override public int getMaxEnergyStored() {
                        return ElectricChainsawItem.getFECapacity(stack);
                    }
                    @Override public boolean canExtract() { return false; }
                    @Override public boolean canReceive() { return true; }
                },
                NHItems.BASIC_ELECTRIC_CHAINSAW.get(), NHItems.ADVANCED_ELECTRIC_CHAINSAW.get()
        );

        // 电动扳手（2026-12-27）：电量走标准 FE 能力（1 次 = 1 FE，满 29400 FE），可被任意充能设备续电。
        event.registerItem(Capabilities.EnergyStorage.ITEM,
                (stack, context) -> new IEnergyStorage() {
                    @Override public int receiveEnergy(int maxReceive, boolean simulate) {
                        return ElectricWrenchItem.receiveFE(stack, maxReceive, simulate);
                    }
                    @Override public int extractEnergy(int maxExtract, boolean simulate) {
                        return ElectricWrenchItem.extractFE(stack, maxExtract, simulate);
                    }
                    @Override public int getEnergyStored() {
                        return ElectricWrenchItem.getFEStored(stack);
                    }
                    @Override public int getMaxEnergyStored() {
                        return ElectricWrenchItem.getFECapacity(stack);
                    }
                    @Override public boolean canExtract() { return false; }
                    @Override public boolean canReceive() { return true; }
                },
                NHItems.ELECTRIC_WRENCH.get()
        );

        // 电动剪线钳（2026-12-27）：电量走标准 FE 能力（1 次 = 1 FE，满 29400 FE），可被任意充能设备续电。
        event.registerItem(Capabilities.EnergyStorage.ITEM,
                (stack, context) -> new IEnergyStorage() {
                    @Override public int receiveEnergy(int maxReceive, boolean simulate) {
                        return ElectricWireCutterItem.receiveFE(stack, maxReceive, simulate);
                    }
                    @Override public int extractEnergy(int maxExtract, boolean simulate) {
                        return ElectricWireCutterItem.extractFE(stack, maxExtract, simulate);
                    }
                    @Override public int getEnergyStored() {
                        return ElectricWireCutterItem.getFEStored(stack);
                    }
                    @Override public int getMaxEnergyStored() {
                        return ElectricWireCutterItem.getFECapacity(stack);
                    }
                    @Override public boolean canExtract() { return false; }
                    @Override public boolean canReceive() { return true; }
                },
                NHItems.ELECTRIC_WIRE_CUTTER.get()
        );

        // 移动电池 ×2（2026-12-13）：标准 FE 存储，可被充能设备补电，也可被外部取出。
        // 背包自动给工具充电的逻辑在 MobileBatteryItem.inventoryTick（不走 capability）。
        event.registerItem(Capabilities.EnergyStorage.ITEM,
                (stack, context) -> new IEnergyStorage() {
                    @Override public int receiveEnergy(int maxReceive, boolean simulate) {
                        return MobileBatteryItem.insert(stack, maxReceive, simulate);
                    }
                    @Override public int extractEnergy(int maxExtract, boolean simulate) {
                        return MobileBatteryItem.extract(stack, maxExtract, simulate);
                    }
                    @Override public int getEnergyStored() {
                        return MobileBatteryItem.getEnergy(stack);
                    }
                    @Override public int getMaxEnergyStored() {
                        return stack.getItem() instanceof MobileBatteryItem b ? b.capacity() : 0;
                    }
                    @Override public boolean canExtract() { return true; }
                    @Override public boolean canReceive() { return true; }
                },
                NHItems.SMALL_MOBILE_BATTERY.get(), NHItems.MEDIUM_MOBILE_BATTERY.get(),
                NHItems.LARGE_MOBILE_BATTERY.get(), NHItems.ENERGY_ORB.get()
        );

        // 电极成型机：物品 / 能量 / 流体三件套，四个面都暴露（单方块机器，没有「正面才通」的讲究）
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK,
                NHBlockEntities.ELECTRODE_PRESS.get(), (press, side) -> press.items());
        event.registerBlockEntity(Capabilities.EnergyStorage.BLOCK,
                NHBlockEntities.ELECTRODE_PRESS.get(), (press, side) -> press.energy());
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK,
                NHBlockEntities.ELECTRODE_PRESS.get(), (press, side) -> press.tank());

        // 水冰熔水器：水冰槽 + 能量 + 出水罐
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK,
                NHBlockEntities.ICE_MELTER.get(), (melter, side) -> melter.items());
        event.registerBlockEntity(Capabilities.EnergyStorage.BLOCK,
                NHBlockEntities.ICE_MELTER.get(), (melter, side) -> melter.energy());
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK,
                NHBlockEntities.ICE_MELTER.get(), (melter, side) -> melter.tank());

        // 精英水冰熔水器：4 路并行输入槽 + 高压能量 + 32,000 mB 出水罐
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK,
                NHBlockEntities.ELITE_ICE_MELTER.get(), (melter, side) -> melter.items());
        event.registerBlockEntity(Capabilities.EnergyStorage.BLOCK,
                NHBlockEntities.ELITE_ICE_MELTER.get(), (melter, side) -> melter.energy());
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK,
                NHBlockEntities.ELITE_ICE_MELTER.get(), (melter, side) -> melter.tank());

        // 基础流体固化机（COREMOD 自包含实现，无条件注册能力；
        // UNBOUND 侧强转原版 BE 的 ModCapabilities.register 已由 MIXIN 取消）
        var solidifier = NhFluidSolidifierRegistry.SOLIDIFIER_BE.get();
        // 2026-12-25 修复：不再 InvWrapper(be) 暴露全部容器（管道能把模具吸走/往输出槽塞东西）；
        // 只暴露产物槽且只允许抽出（模具槽 GUI 专用，产物背面自动外推）。
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, solidifier,
                (be, side) -> be.itemHandler());
        event.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, solidifier, (be, side) -> be);
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK, solidifier, (be, side) -> be);
        event.registerBlockEntity(mekanism.common.capabilities.Capabilities.CHEMICAL.block(),
                solidifier, (be, side) -> be);
    }
}
