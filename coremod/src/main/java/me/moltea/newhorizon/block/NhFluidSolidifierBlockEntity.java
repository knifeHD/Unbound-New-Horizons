package me.moltea.newhorizon.block;

import java.util.List;

import mekanism.api.Action;
import mekanism.api.MekanismAPI;

import mekanism.api.chemical.Chemical;
import mekanism.api.chemical.ChemicalStack;
import mekanism.api.chemical.IChemicalHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;


import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemHandlerHelper;

import me.moltea.newhorizon.menu.NhFluidSolidifierMenu;
import me.moltea.newhorizon.registry.NhFluidSolidifierRegistry;

/**
 * 基础流体固化机逻辑（COREMOD 自包含，零 {@code me.moltea.unbound.*} 依赖）。
 *
 * <p><b>老存档兼容</b>：ID 保持 {@code unbound:fluid_solidifier}；NBT 逐字段对齐
 * {@code Items}（ContainerHelper）、{@code energy}、{@code progress}、{@code fluid}、
 * {@code chemical}、{@code amount}、{@code sides}（忽略不存在的面配置，改为背面自动弹出）。
 *
 * <p><b>修复</b>：① 按「流体/化学品 ID + 模具 ID」双匹配（原版忽略模具导致同流体多配方卡死）；
 * ② 化学品可抽出（原版 extractChemical 恒空，灌错即永久卡死）；③ 输出槽固定从背面自动弹出。
 */
public class NhFluidSolidifierBlockEntity extends BlockEntity
        implements net.minecraft.world.Container, MenuProvider,
                   IFluidHandler, IChemicalHandler, IEnergyStorage {

    public static final int MOLD = 0;
    public static final int OUTPUT = 1;
    public static final int FLUID_CAPACITY = 8000;
    public static final int ENERGY_CAPACITY = 40000;
    public static final int ENERGY_RECEIVE = 1024;

    public enum Kind { FLUID, CHEMICAL }

    public record Solidify(Kind kind, String id, String mold, String output,
                           int count, int amount, int ticks, int energy) {
    }

    /** 11 条原版配方 1:1 迁移（配方 ID 全部为数据包 ID，不依赖 unbound Java 类）。 */
    public static final List<Solidify> RECIPES = List.of(
            new Solidify(Kind.CHEMICAL, "unbound:tetrafluoroethylene", "kubejs:rod_mold",
                    "kubejs:tetrafluoroethylene_rod", 1, 100, 100, 120),
            new Solidify(Kind.CHEMICAL, "unbound:tetrafluoroethylene", "immersiveengineering:mold_plate",
                    "kubejs:tetrafluoroethylene_sheet", 1, 200, 200, 120),
            new Solidify(Kind.FLUID, "kubejs:molten_nylon", "", "kubejs:nylon_6", 1, 200, 120, 120),
            new Solidify(Kind.FLUID, "kubejs:molten_optical_glass", "", "unbound:optical_glass", 1, 250, 160, 120),
            new Solidify(Kind.FLUID, "kubejs:molten_bakelite", "immersiveengineering:mold_plate",
                    "kubejs:bakelite_sheet", 1, 250, 120, 120),
            new Solidify(Kind.FLUID, "kubejs:molten_polyethylene", "immersiveengineering:mold_plate",
                    "kubejs:polyethylene_sheet", 1, 500, 120, 120),
            new Solidify(Kind.FLUID, "kubejs:liquid_rubber", "immersiveengineering:mold_plate",
                    "kubejs:rubber_sheet", 1, 250, 120, 120),
            new Solidify(Kind.FLUID, "kubejs:molten_bakelite", "kubejs:cutter_grip_mold",
                    "new_horizoncore:grip_bakelite", 1, 250, 120, 120),
            new Solidify(Kind.FLUID, "kubejs:liquid_rubber", "kubejs:cutter_grip_mold",
                    "new_horizoncore:grip_rubber", 1, 250, 120, 120),
            new Solidify(Kind.CHEMICAL, "unbound:tetrafluoroethylene", "kubejs:cutter_grip_mold",
                    "new_horizoncore:grip_ptfe", 1, 100, 100, 120),
            new Solidify(Kind.FLUID, "modernfoundry:molten_ender", "", "minecraft:ender_pearl", 3, 1000, 120, 120)
    );

    private final NonNullList<ItemStack> items = NonNullList.withSize(2, ItemStack.EMPTY);
    private FluidStack fluid = FluidStack.EMPTY;
    private ChemicalStack chemical = ChemicalStack.EMPTY;
    private int energy;
    private int progress;
    private int state; // 0 缺电 1 运行 2 缺模具 3 无料 4 输出满 5 无效料
    /** 当前正在进行的配方键（配方变化时重置进度；2026-12-25 重建修复）。 */
    private String activeRecipeKey = "";

    public NhFluidSolidifierBlockEntity(BlockPos pos, BlockState state) {
        super(NhFluidSolidifierRegistry.SOLIDIFIER_BE.get(), pos, state);
    }

    public NonNullList<ItemStack> items() {
        return items;
    }

    // ── Container ────────────────────────────────────────────────────────────
    @Override public int getContainerSize() { return items.size(); }
    @Override public ItemStack getItem(int slot) { return items.get(slot); }
    @Override public boolean isEmpty() { return items.stream().allMatch(ItemStack::isEmpty); }
    @Override public ItemStack removeItem(int slot, int count) {
        ItemStack r = net.minecraft.world.ContainerHelper.removeItem(items, slot, count);
        if (!r.isEmpty()) setChanged();
        return r;
    }
    @Override public ItemStack removeItemNoUpdate(int slot) {
        ItemStack r = net.minecraft.world.ContainerHelper.takeItem(items, slot);
        if (!r.isEmpty()) setChanged();
        return r;
    }
    @Override public void setItem(int slot, ItemStack stack) {
        items.set(slot, stack);
        setChanged();
    }
    @Override public void clearContent() {
        items.clear();
        setChanged();
    }
    @Override public void setChanged() { super.setChanged(); }

    /** 模具槽只收模具；输出槽只由机器产出（禁止手动/管道塞入）。 */
    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        return slot == MOLD && isMold(stack);
    }

    /** 破坏方块时掉落模具与输出槽物品（不让内容物凭空消失）。 */
    public void dropContents(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos) {
        if (level == null || level.isClientSide) {
            return;
        }
        for (ItemStack st : items) {
            if (st != null && !st.isEmpty()) {
                net.minecraft.world.level.block.Block.popResource(level, pos, st.copy());
            }
        }
        items.clear();
        setChanged();
    }

    /**
     * 自动化物品能力（2026-12-25 修复）：只暴露产物槽（可抽出、不可插入）。
     * 模具槽是 GUI 专用（同高级固化机），防止管道把模具吸走或往输出槽塞东西。
     */
    public IItemHandler itemHandler() {
        return new IItemHandler() {
            @Override public int getSlots() { return 1; }
            @Override public ItemStack getStackInSlot(int slot) {
                return items.get(OUTPUT).copy();
            }
            @Override public ItemStack insertItem(int slot, ItemStack stack, boolean simulate) {
                return stack;
            }
            @Override public ItemStack extractItem(int slot, int amount, boolean simulate) {
                ItemStack cur = items.get(OUTPUT);
                if (cur.isEmpty() || amount <= 0) {
                    return ItemStack.EMPTY;
                }
                int n = Math.min(amount, cur.getCount());
                ItemStack out = cur.copyWithCount(n);
                if (!simulate) {
                    cur.shrink(n);
                    if (cur.isEmpty()) {
                        items.set(OUTPUT, ItemStack.EMPTY);
                    }
                    setChanged();
                }
                return out;
            }
            @Override public int getSlotLimit(int slot) { return 64; }
            @Override public boolean isItemValid(int slot, ItemStack stack) { return false; }
        };
    }
    @Override public boolean stillValid(Player player) {
        return level != null && level.getBlockEntity(worldPosition) == this
                && player.distanceToSqr(worldPosition.getX() + 0.5, worldPosition.getY() + 0.5,
                        worldPosition.getZ() + 0.5) <= 64.0;
    }

    public int state() {
        return state;
    }

    public int progress() {
        return progress;
    }

    public int stored() {
        return !chemical.isEmpty() ? (int) Math.min(Integer.MAX_VALUE, chemical.getAmount()) : fluid.getAmount();
    }

    /** 0=空 1=有流体 2=有化学品（GUI 液槽显示用）。 */
    public int sourceKind() {
        return !chemical.isEmpty() ? 2 : (!fluid.isEmpty() ? 1 : 0);
    }

    /** 当前流体 raw registry id；无流体返回 -1（GUI 同步用）。 */
    public int fluidRawId() {
        return fluid.isEmpty() ? -1 : BuiltInRegistries.FLUID.getId(fluid.getFluid());
    }

    /** 当前化学品 raw registry id；无化学品返回 -1（GUI 同步用）。 */
    public int chemicalRawId() {
        return chemical.isEmpty() ? -1 : MekanismAPI.CHEMICAL_REGISTRY.getId(chemical.getChemical());
    }

    public int progressPercent() {
        Solidify r = recipe();
        return r != null && r.ticks() > 0 ? Math.max(0, Math.min(100, progress * 100 / r.ticks())) : 0;
    }

    public static boolean isMold(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        for (Solidify r : RECIPES) {
            if (!r.mold().isEmpty() && r.mold().equals(id)) {
                return true;
            }
        }
        return stack.is(net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ITEM,
                ResourceLocation.fromNamespaceAndPath("unbound", "molds")));
    }

    /** 当前模具槽内物品 ID（空槽返回 ""）。 */
    public String moldId() {
        ItemStack st = items.get(MOLD);
        return st.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(st.getItem()).toString();
    }

    /**
     * 匹配配方（2026-12-25 修复多模具配方 & 缺模具状态）：
     * 先按来源（流体/化学品 ID）筛候选，再优先精确匹配模具；
     * 无精确匹配时：若存在无模具配方则选它（槽里多余模具不阻挡），否则返回候选让上层报「缺模具」。
     * 不再像旧实现那样因模具不符直接返回 null → 状态误报「无效料」且配方永远卡住。
     */
    public Solidify recipe() {
        String mold = moldId();
        java.util.List<Solidify> cands = new java.util.ArrayList<>();
        if (!chemical.isEmpty()) {
            String id = MekanismAPI.CHEMICAL_REGISTRY.getKey(chemical.getChemical()).toString();
            for (Solidify r : RECIPES) {
                if (r.kind() == Kind.CHEMICAL && r.id().equals(id)) {
                    cands.add(r);
                }
            }
        } else if (!fluid.isEmpty()) {
            String id = BuiltInRegistries.FLUID.getKey(fluid.getFluid()).toString();
            for (Solidify r : RECIPES) {
                if (r.kind() == Kind.FLUID && r.id().equals(id)) {
                    cands.add(r);
                }
            }
        }
        if (cands.isEmpty()) {
            return null;
        }
        for (Solidify r : cands) {
            if (r.mold().equals(mold)) {
                return r;
            }
        }
        for (Solidify r : cands) {
            if (r.mold().isEmpty()) {
                return r;
            }
        }
        return cands.get(0);
    }

    /** 当前库存里的原料量（流体 mB 或化学品 mB；空则 0）。 */
    public int sourceAmount() {
        return stored();
    }

    /** 配方所需的模具是否就位（无模具配方恒 true）。 */
    private boolean hasMold(Solidify r) {
        return r.mold().isEmpty() || r.mold().equals(moldId());
    }

    private boolean canOutput(Solidify r) {
        ItemStack out = items.get(OUTPUT);
        if (out.isEmpty()) {
            return true;
        }
        Item item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(r.output()));
        return out.is(item) && out.getCount() + r.count() <= out.getMaxStackSize();
    }

    private void produce(Solidify r) {
        if (r.kind() == Kind.CHEMICAL) {
            chemical.shrink(r.amount());
            if (chemical.getAmount() <= 0L) {
                chemical = ChemicalStack.EMPTY;
            }
        } else {
            fluid.shrink(r.amount());
            if (fluid.getAmount() <= 0) {
                fluid = FluidStack.EMPTY;
            }
        }
        Item item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(r.output()));
        ItemStack out = items.get(OUTPUT);
        if (out.isEmpty()) {
            items.set(OUTPUT, new ItemStack(item, r.count()));
        } else {
            out.grow(r.count());
        }
        setChanged();
    }

    public void serverTick() {
        if (level == null || level.isClientSide()) {
            return;
        }
        Solidify r = recipe();
        int next;
        if (r == null) {
            activeRecipeKey = "";
            // 空仓=无料(3)；有料但来源没有对应配方=无效料(5)。缺模具在下面 hasMold 分支报 2。
            next = (fluid.isEmpty() && chemical.isEmpty()) ? 3 : 5;
            progress = 0;
        } else {
            String key = r.kind() + ":" + r.id() + ":" + r.mold() + ":" + r.output();
            if (!activeRecipeKey.isEmpty() && !activeRecipeKey.equals(key)) {
                progress = 0; // 换配方/换模具：进度清零，防止旧进度加速新配方
            }
            activeRecipeKey = key;
            if (!hasMold(r)) {
                next = 2; progress = 0;
            } else if (sourceAmount() < r.amount()) {
                next = 3; progress = 0; // 料不足不启动、不产出（旧实现会烧掉半份料白给产物）
            } else if (!canOutput(r)) {
                next = 4;
            } else if (energy < r.energy()) {
                next = 0;
            } else {
                energy -= r.energy();
                progress++;
                if (progress >= r.ticks()) {
                    progress = 0;
                    produce(r);
                }
                next = 1;
                setChanged();
            }
        }
        if (next != state) {
            state = next;
            setChanged();
        }
        ejectBack();
    }

    /** 固定背面自动弹出产物（FACING = 正面，背面 = FACING.getOpposite()）。 */
    private void ejectBack() {
        ItemStack out = items.get(OUTPUT);
        if (out.isEmpty() || level == null) {
            return;
        }
        Direction back = getBlockState().getValue(NhFluidSolidifierBlock.FACING).getOpposite();
        BlockPos targetPos = worldPosition.relative(back);
        // 先查能力（不要求目标必须有 BE：有些方块的物品能力不挂在 BE 上）
        IItemHandler handler = level.getCapability(Capabilities.ItemHandler.BLOCK, targetPos, back.getOpposite());
        if (handler != null) {
            ItemStack remain = ItemHandlerHelper.insertItem(handler, out.copy(), false);
            if (remain.getCount() < out.getCount()) {
                out.shrink(out.getCount() - remain.getCount());
                if (out.isEmpty()) {
                    items.set(OUTPUT, ItemStack.EMPTY);
                }
                setChanged();
            }
            return;
        }
        BlockEntity be = level.getBlockEntity(targetPos);
        if (be instanceof Container container) {
            int n = out.getCount();
            ItemStack remain = insertIntoContainer(container, out.copy(), back.getOpposite());
            if (remain.getCount() < n) {
                items.set(OUTPUT, remain.isEmpty() ? ItemStack.EMPTY : remain);
                setChanged();
            }
        }
    }

    private static ItemStack insertIntoContainer(Container container, ItemStack stack, Direction side) {
        if (container instanceof net.minecraft.world.WorldlyContainer w) {
            for (int slot : w.getSlotsForFace(side)) {
                if (w.canPlaceItemThroughFace(slot, stack, side)) {
                    ItemStack cur = container.getItem(slot);
                    if (cur.isEmpty()) {
                        container.setItem(slot, stack.copy());
                        return ItemStack.EMPTY;
                    }
                    if (ItemStack.isSameItemSameComponents(cur, stack)) {
                        int move = Math.min(stack.getCount(), cur.getMaxStackSize() - cur.getCount());
                        if (move > 0) {
                            cur.grow(move);
                            stack.shrink(move);
                            if (stack.isEmpty()) {
                                return ItemStack.EMPTY;
                            }
                        }
                    }
                }
            }
        } else {
            for (int slot = 0; slot < container.getContainerSize(); slot++) {
                ItemStack cur = container.getItem(slot);
                if (cur.isEmpty() && container.canPlaceItem(slot, stack)) {
                    container.setItem(slot, stack.copy());
                    return ItemStack.EMPTY;
                }
                if (ItemStack.isSameItemSameComponents(cur, stack) && container.canPlaceItem(slot, stack)) {
                    int move = Math.min(stack.getCount(), cur.getMaxStackSize() - cur.getCount());
                    if (move > 0) {
                        cur.grow(move);
                        stack.shrink(move);
                        if (stack.isEmpty()) {
                            return ItemStack.EMPTY;
                        }
                    }
                }
            }
        }
        return stack;
    }

    // ── NBT：与老存档逐字段兼容 ─────────────────────────────────────────────
    @Override
    protected void saveAdditional(CompoundTag tag, net.minecraft.core.HolderLookup.Provider reg) {
        super.saveAdditional(tag, reg);
        net.minecraft.world.ContainerHelper.saveAllItems(tag, items, reg);
        tag.putInt("energy", energy);
        tag.putInt("progress", progress);
        if (!chemical.isEmpty()) {
            tag.putString("chemical", MekanismAPI.CHEMICAL_REGISTRY.getKey(chemical.getChemical()).toString());
            tag.putInt("amount", (int) Math.min(FLUID_CAPACITY, chemical.getAmount()));
        } else if (!fluid.isEmpty()) {
            tag.putString("fluid", BuiltInRegistries.FLUID.getKey(fluid.getFluid()).toString());
            tag.putInt("amount", fluid.getAmount());
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, net.minecraft.core.HolderLookup.Provider reg) {
        super.loadAdditional(tag, reg);
        items.clear();
        net.minecraft.world.ContainerHelper.loadAllItems(tag, items, reg);
        energy = tag.getInt("energy");
        progress = tag.getInt("progress");
        fluid = FluidStack.EMPTY;
        chemical = ChemicalStack.EMPTY;
        int amount = tag.getInt("amount");
        String chemId = tag.getString("chemical");
        String fluidId = tag.getString("fluid");
        if (!chemId.isEmpty() && amount > 0) {
            Chemical chem = MekanismAPI.CHEMICAL_REGISTRY.get(ResourceLocation.parse(chemId));
            if (chem != null) {
                chemical = new ChemicalStack(chem, Math.min(amount, FLUID_CAPACITY));
            }
        } else if (!fluidId.isEmpty() && amount > 0) {
            Fluid f = BuiltInRegistries.FLUID.get(ResourceLocation.parse(fluidId));
            if (f != null && f != Fluids.EMPTY) {
                fluid = new FluidStack(f, Math.min(amount, FLUID_CAPACITY));
            }
        }
        state = 0;
        activeRecipeKey = "";
    }

    // ── IFluidHandler ────────────────────────────────────────────────────────
    @Override public int getTanks() { return 1; }
    @Override public FluidStack getFluidInTank(int t) { return fluid; }
    @Override public int getTankCapacity(int t) { return FLUID_CAPACITY; }
    @Override public boolean isFluidValid(int t, FluidStack stack) { return !stack.isEmpty() && chemical.isEmpty(); }

    @Override
    public int fill(FluidStack incoming, FluidAction action) {
        if (incoming.isEmpty() || !chemical.isEmpty()) {
            return 0;
        }
        if (!fluid.isEmpty() && !FluidStack.isSameFluidSameComponents(fluid, incoming)) {
            return 0;
        }
        int n = Math.min(FLUID_CAPACITY - fluid.getAmount(), incoming.getAmount());
        if (n <= 0) {
            return 0;
        }
        if (action.execute()) {
            if (fluid.isEmpty()) {
                fluid = incoming.copyWithAmount(n);
            } else {
                fluid.grow(n);
            }
            setChanged();
        }
        return n;
    }

    @Override public FluidStack drain(FluidStack stack, FluidAction action) {
        return !stack.isEmpty() && !fluid.isEmpty() && FluidStack.isSameFluidSameComponents(fluid, stack)
                ? drain(stack.getAmount(), action) : FluidStack.EMPTY;
    }

    @Override
    public FluidStack drain(int maxDrain, FluidAction action) {
        if (maxDrain <= 0 || fluid.isEmpty()) {
            return FluidStack.EMPTY;
        }
        int n = Math.min(maxDrain, fluid.getAmount());
        FluidStack out = fluid.copyWithAmount(n);
        if (action.execute()) {
            fluid.shrink(n);
            if (fluid.getAmount() <= 0) {
                fluid = FluidStack.EMPTY;
            }
            setChanged();
        }
        return out;
    }

    // ── IChemicalHandler ─────────────────────────────────────────────────────
    @Override public int getChemicalTanks() { return 1; }
    @Override public ChemicalStack getChemicalInTank(int t) { return chemical; }
    @Override public long getChemicalTankCapacity(int t) { return FLUID_CAPACITY; }

    @Override
    public void setChemicalInTank(int t, ChemicalStack stack) {
        chemical = stack != null && !stack.isEmpty()
                ? stack.copyWithAmount(Math.min(stack.getAmount(), FLUID_CAPACITY)) : ChemicalStack.EMPTY;
        setChanged();
    }

    @Override
    public boolean isValid(int t, ChemicalStack stack) {
        return stack != null && !stack.isEmpty() && fluid.isEmpty()
                && (chemical.isEmpty() || chemical.getChemical() == stack.getChemical());
    }

    @Override
    public ChemicalStack insertChemical(int t, ChemicalStack stack, Action action) {
        if (stack == null || stack.isEmpty() || !isValid(t, stack)) {
            return stack == null ? ChemicalStack.EMPTY : stack;
        }
        long n = Math.min(FLUID_CAPACITY - chemical.getAmount(), stack.getAmount());
        if (n <= 0) {
            return stack;
        }
        if (action.execute()) {
            if (chemical.isEmpty()) {
                chemical = stack.copyWithAmount(n);
            } else {
                chemical.grow(n);
            }
            setChanged();
        }
        return stack.copyWithAmount(stack.getAmount() - n);
    }

    /** 修复 2：允许抽出化学品，避免灌错料后永久卡死。 */
    @Override
    public ChemicalStack extractChemical(int t, long amount, Action action) {
        if (chemical.isEmpty() || amount <= 0L) {
            return ChemicalStack.EMPTY;
        }
        long n = Math.min(amount, chemical.getAmount());
        ChemicalStack out = chemical.copyWithAmount(n);
        if (action.execute()) {
            chemical.shrink(n);
            if (chemical.getAmount() <= 0L) {
                chemical = ChemicalStack.EMPTY;
            }
            setChanged();
        }
        return out;
    }

    // ── IEnergyStorage ───────────────────────────────────────────────────────
    @Override
    public int receiveEnergy(int maxReceive, boolean simulate) {
        if (maxReceive <= 0) {
            return 0;
        }
        int n = Math.min(Math.min(maxReceive, ENERGY_RECEIVE), ENERGY_CAPACITY - energy);
        if (n <= 0) {
            return 0;
        }
        if (!simulate) {
            energy += n;
            setChanged();
        }
        return n;
    }

    @Override public int extractEnergy(int maxExtract, boolean simulate) { return 0; }
    @Override public int getEnergyStored() { return energy; }
    @Override public int getMaxEnergyStored() { return ENERGY_CAPACITY; }
    @Override public boolean canExtract() { return false; }
    @Override public boolean canReceive() { return true; }

    // ── Menu ───────────────────────────────────────────────────────────────

    @Override
    public Component getDisplayName() {
        return Component.translatable("block.unbound.fluid_solidifier");
    }

    @Override
    public AbstractContainerMenu createMenu(int id, Inventory inv, Player player) {
        return new NhFluidSolidifierMenu(id, inv, this);
    }
}
