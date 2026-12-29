package me.moltea.newhorizon.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;

/**
 * 取消 UNBOUND {@code ModCapabilities.register}：该方法体经逐条反编译核实，
 * 只给 {@code FLUID_SOLIDIFIER_BE} 注册 Fluid / Energy / Chemical 三项能力，
 * 且 lambda 会强转方块实体为 UNBOUND 原版 {@code FluidSolidifierBlockEntity}，
 * 在 coremod 接管方块实体后必然 ClassCastException。
 *
 * <p>替代能力由 {@code NHCapabilities} 无条件注册到 coremod 的固化机方块实体上。
 * 其他模组/方块的能力注册完全不受影响。
 */
@Mixin(targets = "me.moltea.unbound.registry.ModCapabilities", remap = false)
public abstract class UnboundSolidifierCapabilitiesCancelMixin {

    @Inject(method = "register", at = @At("HEAD"), cancellable = true)
    private static void nh$cancelLegacySolidifierCaps(RegisterCapabilitiesEvent event, CallbackInfo ci) {
        ci.cancel();
    }
}
