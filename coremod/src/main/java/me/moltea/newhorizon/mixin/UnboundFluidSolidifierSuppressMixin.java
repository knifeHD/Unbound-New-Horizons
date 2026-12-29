package me.moltea.newhorizon.mixin;

import java.util.function.Function;
import java.util.function.Supplier;

import me.moltea.newhorizon.registry.NhFluidSolidifierRegistry;
import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 把 UNBOUND 原版 {@code unbound:fluid_solidifier} 的 4 项注册（方块 / 方块实体 / 菜单 / 物品）
 * 全量重定向到 COREMOD 实现，只拦 id 精确等于 {@code fluid_solidifier} 的条目，
 * UNBOUND 其余所有注册原样放行。
 *
 * <p>返回 coremod 的 DeferredHolder（本身是 Supplier，不立即 get），等注册表就绪后绑定，
 * 因此 UNBOUND 的 {@code ModDevices.FLUID_SOLIDIFIER(_BE/_MENU)}、
 * {@code ModItems} 创造页、{@code SolidifierJei} 催化剂全部自动指向 coremod 实现，
 * 同一 ID 只注册一次，老存档 ID / NBT 100% 不变。
 */
@Mixin(targets = "me.moltea.unbound.registry.Registrar", remap = false)
public abstract class UnboundFluidSolidifierSuppressMixin {

    @Shadow
    private ResourceKey<? extends Registry<?>> registry;

    @Inject(method = "register", at = @At("HEAD"), cancellable = true)
    private void nh$redirectSolidifier(String id, Function factory,
                                       CallbackInfoReturnable<Supplier> cir) {
        if (!NhFluidSolidifierRegistry.ID.equals(id)) {
            return;
        }
        var loc = registry.location();
        if (loc.equals(net.minecraft.core.registries.Registries.BLOCK.location())) {
            cir.setReturnValue(NhFluidSolidifierRegistry.SOLIDIFIER_BLOCK);
        } else if (loc.equals(net.minecraft.core.registries.Registries.BLOCK_ENTITY_TYPE.location())) {
            cir.setReturnValue(NhFluidSolidifierRegistry.SOLIDIFIER_BE);
        } else if (loc.equals(net.minecraft.core.registries.Registries.MENU.location())) {
            cir.setReturnValue(NhFluidSolidifierRegistry.SOLIDIFIER_MENU);
        } else if (loc.equals(net.minecraft.core.registries.Registries.ITEM.location())) {
            cir.setReturnValue(NhFluidSolidifierRegistry.SOLIDIFIER_ITEM);
        }
    }
}
