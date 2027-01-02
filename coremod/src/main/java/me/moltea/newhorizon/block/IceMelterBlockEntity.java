package me.moltea.newhorizon.block;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

import me.moltea.newhorizon.menu.EliteIceMelterMenu;
import me.moltea.newhorizon.menu.IceMelterMenu;
import me.moltea.newhorizon.registry.NHBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.energy.EnergyStorage;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;
import net.neoforged.neoforge.items.ItemStackHandler;

/**
 * 水冰熔水器 {@code ice_melter} 与其精英并行档 {@code elite_ice_melter} 的方块实体。
 *
 * <p><b>配方形状</b>：冰方块 + FE → <b>流体输出</b>（水或 KubeJS 融水）；没有物品产出，
 * 罐子既是缓冲也是「产出位置」（界面里罐子画在箭头右边，管道从罐子抽液）。
 *
 * <p><b>档位参数化（2026-12-28 HV 批量制作方案）</b>：基础与精英共用同一套骨架，只切 {@link Tier}：
 * <ul>
 *   <li>{@link Tier#BASIC}：40,000 FE / 512 FE·t⁻¹ 接收、512 FE/t·路、100t、8,000 mB、1 路，
 *       保持原版行为（3 种水冰 → 水，无电路）。</li>
 *   <li>{@link Tier#ELITE}：600,000 FE / 20,480 FE·t⁻¹ 接收、<b>1408 FE/t·路</b>（HV 平均功率）、
 *       70t（工时缩短 30%）、32,000 mB、<b>4 路并行</b>（2×2 输入槽，各自独立进度），
 *       <b>加入编程电路 0~8</b>：0 = 未选电路不运行，1~8 = 只跑对应编号配方。</li>
 * </ul>
 * 老存档 NBT 完全兼容：新增的 Lanes / programmed_circuit 读不到时按单路 / 0 号初始化。
 */
public class IceMelterBlockEntity extends BlockEntity implements MenuProvider {

    /** 档位参数（精英档按 2026-12-28 用户定稿的 HV 平均功率 1408 FE/t）。 */
    public enum Tier {
        BASIC(40_000, 512, 100, 512, 8_000, 1),
        ELITE(600_000, 20_480, 70, 1408, 32_000, 4);

        public final int energyCapacity;
        public final int energyReceive;
        public final int meltTicks;
        public final int fePerTick;
        public final int tankCapacity;
        public final int lanes;

        Tier(int energyCapacity, int energyReceive, int meltTicks, int fePerTick, int tankCapacity, int lanes) {
            this.energyCapacity = energyCapacity;
            this.energyReceive = energyReceive;
            this.meltTicks = meltTicks;
            this.fePerTick = fePerTick;
            this.tankCapacity = tankCapacity;
            this.lanes = lanes;
        }
    }

    /**
     * 精英档编程电路配方（2026-12-28 用户定稿）。
     *
     * <p>1~3 为原有水冰→水；4~5 为火星冰川冰→KubeJS 融水；
     * 6~8 为三种水冰→KubeJS 融水（低一档出水量）。工时/功率统一 70t / 1408 FE·t⁻¹·路。</p>
     */
    public record MeltRecipe(int circuit, String inputId, Fluid fluid, int amount) {
    }

    /** 电路最大编号（0 = 未选电路不运行）。 */
    public static final int CIRCUIT_MAX = 8;
    /** 与 MBD2 / LTX 同名的电路 NBT 键。 */
    public static final String CIRCUIT_NBT_KEY = "programmed_circuit";

    private static volatile List<MeltRecipe> eliteRecipeList;
    private static volatile Map<Integer, MeltRecipe> eliteRecipeByCircuit;
    private static volatile Fluid meltwaterFluid;

    /** KubeJS 注册的融水流体 {@code kubejs:meltwater}。 */
    public static Fluid meltwater() {
        Fluid f = meltwaterFluid;
        if (f == null || f == Fluids.EMPTY) {
            f = BuiltInRegistries.FLUID.get(ResourceLocation.parse("kubejs:meltwater"));
            if (f != Fluids.EMPTY) {
                meltwaterFluid = f;
            }
        }
        return f;
    }

    public static List<MeltRecipe> eliteRecipes() {
        List<MeltRecipe> list = eliteRecipeList;
        if (list == null) {
            Fluid melt = meltwater();
            list = List.of(
                    new MeltRecipe(1, "kubejs:water_ice", Fluids.WATER, 1000),
                    new MeltRecipe(2, "kubejs:mid_water_ice", Fluids.WATER, 1500),
                    new MeltRecipe(3, "kubejs:deep_water_ice", Fluids.WATER, 2000),
                    new MeltRecipe(4, "kubejs:mars_glacier_ice", melt, 1000),
                    new MeltRecipe(5, "kubejs:mars_glacier_ice_deep", melt, 2000),
                    new MeltRecipe(6, "kubejs:water_ice", melt, 500),
                    new MeltRecipe(7, "kubejs:mid_water_ice", melt, 1000),
                    new MeltRecipe(8, "kubejs:deep_water_ice", melt, 1500));
            eliteRecipeList = list;
        }
        return list;
    }

    /** 按电路编号取精英配方；0 或越界返回 null（不运行）。 */
    @Nullable
    public static MeltRecipe recipeForCircuit(int circuit) {
        Map<Integer, MeltRecipe> map = eliteRecipeByCircuit;
        if (map == null) {
            java.util.Map<Integer, MeltRecipe> tmp = new java.util.HashMap<>();
            for (MeltRecipe r : eliteRecipes()) {
                tmp.put(r.circuit(), r);
            }
            eliteRecipeByCircuit = map = tmp;
        }
        return map.get(circuit);
    }

    // ── 槽位 ────────────────────────────────────────────────────────────────
    /** 基础档唯一水冰输入槽。 */
    public static final int SLOT_INPUT = 0;
    /** 基础档槽数（精英档由 {@link Tier#lanes} 决定）。 */
    public static final int SLOT_COUNT = 1;

    /** 冰方块标签：三种水冰 + 两种火星冰川冰。 */
    public static final TagKey<net.minecraft.world.item.Item> WATER_ICE =
            TagKey.create(Registries.ITEM,
                    ResourceLocation.fromNamespaceAndPath("new_horizoncore", "water_ice"));

    // ── 基础档配方常量 ──────────────────────────────────────────────────────
    public static final int MELT_TICKS = Tier.BASIC.meltTicks;
    public static final int FE_PER_TICK = Tier.BASIC.fePerTick;
    public static final int WATER_SURFACE = 1000;
    public static final int WATER_MID = 1500;
    public static final int WATER_DEEP = 2000;

    /** 基础档：三种水冰方块物品 id → 出水量（mB，水）。 */
    private static final Map<String, Integer> WATER_YIELD = Map.of(
            "kubejs:water_ice", WATER_SURFACE,
            "kubejs:mid_water_ice", WATER_MID,
            "kubejs:deep_water_ice", WATER_DEEP);

    public static int waterYield(ItemStack stack) {
        if (stack.isEmpty()) {
            return 0;
        }
        return WATER_YIELD.getOrDefault(
                BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), 0);
    }

    // ── 数据槽下标（Menu / Screen 共用；0..11 与原版一致）─────────────────────
    public static final int DATA_ENERGY = 0;
    public static final int DATA_ENERGY_CAP = 1;
    public static final int DATA_FLUID = 2;
    public static final int DATA_FLUID_CAP = 3;
    public static final int DATA_PROGRESS = 4;
    public static final int DATA_MAX_PROGRESS = 5;
    public static final int DATA_STATE = 6;
    public static final int DATA_ACTIVE_LANES = 7;
    public static final int DATA_LANE0 = 8;
    public static final int DATA_LANE1 = 9;
    public static final int DATA_LANE2 = 10;
    public static final int DATA_LANE3 = 11;
    /** 当前编程电路编号（0~8；仅精英档使用）。 */
    public static final int DATA_CIRCUIT = 12;
    /** 罐内流体种类：0 = 水 / 空，1 = 融水（GUI 据此换色）。 */
    public static final int DATA_FLUID_KIND = 13;
    /** 电量与容量的高 16 位（避免 ContainerData 16-bit short 超过 32,767 时溢出为负数）。 */
    public static final int DATA_ENERGY_HIGH = 14;
    public static final int DATA_ENERGY_CAP_HIGH = 15;
    public static final int DATA_SIZE = 16;

    // ── 状态 ────────────────────────────────────────────────────────────────
    public static final int STATE_IDLE = 0;
    public static final int STATE_WORKING = 1;
    public static final int STATE_NO_POWER = 2;
    public static final int STATE_NO_INPUT = 3;
    public static final int STATE_OUTPUT_FULL = 4;      // 罐满
    public static final int STATE_NO_CIRCUIT = 5;       // 精英档未选电路
    public static final int STATE_WRONG_INPUT = 6;      // 输入与电路编号配方不匹配
    public static final int STATE_FLUID_MISMATCH = 7;   // 罐内流体与当前配方产物不同

    protected final Tier tier;
    private final ItemStackHandler items;
    private final Buffer energy;
    private final FluidTank tank;
    private final int[] progress;

    private int fluidAmount;
    private int fluidKind;
    private int circuit;
    private int state = STATE_IDLE;
    private int clientEnergyLow;
    private int clientEnergyHigh;

    private final ContainerData data = new ContainerData() {
        @Override
        public int get(int index) {
            return switch (index) {
                case DATA_ENERGY -> energy.getEnergyStored() & 0xFFFF;
                case DATA_ENERGY_HIGH -> (energy.getEnergyStored() >>> 16) & 0xFFFF;
                case DATA_ENERGY_CAP -> energy.getMaxEnergyStored() & 0xFFFF;
                case DATA_ENERGY_CAP_HIGH -> (energy.getMaxEnergyStored() >>> 16) & 0xFFFF;
                case DATA_FLUID -> fluidAmount;
                case DATA_FLUID_CAP -> tank.getCapacity();
                case DATA_PROGRESS -> maxLaneProgress();
                case DATA_MAX_PROGRESS -> tier.meltTicks;
                case DATA_STATE -> state;
                case DATA_ACTIVE_LANES -> activeLanes();
                case DATA_LANE0 -> laneProgress(0);
                case DATA_LANE1 -> laneProgress(1);
                case DATA_LANE2 -> laneProgress(2);
                case DATA_LANE3 -> laneProgress(3);
                case DATA_CIRCUIT -> circuit;
                case DATA_FLUID_KIND -> fluidKind;
                default -> 0;
            };
        }

        @Override
        public void set(int index, int value) {
            switch (index) {
                case DATA_ENERGY -> {
                    clientEnergyLow = value & 0xFFFF;
                    energy.setStored((clientEnergyHigh << 16) | clientEnergyLow);
                }
                case DATA_ENERGY_HIGH -> {
                    clientEnergyHigh = value & 0xFFFF;
                    energy.setStored((clientEnergyHigh << 16) | clientEnergyLow);
                }
                case DATA_FLUID -> fluidAmount = value;
                case DATA_PROGRESS -> setAllLaneProgress(value);
                case DATA_STATE -> state = value;
                case DATA_LANE0, DATA_LANE1, DATA_LANE2, DATA_LANE3 ->
                        progress[index - DATA_LANE0] = value;
                case DATA_CIRCUIT -> circuit = Mth.clamp(value, 0, CIRCUIT_MAX);
                case DATA_FLUID_KIND -> fluidKind = value;
                default -> {
                }
            }
        }

        @Override
        public int getCount() {
            return DATA_SIZE;
        }
    };

    public IceMelterBlockEntity(BlockPos pos, BlockState state) {
        this(pos, state, Tier.BASIC, NHBlockEntities.ICE_MELTER.get());
    }

    protected IceMelterBlockEntity(BlockPos pos, BlockState state, Tier tier, BlockEntityType<?> type) {
        super(type, pos, state);
        this.tier = tier;
        this.items = new ItemStackHandler(tier.lanes) {
            @Override
            protected void onContentsChanged(int slot) {
                setChanged();
            }

            @Override
            public boolean isItemValid(int slot, ItemStack stack) {
                return stack.is(WATER_ICE);
            }
        };
        this.energy = new Buffer(tier.energyCapacity, tier.energyReceive);
        this.tank = new FluidTank(tier.tankCapacity,
                stack -> stack.is(Fluids.WATER) || stack.is(meltwater())) {
            @Override
            protected void onContentsChanged() {
                fluidAmount = getFluidAmount();
                fluidKind = isMeltwater(getFluid()) ? 1 : 0;
                setChanged();
            }
        };
        this.progress = new int[tier.lanes];
    }

    public Tier tier() {
        return tier;
    }

    /** 当前编程电路号（0~8；基础档恒为 0 且不参与判定）。 */
    public int circuit() {
        return circuit;
    }

    /** 点击电路选号面板 / 收到选号包时调用；切号会清空各路进度，避免跨配方串进度。 */
    public void setCircuit(int value) {
        if (tier != Tier.ELITE) {
            return;
        }
        int v = Mth.clamp(value, 0, CIRCUIT_MAX);
        if (v != circuit) {
            circuit = v;
            Arrays.fill(progress, 0);
            setChanged();
        }
    }

    private static boolean isMeltwater(FluidStack stack) {
        Fluid melt = meltwater();
        return !stack.isEmpty() && melt != Fluids.EMPTY && stack.is(melt);
    }

    private int laneProgress(int lane) {
        return lane < progress.length ? progress[lane] : 0;
    }

    private void setAllLaneProgress(int value) {
        for (int i = 0; i < progress.length; i++) {
            progress[i] = value;
        }
    }

    private int maxLaneProgress() {
        int max = 0;
        for (int p : progress) {
            max = Math.max(max, p);
        }
        return max;
    }

    private int activeLanes() {
        int n = 0;
        for (int p : progress) {
            if (p > 0) {
                n++;
            }
        }
        return n;
    }

    // ── 对外暴露 ────────────────────────────────────────────────────────────
    public ItemStackHandler items() {
        return items;
    }

    public EnergyStorage energy() {
        return energy;
    }

    public FluidTank tank() {
        return tank;
    }

    public ContainerData data() {
        return data;
    }

    /**
     * 服务端 tick —— 冰 → 水 / 融水配方。
     *
     * <p>基础档沿用三档水冰→水；精英档按 {@link #circuit} 取 1~8 号配方，
     * 输入物品必须与配方完全一致、罐内已有流体必须同种类，4 路独立推进，
     * 吞吐受总进电上限（20,480 FE/t）、储能与罐容量约束。</p>
     */
    public void serverTick() {
        if (level == null || level.isClientSide) {
            return;
        }
        MeltRecipe recipe = null;
        if (tier == Tier.ELITE) {
            recipe = recipeForCircuit(circuit);
            if (recipe == null) {
                Arrays.fill(progress, 0);
                state = STATE_NO_CIRCUIT;
                return;
            }
        }

        boolean anyWorking = false;
        boolean anyNoPower = false;
        boolean anyFull = false;
        boolean anyInput = false;
        boolean anyWrongInput = false;
        boolean anyFluidMismatch = false;

        for (int lane = 0; lane < tier.lanes; lane++) {
            ItemStack input = items.getStackInSlot(lane);
            if (input.isEmpty()) {
                progress[lane] = 0;
                continue;
            }
            String itemId = BuiltInRegistries.ITEM.getKey(input.getItem()).toString();
            int yield;
            Fluid outFluid;
            if (recipe != null) {
                if (!itemId.equals(recipe.inputId())) {
                    progress[lane] = 0;
                    anyWrongInput = true;
                    continue;
                }
                yield = recipe.amount();
                outFluid = recipe.fluid();
            } else {
                yield = WATER_YIELD.getOrDefault(itemId, 0);
                outFluid = Fluids.WATER;
            }
            if (yield <= 0 || outFluid == Fluids.EMPTY) {
                progress[lane] = 0;
                anyWrongInput = true;
                continue;
            }
            anyInput = true;
            if (!tank.isEmpty() && !tank.getFluid().is(outFluid)) {
                anyFluidMismatch = true;
                progress[lane] = 0;
                continue;
            }
            if (tank.getCapacity() - tank.getFluidAmount() < yield) {
                anyFull = true;
                continue;
            }
            if (energy.extractEnergy(tier.fePerTick, false) < tier.fePerTick) {
                anyNoPower = true;
                continue;
            }
            anyWorking = true;
            progress[lane]++;
            if (progress[lane] >= tier.meltTicks) {
                input.shrink(1);
                if (input.isEmpty()) {
                    items.setStackInSlot(lane, ItemStack.EMPTY);
                }
                tank.fill(new FluidStack(outFluid, yield), IFluidHandler.FluidAction.EXECUTE);
                progress[lane] = 0;
            }
        }

        if (anyWorking) {
            state = STATE_WORKING;
        } else if (anyNoPower) {
            state = STATE_NO_POWER;
        } else if (anyFluidMismatch) {
            state = STATE_FLUID_MISMATCH;
        } else if (anyFull) {
            state = STATE_OUTPUT_FULL;
        } else if (anyWrongInput) {
            state = STATE_WRONG_INPUT;
        } else if (anyInput) {
            state = STATE_IDLE;
        } else {
            state = STATE_NO_INPUT;
            setAllLaneProgress(0);
        }
    }

    public void dropContents() {
        if (level == null) {
            return;
        }
        for (int i = 0; i < items.getSlots(); i++) {
            ItemStack stack = items.getStackInSlot(i);
            if (!stack.isEmpty()) {
                Block.popResource(level, worldPosition, stack);
                items.setStackInSlot(i, ItemStack.EMPTY);
            }
        }
    }

    // ── 存档 ────────────────────────────────────────────────────────────────
    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("Items", items.serializeNBT(registries));
        tag.put("Energy", energy.serializeNBT(registries));
        tag.put("Tank", tank.writeToNBT(registries, new CompoundTag()));
        tag.putIntArray("Lanes", progress);
        tag.putInt("State", state);
        if (tier == Tier.ELITE) {
            tag.putInt(CIRCUIT_NBT_KEY, circuit);
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("Items")) {
            items.deserializeNBT(registries, tag.getCompound("Items"));
        }
        if (tag.contains("Energy")) {
            energy.deserializeNBT(registries, tag.get("Energy"));
        }
        if (tag.contains("Tank")) {
            tank.readFromNBT(registries, tag.getCompound("Tank"));
        }
        fluidAmount = tank.getFluidAmount();
        fluidKind = isMeltwater(tank.getFluid()) ? 1 : 0;
        if (tag.contains("Lanes")) {
            int[] read = tag.getIntArray("Lanes");
            for (int i = 0; i < Math.min(progress.length, read.length); i++) {
                progress[i] = Math.max(0, Math.min(tier.meltTicks, read[i]));
            }
        }
        state = tag.getInt("State");
        circuit = tier == Tier.ELITE && tag.contains(CIRCUIT_NBT_KEY)
                ? Mth.clamp(tag.getInt(CIRCUIT_NBT_KEY), 0, CIRCUIT_MAX)
                : 0;
    }

    // ── 菜单 ────────────────────────────────────────────────────────────────
    @Override
    public Component getDisplayName() {
        return Component.translatable(tier == Tier.ELITE
                ? "block.new_horizoncore.elite_ice_melter"
                : "block.new_horizoncore.ice_melter");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int containerId, Inventory inventory, Player player) {
        return tier == Tier.ELITE
                ? new EliteIceMelterMenu(containerId, inventory, worldPosition)
                : new IceMelterMenu(containerId, inventory, worldPosition);
    }

    /** 带直接写值的储能（客户端从数据槽镜像服务端数值）。 */
    private static final class Buffer extends EnergyStorage {
        Buffer(int capacity, int maxReceive) {
            super(capacity, maxReceive, 0, 0);
        }

        void setStored(int value) {
            this.energy = Math.max(0, Math.min(this.capacity, value));
        }
    }
}
