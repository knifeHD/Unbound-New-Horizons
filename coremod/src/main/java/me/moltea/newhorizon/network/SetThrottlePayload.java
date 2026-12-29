package me.moltea.newhorizon.network;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.rocket.RocketControl;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** 客户端 → 服务端：设置节流阀百分比 0~100。服务端更新后回发全量快照。 */
public record SetThrottlePayload(int percent) implements CustomPacketPayload {

    public static final Type<SetThrottlePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "set_throttle"));

    public static final StreamCodec<RegistryFriendlyByteBuf, SetThrottlePayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> buf.writeVarInt(p.percent()),
            buf -> new SetThrottlePayload(buf.readVarInt()));

    public static void send(int percent) {
        PacketDistributor.sendToServer(new SetThrottlePayload(percent));
    }

    public static void handle(SetThrottlePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            int before = RocketControl.throttle();
            RocketControl.setThrottle(payload.percent());
            if (RocketControl.throttle() != before) {
                NewHorizonCore.LOG.info("[NH-Throttle] {} 节流阀 {}% -> {}%",
                        player.getScoreboardName(), before, RocketControl.throttle());
            }
            PacketDistributor.sendToPlayer(player, ThrottleStatePayload.of(true));
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
