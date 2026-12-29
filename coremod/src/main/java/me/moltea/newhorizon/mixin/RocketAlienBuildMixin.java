package me.moltea.newhorizon.mixin;

import me.moltea.unbound.block.rocket.RocketBlockEntity;
import me.moltea.unbound.rocket.RocketStructure;
import me.moltea.unbound.rocket.RocketTier;
import me.moltea.unbound.rocket.World;
import me.moltea.unbound.rocket.Worlds;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 外星（月球/火星/金星等非母星维度）搭建规则（2026-12-23 用户改定）：
 * <ul>
 *   <li>玩家不能直接在外星搭「返回结构 / 二级落月结构」（即只摆返回级/二级部件不再成型）；</li>
 *   <li>但可以在外星搭<b>完整火箭</b>（整箭结构齐全即可成型）。</li>
 * </ul>
 *
 * <p>unbound 原版用 {@code away()} 让外星维度的 {@code landed()} 恒为 true，从而 {@code structure()} 永远按
 * landed/returnOf 小结构校验；这里只对「玩家新摆放、没有 landed/returning/returned 标记」的核心改用完整
 * {@link RocketStructure#of} 校验，并在 {@code resolveVariant} 里按完整结构重算变体与 coreShift。
 * 飞行落地后由模组还原的返回舱方块（setLanded/setReturning）仍保留 landed/returnOf 结构，正常可拆可用。</p>
 */
@Mixin(RocketBlockEntity.class)
public abstract class RocketAlienBuildMixin {

    @Shadow private boolean landed;
    @Shadow private boolean returning;
    @Shadow private boolean returned;
    @Shadow private BlockPos coreShift;

    private boolean nh$isAwayWorld(Level level) {
        if (level == null) {
            return false;
        }
        World w = Worlds.of(level.dimension());
        return w != null && !w.hub();
    }

    private static void nh$markChanged(RocketBlockEntity be) {
        be.setChanged();
        Level lv = be.getLevel();
        if (lv != null && !lv.isClientSide()) {
            lv.sendBlockUpdated(be.getBlockPos(), be.getBlockState(), be.getBlockState(), 2);
        }
    }

    /**
     * 2026-12-23 23:xx 已有存档修正：质子号新结构把芯级 X 整体 +1，正确对齐由 coreShift.x=1 变为 0；
     * 已成型的老质子号（旧 coreShift.x=1）在服务端 tick 里一次性改回 0 并持久化，外模型即与发射台中心对齐。
     * 新结构正常成型时 coreShift.x 只会是 0 或 -1，不会再出现 1，不会误伤。
     */
    @Inject(method = "serverTick", at = @At("HEAD"))
    private void nh$realignAssembledProton(CallbackInfo ci) {
        RocketBlockEntity self = (RocketBlockEntity) (Object) this;
        if (self.tier() != RocketTier.INTERPLANETARY || !self.assembled()) {
            return;
        }
        if (this.landed || this.returning || this.returned) {
            return;
        }
        boolean changed = false;
        if (this.coreShift.getX() == 1) {
            this.coreShift = new BlockPos(0, this.coreShift.getY(), this.coreShift.getZ());
            changed = true;
        }
        // 外模型按 FACING 绕格心旋转；质子号整箭带侧置支撑塔不是四向对称结构，统一面向 NORTH，
        // 保证模型中心严格落在 4 个脐带方块中心上方。
        net.minecraft.world.level.block.state.BlockState st = self.getBlockState();
        if (st.hasProperty(me.moltea.unbound.block.rocket.RocketBlock.FACING)
                && st.getValue(me.moltea.unbound.block.rocket.RocketBlock.FACING) != net.minecraft.core.Direction.NORTH
                && self.getLevel() instanceof net.minecraft.server.level.ServerLevel sl) {
            sl.setBlock(self.getBlockPos(), st.setValue(me.moltea.unbound.block.rocket.RocketBlock.FACING,
                    net.minecraft.core.Direction.NORTH), 3);
            changed = true;
        }
        if (changed) {
            nh$markChanged(self);
        }
    }

    @Inject(method = "structure", at = @At("HEAD"), cancellable = true)
    private void nh$alienFullRocketStructure(CallbackInfoReturnable<RocketStructure> cir) {
        RocketBlockEntity self = (RocketBlockEntity) (Object) this;
        if (self.tier() == null || self.getLevel() == null) {
            return;
        }
        // 飞行落地/返回舱还原的方块：保持 landed/returnOf 小结构（可拆解、可复用）
        if (this.landed || this.returning || this.returned) {
            return;
        }
        if (!nh$isAwayWorld(self.getLevel())) {
            return;
        }
        // 外星新搭建：只按完整火箭结构校验（返回/二级小结构不成型；整箭齐全才成型）
        RocketStructure base = RocketStructure.of(self.tier(), self.variant());
        if (base == null) {
            return;
        }
        BlockPos sh = this.coreShift;
        if (sh != null && (sh.getX() != 0 || sh.getY() != 0 || sh.getZ() != 0)) {
            base = base.reanchored(sh);
        }
        cir.setReturnValue(base);
    }

    @Inject(method = "resolveVariant", at = @At("HEAD"), cancellable = true)
    private void nh$resolveVariant(ServerLevel level, BlockPos pos,
                                   CallbackInfoReturnable<Integer> cir) {
        RocketBlockEntity self = (RocketBlockEntity) (Object) this;
        if (self.tier() != RocketTier.INTERPLANETARY || self.assembled()) {
            return; // 登月火箭固定 variant 0；已装配不再重算
        }
        if (this.landed || this.returning || this.returned) {
            return; // 落地/返回舱方块保留原 landed/返回结构逻辑（其分支已支持任意核心格重锚）
        }
        // 2026-12-23 用户定稿（火星/金星核心舱通用）：
        // 核心舱可放在整箭结构（非 pad 的 279 个火箭格）中的任意一格，都能正确对齐成型；
        // 同时按「对齐后缺块数」在火星(0)/金星(1)两套整箭结构里择优判定变体，
        // 避免先前只扫 ±1 位移 / 只扫载荷格导致核心放偏时误判变体而报缺 56 块。
        int forced = -1;
        String id = BuiltInRegistries.BLOCK.getKey(self.getBlockState().getBlock()).toString();
        if (id.equals("new_horizoncore:proton_cabin_venus")) {
            forced = 1;
        } else if (id.equals("new_horizoncore:proton_cabin_mars")) {
            forced = 0;
        }
        int bestVariant = forced >= 0 ? forced : self.variant();
        BlockPos bestShift = BlockPos.ZERO;
        int bestMissing = Integer.MAX_VALUE;
        for (int v = 0; v <= 1; v++) {
            if (forced >= 0 && v != forced) {
                continue;
            }
            RocketStructure base = RocketStructure.of(self.tier(), v);
            if (base == null) {
                continue;
            }
            // 先试零位移，再试所有非 pad 结构格作为核心位置（候选位移 = -piece.offset）
            int m0 = base.missing(level, pos).size();
            if (m0 < bestMissing) {
                bestMissing = m0;
                bestVariant = v;
                bestShift = BlockPos.ZERO;
            }
            if (m0 == 0) {
                continue;
            }
            for (RocketStructure.Piece pc : base.pieces()) {
                if (pc.pad()) {
                    continue;
                }
                BlockPos off = pc.offset();
                BlockPos cand = new BlockPos(-off.getX(), -off.getY(), -off.getZ());
                if (cand.getX() == 0 && cand.getY() == 0 && cand.getZ() == 0) {
                    continue;
                }
                int miss = base.reanchored(cand).missing(level, pos).size();
                if (miss < bestMissing) {
                    bestMissing = miss;
                    bestVariant = v;
                    bestShift = cand;
                    if (miss == 0) {
                        break;
                    }
                }
            }
        }
        boolean changed = false;
        if (!this.coreShift.equals(bestShift)) {
            this.coreShift = bestShift;
            changed = true;
        }
        if (self.variant() != bestVariant) {
            self.setVariant(bestVariant);
            changed = true;
        }
        if (changed) {
            nh$markChanged(self);
        }
        cir.setReturnValue(bestVariant);
    }
}
