package me.moltea.newhorizon.mixin;

import liedge.ltxindustries.blockentity.AutoFabricatorBlockEntity;
import liedge.ltxindustries.recipe.FabricatingRecipe;
import me.moltea.newhorizon.ltx.LTXCircuitHolder;
import me.moltea.newhorizon.ltx.LTXCircuitReactable;
import me.moltea.newhorizon.ltx.LTXCircuitRecipes;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 精英电路芯片自动装配机（AutoFabricatorBlockEntity）的电路号过滤：
 * 蓝图指定的配方号与当前电路号不一致时，机器停住不动（不消耗蓝图与原料、不推进进度）。
 */
@Mixin(value = AutoFabricatorBlockEntity.class, remap = false)
public abstract class LTXAutoFabricatorMixin implements LTXCircuitReactable {

    @Shadow
    private boolean shouldCheckRecipe;

    @Shadow
    private boolean shouldCheckBlueprint;

    @Inject(method = "tickServerFabricator", at = @At("HEAD"), cancellable = true)
    private void nh$gateFabricator(ServerLevel level, BlockPos pos, BlockState state, CallbackInfo ci) {
        int cur = ((LTXCircuitHolder) (Object) this).nh$getCircuit();
        AutoFabricatorBlockEntity self = (AutoFabricatorBlockEntity) (Object) this;
        if (cur <= 0) {
            // 0 = 未选择：停机（不消耗蓝图与原料、不推进进度）
            if (self.isCrafting()) {
                self.setCrafting(false);
            }
            ci.cancel();
            return;
        }
        RecipeHolder<FabricatingRecipe> holder = self.getRecipeCheck().getLastUsedRecipe(level).orElse(null);
        if (holder == null) {
            return;
        }
        if (!LTXCircuitRecipes.allowed(holder, holder.value().getType(), level.getRecipeManager(), cur)) {
            if (self.isCrafting()) {
                self.setCrafting(false);
            }
            ci.cancel();
        }
    }

    @Override
    public void nh$onCircuitChanged() {
        this.shouldCheckRecipe = true;
        this.shouldCheckBlueprint = true;
        ((AutoFabricatorBlockEntity) (Object) this).getRecipeCheck().setLastUsedRecipeId(null);
    }
}
