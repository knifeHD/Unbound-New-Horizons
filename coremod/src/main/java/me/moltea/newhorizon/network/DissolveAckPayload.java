package me.moltea.newhorizon.network;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.rocket.FlightDirector;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 溶解黑屏回执（C2S）：客户端屏幕被黑色噪声完全盖住时发回，服务端据此才做跨维度传送。
 * 用回执而不是固定 tick，可避免网络延迟下「服务端已经切了、客户端还没黑」的穿帮。
 */
public record DissolveAckPayload() implements CustomPacketPayload {

    public static final DissolveAckPayload INSTANCE = new DissolveAckPayload();

    public static final Type<DissolveAckPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "dissolve_ack"));

    public static final StreamCodec<RegistryFriendlyByteBuf, DissolveAckPayload> STREAM_CODEC =
            StreamCodec.unit(INSTANCE);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(DissolveAckPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                FlightDirector.onClientCovered(player);
                me.moltea.newhorizon.rocket.VoidService.onClientCovered(player);
            }
        });
    }
}
