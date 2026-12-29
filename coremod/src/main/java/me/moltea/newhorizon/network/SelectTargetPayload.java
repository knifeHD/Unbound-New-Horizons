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

/** 客户端 → 服务端：切换节流阀 GUI 里的目标星球（dir = ±1）。 */
public record SelectTargetPayload(int dir) implements CustomPacketPayload {

    public static final Type<SelectTargetPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "select_target"));

    public static final StreamCodec<RegistryFriendlyByteBuf, SelectTargetPayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> buf.writeVarInt(p.dir()),
            buf -> new SelectTargetPayload(buf.readVarInt()));

    public static void send(int dir) {
        PacketDistributor.sendToServer(new SelectTargetPayload(dir >= 0 ? 1 : -1));
    }

    public static void handle(SelectTargetPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            RocketControl.cycleTarget(payload.dir());
            PacketDistributor.sendToPlayer(player, ThrottleStatePayload.of(true));
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
