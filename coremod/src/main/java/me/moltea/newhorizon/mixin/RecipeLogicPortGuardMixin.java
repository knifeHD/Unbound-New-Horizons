package me.moltea.newhorizon.mixin;

import com.lowdragmc.mbd2.api.recipe.RecipeLogic;
import me.moltea.newhorizon.mbd.ReactorPortGuard;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 化学反应釜缺输出口诊断挂钩：配方搜索结束且未启动任何配方时，调用
 * {@link ReactorPortGuard#afterSearch(RecipeLogic)} 设置明确的等待原因。
 */
@Mixin(value = RecipeLogic.class, remap = false)
public abstract class RecipeLogicPortGuardMixin {

    @Inject(method = "searchAndStartRecipe()V", at = @At("RETURN"), remap = false)
    private void newHorizon$portGuardAfterSearch(CallbackInfo ci) {
        ReactorPortGuard.afterSearch((RecipeLogic) (Object) this);
    }

    @Inject(method = "handleSearchingRecipes(Ljava/util/List;)V", at = @At("RETURN"), remap = false)
    private void newHorizon$portGuardAfterLegacySearch(CallbackInfo ci) {
        ReactorPortGuard.afterSearch((RecipeLogic) (Object) this);
    }
}
