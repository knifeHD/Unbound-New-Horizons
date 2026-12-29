package me.moltea.newhorizon.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import me.moltea.newhorizon.block.ProtonPadArmBlock;
import me.moltea.newhorizon.rocket.LunarRocketMaterializer;
import me.moltea.unbound.block.rocket.RocketBlockEntity;
import me.moltea.unbound.rocket.RocketTier;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 登月火箭「登乘即实体化」挂点。
 *
 * <p>unbound 的登乘入口是面板按钮 → {@code RocketBlockEntity.pressed(player, 0)} →
 * {@code seatJoin(level, player)}：入座成功时把玩家 UUID 记进 {@code seats[]} 并 {@code setInvisible(true)}。
 * 这里在 {@code seatJoin} 返回成功后拦一手：如果是已装配的 LUNAR 火箭，就立刻把它转成
 * {@code LunarRocketEntity}（见 {@link LunarRocketMaterializer}），玩家原地变成骑乘实体。</p>
 *
 * <p>只拦 {@code seatJoin} 成功且确实占到座位的分支（坐满时 {@code seatJoin} 也返回 true 并只发提示）；
 * 支持 LUNAR（登月火箭）与 INTERPLANETARY（质子号，火星/金星变体）两种已装配火箭，实体按方块档位取型号；
 * 未装配 / 其它档位的火箭完全不受影响，仍走 unbound 原流程。</p>
 */
@Mixin(RocketBlockEntity.class)
public abstract class LunarRocketBoardMixin {

    /**
     * 2026-12-24 用户定稿：质子号发射台四角夹臂没有全部夹紧（缺臂 / 朝向不对 / 正在打开或未复位）时，
     * 玩家不能登乘火箭，直接提示「火箭没有固定」。返回 true 且不入座 → pressed() 不会再去走
     * RocketBoarding.board（避免再弹一条无关的 no_pad 提示），LunarRocketMaterializer 也不会触发。
     */
    @Inject(method = "seatJoin", at = @At("HEAD"), cancellable = true)
    private void nh$requirePadArmsForProtonBoard(ServerLevel level, ServerPlayer player,
                                                 CallbackInfoReturnable<Boolean> cir) {
        RocketBlockEntity self = (RocketBlockEntity) (Object) this;
        if (self.tier() != RocketTier.INTERPLANETARY || !self.assembled()) {
            return;
        }
        if (!net.minecraft.world.level.Level.OVERWORLD.equals(level.dimension())) {
            return; // 星球维度（地表着陆器/返回舱/测试方块）没有发射台夹臂，也不要求夹臂
        }
        if (self.seatOf(player.getUUID()) >= 0) {
            return; // 已在座（例如重复调用）：不拦
        }
        if (self.landed() || self.returning() || self.returned()) {
            return; // 落地/返回舱结构不在发射台上，不要求夹臂
        }
        BlockPos core = self.getBlockPos();
        BlockPos sh = self.coreShift();
        BlockPos anchor = core.offset(sh.getX(), sh.getY(), sh.getZ());
        if (ProtonPadArmBlock.readyState(level, anchor) != 0) {
            player.displayClientMessage(Component.translatable(
                    "message.new_horizoncore.proton_pad_arm.not_secured"), true);
            cir.setReturnValue(true);
            cir.cancel();
        }
    }

    @Inject(method = "seatJoin", at = @At("RETURN"))
    private void nh$materializeLunarAfterBoard(ServerLevel level, ServerPlayer player,
                                               CallbackInfoReturnable<Boolean> cir) {
        if (!cir.getReturnValueZ()) {
            return;
        }
        RocketBlockEntity self = (RocketBlockEntity) (Object) this;
        if (self.seatOf(player.getUUID()) < 0) {
            return; // 座位已满的拒绝分支：没入座，不转换
        }
        LunarRocketMaterializer.materialize(level, self);
    }
}
