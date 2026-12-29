package me.moltea.newhorizon.mixin;

import me.moltea.unbound.progress.Progress;
import me.moltea.unbound.progress.ProgressManager;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 2026-12-27 用户要求：开局不再发放 UNBOUND 星辰日志（{@code unbound:star_journal}）。
 *
 * <p>UNBOUND 的 {@code ProgressManager.tick()} 每 20 tick 调一次 {@code giveJournal(ServerPlayer)}：
 * 只要进度里没有 {@code "journal"} 节点就 {@code grant} 并把星辰日志塞进背包（<b>不检查玩家是否已持有</b>，
 * 所以玩家丢掉/清掉后会被反复发放）。</p>
 *
 * <p>这里在头部直接接管：只把 {@code "journal"} 进度标记补上（避免后续节点卡进度、也避免每 20 tick 重试），
 * 然后取消原方法——不发物品、不弹“星辰日志已发放”提示。</p>
 */
@Mixin(targets = "me.moltea.unbound.progress.ProgressManager", remap = false)
public abstract class NoStarterBookUnboundMixin {

    @Inject(method = "giveJournal", at = @At("HEAD"), cancellable = true)
    private static void newHorizon$skipStarJournal(ServerPlayer player, CallbackInfo ci) {
        if (player != null) {
            try {
                Progress progress = ProgressManager.of(player);
                if (!progress.has("journal")) {
                    progress.add("journal");
                }
            } catch (Throwable ignored) {
                // 兜底：即便进度写入失败也绝不再发星辰日志
            }
        }
        ci.cancel();
    }
}
