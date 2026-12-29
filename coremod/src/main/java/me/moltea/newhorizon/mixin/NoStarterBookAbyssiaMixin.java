package me.moltea.newhorizon.mixin;

import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 2026-12-27 用户要求：开局不再发放 ABYSSIA 手册（{@code abyssia:abyss_guide_book}）。
 *
 * <p>Abyssia 的 {@code GuideBookFirstLogin.onLogin(PlayerLoggedInEvent)} 在玩家首次登录时
 * 写 {@code PlayerPersisted.abyssia_guide_received} 标记并 {@code inventory.add(guide)}（放不下就掉到地上）。
 * 这里把那次 {@code Inventory.add(ItemStack)} 重定向成“假装成功”：手册不进背包也不落地，
 * 首次登录标记照常写入（之后登录本来就会直接 return）。</p>
 */
@Mixin(targets = "com.abyssia.guide.GuideBookFirstLogin", remap = false)
public abstract class NoStarterBookAbyssiaMixin {

    @Redirect(method = "onLogin",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/player/Inventory;add(Lnet/minecraft/world/item/ItemStack;)Z"))
    private static boolean newHorizon$skipAbyssiaGuide(Inventory inventory, ItemStack stack) {
        return true;
    }
}
