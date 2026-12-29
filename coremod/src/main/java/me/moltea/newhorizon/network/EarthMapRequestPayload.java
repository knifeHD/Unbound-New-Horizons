package me.moltea.newhorizon.network;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.worldgen.EarthMapService;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 地球贴图请求（C2S）：客户端飞到高空需要渲染下方星球时发来中心坐标，
 * 服务端按地图种子/群系源采样陆地与水面并回 {@link EarthMapPayload}。
 */
public record EarthMapRequestPayload(double centerX, double centerZ) implements CustomPacketPayload {

    public static final Type<EarthMapRequestPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "earth_map_request"));

    public static final StreamCodec<RegistryFriendlyByteBuf, EarthMapRequestPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeDouble(payload.centerX);
                buf.writeDouble(payload.centerZ);
            },
            buf -> new EarthMapRequestPayload(buf.readDouble(), buf.readDouble()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(EarthMapRequestPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer sp) {
                EarthMapService.handleRequest(sp, payload.centerX, payload.centerZ);
            }
        });
    }
}
