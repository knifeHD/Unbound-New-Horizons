package me.moltea.newhorizon.mixin;

import liedge.limacore.recipe.LimaRecipeCheck;
import liedge.ltxindustries.blockentity.AssemblerBlockEntity;
import liedge.ltxindustries.blockentity.template.BaseRecipeMachineBlockEntity;
import me.moltea.newhorizon.ltx.LTXCircuitHolder;
import me.moltea.newhorizon.ltx.LTXCircuitRecipes;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.Optional;

/**
 * 电路芯片装配机（AssemblerBlockEntity）配方查找加电路号过滤：
 * 它和其它 LTX 配方机器共用 BaseRecipeMachineBlockEntity.tickServer，
 * 这里只对 AssemblerBlockEntity 在电路号 > 0 时替换 getRecipeFor 的返回。
 */
@Mixin(value = BaseRecipeMachineBlockEntity.class, remap = false)
public abstract class LTXBaseRecipeMachineMixin {

    @Redirect(
            method = "tickServer",
            at = @At(
                    value = "INVOKE",
                    target = "Lliedge/limacore/recipe/LimaRecipeCheck;getRecipeFor(Lnet/minecraft/world/item/crafting/RecipeInput;Lnet/minecraft/world/level/Level;)Ljava/util/Optional;"
            )
    )
    @SuppressWarnings({"unchecked", "rawtypes"})
    private Optional nh$circuitRecipeLookup(LimaRecipeCheck check, RecipeInput input, Level level) {
        if ((Object) this instanceof AssemblerBlockEntity) {
            int cur = ((LTXCircuitHolder) (Object) this).nh$getCircuit();
            // 0 也必须走电路过滤（0 = 不允许任何配方运行）
            return LTXCircuitRecipes.findFor(check, input, level, cur);
        }
        return check.getRecipeFor(input, level);
    }
}
