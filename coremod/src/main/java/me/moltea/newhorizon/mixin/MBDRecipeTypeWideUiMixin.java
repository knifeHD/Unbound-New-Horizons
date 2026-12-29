package me.moltea.newhorizon.mixin;

import com.lowdragmc.lowdraglib2.math.Size;
import com.lowdragmc.mbd2.api.recipe.MBDRecipeType;
import me.moltea.newhorizon.mbd.MBDRecipeUi;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 宽版配方页（2026-12-27 火箭组装车间 JEI）：MBD2 的 {@code MBDRecipeType.getUiSize()} 在结尾
 * 强行把宽度写死为 {@code 176}（{@code Size.of(176, uiSize.height)}），无论模板根节点多宽。
 * JEI 分类按该宽度分发点击热区；模板一旦宽于 176，{@code ModularUI.init} 会把 leftPos 变成负数，
 * 槽位渲染位置与 JEI 热区错位（看得见格子却点不到/不能查询）。
 *
 * <p>这里对在 {@link MBDRecipeUi#registerWideJeiWidth} 登记过的配方类型（目前只有
 * {@code new_horizoncore:rocket_assembly}）返回自定义宽度，让 JEI 分类尺寸与模板根节点一致。</p>
 */
@Mixin(value = MBDRecipeType.class, remap = false)
public abstract class MBDRecipeTypeWideUiMixin {

    @Shadow
    private ResourceLocation registryName;

    @Inject(method = "getUiSize", at = @At("RETURN"), cancellable = true, remap = false)
    private void newHorizon$wideUiSize(CallbackInfoReturnable<Size> cir) {
        try {
            Size s = cir.getReturnValue();
            if (s == null || registryName == null) {
                return;
            }
            int wide = MBDRecipeUi.wideJeiWidth(registryName);
            if (wide > 0 && s.width < wide) {
                cir.setReturnValue(Size.of(wide, s.height));
            }
        } catch (Throwable ignored) {
            // 尺寸查询不能打断 JEI 初始化
        }
    }
}
