package me.moltea.newhorizon.mixin;

import liedge.ltxindustries.blockentity.AssemblerBlockEntity;
import me.moltea.newhorizon.ltx.LTXCircuitReactable;
import org.spongepowered.asm.mixin.Mixin;

/** 电路芯片装配机：电路号改变后立刻重查配方。 */
@Mixin(value = AssemblerBlockEntity.class, remap = false)
public abstract class LTXAssemblerMixin implements LTXCircuitReactable {

    @Override
    public void nh$onCircuitChanged() {
        ((LTXBaseRecipeMachineInvoker) (Object) this).nh$reCheckRecipe();
    }
}
