package me.moltea.newhorizon.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import me.moltea.newhorizon.rocket.LunarRocketEntity;
import net.minecraft.world.entity.player.Player;

/**
 * 屏蔽原版「按住 Shift 直接下车」：玩家骑在登月火箭实体上时 {@code wantsToStopRiding()} 恒为 false，
 * 下车只能走客户端三次确认（1 / Shift ×3）→ {@code LunarSeatActionPayload.ACTION_LEAVE} → {@code stopRiding()}。
 */
@Mixin(Player.class)
public abstract class PlayerRideMixin {

    @Inject(method = "wantsToStopRiding", at = @At("HEAD"), cancellable = true)
    private void nh$noShiftDismountLunar(CallbackInfoReturnable<Boolean> cir) {
        Player self = (Player) (Object) this;
        if (self.getVehicle() instanceof LunarRocketEntity) {
            cir.setReturnValue(false);
        }
    }
}
