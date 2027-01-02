package me.moltea.newhorizon.menu;

import me.moltea.newhorizon.block.IceMelterBlockEntity;
import me.moltea.newhorizon.registry.NHBlocks;
import me.moltea.newhorizon.registry.NHMenus;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.Container;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.ItemStackHandler;

/**
 * 水冰熔水器 / 精英水冰熔水器的容器菜单 —— 与「基础/高级装配机」「流体固化机」同一套 176×166 外观。
 *
 * <p><b>布局理由（用户 2026-12-09 定的格式）</b>：先看配方里有什么介质。
 * 配方是「水冰 + FE → 水（流体）」，<b>没有物品产出</b>，所以水罐就是产出位置：
 * <ul>
 *   <li>左：能量条（唯一左侧竖表）</li>
 *   <li>中：水冰输入槽（基础 1 格 / 精英 2×2 四格并行）→ 箭头</li>
 *   <li>右：出水罐（箭头的落点，管道从这里抽水）</li>
 * </ul>
 * 工作区（52..124）水平中点 = 88 = 面板中线，左右两根竖表等高对称。
 *
 * <p>精英档通过 {@code elite} 参数复用同一套骨架，不复制粘贴。
 */
public class IceMelterMenu extends AbstractContainerMenu {

    /** 基础档槽数（精英档由 {@link #machineSlots()} 返回 4）。 */
    public static final int MACHINE_SLOTS = 1;

    /** 基础档水冰输入槽。 */
    public static final int INPUT_X = 52;
    public static final int INPUT_Y = 24;

    /** 精英档 2×2 并行输入槽。 */
    public static final int[][] ELITE_INPUTS = {
            {52, 24}, {70, 24}, {52, 42}, {70, 42}
    };

    private static final int INV_Y = 84;
    private static final int HOTBAR_Y = 142;

    protected final boolean elite;
    private final BlockPos pos;
    private final ContainerData data;
    private final ContainerLevelAccess access;

    public IceMelterMenu(int containerId, Inventory inventory, RegistryFriendlyByteBuf buffer) {
        this(containerId, inventory, buffer.readBlockPos(), false);
    }

    public IceMelterMenu(int containerId, Inventory inventory, BlockPos pos) {
        this(containerId, inventory, pos, false);
    }

    protected IceMelterMenu(int containerId, Inventory inventory, BlockPos pos, boolean elite) {
        this(elite ? NHMenus.ELITE_ICE_MELTER.get() : NHMenus.ICE_MELTER.get(),
                containerId, inventory, pos, elite);
    }

    protected IceMelterMenu(MenuType<?> menuType, int containerId, Inventory inventory,
                            BlockPos pos, boolean elite) {
        super(menuType, containerId);
        this.elite = elite;
        this.pos = pos;
        this.access = ContainerLevelAccess.create(inventory.player.level(), pos);

        IceMelterBlockEntity melter = inventory.player.level()
                .getBlockEntity(pos) instanceof IceMelterBlockEntity be ? be : null;
        this.data = melter != null ? melter.data()
                : new SimpleContainerData(IceMelterBlockEntity.DATA_SIZE);

        ItemStackHandler items = melter != null
                ? melter.items()
                : new ItemStackHandler(elite ? ELITE_INPUTS.length : IceMelterBlockEntity.SLOT_COUNT);
        Container container = wrap(items);

        int slots = machineSlots();
        for (int i = 0; i < slots; i++) {
            int sx = elite ? ELITE_INPUTS[i][0] : INPUT_X;
            int sy = elite ? ELITE_INPUTS[i][1] : INPUT_Y;
            this.addSlot(new Slot(container, i, sx, sy) {
                @Override
                public boolean mayPlace(ItemStack stack) {
                    return stack.is(IceMelterBlockEntity.WATER_ICE);
                }
            });
        }

        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                this.addSlot(new Slot(inventory, col + row * 9 + 9, 8 + col * 18, INV_Y + row * 18));
            }
        }
        for (int col = 0; col < 9; col++) {
            this.addSlot(new Slot(inventory, col, 8 + col * 18, HOTBAR_Y));
        }

        this.addDataSlots(this.data);
    }

    public boolean isElite() {
        return elite;
    }

    /** 电路编程选号包需要知道机器坐标。 */
    public BlockPos pos() {
        return pos;
    }

    public int machineSlots() {
        return elite ? ELITE_INPUTS.length : MACHINE_SLOTS;
    }

    public int value(int index) {
        return this.data.get(index);
    }

    /** 32 位当前电量（高 16 位 + 低 16 位还原，防止 >32,767 溢出）。 */
    public int energy() {
        return ((this.data.get(IceMelterBlockEntity.DATA_ENERGY_HIGH) & 0xFFFF) << 16)
                | (this.data.get(IceMelterBlockEntity.DATA_ENERGY) & 0xFFFF);
    }

    /** 32 位最大电量容量（高 16 位 + 低 16 位还原）。 */
    public int energyCapacity() {
        return ((this.data.get(IceMelterBlockEntity.DATA_ENERGY_CAP_HIGH) & 0xFFFF) << 16)
                | (this.data.get(IceMelterBlockEntity.DATA_ENERGY_CAP) & 0xFFFF);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        Slot slot = this.slots.get(index);
        if (slot == null || !slot.hasItem()) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();
        ItemStack result = stack.copy();
        int slots = machineSlots();

        if (index < slots) {
            if (!this.moveItemStackTo(stack, slots, this.slots.size(), true)) {
                return ItemStack.EMPTY;
            }
        } else if (!this.moveItemStackTo(stack, IceMelterBlockEntity.SLOT_INPUT,
                slots, false)) {
            return ItemStack.EMPTY;
        }

        if (stack.isEmpty()) {
            slot.setByPlayer(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        if (stack.getCount() == result.getCount()) {
            return ItemStack.EMPTY;
        }
        slot.onTake(player, stack);
        return result;
    }

    @Override
    public boolean stillValid(Player player) {
        return stillValid(this.access, player,
                elite ? NHBlocks.ELITE_ICE_MELTER.get() : NHBlocks.ICE_MELTER.get());
    }

    private static Container wrap(ItemStackHandler handler) {
        return new Container() {
            @Override
            public int getContainerSize() {
                return handler.getSlots();
            }

            @Override
            public boolean isEmpty() {
                for (int i = 0; i < handler.getSlots(); i++) {
                    if (!handler.getStackInSlot(i).isEmpty()) {
                        return false;
                    }
                }
                return true;
            }

            @Override
            public ItemStack getItem(int slot) {
                return handler.getStackInSlot(slot);
            }

            @Override
            public ItemStack removeItem(int slot, int amount) {
                return handler.extractItem(slot, amount, false);
            }

            @Override
            public ItemStack removeItemNoUpdate(int slot) {
                ItemStack s = handler.getStackInSlot(slot);
                handler.setStackInSlot(slot, ItemStack.EMPTY);
                return s;
            }

            @Override
            public void setItem(int slot, ItemStack stack) {
                handler.setStackInSlot(slot, stack);
            }

            @Override
            public void setChanged() {
                // handler 自己回调 onContentsChanged → setChanged()
            }

            @Override
            public boolean stillValid(Player player) {
                return true;
            }

            @Override
            public void clearContent() {
                for (int i = 0; i < handler.getSlots(); i++) {
                    handler.setStackInSlot(i, ItemStack.EMPTY);
                }
            }
        };
    }
}
