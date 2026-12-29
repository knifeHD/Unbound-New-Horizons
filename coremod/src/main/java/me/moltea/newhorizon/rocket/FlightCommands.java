package me.moltea.newhorizon.rocket;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * 飞行测试命令（在 NewHorizonCore 构造器里挂到 NeoForge.EVENT_BUS）：
 *
 * <pre>
 *   /nhflight go &lt;星球&gt;                 # 用玩家当前 x/z 折算经纬度
 *   /nhflight go &lt;星球&gt; &lt;lon&gt; &lt;lat&gt;     # 指定落点经纬度（lon ∈ [-180,180]，lat ∈ [-90,90]）
 * </pre>
 *
 * <p>当前阶段（M1）没有 3D 过场，直接进溶解遮罩 → 黑屏里切维度 → 融出，用来验证：
 * 溶解着色器、客户端黑屏回执握手、跨维度传送（含载具/乘客）、经纬度落点与安全地表。
 * 火箭发射接线与 3D 过场相机在下一阶段接入 {@link FlightDirector#start}。</p>
 */
public final class FlightCommands {

    private FlightCommands() {
    }

    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("nhflight")
                .then(Commands.literal("go")
                        .then(Commands.argument("planet", StringArgumentType.word())
                                .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(PlanetDefs.ids(), builder))
                                .executes(ctx -> go(ctx, Double.NaN, Double.NaN))
                                .then(Commands.argument("lon", DoubleArgumentType.doubleArg(-180.0, 180.0))
                                        .then(Commands.argument("lat", DoubleArgumentType.doubleArg(-90.0, 90.0))
                                                .executes(ctx -> go(ctx,
                                                        DoubleArgumentType.getDouble(ctx, "lon"),
                                                        DoubleArgumentType.getDouble(ctx, "lat"))))))));

        // 节流阀 GUI：/nhflight throttle 打开界面；/nhflight throttle <0-100> 直接设油门
        dispatcher.register(Commands.literal("nhflight")
                .then(Commands.literal("throttle")
                        .executes(ctx -> openThrottle(ctx))
                        .then(Commands.argument("percent", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, 100))
                                .executes(ctx -> setThrottle(ctx,
                                        com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(ctx, "percent"))))));
    }

    private static int openThrottle(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                me.moltea.newhorizon.network.ThrottleStatePayload.of(true));
        return 1;
    }

    private static int setThrottle(CommandContext<CommandSourceStack> ctx, int percent) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        RocketControl.setThrottle(percent);
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                me.moltea.newhorizon.network.ThrottleStatePayload.of(false));
        ctx.getSource().sendSuccess(() -> Component.literal("节流阀已设为 " + RocketControl.throttle() + "%"), false);
        return 1;
    }

    private static int go(CommandContext<CommandSourceStack> ctx, double lon, double lat) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        String name = StringArgumentType.getString(ctx, "planet");
        PlanetDefs.Planet planet = PlanetDefs.get(name);
        if (planet == null) {
            ctx.getSource().sendFailure(Component.literal("未知星球：" + name
                    + "（可用：" + String.join(", ", PlanetDefs.ids()) + "）"));
            return 0;
        }
        double band = planet.bandHalf();
        if (Double.isNaN(lon)) {
            lon = Mth.clamp(player.getX() / band * 180.0, -180.0, 180.0);
            lat = Mth.clamp(player.getZ() / band * 90.0, -90.0, 90.0);
        }
        FlightPlan plan = FlightPlan.create(player, planet, lon, lat, 0);
        FlightDirector.start(player, plan);
        double flon = lon;
        double flat = lat;
        ctx.getSource().sendSuccess(() -> Component.literal("已提交飞行计划 → " + planet.id()
                + "（经度 " + String.format("%.1f", flon) + "，纬度 " + String.format("%.1f", flat) + "）"), false);
        return 1;
    }
}
