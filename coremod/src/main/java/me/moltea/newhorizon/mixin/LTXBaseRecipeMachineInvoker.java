package me.moltea.newhorizon.mixin;

import liedge.ltxindustries.blockentity.template.BaseRecipeMachineBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * 暴露 BaseRecipeMachineBlockEntity 的 protected reCheckRecipe()，供电路号变更时立刻重查配方。
 */
@Mixin(value = BaseRecipeMachineBlockEntity.class, remap = false)
public interface LTXBaseRecipeMachineInvoker {

    @Invoker("reCheckRecipe")
    void nh$reCheckRecipe();
}
