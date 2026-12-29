package me.moltea.newhorizon.mixin;

import me.moltea.newhorizon.rocket.AtmosphericPhysics;
import me.moltea.newhorizon.rocket.VoidDimension;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 玩家/生物全局重力与气动（2026-12-24 用户定稿；2026-12-25 修正重力双算）：
 * 有大气星球的任何飞行活动（鞘翅、烟花火箭推进、跳跃/下落）都受大气密度决定的气动阻力。
 *
 * <p><b>星球重力不在这里缩放</b>：Unbound 自带的 {@code GravityMixin} 已经按环境属性
 * {@code unbound:gameplay/gravity}（月球 0.166、火星 0.379、金星 0.904 等）在
 * {@code Entity#getGravity()} 上缩放过一次；本类若再乘一次天体重力，月球会变成
 * 0.166² ≈ 0.0275g（接近零重力）、火星 0.144g、金星 0.817g（2026-12-25 实测月球失重根因）。</p>
 *
 * <p>这里只保留本模组自有虚空维度 {@code new_horizoncore:deep_void} 的零重力兜底
 * （该维度没有 Unbound 的环境属性定义），实体的重力交给 Unbound 环境重力。</p>
 */
@Mixin(LivingEntity.class)
public abstract class LivingEntityAeroMixin {

    @Inject(method = "getDefaultGravity", at = @At("RETURN"), cancellable = true)
    private void nh$voidZeroGravity(CallbackInfoReturnable<Double> cir) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (self.level() == null || self.isPassenger()) {
            return;
        }
        if (VoidDimension.isVoid(self.level())) {
            cir.setReturnValue(0.0);
        }
    }

    @Inject(method = "travel", at = @At("TAIL"))
    private void nh$atmosphericDrag(Vec3 input, CallbackInfo ci) {
        LivingEntity self = (LivingEntity) (Object) this;
        if (self.level() == null) {
            return;
        }
        if (self.isPassenger() || self.isSpectator() || self.isInWater() || self.isInLava()) {
            return;
        }
        if (self.onGround() && !self.isFallFlying()) {
            return;
        }
        // 鞘翅受风面积大：气动更强；普通跳跃/下落较弱。Earth 海平面为基准，Venus 强、Mars 极弱、真空为 1。
        double k = self.isFallFlying() ? 0.055 : 0.008;
        double f = AtmosphericPhysics.dragFactor(self, k);
        if (f >= 0.99999) {
            return;
        }
        Vec3 v = self.getDeltaMovement();
        self.setDeltaMovement(v.x * f, v.y * f, v.z * f);
    }
}
