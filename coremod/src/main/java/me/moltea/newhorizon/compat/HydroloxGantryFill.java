package me.moltea.newhorizon.compat;

import java.util.Optional;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.rocket.HydroloxGantryAccess;
import me.moltea.newhorizon.rocket.RocketFuel;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.FluidUtil;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.IFluidHandlerItem;

/**
 * 手持氢氧燃料桶右键 UNBOUND MK1~MK4 加注塔 → 和煤油等燃料一致，先把氢氧燃料存入加注塔本体储罐
 * （塔随后按每 1000 mB = +1 罐 泵入附近火箭，并把燃料种类写成氢氧燃料；不再绕过储罐直接加油）。
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, bus = EventBusSubscriber.Bus.GAME)
public final class HydroloxGantryFill {

    private HydroloxGantryFill() {
    }

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        Level level = event.getLevel();
        BlockPos pos = event.getPos();
        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof HydroloxGantryAccess gantry)) {
            return;
        }
        Player player = event.getEntity();
        ItemStack stack = event.getItemStack();
        if (stack.isEmpty() || player.isSpectator()) {
            return;
        }
        ItemStack single = stack.getCount() > 1 ? stack.copyWithCount(1) : stack.copy();
        Optional<IFluidHandlerItem> opt = FluidUtil.getFluidHandler(single);
        if (opt.isEmpty()) {
            return;
        }
        IFluidHandlerItem item = opt.get();
        FluidStack preview = item.drain(1000, IFluidHandler.FluidAction.SIMULATE);
        if (preview.isEmpty()) {
            return;
        }
        var fid = net.minecraft.core.registries.BuiltInRegistries.FLUID.getKey(preview.getFluid());
        if (fid == null || RocketFuel.HYDROLOX_FLUID_ID.equals(fid.toString()) == false) {
            return;
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        if (level.isClientSide) {
            return;
        }
        if (!gantry.nhCanAcceptHydrolox()) {
            player.displayClientMessage(Component.literal(
                    "MK 加注塔氢氧侧罐已满，或塔里已有煤油（不可混装）"), true);
            return;
        }
        int accepted = gantry.nhFillHydrolox(preview.getAmount(), false);
        if (accepted <= 0) {
            player.displayClientMessage(Component.literal("MK 加注塔无法接收氢氧燃料"), true);
            return;
        }
        int filled;
        if (!player.isCreative()) {
            FluidStack simDrain = item.drain(accepted, IFluidHandler.FluidAction.SIMULATE);
            if (simDrain.isEmpty() || simDrain.getAmount() < accepted) {
                player.displayClientMessage(Component.literal(
                        "MK 加注塔剩余空间不足，无法从该容器抽取燃料"), true);
                return;
            }
            FluidStack drained = item.drain(accepted, IFluidHandler.FluidAction.EXECUTE);
            if (drained.isEmpty()) {
                player.displayClientMessage(Component.literal("无法从容器抽取氢氧燃料"), true);
                return;
            }
            filled = gantry.nhFillHydrolox(drained.getAmount(), true);
            ItemStack container = item.getContainer();
            if (stack.getCount() <= 1) {
                player.setItemInHand(event.getHand(), container);
            } else {
                stack.shrink(1);
                if (!container.isEmpty() && !player.getInventory().add(container)) {
                    player.drop(container, false);
                }
            }
        } else {
            filled = gantry.nhFillHydrolox(accepted, true);
        }
        player.displayClientMessage(Component.literal(String.format(
                "已把氢氧燃料 %d mB 存入 MK 加注塔储罐（塔内 %.1f B / %.1f B）；随后由加注塔按 1000 mB = 1 罐 泵入火箭",
                filled, gantry.nhHydroloxAmount() / 1000.0, gantry.nhHydroloxCapacity() / 1000.0)), true);
    }
}
