package me.moltea.newhorizon.network;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.client.VoidEvaClient;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** 虚空太空行走（EVA）开关同步（S2C）。 */
public record VoidEvaPayload(boolean eva) implements CustomPacketPayload {

    public static final Type<VoidEvaPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "void_eva"));

    public static final StreamCodec<RegistryFriendlyByteBuf, VoidEvaPayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> buf.writeBoolean(p.eva),
            buf -> new VoidEvaPayload(buf.readBoolean()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(VoidEvaPayload p, IPayloadContext context) {
        context.enqueueWork(() -> VoidEvaClient.setEva(p.eva));
    }
}
