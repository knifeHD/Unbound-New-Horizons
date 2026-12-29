package me.moltea.newhorizon.mixin;

import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 2026-12-27 用户要求：开局不再发放 MODJAM 手册（{@code spaceploitation:guide}）。
 *
 * <p>Spaceploitation 的 {@code ServerEvents.onPlayerLoggedIn(PlayerLoggedInEvent)} 会在玩家登录时检查
 * 数据附件 {@code HAS_RECEIVED_GUIDE}，没领过就 {@code inventory.add(guide)}，加不进还 {@code drop} 到地上。
 * 这里把那次 {@code Inventory.add(ItemStack)} 重定向成“假装成功”：不让手册真的进背包，
 * 也不触发地上的掉落分支；后面的 {@code HAS_RECEIVED_GUIDE = true} 和星球卡同步照常执行。</p>
 */
@Mixin(targets = "com.portingdeadmods.spaceploitation.events.ServerEvents", remap = false)
public abstract class NoStarterBookSpaceploitationMixin {

    @Redirect(method = "onPlayerLoggedIn",
            at = @At(value = "INVOKE",
                    target = "Lnet/minecraft/world/entity/player/Inventory;add(Lnet/minecraft/world/item/ItemStack;)Z"))
    private static boolean newHorizon$skipModjamGuide(Inventory inventory, ItemStack stack) {
        return true;
    }
}
