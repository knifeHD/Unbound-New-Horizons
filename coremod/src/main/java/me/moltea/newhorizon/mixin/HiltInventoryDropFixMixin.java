package me.moltea.newhorizon.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 修复 Hilt / Modern Foundry 机器方块被挖掉时内部物品不掉落的 bug（2026-12-27 玩家反馈）。
 *
 * <p><b>根因（Hilt {@code InventoryBlock.onRemove} 上游 bug）</b>：它调用
 * {@code level.getCapability(ItemHandler.BLOCK, pos, null)} 取物品能力。但 MC 1.21.1 里
 * {@code LevelChunk.setBlockState} 先把该格方块状态替换成了新状态（挖掉=空气），再调
 * {@code oldState.onRemove(...)}；而 {@code BlockCapability.getCapability} 在未显式传 state/be 时
 * 会读取当前方块状态 {@code getBlockState(pos)}：空气 {@code hasBlockEntity()=false}，
 * 于是按空气方块查 provider 返回 null → 一个物品都不掉（方块实体此时其实还在）。
 * 受影响：Modern Foundry 所有继承 {@code InventoryBlock} 的机器——工具装配台(Tinker Station)、
 * Crafting Station、Part Builder、Modifier Worktable、两座铁砧、铸件台/铸造盆/铸造储罐、
 * 熔化炉/加热器/焦黑熔炉控制器、导管等。</p>
 *
 * <p><b>修复</b>：在 {@code onRemove} 头部接管掉落（并取消原逻辑，避免再次触发坏查询）：</p>
 * <ul>
 *   <li>方块实体实现 {@link Container}（各工作台/铸造设备/控制器物品栏）：逐格复制掉落 + 清空；</li>
 *   <li>其余（熔炉库存 / 导管等只有物品能力）用
 *       {@code BlockCapability.getCapability(level, pos, 旧state, 方块实体, null)} 显式传旧状态与 BE，
 *       绕开“当前状态已是空气”的问题；</li>
 *   <li>加热器方块自己先掉一次（且不不清空），这里检测到 HeaterBlockEntity 直接跳过，避免双倍掉落；</li>
 *   <li>铸造台/箱子等子类此前已手动掉落并清空/抽取的，这里再扫描时物品栏为空，不会重复。</li>
 * </ul>
 */
@Mixin(targets = "modernmods.hilt.block.InventoryBlock", remap = false)
public abstract class HiltInventoryDropFixMixin {

    private static final String HEATER_BE = "modernmods.modernfoundry.smeltery.block.entity.HeaterBlockEntity";

    @Inject(method = "onRemove", at = @At("HEAD"), cancellable = true, remap = false)
    private void newHorizon$dropInventoryRobustly(BlockState state, Level level, BlockPos pos,
                                                  BlockState newState, boolean isMoving, CallbackInfo ci) {
        if (state.getBlock() == newState.getBlock()) {
            return; // 同方块仅状态变化：原实现本来也不掉落，保留原逻辑
        }
        ci.cancel();
        if (level.isClientSide) {
            return;
        }
        try {
            BlockEntity be = level.getBlockEntity(pos);
            if (be == null) {
                return;
            }
            // 加热器方块 onRemove 自己已经掉过（且没清空槽位），跳过防止双倍
            if (HEATER_BE.equals(be.getClass().getName())) {
                return;
            }
            double x = pos.getX();
            double y = pos.getY();
            double z = pos.getZ();
            if (be instanceof Container container) {
                int size = container.getContainerSize();
                boolean any = false;
                for (int i = 0; i < size; i++) {
                    ItemStack stack = container.getItem(i);
                    if (!stack.isEmpty()) {
                        // 先复制再清空：不能把容器里的原 stack 直接交给掉落物实体
                        Containers.dropItemStack(level, x, y, z, stack.copy());
                        any = true;
                    }
                }
                if (any) {
                    container.clearContent();
                }
            } else {
                IItemHandler handler = Capabilities.ItemHandler.BLOCK
                        .getCapability(level, pos, state, be, null);
                if (handler != null) {
                    for (int i = 0; i < handler.getSlots(); i++) {
                        ItemStack stack = handler.getStackInSlot(i);
                        if (stack.isEmpty()) {
                            continue;
                        }
                        Containers.dropItemStack(level, x, y, z, stack.copy());
                        if (handler instanceof IItemHandlerModifiable modifiable) {
                            modifiable.setStackInSlot(i, ItemStack.EMPTY);
                        } else {
                            try {
                                handler.extractItem(i, Integer.MAX_VALUE, false);
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                }
            }
            level.updateNeighbourForOutputSignal(pos, state.getBlock());
        } catch (Throwable ignored) {
            // 掉落修复绝不能打断方块破坏流程
        }
    }
}
