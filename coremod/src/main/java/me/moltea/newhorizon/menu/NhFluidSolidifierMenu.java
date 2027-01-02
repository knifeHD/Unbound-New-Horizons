package me.moltea.newhorizon.menu;

import me.moltea.newhorizon.block.NhFluidSolidifierBlockEntity;
import me.moltea.newhorizon.registry.NhFluidSolidifierRegistry;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * 基础流体固化机菜单（COREMOD 自包含，零 unbound 依赖）。
 *
 * <p>2026-12-25 重做：槽位对齐高级流体固化机同款布局（176×212 面板），
 * 并且真正把 ContainerData 同步到客户端（旧版 set() 空实现导致客户端进度/电量/液量永远不刷新）。
 */
public class NhFluidSolidifierMenu extends AbstractContainerMenu {

    /** 同步数据下标（ContainerData）。 */
    public static final int DATA_PROGRESS = 0;
    public static final int DATA_STORED = 1;
    public static final int DATA_ENERGY = 2;
    public static final int DATA_STATE = 3;
    public static final int DATA_KIND = 4;
    public static final int DATA_FLUID_ID = 5;
    public static final int DATA_CHEM_ID = 6;
    /** 电量高 16 位（避免原版 ContainerData 16-bit short 超过 32,767 时溢出为负数）。 */
    public static final int DATA_ENERGY_HIGH = 7;
    public static final int DATA_COUNT = 8;

    private final NhFluidSolidifierBlockEntity be;
    private final ContainerData data;
    private final int[] synced = new int[DATA_COUNT];
    private final boolean serverSide;

    public NhFluidSolidifierMenu(int id, Inventory inv, net.minecraft.network.RegistryFriendlyByteBuf buf) {
        this(id, inv, resolveBE(inv, buf.readBlockPos()));
    }

    private static NhFluidSolidifierBlockEntity resolveBE(Inventory inv, net.minecraft.core.BlockPos pos) {
        if (inv.player.level().getBlockEntity(pos) instanceof NhFluidSolidifierBlockEntity be) {
            return be;
        }
        return new NhFluidSolidifierBlockEntity(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
    }

    public NhFluidSolidifierMenu(int id, Inventory inv, NhFluidSolidifierBlockEntity be) {
        super(NhFluidSolidifierRegistry.SOLIDIFIER_MENU.get(), id);
        this.be = be;
        this.serverSide = !inv.player.level().isClientSide;
        this.data = new ContainerData() {
            @Override
            public int get(int i) {
                if (!serverSide) {
                    // 客户端：由 set() 接收服务端同步值（旧实现里 set 是空方法 → 永远停在默认值）
                    return i >= 0 && i < DATA_COUNT ? synced[i] : 0;
                }
                return switch (i) {
                    case DATA_PROGRESS -> be.progressPercent();
                    case DATA_STORED -> be.stored();
                    case DATA_ENERGY -> be.getEnergyStored() & 0xFFFF;
                    case DATA_ENERGY_HIGH -> (be.getEnergyStored() >>> 16) & 0xFFFF;
                    case DATA_STATE -> be.state();
                    case DATA_KIND -> be.sourceKind();
                    case DATA_FLUID_ID -> be.fluidRawId();
                    case DATA_CHEM_ID -> be.chemicalRawId();
                    default -> 0;
                };
            }

            @Override
            public void set(int i, int v) {
                if (i >= 0 && i < DATA_COUNT) {
                    synced[i] = v;
                }
            }

            @Override
            public int getCount() {
                return DATA_COUNT;
            }
        };
        // 模具槽 (26,20) 18×18；产物槽 (120,30)：槽位坐标=物品左上角，背景在 (slot.x-1, slot.y-1)
        this.addSlot(new Slot(be, NhFluidSolidifierBlockEntity.MOLD, 27, 21) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return NhFluidSolidifierBlockEntity.isMold(stack);
            }
        });
        this.addSlot(new Slot(be, NhFluidSolidifierBlockEntity.OUTPUT, 121, 31) {
            @Override
            public boolean mayPlace(ItemStack stack) {
                return false;
            }
        });
        // 玩家背包：与高级机模板一致 (8,130) 9×3，快捷栏 y=188
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                addSlot(new Slot(inv, col + row * 9 + 9, 9 + col * 18, 131 + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            addSlot(new Slot(inv, col, 9 + col * 18, 189));
        }
        addDataSlots(data);
    }

    public NhFluidSolidifierBlockEntity blockEntity() {
        return be;
    }

    public int progressPercent() {
        return data.get(DATA_PROGRESS);
    }

    public int stored() {
        return data.get(DATA_STORED);
    }

    public int energy() {
        return ((data.get(DATA_ENERGY_HIGH) & 0xFFFF) << 16) | (data.get(DATA_ENERGY) & 0xFFFF);
    }

    public int state() {
        return data.get(DATA_STATE);
    }

    /** 0=空 1=流体 2=化学品。 */
    public int kind() {
        return data.get(DATA_KIND);
    }

    /** 流体原版注册表 raw id；无则 -1。 */
    public int fluidRawId() {
        return data.get(DATA_FLUID_ID);
    }

    /** 化学品注册表 raw id；无则 -1。 */
    public int chemicalRawId() {
        return data.get(DATA_CHEM_ID);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = slots.get(index);
        if (!slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();
        ItemStack original = stack.copy();
        if (index < 2) {
            if (!moveItemStackTo(stack, 2, slots.size(), true)) {
                return ItemStack.EMPTY;
            }
        } else if (!moveItemStackTo(stack, 0, 2, false)) {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) {
            slot.setByPlayer(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        return original;
    }

    @Override
    public boolean stillValid(Player player) {
        return player.level().getBlockEntity(be.getBlockPos()) == be
                && player.distanceToSqr(be.getBlockPos().getX() + 0.5,
                        be.getBlockPos().getY() + 0.5, be.getBlockPos().getZ() + 0.5) <= 64.0;
    }
}
