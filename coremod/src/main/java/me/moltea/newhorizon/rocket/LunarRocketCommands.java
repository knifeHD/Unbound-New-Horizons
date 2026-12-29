package me.moltea.newhorizon.rocket;

import java.util.List;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.registry.NHEntities;

/**
 * 登月火箭实体测试命令 {@code /nhrocket}（挂在 NeoForge.EVENT_BUS 的 RegisterCommandsEvent 上）：
 *
 * <pre>
 *   /nhrocket stage           # 按 逃逸塔 → 一级 → 二级 抛掉下一级（本体 1 实体拆 2 实体，残骸 20s 销毁）
 *   /nhrocket engine on|off   # 油门 100% / 0%（点火后由飞行动力学驱动尾焰/推力/耗油）
 *   /nhrocket throttle &lt;pct&gt;  # 直接设油门 0..100
 *   /nhrocket ap on|off       # 开关自动驾驶（AP：重力转弯 + 远地点圆化）
 *   /nhrocket launch &lt;vy&gt;     # 点火起飞（油门 100%，vy 仅作兼容保留）
 *   /nhrocket heat &lt;K&gt;        # 直接设箭体温度（>2200K 下一 tick 过热爆炸）
 *   /nhrocket explode         # 直接引爆（测试乘员殉爆/爆炸特效/不可逆）
 *   /nhrocket info            # 打印状态（分级/燃料/油门/AP/高度/速度/远近地点/Δv/温度/乘客）
 * </pre>
 *
 * <p>目标选择：玩家正骑着的登月火箭优先，否则取 96 格内最近的一枚。</p>
 */
public final class LunarRocketCommands {

    private LunarRocketCommands() {
    }

    public static void register(net.neoforged.neoforge.event.RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(Commands.literal("nhrocket")
                .then(Commands.literal("spawn")
                        .then(Commands.argument("kind", com.mojang.brigadier.arguments.StringArgumentType.word())
                                .executes(ctx -> spawn(ctx, ""))
                                .then(Commands.argument("options", com.mojang.brigadier.arguments.StringArgumentType.greedyString())
                                        .executes(ctx -> spawn(ctx, com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "options"))))))
                .then(Commands.literal("stage").executes(LunarRocketCommands::stage))
                .then(Commands.literal("engine")
                        .then(Commands.literal("on").executes(ctx -> engine(ctx, true)))
                        .then(Commands.literal("off").executes(ctx -> engine(ctx, false))))
                .then(Commands.literal("throttle")
                        .then(Commands.argument("pct", DoubleArgumentType.doubleArg(0.0, 100.0))
                                .executes(LunarRocketCommands::throttle)))
                .then(Commands.literal("ap")
                        .then(Commands.literal("on").executes(ctx -> ap(ctx, true)))
                        .then(Commands.literal("off").executes(ctx -> ap(ctx, false))))
                .then(Commands.literal("launch")
                        .then(Commands.argument("vy", DoubleArgumentType.doubleArg(0.0, 50.0))
                                .executes(LunarRocketCommands::launch)))
                .then(Commands.literal("heat")
                        .then(Commands.argument("kelvin", DoubleArgumentType.doubleArg(0.0, 100000.0))
                                .executes(LunarRocketCommands::heat)))
                .then(Commands.literal("explode").executes(LunarRocketCommands::explode))
                .then(Commands.literal("info").executes(LunarRocketCommands::info))
                .then(Commands.literal("computer")
                        .then(Commands.literal("orbit").executes(ctx -> computer(ctx, 1, 0, 0, "")))
                        .then(Commands.literal("coord")
                                .then(Commands.argument("lat", DoubleArgumentType.doubleArg(-89.0, 89.0))
                                        .then(Commands.argument("lon", DoubleArgumentType.doubleArg(-180.0, 180.0))
                                                .executes(ctx -> computer(ctx, 7,
                                                        DoubleArgumentType.getDouble(ctx, "lat"),
                                                        DoubleArgumentType.getDouble(ctx, "lon"), "")))))
                        .then(Commands.literal("planet")
                                .then(Commands.argument("id", com.mojang.brigadier.arguments.StringArgumentType.word())
                                        .executes(ctx -> computer(ctx, 8, 0, 0,
                                                com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "id")))))
                        .then(Commands.literal("fromorbit").executes(ctx -> computer(ctx, 4, 0, 0, "")))
                        .then(Commands.literal("start").executes(ctx -> computer(ctx, 6, 0, 0, "")))
                        .then(Commands.literal("stop").executes(ctx -> computer(ctx, 9, 0, 0, "")))
                        .then(Commands.literal("info").executes(LunarRocketCommands::computerInfo))));
    }

    private static LunarRocketEntity target(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        if (player.getVehicle() instanceof LunarRocketEntity riding) {
            return riding;
        }
        List<LunarRocketEntity> found = player.level().getEntitiesOfClass(LunarRocketEntity.class,
                player.getBoundingBox().inflate(96.0), e -> true);
        LunarRocketEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (LunarRocketEntity e : found) {
            double d = e.distanceToSqr(player);
            if (d < bestDist) {
                bestDist = d;
                best = e;
            }
        }
        return best;
    }

    private static int computer(CommandContext<CommandSourceStack> ctx, int action, double lat, double lon, String id)
            throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        LunarRocketEntity rocket = target(ctx);
        if (rocket == null) {
            ctx.getSource().sendFailure(Component.literal("附近没有火箭实体"));
            return 0;
        }
        if (!rocket.hasComputer()) {
            ctx.getSource().sendFailure(Component.literal("这枚火箭没有安装「自动驾驶火箭电脑」模块"));
            return 0;
        }
        rocket.handleComputerAction(player, action, lat, lon, id);
        ctx.getSource().sendSuccess(() -> Component.literal("电脑：" + rocket.computer().statusMsg), false);
        return 1;
    }

    private static int computerInfo(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        LunarRocketEntity rocket = target(ctx);
        if (rocket == null) {
            ctx.getSource().sendFailure(Component.literal("附近没有火箭实体"));
            return 0;
        }
        RocketComputer c = rocket.computer();
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(
                "电脑 installed=%s mode=%s armed=%s status=%d msg=%s",
                rocket.hasComputer(), c.modeName(), c.armed, c.statusCode, c.statusMsg)), false);
        return 1;
    }

    private static int stage(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        LunarRocketEntity rocket = target(ctx);
        if (rocket == null) {
            ctx.getSource().sendFailure(Component.literal("附近 96 格内没有火箭实体"));
            return 0;
        }
        RocketKind.StageDef before = nextStage(rocket);
        LunarRocketEntity debris = rocket.jettisonNext();
        if (debris == null) {
            ctx.getSource().sendFailure(Component.literal("这枚" + rocket.kind().zhName + "没有可抛离的分级了（只剩载人/载荷段）"));
            return 0;
        }
        ctx.getSource().sendSuccess(() -> Component.literal("已抛离 " + (before == null ? "?" : before.id())
                + " → 新残骸实体 id=" + debris.getId() + "（20 秒后销毁）；本体剩余分级："
                + stagesText(rocket)), false);
        return 1;
    }

    private static RocketKind.StageDef nextStage(LunarRocketEntity rocket) {
        for (RocketKind.StageDef spec : rocket.kind().jettisonOrder()) {
            if (rocket.hasStage(spec)) {
                return spec;
            }
        }
        return null;
    }

    private static int engine(CommandContext<CommandSourceStack> ctx, boolean on) throws CommandSyntaxException {
        LunarRocketEntity rocket = target(ctx);
        if (rocket == null) {
            ctx.getSource().sendFailure(Component.literal("附近 96 格内没有火箭实体"));
            return 0;
        }
        if (rocket.isDebris()) {
            ctx.getSource().sendFailure(Component.literal("目标是抛离残骸，不能点火"));
            return 0;
        }
        rocket.setThrottle(on ? 100 : 0);
        if (on) {
            rocket.setAutopilot(false);
        }
        ctx.getSource().sendSuccess(() -> Component.literal("油门已设为 " + (on ? "100%" : "0%")
                + (on ? "（发动机按飞行动力学点火产生推力）" : "（熄火）")), false);
        return 1;
    }

    private static int throttle(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        LunarRocketEntity rocket = target(ctx);
        if (rocket == null) {
            ctx.getSource().sendFailure(Component.literal("附近 96 格内没有火箭实体"));
            return 0;
        }
        int pct = (int) Math.round(DoubleArgumentType.getDouble(ctx, "pct"));
        rocket.setThrottle(pct);
        ctx.getSource().sendSuccess(() -> Component.literal("油门设为 " + rocket.throttle() + "%"), false);
        return 1;
    }

    private static int ap(CommandContext<CommandSourceStack> ctx, boolean on) throws CommandSyntaxException {
        LunarRocketEntity rocket = target(ctx);
        if (rocket == null) {
            ctx.getSource().sendFailure(Component.literal("附近 96 格内没有火箭实体"));
            return 0;
        }
        rocket.setAutopilot(on);
        ctx.getSource().sendSuccess(() -> Component.literal("自动驾驶已" + (on ? "开启（自动重力转弯 + 远地点圆化）" : "关闭（手动 WASD 操控）")), false);
        return 1;
    }

    private static int launch(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        LunarRocketEntity rocket = target(ctx);
        if (rocket == null) {
            ctx.getSource().sendFailure(Component.literal("附近 96 格内没有火箭实体"));
            return 0;
        }
        rocket.setAutopilot(false);
        if (rocket.flight() != null) {
            rocket.flight().setPitchDeg(90.0);
            rocket.flight().setHeadingDeg(90.0);
        }
        rocket.setThrottle(100);
        ctx.getSource().sendSuccess(() -> Component.literal(
                "已点火起飞（油门 100%，垂直姿态；W/S 俯仰、A/D 偏航、C 自动驾驶）"), false);
        return 1;
    }

    private static int heat(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        LunarRocketEntity rocket = target(ctx);
        if (rocket == null) {
            ctx.getSource().sendFailure(Component.literal("附近 96 格内没有火箭实体"));
            return 0;
        }
        double k = DoubleArgumentType.getDouble(ctx, "kelvin");
        rocket.setHeatK(k);
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(
                "箭体温度设为 %.0f K（上限 %.0f K）", k, LunarRocketEntity.LIMITS.maxTempK())), false);
        return 1;
    }

    private static int explode(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        LunarRocketEntity rocket = target(ctx);
        if (rocket == null) {
            ctx.getSource().sendFailure(Component.literal("附近 96 格内没有火箭实体"));
            return 0;
        }
        rocket.destroy(new RocketDamage.Result(RocketDamage.Cause.CRASH, 9999.0, LunarRocketEntity.LIMITS.crashToleranceMps()));
        ctx.getSource().sendSuccess(() -> Component.literal("已引爆" + rocket.kind().zhName + "（爆炸解体 + 乘员殉爆）"), false);
        return 1;
    }

    private static int info(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        LunarRocketEntity rocket = target(ctx);
        if (rocket == null) {
            ctx.getSource().sendFailure(Component.literal("附近 96 格内没有火箭实体"));
            return 0;
        }
        StringBuilder sb = new StringBuilder();
        sb.append(rocket.kind().zhName).append(" id=").append(rocket.getId())
                .append(" 型号=").append(rocket.kind().idName).append('/').append(rocket.variant())
                .append(" 分级=[").append(stagesText(rocket)).append(']')
                .append(" 燃料=").append(rocket.fuel()).append('/').append(rocket.tank())
                .append(" 油门=").append(rocket.throttle()).append('%')
                .append(" AP=").append(rocket.autopilot() ? "开" : "关")
                .append(" 座位=").append(rocket.getPassengers().size()).append('/').append(rocket.maxSeats())
                .append(rocket.isDebris() ? " [残骸]" : "")
                .append(rocket.launched() ? " [飞行]" : " [地面]")
                .append(String.format(" 位置=(%.1f, %.1f, %.1f) 高度=%.1f km", rocket.getX(), rocket.getY(), rocket.getZ(), rocket.altM() / 1000.0))
                .append(String.format(" 速度=%.1f m/s(垂%.1f) 远地点=%.1f km 近地点=%.1f km 倾角=%.1f°",
                        rocket.speedMps(), rocket.vspeedMps(), rocket.apoM() / 1000.0, rocket.periM() / 1000.0, rocket.inclDeg()))
                .append(String.format(" 姿态=俯仰%.0f°/航向%.0f°", rocket.pitchDeg(), rocket.headingDeg()))
                .append(String.format(" 分级Δv=%.0f/%.0f/%.0f 总=%.0f", rocket.dvS1(), rocket.dvS2(), rocket.dvS3(), rocket.dvTotal()))
                .append(String.format(" 温度=%.0fK 点火=%s", rocket.heatK(), rocket.engineOn()));
        ctx.getSource().sendSuccess(() -> Component.literal(sb.toString()), false);
        return 1;
    }

    private static String stagesText(LunarRocketEntity rocket) {
        int mask = rocket.stageMask();
        StringBuilder sb = new StringBuilder();
        for (RocketKind.StageDef spec : rocket.kind().stages()) {
            if ((mask & spec.bit()) != 0) {
                if (sb.length() > 0) {
                    sb.append(',');
                }
                sb.append(spec.id());
            }
        }
        return sb.length() == 0 ? "无" : sb.toString();
    }

    // ══════════════════════════════════════════════════════════════════════
    // 调试生成：/nhrocket spawn <kind> [key=value ...]
    // ══════════════════════════════════════════════════════════════════════

    /**
     * 调试工具：在当前维度、玩家脚下直接生成一枚指定状态的火箭实体（不依赖发射台/方块结构），
     * 方便反复验证返航程序、着陆器、轨道注入等而不用重新飞一遍。
     *
     * <pre>
     *   /nhrocket spawn lunar
     *   /nhrocket spawn proton [variant=0|1] [stage=full|all|2|3|mask=4] [fuel=0..1] [fueltype=kerosene|hydrolox]
     *   /nhrocket spawn mars   [fuel=1] [computer=hv] [mode=return] [armed=true]     # 火星地表仅三级着陆器(荷载段)
     *   /nhrocket spawn venus  [...]                                                  # 金星地表仅三级着陆器
     *   /nhrocket spawn venusreturn [fuel=0.5]                                         # 金星地表返航测试（三级荷载段/HV/返航/已武装）
     *   /nhrocket spawn proton variant=0 mask=4 payload=true alt=150 orbit=true computer=hv mode=return armed=true
     *   /nhrocket spawn proton mask=4 alt=150 computer=hv mode=return armed=true      # 火星轨道环轨待返航
     *   /nhrocket spawn capsule [alt=60] mode=return armed=true                       # 仅返回舱（再入/伞降）
     *   /nhrocket spawn return [alt=120]                                               # 地球大气层返回段（主世界，返回舱立即再入）
     *   /nhrocket spawn proton dim=void ...? （不提供：轨道/高空生成越 20 km 会自动无缝切入虚空）
     * </pre>
     *
     * 选项（空格分隔，顺序任意）：
     * <ul>
     *   <li>{@code variant=0|1} 质子号变体（0=火星构型 / 1=金星构型）；</li>
     *   <li>{@code mask=整数} 或 {@code stage=full|all|2|3}：分级位掩码（3 = 仅三级；默认满级全在）；</li>
     *   <li>{@code payload=true|false}：质子号仅荷载段（着陆器外观/座位/质量）；</li>
     *   <li>{@code capsule=true|false}：质子号仅返回舱（抛掉着陆级，再入伞降）；</li>
     *   <li>{@code fuel=0..1} 各级推进剂占满箱比例（默认 1.0 满油）；{@code fueltype=kerosene|hydrolox}；</li>
     *   <li>{@code computer=hv|lv|none} 程序电脑模块（默认 proton → hv、lunar → lv）；{@code power=0..1} 电量；</li>
     *   <li>{@code alt=千米} 生成高度（默认 0 地表；&gt;0 时默认给圆轨道水平速度，{@code orbit=false} 则零速悬空）；</li>
     *   <li>{@code ride=true|false} 自动把命令玩家放进驾驶位（默认 true，否则电脑不能按 6 武装）；</li>
     *   <li>{@code mode=return|orbit|planet:&lt;id&gt;|coord:&lt;lat&gt;,&lt;lon&gt;} 预选程序；{@code armed=true} 直接按 6 执行。</li>
     * </ul>
     */
    private static int spawn(CommandContext<CommandSourceStack> ctx, String optStr) throws CommandSyntaxException {
        ServerPlayer player = ctx.getSource().getPlayerOrException();
        net.minecraft.server.level.ServerLevel level = player.serverLevel();
        String kindArg = com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "kind").toLowerCase(java.util.Locale.ROOT);
        RocketKind kind;
        int variant = 0;
        int mask = -1;
        boolean presetPayload = false;
        boolean presetCapsule = false;
        boolean presetReentry = false;
        boolean presetVenusRet = false;
        switch (kindArg) {
            case "lunar", "moon", "登月", "登月火箭" -> kind = RocketKind.LUNAR;
            case "proton", "质子", "质子号" -> kind = RocketKind.PROTON;
            case "mars", "mars_lander", "proton_mars", "火星", "火星着陆器" -> {
                kind = RocketKind.PROTON;
                variant = 0;
                mask = 4;
                presetPayload = true;
            }
            case "venus", "venus_lander", "proton_venus", "金星", "金星着陆器" -> {
                kind = RocketKind.PROTON;
                variant = 1;
                mask = 4;
                presetPayload = true;
            }
            case "venusreturn", "venus_return", "venusret", "venus_ret",
                    "金星返航", "金星返航测试", "金星起飞返航" -> {
                // 2026-12-27：金星地表起飞 → 入轨 → 等窗口 → 返回地球注入 的一键测试预设：
                // 仅三级荷载段(variant=1 payloadOnly)、默认 50% 推进剂（≈5438 kg，贴近实战返回金星时的余量）、
                // HV 电脑 + 返航程序默认已武装。必须站在 unbound:venus 维度使用。
                kind = RocketKind.PROTON;
                variant = 1;
                mask = 4;
                presetPayload = true;
                presetVenusRet = true;
            }
            case "capsule", "return_capsule", "返回舱" -> {
                kind = RocketKind.PROTON;
                mask = 4;
                presetCapsule = true;
            }
            case "return", "reentry", "earth_return", "earthreturn", "atmo",
                    "返回段", "地球返回", "大气层返回" -> {
                // 2026-12-27 用户要求：直接从地球大气层附近返回段开始测试（不用每次飞两趟返航）
                kind = RocketKind.PROTON;
                variant = 0;
                mask = 4;
                presetCapsule = true;
                presetReentry = true;
            }
            default -> {
                ctx.getSource().sendFailure(Component.literal(
                        "未知火箭类型: " + kindArg + "（可用: lunar / proton / mars / venus / venusreturn / capsule / return）"));
                return 0;
            }
        }
        if (mask < 0) {
            mask = kind.allMask();
        }

        double fuel = 1.0;
        boolean fuelExplicit = false;
        int ftype = 0;
        String computer = (kind == RocketKind.PROTON ? "hv" : "lv");
        double power = 1.0;
        double altKm = 0.0;
        boolean orbit = true;
        boolean ride = true;
        boolean payload = presetPayload;
        boolean capsule = presetCapsule;
        boolean armed = false;
        boolean armedExplicit = false;
        String mode = null;

        for (String tok : optStr.trim().split("\\s+")) {
            if (tok.isEmpty()) {
                continue;
            }
            String k;
            String v;
            int eq = tok.indexOf('=');
            if (eq < 0) {
                k = tok.toLowerCase(java.util.Locale.ROOT);
                v = "true";
            } else {
                k = tok.substring(0, eq).toLowerCase(java.util.Locale.ROOT);
                v = tok.substring(eq + 1);
            }
            try {
                switch (k) {
                    case "variant" -> variant = Integer.parseInt(v);
                    case "mask" -> mask = Integer.decode(v.startsWith("0x") ? v : v.startsWith("0X") ? v : v);
                    case "stage" -> {
                        String sl = v.toLowerCase(java.util.Locale.ROOT);
                        if (sl.equals("full") || sl.equals("all")) {
                            mask = kind.allMask();
                        } else if (sl.equals("3") || sl.equals("third") || sl.equals("3rd")) {
                            mask = 4;
                        } else if (sl.equals("2")) {
                            mask = 6;
                        } else if (sl.equals("12") || sl.equals("first2")) {
                            mask = 3;
                        } else {
                            mask = Integer.parseInt(sl, 0);
                        }
                    }
                    case "fuel" -> {
                        fuel = Double.parseDouble(v);
                        fuelExplicit = true;
                    }
                    case "fueltype" -> ftype = (v.equalsIgnoreCase("hydrolox") || v.equals("1")) ? 1 : 0;
                    case "computer" -> computer = v.toLowerCase(java.util.Locale.ROOT);
                    case "power", "charge" -> power = Double.parseDouble(v);
                    case "alt" -> altKm = Double.parseDouble(v);
                    case "orbit" -> orbit = parseBool(v);
                    case "ride" -> ride = parseBool(v);
                    case "payload", "payloadonly" -> payload = parseBool(v);
                    case "capsule", "capsuleonly" -> capsule = parseBool(v);
                    case "armed", "arm", "start" -> {
                        armed = parseBool(v);
                        armedExplicit = true;
                    }
                    case "mode" -> mode = v;
                    default -> {
                        ctx.getSource().sendFailure(Component.literal("未知选项: " + k));
                        return 0;
                    }
                }
            } catch (Exception e) {
                ctx.getSource().sendFailure(Component.literal("选项格式错误: " + tok));
                return 0;
            }
        }
        if (kind == RocketKind.LUNAR) {
            payload = false;
            capsule = false;
        }
        if (presetVenusRet) {
            if (!"venus".equals(level.dimension().location().getPath())) {
                ctx.getSource().sendFailure(Component.literal(
                        "金星返航预设必须在金星维度（unbound:venus）地面使用（当前: " + level.dimension().location()
                                + "）；请先传送到金星地表，例如：/execute in unbound:venus run tp @s <x> <y> <z>"));
                return 0;
            }
            if (!fuelExplicit) {
                fuel = 0.5; // ≈5438 kg 三级推进剂，贴近实战从金星着陆状态返航的余量
            }
            computer = "hv";
            if (mode == null || mode.isEmpty()) {
                mode = "return";
            }
            if (!armedExplicit) {
                armed = true;
            }
        }
        if (presetReentry) {
            if (!net.minecraft.world.level.Level.OVERWORLD.equals(level.dimension())) {
                ctx.getSource().sendFailure(Component.literal(
                        "返回段预设必须在主世界使用（当前维度: " + level.dimension().location() + "）；"
                                + "该预设模拟质子号返回舱再入地球大气并自动开伞着陆"));
                return 0;
            }
            if (altKm <= 0.0) {
                altKm = 120.0; // 地球大气层顶附近默认
            }
            // 该预设入口速度固定为真实返航 11354 m/s / vr -1158 m/s：60 km 以下过载过大、130 km 以上空气太稀会飞离，
            // 仿真标定 60~130 km 均可正常再入开伞并安全触地（峰值 19~42 G < 50 G）。
            altKm = Math.max(60.0, Math.min(130.0, altKm));
            // 该预设入口速度固定为真实返航 11354 m/s / vr -1158 m/s：60 km 以下过载过大、130 km 以上空气太稀会飞离，
            // 仿真标定 60~130 km 均可正常再入开伞并安全触地（峰值 19~42 G < 50 G）。
            altKm = Math.max(60.0, Math.min(130.0, altKm));
            fuel = 0.0;
            capsule = true;
            payload = false;
            computer = "hv";
            if (mode == null || mode.isEmpty()) {
                mode = "return";
            }
            if (!armedExplicit) {
                armed = true; // 返回段默认直接执行程序（等价于按 6）
            }
        }
        mask &= kind.allMask();
        if (mask == 0) {
            ctx.getSource().sendFailure(Component.literal("分级掩码不能为 0"));
            return 0;
        }
        fuel = Math.max(0.0, Math.min(1.0, fuel));
        power = Math.max(0.0, Math.min(1.0, power));
        if (altKm < 0.0) {
            altKm = 0.0;
        }

        LunarRocketEntity rocket = NHEntities.LUNAR_ROCKET.get().create(level);
        if (rocket == null) {
            ctx.getSource().sendFailure(Component.literal("火箭实体创建失败"));
            return 0;
        }
        // 位置先定在玩家脚下（ensureFlight 用实体当前 X/Y/Z 当发射台锚点）
        double sx = player.getX();
        double sy = player.getY();
        double sz = player.getZ();
        if (presetVenusRet) {
            // 2026-12-27：金星返航预设按脚下真实地表落位（避免玩家站在半砖/草径等位置时 padY 偏低把着陆器埋进地里）
            // 荷载段 proton_*_landed 视觉锚点 = 40px/16 = 2.5 格（模型中心到底部）。
            int gyt = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    net.minecraft.util.Mth.floor(sx), net.minecraft.util.Mth.floor(sz));
            sy = gyt + 2.5;
        }
        // 2026-12-27：地表生成避让现有火箭——若 18 格内有其它火箭（如上一枚未清除的测试着陆器），
        // 直接在原地生成会重叠：点火上升约 0.5 s 就达到 ≥25 m/s 相对速度，触发高速碰撞判定 → 双方爆炸并炸死玩家。
        // 自动向外找最近的空位（20/28/36/44 格环 × 16 方向）放置新火箭，不再原地叠出新旧相撞。
        String spawnShiftNote = "";
        if (altKm <= 0.0 && !presetReentry) {
            final double safeR = 18.0;
            final int bx0 = net.minecraft.util.Mth.floor(sx);
            final int bz0 = net.minecraft.util.Mth.floor(sz);
            final int baseGround = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx0, bz0);
            final double yOff = sy - baseGround;
            java.util.List<LunarRocketEntity> others = level.getEntitiesOfClass(LunarRocketEntity.class,
                    new net.minecraft.world.phys.AABB(sx - 48.0, sy - 48.0, sz - 48.0,
                            sx + 48.0, sy + 48.0, sz + 48.0),
                    e -> e != null && !e.isRemoved());
            boolean blocked = false;
            int blockerId = -1;
            for (LunarRocketEntity o : others) {
                if (Math.hypot(o.getX() - sx, o.getZ() - sz) < safeR) {
                    blocked = true;
                    blockerId = o.getId();
                    break;
                }
            }
            if (blocked) {
                double nx = sx, nz = sz;
                boolean found = false;
                for (double r : new double[]{20.0, 28.0, 36.0, 44.0}) {
                    for (int k = 0; k < 16 && !found; k++) {
                        double ang = Math.PI * 2.0 * k / 16.0;
                        double cx = sx + Math.cos(ang) * r;
                        double cz = sz + Math.sin(ang) * r;
                        boolean ok = true;
                        for (LunarRocketEntity o : others) {
                            if (Math.hypot(o.getX() - cx, o.getZ() - cz) < safeR) {
                                ok = false;
                                break;
                            }
                        }
                        if (ok) {
                            nx = cx;
                            nz = cz;
                            found = true;
                        }
                    }
                    if (found) break;
                }
                if (!found) {
                    ctx.getSource().sendFailure(Component.literal(
                            "附近有其它火箭（id=" + blockerId + "）且 44 格内找不到安全落位，请换一片空地或先移除旧火箭"));
                    return 0;
                }
                final int ngy = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                        net.minecraft.util.Mth.floor(nx), net.minecraft.util.Mth.floor(nz));
                spawnShiftNote = String.format(java.util.Locale.ROOT,
                        "（附近有火箭 id=%d，已自动避开生成在 %.1f, %.1f）", blockerId, nx, nz);
                sx = nx;
                sz = nz;
                sy = ngy + yOff;
            }
        }
        float yaw = 0.0F;
        rocket.moveTo(sx, sy, sz, yaw, 0.0F);
        rocket.setYHeadRot(yaw);
        rocket.setKind(kind.id);
        rocket.setVariant(variant & 3);
        rocket.setStageMask(mask);
        rocket.setFuelType(ftype);
        rocket.setDebris(false);
        rocket.setAbandoned(false);
        rocket.setThrottle(0);
        rocket.setAutopilot(false);
        rocket.setEngineOn(false);
        // 模块挂载：程序电脑（OUTFIT 6 槽位，每槽 5bit，写 computer 模块；其余槽保留空）
        java.util.List<me.moltea.unbound.rocket.RocketModule> mounts =
                new java.util.ArrayList<>(java.util.Arrays.asList(new me.moltea.unbound.rocket.RocketModule[me.moltea.unbound.rocket.Outfit.MOST]));
        if (computer.equals("hv")) {
            mounts.set(0, me.moltea.unbound.rocket.RocketModule.AUTOPILOT_COMPUTER_HV);
        } else if (computer.equals("lv")) {
            mounts.set(0, me.moltea.unbound.rocket.RocketModule.AUTOPILOT_COMPUTER);
        }
        rocket.setOutfitCode(new me.moltea.unbound.rocket.Outfit(mounts).encode());
        rocket.setFuel((int) Math.round(fuel * Math.max(1, rocket.tank())));
        rocket.setChargeFraction(power);
        if (presetReentry) {
            // ── 地球大气层返回段调试预设（2026-12-27）────────────────────────────
            // 直接在主世界高空放出「仅返回舱」态质子号：地球中心系、向东顺行 + 下降再入，
            // 航迹与真实火星/金星返航在 123.6 km 入口的气动状态一致（v=11354 m/s，vr=-1158 m/s，FPS≈-5.85°），
            // 电脑 HV / MODE_RETURN / phase6 已武装 → RCS 调姿、20 km→2 km 自动开伞、触地后还原为返回舱方块。
            double r = CelestialBodies.EARTH.radius() + altKm * 1000.0;
            double vin = 11_354.0, vrIn = -1_158.0;
            double vtIn = Math.sqrt(Math.max(0.0, vin * vin - vrIn * vrIn));
            LunarFlight.State st = new LunarFlight.State(0.0, 0.0, r, vtIn, 0.0, vrIn,
                    0.0, 0.0, 0.0, 0.0,
                    true, true, 0.0, 90.0,
                    0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0,
                    false, 0.0, 0.0, "earth", false);
            int gy = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    net.minecraft.util.Mth.floor(sx), net.minecraft.util.Mth.floor(sz));
            RocketComputer comp = new RocketComputer();
            comp.tier = RocketComputer.TIER_HV;
            comp.mode = RocketComputer.MODE_RETURN;
            comp.phase = 6;
            comp.subPhase = 0;
            comp.armed = true;
            comp.availPowerSec = 1_000_000.0;
            comp.rocketKindId = "proton";
            comp.rocketVariant = 0;
            comp.statusCode = RocketComputer.ST_RUNNING;
            comp.statusMsg = "地球再入（返回段调试）：程序 RCS 调姿并自动开伞着陆";
            rocket.moveTo(sx, gy + 2.5, sz, 0.0F, 0.0F);
            rocket.setYHeadRot(0.0F);
            level.addFreshEntity(rocket);
            rocket.applyTerminalLanding(st, comp, 4, sx, sz, gy, 0, false, 0, 1.0, 1000);
            rocket.enterCapsuleOnly(); // 清 payloadOnly，只画 proton_*_return 返回舱
            if (ride) {
                if (player.isPassenger()) {
                    player.stopRiding();
                }
                player.startRiding(rocket, true);
            }
            final String fm = String.format(java.util.Locale.ROOT,
                    "已生成 地球返回段（返回舱·仅返回舱模型，alt=%.1f km，v=11354 m/s，vr=-1158 m/s，电脑=HV 返航 phase6 %s）id=%d 落点约 (%d, %d) groundY=%d",
                    altKm, armed ? "已武装" : "待机", rocket.getId(), (int) sx, (int) sz, gy);
            ctx.getSource().sendSuccess(() -> Component.literal(fm), true);
            NewHorizonCore.LOG.info("[LunarRocket] 调试生成：{}", fm);
            return 1;
        }
        // 用 ensureFlight 建初始飞行状态（按当前维度天体停泊在地表）
        if (presetVenusRet) {
            rocket.setPayloadOnly(true); // 先置荷载段标志：ensureFlight 的 padY 才按 2.5 格锚点对齐真实地面
        }
        LunarFlight.State base = rocket.exportFlightState();
        CelestialBodies.Body body = CelestialBodies.byPlanetId(level.dimension().location().getPath());
        if (body == null) {
            body = CelestialBodies.EARTH;
        }
        LunarFlight.State st;
        if (altKm > 0.0) {
            double r = body.radius() + altKm * 1000.0;
            double v = orbit ? Math.sqrt(body.mu() / r) : 0.0;
            // 位置 = 天顶方向 (+Z)；圆轨道速度沿顺行切向 (+X 东)；姿态参考水平顺行（pitch 0 / heading 90）
            st = new LunarFlight.State(0.0, 0.0, r, v, 0.0, 0.0,
                    base.prop0(), base.prop1(), base.prop2(), 0.0,
                    true, true, 0.0, 90.0,
                    0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0,
                    false, 0.0, 0.0, body.id(), false);
        } else {
            st = base;
        }
        rocket.importFlightState(st);
        if (capsule) {
            rocket.flight().setCapsuleOnly(true);
            rocket.setCapsuleOnly(true);
        } else if (payload) {
            rocket.flight().setPayloadOnly(true);
            rocket.setPayloadOnly(true);
        }
        if (presetVenusRet) {
            // 2026-12-27：金星返航预设按「真实从金星返航时的落地状态」给推进剂：
            // 三级（荷载段）剩 ~5334.75 kg，且物理 Δv 折算系数=1.0（正常飞回来的火箭就是 1.0），
            // 而不是 init(0.5) 产生的线性桶数系数 0.70（那会把真实 13801 m/s 显示成 9791 m/s，
            // 导致电脑误判「返航地球 Δv 不足」）。可用 fuel=0..1 覆盖三级油量比例。
            double wantProp2 = fuelExplicit ? 10_876.0 * Math.max(0.0, Math.min(1.0, fuel)) : 5_334.751317573032;
            rocket.flight().setProp(0, 0.0);
            rocket.flight().setProp(1, 0.0);
            rocket.flight().setProp(2, wantProp2);
            rocket.flight().setDvFuelScale(1.0);
            fuel = wantProp2 / 10_876.0; // 生成提示里显示真实比例
            rocket.setFuel((int) Math.round(rocket.flight().fuelFraction(mask) * rocket.tank()));
        }
        level.addFreshEntity(rocket);
        if (ride) {
            if (player.isPassenger()) {
                player.stopRiding();
            }
            player.startRiding(rocket, true);
        }
        // 预选程序 + 直接执行
        String progMsg = "无";
        if (mode != null && !mode.isEmpty()) {
            RocketComputer c = rocket.computer();
            String ml = mode;
            if (ml.equalsIgnoreCase("return") || ml.equalsIgnoreCase("earth")) {
                c.selectReturnMode();
                progMsg = c.modeName();
            } else if (ml.equalsIgnoreCase("orbit")) {
                c.selectMode(RocketComputer.MODE_ORBIT);
                progMsg = c.modeName();
            } else if (ml.toLowerCase(java.util.Locale.ROOT).startsWith("planet:")) {
                c.setPlanetTarget(ml.substring(7));
                progMsg = c.modeName() + "→" + c.statusMsg;
            } else if (ml.toLowerCase(java.util.Locale.ROOT).startsWith("coord:")) {
                String[] ll = ml.substring(6).split(",");
                if (ll.length != 2) {
                    ctx.getSource().sendFailure(Component.literal("coord 格式应为 coord:纬度,经度"));
                    return 0;
                }
                c.setCoordTarget(Double.parseDouble(ll[0]), Double.parseDouble(ll[1]));
                progMsg = c.modeName();
            } else {
                ctx.getSource().sendFailure(Component.literal("未知 mode: " + mode + "（return/orbit/planet:id/coord:lat,lon）"));
                return 0;
            }
            if (armed) {
                if (!ride) {
                    progMsg += "（未入座，未执行：ride=true 才可武装）";
                } else if (!rocket.hasComputer()) {
                    progMsg += "（未安装可用程序电脑，未执行）";
                } else {
                    rocket.handleComputerAction(player, me.moltea.newhorizon.network.LunarComputerPayload.ACT_EXECUTE, 0, 0, "");
                    progMsg += " · armed=" + rocket.computer().armed + " : " + rocket.computer().statusMsg;
                }
            }
        }
        final String fm = String.format(java.util.Locale.ROOT,
                "已生成 %s（variant=%d mask=0x%x fuel=%.0f%% fueltype=%d power=%.0f%% alt=%.1fkm%s 电脑=%s 程序=%s）id=%d @ %s",
                kind.zhName, variant, mask, fuel * 100.0, ftype, power * 100.0, altKm,
                altKm > 0 ? (orbit ? " 圆轨道" : " 零速") : " 地表",
                computer, progMsg, rocket.getId(), level.dimension().location()) + spawnShiftNote;
        ctx.getSource().sendSuccess(() -> Component.literal(fm), true);
        NewHorizonCore.LOG.info("[LunarRocket] 调试生成：{}", fm);
        return 1;
    }

    private static boolean parseBool(String v) {
        return v.equalsIgnoreCase("true") || v.equalsIgnoreCase("1") || v.equalsIgnoreCase("on") || v.equalsIgnoreCase("yes");
    }
}
