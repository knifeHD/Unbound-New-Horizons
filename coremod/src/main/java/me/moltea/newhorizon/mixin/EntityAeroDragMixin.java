package me.moltea.newhorizon.mixin;

import me.moltea.newhorizon.rocket.AtmosphericPhysics;
import me.moltea.newhorizon.rocket.LunarRocketEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 全局大气阻力（非生物实体：箭矢、投掷物、掉落物等）：有大气维度按当地密度衰减速度；
 * 无大气星球/虚空密度为 0，无气动。生物与烟花火箭各有专用 mixin，火箭实体保留自身气动，均跳过避免双算。
 */
@Mixin(Entity.class)
public abstract class EntityAeroDragMixin {

    @Inject(method = "baseTick", at = @At("TAIL"))
    private void nh$globalAirDrag(CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        if (self.level() == null) {
            return;
        }
        if (self instanceof LivingEntity || self instanceof LunarRocketEntity || self instanceof FireworkRocketEntity) {
            return;
        }
        if (self.isPassenger() || self.isSpectator() || self.isNoGravity()
                || self.isInWater() || self.isInLava()) {
            return;
        }
        if (self.onGround() && self.getDeltaMovement().lengthSqr() < 1.0E-4) {
            return;
        }
        double f = AtmosphericPhysics.dragFactor(self, 0.012);
        if (f >= 0.99999) {
            return;
        }
        Vec3 v = self.getDeltaMovement();
        self.setDeltaMovement(v.x * f, v.y * f, v.z * f);
    }
}
