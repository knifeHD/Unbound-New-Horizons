package me.moltea.newhorizon.network;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.rocket.LunarRocketEntity;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 星图机动节点设置/清除（C2S）：客户端星图拖动节点或手柄后发送，服务端写入火箭的 {@code LunarFlight} 节点。
 *
 * @param entityId 火箭实体 id
 * @param active   true = 设置/更新节点；false = 清除
 * @param nodeTime 节点绝对任务时间（s，与实体同步的 missionT 同基准）
 * @param dvP      顺行 Δv（m/s，+ = 加速）
 * @param dvN      法向 Δv（m/s，+ = 轨道法向 h_hat）
 * @param dvR      径向 Δv（m/s，+ = 天顶/外）
 */
public record LunarNodePayload(int entityId, boolean active, double nodeTime, float dvP, float dvN, float dvR)
        implements CustomPacketPayload {

    public static final Type<LunarNodePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "lunar_node"));

    public static final StreamCodec<RegistryFriendlyByteBuf, LunarNodePayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeVarInt(p.entityId);
                buf.writeBoolean(p.active);
                buf.writeDouble(p.nodeTime);
                buf.writeFloat(p.dvP);
                buf.writeFloat(p.dvN);
                buf.writeFloat(p.dvR);
            },
            buf -> new LunarNodePayload(buf.readVarInt(), buf.readBoolean(), buf.readDouble(),
                    buf.readFloat(), buf.readFloat(), buf.readFloat()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(LunarNodePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            Entity entity = player.level().getEntity(payload.entityId);
            if (entity instanceof LunarRocketEntity rocket) {
                rocket.setManeuverNode(player, payload.active, payload.nodeTime, payload.dvP, payload.dvN, payload.dvR);
            } else if (me.moltea.newhorizon.rocket.VoidDimension.isVoid(player.level())) {
                me.moltea.newhorizon.rocket.VoidService.setNode(player, payload.active,
                        payload.nodeTime, payload.dvP, payload.dvN, payload.dvR);
            }
        });
    }
}
