package me.moltea.newhorizon.network;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.client.VoidClient;
import me.moltea.newhorizon.rocket.LunarFlight;
import me.moltea.newhorizon.rocket.VoidVoyageData;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 虚空航程同步包（S2C）：虚空内服务端每 tick 推进星图记录后把完整状态推给客户端表现层；
 * {@code action=CLEAR} 表示已离开虚空（客户端收起表现层）。
 */
public record VoidVoyagePayload(int action, int rocketEntityId, String kind, int variant, int outfitCode,
                                int tank, double heatK, boolean burning, double nodeRem,
                                double px, double py, double pz, double vx, double vy, double vz,
                                double prop0, double prop1, double prop2, double missionTime,
                                boolean launched, boolean apDone, double pitchDeg, double headingDeg,
                                double qw, double qx, double qy, double qz,
                                double wx, double wy, double wz,
                                int stageMask, int throttle, boolean autopilot,
                                boolean nodeActive, double nodeTime, double nodeDvP, double nodeDvN, double nodeDvR,
                                boolean chuteDeployed, double chuteFill, double shieldDamage,
                                int dockRole, int dockPartnerVariant, int dockPartnerMask,
                                long frozenGameTime,
                                int warp, boolean autoWarp,
                                String centerId, boolean gearDeployed, int charge, int chargeCap, boolean solarOpen,
                                boolean capsuleOnly,
                                boolean payloadOnly,
                                int escapeState, int escapeTicks,
                                int fuelType) implements CustomPacketPayload {

    public static final int SYNC = 0;
    public static final int CLEAR = 1;

    public static final Type<VoidVoyagePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "void_voyage"));

    public static final StreamCodec<RegistryFriendlyByteBuf, VoidVoyagePayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeVarInt(p.action);
                buf.writeVarInt(p.rocketEntityId);
                buf.writeUtf(p.kind == null ? "" : p.kind);
                buf.writeVarInt(p.variant);
                buf.writeVarInt(p.outfitCode);
                buf.writeVarInt(p.tank);
                buf.writeDouble(p.heatK);
                buf.writeBoolean(p.burning);
                buf.writeDouble(p.nodeRem);
                buf.writeDouble(p.px);
                buf.writeDouble(p.py);
                buf.writeDouble(p.pz);
                buf.writeDouble(p.vx);
                buf.writeDouble(p.vy);
                buf.writeDouble(p.vz);
                buf.writeDouble(p.prop0);
                buf.writeDouble(p.prop1);
                buf.writeDouble(p.prop2);
                buf.writeDouble(p.missionTime);
                buf.writeBoolean(p.launched);
                buf.writeBoolean(p.apDone);
                buf.writeDouble(p.pitchDeg);
                buf.writeDouble(p.headingDeg);
                buf.writeDouble(p.qw);
                buf.writeDouble(p.qx);
                buf.writeDouble(p.qy);
                buf.writeDouble(p.qz);
                buf.writeDouble(p.wx);
                buf.writeDouble(p.wy);
                buf.writeDouble(p.wz);
                buf.writeVarInt(p.stageMask);
                buf.writeVarInt(p.throttle);
                buf.writeBoolean(p.autopilot);
                buf.writeBoolean(p.nodeActive);
                buf.writeDouble(p.nodeTime);
                buf.writeDouble(p.nodeDvP);
                buf.writeDouble(p.nodeDvN);
                buf.writeDouble(p.nodeDvR);
                buf.writeBoolean(p.chuteDeployed);
                buf.writeDouble(p.chuteFill);
                buf.writeDouble(p.shieldDamage);
                buf.writeVarInt(p.dockRole);
                buf.writeVarInt(p.dockPartnerVariant);
                buf.writeVarInt(p.dockPartnerMask);
                buf.writeLong(p.frozenGameTime);
                buf.writeVarInt(p.warp);
                buf.writeBoolean(p.autoWarp);
                buf.writeUtf(p.centerId == null ? "earth" : p.centerId);
                buf.writeBoolean(p.gearDeployed);
                buf.writeVarInt(p.charge);
                buf.writeVarInt(p.chargeCap);
                buf.writeBoolean(p.solarOpen);
                buf.writeBoolean(p.capsuleOnly);
                buf.writeBoolean(p.payloadOnly);
                buf.writeVarInt(p.escapeState);
                buf.writeVarInt(p.escapeTicks);
                buf.writeVarInt(p.fuelType);
            },
            buf -> new VoidVoyagePayload(buf.readVarInt(), buf.readVarInt(), buf.readUtf(),
                    buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                    buf.readDouble(), buf.readBoolean(), buf.readDouble(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readBoolean(), buf.readBoolean(), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readVarInt(), buf.readVarInt(), buf.readBoolean(),
                    buf.readBoolean(), buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readBoolean(), buf.readDouble(), buf.readDouble(), buf.readVarInt(), buf.readVarInt(),
                    buf.readVarInt(), buf.readLong(), buf.readVarInt(), buf.readBoolean(),
                    buf.readUtf(), buf.readBoolean(), buf.readVarInt(), buf.readVarInt(), buf.readBoolean(),
                    buf.readBoolean(), buf.readBoolean(),
                    buf.readVarInt(), buf.readVarInt(), buf.readVarInt()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static VoidVoyagePayload of(int entityId, VoidVoyageData.Voyage v,
                                       boolean burning, double nodeRem, double heatK) {
        return of(entityId, v, burning, nodeRem, heatK, 1, false);
    }

    public static VoidVoyagePayload of(int entityId, VoidVoyageData.Voyage v,
                                       boolean burning, double nodeRem, double heatK,
                                       int warp, boolean autoWarp) {
        LunarFlight.State s = v.state;
        return new VoidVoyagePayload(SYNC, entityId, v.kind, v.variant, v.outfitCode,
                v.tank, heatK, burning, nodeRem,
                s.px(), s.py(), s.pz(), s.vx(), s.vy(), s.vz(),
                s.prop0(), s.prop1(), s.prop2(), s.missionTime(),
                s.launched(), s.apDone(), s.pitchDeg(), s.headingDeg(),
                s.qw(), s.qx(), s.qy(), s.qz(), s.wx(), s.wy(), s.wz(),
                v.stageMask, v.throttle, v.autopilot,
                v.nodeActive, v.nodeTime, v.nodeDvP, v.nodeDvN, v.nodeDvR,
                s.chuteDeployed(), s.chuteFill(), s.shieldDamage(),
                v.dockFollowerId != null ? 1 : (v.dockLeaderId != null ? 2 : 0),
                v.dockPartnerVariant, v.dockPartnerMask, v.frozenGameTime,
                Math.max(1, warp), autoWarp,
                s.centerId() == null ? "earth" : s.centerId(), s.gearDeployed(),
                Math.max(0, v.charge), Math.max(1, v.chargeCap), v.solarOpen, v.capsuleOnly, v.payloadOnly,
                v.escapeState, v.escapeTicks, me.moltea.newhorizon.rocket.RocketFuel.clampType(v.fuelType));
    }

    /**
     * 进入虚空前的预览快照（服端在 OUT 之前发）：让客户端在真正切维度前就能用实时虚空场景着色器
     * 淡入盖住主世界高空画面（自然过渡），而不是切维度时硬切或黑屏。
     */
    public static VoidVoyagePayload preview(me.moltea.newhorizon.rocket.LunarRocketEntity rocket, long gameTime) {
        LunarFlight.State s = rocket.exportFlightState();
        boolean burning = rocket.burning();
        double nodeRem = rocket.flight() != null ? rocket.flight().nodeRemaining() : -1.0;
        return new VoidVoyagePayload(SYNC, rocket.getId(), rocket.kind().idName, rocket.variant(),
                rocket.outfitCode(), rocket.tank(), 0.0, burning, nodeRem,
                s.px(), s.py(), s.pz(), s.vx(), s.vy(), s.vz(),
                s.prop0(), s.prop1(), s.prop2(), s.missionTime(),
                s.launched(), s.apDone(), s.pitchDeg(), s.headingDeg(),
                s.qw(), s.qx(), s.qy(), s.qz(), s.wx(), s.wy(), s.wz(),
                rocket.stageMask(), rocket.throttle(), rocket.autopilot(),
                rocket.nodeActive(), rocket.nodeTime(), rocket.nodeDvP(), rocket.nodeDvN(), rocket.nodeDvR(),
                s.chuteDeployed(), s.chuteFill(), s.shieldDamage(),
                0, 0, 0, gameTime,
                1, false,
                s.centerId() == null ? "earth" : s.centerId(), s.gearDeployed(),
                rocket.powerPermille(), 1000, false, rocket.capsuleOnly(), rocket.payloadOnly(),
                rocket.escapeState(), rocket.escapeTicks(),
                me.moltea.newhorizon.rocket.RocketFuel.clampType(rocket.fuelType()));
    }

    public static VoidVoyagePayload clear(int entityId) {
        return new VoidVoyagePayload(
                CLEAR, entityId, "", 0, 0, 1,
                0.0, false, 0.0,
                0.0, 0.0, 0.0, 0.0, 0.0, 0.0,
                0.0, 0.0, 0.0, 0.0,
                false, false, 0.0, 0.0,
                0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0,
                0, 0, false,
                false, -1.0, 0.0, 0.0, 0.0,
                false, 0.0, 0.0,
                0, 0, 0,
                0L,
                1, false,
                "earth", false, 0, 1, false, false, false, 0, 0,
                me.moltea.newhorizon.rocket.RocketFuel.KEROSENE);
    }

    public static void handle(VoidVoyagePayload p, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (p.action == CLEAR) {
                // 退出虚空的无缝转场：切维度后的加载期仍需继续画太空场景作桥，别立刻清掉表现层数据
                if (!me.moltea.newhorizon.client.fx.DissolveOverlay.keepVoidForBridge()) {
                    VoidClient.clear();
                }
            } else {
                VoidClient.accept(p);
            }
        });
    }
}
