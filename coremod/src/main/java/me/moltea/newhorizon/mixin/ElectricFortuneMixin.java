package me.moltea.newhorizon.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import me.moltea.newhorizon.item.ElectricChainsawItem;
import me.moltea.newhorizon.item.ElectricDrillItem;
import net.minecraft.core.Holder;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;

/**
 * 电动钻头 / 电动链锯：时运（Fortune）附魔效果 ×2（2026-12-26 用户定稿）。
 *
 * <p>在 {@code EnchantmentHelper.getItemEnchantmentLevel(Holder<Enchantment>, ItemStack)} 的
 * RETURN 处注入：手持的是电动钻头或电动链锯、且查询的是 {@code minecraft:fortune} 时，
 * 返回的等级 ×2（如时运 III 按 VI 结算）。原版战利品表 {@code apply_bonus}（时运公式）
 * 正是通过该方法读取等级，因此矿石/作物等掉落加成即时翻倍；其它工具/其它附魔不受影响。
 */
@Mixin(EnchantmentHelper.class)
public abstract class ElectricFortuneMixin {

    @Inject(method = "getItemEnchantmentLevel(Lnet/minecraft/core/Holder;Lnet/minecraft/world/item/ItemStack;)I",
            at = @At("RETURN"), cancellable = true)
    private static void ubDoubleFortune(Holder<Enchantment> enchantment, ItemStack stack,
                                        CallbackInfoReturnable<Integer> cir) {
        int level = cir.getReturnValue();
        if (level <= 0) {
            return;
        }
        if (!(stack.getItem() instanceof ElectricDrillItem)
                && !(stack.getItem() instanceof ElectricChainsawItem)) {
            return;
        }
        if (!enchantment.is(Enchantments.FORTUNE)) {
            return;
        }
        cir.setReturnValue(level * 2);
    }
}
