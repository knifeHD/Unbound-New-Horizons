package me.moltea.newhorizon.mixin;

import com.lowdragmc.mbd2.api.recipe.MBDRecipe;
import com.lowdragmc.mbd2.api.recipe.RecipeLogic;
import me.moltea.newhorizon.mbd.circuit.MachineCircuit;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 编程电路过滤：挂在 MBD2 的 {@code MBDRecipe.checkConditions(RecipeLogic)} 头部。
 *
 * <p>MBD2 的 RecipeLogic 在搜索/运行/收尾的每个匹配点都会先调用 checkConditions；
 * 这里机身选了 1~32 号时，只放行同编号的配方，其余返回带原因的 failure（不会消耗材料、
 * 不会卡死，机器显示等待原因）。编号分配见 {@code CircuitAssignments}。</p>
 */
@Mixin(value = MBDRecipe.class, remap = false)
public abstract class MBDRecipeCircuitMixin {

    @Inject(
            method = "checkConditions(Lcom/lowdragmc/mbd2/api/recipe/RecipeLogic;)Lcom/lowdragmc/mbd2/api/recipe/MBDRecipe$ActionResult;",
            at = @At("HEAD"),
            cancellable = true,
            remap = false)
    private void newHorizon$circuitCheck(RecipeLogic logic, CallbackInfoReturnable<MBDRecipe.ActionResult> cir) {
        MBDRecipe.ActionResult result = MachineCircuit.validate((MBDRecipe) (Object) this, logic);
        if (result != null) {
            cir.setReturnValue(result);
        }
    }
}
