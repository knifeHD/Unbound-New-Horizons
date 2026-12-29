package me.moltea.newhorizon.mixin;

import com.lowdragmc.mbd2.api.capability.recipe.IO;
import com.lowdragmc.mbd2.api.recipe.MBDRecipe;
import com.lowdragmc.mbd2.api.recipe.content.ContentModifier;
import me.moltea.newhorizon.mbd.circuit.CircuitTagged;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 给 MBD2 的 {@link MBDRecipe} 加一个非持久化的电路号字段，并在所有复制入口
 * （doModifyRecipe/并行缩放/精确并行等）把它带到副本上。
 *
 * <p>此前电路判定靠 recipe.id 或对象身份查表：KubeJS 生成的配方 recipe.id 可能为空、
 * 配方被 modifier 复制后也不再是表里的原对象，于是查不到号（want=0）就被当成“未收录放行”，
 * 导致配置电路时仍有别的配方能跑、甚至抢在目标配方前消耗原料。字段随复制继承后
 * 任何副本都能得到与母配方完全相同的编号。</p>
 */
@Mixin(value = MBDRecipe.class, remap = false)
public abstract class MBDRecipeCircuitTagMixin implements CircuitTagged {

    @Unique
    private int nh$circuitTag = 0;

    @Override
    public int nh$getCircuitTag() {
        return this.nh$circuitTag;
    }

    @Override
    public void nh$setCircuitTag(int value) {
        this.nh$circuitTag = value;
    }

    @Unique
    private void nh$copyTagTo(CallbackInfoReturnable<MBDRecipe> cir) {
        MBDRecipe out = cir.getReturnValue();
        if (out != null && (Object) out != (Object) this) {
            ((CircuitTagged) (Object) out).nh$setCircuitTag(this.nh$circuitTag);
        }
    }

    @Inject(method = "copy(Lnet/minecraft/resources/ResourceLocation;)Lcom/lowdragmc/mbd2/api/recipe/MBDRecipe;", at = @At("RETURN"))
    private void nh$copyTagId(ResourceLocation id, CallbackInfoReturnable<MBDRecipe> cir) {
        nh$copyTagTo(cir);
    }

    @Inject(method = "deepCopied(Lnet/minecraft/resources/ResourceLocation;)Lcom/lowdragmc/mbd2/api/recipe/MBDRecipe;", at = @At("RETURN"))
    private void nh$copyTagDeep(ResourceLocation id, CallbackInfoReturnable<MBDRecipe> cir) {
        nh$copyTagTo(cir);
    }

    @Inject(method = "copy()Lcom/lowdragmc/mbd2/api/recipe/MBDRecipe;", at = @At("RETURN"))
    private void nh$copyTagNone(CallbackInfoReturnable<MBDRecipe> cir) {
        nh$copyTagTo(cir);
    }

    @Inject(method = "copy(Lcom/lowdragmc/mbd2/api/recipe/content/ContentModifier;)Lcom/lowdragmc/mbd2/api/recipe/MBDRecipe;", at = @At("RETURN"))
    private void nh$copyTagMod(ContentModifier modifier, CallbackInfoReturnable<MBDRecipe> cir) {
        nh$copyTagTo(cir);
    }

    @Inject(method = "copy(Lcom/lowdragmc/mbd2/api/recipe/content/ContentModifier;Z)Lcom/lowdragmc/mbd2/api/recipe/MBDRecipe;", at = @At("RETURN"))
    private void nh$copyTagModDur(ContentModifier modifier, boolean modifyDuration, CallbackInfoReturnable<MBDRecipe> cir) {
        nh$copyTagTo(cir);
    }

    @Inject(method = "copy(Lcom/lowdragmc/mbd2/api/recipe/content/ContentModifier;ZLcom/lowdragmc/mbd2/api/capability/recipe/IO;)Lcom/lowdragmc/mbd2/api/recipe/MBDRecipe;", at = @At("RETURN"))
    private void nh$copyTagModDurIo(ContentModifier modifier, boolean modifyDuration, IO io, CallbackInfoReturnable<MBDRecipe> cir) {
        nh$copyTagTo(cir);
    }
}
