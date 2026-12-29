package me.moltea.newhorizon.network;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.client.ComputerClient;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** 自动驾驶火箭电脑状态（S2C）：HUD 显示当前模式/目标/执行状态/解算结果。 */
public record ComputerStatePayload(int entityId, boolean installed, int mode, boolean fromOrbit,
                                   double targetLat, double targetLon, String targetId,
                                   boolean armed, int statusCode, String statusMsg, int tier,
                                   String dockTargetName)
        implements CustomPacketPayload {

    public static final Type<ComputerStatePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "computer_state"));

    /** 状态文本上限（字符数）。放宽到 1024，并在编码时强制截断，避免任意超长文案把客户端踢出连接。 */
    public static final int STATUS_MAX = 1024;

    private static String clip(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max);
    }

    public static final StreamCodec<RegistryFriendlyByteBuf, ComputerStatePayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeVarInt(p.entityId);
                buf.writeBoolean(p.installed);
                buf.writeVarInt(p.mode);
                buf.writeBoolean(p.fromOrbit);
                buf.writeDouble(p.targetLat);
                buf.writeDouble(p.targetLon);
                buf.writeUtf(clip(p.targetId, 128));
                buf.writeBoolean(p.armed);
                buf.writeVarInt(p.statusCode);
                buf.writeUtf(clip(p.statusMsg, STATUS_MAX), STATUS_MAX);
                buf.writeVarInt(p.tier);
                buf.writeUtf(clip(p.dockTargetName, 48), 48);
            },
            buf -> new ComputerStatePayload(buf.readVarInt(), buf.readBoolean(), buf.readVarInt(),
                    buf.readBoolean(), buf.readDouble(), buf.readDouble(), buf.readUtf(128),
                    buf.readBoolean(), buf.readVarInt(), buf.readUtf(STATUS_MAX), buf.readVarInt(), buf.readUtf(48)));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(ComputerStatePayload p, IPayloadContext context) {
        context.enqueueWork(() -> ComputerClient.accept(p));
    }
}
