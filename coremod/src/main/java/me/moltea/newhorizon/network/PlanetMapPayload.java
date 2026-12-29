package me.moltea.newhorizon.network;

import java.util.ArrayList;
import java.util.List;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.client.PlanetMapClient;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 行星真实种子数据图（2026-12-23 重做，不再发“已经烘焙好的固定彩色贴图”）：
 * 服务端按该维度真实世界种子采样地形/群系，只下发「数据层」：
 * <ul>
 *   <li>{@code dataPacked}：等经纬网格 RGBA 数据（R=真实群系索引，G=真实高度归一化 0..255，B=保留，A=255），
 *       是待实时计算的地貌/群系观测数据，不是画好的彩色图片；</li>
 *   <li>{@code biomeNames}：群系注册名表；{@code paletteColors}：每个群系的真实地表基色（草/叶/沙/水/岩计算得到）；</li>
 *   <li>{@code reliefGain}：该天体高度坡度→明暗的换算系数（地球 0；月球按真实高差；其它行星按真实地形）。</li>
 * </ul>
 * 客户端星图与虚空着色器每帧用这份数据现算：群系基色 × 实时高度坡向明暗 × 实时漂移云层/尘暴 × 三档明暗，
 * 与玩家实际所在的世界/落点群系一致。
 */
public record PlanetMapPayload(String bodyId, int width, int height, byte[] dataPacked,
                               List<String> biomeNames, int[] paletteColors, float reliefGain)
        implements CustomPacketPayload {

    public static final Type<PlanetMapPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "planet_map"));

    public static final StreamCodec<RegistryFriendlyByteBuf, PlanetMapPayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeUtf(p.bodyId);
                buf.writeVarInt(p.width);
                buf.writeVarInt(p.height);
                buf.writeByteArray(p.dataPacked);
                buf.writeVarInt(p.biomeNames.size());
                for (String n : p.biomeNames) {
                    buf.writeUtf(n == null ? "" : n);
                }
                int[] pal = p.paletteColors == null ? new int[0] : p.paletteColors;
                buf.writeVarInt(pal.length);
                for (int c : pal) {
                    buf.writeInt(c);
                }
                buf.writeFloat(p.reliefGain);
            },
            buf -> {
                String id = buf.readUtf();
                int w = buf.readVarInt();
                int h = buf.readVarInt();
                byte[] data = buf.readByteArray();
                int n = buf.readVarInt();
                List<String> names = new ArrayList<>(n);
                for (int i = 0; i < n; i++) {
                    names.add(buf.readUtf());
                }
                int pn = buf.readVarInt();
                int[] pal = new int[pn];
                for (int i = 0; i < pn; i++) {
                    pal[i] = buf.readInt();
                }
                float gain = buf.readFloat();
                return new PlanetMapPayload(id, w, h, data, names, pal, gain);
            });

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(PlanetMapPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> PlanetMapClient.accept(payload));
    }
}
