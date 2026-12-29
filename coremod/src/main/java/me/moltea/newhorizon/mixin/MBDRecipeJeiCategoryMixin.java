package me.moltea.newhorizon.mixin;

import com.lowdragmc.mbd2.integration.jei.MBDRecipeTypeCategory;
import me.moltea.newhorizon.mbd.circuit.CircuitJeiBinding;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * JEI 的 MBD2 配方分类增高 {@link CircuitJeiBinding#FOOTER_H} 像素，
 * 给配方页底部的「编程电路 N」说明栏腾位置（2026-12-20）。
 */
@Mixin(value = MBDRecipeTypeCategory.class, remap = false)
public abstract class MBDRecipeJeiCategoryMixin {

    @Inject(method = "getHeight", at = @At("RETURN"), cancellable = true, remap = false)
    private void newHorizon$circuitFooterHeight(CallbackInfoReturnable<Integer> cir) {
        Integer h = cir.getReturnValue();
        if (h != null) {
            cir.setReturnValue(h + CircuitJeiBinding.FOOTER_H);
        }
    }
}
