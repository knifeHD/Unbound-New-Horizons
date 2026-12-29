package me.moltea.newhorizon.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import me.moltea.newhorizon.item.CutterTier;
import me.moltea.newhorizon.item.ElectricWireCutterItem;
import me.moltea.newhorizon.item.WrenchTier;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TieredItem;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 2026-12-20 修复「镐子还能挖机器」：受管机器方块的破坏进度只认等级足够的扳手。
 *
 * <p>KubeJS 给受管机器打上 {@code new_horizoncore:wrench_mineable_t1..t4} 标签。
 * 持非扳手工具（镐/斧/锹/徒手）或等级不足的扳手挖这些方块时，直接把破坏进度归零
 * （基岩式：进度条纹丝不动、无掉落、无撤回动画）。等级足够的扳手不受影响，
 * 仍由 {@link WrenchTier} 的 Tool 规则给 24 速度 + 正确工具 + 掉落。
 *
 * <p>2026-12-27 扩展：电动剪线钳专属门禁（t4 档 + 充能银能量导管变体）与剪线钳放行
 * （剪线钳对剪线目标（热导线/导管）按 CutterTier Tool 规则判定，不再被扳手门禁误杀）。
 */
@Mixin(BlockBehaviour.class)
public abstract class WrenchBlockSpeedMixin {

    @Inject(method = "getDestroyProgress(Lnet/minecraft/world/level/block/state/BlockState;"
            + "Lnet/minecraft/world/entity/player/Player;"
            + "Lnet/minecraft/world/level/BlockGetter;"
            + "Lnet/minecraft/core/BlockPos;)F",
            at = @At("HEAD"), cancellable = true)
    private void ubWrenchGate(BlockState state, Player player, BlockGetter level, BlockPos pos,
                              CallbackInfoReturnable<Float> cir) {
        if (player == null) {
            return;
        }
        if (player.isCreative()) {
            // 2026-12-20 修复「创造模式所有方块都打不碎」：
            // 创造模式原版靠 getDestroyProgress >= 1.0 走瞬时破坏，而扳手的 Tool 组件
            // defaultMiningSpeed=0（基岩式门禁）会把石头/机器一律算成进度 0；
            // 这里直接给满进度，创造模式拿什么都能瞬间打碎任何方块。
            cir.setReturnValue(1.0F);
            return;
        }
        ItemStack stack = player.getMainHandItem();
        // 2026-12-27 剪线钳专属门禁：t4 专属档（精英通用线缆）+ 充能银能量导管变体
        //   仅电动剪线钳可破坏；其它工具（普通扳手/电扳手/钛剪线钳/镐）一律 0 速基岩式拦截。
        if (CutterTier.isElectricOnly(state, level, pos)) {
            if (!(stack.getItem() instanceof ElectricWireCutterItem)) {
                cir.setReturnValue(0.0F);
            }
            return;
        }
        int need = 0;
        if (state.is(WrenchTier.WRENCH_MINEABLE_T5)) {
            need = 5;
        } else if (state.is(WrenchTier.WRENCH_MINEABLE_T4)) {
            need = 4;
        } else if (state.is(WrenchTier.WRENCH_MINEABLE_T3)) {
            need = 3;
        } else if (state.is(WrenchTier.WRENCH_MINEABLE_T2)) {
            need = 2;
        } else if (state.is(WrenchTier.WRENCH_MINEABLE_T1)) {
            need = 1;
        }
        if (need <= 0) {
            return;
        }
        // 2026-12-27 修复：剪线钳不是扳手——但 MEK 热导线 / EIO 导管同时带扳手等级标签，
        //   此前这里把剪线钳也按「非扳手」压成 0 速导致剪线钳根本剪不了热导线/导管。
        //   现在：持剪线钳且方块属于剪线钳可剪目标 → 交回 CutterTier 的 Tool 规则按档位判定；
        //   剪线钳去碰受管机器（非剪线目标）仍 0 速拦截。
        if (stack.getItem() instanceof TieredItem cutterItem
                && cutterItem.getTier() instanceof CutterTier) {
            if (CutterTier.isCutterTarget(state)) {
                return;
            }
            cir.setReturnValue(0.0F);
            return;
        }
        int have = 0;
        if (stack.getItem() instanceof TieredItem tiered
                && tiered.getTier() instanceof WrenchTier wt) {
            have = wt.rank();
        }
        if (have < need) {
            cir.setReturnValue(0.0F);
        }
    }
}
