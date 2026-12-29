package me.moltea.newhorizon.mixin;

import me.moltea.newhorizon.rocket.AtmosphericPhysics;
import net.minecraft.world.entity.projectile.FireworkRocketEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 烟花火箭全局气动：有大气星球受当地密度决定的阻力（金星最强、火星极弱），无大气/虚空无气动；
 * 附着在玩家身上推进鞘翅时由 LivingEntityAeroMixin 统一处理，不重复叠加。
 */
@Mixin(FireworkRocketEntity.class)
public abstract class FireworkAeroMixin {

    @Shadow private boolean isAttachedToEntity() {
        throw new AbstractMethodError();
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void nh$fireworkDrag(CallbackInfo ci) {
        FireworkRocketEntity self = (FireworkRocketEntity) (Object) this;
        if (self.level() == null || ((FireworkAeroMixin) (Object) self).isAttachedToEntity()) {
            return;
        }
        double f = AtmosphericPhysics.dragFactor(self, 0.03);
        if (f >= 0.99999) {
            return;
        }
        Vec3 v = self.getDeltaMovement();
        self.setDeltaMovement(v.x * f, v.y * f, v.z * f);
    }
}
