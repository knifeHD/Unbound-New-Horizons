package me.moltea.newhorizon.network;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.client.fx.DissolveOverlay;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 太空转场包（S2C，服务端 → 客户端；协议沿用旧名）：
 * <ul>
 *   <li>{@link #OUT}：开始「同色雾收拢 + 短遮罩」（2026-12-27 起不再用黑色噪声溶解），
 *       {@code ticks} 后完全遮住并由客户端回执 {@link DissolveAckPayload}；</li>
 *   <li>{@link #RELEASE}：服务端已在遮罩下切完维度，客户端换新维度环境色并淡出，{@code ticks} 后结束。</li>
 * </ul>
 */
public record DissolvePayload(int stage, int ticks) implements CustomPacketPayload {

    public static final int OUT = 0;
    public static final int RELEASE = 1;

    public static final Type<DissolvePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "dissolve"));

    public static final StreamCodec<RegistryFriendlyByteBuf, DissolvePayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeVarInt(payload.stage);
                buf.writeVarInt(payload.ticks);
            },
            buf -> new DissolvePayload(buf.readVarInt(), buf.readVarInt()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(DissolvePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (payload.stage == OUT) {
                DissolveOverlay.beginOut(payload.ticks);
            } else {
                DissolveOverlay.release(payload.ticks);
            }
        });
    }
}
