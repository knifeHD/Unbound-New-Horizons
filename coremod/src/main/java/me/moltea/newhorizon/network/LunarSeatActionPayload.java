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
 * 登月火箭实体座位操作（C2S）：乘坐实体时按 1 / 2 等键触发。
 * action 0 = 离开座位，action 1 = 节流阀面板，action 2 = 分级，action 3 = 自动驾驶，action 4 = 返回舱开伞，action 5 = 对接/解除，action 6 = 交换燃料电量
 * （见 {@link LunarRocketEntity#acceptSeatAction}）。
 */
public record LunarSeatActionPayload(int entityId, int action) implements CustomPacketPayload {

    public static final int ACTION_LEAVE = 0;
    public static final int ACTION_THROTTLE = 1;
    /** 分级分离（抛离下一个分级，等同太空键）。 */
    public static final int ACTION_STAGE = 2;
    /** 开关自动驾驶（AP）。 */
    public static final int ACTION_AUTOPILOT = 3;
    /** 展开返回舱降落伞（P 键；整趟飞行只能开一次，任何时候可触发）。 */
    public static final int ACTION_CHUTE = 4;
    /** 对接 / 解除对接（G 键；仅驾驶位；仅质子号有对接口）。 */
    public static final int ACTION_DOCK = 5;
    /** 已对接时交换/平衡燃料与电量（T 键；仅驾驶位）。 */
    public static final int ACTION_TRANSFER = 6;
    /** 虚空时间加速升档（. 键；仅虚空内、非点火/熄火 5 s 内生效）。 */
    public static final int ACTION_WARP_UP = 7;
    /** 虚空时间加速降档（, 键）。 */
    public static final int ACTION_WARP_DOWN = 8;
    /** 手动展开着陆腿（L 键；仅登月火箭、仅手动模式；一级抛离进入二级后可用）。 */
    public static final int ACTION_GEAR = 9;
    /** 紧急逃逸（手操模式 + 逃逸塔未抛弃时可用）：逃逸塔带着驾驶舱高速弹射 5 秒（H 键 / HUD 按钮）。 */
    public static final int ACTION_ESCAPE = 10;

    public static final Type<LunarSeatActionPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "lunar_seat_action"));

    public static final StreamCodec<RegistryFriendlyByteBuf, LunarSeatActionPayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeVarInt(p.entityId);
                buf.writeVarInt(p.action);
            },
            buf -> new LunarSeatActionPayload(buf.readVarInt(), buf.readVarInt()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(LunarSeatActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            Entity entity = player.level().getEntity(payload.entityId);
            if (entity instanceof LunarRocketEntity rocket) {
                rocket.acceptSeatAction(player, payload.action);
            } else if (me.moltea.newhorizon.rocket.VoidDimension.isVoid(player.level())) {
                me.moltea.newhorizon.rocket.VoidService.handleSeatAction(player, payload.action);
            }
        });
    }
}
