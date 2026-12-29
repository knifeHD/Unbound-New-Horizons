package me.moltea.newhorizon.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import me.moltea.unbound.rocket.RocketModule;
import me.moltea.unbound.rocket.RocketTier;

/**
 * 2026-12-24 用户定稿：质子号（{@link RocketTier#INTERPLANETARY}）如果要安装程序电脑，不可以安装 LV 级电脑，
 * 只能安装 HV 级（{@code autopilot_computer_hv}）。
 *
 * <p>在模块适配判定 {@code RocketModule.fits(tier)} 源头拦截：质子号核心的模块槽/面板可用列表里不再出现 LV 级电脑，
 * 也不能把 LV 级电脑装入质子号（{@code RocketBlockEntity.mount} 会先调用 fits）。已存在于旧存档里的 LV 级电脑，
 * 由实体/虚空的电脑等级读取逻辑忽略（见 {@code LunarRocketEntity.computerTier} / {@code VoidService.outfitComputerTier}）。</p>
 */
@Mixin(value = RocketModule.class, remap = false)
public abstract class RocketModuleTierMixin {

    @Inject(method = "fits", at = @At("HEAD"), cancellable = true)
    private void nh$rejectLvComputerOnProton(RocketTier tier, CallbackInfoReturnable<Boolean> cir) {
        RocketModule self = (RocketModule) (Object) this;
        if (tier == RocketTier.INTERPLANETARY && self == RocketModule.AUTOPILOT_COMPUTER) {
            cir.setReturnValue(false);
        }
    }
}
