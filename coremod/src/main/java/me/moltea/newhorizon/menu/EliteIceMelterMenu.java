package me.moltea.newhorizon.menu;

import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.world.entity.player.Inventory;

/**
 * 精英水冰熔水器菜单 —— 2×2 四路并行输入槽，其余布局与 {@link IceMelterMenu} 共用。
 */
public final class EliteIceMelterMenu extends IceMelterMenu {

    public EliteIceMelterMenu(int containerId, Inventory inventory, RegistryFriendlyByteBuf buffer) {
        this(containerId, inventory, buffer.readBlockPos());
    }

    public EliteIceMelterMenu(int containerId, Inventory inventory, BlockPos pos) {
        super(containerId, inventory, pos, true);
    }
}
