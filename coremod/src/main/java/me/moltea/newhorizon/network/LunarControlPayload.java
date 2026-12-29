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
 * 登月火箭实体驾驶输入（C2S）：驾驶位玩家每 tick 发一次，服务端权威应用。
 *
 * @param entityId      火箭实体 id
 * @param throttleDelta 本 tick 油门增量（Z 键 +2 / X 键 -2，约 50%/s）
 * @param pitchInput    -1 = 低头(W)、+1 = 抬头(S)、0 = 不按
 * @param yawInput      -1 = 左偏航(A)、+1 = 右偏航(D)、0 = 不按
 */
public record LunarControlPayload(int entityId, int throttleDelta, int pitchInput, int yawInput)
        implements CustomPacketPayload {

    public static final Type<LunarControlPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "lunar_control"));

    public static final StreamCodec<RegistryFriendlyByteBuf, LunarControlPayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeVarInt(p.entityId);
                buf.writeByte(p.throttleDelta);
                buf.writeByte(p.pitchInput);
                buf.writeByte(p.yawInput);
            },
            buf -> new LunarControlPayload(buf.readVarInt(), buf.readByte(), buf.readByte(), buf.readByte()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(LunarControlPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            Entity entity = player.level().getEntity(payload.entityId);
            if (entity instanceof LunarRocketEntity rocket) {
                rocket.applyControl(player, payload.throttleDelta, payload.pitchInput, payload.yawInput);
            } else if (me.moltea.newhorizon.rocket.VoidDimension.isVoid(player.level())) {
                me.moltea.newhorizon.rocket.VoidService.applyControl(player,
                        payload.throttleDelta, payload.pitchInput, payload.yawInput);
            }
        });
    }
}
