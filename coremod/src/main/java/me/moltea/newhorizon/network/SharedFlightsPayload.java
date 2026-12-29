package me.moltea.newhorizon.network;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.client.ClientFlightShare;
import me.moltea.newhorizon.rocket.LunarFlight;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 多人联机共享飞行快照（S2C，2026-12-22）：
 * 服务端每 2 tick 汇总所有在线玩家正在飞行的火箭（主世界实体 + 虚空航程记录）的完整
 * {@link LunarFlight.State}，广播给全部玩家；其他玩家的星图据此显示位置 / 按 V 查看轨道，
 * 虚空表现层据此在接近时渲染另一枚飞行器，对接 HUD 据此实时显示距离/相对速度/平行度/姿态差。
 */
public record SharedFlightsPayload(List<SharedFlight> flights) implements CustomPacketPayload {

    /** 一条其他玩家的飞行共享记录（rocketId 全局一致：主世界实体 id 与虚空记录同一 id）。 */
    public record SharedFlight(int rocketId, UUID rocketUuid, UUID pilotId, String pilotName, String kind, int variant,
                               int outfitCode, int stageMask, boolean inVoid, String dimId,
                               boolean docked, int dockPartnerVariant, int dockPartnerMask,
                               LunarFlight.State state) {
    }

    public static final Type<SharedFlightsPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "shared_flights"));

    public static final StreamCodec<RegistryFriendlyByteBuf, SharedFlightsPayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                List<SharedFlight> list = p.flights == null ? List.of() : p.flights;
                buf.writeVarInt(list.size());
                for (SharedFlight f : list) {
                    buf.writeVarInt(f.rocketId);
                    buf.writeUUID(f.rocketUuid == null ? new UUID(0L, 0L) : f.rocketUuid);
                    buf.writeUUID(f.pilotId == null ? new UUID(0L, 0L) : f.pilotId);
                    buf.writeUtf(f.pilotName == null ? "" : f.pilotName, 64);
                    buf.writeUtf(f.kind == null ? "" : f.kind, 32);
                    buf.writeVarInt(f.variant);
                    buf.writeVarInt(f.outfitCode);
                    buf.writeVarInt(f.stageMask);
                    buf.writeBoolean(f.inVoid);
                    buf.writeUtf(f.dimId == null ? "" : f.dimId, 128);
                    buf.writeBoolean(f.docked);
                    buf.writeVarInt(f.dockPartnerVariant);
                    buf.writeVarInt(f.dockPartnerMask);
                    writeState(buf, f.state);
                }
            },
            buf -> {
                int n = Math.min(256, buf.readVarInt());
                List<SharedFlight> list = new ArrayList<>(n);
                for (int i = 0; i < n; i++) {
                    int id = buf.readVarInt();
                    UUID ruuid = buf.readUUID();
                    UUID pilot = buf.readUUID();
                    String pilotName = buf.readUtf(64);
                    String kind = buf.readUtf(32);
                    int variant = buf.readVarInt();
                    int outfit = buf.readVarInt();
                    int mask = buf.readVarInt();
                    boolean inVoid = buf.readBoolean();
                    String dim = buf.readUtf(128);
                    boolean docked = buf.readBoolean();
                    int pv = buf.readVarInt();
                    int pm = buf.readVarInt();
                    LunarFlight.State st = readState(buf);
                    list.add(new SharedFlight(id, ruuid, pilot, pilotName, kind, variant, outfit, mask, inVoid, dim,
                            docked, pv, pm, st));
                }
                return new SharedFlightsPayload(list);
            });

    private static void writeState(RegistryFriendlyByteBuf b, LunarFlight.State s) {
        if (s == null) {
            b.writeBoolean(false);
            return;
        }
        b.writeBoolean(true);
        b.writeDouble(s.px());
        b.writeDouble(s.py());
        b.writeDouble(s.pz());
        b.writeDouble(s.vx());
        b.writeDouble(s.vy());
        b.writeDouble(s.vz());
        b.writeDouble(s.prop0());
        b.writeDouble(s.prop1());
        b.writeDouble(s.prop2());
        b.writeDouble(s.missionTime());
        b.writeBoolean(s.launched());
        b.writeBoolean(s.apDone());
        b.writeDouble(s.pitchDeg());
        b.writeDouble(s.headingDeg());
        b.writeDouble(s.qw());
        b.writeDouble(s.qx());
        b.writeDouble(s.qy());
        b.writeDouble(s.qz());
        b.writeDouble(s.wx());
        b.writeDouble(s.wy());
        b.writeDouble(s.wz());
        b.writeBoolean(s.chuteDeployed());
        b.writeDouble(s.chuteFill());
        b.writeDouble(s.shieldDamage());
    }

    private static LunarFlight.State readState(RegistryFriendlyByteBuf b) {
        if (!b.readBoolean()) {
            return null;
        }
        return new LunarFlight.State(
                b.readDouble(), b.readDouble(), b.readDouble(),
                b.readDouble(), b.readDouble(), b.readDouble(),
                b.readDouble(), b.readDouble(), b.readDouble(),
                b.readDouble(), b.readBoolean(), b.readBoolean(),
                b.readDouble(), b.readDouble(),
                b.readDouble(), b.readDouble(), b.readDouble(), b.readDouble(),
                b.readDouble(), b.readDouble(), b.readDouble(),
                b.readBoolean(), b.readDouble(), b.readDouble());
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(SharedFlightsPayload p, IPayloadContext context) {
        context.enqueueWork(() -> ClientFlightShare.accept(p));
    }
}
