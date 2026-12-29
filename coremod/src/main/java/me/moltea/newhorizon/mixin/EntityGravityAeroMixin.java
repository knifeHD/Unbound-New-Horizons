package me.moltea.newhorizon.mixin;

import me.moltea.newhorizon.rocket.VoidDimension;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 非生物实体的重力处理：<b>星球重力交给 Unbound 环境重力</b>（{@code unbound:gameplay/gravity}，
 * 由 Unbound 的 {@code GravityMixin} 在 {@code Entity#getGravity()} 统一缩放）；
 * 本类只在自有的虚空维度 {@code new_horizoncore:deep_void} 里直接取消原版下落实现零重力。
 *
 * <p>2026-12-25 修正：旧实现取已缩放过的 {@code getGravity()} 又乘一次
 * {@code AtmosphericPhysics.gravityFactor()}，导致月球非生物实体重力变成
 * 0.166² ≈ 0.0275g（与玩家相同的双算 bug）。</p>
 */
@Mixin(Entity.class)
public abstract class EntityGravityAeroMixin {

    @Inject(method = "applyGravity", at = @At("HEAD"), cancellable = true)
    private void nh$voidZeroGravity(CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        if (self instanceof LivingEntity || self.level() == null) {
            return;
        }
        if (!VoidDimension.isVoid(self.level())) {
            return;
        }
        // 虚空：不叠加任何下落速度（零重力）；火箭/烟花另有自管推进。
        ci.cancel();
    }
}
