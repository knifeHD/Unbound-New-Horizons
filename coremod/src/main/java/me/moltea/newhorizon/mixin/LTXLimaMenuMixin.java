package me.moltea.newhorizon.mixin;

import liedge.limacore.menu.LimaMenu;
import liedge.limacore.network.IndexedStreamData;
import liedge.limacore.registry.game.LimaCoreNetworkSerializers;
import me.moltea.newhorizon.ltx.LTXCircuitMenuSupport;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 截获 LimaCore 菜单的 custom button 数据（id 77）：客户端选了电路号 → 服务端写回机器方块实体。
 * 其它 id 原样放行给 LimaMenu 自己的处理逻辑。
 */
@Mixin(value = LimaMenu.class, remap = false)
public abstract class LTXLimaMenuMixin {

    @Inject(method = "handleCustomButtonData", at = @At("HEAD"), cancellable = true)
    private void nh$handleCircuitButton(ServerPlayer sender, IndexedStreamData<?> streamData, CallbackInfo ci) {
        if (streamData == null || streamData.index() != LTXCircuitMenuSupport.CIRCUIT_BUTTON_ID) {
            return;
        }
        Object ctx = ((LimaMenu<?>) (Object) this).menuContext();
        if (!LTXCircuitMenuSupport.isSupported(ctx)) {
            return;
        }
        Integer value = streamData.tryCast(LimaCoreNetworkSerializers.VAR_INT.get());
        if (value == null) {
            return;
        }
        LTXCircuitMenuSupport.apply(ctx, value);
        ci.cancel();
    }
}
