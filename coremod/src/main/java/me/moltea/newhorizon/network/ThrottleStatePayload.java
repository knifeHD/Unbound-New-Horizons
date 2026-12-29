package me.moltea.newhorizon.network;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.client.gui.ThrottleScreen;
import me.moltea.newhorizon.rocket.RocketControl;
import net.minecraft.client.Minecraft;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 服务端 → 客户端：节流阀快照（S2C）。
 * {@code openScreen=true} 时顺带打开/刷新节流阀 GUI。
 */
public record ThrottleStatePayload(
        boolean openScreen,
        int throttlePercent,
        String targetId,
        double twrFull,
        double twrActual,
        double dvAvailable,
        double dvRequired,
        double launchDv,
        double departureDv,
        double captureDv,
        double landingDv,
        double phaseAngleDeg,
        double transferDays,
        double synodicDays,
        double burnSecondsAtThrottle,
        boolean canLiftOff,
        boolean enoughDeltaV
) implements CustomPacketPayload {

    public static final Type<ThrottleStatePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "throttle_state"));

    public static final StreamCodec<RegistryFriendlyByteBuf, ThrottleStatePayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeBoolean(p.openScreen);
                buf.writeVarInt(p.throttlePercent);
                buf.writeUtf(p.targetId);
                buf.writeDouble(p.twrFull);
                buf.writeDouble(p.twrActual);
                buf.writeDouble(p.dvAvailable);
                buf.writeDouble(p.dvRequired);
                buf.writeDouble(p.launchDv);
                buf.writeDouble(p.departureDv);
                buf.writeDouble(p.captureDv);
                buf.writeDouble(p.landingDv);
                buf.writeDouble(p.phaseAngleDeg);
                buf.writeDouble(p.transferDays);
                buf.writeDouble(p.synodicDays);
                buf.writeDouble(p.burnSecondsAtThrottle);
                buf.writeBoolean(p.canLiftOff);
                buf.writeBoolean(p.enoughDeltaV);
            },
            buf -> new ThrottleStatePayload(
                    buf.readBoolean(), buf.readVarInt(), buf.readUtf(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readBoolean(), buf.readBoolean()));

    /** 从当前服务端状态打包（供命令/回包使用）。 */
    public static ThrottleStatePayload of(boolean openScreen) {
        RocketControl.Snapshot s = RocketControl.snapshot();
        return new ThrottleStatePayload(openScreen, s.throttlePercent(), s.targetId(),
                s.twrFull(), s.twrActual(), s.dvAvailable(), s.dvRequired(),
                s.launchDv(), s.departureDv(), s.captureDv(), s.landingDv(),
                s.phaseAngleDeg(), s.transferDays(), s.synodicDays(), s.burnSecondsAtThrottle(),
                s.canLiftOff(), s.enoughDeltaV());
    }

    public static void handle(ThrottleStatePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            Minecraft mc = Minecraft.getInstance();
            if (mc.screen instanceof ThrottleScreen screen) {
                screen.apply(payload);
            } else if (payload.openScreen()) {
                mc.setScreen(new ThrottleScreen(payload));
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
