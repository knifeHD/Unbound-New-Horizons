package me.moltea.newhorizon.network;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.rocket.LunarRocketEntity;
import me.moltea.newhorizon.rocket.VoidService;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** 自动驾驶火箭电脑操作（C2S）：按钮 1~7 / 星图选点 / 坐标输入。 */
public record LunarComputerPayload(int entityId, int action, double lat, double lon, String targetId)
        implements CustomPacketPayload {

    public static final int ACT_ORBIT = 1;
    public static final int ACT_COORD = 2;
    public static final int ACT_PLANET = 3;
    public static final int ACT_TOGGLE_FROM_ORBIT = 4;
    public static final int ACT_OPEN_SELECT = 5;
    public static final int ACT_EXECUTE = 6;
    public static final int ACT_SET_COORD = 7;
    public static final int ACT_SET_PLANET = 8;
    public static final int ACT_STOP = 9;
    /** 星图选另一架玩家飞行器作为对接程序目标（targetId = 目标火箭 UUID）。 */
    public static final int ACT_SET_DOCK = 10;
    /** 选择「返航地球」程序（目标天体表面/轨道起飞 → 注入 → 地球再入）。 */
    public static final int ACT_RETURN = 11;
    /** 选择「对接程序」（需先用星图 ACT_SET_DOCK 选好另一架玩家飞行器）。 */
    public static final int ACT_DOCK = 12;

    public static final Type<LunarComputerPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "lunar_computer"));

    public static final StreamCodec<RegistryFriendlyByteBuf, LunarComputerPayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeVarInt(p.entityId);
                buf.writeVarInt(p.action);
                buf.writeDouble(p.lat);
                buf.writeDouble(p.lon);
                buf.writeUtf(p.targetId == null ? "" : p.targetId, 64);
            },
            buf -> new LunarComputerPayload(buf.readVarInt(), buf.readVarInt(),
                    buf.readDouble(), buf.readDouble(), buf.readUtf(64)));

    public static void send(int entityId, int action) {
        PacketDistributor.sendToServer(new LunarComputerPayload(entityId, action, 0.0, 0.0, ""));
    }

    public static void sendCoord(int entityId, double lat, double lon) {
        PacketDistributor.sendToServer(new LunarComputerPayload(entityId, ACT_SET_COORD, lat, lon, ""));
    }

    public static void sendPlanet(int entityId, String id) {
        PacketDistributor.sendToServer(new LunarComputerPayload(entityId, ACT_SET_PLANET, 0.0, 0.0, id));
    }

    public static void sendDockTarget(int entityId, java.util.UUID targetRocketUuid) {
        PacketDistributor.sendToServer(new LunarComputerPayload(entityId, ACT_SET_DOCK, 0.0, 0.0,
                targetRocketUuid == null ? "" : targetRocketUuid.toString()));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(LunarComputerPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            Entity entity = player.level().getEntity(payload.entityId);
            if (entity instanceof LunarRocketEntity rocket) {
                rocket.handleComputerAction(player, payload.action, payload.lat, payload.lon, payload.targetId);
            } else if (me.moltea.newhorizon.rocket.VoidDimension.isVoid(player.level())) {
                VoidService.handleComputerAction(player, payload.action, payload.lat, payload.lon, payload.targetId);
            }
        });
    }
}
