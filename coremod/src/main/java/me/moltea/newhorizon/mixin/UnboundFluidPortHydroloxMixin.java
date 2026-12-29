package me.moltea.newhorizon.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import me.moltea.newhorizon.rocket.HydroloxGantryAccess;
import me.moltea.unbound.machine.fluid.FluidPort;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.neoforge.fluids.FluidStack;

/**
 * 让 UNBOUND MK 加注塔的 NeoForge 流体端口（NeoForgeFluids$Port）认识外部流体
 * {@code kubejs:hydrolox}：只有实现了 {@link HydroloxGantryAccess} 的塔端口才接管，
 * 其他 UNBOUND 机器端口的行为完全不变。
 */
@Mixin(targets = "me.moltea.unbound.neoforge.fluid.NeoForgeFluids$Port", remap = false)
public abstract class UnboundFluidPortHydroloxMixin {

    @Shadow private FluidPort port;

    private static Fluid nh$hydrolox() {
        try {
            return BuiltInRegistries.FLUID.get(ResourceLocation.fromNamespaceAndPath("kubejs", "hydrolox"));
        } catch (Throwable t) {
            return null;
        }
    }

    private HydroloxGantryAccess nh$gantry() {
        try {
            return this.port instanceof HydroloxGantryAccess g ? g : null;
        } catch (Throwable t) {
            return null;
        }
    }

    @Inject(method = "fits", at = @At("HEAD"), cancellable = true)
    private void nh$fitsHydrolox(FluidStack fs, CallbackInfoReturnable<Boolean> cir) {
        Fluid h = nh$hydrolox();
        if (h == null || fs == null || fs.isEmpty() || fs.getFluid() != h) {
            return;
        }
        HydroloxGantryAccess g = nh$gantry();
        if (g != null) {
            cir.setReturnValue(fs.isComponentsPatchEmpty() && g.nhCanAcceptHydrolox());
        }
    }

    @Inject(method = "accept", at = @At("HEAD"), cancellable = true)
    private void nh$acceptHydrolox(Fluid fluid, int n, boolean execute, CallbackInfoReturnable<Integer> cir) {
        Fluid h = nh$hydrolox();
        if (h == null || fluid != h) {
            return;
        }
        HydroloxGantryAccess g = nh$gantry();
        if (g != null) {
            cir.setReturnValue(g.nhFillHydrolox(n, execute));
        }
    }

    @Inject(method = "fluid", at = @At("HEAD"), cancellable = true)
    private void nh$fluidHydrolox(CallbackInfoReturnable<Fluid> cir) {
        HydroloxGantryAccess g = nh$gantry();
        Fluid h = nh$hydrolox();
        if (g != null && g.nhHydroloxMode() && h != null) {
            cir.setReturnValue(h);
        }
    }

    @Inject(method = "held", at = @At("HEAD"), cancellable = true)
    private void nh$heldHydrolox(CallbackInfoReturnable<Integer> cir) {
        HydroloxGantryAccess g = nh$gantry();
        if (g != null && g.nhHydroloxMode()) {
            cir.setReturnValue(g.nhHydroloxAmount());
        }
    }
}
