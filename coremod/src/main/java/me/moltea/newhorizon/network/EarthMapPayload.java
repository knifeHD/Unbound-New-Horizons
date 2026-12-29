package me.moltea.newhorizon.network;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.client.EarthClient;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 地球贴图（S2C）：服务端按世界种子真实地形采样的 RGBA 圆盘贴图（deflate 压缩）。
 * R/G/B = 地表/海水颜色（含水深/山体阴影），A = 陆地度（255 陆地 / 0 水面）；
 * groundY = 贴图中心处地表世界 Y（着色器用它把视觉星球顶端贴在真实地面上）。
 */
public record EarthMapPayload(double centerX, double centerZ, float groundY, float radiusBlocks, int size,
                              boolean flatWorld, byte[] data) implements CustomPacketPayload {

    public static final Type<EarthMapPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "earth_map"));

    public static final StreamCodec<RegistryFriendlyByteBuf, EarthMapPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeDouble(payload.centerX);
                buf.writeDouble(payload.centerZ);
                buf.writeFloat(payload.groundY);
                buf.writeFloat(payload.radiusBlocks);
                buf.writeVarInt(payload.size);
                buf.writeBoolean(payload.flatWorld);
                buf.writeByteArray(payload.data);
            },
            buf -> new EarthMapPayload(buf.readDouble(), buf.readDouble(), buf.readFloat(), buf.readFloat(),
                    buf.readVarInt(), buf.readBoolean(), buf.readByteArray()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(EarthMapPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> EarthClient.acceptMap(payload.centerX, payload.centerZ, payload.groundY,
                payload.radiusBlocks, payload.size, payload.flatWorld, payload.data));
    }
}
