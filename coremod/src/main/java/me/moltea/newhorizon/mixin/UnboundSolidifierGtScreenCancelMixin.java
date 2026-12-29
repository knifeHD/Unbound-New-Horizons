package me.moltea.newhorizon.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

/**
 * 取消 UNBOUND {@code GtScreens.screens}：该方法体经反编译核实，
 * 只做一件事——把 {@code FLUID_SOLIDIFIER_MENU} 反射注册到 {@code GtMachineScreen}，
 * 而后者会把菜单强转为 UNBOUND 的 {@code PanelMenu}，与 coremod 的
 * {@code NhFluidSolidifierMenu} 不兼容。
 *
 * <p>替代界面由 {@code NHClientEvents.onRegisterScreens} 无条件注册
 * {@code NhFluidSolidifierScreen}。仅客户端加载。
 */
@Mixin(targets = "me.moltea.unbound.client.gui.GtScreens", remap = false)
public abstract class UnboundSolidifierGtScreenCancelMixin {

    @Inject(method = "screens", at = @At("HEAD"), cancellable = true)
    private static void nh$cancelLegacySolidifierScreen(RegisterMenuScreensEvent event, CallbackInfo ci) {
        ci.cancel();
    }
}
