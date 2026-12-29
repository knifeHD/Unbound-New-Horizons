package me.moltea.newhorizon.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import me.moltea.newhorizon.client.LunarSeatClient;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

/**
 * 驾驶/乘坐登月火箭实体时屏蔽原版按键与鼠标操作（只留 ESC 由 KeyboardHandler 处理；
 * 下船走三次 Shift 确认，由 {@code PlayerRideMixin} 屏蔽原版 Shift 自动下车）：
 * 背包(E)、丢弃(Q)、切视角(F5，改由 {@code LunarSeatClient} 轮询接管)、聊天(T)、指令(/)、
 * 社交、攻击/使用/持续攻击等全部不生效，并清空累积的按键点击队列防止下船后集中触发。
 * 其它模组经 KeyMapping 抢键另由 {@code KeyMappingGuardMixin} 拦截。
 */
@Mixin(Minecraft.class)
public abstract class MinecraftInputMixin {

    @Inject(method = "handleKeybinds", at = @At("HEAD"), cancellable = true)
    private void nh$blockKeybindsWhilePiloting(CallbackInfo ci) {
        if ((LunarSeatClient.ridingLunar() && !me.moltea.newhorizon.client.VoidEvaClient.isEva())) {
            KeyMapping.releaseAll();
            ci.cancel();
        }
    }

    @Inject(method = "startAttack", at = @At("HEAD"), cancellable = true)
    private void nh$blockAttack(CallbackInfoReturnable<Boolean> cir) {
        if ((LunarSeatClient.ridingLunar() && !me.moltea.newhorizon.client.VoidEvaClient.isEva())) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "startUseItem", at = @At("HEAD"), cancellable = true)
    private void nh$blockUseItem(CallbackInfo ci) {
        if ((LunarSeatClient.ridingLunar() && !me.moltea.newhorizon.client.VoidEvaClient.isEva())) {
            ci.cancel();
        }
    }

    @Inject(method = "continueAttack", at = @At("HEAD"), cancellable = true)
    private void nh$blockContinueAttack(boolean leftClick, CallbackInfo ci) {
        if ((LunarSeatClient.ridingLunar() && !me.moltea.newhorizon.client.VoidEvaClient.isEva())) {
            ci.cancel();
        }
    }
}
