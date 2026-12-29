package me.moltea.newhorizon.network;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.client.VenusQuakeClient;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** 金星活火山喷发震动（S2C）：强度 0~1、持续 tick、相位种子。 */
public record VenusQuakePayload(float intensity, int durationTicks, long seed) implements CustomPacketPayload {

    public static final Type<VenusQuakePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "venus_quake"));

    public static final StreamCodec<RegistryFriendlyByteBuf, VenusQuakePayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeFloat(p.intensity);
                buf.writeInt(p.durationTicks);
                buf.writeLong(p.seed);
            },
            buf -> new VenusQuakePayload(buf.readFloat(), buf.readInt(), buf.readLong()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(VenusQuakePayload p, IPayloadContext context) {
        context.enqueueWork(() -> VenusQuakeClient.onQuake(p));
    }
}
