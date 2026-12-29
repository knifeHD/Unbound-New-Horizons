package me.moltea.newhorizon.rocket;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.UUID;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.network.DissolvePayload;
import me.moltea.newhorizon.network.VoidVoyagePayload;
import me.moltea.newhorizon.registry.NHEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.ChatFormatting;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Void dimension server controller.
 * enter/leave use dissolve handshake; in void, the server advances the star-map record every tick.
 */
public final class VoidService {

    private static final double AMBIENT_K = 288.0;
    private static final double ENGINE_HOT_K = 1500.0;
    private static final double HEAT_RATE_K_PER_TICK = 2.5;
    private static final double COOL_RATE_K_PER_TICK = 1.0;

    // ── 虚空时间加速（2026-12-22 用户定稿）────────────────────────────────
    /** 手动时间加速档位（×1 … ×1000）；每一档内部仍是 0.05 s 物理子步，制导/轨道精度与 1× 相同。 */
    public static final int[] WARP_STEPS = {1, 2, 5, 10, 25, 50, 100, 250, 500, 1000};
    /** 电脑自动加速：无动力滑行段最大倍率（如 AP 滑行到远地点、入轨后滑行等）。 */
    private static final int AUTO_WARP_COAST = 500;
    /** 电脑自动加速：等待转移窗口时每 tick 最大推进倍率（更长的等待用解析开普勒一次跳到窗口前）。 */
    private static final int AUTO_WARP_WAIT = 1000;
    /** 接近窗口时提前退出加速的余量（秒）：保证节点装订、姿态准备与点火都在实时下完成。 */
    private static final double WARP_WINDOW_STOP_S = 30.0;
    /** 点火中禁止任何时间加速；熄火后至少冷却 5 秒才允许恢复。 */
    private static final double WARP_BURN_COOLDOWN_S = 5.0;
    /**
     * 多人交会互锁半径（m，2026-12-22 用户要求补上）：任意两架在线虚空飞行器距离不超过 5000 km，
     * 或已建立对接关系 / 一方电脑正把另一方选为对接目标时，双方强制 ×1 并禁用解析快进，
     * 防止一方高倍加速跳过碰撞/对接过程；远离后自动解除，互不影响。
     */
    private static final double MULTI_LOCK_RADIUS_M = 5_000_000.0;
    // 2026-12-23：转场黑屏缩短为快速溶解（0.4~0.5 s），避免进星球维度时长时间全黑像卡死
    private static final int FADE_OUT_TICKS = 6;
    private static final int FADE_IN_TICKS = 7;
    private static final long ACK_TIMEOUT_TICKS = 100L;

    private VoidService() {
    }

    private static final class Runtime {
        final UUID rocketId;
        final UUID pilotId;
        final LunarFlight flight;
        int entityId;
        int stageMask;
        /** 质子号已抛弃着陆级、仅返回舱态（2026-12-24）。 */
        boolean capsuleOnly;
        /** 质子号已抛弃三级推进级、仅荷载段（着陆器）态（2026-12-24）。 */
        boolean payloadOnly;
        /** 紧急逃逸（2026-12-25）：0=无 1=逃逸塔+驾驶舱高速弹射中 2=已抛塔仅普通驾驶舱。 */
        int escapeState = 0;
        int escapeTicks = 0;
        int throttle;
        boolean autopilot;
        int tank;
        /** 电量：容量、当前比例(0..1)、电脑工作预算(h-full charge 可工作的任务秒数)、太阳能/电池模块/展开状态。 */
        int chargeCap = 1;
        double chargeFrac = 0.0;
        boolean hasBattery = false;
        boolean hasSolar = false;
        boolean solarOpen = false;
        double powerBudgetSec = 1_300_000.0;
        double heatK = AMBIENT_K;
        int pendingPitch;
        int pendingYaw;
        /** 自动驾驶火箭电脑（随航程带进虚空继续执行，2026-12-22）。 */
        RocketComputer computer = new RocketComputer();
        boolean hasComputer;
        /** 自动驾驶电脑等级：-1 无 / 0 LV / 1 HV。 */
        int computerTier = -1;
        String kind = "lunar";
        final RocketComputer.Control compOut = new RocketComputer.Control();
        /** 手动时间加速档位（WARP_STEPS 下标）。 */
        int warpIdx = 0;
        /** 任务时间到达该值前禁止任何时间加速（点火中 / 熄火 5 秒冷却）。 */
        double warpBlockUntil = -1.0E9;
        /** 当前生效的加速倍率（展示用）与是否来自电脑自动加速。 */
        int effectiveWarp = 1;
        boolean autoWarping = false;
        /** 多人互锁：附近有其它飞行器 / 对接关系 / 被选为对接目标 → 强制 ×1、禁止解析快进。 */
        boolean proximityLock;
        boolean proximityNotified;
        String proximityReason = "";
        /** 当前是否为对接组合体（leader）；程序/手操进大气层规则用。 */
        boolean docked = false;
        /** 对接结构程序拦截：紧急径向抬轨剩余 tick（>0 表示拦截抬轨中）。 */
        int dockEntryGuard = 0;
        boolean dockBurnWarned = false;
        /** 2026-12-26：双向对接程序协同解析快进的同 tick 去重标记。 */
        long dockWarpTick = -1L;

        Runtime(UUID rocketId, UUID pilotId, LunarFlight flight, int entityId,
                int stageMask, int throttle, boolean autopilot, int tank) {
            this.rocketId = rocketId;
            this.pilotId = pilotId;
            this.flight = flight;
            this.entityId = entityId;
            this.stageMask = stageMask;
            this.throttle = throttle;
            this.autopilot = autopilot;
            this.tank = Math.max(1, tank);
        }
    }

    private static final class Pending {
        final boolean enter;
        final int entityId;
        final long deadline;

        Pending(boolean enter, int entityId, long deadline) {
            this.enter = enter;
            this.entityId = entityId;
            this.deadline = deadline;
        }
    }

    private static final Map<UUID, Runtime> RUNTIMES = new HashMap<>();

    /** 对接组合体程序电脑控制：leader USC -> 已获对方同意的操控玩家；以及待回应的申请。 */
    private static final Map<UUID, UUID> DOCK_CTRL_APPROVED = new HashMap<>();
    private static final Map<UUID, DockCtrlRequest> DOCK_CTRL_PENDING = new HashMap<>();

    private record DockCtrlRequest(UUID leaderId, UUID requester, UUID approver, long expireMs) {
    }
    /** 正在虚空维度进行太空行走（EVA）的驾驶员。 */
    private static final Set<UUID> EVA = new HashSet<>();
    private static final Map<UUID, Pending> PENDING = new HashMap<>();
    /** 着陆请求（目标天体 + 目标中心系实测落点经纬度；terminal=true 表示在 1km/3km 高度转入目标维度实机下降）。 */
    /** 终端转场预选好的落点（在溶解黑屏开始前就把目标维度区块/地形扫描好，避免黑屏里卡着生成区块）。 */
    private record PrefetchedSite(String bodyId, double x, double z, double groundY) {
    }

    private static final Map<UUID, PrefetchedSite> PREFETCH_SITE = new HashMap<>();

    private record LandingRequest(String bodyId, double latDeg, double lonDeg, boolean terminal) {
    }

    /** 抵达目标天体完成捕获/下降并触地后待执行的落地（玩家 UUID → 着陆请求；离开虚空写入主世界后执行）。 */
    private static final Map<UUID, LandingRequest> LANDING_TARGET = new HashMap<>();
    /** 虚空期间强制加载火箭冻结所在区块的引用计数（key=维度@cx,cz）：防止实体随区块卸载而丢失。 */
    private static final Map<String, Integer> HELD_CHUNKS = new HashMap<>();

    /** 当前绑定的服务器实例：同一 JVM 切世界（退出多人回单人/重开存档）时用于清空上局残留的静态状态。 */
    private static MinecraftServer activeServer;

    /** 清空只属于当次服务器运行的临时状态（跨服务器不得复用；读档/重开后由存档重建）。 */
    private static void clearTransientState() {
        RUNTIMES.clear();
        PENDING.clear();
        LANDING_TARGET.clear();
        PREFETCH_SITE.clear();
        DOCK_CTRL_APPROVED.clear();
        DOCK_CTRL_PENDING.clear();
        EVA.clear();
        HELD_CHUNKS.clear();
    }

    /** 服务器关闭：解除本服强制加载的区块并清空所有临时表（防止残留 key 阻止下次进入虚空）。 */
    public static void onServerStopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event) {
        MinecraftServer server = event.getServer();
        try {
            for (String key : new ArrayList<>(HELD_CHUNKS.keySet())) {
                int at = key.indexOf('@');
                int comma = key.indexOf(',', at + 1);
                if (at < 0 || comma < 0) {
                    continue;
                }
                String dim = key.substring(0, at);
                int cx = Integer.parseInt(key.substring(at + 1, comma));
                int cz = Integer.parseInt(key.substring(comma + 1));
                ServerLevel lv = server.getLevel(ResourceKey.create(Registries.DIMENSION,
                        ResourceLocation.parse(dim)));
                if (lv != null) {
                    lv.setChunkForced(cx, cz, false);
                }
            }
        } catch (Throwable t) {
            NewHorizonCore.LOG.warn("[Void] 关闭时释放强加载区块失败：{}", t.toString());
        }
        clearTransientState();
        activeServer = null;
    }

    /**
     * 丢弃一条已经失效的航程记录（驾驶员在线但不在虚空维度，或同 UUID 的旧记录残留）。
     * 2026-12-26 修复：旧逻辑只把航程记进存档，从不在这种情形清理；一旦玩家在太空中退出/重登回到主世界，
     * 旧航程会永久占住驾驶员 UUID，之后任何火箭飞到 20 km 都被 requestEnter 以“已在虚空记录中”拒绝。
     */
    private static void discardStaleVoyage(MinecraftServer server, VoidVoyageData data,
                                           VoidVoyageData.Voyage v, String reason) {
        if (server == null || data == null || v == null || data.get(v.rocketId) != v) {
            return;
        }
        ServerPlayer p = server.getPlayerList().getPlayer(v.pilot);
        UUID partnerId = v.dockFollowerId != null ? v.dockFollowerId : v.dockLeaderId;
        if (partnerId != null) {
            VoidVoyageData.Voyage pv = data.get(partnerId);
            if (pv != null) {
                clearVoyageDock(pv);
            }
        }
        clearVoyageDock(v);
        data.remove(v.rocketId);
        RUNTIMES.remove(v.rocketId);
        PENDING.remove(v.pilot);
        LANDING_TARGET.remove(v.pilot);
        PREFETCH_SITE.remove(v.pilot);
        DOCK_CTRL_APPROVED.remove(v.rocketId);
        DOCK_CTRL_PENDING.remove(v.rocketId);
        releaseVoyageChunk(v);
        if (p != null) {
            cleanupEva(p);
            try {
                PacketDistributor.sendToPlayer(p, VoidVoyagePayload.clear(-1));
            } catch (Throwable ignored) {
            }
        }
        NewHorizonCore.LOG.warn("[Void] 清理残留航程：{}（{}，rocket={}）：{}",
                p != null ? p.getScoreboardName() : String.valueOf(v.pilot), v.kind, v.rocketId, reason);
    }

    private static String chunkKey(Level level, int cx, int cz) {
        return level.dimension().location() + "@" + cx + "," + cz;
    }

    private static void holdChunk(ServerLevel level, int cx, int cz) {
        String k = chunkKey(level, cx, cz);
        int n = HELD_CHUNKS.getOrDefault(k, 0);
        HELD_CHUNKS.put(k, n + 1);
        if (n == 0) {
            level.setChunkForced(cx, cz, true);
        }
    }

    private static void releaseChunk(ServerLevel level, int cx, int cz) {
        if (level == null) {
            return;
        }
        String k = chunkKey(level, cx, cz);
        int n = HELD_CHUNKS.getOrDefault(k, 0);
        if (n <= 1) {
            HELD_CHUNKS.remove(k);
            if (n == 1) {
                level.setChunkForced(cx, cz, false);
            }
        } else {
            HELD_CHUNKS.put(k, n - 1);
        }
    }

    private static void releaseVoyageChunk(VoidVoyageData.Voyage v) {
        if (v == null) {
            return;
        }
        try {
            MinecraftServer server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
            if (server == null) {
                return;
            }
            ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION,
                    ResourceLocation.parse(v.originDim == null ? "minecraft:overworld" : v.originDim));
            ServerLevel lv = server.getLevel(key);
            if (lv != null) {
                releaseChunk(lv, ((int) Math.floor(v.originX)) >> 4, ((int) Math.floor(v.originZ)) >> 4);
            }
        } catch (Throwable ignored) {
        }
    }

    public static FlightBridge.Handler bridgeHandler() {
        return (rocket, state) -> {
            if (rocket == null || rocket.level().isClientSide || rocket.isDebris()) {
                return false;
            }
            ServerPlayer pilot = null;
            for (Entity e : rocket.getPassengers()) {
                if (e instanceof ServerPlayer sp && rocket.isDriver(sp)) {
                    pilot = sp;
                    break;
                }
            }
            if (pilot != null) {
                return requestEnter(pilot, rocket);
            }
            return false;
        };
    }

    public static boolean requestEnter(ServerPlayer pilot, LunarRocketEntity rocket) {
        if (pilot == null || rocket == null || rocket.isRemoved() || rocket.isDebris()) {
            if (pilot != null) {
                pilot.sendSystemMessage(Component.literal("虚空进入失败：没有可冻结的飞行器"));
            }
            return false;
        }
        MinecraftServer server = pilot.getServer();
        if (server.getLevel(VoidDimension.KEY) == null) {
            pilot.sendSystemMessage(Component.literal("虚空维度未注册：" + VoidDimension.KEY.location()));
            return false;
        }
        VoidVoyageData data = VoidVoyageData.get(server);
        // 2026-12-26 修复：旧逻辑只要发现驾驶员/火箭已有航程记录就一律拒绝，
        // 哪怕那是一条驾驶员早就不在虚空里的残留记录（退出重登/死亡/旧档）——玩家从此再也进不了虚空。
        // 现在：在线且确实在虚空里的才算有效占用；其余残留记录直接清理后继续进场。
        VoidVoyageData.Voyage oldPilot = data.byPilot(pilot.getUUID());
        if (oldPilot != null) {
            boolean pilotInVoid = pilot.level() instanceof ServerLevel psl && VoidDimension.isVoid(psl);
            if (pilotInVoid) {
                pilot.sendSystemMessage(Component.literal("该驾驶员已在虚空记录中"));
                return false;
            }
            discardStaleVoyage(server, data, oldPilot, "再次入空时清理同驾驶员旧航程");
        }
        VoidVoyageData.Voyage oldRocket = data.get(rocket.getUUID());
        if (oldRocket != null) {
            ServerPlayer op = server.getPlayerList().getPlayer(oldRocket.pilot);
            boolean ownerInVoid = op != null && op.level() instanceof ServerLevel osl && VoidDimension.isVoid(osl);
            if (ownerInVoid) {
                pilot.sendSystemMessage(Component.literal("该飞行器已在虚空记录中"));
                return false;
            }
            discardStaleVoyage(server, data, oldRocket, "再次入空时清理同火箭旧航程");
        }
        if (PENDING.containsKey(pilot.getUUID())) {
            pilot.sendSystemMessage(Component.literal("虚空转场进行中，请稍候再试"));
            return false;
        }
        if (RUNTIMES.containsKey(rocket.getUUID())) {
            // 没有有效航程对应的残留运行态（例如上一局服务器残留）：移除，不拦入场
            RUNTIMES.remove(rocket.getUUID());
        }
        if (!rocket.launched()) {
            pilot.sendSystemMessage(Component.literal("火箭尚未点火升空，不能进入太空表现层"));
            return false;
        }
        if (rocket.isDocked()) {
            pilot.sendSystemMessage(Component.literal("对接组合体不能直接进入虚空表现层：请先按 G 解除对接"));
            return false;
        }
        if (!rocket.isDriver(pilot)) {
            pilot.sendSystemMessage(Component.literal("只有驾驶位可以接管虚空表现层"));
            return false;
        }
        // 先发进入虚空后的预览快照：客户端在收到 OUT 后即可用实时太空场景着色器淡入盖住高空画面
        PacketDistributor.sendToPlayer(pilot, VoidVoyagePayload.preview(rocket, server.getTickCount()));
        PENDING.put(pilot.getUUID(), new Pending(true, rocket.getId(), server.getTickCount() + ACK_TIMEOUT_TICKS));
        PacketDistributor.sendToPlayer(pilot, new DissolvePayload(DissolvePayload.OUT, FADE_OUT_TICKS));
        NewHorizonCore.LOG.info("[Void] 请求进入：{} 火箭 id={}（{}，高度 {} km）-> 开始无缝太空桥转场",
                pilot.getScoreboardName(), rocket.getId(), rocket.kind().idName,
                String.format("%.1f", rocket.altM() / 1000.0));
        return true;
    }

    public static boolean requestLeave(ServerPlayer pilot) {
        if (pilot == null) {
            return false;
        }
        MinecraftServer server = pilot.getServer();
        VoidVoyageData.Voyage v = VoidVoyageData.get(server).byPilot(pilot.getUUID());
        if (v == null) {
            if (VoidDimension.isVoid(pilot.level())) {
                evacToOverworld(pilot, "没有对应的虚空航程记录");
            } else {
                pilot.sendSystemMessage(Component.literal("当前不在虚空航程中"));
            }
            return false;
        }
        if (PENDING.containsKey(pilot.getUUID())) {
            return false;
        }
        Runtime rt = RUNTIMES.get(v.rocketId);
        PENDING.put(pilot.getUUID(), new Pending(false, rt != null ? rt.entityId : -1,
                server.getTickCount() + ACK_TIMEOUT_TICKS));
        PacketDistributor.sendToPlayer(pilot, new DissolvePayload(DissolvePayload.OUT, FADE_OUT_TICKS));
        NewHorizonCore.LOG.info("[Void] 请求离开：{} 火箭 {} -> 开始无缝太空桥转场",
                pilot.getScoreboardName(), v.rocketId);
        return true;
    }

    public static boolean enter(ServerPlayer pilot, LunarRocketEntity rocket) {
        return requestEnter(pilot, rocket);
    }

    public static boolean leave(ServerPlayer pilot) {
        return requestLeave(pilot);
    }

    public static void onClientCovered(ServerPlayer player) {
        if (player == null) {
            return;
        }
        Pending p = PENDING.get(player.getUUID());
        if (p == null) {
            return;
        }
        PENDING.remove(player.getUUID());
        complete(player, p, false);
    }

    private static void complete(ServerPlayer pilot, Pending p, boolean timeout) {
        if (p.enter) {
            LunarRocketEntity rocket = findRocket(pilot, p.entityId);
            boolean ok = false;
            if (rocket == null || !pilot.isAlive()) {
                pilot.sendSystemMessage(Component.literal("虚空进入中止：火箭实体已丢失"));
                NewHorizonCore.LOG.warn("[Void] 进入中止：{} 的火箭实体 id={} 未找到",
                        pilot.getScoreboardName(), p.entityId);
            } else {
                ok = performEnter(pilot, rocket);
            }
            PacketDistributor.sendToPlayer(pilot, new DissolvePayload(DissolvePayload.RELEASE, ok ? FADE_IN_TICKS : 1));
            if (timeout) {
                NewHorizonCore.LOG.warn("[Void] 等待黑屏回执超时，兜底处理进入：{}", pilot.getScoreboardName());
            }
        } else {
            LandingRequest lreq = LANDING_TARGET.get(pilot.getUUID());
            VoidVoyageData dataNow = VoidVoyageData.get(pilot.getServer());
            VoidVoyageData.Voyage lv = dataNow.byPilot(pilot.getUUID());
            Runtime lrt = lv == null ? null : RUNTIMES.get(lv.rocketId);
            RocketComputer savedComp = lrt != null && lrt.hasComputer ? lrt.computer.copy() : null;
            if (savedComp == null && lv != null && lv.computerNbt != null) {
                RocketComputer tmp = new RocketComputer();
                tmp.loadNbt(lv.computerNbt);
                if (tmp.armed || tmp.phase > 0) {
                    savedComp = tmp;
                }
            }
            boolean ok = performLeave(pilot);
            LANDING_TARGET.remove(pilot.getUUID());
            if (!ok || lreq == null) {
                PREFETCH_SITE.remove(pilot.getUUID());
            }
            if (ok && lreq != null) {
                try {
                    boolean landed;
                    if (lreq.terminal()) {
                        landed = terminalDescend(pilot, lreq, lv, savedComp);
                        NewHorizonCore.LOG.info("[Void] 实机下降转场 {}：{}", lreq.bodyId(), landed ? "成功（在目标维度上方进入实机下降）" : "失败（已回到出发维度）");
                    } else {
                        landed = landRocketOnBody(pilot, lreq, lv, savedComp);
                        NewHorizonCore.LOG.info("[Void] 着陆 {}：{}", lreq.bodyId(), landed ? "成功" : "失败（已回到出发维度）");
                    }
                } catch (Throwable t) {
                    NewHorizonCore.LOG.error("[Void] 着陆/终端转场异常 " + lreq.bodyId(), t);
                }
            }
            PacketDistributor.sendToPlayer(pilot, new DissolvePayload(DissolvePayload.RELEASE, ok ? FADE_IN_TICKS : 1));
            if (timeout) {
                NewHorizonCore.LOG.warn("[Void] 等待黑屏回执超时，兜底处理离开：{}", pilot.getScoreboardName());
            }
        }
    }

    /** 离开虚空后把火箭整箭传送到目标星球维度并落地（保留燃料/分级/电脑状态；实体丢失则按航程快照重建）。 */
    private static boolean landRocketOnBody(ServerPlayer pilot, LandingRequest lreq,
                                            VoidVoyageData.Voyage lv, RocketComputer savedComp) {
        String bodyId = lreq.bodyId();
        CelestialBodies.Body body = CelestialBodies.byPlanetId(bodyId);
        PlanetDefs.Planet planet = PlanetDefs.get(bodyId);
        if (body == null || body == CelestialBodies.EARTH || planet == null) {
            releaseVoyageChunk(lv);
            return false;
        }
        MinecraftServer server = pilot.getServer();
        ServerLevel target = server.getLevel(planet.dim());
        if (target == null) {
            pilot.sendSystemMessage(Component.literal("无法着陆：" + body.zhName() + "维度不存在"));
            releaseVoyageChunk(lv);
            return false;
        }
        Entity veh = pilot.getVehicle();
        LunarRocketEntity rocket = veh instanceof LunarRocketEntity r0 ? r0 : null;
        if (rocket == null) {
            // 兜底 1：在玩家所在维度附近找
            ServerLevel cur = pilot.serverLevel();
            for (Entity e : cur.getAllEntities()) {
                if (e instanceof LunarRocketEntity r && !r.isRemoved() && r.distanceToSqr(pilot) < 4096.0) {
                    rocket = r;
                    break;
                }
            }
        }
        if (rocket == null && lv != null) {
            // 兜底 2：按 UUID 搜所有维度已加载实体（冻结实体被强制保活后应能直接找到）
            outer:
            for (ServerLevel sl : server.getAllLevels()) {
                for (Entity e : sl.getAllEntities()) {
                    if (e instanceof LunarRocketEntity r && !r.isRemoved() && lv.rocketId.equals(r.getUUID())) {
                        rocket = r;
                        break outer;
                    }
                }
            }
        }
        int[] xz = PlanetDefs.landingXZ(lreq.lonDeg(), lreq.latDeg(), planet.bandHalf());
        BlockPos surface = PlanetDefs.safeSurface(target, xz[0], xz[1]);
        double x = surface.getX() + 0.5, y = surface.getY(), z = surface.getZ() + 0.5;
        double[] props = lv != null && lv.state != null
                ? new double[]{lv.state.prop0(), lv.state.prop1(), lv.state.prop2()} : null;
        LunarRocketEntity moved;
        if (rocket == null) {
            // 兜底 3：实体确实丢失时，按航程记录重建一枚同型号/同分级/同燃料/同电脑的火箭，不让玩家掉回地球
            LunarRocketEntity fresh = NHEntities.LUNAR_ROCKET.get().create(target);
            if (fresh == null || lv == null) {
                pilot.sendSystemMessage(Component.literal("无法着陆：未找到火箭实体且重建失败"));
                releaseVoyageChunk(lv);
                return false;
            }
            fresh.setKind(lv.rocketKind().id);
            fresh.setVariant(lv.variant);
            fresh.setOutfitCode(lv.outfitCode);
            fresh.setStageMask(lv.stageMask);
            fresh.setFuelType(lv.fuelType);
            if (lv.charge >= 0) {
                fresh.setChargeFraction(lv.charge / (double) Math.max(1, lv.chargeCap));
            }
            if (savedComp != null) {
                fresh.copyComputerFrom(savedComp);
            }
            fresh.setPos(x, y, z);
            target.addFreshEntity(fresh);
            moved = fresh;
            NewHorizonCore.LOG.warn("[Void] 自动着陆：原冻结实体丢失，按航程记录重建火箭（{}，掩码 0x{}）",
                    lv.rocketKind().idName, Integer.toHexString(lv.stageMask));
        } else {
            // 找到原实体：拆下乘客 → 跨维度传送 → 再重新挂载
            List<Entity> oldPassengers = new ArrayList<>(rocket.getPassengers());
            for (Entity e : oldPassengers) {
                e.stopRiding();
            }
            rocket.stopRiding();
            moved = rocket;
            if (rocket.level() != target) {
                Entity after = rocket.changeDimension(new DimensionTransition(target, new Vec3(x, y, z), Vec3.ZERO,
                        rocket.getYRot(), rocket.getXRot(), DimensionTransition.DO_NOTHING));
                if (after instanceof LunarRocketEntity nr) {
                    moved = nr;
                }
            }
            // 把这个实体原先带着的乘客（除驾驶员）也带过去
            for (Entity e : oldPassengers) {
                if (e == pilot) {
                    continue;
                }
                if (e.level() != target) {
                    e.changeDimension(new DimensionTransition(target, new Vec3(x, y + 0.2, z), Vec3.ZERO,
                            e.getYRot(), e.getXRot(), DimensionTransition.DO_NOTHING));
                }
                e.startRiding(moved, true);
            }
        }
        // 驾驶员传送（如果还在虚空/旧维度）
        if (pilot.level() != target) {
            pilot.teleportTo(target, x, y + 0.2, z, Set.of(), pilot.getYRot(), pilot.getXRot());
        } else {
            pilot.teleportTo(x, y + 0.2, z);
        }
        pilot.setDeltaMovement(Vec3.ZERO);
        pilot.fallDistance = 0.0F;
        pilot.setNoGravity(false);
        pilot.startRiding(moved, true);
        moved.landAt(x, y, z, body.zhName(), props);
        PacketDistributor.sendToPlayer(pilot, VoidVoyagePayload.clear(-1));
        releaseVoyageChunk(lv);
        pilot.sendSystemMessage(Component.literal("已着陆" + body.zhName()
                + String.format(java.util.Locale.ROOT, "（落点 %.1f°, %.1f°）：可下船挖矿", lreq.latDeg(), lreq.lonDeg())));
        return true;
    }

    private static LunarRocketEntity findRocket(ServerPlayer pilot, int entityId) {
        MinecraftServer server = pilot.getServer();
        for (ServerLevel lv : server.getAllLevels()) {
            Entity e = lv.getEntity(entityId);
            if (e instanceof LunarRocketEntity r && !r.isRemoved()) {
                return r;
            }
        }
        return null;
    }

    public static boolean performEnter(ServerPlayer pilot, LunarRocketEntity rocket) {
        if (pilot == null || rocket == null || rocket.isRemoved() || rocket.isDebris()) {
            return false;
        }
        MinecraftServer server = pilot.getServer();
        ServerLevel voidLevel = server.getLevel(VoidDimension.KEY);
        if (voidLevel == null) {
            return false;
        }
        VoidVoyageData data = VoidVoyageData.get(server);
        if (data.byPilot(pilot.getUUID()) != null || data.get(rocket.getUUID()) != null) {
            return false;
        }
        Level origin = rocket.level();
        LunarFlight.State snapshot = rocket.exportFlightState();
        VoidVoyageData.Voyage v = new VoidVoyageData.Voyage(
                rocket.getUUID(), pilot.getUUID(), rocket.kind().idName,
                rocket.variant(), rocket.outfitCode(), rocket.tank(), rocket.launchPadY(), snapshot,
                rocket.stageMask(), rocket.throttle(), rocket.autopilot(),
                rocket.nodeActive(), rocket.nodeTime(), rocket.nodeDvP(), rocket.nodeDvN(), rocket.nodeDvR(),
                server.getTickCount(), origin.dimension().location().toString(),
                rocket.getX(), rocket.getY(), rocket.getZ());
        v.charge = rocket.powerPermille();
        v.chargeCap = 1000;
        v.fuelType = rocket.fuelType();
        v.dvScale = rocket.flight() != null ? rocket.flight().dvFuelScale() : 1.0;
        v.capsuleOnly = rocket.capsuleOnly();
        v.payloadOnly = rocket.payloadOnly();
        v.escapeState = rocket.escapeState();
        v.escapeTicks = rocket.escapeTicks();
        data.put(v);
        // 强制保留火箭冻结所在区块（否则玩家进虚空后主世界区块卸载，实体读不到 → 离开时火箭丢失/玩家高空坠落）
        if (rocket.level() instanceof ServerLevel rocketLevel) {
            holdChunk(rocketLevel, rocket.getBlockX() >> 4, rocket.getBlockZ() >> 4);
        }

        rocket.enterExternalView();
        pilot.stopRiding();

        LunarFlight fl = LunarFlight.fromState(snapshot, v.spec());
        fl.setAtmosphere(PlanetAtmosphere.byDimensionId(v.originDim));
        fl.setFuelType(v.fuelType);
        fl.setDvFuelScale(v.dvScale);
        fl.setCapsuleOnly(v.capsuleOnly);
        fl.setPayloadOnly(v.payloadOnly);
        if (v.nodeActive && v.nodeTime > snapshot.missionTime() + 0.2) {
            fl.setNode(v.nodeTime, v.nodeDvP, v.nodeDvN, v.nodeDvR);
        }
        Runtime rt = new Runtime(v.rocketId, pilot.getUUID(), fl, rocket.getId(),
                v.stageMask, v.throttle, v.autopilot, v.tank);
        rt.computer = rocket.copyComputer();
        rt.computerTier = rocket.computerTier();
        rt.hasComputer = rt.computerTier >= 0;
        rt.computer.tier = Math.max(0, rt.computerTier);
        rt.computer.rocketKindId = rocket.kind().idName;
        rt.computer.rocketVariant = rocket.variant();
        v.computerNbt = rt.computer.saveNbt(new net.minecraft.nbt.CompoundTag());
        rt.kind = rocket.kind().idName;
        rt.capsuleOnly = v.capsuleOnly;
        rt.payloadOnly = v.payloadOnly && !v.capsuleOnly;
        rt.escapeState = v.escapeState;
        rt.escapeTicks = v.escapeTicks;
        rt.flight.setLandingGear(rocket.hasLandingGear());
        // 电量/程序工作时间：以 Unbound 原有电量槽为基础（充满 = 默认可支撑一次该型号的星球往返）
        rt.chargeCap = CHARGE_UNITS;
        rt.hasBattery = outfitHasBattery(v.outfitCode);
        // 登月火箭没有太阳能板；只有质子号火星/金星载荷带太阳能板
        rt.hasSolar = "proton".equalsIgnoreCase(v.kind);
        rt.powerBudgetSec = powerBudgetBase(v.kind) * (rt.hasBattery ? 1.30 : 1.0);
        // 直接沿用实体当前电量（主世界电脑执行期间已按真实执行时间逐步扣过电）：
        // 不再按 snapshot.missionTime 二次扣减 —— 否则「发射→落月」已扣过一次，返航切入虚空再按全程任务时间
        // 扣第二次，会把登月火箭在返航注入前就扣成 0 电量。
        double chFrac = v.charge >= 0 ? Math.max(0.0, Math.min(1.0, v.charge / 1000.0)) : 0.0;
        rt.chargeFrac = Math.max(0.0, chFrac);
        rt.solarOpen = false;
        v.chargeCap = rt.chargeCap;
        v.charge = (int) Math.round(rt.chargeFrac * rt.chargeCap);
        v.solarOpen = false;
        RUNTIMES.put(v.rocketId, rt);

        pilot.teleportTo(voidLevel, VoidDimension.ANCHOR_X, VoidDimension.ANCHOR_Y, VoidDimension.ANCHOR_Z,
                java.util.Set.of(), 180.0F, 16.0F);
        pilot.setDeltaMovement(Vec3.ZERO);
        pilot.fallDistance = 0.0F;
        pilot.setNoGravity(true);
        PacketDistributor.sendToPlayer(pilot, VoidVoyagePayload.of(rocket.getId(), v,
                fl.isEngineBurning(), fl.nodeRemaining(), rt.heatK));
        sendComputerState(pilot, rocket.getId(), rt);

        LunarFlight.Orbit o = LunarFlight.computeOrbit(snapshot.px(), snapshot.py(), snapshot.pz(),
                snapshot.vx(), snapshot.vy(), snapshot.vz());
        NewHorizonCore.LOG.info("[Void] 进入虚空：{} 冻结飞行器 id={}（{}），任务时间 {} s，apo/peri {}/{} km，记录写入星图存档",
                pilot.getScoreboardName(), rocket.getId(), rocket.kind().idName, snapshot.missionTime(),
                o.bound ? o.apoAlt / 1000.0 : Double.NaN, o.bound ? o.periAlt / 1000.0 : Double.NaN);
        return true;
    }

    public static boolean performLeave(ServerPlayer pilot) {
        if (pilot == null) {
            return false;
        }
        boolean landingPending = LANDING_TARGET.containsKey(pilot.getUUID());
        cleanupEva(pilot);
        MinecraftServer server = pilot.getServer();
        VoidVoyageData data = VoidVoyageData.get(server);
        VoidVoyageData.Voyage v = data.byPilot(pilot.getUUID());
        if (v == null) {
            if (VoidDimension.isVoid(pilot.level())) {
                evacToOverworld(pilot, "没有对应的虚空航程记录");
            } else {
                pilot.sendSystemMessage(Component.literal("当前不在虚空航程中"));
            }
            return false;
        }
        // 对接组合体离开：若搭档不是同一批自动离开（手动单方离开），先解除对接；否则两边保持对接一起写回主世界
        if (v.dockLeaderId != null || v.dockFollowerId != null) {
            UUID partnerId = v.dockFollowerId != null ? v.dockFollowerId : v.dockLeaderId;
            VoidVoyageData.Voyage pv = data.get(partnerId);
            boolean partnerLeaving = pv == null; // 搭档已先行离开（同一批自动下落）→ 保持对接关系写回
            if (pv != null) {
                Pending pp = PENDING.get(pv.pilot);
                partnerLeaving = pp != null && !pp.enter;
            }
            if (!partnerLeaving) {
                UUID leaderId = v.dockFollowerId != null ? v.rocketId : v.dockLeaderId;
                UUID followerId = v.dockFollowerId != null ? v.dockFollowerId : v.rocketId;
                undockVoid(server, leaderId, followerId, "一方离开虚空");
            }
        }
        Runtime rtLeaveSaved = RUNTIMES.get(v.rocketId);
        data.remove(v.rocketId);
        RUNTIMES.remove(v.rocketId);
        ResourceKey<Level> originKey = ResourceKey.create(Registries.DIMENSION,
                ResourceLocation.parse(v.originDim == null ? "minecraft:overworld" : v.originDim));
        ServerLevel origin = server.getLevel(originKey);
        if (origin == null) {
            origin = server.overworld();
        }
        Entity ent = origin.getEntity(v.rocketId);
        if (!(ent instanceof LunarRocketEntity)) {
            try {
                origin.getChunkAt(new BlockPos((int) Math.floor(v.originX), (int) Math.floor(v.originY),
                        (int) Math.floor(v.originZ)));
            } catch (Throwable ignored) {
            }
            ent = origin.getEntity(v.rocketId);
        }
        double tx = v.originX, ty = v.originY + 1.0, tz = v.originZ;
        LunarRocketEntity rocket = ent instanceof LunarRocketEntity r ? r : null;
        if (rocket != null) {
            tx = rocket.getX();
            ty = rocket.getY() + 1.0;
            tz = rocket.getZ();
            if (rtLeaveSaved != null && rtLeaveSaved.hasComputer) {
                rocket.copyComputerFrom(rtLeaveSaved.computer);
            }
            rocket.applyVoyageRecord(v.state, v.stageMask, v.throttle, v.autopilot,
                    v.nodeActive, v.nodeTime, v.nodeDvP, v.nodeDvN, v.nodeDvR);
            rocket.setEscapeState(v.escapeState);
            rocket.setEscapeTicks(v.escapeTicks);
            if (v.capsuleOnly) {
                rocket.enterCapsuleOnly(); // 返回舱优先：内部会清掉 payloadOnly
            } else if (v.payloadOnly) {
                rocket.enterPayloadOnly();
            }
            rocket.applyFuelTypeAndScale(v.fuelType, v.dvScale);
            if (v.charge >= 0) {
                rocket.setChargeFraction(v.charge / (double) Math.max(1, v.chargeCap));
            }
            if (v.dockFollowerId != null) {
                // leader 写回：搭档=follower；同时给同维度里的 follower 实体也预置对接链接
                rocket.applyDockFromVoyage(1, v.dockFollowerId, v.dockPartnerVariant, v.dockPartnerMask);
                LunarRocketEntity fe = findOriginEntity(server, v.originDim, v.dockFollowerId);
                if (fe != null) {
                    fe.applyDockFromVoyage(2, v.rocketId, v.variant, v.stageMask);
                }
            } else if (v.dockLeaderId != null) {
                rocket.applyDockFromVoyage(2, v.dockLeaderId, v.dockPartnerVariant, v.dockPartnerMask);
                LunarRocketEntity le = findOriginEntity(server, v.originDim, v.dockLeaderId);
                if (le != null) {
                    le.applyDockFromVoyage(1, v.rocketId, v.variant, v.stageMask);
                }
            }
        }
        if (rocket == null && landingPending) {
            // 自动着陆流程：实体未在主世界找到时不把驾驶员丢回高空；马上由 landRocketOnBody 重建实体并着陆到目标维度
            NewHorizonCore.LOG.warn("[Void] 离开虚空：{} 主世界冻结实体未找到，转入自动着陆重建流程", pilot.getScoreboardName());
        } else {
            pilot.teleportTo(origin, tx, ty, tz, java.util.Set.of(), pilot.getYRot(), pilot.getXRot());
            pilot.setDeltaMovement(Vec3.ZERO);
            pilot.fallDistance = 0.0F;
            pilot.setNoGravity(false);
            if (rocket != null && !rocket.isRemoved() && rocket.getPassengers().size() < 4) {
                pilot.startRiding(rocket, true);
            }
            if (!landingPending) {
                releaseChunk(origin, ((int) Math.floor(v.originX)) >> 4, ((int) Math.floor(v.originZ)) >> 4);
            }
            PacketDistributor.sendToPlayer(pilot, VoidVoyagePayload.clear(-1));
            NewHorizonCore.LOG.info("[Void] 离开虚空：{} 解冻飞行器（{}），回到 {} @ ({}, {}, {})",
                    pilot.getScoreboardName(), rocket != null ? "实体已按星图记录恢复" : "实体未找到，按记录坐标落地",
                    originKey.location(), String.format("%.1f", tx), String.format("%.1f", ty), String.format("%.1f", tz));
        }
        return true;
    }

    /** 装备模块编码 → 自动驾驶电脑等级：-1 无 / 0 LV / 1 HV。质子号只认 HV（LV 级不可安装/使用）。 */
    private static int outfitComputerTier(int code, String kind) {
        me.moltea.unbound.rocket.Outfit o = me.moltea.unbound.rocket.Outfit.decode(code);
        boolean proton = "proton".equalsIgnoreCase(kind);
        int tier = -1;
        for (int i = 0; i < 6; i++) {
            me.moltea.unbound.rocket.RocketModule m = o.at(i);
            if (m == null) {
                continue;
            }
            if ("autopilot_computer_hv".equals(m.id())) {
                return RocketComputer.TIER_HV;
            }
            if ("autopilot_computer".equals(m.id()) && !proton) {
                tier = RocketComputer.TIER_LV;
            }
        }
        return tier;
    }

    /** 装备模块编码 → 是否安装着陆缓冲器（着陆段省油 30%）。 */
    private static boolean outfitHasLandingGear(int code) {
        try {
            return me.moltea.unbound.rocket.Outfit.decode(code)
                    .has(me.moltea.unbound.rocket.RocketModule.LANDING_GEAR);
        } catch (Throwable t) {
            return false;
        }
    }

    private static Runtime runtimeOfPilot(ServerPlayer player) {
        if (player == null) {
            return null;
        }
        VoidVoyageData.Voyage v = VoidVoyageData.get(player.getServer()).byPilot(player.getUUID());
        return v == null ? null : RUNTIMES.get(v.rocketId);
    }

    private static boolean validVoidPilot(ServerPlayer player) {
        return player != null && VoidDimension.isVoid(player.level());
    }

    public static void applyControl(ServerPlayer player, int throttleDelta, int pitchInput, int yawInput) {
        if (!validVoidPilot(player)) {
            return;
        }
        Runtime rt = runtimeOfPilot(player);
        if (rt == null) {
            return;
        }
        if (EVA.contains(player.getUUID())) {
            return; // 太空行走（EVA）中不向火箭发送操纵输入
        }
        VoidVoyageData.Voyage vCtrl = VoidVoyageData.get(player.getServer()).get(rt.rocketId);
        if (vCtrl != null && vCtrl.dockLeaderId != null) {
            return; // 被对接方（follower）失去手动操控
        }
        if (rt.hasComputer && rt.computer.armed) {
            return; // 电脑程序执行中：禁用玩家手动操纵；待机/燃料中断后退回手动可用
        }
        if (throttleDelta != 0) {
            rt.throttle = Math.max(0, Math.min(100, rt.throttle + Math.max(-10, Math.min(10, throttleDelta))));
        }
        rt.pendingPitch = Math.max(-1, Math.min(1, pitchInput));
        rt.pendingYaw = Math.max(-1, Math.min(1, yawInput));
    }

    /** 发送自动驾驶电脑状态给驾驶员（HUD 显示）。 */
    private static void sendComputerState(ServerPlayer pilot, int entityId, Runtime rt) {
        if (pilot == null || rt == null) {
            return;
        }
        RocketComputer c = rt.computer;
        PacketDistributor.sendToPlayer(pilot, new me.moltea.newhorizon.network.ComputerStatePayload(
                entityId, rt.hasComputer, c.mode, c.fromOrbit, c.targetLat, c.targetLon, c.targetId,
                c.armed, c.statusCode, c.statusMsg, rt.computerTier >= 0 ? rt.computerTier : c.tier,
                c.dockTargetName == null ? "" : c.dockTargetName));
    }

    /** 对接搭档玩家（不在玩家/未在线返回 null）。 */
    private static ServerPlayer dockPartnerPlayer(MinecraftServer server, VoidVoyageData data,
                                                  VoidVoyageData.Voyage v, ServerPlayer self) {
        if (server == null || data == null || v == null || (v.dockLeaderId == null && v.dockFollowerId == null)) {
            return null;
        }
        UUID leaderId = v.dockFollowerId != null ? v.rocketId : v.dockLeaderId;
        UUID followerId = v.dockLeaderId != null ? v.rocketId : v.dockFollowerId;
        VoidVoyageData.Voyage lv = data.get(leaderId);
        VoidVoyageData.Voyage fv = data.get(followerId);
        if (lv == null || fv == null) {
            return null;
        }
        UUID otherPilot = v.dockFollowerId != null ? fv.pilot : lv.pilot;
        if (self != null && self.getUUID().equals(otherPilot)) {
            return self;
        }
        return server.getPlayerList().getPlayer(otherPilot);
    }

    /**
     * 解析「谁能用程序电脑控制对接结构」：
     * - 未对接：自己控制自己；
     * - 已对接且对方在线（多人）：必须对方在聊天栏同意申请；拒绝/未回应前返回 null（不能使用程序电脑）；
     * - 已对接且对方离线/单人：自动允许；获准后统一返回 leader 运行时（电脑带动整个对接结构，不解除对接）。
     */
    private static Runtime resolveDockComputer(ServerPlayer player, VoidVoyageData data,
                                               VoidVoyageData.Voyage v, Runtime ownRt, boolean requestIfNeeded) {
        if (v == null || (v.dockLeaderId == null && v.dockFollowerId == null)) {
            return ownRt;
        }
        UUID leaderId = v.dockFollowerId != null ? v.rocketId : v.dockLeaderId;
        VoidVoyageData.Voyage lv = data.get(leaderId);
        if (lv == null) {
            return ownRt;
        }
        ServerPlayer lp = player.getServer().getPlayerList().getPlayer(lv.pilot);
        Runtime lrt = RUNTIMES.get(leaderId);
        if (lrt == null && lp != null) {
            lrt = ensureRuntime(lv, lp);
        }
        if (lrt == null) {
            return null;
        }
        ServerPlayer partner = dockPartnerPlayer(player.getServer(), data, v, player);
        boolean partnerHere = partner != null && VoidDimension.isVoid(partner.level());
        if (!partnerHere) {
            DOCK_CTRL_APPROVED.put(leaderId, player.getUUID());
            return lrt;
        }
        if (player.getUUID().equals(DOCK_CTRL_APPROVED.get(leaderId))) {
            return lrt;
        }
        if (!requestIfNeeded) {
            return null;
        }
        long now = System.currentTimeMillis();
        DockCtrlRequest req = DOCK_CTRL_PENDING.get(leaderId);
        if (req == null || req.expireMs() < now || !req.requester().equals(player.getUUID())
                || !req.approver().equals(partner.getUUID())) {
            DOCK_CTRL_PENDING.put(leaderId, new DockCtrlRequest(leaderId, player.getUUID(), partner.getUUID(), now + 60_000L));
            player.sendSystemMessage(Component.literal("已向 " + partner.getScoreboardName()
                    + " 发起程序电脑控制申请（对接结构保持对接）：等待对方在聊天栏点击 [同意]/[拒绝]（60 秒内有效）"));
            Component yes = Component.literal(" [同意] ").withStyle(st -> st.withColor(ChatFormatting.GREEN)
                    .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/nhdock accept")));
            Component no = Component.literal(" [拒绝] ").withStyle(st -> st.withColor(ChatFormatting.RED)
                    .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/nhdock deny")));
            partner.sendSystemMessage(Component.literal("对接搭档 " + player.getScoreboardName()
                    + " 请求使用程序电脑控制对接结构：").append(yes).append(no));
            NewHorizonCore.LOG.info("[Void] 对接程序控制申请：{} -> {}（leader {}）",
                    player.getScoreboardName(), partner.getScoreboardName(), leaderId);
        } else {
            player.sendSystemMessage(Component.literal("已向 " + partner.getScoreboardName() + " 发出申请，等待对方回应…"));
        }
        return null;
    }

    /** /nhdock accept|deny 入口：被申请的玩家回应。 */
    public static int handleDockControlResponse(ServerPlayer approver, boolean accept) {
        if (approver == null) {
            return 0;
        }
        long now = System.currentTimeMillis();
        DockCtrlRequest hit = null;
        for (DockCtrlRequest r : new ArrayList<>(DOCK_CTRL_PENDING.values())) {
            if (r.expireMs() < now) {
                DOCK_CTRL_PENDING.remove(r.leaderId());
                continue;
            }
            if (r.approver().equals(approver.getUUID())) {
                hit = r;
                break;
            }
        }
        if (hit == null) {
            approver.sendSystemMessage(Component.literal("当前没有待你回应的对接程序电脑控制申请"));
            return 0;
        }
        DOCK_CTRL_PENDING.remove(hit.leaderId());
        MinecraftServer server = approver.getServer();
        ServerPlayer req = server == null ? null : server.getPlayerList().getPlayer(hit.requester());
        if (accept) {
            DOCK_CTRL_APPROVED.put(hit.leaderId(), hit.requester());
            if (req != null) {
                req.sendSystemMessage(Component.literal("对方已同意：你获得对接结构程序电脑控制权（保持对接；再入大气层会被程序拦截）"));
            }
            approver.sendSystemMessage(Component.literal("已同意对方使用程序电脑控制对接结构（保持对接，组合体由该程序带动）"));
        } else {
            if (req != null) {
                req.sendSystemMessage(Component.literal("对方已拒绝：你无法使用程序电脑控制该对接结构"));
            }
            approver.sendSystemMessage(Component.literal("已拒绝对方的程序电脑控制申请"));
        }
        return 1;
    }

    /** 虚空内自动驾驶电脑按钮/选点/坐标输入。 */
    public static void handleComputerAction(ServerPlayer player, int action, double lat, double lon, String targetId) {
        if (!validVoidPilot(player) || EVA.contains(player.getUUID())) {
            return;
        }
        Runtime ownRt = runtimeOfPilot(player);
        if (ownRt == null) {
            return;
        }
        VoidVoyageData dataAct = VoidVoyageData.get(player.getServer());
        VoidVoyageData.Voyage vComp = dataAct.get(ownRt.rocketId);
        Runtime rt = ownRt;
        if (vComp != null && (vComp.dockLeaderId != null || vComp.dockFollowerId != null)) {
            boolean stopOnly = action == me.moltea.newhorizon.network.LunarComputerPayload.ACT_STOP;
            Runtime ctrl = resolveDockComputer(player, dataAct, vComp, ownRt, !stopOnly);
            if (ctrl == null) {
                return; // 未获对方同意：不能使用程序电脑（已发出申请/被拒绝）
            }
            rt = ctrl;
            vComp = dataAct.get(rt.rocketId);
        }
        if (!rt.hasComputer) {
            return;
        }
        rt.computer.tier = Math.max(RocketComputer.TIER_LV, rt.computerTier);
        rt.computer.rocketKindId = rt.kind;
        if (vComp != null) {
            rt.computer.rocketVariant = vComp.variant;
        }
        rt.computer.availPowerSec = Math.max(0.0, rt.chargeFrac) * Math.max(1.0, rt.powerBudgetSec);
        VoidVoyageData.Voyage vAct = dataAct.get(rt.rocketId);
        refreshDockTarget(player.getServer(), dataAct, rt, vAct);
        switch (action) {
            case me.moltea.newhorizon.network.LunarComputerPayload.ACT_ORBIT -> rt.computer.selectMode(RocketComputer.MODE_ORBIT);
            case me.moltea.newhorizon.network.LunarComputerPayload.ACT_COORD -> rt.computer.selectMode(RocketComputer.MODE_COORD);
            case me.moltea.newhorizon.network.LunarComputerPayload.ACT_PLANET -> rt.computer.selectMode(RocketComputer.MODE_PLANET);
            case me.moltea.newhorizon.network.LunarComputerPayload.ACT_RETURN -> rt.computer.selectReturnMode();
            case me.moltea.newhorizon.network.LunarComputerPayload.ACT_DOCK -> {
                if (!rt.computer.selectDockMode()) {
                    voidMsg(player, "请先按 5 打开星图，点选另一架玩家飞行器作为对接目标");
                } else {
                    refreshDockTarget(player.getServer(), dataAct, rt, vAct);
                }
            }
            case me.moltea.newhorizon.network.LunarComputerPayload.ACT_TOGGLE_FROM_ORBIT -> rt.computer.toggleFromOrbit();
            case me.moltea.newhorizon.network.LunarComputerPayload.ACT_SET_COORD -> rt.computer.setCoordTarget(lat, lon);
            case me.moltea.newhorizon.network.LunarComputerPayload.ACT_SET_PLANET -> rt.computer.setPlanetTarget(targetId);
            case me.moltea.newhorizon.network.LunarComputerPayload.ACT_SET_DOCK -> {
                try {
                    java.util.UUID tu = java.util.UUID.fromString(targetId == null ? "" : targetId);
                    VoidVoyageData.Voyage tv = dataAct.get(tu);
                    String tn = "玩家飞行器";
                    if (tv != null) {
                        ServerPlayer tp = player.getServer().getPlayerList().getPlayer(tv.pilot);
                        if (tp != null) {
                            tn = tp.getScoreboardName();
                        }
                    }
                    rt.computer.selectDockTarget(tu, tn);
                    refreshDockTarget(player.getServer(), dataAct, rt, vAct);
                } catch (Throwable ignored) {
                }
            }
            case me.moltea.newhorizon.network.LunarComputerPayload.ACT_STOP -> {
                rt.computer.stop("已停止：待机（按 6 重新执行）");
                rt.autopilot = false;
                rt.throttle = 0;
            }
            case me.moltea.newhorizon.network.LunarComputerPayload.ACT_EXECUTE -> {
                if (rt.computer.armed) {
                    rt.computer.stop("已停止：待机（按 6 重新执行）");
                    rt.autopilot = false;
                    rt.throttle = 0;
                } else {
                    if (rt.chargeFrac <= 0.0) {
                        rt.computer.stop("电量不足：发射前请先给火箭充电（Unbound 电量槽）");
                        player.sendSystemMessage(Component.literal(
                                "自动驾驶电脑：火箭电量不足（0%），无法执行程序；请先给火箭充电（或加装电池/太阳能板）"));
                        sendComputerState(player, rt.entityId, rt);
                        return;
                    }
                    RocketSpec sp = "proton".equalsIgnoreCase(rt.kind) ? RocketSpec.PROTON : RocketSpec.LUNAR;
                    rt.computer.evaluate(rt.flight, sp, rt.stageMask);
                    if (!rt.computer.tryArm(rt.flight, sp, rt.stageMask)) {
                        player.sendSystemMessage(Component.literal("自动驾驶电脑：" + rt.computer.statusMsg));
                    } else {
                        player.sendSystemMessage(Component.literal("自动驾驶电脑：开始执行 → " + rt.computer.modeName()));
                    }
                }
            }
            default -> {
            }
        }
        if (!rt.computer.armed) {
            RocketSpec sp = "proton".equalsIgnoreCase(rt.kind) ? RocketSpec.PROTON : RocketSpec.LUNAR;
            rt.computer.availPowerSec = Math.max(0.0, rt.chargeFrac) * Math.max(1.0, rt.powerBudgetSec);
            rt.computer.evaluate(rt.flight, sp, rt.stageMask);
        }
        sendComputerState(player, rt.entityId, rt);
        if (vComp != null && (vComp.dockLeaderId != null || vComp.dockFollowerId != null)) {
            ServerPlayer partner = dockPartnerPlayer(player.getServer(), dataAct, vComp, player);
            if (partner != null) {
                sendComputerState(partner, rt.entityId, rt);
            }
        }
    }

    // ── 紧急逃逸（2026-12-25）：虚空内与实体同规则（仅手操 + 逃逸塔在位；弹射 5 秒；虚空不开伞） ──
    /**
     * 启动虚空紧急逃逸（特殊分级）：在虚空维度锚点旁分出特殊残骸实体（可 EVA 靠近右键回收），
     * 本体转为「逃逸塔 + 驾驶舱」组合模型并沿径向高速弹射 5 秒（{@link LunarRocketEntity#ESCAPE_EJECT_TICKS}）；
     * 结束后抛塔变回普通驾驶舱（虚空维度不开伞）。
     */
    private static void startVoidEscape(ServerPlayer player, Runtime rt, VoidVoyageData.Voyage v, VoidVoyageData data) {
        if (rt == null || rt.flight == null || v == null || data == null) {
            return;
        }
        if (rt.escapeState != 0) {
            voidMsg(player, "紧急逃逸已经启动过了");
            return;
        }
        if ((rt.stageMask & 8) == 0) {
            voidMsg(player, "逃逸塔已经被抛离，无法启动紧急逃逸");
            return;
        }
        if (rt.docked || v.dockLeaderId != null || v.dockFollowerId != null) {
            voidMsg(player, "对接组合体不能启动紧急逃逸：请先按 G 解除对接");
            return;
        }
        if (rt.autopilot || (rt.hasComputer && rt.computer != null && rt.computer.armed)) {
            voidMsg(player, "只有手操模式（关闭自动驾驶、电脑未执行程序）才能使用紧急逃逸");
            return;
        }
        boolean proton = "proton".equalsIgnoreCase(rt.kind);
        int remMask = proton ? (1 | 2 | 4 | 16) : (1 | 2);
        // ① 在虚空锚点旁分出特殊残骸（原地悬停，玩家远离 3 区块后才开始 20 秒销毁；可右键回收）
        MinecraftServer srv = player.getServer();
        ServerLevel vl = srv == null ? null : srv.getLevel(VoidDimension.KEY);
        if (vl != null) {
            try {
                LunarRocketEntity rem = me.moltea.newhorizon.registry.NHEntities.LUNAR_ROCKET.get().create(vl);
                if (rem != null) {
                    // 放在虚空锚点 +X 6 格（与玩家/虚拟箭体错开，EVA 可飞近右键回收；相距 < 3 区块不会倒计时）
                    rem.moveTo(VoidDimension.ANCHOR_X + 6.0, VoidDimension.ANCHOR_Y + 2.0, VoidDimension.ANCHOR_Z,
                            180.0F, 0.0F);
                    rem.setYHeadRot(180.0F);
                    rem.setKind(proton ? RocketKind.PROTON.id : RocketKind.LUNAR.id);
                    rem.setVariant(v.variant);
                    rem.setOutfitCode(v.outfitCode);
                    rem.setStageMask(remMask);
                    rem.setDebris(true);
                    rem.setEscapeRemnant(true);
                    rem.setEngineOn(false);
                    rem.setThrottle(0);
                    rem.setAutopilot(false);
                    rem.setFuel(0);
                    rem.setCharge(0);
                    rem.noPhysics = true;
                    rem.resetLifeTicks();
                    vl.addFreshEntity(rem);
                }
            } catch (Throwable t) {
                NewHorizonCore.LOG.warn("[Void] 生成逃逸残骸失败：{}", t.toString());
            }
        }
        // ② 本体停火/解除电脑/清节点
        rt.throttle = 0;
        rt.autopilot = false;
        rt.pendingPitch = 0;
        rt.pendingYaw = 0;
        rt.warpIdx = 0;
        if (rt.computer != null) {
            rt.computer.armed = false;
            rt.computer.phase = 0;
            rt.computer.stop("紧急逃逸：电脑已解除，改由逃逸塔接管");
        }
        rt.flight.setExternalGuidance(false);
        rt.flight.clearNode();
        // ③ 本体转为「逃逸塔 + 驾驶舱」：只留驾驶舱位，给径向高速弹射初速
        rt.escapeState = 1;
        rt.escapeTicks = LunarRocketEntity.ESCAPE_EJECT_TICKS;
        rt.stageMask = 4;
        rt.capsuleOnly = true;
        rt.flight.setCapsuleOnly(true);
        boostRadialEjection(rt.flight);
        rt.heatK = AMBIENT_K;
        v.state = rt.flight.captureState();
        v.stageMask = rt.stageMask;
        v.capsuleOnly = true;
        v.escapeState = rt.escapeState;
        v.escapeTicks = rt.escapeTicks;
        v.throttle = 0;
        v.autopilot = false;
        v.nodeActive = false;
        v.nodeTime = 0.0;
        data.touch();
        PacketDistributor.sendToPlayer(player, VoidVoyagePayload.of(rt.entityId, v, false,
                rt.flight.nodeRemaining(), rt.heatK, 1, false));
        sendComputerState(player, rt.entityId, rt);
        voidMsg(player, "紧急逃逸启动！逃逸塔带着驾驶舱高速弹射 5 秒……（虚空维度不开伞）");
        NewHorizonCore.LOG.info("[Void] {} 紧急逃逸：{} id={} 掩码=0x{} → 驾驶舱 0x4；残骸掩码=0x{}（{} 高度 {} km）",
                player.getScoreboardName(), rt.kind, v.rocketId, Integer.toHexString(v.stageMask),
                Integer.toHexString(remMask), rt.kind,
                String.format(java.util.Locale.ROOT, "%.1f", rt.flight.altitude() / 1000.0));
    }

    /** 逃逸弹射段每 tick：保持径向 190 m/s + 推进 0.05 s；倒计时归零抛塔（虚空不开伞）。 */
    private static void tickVoidEscape(VoidVoyageData data, VoidVoyageData.Voyage v,
                                       ServerPlayer pilot, Runtime rt) {
        int left = Math.max(0, rt.escapeTicks - 1);
        rt.escapeTicks = left;
        rt.throttle = 0;
        rt.autopilot = false;
        rt.pendingPitch = 0;
        rt.pendingYaw = 0;
        rt.flight.setAtmosphere(PlanetAtmosphere.byDimensionId(rt.flight.centerBody().id()));
        rt.flight.setLandingGear(false);
        if (left >= 0) {
            boostRadialEjection(rt.flight);
        }
        rt.flight.setCapsuleOnly(true);
        rt.flight.step(0.05, rt.stageMask, 0, false);
        rt.heatK = AMBIENT_K;
        v.state = rt.flight.captureState();
        v.stageMask = rt.stageMask;
        v.capsuleOnly = true;
        v.escapeState = rt.escapeState;
        v.escapeTicks = rt.escapeTicks;
        v.throttle = 0;
        v.autopilot = false;
        v.nodeActive = false;
        v.nodeTime = 0.0;
        if (left <= 0) {
            rt.escapeState = 2;
            rt.escapeTicks = 0;
            v.escapeState = 2;
            v.escapeTicks = 0;
            voidMsg(pilot, "逃逸塔已抛离：驾驶舱恢复正常（虚空维度不开伞）");
            NewHorizonCore.LOG.info("[Void] 火箭 {} 逃逸弹射结束：抛塔 → 仅驾驶舱（虚空维度不开伞，高度 {} km）",
                    v.rocketId, String.format(java.util.Locale.ROOT, "%.2f", rt.flight.altitude() / 1000.0));
        }
        data.touch();
        PacketDistributor.sendToPlayer(pilot, VoidVoyagePayload.of(rt.entityId, v, false,
                rt.flight.nodeRemaining(), rt.heatK, 1, false));
    }

    /** 逃逸弹射：不足 {@link LunarRocketEntity#ESCAPE_EJECT_SPEED_MPS} 的径向速度补足（其余状态量保持不变）。 */
    private static void boostRadialEjection(LunarFlight flight) {
        LunarFlight.State st = flight.captureState();
        double px = st.px(), py = st.py(), pz = st.pz();
        double norm = Math.sqrt(px * px + py * py + pz * pz);
        double ux, uy, uz;
        if (norm > 1.0) {
            ux = px / norm;
            uy = py / norm;
            uz = pz / norm;
        } else {
            ux = 0.0;
            uy = 1.0;
            uz = 0.0;
        }
        double vx = st.vx(), vy = st.vy(), vz = st.vz();
        double vr = vx * ux + vy * uy + vz * uz;
        if (vr < LunarRocketEntity.ESCAPE_EJECT_SPEED_MPS) {
            double add = LunarRocketEntity.ESCAPE_EJECT_SPEED_MPS - vr;
            vx += ux * add;
            vy += uy * add;
            vz += uz * add;
        }
        LunarFlight.State ns = new LunarFlight.State(px, py, pz, vx, vy, vz,
                st.prop0(), st.prop1(), st.prop2(), st.missionTime(), true, true,
                90.0, st.headingDeg(), st.qw(), st.qx(), st.qy(), st.qz(),
                st.wx(), st.wy(), st.wz(), st.chuteDeployed(), st.chuteFill(),
                st.shieldDamage(), st.centerId(), false);
        flight.applyState(ns);
        flight.setCapsuleOnly(true);
    }

    public static void handleSeatAction(ServerPlayer player, int action) {
        if (!validVoidPilot(player)) {
            return;
        }
        if (action == 0) {
            // 2026-12-25：驾驶舱→太空行走 = 连按两下 Shift；太空行走→驾驶舱 = 靠近火箭右键锁定 + 空格确认（客户端发同一 ACTION_LEAVE）
            Runtime rt0 = runtimeOfPilot(player);
            if (rt0 == null) {
                VoidVoyageData.Voyage v0 = VoidVoyageData.get(player.getServer()).byPilot(player.getUUID());
                if (v0 != null) {
                    rt0 = ensureRuntime(v0, player);
                }
            }
            if (rt0 == null) {
                return;
            }
            if (EVA.contains(player.getUUID())) {
                exitEvaToCockpit(player, rt0);
            } else {
                enterEva(player, rt0);
            }
            return;
        }
        if (EVA.contains(player.getUUID())) {
            return; // 太空行走中禁用飞行操作键（分级/开伞/对接等）
        }
        Runtime rt = runtimeOfPilot(player);
        if (rt == null) {
            return;
        }
        VoidVoyageData.Voyage vAct = VoidVoyageData.get(player.getServer()).get(rt.rocketId);
        if (vAct != null && vAct.dockLeaderId != null && action != 5 && action != 6 && action != 0) {
            return; // 被对接 follower：除解除对接/交换资源/离开外无操作权限
        }
        if (action == 4) {
            deployChute(player, rt); // 返回舱开伞：应急独立按键，不受电脑锁定
            return;
        }
        if (action == 5) {
            dockOrUndockVoid(player, rt); // 对接/解除对接（虚拟质子号）
            return;
        }
        if (action == 6) {
            transferVoid(player, rt); // 对接交换燃料/电量
            return;
        }
        if (action == 9) {
            deployGearVoid(player, rt); // 手动展开着陆腿（L；登月火箭手动模式，一级抛离后可用）
            return;
        }
        if (action == 10) {
            VoidVoyageData dEsc = VoidVoyageData.get(player.getServer());
            VoidVoyageData.Voyage vEsc = dEsc == null ? null : dEsc.get(rt.rocketId);
            if (vEsc != null) {
                startVoidEscape(player, rt, vEsc, dEsc); // 紧急逃逸（H / HUD 红色按钮；仅手操 + 逃逸塔在位）
            }
            return;
        }
        if (action == me.moltea.newhorizon.network.LunarSeatActionPayload.ACTION_WARP_UP
                || action == me.moltea.newhorizon.network.LunarSeatActionPayload.ACTION_WARP_DOWN) {
            if (rt.proximityLock) {
                voidMsg(player, "多人时间互锁：附近有其它飞行器/对接目标（" + rt.proximityReason
                        + "），双方时间加速已锁定 ×1，远离后自动解除");
                return;
            }
            int dir = action == me.moltea.newhorizon.network.LunarSeatActionPayload.ACTION_WARP_UP ? 1 : -1;
            int idx = Math.max(0, Math.min(WARP_STEPS.length - 1, rt.warpIdx + dir));
            if (idx != rt.warpIdx) {
                rt.warpIdx = idx;
                voidMsg(player, "时间加速档位 ×" + WARP_STEPS[idx]
                        + (WARP_STEPS[idx] > 1 ? "（点火中与熄火 5 秒内自动回到 ×1）" : ""));
            }
            return;
        }
        boolean protonPayloadSep = action == 2 && "proton".equalsIgnoreCase(rt.kind) && !rt.payloadOnly
                && (rt.stageMask & 3) == 0 && (rt.stageMask & 4) != 0;
        // 2026-12-24 用户要求：登月火箭玩家也能手动分离一级↔二级、二级↔驾驶舱（返回舱）；
        // 即使电脑程序执行中，空格分级也立即生效（程序下一步按剩余分级继续）。
        boolean lunarManualSep = action == 2 && "lunar".equalsIgnoreCase(rt.kind)
                && (rt.stageMask & (1 | 2 | 8)) != 0;
        if (rt.hasComputer && rt.computer.armed && (action == 2 || action == 3)
                && !protonPayloadSep && !lunarManualSep) {
            return; // 电脑程序执行中：禁用玩家手动分级/AP 开关（质子号仅剩三级、登月火箭一级/二级/逃逸塔除外）
        }
        if (action == 2) {
            int beforeMask = rt.stageMask;
            jettisonNext(player, rt);
            if (rt.hasComputer && rt.computer.armed && rt.stageMask != beforeMask) {
                voidMsg(player, "手动分离成功：已抛离下一分级（电脑程序按剩余分级继续执行）");
            }
        } else if (action == 3) {
            rt.autopilot = !rt.autopilot;
            NewHorizonCore.LOG.info("[Void] {} {}自动驾驶（虚空记录）", player.getScoreboardName(),
                    rt.autopilot ? "开启" : "关闭");
        }
    }

    // ── 虚空太空行走（EVA）：两下 Shift 离舱；靠近火箭右键 + 空格确认回舱；驾驶员离舱 = 立即熄火滑行 ──

    /** 驾驶员离开火箭进入太空行走：飞行中立即熄火（油门 0 / 自动驾驶与电脑解除 / 清节点）+ 出舱点 + 零重力飞行。 */
    private static void enterEva(ServerPlayer player, Runtime rt) {
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        VoidVoyageData data = VoidVoyageData.get(server);
        VoidVoyageData.Voyage v = data.get(rt.rocketId);
        if (v == null) {
            return;
        }
        // 驾驶员离舱：立即自动熄火
        if (player.isPassenger()) {
            player.stopRiding();
        }
        rt.throttle = 0;
        rt.autopilot = false;
        rt.pendingPitch = 0;
        rt.pendingYaw = 0;
        rt.computer.armed = false;
        rt.computer.phase = 0;
        if (rt.flight != null) {
            rt.flight.clearNode();
            rt.flight.setExternalGuidance(false);
        }
        v.throttle = 0;
        v.autopilot = false;
        v.nodeActive = false;
        v.state = rt.flight != null ? rt.flight.captureState() : v.state;
        data.touch();
        // 出舱点（箭体表面外安全距离）+ 零重力飞行
        double[] sp = VoidEvaGeometry.hatchSpawn();
        ServerLevel vl = (ServerLevel) player.level();
        player.setNoGravity(true);
        player.getAbilities().mayfly = true;
        player.getAbilities().flying = true;
        player.getAbilities().setFlyingSpeed(0.035F);
        player.onUpdateAbilities();
        player.setInvisible(false); // EVA 直接按玩家原样渲染（不再隐藏本体/自绘宇航员）
        player.teleportTo(vl, sp[0], sp[1], sp[2], java.util.Set.of(), 90.0F, 0.0F);
        player.setDeltaMovement(Vec3.ZERO);
        EVA.add(player.getUUID());
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                new me.moltea.newhorizon.network.VoidEvaPayload(true));
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                VoidVoyagePayload.of(rt.entityId, v, false, 0.0, rt.heatK));
        voidMsg(player, "已离开火箭，进入太空 EVA：WASD 移动 / 空格上升 / Shift 下降 / 鼠标转向；靠近火箭按 右键 锁定，再按 空格 确认返回驾驶舱。舱外需宇航服本体供氧、加热模块防寒、温控模块防辐射。驾驶员离舱，火箭已自动熄火滑行。");
        NewHorizonCore.LOG.info("[Void] {} 离舱 EVA（火箭 {} 立即熄火滑行）", player.getScoreboardName(), rt.rocketId);
    }

    /** 返回驾驶舱（火箭保持熄火滑行状态，不自动点火）。 */
    private static void exitEvaToCockpit(ServerPlayer player, Runtime rt) {
        EVA.remove(player.getUUID());
        if (player.level() instanceof ServerLevel vl) {
            player.teleportTo(vl, VoidDimension.ANCHOR_X, VoidDimension.ANCHOR_Y, VoidDimension.ANCHOR_Z,
                    java.util.Set.of(), 180.0F, 16.0F);
        }
        player.setDeltaMovement(Vec3.ZERO);
        player.setNoGravity(true);
        player.setInvisible(false);
        restoreAbilities(player);
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                new me.moltea.newhorizon.network.VoidEvaPayload(false));
        voidMsg(player, "已返回驾驶舱（火箭仍为熄火滑行状态，需重新点火/开启自动驾驶）");
    }

    private static void restoreAbilities(ServerPlayer player) {
        if (player == null || player.isCreative() || player.isSpectator()) {
            return;
        }
        player.getAbilities().mayfly = false;
        player.getAbilities().flying = false;
        player.getAbilities().setFlyingSpeed(0.05F);
        player.onUpdateAbilities();
    }

    /** 离开虚空/死亡/断线时清理 EVA 状态（隐藏、飞行能力、客户端相机）。 */
    private static void cleanupEva(ServerPlayer player) {
        if (player == null) {
            return;
        }
        boolean was = EVA.remove(player.getUUID());
        player.setInvisible(false);
        restoreAbilities(player);
        if (was) {
            try {
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                        new me.moltea.newhorizon.network.VoidEvaPayload(false));
            } catch (Throwable ignored) {
            }
        }
    }

    public static boolean isDoingEva(ServerPlayer player) {
        return player != null && EVA.contains(player.getUUID());
    }

    // ── 虚空电脑对接程序 / EVA 加注（2026-12-22）──────────────────────────────

    /** 刷新对接程序目标的实时状态（必须是同虚空内、未对接的另一架玩家飞行器；否则置 null）。 */
    private static void refreshDockTarget(MinecraftServer server, VoidVoyageData data, Runtime rt, VoidVoyageData.Voyage v) {
        if (rt == null || rt.computer == null) {
            return;
        }
        RocketComputer c = rt.computer;
        if (c.dockTargetRocketId == null) {
            c.dockTargetState = null;
            return;
        }
        VoidVoyageData.Voyage tv = data.get(c.dockTargetRocketId);
        if (tv == null || v == null || tv == v || tv.state == null
                || tv.dockLeaderId != null || tv.dockFollowerId != null) {
            c.dockTargetState = null;
            return;
        }
        ServerPlayer tp = server.getPlayerList().getPlayer(tv.pilot);
        if (tp == null || !VoidDimension.isVoid(tp.level())) {
            c.dockTargetState = null;
            return;
        }
        Runtime trt = RUNTIMES.get(tv.rocketId);
        if (trt == null) {
            trt = ensureRuntime(tv, tp);
        }
        if (trt == null) {
            c.dockTargetState = null;
            return;
        }
        c.dockTargetState = trt.flight.captureState();
        c.dockTargetKind = tv.rocketKind();
        c.dockTargetMask = tv.stageMask;
        c.dockTargetName = tp.getScoreboardName();
    }

    /** 电脑对接程序在虚空内达成 Docking.check 条件后，由本机作为 leader 执行对接。 */
    private static boolean dockVoidByComputer(MinecraftServer server, VoidVoyageData data, Runtime rt, VoidVoyageData.Voyage v) {
        if (rt == null || v == null || rt.computer == null || rt.computer.dockTargetRocketId == null) {
            return false;
        }
        VoidVoyageData.Voyage tv = data.get(rt.computer.dockTargetRocketId);
        if (tv == null || tv == v || tv.state == null) {
            return false;
        }
        if (v.dockLeaderId != null || v.dockFollowerId != null || tv.dockLeaderId != null || tv.dockFollowerId != null) {
            return false;
        }
        if (!"proton".equalsIgnoreCase(v.kind) || !"proton".equalsIgnoreCase(tv.kind)) {
            return false;
        }
        if (v.originDim != null && tv.originDim != null && !v.originDim.equals(tv.originDim)) {
            return false;
        }
        ServerPlayer tp = server.getPlayerList().getPlayer(tv.pilot);
        if (tp == null || !VoidDimension.isVoid(tp.level())) {
            return false;
        }
        Runtime trt = RUNTIMES.get(tv.rocketId);
        if (trt == null) {
            trt = ensureRuntime(tv, tp);
        }
        if (trt == null) {
            return false;
        }
        Docking.Check chk = Docking.check(rt.flight.captureState(), v.rocketKind(), rt.stageMask,
                trt.flight.captureState(), tv.rocketKind(), tv.stageMask);
        if (!chk.ok()) {
            return false;
        }
        v.dockFollowerId = tv.rocketId;
        v.dockPartnerVariant = tv.variant;
        v.dockPartnerMask = tv.stageMask;
        tv.dockLeaderId = v.rocketId;
        tv.dockPartnerVariant = v.variant;
        tv.dockPartnerMask = rt.stageMask;
        trt.throttle = 0;
        trt.autopilot = false;
        trt.pendingPitch = 0;
        trt.pendingYaw = 0;
        trt.computer.armed = false;
        trt.computer.phase = 0;
        trt.flight.syncKinematicsFrom(rt.flight);
        rt.flight.setDockConfig(true, trt.flight.totalMassKg(tv.stageMask));
        v.state = rt.flight.captureState();
        tv.state = trt.flight.captureState();
        data.touch();
        ServerPlayer pilot = server.getPlayerList().getPlayer(v.pilot);
        String msg = "对接程序完成：已与 " + (tp == null ? "目标" : tp.getScoreboardName()) + " 平稳对接（"
                + chk.reason() + "）｜ [G] 解除对接 · [T] 交换燃料/电量";
        voidMsg(pilot, msg);
        voidMsg(tp, msg);
        sendComputerState(pilot, rt.entityId, rt);
        sendComputerState(tp, trt.entityId, trt);
        NewHorizonCore.LOG.info("[Void] 电脑对接程序完成：leader {} + follower {}，{}",
                v.rocketId, tv.rocketId, chk.reason());
        return true;
    }

    /**
     * 太空 EVA 加注：玩家按两下 Shift 离舱后，手持火箭燃料加注器面向火箭（4.8 格内）右键使用。
     * 成功则把加注器中的煤油/氢氧燃料补进当前虚空航程的在线推进剂，并把电脑从「燃料不足，程序中断」
     * 复位为待机（从零开始，玩家需要重新选择程序）。
     */
    public static boolean refuelFromEva(ServerPlayer player, net.minecraft.world.item.ItemStack stack) {
        if (player == null || stack == null || stack.isEmpty()) {
            return false;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return false;
        }
        if (!EVA.contains(player.getUUID()) || !VoidDimension.isVoid(player.level())) {
            voidMsg(player, "太空中加注燃料需要先按两下 Shift 离舱进入太空 EVA");
            return false;
        }
        VoidVoyageData data = VoidVoyageData.get(server);
        VoidVoyageData.Voyage v = data.byPilot(player.getUUID());
        if (v == null || v.state == null) {
            return false;
        }
        Runtime rt = ensureRuntime(v, player);
        if (rt == null) {
            return false;
        }
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle();
        if (!VoidEvaGeometry.rayAimsAtRocket(eye.x, eye.y, eye.z, look.x, look.y, look.z,
                v.state, v.rocketKind(), v.stageMask, 4.8)) {
            voidMsg(player, "请靠近火箭并面向箭体再右键使用加注器（EVA 加注距离约 4.8 格）");
            return false;
        }
        int canMb = me.moltea.newhorizon.item.RocketFuelCanisterItem.getFuelMb(stack);
        int canType = me.moltea.newhorizon.item.RocketFuelCanisterItem.getFuelType(stack);
        if (canMb <= 0) {
            voidMsg(player, "加注器为空：请先在 基础/高级灌装机 中装入煤油(RP-1) 或 氢氧燃料");
            return false;
        }
        LunarFlight f = rt.flight;
        if (RocketFuel.hasPropellant(f, rt.stageMask) && f.fuelType() != canType) {
            voidMsg(player, "无法混加：火箭当前使用 " + RocketFuel.nameZh(f.fuelType())
                    + "，加注器中是 " + RocketFuel.nameZh(canType));
            return false;
        }
        int wasType = f.fuelType();
        if (!RocketFuel.hasPropellant(f, rt.stageMask)) {
            f.setFuelType(canType);
        }
        double accepted = RocketFuel.addPropellant(f, rt.stageMask, rt.tank, canType, canMb);
        if (accepted <= 0.5) {
            voidMsg(player, "加注失败：燃料箱已满或燃料种类不匹配");
            return false;
        }
        if (!player.isCreative()) {
            me.moltea.newhorizon.item.RocketFuelCanisterItem.drain(stack, (int) Math.round(accepted));
        }
        f.setFuelType(canType);
        f.setDvFuelScale(1.0); // 太空补加按真实推进剂质量计入 Δv
        v.fuelType = canType;
        v.dvScale = 1.0;
        boolean restored = rt.computer.resetAfterRefuelIfNeeded();
        if (restored) {
            rt.throttle = 0;
            rt.autopilot = false;
            rt.pendingPitch = 0;
            rt.pendingYaw = 0;
            f.setExternalGuidance(false);
            f.clearNode();
        }
        v.state = f.captureState();
        data.touch();
        String msg = String.format(java.util.Locale.ROOT, "太空加注完成：%s +%d mB（%.2f B），%s推进剂 %.2f t",
                RocketFuel.nameZh(canType), (int) Math.round(accepted), accepted / 1000.0,
                wasType != canType ? "切换为" + RocketFuel.nameZh(f.fuelType()) + " · " : "",
                RocketFuel.currentPropKg(f, rt.stageMask) / 1000.0);
        if (restored) {
            msg += "；燃料已恢复，电脑程序已复位——请回舱重新选择程序";
        }
        voidMsg(player, msg);
        PacketDistributor.sendToPlayer(player, VoidVoyagePayload.of(rt.entityId, v,
                f.isEngineBurning(), f.nodeRemaining(), rt.heatK, rt.effectiveWarp, rt.autoWarping));
        sendComputerState(player, rt.entityId, rt);
        NewHorizonCore.LOG.info("[Void] {} EVA 加注 {}：+{} mB，燃料种类={}，电脑复位={}",
                player.getScoreboardName(), RocketFuel.nameZh(canType), Math.round(accepted), f.fuelType(), restored);
        return true;
    }

    /** 虚空内手动展开着陆腿（L 键；登月火箭手动模式，一级抛离、二级仍在位时可用；程序执行中禁止）。 */
    private static void deployGearVoid(ServerPlayer player, Runtime rt) {
        if (!"lunar".equalsIgnoreCase(rt.kind)) {
            voidMsg(player, "质子号自带着陆腿，无需手动展开");
            return;
        }
        if (rt.hasComputer && rt.computer.armed) {
            voidMsg(player, "电脑程序执行中：着陆腿由程序在下降阶段自动展开（待机/退回手动后再按 L）");
            return;
        }
        if (rt.flight == null) {
            return;
        }
        int mask = rt.stageMask;
        if ((mask & 1) != 0) {
            voidMsg(player, "一级尚未分离：先抛离一级、进入二级飞行后才能展开着陆腿");
            return;
        }
        if ((mask & 2) == 0) {
            voidMsg(player, "二级已分离：着陆腿随二级一起抛离，无法展开");
            return;
        }
        if (rt.flight.gearDeployed()) {
            voidMsg(player, "着陆腿已经展开");
            return;
        }
        rt.flight.deployLandingGear();
        VoidVoyageData data = VoidVoyageData.get(player.getServer());
        VoidVoyageData.Voyage v = data == null ? null : data.get(rt.rocketId);
        if (v != null) {
            v.state = rt.flight.captureState();
            data.touch();
        }
        voidMsg(player, "着陆腿已展开：着陆时提供支撑（无腿硬着陆会倾倒）");
        if (v != null) {
            PacketDistributor.sendToPlayer(player, VoidVoyagePayload.of(rt.entityId, v,
                    rt.flight.isEngineBurning(), rt.flight.nodeRemaining(), rt.heatK, rt.effectiveWarp, rt.autoWarping));
        }
        NewHorizonCore.LOG.info("[Void] {} 手动展开着陆腿（{}），stageMask=0x{}",
                player.getScoreboardName(), rt.kind, Integer.toHexString(mask));
    }

    /** 虚空内展开返回舱降落伞（P 键；整趟飞行一次；按真空/大气/星球输出反馈）。 */
    private static void deployChute(ServerPlayer player, Runtime rt) {
        VoidVoyageData data = VoidVoyageData.get(player.getServer());
        VoidVoyageData.Voyage v = data.get(rt.rocketId);
        rt.flight.setAtmosphere(PlanetAtmosphere.byDimensionId(v == null ? "minecraft:overworld" : v.originDim));
        if (!rt.flight.deployChute()) {
            player.sendSystemMessage(Component.literal("返回舱降落伞：已经用过（整趟飞行只能开一次）"));
            return;
        }
        PlanetAtmosphere atmo = rt.flight.atmosphere();
        double alt = Math.max(0.0, rt.flight.altitude());
        double rho = atmo.density(alt);
        String msg;
        if (!atmo.hasAtmosphere()) {
            msg = "返回舱降落伞已展开——" + atmo.zhName() + "无大气，伞衣无法充气，不会减速（" + atmo.note() + "）";
        } else if (rho <= 1.0E-6) {
            msg = String.format("返回舱降落伞已展开——当前高度 %.0f km 空气太稀薄，进入大气后自动充气（%s）",
                    alt / 1000.0, atmo.zhName());
        } else {
            msg = String.format("返回舱降落伞已展开——%s：%s；当前最大减速 ≈%.1f m/s²（整趟只能用一次）",
                    atmo.zhName(), atmo.note(), rt.flight.chutePeakDecel(rt.stageMask));
        }
        player.sendSystemMessage(Component.literal(msg));
        if (v != null) {
            v.state = rt.flight.captureState();
        }
        NewHorizonCore.LOG.info("[Void] {} 展开返回舱降落伞：{}", player.getScoreboardName(), msg);
    }

    // ── 虚空内对接 / 交换燃料电量 / 碰撞爆炸 / 热盾烧穿（2026-12-22）──────────────

    /** 给共享服务查虚空航程对应的冻结实体 id（优先运行时，其次按原维度实体 UUID 查）。 */
    public static int entityIdForVoyage(MinecraftServer server, UUID rocketId) {
        Runtime rt = RUNTIMES.get(rocketId);
        if (rt != null && rt.entityId >= 0) {
            return rt.entityId;
        }
        VoidVoyageData.Voyage v = VoidVoyageData.get(server).get(rocketId);
        if (v != null) {
            LunarRocketEntity e = findOriginEntity(server, v.originDim, rocketId);
            if (e != null) {
                if (rt != null) {
                    rt.entityId = e.getId();
                }
                return e.getId();
            }
        }
        return rt != null ? rt.entityId : -1;
    }

    private static LunarRocketEntity findOriginEntity(MinecraftServer server, String originDim, UUID id) {
        if (server == null || id == null) {
            return null;
        }
        ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION,
                ResourceLocation.parse(originDim == null ? "minecraft:overworld" : originDim));
        ServerLevel lv = server.getLevel(key);
        if (lv == null) {
            lv = server.overworld();
        }
        try {
            Entity e = lv.getEntity(id);
            return e instanceof LunarRocketEntity r ? r : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static void clearVoyageDock(VoidVoyageData.Voyage v) {
        if (v == null) {
            return;
        }
        v.dockLeaderId = null;
        v.dockFollowerId = null;
        v.dockPartnerVariant = 0;
        v.dockPartnerMask = 0;
        DOCK_CTRL_APPROVED.remove(v.rocketId);
        DOCK_CTRL_PENDING.remove(v.rocketId);
    }

    private static final double SOLAR_FULL_CHARGE_SEC = 21_600.0; // 展开后约 6 小时任务时间充满

    /** 程序电脑默认满电可工作的任务时间（秒）：登月火箭够往返月球；质子号够往返火星/金星。 */
    private static final int CHARGE_UNITS = 1000; // 电量显示细分单位（平滑百分比）

    public static double powerBudgetBase(String kind) {
        // 满电保证该型号一次完整星球往返并留足等待/绕轨/修正余量（程序电脑只有在执行任务时耗电）：
        //   登月火箭往返月球全程约 11 天（≈0.94M s）→ 预算 2.6M s（约 30 天），到地球再入仍剩约 60%；
        //   质子号往返火星约 1384 天（≈120M s）、往返金星约 900 天 → 预算 260M s（约 3009 天），
        //   且质子号带太阳能板（电量<50%自动展开充电），不会中途断电。
        return "proton".equalsIgnoreCase(kind) ? 260_000_000.0 : 2_600_000.0;
    }

    private static int entityChargeFromVoyage(VoidVoyageData.Voyage v, int entityCap) {
        if (v == null || v.charge < 0) {
            return -1;
        }
        double frac = v.chargeCap > 0 ? v.charge / (double) v.chargeCap : 0.0;
        return Math.max(0, Math.min(entityCap, (int) Math.round(frac * entityCap)));
    }

    private static int chargeCapFor(String kind, int outfitCode) {
        try {
            me.moltea.unbound.rocket.RocketTier tier = "proton".equalsIgnoreCase(kind)
                    ? me.moltea.unbound.rocket.RocketTier.INTERPLANETARY : me.moltea.unbound.rocket.RocketTier.LUNAR;
            int base = tier.cells();
            me.moltea.unbound.rocket.Outfit o = me.moltea.unbound.rocket.Outfit.decode(outfitCode);
            return Math.max(1, Math.max(base, o.cells(tier)));
        } catch (Throwable t) {
            return 2;
        }
    }

    private static boolean outfitHasBattery(int outfitCode) {
        try {
            return me.moltea.unbound.rocket.Outfit.decode(outfitCode)
                    .has(me.moltea.unbound.rocket.RocketModule.BATTERY_PACK);
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean outfitHasSolar(int outfitCode) {
        try {
            return me.moltea.unbound.rocket.Outfit.decode(outfitCode)
                    .has(me.moltea.unbound.rocket.RocketModule.SOLAR_ARRAY);
        } catch (Throwable t) {
            return false;
        }
    }

    /** 是否该收起太阳能板并保证满电：已进目标 SOI / 进入抵达段 / 接近目标行星 SOI / 终端下降返回。 */
    private static boolean shouldStowSolar(Runtime rt, VoidVoyageData.Voyage v) {
        LunarFlight f = rt.flight;
        if (f == null || !f.launched()) {
            return true;
        }
        if ((rt.stageMask & 0b11) != 0) {
            return true; // 一/二级未抛离：太阳能板不可展开
        }
        if (v != null && v.landingRequested) {
            return true;
        }
        if (f.inTargetFrame()) {
            return true;
        }
        RocketComputer c = rt.computer;
        if (c != null && c.armed) {
            if ((c.mode == RocketComputer.MODE_PLANET || c.mode == RocketComputer.MODE_RETURN) && c.phase >= 4) {
                return true;
            }
            if (c.mode == RocketComputer.MODE_PLANET && c.phase == 3) {
                CelestialBodies.Body tb = CelestialBodies.byPlanetId(c.targetId);
                if (tb != null) {
                    double[] rel = SolarEphemeris.relPos(tb, f.centerBody(), f.missionTime());
                    double dx = f.px() - rel[0], dy = f.py() - rel[1], dz = f.pz() - rel[2];
                    double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
                    if (d <= SolarEphemeris.soiRadius(tb) * 2.2) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** 虚空内每 tick 电量消耗 + 太阳能自动展开/充电/收起（仅程序电脑执行时消耗/自动控制）。 */
    private static void updateVoidPower(Runtime rt, VoidVoyageData.Voyage v, double dtMission, ServerPlayer pilot) {
        boolean comp = rt.hasComputer && rt.computer != null && rt.computer.armed;
        double budget = Math.max(1.0, rt.powerBudgetSec);
        if (comp && dtMission > 0.0) {
            if (rt.chargeFrac <= 0.0) {
                stopForNoPower(rt, v, pilot);
                comp = false;
            } else {
                rt.chargeFrac -= dtMission / budget;
                if (rt.chargeFrac <= 0.0) {
                    rt.chargeFrac = 0.0;
                    stopForNoPower(rt, v, pilot);
                    comp = false;
                }
            }
        }
        // 2026-12-23 用户定稿：二级（或一级）尚未分离时太阳能板不可展开（程序与玩家手操一致）
        boolean boostersAttached = (rt.stageMask & 0b11) != 0;
        boolean stow = boostersAttached || shouldStowSolar(rt, v);
        if (boostersAttached) {
            rt.solarOpen = false;
        }
        if (rt.hasSolar && comp) {
            if (stow) {
                // 抵达星球前/进入大气前：保证满电并收起太阳能板
                if (rt.chargeFrac < 1.0) {
                    rt.chargeFrac = 1.0;
                }
                rt.solarOpen = false;
            } else if (rt.solarOpen) {
                double before = rt.chargeFrac;
                rt.chargeFrac = Math.min(1.0, rt.chargeFrac + Math.max(0.0, dtMission) / SOLAR_FULL_CHARGE_SEC);
                if (rt.chargeFrac >= 0.999) {
                    rt.chargeFrac = 1.0;
                    rt.solarOpen = false;
                } else if (before < 0.5 && pilot != null) {
                    voidMsg(pilot, String.format(java.util.Locale.ROOT,
                            "太阳能板展开充电：电量 %.0f%% → 充满自动收起", rt.chargeFrac * 100.0));
                }
            } else if (rt.chargeFrac < 0.5 && !boostersAttached) {
                rt.solarOpen = true;
                if (pilot != null) {
                    voidMsg(pilot, String.format(java.util.Locale.ROOT,
                            "电量低于 50%%（当前 %.0f%%）：太阳能板自动展开充电", rt.chargeFrac * 100.0));
                }
            }
        } else {
            rt.solarOpen = false;
        }
        rt.chargeCap = Math.max(1, rt.chargeCap);
        rt.chargeFrac = Math.max(0.0, Math.min(1.0, rt.chargeFrac));
        if (v != null) {
            v.chargeCap = rt.chargeCap;
            v.charge = (int) Math.round(rt.chargeFrac * rt.chargeCap);
            v.solarOpen = rt.solarOpen;
        }
    }

    private static void stopForNoPower(Runtime rt, VoidVoyageData.Voyage v, ServerPlayer pilot) {
        if (rt.computer != null && rt.computer.armed) {
            rt.computer.stop("电量不足，程序中断：请给火箭充电或加装电池模块/太阳能板");
        }
        rt.flight.setExternalGuidance(false);
        rt.flight.clearNode();
        rt.autopilot = false;
        rt.throttle = 0;
        rt.pendingPitch = 0;
        rt.pendingYaw = 0;
        rt.solarOpen = false;
        if (pilot != null) {
            voidMsg(pilot, "电量不足，程序中断！已退回玩家手动操作（发射前请给火箭充电，或加装电池模块/太阳能板）");
        }
        NewHorizonCore.LOG.info("[Void] 火箭 {} 电脑电量耗尽：程序中断",
                v != null ? v.rocketId : null);
    }

    private static int outfitChargeCap(int outfitCode) {
        try {
            me.moltea.unbound.rocket.Outfit o = me.moltea.unbound.rocket.Outfit.decode(outfitCode);
            return Math.max(1, o.cells(me.moltea.unbound.rocket.RocketTier.INTERPLANETARY));
        } catch (Throwable t) {
            return 2;
        }
    }

    private static void voidMsg(ServerPlayer p, String text) {
        if (p != null) {
            p.sendSystemMessage(Component.literal(text));
        }
    }

    private static Runtime ensureRuntime(VoidVoyageData.Voyage v, ServerPlayer pilot) {
        Runtime rt = RUNTIMES.get(v.rocketId);
        if (rt != null) {
            if (rt.entityId < 0) {
                rt.entityId = entityIdForVoyage(pilot.getServer(), v.rocketId);
            }
            return rt;
        }
        LunarFlight fl = LunarFlight.fromState(v.state, v.spec());
        if (v.nodeActive && v.nodeTime > v.state.missionTime() + 0.2) {
            fl.setNode(v.nodeTime, v.nodeDvP, v.nodeDvN, v.nodeDvR);
        }
        fl.setAtmosphere(PlanetAtmosphere.byDimensionId(v.originDim));
        fl.setFuelType(v.fuelType);
        fl.setDvFuelScale(v.dvScale);
        fl.setCapsuleOnly(v.capsuleOnly);
        fl.setPayloadOnly(v.payloadOnly);
        rt = new Runtime(v.rocketId, pilot.getUUID(), fl, entityIdForVoyage(pilot.getServer(), v.rocketId),
                v.stageMask, v.throttle, v.autopilot, v.tank);
        rt.kind = v.kind == null ? "lunar" : v.kind;
        rt.capsuleOnly = v.capsuleOnly;
        rt.payloadOnly = v.payloadOnly && !v.capsuleOnly;
        int storedCap = v.chargeCap > 0 ? v.chargeCap : chargeCapFor(rt.kind, v.outfitCode);
        rt.chargeCap = CHARGE_UNITS;
        rt.hasBattery = outfitHasBattery(v.outfitCode);
        rt.hasSolar = "proton".equalsIgnoreCase(rt.kind);
        rt.powerBudgetSec = powerBudgetBase(rt.kind) * (rt.hasBattery ? 1.30 : 1.0);
        rt.chargeFrac = v.charge >= 0 ? Math.max(0.0, Math.min(1.0, v.charge / (double) Math.max(1, storedCap))) : 0.0;
        v.chargeCap = CHARGE_UNITS;
        v.charge = (int) Math.round(rt.chargeFrac * CHARGE_UNITS);
        rt.solarOpen = v.solarOpen && rt.hasSolar;
        rt.computerTier = outfitComputerTier(v.outfitCode, v.kind);
        rt.hasComputer = rt.computerTier >= 0;
        rt.computer.tier = Math.max(0, rt.computerTier);
        if (v.computerNbt != null) {
            // 读档/重进后恢复完整程序运行态（armed/phase/目标/修正锁定）→ 自动程序继续，不丢成手动
            rt.computer.loadNbt(v.computerNbt);
            rt.computer.tier = Math.max(0, rt.computerTier);
            if (rt.computer.phase > 0 && rt.kind != null) {
                rt.computer.rocketKindId = rt.kind;
                rt.computer.rocketVariant = v.variant;
            }
        }
        rt.computer.rocketKindId = rt.kind;
        rt.computer.rocketVariant = v.variant;
        rt.flight.setLandingGear(outfitHasLandingGear(v.outfitCode));
        RUNTIMES.put(v.rocketId, rt);
        return rt;
    }

    /** 虚空内按 G：尝试与附近另一枚质子号航程对接；已对接则解除。 */
    private static void dockOrUndockVoid(ServerPlayer player, Runtime rt) {
        MinecraftServer server = player.getServer();
        VoidVoyageData data = VoidVoyageData.get(server);
        VoidVoyageData.Voyage v = data.get(rt.rocketId);
        if (v == null) {
            return;
        }
        if (v.dockLeaderId != null || v.dockFollowerId != null) {
            UUID leaderId = v.dockFollowerId != null ? v.rocketId : v.dockLeaderId;
            UUID followerId = v.dockFollowerId != null ? v.dockFollowerId : v.rocketId;
            undockVoid(server, leaderId, followerId, "驾驶员解除对接");
            return;
        }
        if (!"proton".equalsIgnoreCase(v.kind)) {
            voidMsg(player, "登月火箭没有对接口，不能对接（只有质子号火星/金星载荷有对接口）");
            return;
        }
        if (!rt.flight.launched()) {
            voidMsg(player, "火箭尚未升空，不能对接");
            return;
        }
        VoidVoyageData.Voyage bestOkV = null;
        Runtime bestOkR = null;
        Docking.Check bestOkC = null;
        Docking.Check bestFailC = null;
        VoidVoyageData.Voyage bestFailV = null;
        for (VoidVoyageData.Voyage ov : data.all()) {
            if (ov == v || ov.state == null || ov.dockLeaderId != null || ov.dockFollowerId != null) {
                continue;
            }
            if (v.originDim != null && ov.originDim != null && !v.originDim.equals(ov.originDim)) {
                continue; // 来自不同主世界维度的航程不能对接（着陆后会回到不同维度）
            }
            if (!"proton".equalsIgnoreCase(ov.kind)) {
                Docking.Check c = Docking.check(rt.flight.captureState(), RocketKind.PROTON, rt.stageMask,
                        ov.state, RocketKind.LUNAR, ov.stageMask);
                if (bestFailC == null || c.distanceM() < bestFailC.distanceM()) {
                    bestFailC = c;
                    bestFailV = ov;
                }
                continue;
            }
            ServerPlayer op = server.getPlayerList().getPlayer(ov.pilot);
            if (op == null || !VoidDimension.isVoid(op.level())) {
                continue;
            }
            Runtime ort = RUNTIMES.get(ov.rocketId);
            if (ort == null) {
                ort = ensureRuntime(ov, op);
            }
            Docking.Check c = Docking.check(rt.flight.captureState(), RocketKind.PROTON, rt.stageMask,
                    ort.flight.captureState(), RocketKind.PROTON, ov.stageMask);
            if (c.ok()) {
                if (bestOkC == null || c.distanceM() < bestOkC.distanceM()) {
                    bestOkC = c;
                    bestOkV = ov;
                    bestOkR = ort;
                }
            } else if (bestFailC == null || c.distanceM() < bestFailC.distanceM()) {
                bestFailC = c;
                bestFailV = ov;
            }
        }
        if (bestOkV == null || bestOkR == null) {
            if (bestFailC != null && bestFailV != null) {
                voidMsg(player, "无法对接（" + bestFailV.spec().zhName + "）：" + bestFailC.reason());
            } else {
                voidMsg(player, "附近没有可对接的质子号飞行器（需距离≤80m、相对速度≤3m/s、速度平行、姿态对齐）");
            }
            return;
        }
        // 对接：本机为 leader，目标为 follower
        DOCK_CTRL_APPROVED.remove(v.rocketId);
        DOCK_CTRL_PENDING.remove(v.rocketId);
        v.dockFollowerId = bestOkV.rocketId;
        v.dockPartnerVariant = bestOkV.variant;
        v.dockPartnerMask = bestOkV.stageMask;
        bestOkV.dockLeaderId = v.rocketId;
        bestOkV.dockPartnerVariant = v.variant;
        bestOkV.dockPartnerMask = rt.stageMask;
        bestOkR.throttle = 0;
        bestOkR.autopilot = false;
        bestOkR.pendingPitch = 0;
        bestOkR.pendingYaw = 0;
        bestOkR.computer.armed = false;
        bestOkR.computer.phase = 0;
        bestOkR.computer.armed = false;
        bestOkR.computer.phase = 0;
        bestOkR.flight.syncKinematicsFrom(rt.flight);
        rt.flight.setDockConfig(true, bestOkR.flight.totalMassKg(bestOkV.stageMask));
        v.state = rt.flight.captureState();
        bestOkV.state = bestOkR.flight.captureState();
        data.touch();
        String msg = "对接成功（质子号 · 平行伴飞锁定）：" + (bestOkC == null ? "" : bestOkC.reason())
                + " ｜ [G] 解除对接 · [T] 交换燃料/电量；被对接方失去手动操控，由主导方驾驶组合体";
        voidMsg(player, msg);
        ServerPlayer op = server.getPlayerList().getPlayer(bestOkV.pilot);
        voidMsg(op, msg);
        NewHorizonCore.LOG.info("[Void] 对接成功：leader {} + follower {}，{}",
                v.rocketId, bestOkV.rocketId, bestOkC == null ? "" : bestOkC.reason());
    }

    /** 解除虚空内对接（任一方均可）；两机各自恢复独立航程。 */
    public static void undockVoid(MinecraftServer server, UUID leaderId, UUID followerId, String reason) {
        VoidVoyageData data = VoidVoyageData.get(server);
        VoidVoyageData.Voyage lv = data.get(leaderId);
        VoidVoyageData.Voyage fv = data.get(followerId);
        Runtime lrt = RUNTIMES.get(leaderId);
        Runtime frt = RUNTIMES.get(followerId);
        clearVoyageDock(lv);
        clearVoyageDock(fv);
        if (lrt != null) {
            lrt.flight.setDockConfig(false, 0.0);
            if (lv != null) {
                lv.state = lrt.flight.captureState();
            }
        }
        if (frt != null) {
            frt.flight.setDockConfig(false, 0.0);
            frt.flight.nudgePosition(20.0, 0.0, 0.0);
            if (fv != null) {
                fv.state = frt.flight.captureState();
            }
        }
        if (lv != null) {
            voidMsg(server.getPlayerList().getPlayer(lv.pilot), "已解除对接（" + reason + "）");
        }
        if (fv != null) {
            voidMsg(server.getPlayerList().getPlayer(fv.pilot), "已解除对接（" + reason + "）");
        }
        data.touch();
        NewHorizonCore.LOG.info("[Void] 解除对接：leader {} / follower {}：{}", leaderId, followerId, reason);
    }

    /** 虚空内按 T：对接状态下交换/平衡燃料与电量。 */
    private static void transferVoid(ServerPlayer player, Runtime rt) {
        MinecraftServer server = player.getServer();
        VoidVoyageData data = VoidVoyageData.get(server);
        VoidVoyageData.Voyage v = data.get(rt.rocketId);
        if (v == null) {
            return;
        }
        if (v.dockLeaderId == null && v.dockFollowerId == null) {
            voidMsg(player, "尚未对接：无法交换燃料/电量（需先平稳定位对接）");
            return;
        }
        VoidVoyageData.Voyage lv = v.dockFollowerId != null ? v : data.get(v.dockLeaderId);
        VoidVoyageData.Voyage fv = v.dockFollowerId != null ? data.get(v.dockFollowerId) : v;
        if (lv == null || fv == null) {
            voidMsg(player, "对接对象已不存在，已解除对接");
            clearVoyageDock(v);
            return;
        }
        Runtime lrt = RUNTIMES.get(lv.rocketId);
        Runtime frt = RUNTIMES.get(fv.rocketId);
        if (lrt == null || frt == null) {
            return;
        }
        double[] fuel = lrt.flight.fuelType() == frt.flight.fuelType()
                ? Docking.balanceFuel(lrt.flight, lv.stageMask, frt.flight, fv.stageMask) : null;
        if (fuel != null) {
            lrt.flight.setDvFuelScale(1.0);
            frt.flight.setDvFuelScale(1.0);
            lv.dvScale = 1.0;
            fv.dvScale = 1.0;
        }
        if (fuel != null) {
            lrt.flight.setDvFuelScale(1.0);
            frt.flight.setDvFuelScale(1.0);
            lv.dvScale = 1.0;
            fv.dvScale = 1.0;
        }
        int capL = outfitChargeCap(lv.outfitCode);
        int capF = outfitChargeCap(fv.outfitCode);
        int curL = Math.max(0, lv.charge);
        int curF = Math.max(0, fv.charge);
        int total = curL + curF;
        int newL = Math.min(capL, (int) Math.round(total * (double) capL / Math.max(1, capL + capF)));
        int newF = Math.max(0, Math.min(capF, total - newL));
        if (newL + newF < total) {
            newL = Math.min(capL, total - newF);
        }
        lv.charge = newL;
        fv.charge = newF;
        lrt.flight.setDockConfig(true, frt.flight.totalMassKg(fv.stageMask));
        lv.state = lrt.flight.captureState();
        fv.state = frt.flight.captureState();
        data.touch();
        String fuelMsg = fuel == null
                ? "推进剂：无可转移量"
                : String.format(java.util.Locale.ROOT, "推进剂已平衡：%.1f t ↔ %.1f t（合计守恒）",
                fuel[2] / 1000.0, fuel[3] / 1000.0);
        String chgMsg = String.format(java.util.Locale.ROOT, "电量已平衡：%d/%d ↔ %d/%d", newL, capL, newF, capF);
        String full = "对接交换完成 — " + fuelMsg + "；" + chgMsg;
        voidMsg(server.getPlayerList().getPlayer(lv.pilot), full);
        voidMsg(server.getPlayerList().getPlayer(fv.pilot), full);
        NewHorizonCore.LOG.info("[Void] 对接交换燃料/电量：{} ↔ {}：{}", lv.rocketId, fv.rocketId, full);
    }

    /** 虚空内热盾烧穿 / 高速碰撞爆炸：整组（含对接搭档）销毁、杀死驾驶员与乘客、清理航程。 */
    private static void destroyVoidStack(MinecraftServer server, VoidVoyageData.Voyage v, String desc) {
        VoidVoyageData data = VoidVoyageData.get(server);
        List<VoidVoyageData.Voyage> dead = new ArrayList<>();
        if (v == null) {
            return;
        }
        dead.add(v);
        if (v.dockFollowerId != null) {
            VoidVoyageData.Voyage fv = data.get(v.dockFollowerId);
            if (fv != null && fv != v) {
                dead.add(fv);
            }
        }
        if (v.dockLeaderId != null) {
            VoidVoyageData.Voyage lv = data.get(v.dockLeaderId);
            if (lv != null && lv != v) {
                dead.add(lv);
            }
        }
        for (VoidVoyageData.Voyage dv : dead) {
            if (data.get(dv.rocketId) == null) {
                continue;
            }
            ServerPlayer p = server.getPlayerList().getPlayer(dv.pilot);
            LunarRocketEntity orig = findOriginEntity(server, dv.originDim, dv.rocketId);
            clearVoyageDock(dv);
            data.remove(dv.rocketId);
            RUNTIMES.remove(dv.rocketId);
            PENDING.remove(dv.pilot);
            if (orig != null && !orig.isRemoved()) {
                orig.destroyByCollision(desc); // 爆炸 + 杀死冻结实体上的其他乘客
            }
            if (p != null) {
                cleanupEva(p);
                PacketDistributor.sendToPlayer(p, VoidVoyagePayload.clear(-1));
                voidMsg(p, "飞行器" + desc + "，已爆炸解体");
                // 先把仍在虚空的驾驶员送回原维度再击杀，避免死在虚空观察位导致重生/遣返错乱
                if (VoidDimension.isVoid(p.level())) {
                    ResourceKey<Level> ok = ResourceKey.create(Registries.DIMENSION,
                            ResourceLocation.parse(dv.originDim == null ? "minecraft:overworld" : dv.originDim));
                    ServerLevel olv = server.getLevel(ok);
                    if (olv == null) {
                        olv = server.overworld();
                    }
                    p.teleportTo(olv, dv.originX, dv.originY + 1.0, dv.originZ,
                            java.util.Set.of(), p.getYRot(), p.getXRot());
                    p.setDeltaMovement(Vec3.ZERO);
                    p.setNoGravity(false);
                }
                if (!p.isDeadOrDying()) {
                    LunarRocketEntity.killPlayerForce(p, p.damageSources().explosion(p, p));
                }
            }
        }
        data.touch();
    }

    /** EVA 太空行走维护：零重力飞行能力、火箭真实碰撞体积推出、失效清理。 */
    private static void maintainEva(MinecraftServer server, VoidVoyageData data) {
        if (EVA.isEmpty()) {
            return;
        }
        for (UUID id : new ArrayList<>(EVA)) {
            ServerPlayer ep = server.getPlayerList().getPlayer(id);
            if (ep == null) {
                EVA.remove(id);
                continue;
            }
            if (!VoidDimension.isVoid(ep.level())) {
                cleanupEva(ep);
                continue;
            }
            VoidVoyageData.Voyage ev = data.byPilot(id);
            if (ev == null || ev.state == null) {
                cleanupEva(ep);
                continue;
            }
            if (!ep.getAbilities().mayfly || !ep.getAbilities().flying) {
                ep.getAbilities().mayfly = true;
                ep.getAbilities().flying = true;
                ep.getAbilities().setFlyingSpeed(0.035F);
                ep.onUpdateAbilities();
            }
            ep.setNoGravity(true);
            double[] fix = VoidEvaGeometry.pushOut(ep.getX(), ep.getY(), ep.getZ(), ev.state,
                    ev.rocketKind(), ev.stageMask);
            if (fix != null) {
                ep.teleportTo(ep.serverLevel(), fix[0], fix[1], fix[2],
                        java.util.Set.of(), ep.getYRot(), ep.getXRot());
                ep.setDeltaMovement(Vec3.ZERO);
            }
            tickEvaHazards(ep);
        }
    }

    /**
     * 2026-12-25 用户定稿：虚空维度太空 EVA 三项生存判定 ——
     * <ul>
     *   <li><b>氧气</b>：UNBOUND 宇航服本体（整套穿戴 + 胸甲氧气储量 > 0）；舱外每 2 秒消耗 1 点氧气；</li>
     *   <li><b>寒冷</b>：宇航服胸甲装有 加热模块（heater，防寒模块）或 温控模块（thermal，兼防寒）；</li>
     *   <li><b>辐射</b>：宇航服胸甲装有 温控模块（thermal，控温模块）或 辐射屏蔽器（screen）。</li>
     * </ul>
     * 缺任一防护时每 2 秒扣 1 点血并循环提示（创造/旁观不受伤）。
     */
    private static void tickEvaHazards(ServerPlayer ep) {
        if (ep == null || ep.isCreative() || ep.isSpectator()) {
            return;
        }
        boolean worn = me.moltea.unbound.api.life.Spacesuit.worn(ep);
        int oxygen = worn ? me.moltea.unbound.api.life.Spacesuit.oxygen(ep) : 0;
        if (worn && oxygen > 0 && ep.tickCount % 40 == 0) {
            me.moltea.unbound.api.life.Spacesuit.setOxygen(ep, oxygen - 1);
        }
        boolean o2ok = worn && oxygen > 0;
        boolean coldOk = worn && (me.moltea.unbound.api.life.Spacesuit.hasModule(ep, "heater")
                || me.moltea.unbound.api.life.Spacesuit.hasModule(ep, "thermal"));
        boolean radOk = worn && (me.moltea.unbound.api.life.Spacesuit.hasModule(ep, "thermal")
                || me.moltea.unbound.api.life.Spacesuit.hasModule(ep, "screen"));
        if (o2ok && coldOk && radOk) {
            return;
        }
        if (ep.tickCount % 40 == 0) {
            if (!o2ok) {
                ep.hurt(ep.damageSources().starve(), 1.0F);
            }
            if (!coldOk) {
                ep.hurt(ep.damageSources().freeze(), 1.0F);
            }
            if (!radOk) {
                ep.hurt(ep.damageSources().magic(), 1.0F);
            }
        }
        if (ep.isAlive() && ep.tickCount % 100 == 0) {
            StringBuilder sb = new StringBuilder("⚠ 太空 EVA 危险：");
            boolean first = true;
            if (!o2ok) {
                sb.append(first ? "" : " / ").append("缺氧（需完整宇航服且氧气>0）");
                first = false;
            }
            if (!coldOk) {
                sb.append(first ? "" : " / ").append("失温（胸甲需加热模块）");
                first = false;
            }
            if (!radOk) {
                sb.append(first ? "" : " / ").append("辐射超标（胸甲需温控模块）");
            }
            voidMsg(ep, sb.toString());
        }
    }

    /** 每 tick 检查虚空内所有在飞航程（含对接组合体代表）的高速碰撞。 */
    private static void checkVoidCollisions(MinecraftServer server, VoidVoyageData data) {
        List<VoidVoyageData.Voyage> active = new ArrayList<>();
        for (VoidVoyageData.Voyage v : data.all()) {
            if (v == null || v.state == null || v.dockLeaderId != null) {
                continue;
            }
            ServerPlayer p = server.getPlayerList().getPlayer(v.pilot);
            if (p == null || !VoidDimension.isVoid(p.level()) || RUNTIMES.get(v.rocketId) == null) {
                continue;
            }
            active.add(v);
        }
        if (active.size() < 2) {
            return;
        }
        Set<UUID> dead = new HashSet<>();
        for (int i = 0; i < active.size(); i++) {
            VoidVoyageData.Voyage va = active.get(i);
            if (dead.contains(va.rocketId)) {
                continue;
            }
            for (int j = i + 1; j < active.size(); j++) {
                VoidVoyageData.Voyage vb = active.get(j);
                if (dead.contains(vb.rocketId)) {
                    continue;
                }
                if (va.rocketId.equals(vb.rocketId)) {
                    continue;
                }
                RocketKind ka = "proton".equalsIgnoreCase(va.kind) ? RocketKind.PROTON : RocketKind.LUNAR;
                RocketKind kb = "proton".equalsIgnoreCase(vb.kind) ? RocketKind.PROTON : RocketKind.LUNAR;
                if (!Docking.isHighSpeedCollision(va.state, ka, vb.state, kb)) {
                    continue;
                }
                double rel = Docking.relativeSpeed(va.state, vb.state);
                double dist = Docking.distance(va.state, vb.state);
                dead.add(va.rocketId);
                dead.add(vb.rocketId);
                if (va.dockFollowerId != null) {
                    dead.add(va.dockFollowerId);
                }
                if (vb.dockFollowerId != null) {
                    dead.add(vb.dockFollowerId);
                }
                String desc = "高速相撞爆炸（间距 " + String.format("%.1f", dist) + " m，相对速度 "
                        + String.format("%.1f", rel) + " m/s）";
                NewHorizonCore.LOG.info("[Void] {}：{} × {}", desc, va.rocketId, vb.rocketId);
                destroyVoidStack(server, va, desc);
                if (data.get(vb.rocketId) != null) {
                    destroyVoidStack(server, vb, desc);
                }
                break;
            }
        }
    }

    private static void jettisonNext(ServerPlayer player, Runtime rt) {
        jettisonNext(player, rt, 0);
    }

    /** 抛离指定分级位（电脑自适应抛级带明确位；0 = 手动/按抛离顺序取第一个在位可抛级）。 */
    private static void jettisonNext(ServerPlayer player, Runtime rt, int bit) {
        VoidVoyageData.Voyage v = VoidVoyageData.get(player.getServer()).get(rt.rocketId);
        if (v == null) {
            return;
        }
        // 2026-12-24：质子号只剩三级时手动「抛弃」= 分离三级推进级、仅荷载段（着陆器）继续飞行
        if (v.rocketKind() == RocketKind.PROTON && !rt.payloadOnly
                && (rt.stageMask & 3) == 0 && (rt.stageMask & 4) != 0) {
            rt.payloadOnly = true;
            v.payloadOnly = true;
            if (rt.flight != null) {
                rt.flight.setPayloadOnly(true);
            }
            voidMsg(player, "已抛弃三级推进级：仅荷载段（着陆器）继续飞行（着陆/上升/返回由荷载段完成）");
            NewHorizonCore.LOG.info("[Void] {} 抛弃三级推进级 → 仅荷载段（着陆器）", player.getScoreboardName());
            sync(player);
            return;
        }
        RocketKind.StageDef target = null;
        if (bit != 0) {
            for (RocketKind.StageDef d : v.rocketKind().stages()) {
                if (d.bit() == bit && (rt.stageMask & d.bit()) != 0 && d.jettisonable()) {
                    target = d;
                    break;
                }
            }
        }
        if (target == null) {
            for (RocketKind.StageDef spec : v.rocketKind().jettisonOrder()) {
                if ((rt.stageMask & spec.bit()) != 0) {
                    target = spec;
                    break;
                }
            }
        }
        if (target == null) {
            return;
        }
        int newMask = rt.stageMask & ~target.bit();
        // 2026-12-23 用户定稿：质子号整流罩在一级分离时一并抛离（不再单独作为一步）
        RocketKind.StageDef fairingStage = v.rocketKind() == RocketKind.PROTON ? v.rocketKind().fairing() : null;
        if (fairingStage != null && "stage1".equals(target.id()) && (rt.stageMask & fairingStage.bit()) != 0) {
            newMask &= ~fairingStage.bit();
            NewHorizonCore.LOG.info("[Void] {} 一级分离，整流罩随同一并抛离", player.getScoreboardName());
        }
        rt.stageMask = newMask;
        if (target.engineIndex() >= 0) {
            rt.flight.jettison(target.engineIndex());
        }
        rt.flight.dropAbsentStages(newMask);
        NewHorizonCore.LOG.info("[Void] {} 抛离 {}", player.getScoreboardName(), target.id());
    }

    public static void setNode(ServerPlayer player, boolean active, double nodeTime, double dvP, double dvN, double dvR) {
        if (!validVoidPilot(player)) {
            return;
        }
        Runtime rt = runtimeOfPilot(player);
        if (rt == null) {
            return;
        }
        if (!active) {
            rt.flight.clearNode();
            NewHorizonCore.LOG.info("[Void] {} 清除机动节点（虚空记录）", player.getScoreboardName());
        } else {
            if (nodeTime < rt.flight.missionTime() + 0.2) {
                return;
            }
            rt.flight.setNode(nodeTime, dvP, dvN, dvR);
            NewHorizonCore.LOG.info("[Void] {} 设置机动节点 T+{}s Δv(P/N/R)={}/{}/{} m/s（虚空记录）",
                    player.getScoreboardName(), String.format("%.1f", nodeTime),
                    String.format("%.1f", dvP), String.format("%.1f", dvN), String.format("%.1f", dvR));
        }
        sync(player);
    }

    public static void sync(ServerPlayer pilot) {
        if (pilot == null) {
            return;
        }
        VoidVoyageData.Voyage v = VoidVoyageData.get(pilot.getServer()).byPilot(pilot.getUUID());
        if (v == null) {
            return;
        }
        Runtime rt = RUNTIMES.get(v.rocketId);
        boolean burning = rt != null && rt.flight.isEngineBurning();
        double nodeRem = rt != null ? rt.flight.nodeRemaining() : 0.0;
        double heat = rt != null ? rt.heatK : AMBIENT_K;
        PacketDistributor.sendToPlayer(pilot, VoidVoyagePayload.of(rt != null ? rt.entityId : -1, v, burning, nodeRem, heat,
                rt != null ? rt.effectiveWarp : 1, rt != null && rt.autoWarping));
    }

    // ── 虚空时间加速：开关条件 / 自动加速 / 解析窗口跳跃 ───────────────────────

    /** 程序当前是否允许加速（关键操作段——节点已装订后的倒计时/姿态准备/点火、离轨制动、再入与动力着陆——一律实时）。 */
    private static boolean warpControlAllows(Runtime rt) {
        RocketComputer c = rt.computer;
        if (!rt.hasComputer || c == null || c.armed == false) {
            return true;
        }
        if (c.mode == RocketComputer.MODE_PLANET) {
            if (c.phase == 2 && c.nodeSentT >= 0.0) {
                return false; // 节点倒计时/点火一律实时
            }
            if (c.phase == 2 && c.subPhase == 1) {
                return false; // 行星际注入点火起始段实时（姿态对准/有限点火不能加速）
            }
            if (c.phase == 3 && c.corrPending) {
                return false; // 中途修正点火/姿态对准实时
            }
            if (c.phase == 2 && c.subPhase == 1) {
                return false; // 行星际注入点火起始段实时（姿态对准/有限点火不能加速）
            }
            if (c.phase == 3 && c.corrPending) {
                return false; // 中途修正点火/姿态对准实时
            }
            if (c.phase >= 4) {
                // 抵达段：只有无动力滑行可加速（SOI 双曲接近 / 捕获椭圆滑行 / 离轨下降滑行）；
                // 捕获点火、圆化、环轨择机、离轨制动、动力下降一律实时
                if (c.phase == 4) {
                    return true;
                }
                if (c.phase == 6 && c.subPhase == 0) {
                    return true;
                }
                if (c.phase == 8 && c.subPhase == 0) {
                    return true;
                }
                return false;
            }
        }
        if (c.mode == RocketComputer.MODE_RETURN) {
            // 返航：上升动力段/注入点火/中途修正/再入走廊修正一律实时；等待注入窗口与滑行段可自动平滑推进
            if (c.phase == 0 || c.phase == 1) {
                return false;
            }
            if (c.phase == 2) {
                return c.subPhase == 0 && c.retBurnAt > 0.0;
            }
            if (c.phase == 3) {
                return !c.corrPending;
            }
            if (c.phase == 4) {
                return false;
            }
            if (c.phase == 5) {
                return true;
            }
            return false;
        }
        if (c.mode == RocketComputer.MODE_COORD && c.phase >= 2) {
            return false;
        }
        if (c.mode == RocketComputer.MODE_DOCK) {
            return false; // 对接程序全程实时（交会/停靠/姿态对准都不能加速）
        }
        return true;
    }

    /**
     * 当前时刻是否允许任何时间加速（手动/自动统一）：点火中禁止；熄火后 5 秒冷却；
     * 关键程序段禁止。每次判定若发现正在点火，会把冷却截止时间推到「当前任务时间 + 5 s」。
     */
    private static boolean warpAllowedNow(Runtime rt) {
        double t = rt.flight.missionTime();
        if (!rt.flight.launched()) {
            return false; // 未起飞/已触地：不加速
        }
        if (rt.flight.isEngineBurning()) {
            rt.warpBlockUntil = Math.max(rt.warpBlockUntil, t + WARP_BURN_COOLDOWN_S);
            return false;
        }
        if (t < rt.warpBlockUntil) {
            return false;
        }
        if (rt.proximityLock) {
            return false; // 多人互锁：附近有人/对接目标，双方统一实时 ×1
        }
        if (rt.dockEntryGuard > 0) {
            return false; // 对接结构紧急抬轨拦截：强制实时
        }
        // 2026-12-24 用户反馈火星/金星程序在 108 km 轨道卡死：原逻辑在 110 km 以下一律强制 ×1，
        // 导致从 118×37 km 轨道滑到近心点 37 km 要等 50 分钟真实时间（且轨道看似不动）。
        // 现在：仅真正进入大气顶（70 km）以下且不是「程序 phase8 大气再入滑行」的关键段才强制实时；
        // 程序大气再入由 autoWarpTarget 按星球给受控倍率（可见燃烧又不会等几十分钟）。
        if (rt.flight.launched() && rt.flight.centerBody().hasAtmosphere()
                && rt.flight.altitude() < 70_000.0 && rt.flight.vr() < -1.0) {
            RocketComputer cw = rt.computer;
            boolean autoAtmoEntry = rt.hasComputer && cw != null && cw.armed
                    && cw.mode == RocketComputer.MODE_PLANET && cw.phase == 8 && cw.subPhase == 0;
            if (!autoAtmoEntry) {
                return false;
            }
        }
        // 2026-12-25：已按 Enter 确认的机动节点允许任何时间加速（自动/手动）前往；
        // fastForwardNode 与 tick 循环里的 toNode 门控会确保在节点点火窗口前收回实时，不会冲过节点。
        if (rt.flight.nodeActive()) {
            return true;
        }
        return warpControlAllows(rt);
    }

    /** 电脑执行任务时的自动加速目标倍率（1 = 不自动）：只在可安全加速的滑行/等待段生效。 */
    private static int autoWarpTarget(Runtime rt) {
        if (!rt.flight.launched() || rt.proximityLock) {
            return 1;
        }
        // 2026-12-25：已确认机动节点由 fastForwardNode 逐 tick 平滑推进（手动/电脑通用），这里不再叠加常规倍率
        if (rt.flight.nodeActive()) {
            return 1;
        }
        RocketComputer c = rt.computer;
        boolean compRunning = rt.hasComputer && c != null && c.armed;
        if (compRunning) {
            if (!warpControlAllows(rt)) {
                return 1;
            }
            if (smoothCoastActive(rt)) {
                // 平滑解析滑行段由 fastForwardCoast 每 tick 连续推进小步（不再 ×500 硬步进/一次大跳）；
                // 关闭常规 warp 循环，避免同 tick 叠加粗糙步进越过节点/窗口。
                return 1;
            }
            // 2026-12-24：火星/金星大气再入滑行（phase8 sub0）受控倍率：既能看到大气燃烧，又不会等几十分钟
            if (c.mode == RocketComputer.MODE_PLANET && c.phase == 8 && c.subPhase == 0) {
                CelestialBodies.Body eb = CelestialBodies.byPlanetId(c.targetId);
                if (eb != null && eb.hasAtmosphere() && rt.flight != null) {
                    if (eb == CelestialBodies.VENUS) {
                        // 金星浓密大气：高速进入段保持较低倍率看清燃烧，减速后的长程终端下落加速跳过
                        return rt.flight.speed() > 400.0 ? 12 : 120;
                    }
                    return 20; // 火星：约 20× 实时，完整看到捕获/再入/下降
                }
            }
            // 阶段无关：只要不在点火/冷却/关键程序段，滑行（AP 等远地点、等窗口、下降滑行等）都可自动加速
            return AUTO_WARP_COAST;
        }
        // 没有装电脑/电脑未执行时的内置 AP（C 键自动驾驶）：滑行段（如入轨后等远地点再圆化）同样自动加速
        if (rt.autopilot) {
            return AUTO_WARP_COAST;
        }
        return 1;
    }

    /**
     * 多人时间互锁（2026-12-22 用户定稿）：
     * <ul>
     *   <li>任意两架活跃虚空飞行器距离 ≤ {@link #MULTI_LOCK_RADIUS_M}（5000 km）→ 双方锁定 ×1；</li>
     *   <li>已对接/正在保持对接关系 → 双方锁定；</li>
     *   <li>任意一方电脑处于对接程序并选另一方为目标 → 双方锁定（目标方即使正在自动加速也停下等）；</li>
     *   <li>距离拉开且没有对接目标关系 → 自动解除，各自恢复原本的手动/自动加速档位。</li>
     * </ul>
     */
    private static void updateMultiplayerLocks(MinecraftServer server, VoidVoyageData data) {
        List<VoidVoyageData.Voyage> books = new ArrayList<>();
        for (VoidVoyageData.Voyage v : data.all()) {
            if (v == null || v.state == null) {
                continue;
            }
            ServerPlayer p = server.getPlayerList().getPlayer(v.pilot);
            if (p == null || !VoidDimension.isVoid(p.level())) {
                continue;
            }
            Runtime rt = RUNTIMES.get(v.rocketId);
            if (rt == null) {
                rt = ensureRuntime(v, p);
            }
            if (rt == null) {
                continue;
            }
            rt.proximityLock = false;
            rt.proximityReason = "";
            if (rt.computer != null) {
                rt.computer.dockPassive = false;
            }
            books.add(v);
        }
        for (int i = 0; i < books.size(); i++) {
            VoidVoyageData.Voyage a = books.get(i);
            Runtime ra = RUNTIMES.get(a.rocketId);
            if (ra == null) {
                continue;
            }
            for (int j = i + 1; j < books.size(); j++) {
                VoidVoyageData.Voyage b = books.get(j);
                if (a == b || a.rocketId.equals(b.rocketId)) {
                    continue;
                }
                Runtime rb = RUNTIMES.get(b.rocketId);
                if (rb == null) {
                    continue;
                }
                boolean lock = false;
                String why = "";
                // 已建立对接 / 互相挂接
                if (a.rocketId.equals(b.dockLeaderId) || a.rocketId.equals(b.dockFollowerId)
                        || b.rocketId.equals(a.dockLeaderId) || b.rocketId.equals(a.dockFollowerId)) {
                    lock = true;
                    why = "对接组合体";
                }
                // 任一方电脑把另一方选为对接目标（无论距离）
                if (!lock) {
                    RocketComputer ca = ra.computer;
                    RocketComputer cb = rb.computer;
                    boolean aTargetsB = ca != null && b.rocketId.equals(ca.dockTargetRocketId)
                            && ca.armed && ca.mode == RocketComputer.MODE_DOCK;
                    boolean bTargetsA = cb != null && a.rocketId.equals(cb.dockTargetRocketId)
                            && cb.armed && cb.mode == RocketComputer.MODE_DOCK;
                    if (aTargetsB || bTargetsA) {
                        lock = true;
                        why = "对接目标";
                    }
                    if (aTargetsB && bTargetsA && ca != null && cb != null) {
                        // 双向对接程序协同：rocketId 较小的一方主动交会，另一方被动滑行等待（避免两边同时追对方）
                        boolean aLead = a.rocketId.toString().compareTo(b.rocketId.toString()) < 0;
                        ca.dockPassive = !aLead;
                        cb.dockPassive = aLead;
                    }
                }
                // 距离 ≤ 5000 km（相对位置/速度都在地心惯性系下算）
                if (!lock) {
                    double dx = a.state.px() - b.state.px();
                    double dy = a.state.py() - b.state.py();
                    double dz = a.state.pz() - b.state.pz();
                    if (dx * dx + dy * dy + dz * dz <= MULTI_LOCK_RADIUS_M * MULTI_LOCK_RADIUS_M) {
                        lock = true;
                        why = "附近飞行器";
                    }
                }
                if (lock) {
                    ra.proximityLock = true;
                    rb.proximityLock = true;
                    if (ra.proximityReason.isEmpty()) {
                        ra.proximityReason = why;
                    }
                    if (rb.proximityReason.isEmpty()) {
                        rb.proximityReason = why;
                    }
                }
            }
        }
        for (VoidVoyageData.Voyage v : books) {
            Runtime rt = RUNTIMES.get(v.rocketId);
            ServerPlayer p = server.getPlayerList().getPlayer(v.pilot);
            if (rt == null || p == null) {
                continue;
            }
            if (rt.proximityLock && !rt.proximityNotified) {
                rt.proximityNotified = true;
                voidMsg(p, "多人时间互锁：附近有其它飞行器/对接目标（" + rt.proximityReason
                        + "），双方时间加速已强制 ×1（远离后自动解除）");
            } else if (!rt.proximityLock) {
                rt.proximityNotified = false;
            }
        }
    }

    /** 给定状态是否落在任意其它在线虚空飞行器的互锁半径内（解析快进落点校验用，防止一跳穿过别人）。 */
    private static boolean nearOtherFlight(MinecraftServer server, VoidVoyageData data,
                                           VoidVoyageData.Voyage self, LunarFlight.State st, double radiusM) {
        for (VoidVoyageData.Voyage o : data.all()) {
            if (o == null || o == self || o.rocketId.equals(self.rocketId) || o.state == null) {
                continue;
            }
            ServerPlayer op = server.getPlayerList().getPlayer(o.pilot);
            if (op == null || !VoidDimension.isVoid(op.level())) {
                continue;
            }
            double dx = st.px() - o.state.px();
            double dy = st.py() - o.state.py();
            double dz = st.pz() - o.state.pz();
            if (dx * dx + dy * dy + dz * dz <= radiusM * radiusM) {
                return true;
            }
        }
        return false;
    }

    /** 该程序阶段是否由「每 tick 连续解析小步」平滑推进（等待窗口 / 转移滑行 / 抵达滑行）。 */
    private static boolean smoothCoastActive(Runtime rt) {
        RocketComputer c = rt.computer;
        LunarFlight f = rt.flight;
        if (!rt.hasComputer || c == null || !c.armed || f == null) {
            return false;
        }
        if (c.mode == RocketComputer.MODE_RETURN) {
            // 返航等待返回注入窗口 / 返航转移滑行 / 地球再入滑行（动力上升、注入点火、中途修正、再入走廊修正实时）
            if (c.phase == 1 && f.centerBody() != CelestialBodies.EARTH && !f.isEngineBurning()
                    && f.altitude() > 20_000.0 && f.vr() > 0.0) {
                // 2026-12-27：必须真的已把远地点抬到停泊轨道附近（否则只是上升中因姿态对准暂时关油门，
                // 旧条件会把「刚 pitch-over 关火的亚轨道弹道」当滑行段，直接解析快进到 50 km 远地点，
                // 把动力上升段整段跳过 → 之后只能从 50 km 大气内水平硬加速、反复开关油门进不了轨。
                double parkAlt = f.centerBody() == CelestialBodies.MOON ? 100_000.0 : 150_000.0;
                LunarFlight.Orbit oo = f.orbit();
                return oo.bound && oo.apoAlt >= parkAlt - 8_000.0;
            }
            if (c.phase == 2) {
                return c.subPhase == 0 && c.retBurnAt > 0.0;
            }
            if (c.phase == 3) {
                return !c.corrPending;
            }
            if (c.phase == 5 && f.centerBody() == CelestialBodies.EARTH) {
                return true;
            }
            return false;
        }
        if (c.mode != RocketComputer.MODE_PLANET) {
            return false;
        }
        CelestialBodies.Body body = CelestialBodies.byPlanetId(c.targetId);
        if (body == null || body == CelestialBodies.EARTH) {
            return false;
        }
        if (c.phase == 2) {
            return c.subPhase == 0 && c.nodeSentT < 0.0;
        }
        if (c.phase == 3) {
            return true;
        }
        if (c.phase >= 4 && f.inTargetFrame()) {
            if (c.phase == 4) {
                return true;
            }
            if (c.phase == 6 && c.subPhase == 0) {
                return true;
            }
            if (c.phase == 8 && c.subPhase == 0
                    && (!body.hasAtmosphere() || (f != null && f.altitude() > 72_000.0))) {
                return true;
            }
        }
        return false;
    }

    /**
     * 2026-12-25：已确认机动节点的自动推进（每个 tick 一小段，连续沿真实轨道滑行）：
     * 不要求装电脑/程序运行；到达 nodeTime - nodeLeadSec 之前停手，交回实时节点点火闭环。
     */
    private static double fastForwardNode(Runtime rt) {
        LunarFlight f = rt.flight;
        if (f == null || !f.nodeActive() || !f.launched() || f.isEngineBurning() || rt.proximityLock
                || rt.docked || rt.dockEntryGuard > 0) {
            return 0.0;
        }
        if (f.missionTime() < rt.warpBlockUntil) {
            return 0.0;
        }
        if (f.altitude() < 70_000.0 && f.centerBody().hasAtmosphere() && f.vr() < -1.0) {
            return 0.0;
        }
        double lead = f.nodeLeadSec(rt.stageMask);
        double remain = f.nodeTime() - f.missionTime() - lead;
        if (!(remain > 0.25)) {
            return 0.0;
        }
        double cap = f.centerBody() == CelestialBodies.MOON ? 600.0 : 3600.0;
        double chunk = Math.min(remain, cap);
        if (chunk < 0.05) {
            return 0.0;
        }
        LunarFlight.State snap = f.captureState();
        double t0 = f.missionTime();
        if (!f.coastUniversal(chunk)) {
            f.applyState(snap);
            return 0.0;
        }
        if (f.missionTime() - t0 < chunk * 0.95 || f.altitude() < 0.0
                || f.missionTime() > f.nodeTime() - 0.15) {
            f.applyState(snap);
            return 0.0;
        }
        return chunk;
    }

    /**
     * 程序自动平滑加速滑行（2026-12-23 用户要求：时间加速必须连续平滑、不能点对点瞬移）：
     * 不再一次解析推进跨过几小时~几个月，而是每 tick 只推进一个有上限的小段（月球等待 30 min/tick、
     * 行星等待 6 h/tick、地月滑行 10 min/tick、行星际滑行 1 h/tick、抵近 15 min/tick、下降 2 min/tick），
     * 连续沿真实轨道飞行，客户端逐帧插值显示；到达关键事件前自动收小步长交给实时闭环点火。
     * @return 本 tick 推进的任务秒数；0 = 本轮不推进
     */
    /**
     * 2026-12-26：双向对接程序的双机同步解析快进。仅当双方都开着对接程序、互为目标、都在远程滑行段
     * （tracker 已稳定在规划转移椭圆上、无点火/调姿需求）且未进入终端进近时，给两架飞行器同时做
     * 同一段二体解析滑行（coastUniversal），保持两机相对几何完全一致；单次最多跳
     * {@link RocketComputer#DOCK_WARP_MAX_JUMP_S} 秒，接近到达时刻前自动停下留给实时闭环。
     */
    private static double tryDockPairCoastWarp(MinecraftServer server, VoidVoyageData data, Runtime rt, VoidVoyageData.Voyage v) {
        if (server == null || data == null || rt == null || rt.flight == null || rt.computer == null) {
            return 0.0;
        }
        RocketComputer c = rt.computer;
        if (!c.armed || c.mode != RocketComputer.MODE_DOCK || c.dockTargetRocketId == null) {
            return 0.0;
        }
        UUID tid = c.dockTargetRocketId;
        VoidVoyageData.Voyage tv = data.get(tid);
        if (tv == null || tv == v || tv.state == null) {
            return 0.0;
        }
        if (v.dockLeaderId != null || v.dockFollowerId != null || tv.dockLeaderId != null || tv.dockFollowerId != null) {
            return 0.0;
        }
        if (rt.escapeState != 0) {
            return 0.0;
        }
        Runtime trt = RUNTIMES.get(tid);
        if (trt == null) {
            ServerPlayer tp = server.getPlayerList().getPlayer(tv.pilot);
            if (tp != null) {
                trt = ensureRuntime(tv, tp);
            }
        }
        if (trt == null || trt.flight == null || trt.computer == null || trt.escapeState != 0) {
            return 0.0;
        }
        if (!trt.computer.armed || trt.computer.mode != RocketComputer.MODE_DOCK
                || !v.rocketId.equals(trt.computer.dockTargetRocketId)) {
            return 0.0; // 必须双方互相指定且都执行对接程序
        }
        if (rt.flight.centerBody() != trt.flight.centerBody()) {
            return 0.0;
        }
        if (rt.flight.isEngineBurning() || trt.flight.isEngineBurning()) {
            return 0.0;
        }
        double a = c.dockWarpAllowedSec(rt.flight);
        double b = trt.computer.dockWarpAllowedSec(trt.flight);
        double jump = Math.min(a, b);
        if (!(jump > 1.0)) {
            return 0.0;
        }
        LunarFlight f1 = rt.flight;
        LunarFlight f2 = trt.flight;
        LunarFlight.State s1 = f1.captureState();
        LunarFlight.State s2 = f2.captureState();
        boolean ok1 = f1.coastUniversal(jump);
        boolean ok2 = ok1 && f2.coastUniversal(jump);
        if (!ok1 || !ok2 || f1.altitude() < 30_000.0 || f2.altitude() < 30_000.0) {
            f1.applyState(s1);
            f2.applyState(s2);
            return 0.0;
        }
        long tick = server.getTickCount();
        rt.dockWarpTick = tick;
        trt.dockWarpTick = tick;
        v.state = f1.captureState();
        tv.state = f2.captureState();
        c.dockTargetState = f2.captureState();
        trt.computer.dockTargetState = f1.captureState();
        trt.autoWarping = true;
        trt.effectiveWarp = Math.max(trt.effectiveWarp,
                (int) Math.min(50_000_000.0, Math.max(1000.0, jump / 0.05)));
        return jump;
    }

    private static double fastForwardCoast(Runtime rt, MinecraftServer server, VoidVoyageData data,
                                           VoidVoyageData.Voyage self) {
        RocketComputer c = rt.computer;
        LunarFlight f = rt.flight;
        if (!rt.hasComputer || c == null || !c.armed || f == null || !f.launched() || f.isEngineBurning()
                || f.nodeActive() || f.missionTime() < rt.warpBlockUntil || rt.proximityLock) {
            return 0.0;
        }
        if (rt.docked || rt.dockEntryGuard > 0) {
            return 0.0; // 对接组合体：禁止解析快进越过大气层拦截高度（程序必须逐 tick 实时拦截）
        }
        if (!smoothCoastActive(rt)) {
            return 0.0;
        }
        if (c.mode == RocketComputer.MODE_RETURN) {
            return fastForwardReturn(server, data, self, c, f);
        }
        CelestialBodies.Body body = CelestialBodies.byPlanetId(c.targetId);
        if (body == null || body == CelestialBodies.EARTH) {
            return 0.0;
        }
        TrajectoryCalculator.TransferPlan tr = TrajectoryCalculator.transfer(CelestialBodies.EARTH, body,
                200_000.0, TrajectoryCalculator.defaultParkingAlt(body));

        // ── phase 2：停车轨道等待转移窗口（连续小步沿圆轨道滑行；窗口前 8 s 交给实时节点/点火）──
        if (c.phase == 2 && c.nodeSentT < 0.0) {
            LunarFlight.Orbit o0 = f.orbit();
            if (!o0.bound || o0.ecc > 0.03 || Math.abs(o0.apoAlt - o0.periAlt) > 50_000.0
                    || f.altitude() < 90_000.0) {
                return 0.0;
            }
            double remain;
            double cap;
            if (body == CelestialBodies.MOON) {
                remain = RocketComputer.secondsToPlanetWindow(f, body, tr) - 4.0;
                cap = 1_800.0; // 月球：30 min/次连续推进
            } else {
                CelestialBodies.Body nav = body;
                while (nav.parent() != null && nav.parent() != CelestialBodies.EARTH) {
                    nav = nav.parent();
                }
                TrajectoryCalculator.TransferPlan trNav = nav == body ? tr : TrajectoryCalculator.transfer(
                        CelestialBodies.EARTH, nav, 200_000.0, TrajectoryCalculator.defaultParkingAlt(nav));
                remain = RocketComputer.secondsToPlanetInjectionStart(f, self.spec(), self.stageMask, nav, trNav) - 4.0;
                cap = 21_600.0; // 行星际：6 h/次连续推进
            }
            if (!(remain > 0.5)) {
                return 0.0;
            }
            double jump = Math.min(remain, cap);
            LunarFlight.State snap = f.captureState();
            double t0 = f.missionTime();
            if (!f.coastUniversal(jump)) {
                f.applyState(snap);
                return 0.0;
            }
            LunarFlight.Orbit o1 = f.orbit();
            boolean ok = o1.bound && Math.abs(o1.apoAlt - o0.apoAlt) < 20_000.0
                    && Math.abs(o1.periAlt - o0.periAlt) < 20_000.0
                    && f.missionTime() - t0 > jump * 0.95;
            if (!ok || nearOtherFlight(server, data, self, f.captureState(), MULTI_LOCK_RADIUS_M)) {
                f.applyState(snap);
                return 0.0;
            }
            return jump;
        }

        // ── phase 3：真实 N 体转移滑行（每 tick 推进一小段，连续飞行；遇中途修正/进入 SOI 前停）──
        if (c.phase == 3) {
            if ((f.inTargetFrame() && f.centerBody() == body) || c.corrPending || c.injArrivalT <= 0.0) {
                return 0.0;
            }
            CelestialBodies.Body nav = body;
            while (nav.parent() != null && nav.parent() != CelestialBodies.EARTH) {
                nav = nav.parent();
            }
            double t = f.missionTime();
            double toCorr = c.nextCorrT > 0.0 ? Math.max(0.0, c.nextCorrT - t) : 3_600.0;
            double toArr = Math.max(0.0, c.injArrivalT - t);
            double remain = Math.min(toCorr, toArr) - 2.0; // 提前 2 s 停，实时段做修正/进入 SOI
            if (!(remain > 0.5)) {
                return 0.0;
            }
            double cap = body == CelestialBodies.MOON ? 600.0 : 3_600.0;
            double chunk = Math.min(remain, cap);
            double maxStep = chunk > 3_600.0 ? 3_600.0 : Math.max(30.0, chunk * 0.25);
            LunarFlight.State snap = f.captureState();
            double jumped = f.coastNBodyUntilSoi(body, chunk, maxStep);
            if (jumped > 0.2) {
                if (nearOtherFlight(server, data, self, f.captureState(), MULTI_LOCK_RADIUS_M)) {
                    f.applyState(snap);
                    return 0.0;
                }
                return jumped;
            }
            f.applyState(snap);
            return 0.0;
        }

        // ── 抵达段连续小步解析滑行（phase 4 双曲接近 / phase 6 捕获椭圆 / phase 8 真空离轨下降）──
        if (c.phase >= 4 && f.inTargetFrame()) {
            double target = 0.0;
            double cap = 0.0;
            double minAlt = 0.0;
            if (c.phase == 4 && c.subPhase == 0) {
                double tPeri = f.timeToPeriapsisSec();
                if (Double.isFinite(tPeri) && tPeri > 2.0) {
                    double aMax = RocketComputer.maxThrustAccel(f, self.spec(), self.stageMask);
                    double rPark = f.bodyRadius() + RocketComputer.ARRIVAL_PARK_ALT_M;
                    double r = f.r();
                    double vtApo = r > rPark * 1.002
                            ? Math.sqrt(f.mu() * (2.0 / r - 2.0 / (r + rPark)))
                            : Math.sqrt(f.mu() / r);
                    double dvEst = Math.max(0.0, f.speed() - vtApo);
                    double tBurn = aMax > 0.05 ? dvEst / (aMax * 0.8) : 1.0E9;
                    double lead = Math.max(20.0, tBurn * 2.4 + 8.0);
                    double startAlt = RocketComputer.ARRIVAL_PARK_ALT_M
                            + Math.max(130_000.0, tBurn * Math.max(0.0, -f.vr()) * 1.8 + 80_000.0);
                    double safeAlt = startAlt + Math.max(20_000.0, startAlt * 0.10);
                    double tSafe = f.altitude() > safeAlt ? RocketComputer.coastToAltitude(f, safeAlt) : 0.0;
                    target = tSafe > 1.0 ? Math.min(Math.max(0.0, tPeri - lead), tSafe) : 0.0;
                }
                cap = 900.0;
                minAlt = 10_000.0;
            } else if (c.phase == 6 && c.subPhase == 0) {
                double tPeri = f.timeToPeriapsisSec();
                if (Double.isFinite(tPeri) && tPeri > 2.0) {
                    target = tPeri - 5.0;
                }
                // 2026-12-27：捕获椭圆滑行段每 tick 上限 120 s（×2400）太慢——大气星捕获后（或大椭圆）
                // 到近心点可达 10~170 小时，按 120 s/tick 要等好几分钟实机；提到 3600 s/tick（×72000），
                // 7 天滑行 ~170 tick ≈ 8.5 s 实机走完，并且仍精确停在近心点前 5 s 交回实时圆化。
                cap = 3_600.0;
                minAlt = 20_000.0;
            } else if (c.phase == 8 && c.subPhase == 0 && body.hasAtmosphere() && f.altitude() > 72_000.0) {
                // 火星/金星：从环轨远心点到大气顶（70 km）的真空滑行直接解析快进（无阻力，不跳过大再入）
                target = RocketComputer.coastToAltitude(f, 71_000.0);
                cap = 120.0;
                minAlt = 66_000.0;
            } else if (c.phase == 8 && c.subPhase == 0 && !body.hasAtmosphere() && f.altitude() > 11_000.0) {
                target = RocketComputer.coastToAltitude(f, 10_500.0);
                cap = 120.0;
                minAlt = 500.0;
            }
            if (!(target > 0.5)) {
                return 0.0;
            }
            double jump = Math.min(target, cap);
            LunarFlight.State snap = f.captureState();
            double t0 = f.missionTime();
            // 2026-12-27：大步长（phase6 3600 s/tick）滑行安全校验 + 失败折半重试：
            //   - coastUniversal 必须返回 true、任务时间确实推进了 jump、终点高度不低于 minAlt；
            //   - 终点速度/半径必须有限且在合理范围（通用变量牛顿法在极端偏心/跨近心点时若未收敛会甩出
            //     垃圾状态，如 v=1e13 m/s；旧的校验只看高度/时间，垃圾状态会被当成成功）；
            //   - phase6 捕获椭圆滑行结束必须仍是绕行星的束缚轨道（bound）。
            // 任一条不满足就把步长减半重试（最多 10 次），仍失败则回滚交回实时步进。
            boolean accepted = false;
            for (int att = 0; att < 10 && jump >= 0.25; att++) {
                f.applyState(snap);
                boolean okc = f.coastUniversal(jump);
                if (okc && f.missionTime() - t0 >= jump * 0.98 && f.altitude() >= minAlt && f.altitude() >= 0.0
                        && f.altitude() < 2.0E10 && Double.isFinite(f.speed()) && f.speed() < 60_000.0
                        && (c.phase != 6 || f.orbit().bound)) {
                    accepted = true;
                    break;
                }
                jump *= 0.5;
            }
            if (!accepted) {
                f.applyState(snap);
                return 0.0;
            }
            if (nearOtherFlight(server, data, self, f.captureState(), MULTI_LOCK_RADIUS_M)) {
                f.applyState(snap);
                return 0.0;
            }
            return jump;
        }
        return 0.0;
    }

    /**
     * 返航地球平滑滑行（每 tick 连续小步解析推进，客户端逐帧插值显示；不越过关键点火/切系事件）：
     * phase2 等返回注入窗口沿停泊轨道连续滑到点火前 8 s；phase3 月球脱离 SOI / 行星 N 体飞向地球 SOI；
     * phase5 地球中心系滑行到约 112 km 高度，交给实时大气再入/卡门线转场。
     */
    private static double fastForwardReturn(MinecraftServer server, VoidVoyageData data,
                                            VoidVoyageData.Voyage self, RocketComputer c, LunarFlight f) {
        CelestialBodies.Body home = f.centerBody();
        double t = f.missionTime();

        // ── phase 1 上升段：发动机已熄火的弹道滑行（到远地点前 20 s 交给实时圆化）──
        if (c.phase == 1 && home != CelestialBodies.EARTH) {
            if (f.isEngineBurning() || f.altitude() < 1_500.0 || f.vr() <= 0.0) {
                return 0.0;
            }
            LunarFlight.Orbit o0 = f.orbit();
            if (!o0.bound) {
                return 0.0;
            }
            // 2026-12-27：只有远地点已接近停泊轨道（≥ parkAlt-8 km）才允许解析快进到远地点；
            // 否则会误加快未完成的动力上升段（pitch-over 关油门瞬间 apo 仅 ~50 km，快进直接毁掉入轨弹道）。
            double parkAltChk = home == CelestialBodies.MOON ? 100_000.0 : 150_000.0;
            if (o0.apoAlt < parkAltChk - 8_000.0 || f.altitude() < 20_000.0) {
                return 0.0;
            }
            double toApo = o0.timeToApoSec;
            if (!Double.isFinite(toApo)) {
                return 0.0;
            }
            double remain = toApo - 20.0;
            if (!(remain > 0.5)) {
                return 0.0;
            }
            double jump = Math.min(remain, 600.0);
            LunarFlight.State snap = f.captureState();
            double t0 = f.missionTime();
            if (!f.coastUniversal(jump)) {
                f.applyState(snap);
                return 0.0;
            }
            LunarFlight.Orbit o1 = f.orbit();
            if (!o1.bound || f.missionTime() - t0 < jump * 0.95
                    || f.altitude() < 1_500.0 || f.altitude() < 0.0
                    || nearOtherFlight(server, data, self, f.captureState(), MULTI_LOCK_RADIUS_M)) {
                f.applyState(snap);
                return 0.0;
            }
            return jump;
        }

        // ── phase 2 等待返回注入窗口（停泊轨道连续滑行）──
        if (c.phase == 2 && c.subPhase == 0) {
            if (c.retBurnAt <= 0.0) {
                return 0.0;
            }
            double remain = c.retBurnAt - t - 8.0;
            if (remain <= 0.5) {
                return 0.0;
            }
            LunarFlight.Orbit o0 = f.orbit();
            if (!o0.bound || o0.ecc > 0.05 || f.altitude() < 40_000.0) {
                return 0.0;
            }
            double cap = home == CelestialBodies.MOON ? 1_800.0 : 86_400.0;
            double jump = Math.min(remain, cap);
            LunarFlight.State snap = f.captureState();
            double t0 = f.missionTime();
            if (!f.coastUniversal(jump)) {
                f.applyState(snap);
                return 0.0;
            }
            LunarFlight.Orbit o1 = f.orbit();
            boolean ok = o1.bound && Math.abs(o1.apoAlt - o0.apoAlt) < 30_000.0
                    && Math.abs(o1.periAlt - o0.periAlt) < 30_000.0
                    && f.missionTime() - t0 > jump * 0.95;
            if (!ok || nearOtherFlight(server, data, self, f.captureState(), MULTI_LOCK_RADIUS_M)) {
                f.applyState(snap);
                return 0.0;
            }
            return jump;
        }

        // ── phase 3 返航滑行 ──
        if (c.phase == 3 && !c.corrPending) {
            if (home == CelestialBodies.MOON) {
                double soi = SolarEphemeris.soiRadius(CelestialBodies.MOON);
                double r = f.r();
                if (r >= soi * 0.995) {
                    return 0.0; // 已到月球 SOI 边缘：交给 serviceArrival 真实切到地球中心系
                }
                double vOut = Math.max(40.0, f.vr());
                double eta = (soi * 0.995 - r) / vOut;
                double chunk = Math.min(1_800.0, Math.max(2.0, eta - 2.0));
                if (chunk <= 1.0) {
                    return 0.0;
                }
                LunarFlight.State snap = f.captureState();
                double t0 = f.missionTime();
                if (!f.coastNBody(chunk, Math.max(5.0, Math.min(300.0, chunk * 0.1)))) {
                    f.applyState(snap);
                    return 0.0;
                }
                if (f.missionTime() - t0 < chunk * 0.95 || f.altitude() < 1_500.0 || f.altitude() < 0.0
                        || nearOtherFlight(server, data, self, f.captureState(), MULTI_LOCK_RADIUS_M)) {
                    f.applyState(snap);
                    return 0.0;
                }
                return chunk;
            }
            // 行星返航（火星/金星等）：N 体滑行飞向地球 SOI
            double toCorr = c.nextCorrT > 0.0 ? Math.max(0.0, c.nextCorrT - t) : 3_600.0;
            double toArr = c.retArrivalT > 0.0 ? Math.max(0.0, c.retArrivalT - t) : 3_600.0;
            double remain = Math.min(toCorr, toArr) - 2.0;
            if (remain <= 0.5) {
                return 0.0;
            }
            double chunk = Math.min(remain, 3_600.0);
            double maxStep = chunk > 1_800.0 ? 900.0 : Math.max(30.0, chunk * 0.25);
            LunarFlight.State snap = f.captureState();
            double jumped = f.coastNBodyUntilSoi(CelestialBodies.EARTH, chunk, maxStep);
            if (jumped > 0.2) {
                if (nearOtherFlight(server, data, self, f.captureState(), MULTI_LOCK_RADIUS_M)) {
                    f.applyState(snap);
                    return 0.0;
                }
                return jumped;
            }
            f.applyState(snap);
            return 0.0;
        }

        // ── phase 5 地球中心系再入滑行：按高度/下降速度连续推进到约 110 km（双曲/近径向都稳）──
        if (c.phase == 5 && home == CelestialBodies.EARTH) {
            double alt = f.altitude();
            if (alt <= 110_000.0) {
                return 0.0;
            }
            // 2026-12-27：走廊偏离（日月潮汐摄动使近地点跑出 60 km 再入走廊）时暂停快进，
            // 让 RocketComputer phase5 的走廊维持闭环在实时态点火修正；否则快进会抢在姿态对准前
            // 把火箭一路跳进/跳过近地点（修正量暴涨到数千 m/s 或直接擦大气飞过）。
            LunarFlight.Orbit o5 = f.orbit();
            if (!(Double.isFinite(o5.periAlt) && o5.periAlt <= 60_000.0
                    && o5.periAlt > -f.bodyRadius() * 0.9)) {
                return 0.0;
            }
            double vrIn = Math.max(50.0, -f.vr());
            double dist = Math.max(1.0, alt - 108_000.0);
            // 分段上限 1 小时：夕月/太阳潮汐在数天内会累积改变近地点，频繁复核走廊
            double dt = Math.min(3_600.0, Math.min(36_000.0, Math.max(1.0, 0.55 * dist / vrIn)));
            LunarFlight.State snap = f.captureState();
            double t0 = f.missionTime();
            // 2026-12-27 修复「返航接近地球被直接弹飞」：
            // 旧逻辑算出的一个大 dt 直接 coastUniversal 沿轨道解析推进，在近地点很低（<地球半径或贴大气）时
            // 会一次跨过近心点/穿过地球到另一侧（实测 523 km 高度 vr 仅 -142 m/s → dt=1609 s，
            // 一步从 523 km 变成 7472 km 外飞 vr=+5900 m/s），而校验只看终点 alt ≥ 104 km → 误判成功，
            // 之后越飞越远（切系 16 秒后飞到 7300 万 km，地球轨道 e=36990）。
            // 现在对每次跳跃做「是上一步高度内、仍在下降、终点仍在地球 106 km 以上」的三重校验；
            // 不满足（跨过近心点/穿地/被甩回外侧）就回滚并把步长减半重试，最多 12 次（≈0.25 s 粒度），
            // 到不了安全窗口就交给实时 0.05 s 步进（进 110 km 后自动关闭快进，phase 6 接管再入）。
            boolean accepted = false;
            for (int attempt = 0; attempt < 12 && dt >= 0.25; attempt++) {
                f.applyState(snap);
                boolean ok = f.coastUniversal(dt);
                double alt1 = f.altitude();
                if (ok && f.missionTime() - t0 >= dt * 0.95
                        && alt1 >= 106_000.0 && alt1 < alt && f.vr() < 0.0) {
                    accepted = true;
                    break;
                }
                dt *= 0.5;
            }
            if (!accepted) {
                f.applyState(snap);
                return 0.0;
            }
            if (nearOtherFlight(server, data, self, f.captureState(), MULTI_LOCK_RADIUS_M)) {
                f.applyState(snap);
                return 0.0;
            }
            return dt;
        }
        return 0.0;
    }

    /** 各目标天体「转入目标维度实机下降」的高度（AGL，m）：金星浓密大气更高（3000 m），其余 1000 m。 */
    public static double terminalEntryAlt(CelestialBodies.Body body) {
        if (body == CelestialBodies.VENUS) {
            // 2026-12-24：金星浓密大气里终端速度仅 ~6 m/s，3 km 转入实机要等近 10 分钟；
            // 改在 250 m 转入目标维度，立即由程序接管动力下降（依然有数万米大气再入在虚空完成、时间更长）。
            return 250.0;
        }
        if (body == CelestialBodies.EARTH) {
            // 2026-12-23：地球返航先在虚空大气层里完成剧烈燃烧 + RCS 调姿；火基本熄灭（约 45 km）后转主世界实机降落
            return 45_000.0;
        }
        return 1_000.0;
    }

    /** 在目标天体上方指定高度发起「转入目标维度实机下降」（黑屏过场→目标维度上空实体继续飞）。 */
    private static void beginTerminalTransfer(VoidVoyageData data, VoidVoyageData.Voyage v,
                                              ServerPlayer pilot, Runtime rt, CelestialBodies.Body tb, double entryAlt) {
        if (v.landingRequested) {
            return;
        }
        // 2026-12-23 用户定稿：对接组合体必须在进入星球维度前解除对接（虚空内对接，进星球维度前解除）
        if (v.dockLeaderId != null || v.dockFollowerId != null) {
            if (pilot != null) {
                voidMsg(pilot, "进入" + tb.zhName() + "维度前必须先解除对接（对接只能在虚空维度进行）");
            }
            return;
        }
        v.landingRequested = true;
        LunarFlight f = rt.flight;
        String planetId = tb == CelestialBodies.EARTH ? "hub" : tb.id();
        boolean auto = rt.hasComputer && rt.computer != null && rt.computer.armed
                && (rt.computer.mode == RocketComputer.MODE_PLANET
                || rt.computer.mode == RocketComputer.MODE_RETURN
                || rt.computer.mode == RocketComputer.MODE_COORD);
        double landLat = f.latDeg();
        double landLon = f.lonDeg();
        boolean sitePicked = false;
        boolean autoSiteChosen = false;
        // 预加载目标维度落点区块并选好着陆点：这些耗时工作放在黑屏开始之前完成，黑屏里只做瞬间切维
        try {
            PlanetDefs.Planet planet = PlanetDefs.get(planetId);
            MinecraftServer srv = pilot.getServer();
            ServerLevel tl = srv != null && planet != null ? srv.getLevel(planet.dim()) : null;
            if (planet != null && tl != null) {
                // 2026-12-24 程序自动落点：按该天体真实种子地图（群系/地形）现算「非水域 / 平坦群系」候选，
                // 逐个到目标维度验证确实为干燥实心落点；不是写死坐标。
                if (auto) {
                    String mapId = tb == CelestialBodies.EARTH ? "earth" : tb.id();
                    java.util.List<double[]> cands = me.moltea.newhorizon.worldgen.PlanetMapService
                            .findFlatLandingSites(mapId, landLat, landLon, 64);
                    for (double[] cand : cands) {
                        if (cand == null || cand.length < 2) {
                            continue;
                        }
                        int[] cxz = PlanetDefs.landingXZ(cand[1], cand[0], planet.bandHalf());
                        double[] cs = pickLandingSite(tl, cxz[0], cxz[1], 28);
                        if (isSolidDrySite(tl, cs)) {
                            landLat = cand[0];
                            landLon = cand[1];
                            PREFETCH_SITE.put(pilot.getUUID(), new PrefetchedSite(planetId,
                                    cs[0] + 0.5, cs[1] + 0.5, cs[2]));
                            sitePicked = true;
                            autoSiteChosen = true;
                            if (rt.computer != null) {
                                rt.computer.landingLat = landLat;
                                rt.computer.landingLon = landLon;
                            }
                            break;
                        }
                    }
                }
                if (!sitePicked) {
                    int[] xz = PlanetDefs.landingXZ(landLon, landLat, planet.bandHalf());
                    double[] site = pickLandingSite(tl, xz[0], xz[1], 28);
                    PREFETCH_SITE.put(pilot.getUUID(), new PrefetchedSite(planetId,
                            site[0] + 0.5, site[1] + 0.5, site[2]));
                }
            }
        } catch (Throwable t) {
            NewHorizonCore.LOG.warn("[Void] 终端转场预选落点失败（黑屏内再计算）：" + t);
        }
        LANDING_TARGET.put(pilot.getUUID(), new LandingRequest(planetId, landLat, landLon, true));
        data.touch();
        if (autoSiteChosen) {
            voidMsg(pilot, String.format(java.util.Locale.ROOT,
                    "程序自动选点：%s %s平坦/非水域坐标 纬度 %.2f° 经度 %.2f°（按真实群系/地形实时筛选），自主降落中",
                    tb.zhName(), tb.hasAtmosphere() ? "陆地" : "无大气", landLat, landLon));
        }
        voidMsg(pilot, String.format(java.util.Locale.ROOT,
                "抵达%s上空 %.0f m：转入%s维度实机下降（%s）",
                tb.zhName(), f.altitude(), tb.zhName(), auto ? "电脑继续制导/择机点火" : "由你手动减速着陆"));
        NewHorizonCore.LOG.info("[Void] {} 终端转场：{} 上空 {} m（高度上限 {} m，{}）→ 目标维度实机下降",
                pilot.getScoreboardName(), tb.id(), String.format(java.util.Locale.ROOT, "%.0f", f.altitude()),
                String.format(java.util.Locale.ROOT, "%.0f", entryAlt), auto ? "自动" : "手动");
        requestLeave(pilot);
    }

    /**
     * 扫描目标维度该落点附近，找出「最合适着陆位置」：在半径内按 4 格步进检查高度图，
     * 避开流体/陡坡，评分 = 局部高差（3×3）×10 + 距目标点距离×0.4 + 过高地形惩罚；
     * 返回 {x, z, groundY（最高实心方块上方 = 火箭底部落地高度）}。
     */
    private static double[] pickLandingSite(ServerLevel level, int cx, int cz, int radius) {
        int minCx = (cx - radius) >> 4, maxCx = (cx + radius) >> 4;
        int minCz = (cz - radius) >> 4, maxCz = (cz + radius) >> 4;
        for (int chx = minCx; chx <= maxCx; chx++) {
            for (int chz = minCz; chz <= maxCz; chz++) {
                PlanetDefs.ensureLoaded(level, (chx << 4) + 8, (chz << 4) + 8);
            }
        }
        int refH = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, cx, cz);
        double bestScore = Double.MAX_VALUE;
        int bx = cx, bz = cz, bh = refH;
        boolean found = false;
        int step = 4;
        for (int dx = -radius; dx <= radius; dx += step) {
            for (int dz = -radius; dz <= radius; dz += step) {
                int px = cx + dx, pz = cz + dz;
                int h = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, px, pz);
                BlockPos below = new BlockPos(px, h - 1, pz);
                var st = level.getBlockState(below);
                if (st.isAir() || !st.getFluidState().isEmpty()) {
                    continue; // 落点是流体/空气：不选
                }
                int hMin = h, hMax = h;
                boolean bad = false;
                int[][] offs = {{2, 0}, {-2, 0}, {0, 2}, {0, -2}, {3, 3}, {-3, -3}, {3, -3}, {-3, 3}};
                for (int[] o : offs) {
                    int hh = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, px + o[0], pz + o[1]);
                    hMin = Math.min(hMin, hh);
                    hMax = Math.max(hMax, hh);
                    if (!level.getBlockState(new BlockPos(px + o[0], hh - 1, pz + o[1])).getFluidState().isEmpty()) {
                        bad = true;
                        break;
                    }
                }
                if (bad) {
                    continue;
                }
                double rough = hMax - hMin;
                double dist = Math.sqrt(dx * dx + dz * dz);
                double highPenalty = h > 140 ? (h - 140) * 2.0 : 0.0;
                double score = rough * 10.0 + dist * 0.4 + highPenalty;
                if (score < bestScore) {
                    bestScore = score;
                    bx = px;
                    bz = pz;
                    bh = h;
                    found = true;
                }
            }
        }
        if (!found) {
            BlockPos sp = PlanetDefs.safeSurface(level, cx, cz);
            bx = sp.getX();
            bz = sp.getZ();
            bh = sp.getY() - PlanetDefs.LANDING_MARGIN;
        }
        // 2026-12-27：不再把地面 Y 夹到 ≥4 —— 主世界在这个整合包里是超平坦（地表 Y=-60），
        // 旧夹取让地面参考高了 64 格，配合压缩高度映射把 45 km 再入改写成 2944 km（见 terminalTerrainFollow 注释）。
        return new double[]{bx, bz, bh};
    }

    /** 校验 pickLandingSite 给出的落点（x,z,y）确实是干燥实心地面，且周边 3 格内无流体（避免落进海里）。 */
    private static boolean isSolidDrySite(ServerLevel level, double[] site) {
        if (site == null || site.length < 3) {
            return false;
        }
        int x = (int) site[0], z = (int) site[1], gy = (int) site[2];
        var below = level.getBlockState(new BlockPos(x, gy - 1, z));
        if (below.isAir() || !below.getFluidState().isEmpty()) {
            return false;
        }
        int[][] offs = {{2, 0}, {-2, 0}, {0, 2}, {0, -2}, {3, 3}, {-3, -3}, {3, -3}, {-3, 3}};
        for (int[] o : offs) {
            int h = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    x + o[0], z + o[1]);
            var st = level.getBlockState(new BlockPos(x + o[0], h - 1, z + o[1]));
            if (st.isAir() || !st.getFluidState().isEmpty()) {
                return false;
            }
        }
        return true;
    }

    /**
     * 终端转场：把火箭实体/驾驶员从出发维度直接送到目标维度「着陆点上空」（飞行状态不重置），
     * 由 {@link LunarRocketEntity#applyTerminalLanding} 接管；不再落地在黑屏里传送。
     */
    private static boolean terminalDescend(ServerPlayer pilot, LandingRequest lreq,
                                           VoidVoyageData.Voyage lv, RocketComputer savedComp) {
        String bodyId = lreq.bodyId();
        CelestialBodies.Body body = CelestialBodies.byPlanetId(bodyId);
        PlanetDefs.Planet planet = PlanetDefs.get(bodyId);
        if (body == null || planet == null) {
            releaseVoyageChunk(lv);
            return false;
        }
        MinecraftServer server = pilot.getServer();
        ServerLevel target = server.getLevel(planet.dim());
        if (target == null) {
            pilot.sendSystemMessage(Component.literal("无法下降：" + body.zhName() + "维度不存在"));
            releaseVoyageChunk(lv);
            return false;
        }
        PrefetchedSite pf = PREFETCH_SITE.remove(pilot.getUUID());
        double sx, sz, gy;
        if (pf != null && bodyId.equals(pf.bodyId())) {
            sx = pf.x();
            sz = pf.z();
            gy = pf.groundY();
        } else {
            int[] xz = PlanetDefs.landingXZ(lreq.lonDeg(), lreq.latDeg(), planet.bandHalf());
            double[] site = pickLandingSite(target, xz[0], xz[1], 28);
            sx = site[0] + 0.5;
            sz = site[1] + 0.5;
            gy = site[2];
        }

        Entity veh = pilot.getVehicle();
        LunarRocketEntity rocket = veh instanceof LunarRocketEntity r0 ? r0 : null;
        if (rocket == null && lv != null) {
            outer:
            for (ServerLevel sl : server.getAllLevels()) {
                for (Entity e : sl.getAllEntities()) {
                    if (e instanceof LunarRocketEntity r && !r.isRemoved() && lv.rocketId.equals(r.getUUID())) {
                        rocket = r;
                        break outer;
                    }
                }
            }
        }
        if (rocket == null) {
            if (lv == null) {
                pilot.sendSystemMessage(Component.literal("无法下降：火箭实体丢失且无航程记录"));
                releaseVoyageChunk(lv);
                return false;
            }
            LunarRocketEntity fresh = NHEntities.LUNAR_ROCKET.get().create(target);
            if (fresh == null) {
                releaseVoyageChunk(lv);
                return false;
            }
            fresh.setKind(lv.rocketKind().id);
            fresh.setVariant(lv.variant);
            fresh.setOutfitCode(lv.outfitCode);
            fresh.setStageMask(lv.stageMask);
            fresh.setFuelType(lv.fuelType);
            if (lv.charge >= 0) {
                fresh.setChargeFraction(lv.charge / (double) Math.max(1, lv.chargeCap));
            }
            target.addFreshEntity(fresh);
            rocket = fresh;
            NewHorizonCore.LOG.warn("[Void] 终端转场：原实体丢失，按航程记录重建火箭（{}，掩码 0x{}）",
                    lv.rocketKind().idName, Integer.toHexString(lv.stageMask));
        }

        // 防止 performLeave 刚把驾驶员放回座位：直接 stopRiding 会被当作「驾驶员空中离舱」触发无人坠落
        rocket.setExternalView(true);
        pilot.stopRiding();
        LunarRocketEntity moved = rocket;
        if (rocket.level() != target) {
            Entity after = rocket.changeDimension(new DimensionTransition(target,
                    new Vec3(sx, Math.min(300.0, gy + 160.0), sz), Vec3.ZERO,
                    rocket.getYRot(), rocket.getXRot(), DimensionTransition.DO_NOTHING));
            if (after instanceof LunarRocketEntity nr) {
                moved = nr;
            }
        }
        boolean toEarth = body == CelestialBodies.EARTH;
        moved.applyTerminalLanding(lv != null ? lv.state : moved.exportFlightState(), savedComp,
                lv != null ? lv.stageMask : moved.stageMask(), sx, sz, gy,
                lv != null ? lv.throttle : 0, lv != null && lv.autopilot && !toEarth,
                lv != null ? lv.fuelType : moved.fuelType(), lv != null ? lv.dvScale : 1.0,
                lv != null && lv.charge >= 0
                        ? (int) Math.round(1000.0 * Math.max(0.0, Math.min(1.0, lv.charge / (double) Math.max(1, lv.chargeCap))))
                        : moved.powerPermille());
        if (lv != null && lv.capsuleOnly) {
            moved.enterCapsuleOnly(); // 仅返回舱优先（清 payloadOnly，避免渲染成整个着陆器）
        } else if (lv != null && lv.payloadOnly) {
            moved.enterPayloadOnly();
        }
        if (toEarth) {
            boolean compReturn = moved.hasComputer() && moved.computer() != null
                    && moved.computer().armed && moved.computer().mode == RocketComputer.MODE_RETURN;
            if (compReturn) {
                // 程序控制的返航：进入主世界大气后再入段继续由电脑接管——RCS 调姿 + 自动开伞直到落地
                moved.computer().phase = 6;
                moved.computer().subPhase = 0;
                moved.computer().phaseT = moved.computer().phaseT;
                moved.setAutopilot(false);
                moved.setThrottle(0);
            } else {
                // 没有电脑/电脑未执行返航程序：玩家手动操作 RCS 调姿（防热大底迎风）与 P 键开伞
                moved.computer().stop("已进入地球大气再入：RCS 调姿/开伞由玩家手动控制（P 开伞）");
                moved.setAutopilot(false);
                moved.setThrottle(0);
            }
        }
        if (pilot.level() != target) {
            pilot.teleportTo(target, moved.getX(), moved.getY(), moved.getZ(), java.util.Set.of(),
                    moved.getYRot(), 0.0F);
        } else {
            pilot.teleportTo(moved.getX(), moved.getY(), moved.getZ());
        }
        pilot.setDeltaMovement(Vec3.ZERO);
        pilot.fallDistance = 0.0F;
        pilot.setNoGravity(false);
        pilot.startRiding(moved, true);
        PacketDistributor.sendToPlayer(pilot, VoidVoyagePayload.clear(-1));
        releaseVoyageChunk(lv);
        if (toEarth) {
            boolean compRet = moved.hasComputer() && moved.computer() != null
                    && moved.computer().armed && moved.computer().mode == RocketComputer.MODE_RETURN;
            pilot.sendSystemMessage(Component.literal(String.format(java.util.Locale.ROOT,
                    compRet ? "已抵达地球卡门线（落点约 %d, %d）：进入主世界实机再入——程序电脑接管 RCS 调姿与自动开伞直至落地"
                            : "已抵达地球卡门线（落点约 %d, %d）：进入主世界实机再入——手动操作 RCS 调姿，按 P 开伞着陆",
                    (int) sx, (int) sz)));
        } else {
            pilot.sendSystemMessage(Component.literal(String.format(java.util.Locale.ROOT,
                    "已抵达%s上空（落点约 %d, %d）：进入实机下降——%s",
                    body.zhName(), (int) sx, (int) sz,
                    (moved.hasComputer() && moved.computer().armed) ? "程序电脑计算轨迹、探下方方块并择机点火"
                            : "由你手动操作减速/开伞着陆")));
        }
        return true;
    }

    /**
     * 抵达段物理层服务（手动/自动通用）：进入目标引力影响球自动切换目标中心二体物理；
     * 在目标表面触地后触发黑屏转场到目标维度着陆（落点用实测经纬度）。
     */
    private static void serviceArrival(MinecraftServer server, VoidVoyageData data,
                                       VoidVoyageData.Voyage v, ServerPlayer pilot, Runtime rt) {
        LunarFlight f = rt.flight;
        if (f == null) {
            return;
        }
        if (f.launched()) {
            CelestialBodies.Body center = f.centerBody();
            RocketComputer c = rt.computer;
            boolean autoPlanet = rt.hasComputer && c != null && c.armed && c.mode == RocketComputer.MODE_PLANET;
            boolean autoReturn = rt.hasComputer && c != null && c.armed && c.mode == RocketComputer.MODE_RETURN;
            CelestialBodies.Body want = autoPlanet ? CelestialBodies.byPlanetId(c.targetId) : null;
            // 自动驾驶行星际任务先进入目标主行星 SOI；卫星任务先到母行星
            CelestialBodies.Body nav = null;
            if (autoPlanet && want != null) {
                nav = want;
                while (nav != null && nav.parent() != null && nav.parent() != CelestialBodies.EARTH) {
                    nav = nav.parent();
                }
            }
            double t = f.missionTime();
            // ── 返航程序 / 手操返航：真实切回地球中心系（月球=脱离月球 SOI；行星=进入地球 SOI），只平移坐标原点/速度基准 ──
            // 2026-12-23：手操返航此前没有切系（月球中心系永远不切回地球系），这里与程序返航统一。
            boolean manualFlight = !autoReturn && !autoPlanet;
            if ((autoReturn && c.phase >= 3) || manualFlight) {
                // 手动在月球 SOI 外 0.5% 再切地球系：避免下一 tick 地球系的「进入月球 SOI」判定又把飞船抓回月心系；
                // 程序返航没有该判定，仍按 0.995 平滑交班。
                double moonLeaveFactor = autoReturn ? 0.995 : 1.005;
                if (center == CelestialBodies.MOON && f.r() >= SolarEphemeris.soiRadius(CelestialBodies.MOON) * moonLeaveFactor) {
                    double[] mp = SolarEphemeris.relPos(CelestialBodies.MOON, CelestialBodies.EARTH, t);
                    double[] mv = SolarEphemeris.relVel(CelestialBodies.MOON, CelestialBodies.EARTH, t);
                    double dist = f.r();
                    f.switchCenterBody(CelestialBodies.EARTH, mp[0], mp[1], mp[2], mv[0], mv[1], mv[2]);
                    NewHorizonCore.LOG.info("[Void] {} 返航离开月球引力影响球（距月心 {} km）→ 地球中心系滑行（真实切系，无传送）",
                            pilot.getScoreboardName(), String.format(java.util.Locale.ROOT, "%.0f", dist / 1000.0));
                    voidMsg(pilot, "已脱离月球引力影响球（距月心 "
                            + String.format(java.util.Locale.ROOT, "%.0f", dist / 1000.0) + " km）：转入地球中心系返航滑行");
                    return;
                } else if (center != CelestialBodies.EARTH && center != CelestialBodies.MOON) {
                    double soiE = SolarEphemeris.soiRadius(CelestialBodies.EARTH);
                    double[] rj = SolarEphemeris.relPos(CelestialBodies.EARTH, center, t);
                    double[] vj = SolarEphemeris.relVel(CelestialBodies.EARTH, center, t);
                    double dx = f.px() - rj[0], dy = f.py() - rj[1], dz = f.pz() - rj[2];
                    double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
                    if (d <= soiE) {
                        // 新系位置 = 旧系位置 − 地球在旧中心系的位置（地球方向：b=EARTH, center=home）
                        f.switchCenterBody(CelestialBodies.EARTH, -rj[0], -rj[1], -rj[2], -vj[0], -vj[1], -vj[2]);
                        NewHorizonCore.LOG.info("[Void] {} 返航真实进入地球引力影响球（距地心 {} km，SOI {} km）→ 地球中心系再入段",
                                pilot.getScoreboardName(),
                                String.format(java.util.Locale.ROOT, "%.0f", d / 1000.0),
                                String.format(java.util.Locale.ROOT, "%.0f", soiE / 1000.0));
                        voidMsg(pilot, "已进入地球引力影响球（距地心 "
                                + String.format(java.util.Locale.ROOT, "%.0f", d / 1000.0) + " km）：转入地球中心系，准备再入走廊");
                        return;
                    }
                }
            }
            if (!autoReturn && center == CelestialBodies.EARTH) {
                // 地心系：按真实星历计算各目标/行星相对地球的位置，只有火箭真正进入其 SOI 才切系
                for (CelestialBodies.Body b : SolarEphemeris.destinations()) {
                    if (b.parent() != null && b.parent() != CelestialBodies.EARTH) {
                        continue; // 外行星的卫星在母行星 SOI 内再判定
                    }
                    if (autoPlanet && want != null && b != want && b != nav) {
                        continue; // 自动驾驶只认任务目标（及其主行星），不误入其他天体 SOI
                    }
                    if (b == CelestialBodies.MOON && autoPlanet && want != null && want != CelestialBodies.MOON && want != nav) {
                        continue;
                    }
                    double soi = SolarEphemeris.soiRadius(b);
                    double[] rj = SolarEphemeris.relPos(b, center, t);
                    double[] vj = SolarEphemeris.relVel(b, center, t);
                    double dx = f.px() - rj[0], dy = f.py() - rj[1], dz = f.pz() - rj[2];
                    double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
                    if (d <= soi) {
                        // 真实 SOI 切入：只平移坐标原点/速度基准（位置速度连续，N 体引力等价，无任何重置/传送）
                        f.enterBodyFrame(b, rj[0], rj[1], rj[2], vj[0], vj[1], vj[2]);
                        boolean isGoal = b == want || (nav != null && b == nav && want == nav);
                        if (autoPlanet && isGoal && c.phase <= 3) {
                            c.phase = 4;
                            c.subPhase = 0;
                            c.phaseT = f.missionTime();
                            c.corrPending = false;
                            c.transferLocked = true;
                        }
                        NewHorizonCore.LOG.info("[Void] {} 真实进入 {} 引力影响球（距中心 {} km，SOI {} km）→ {} 中心 N 体物理",
                                pilot.getScoreboardName(), b.id(),
                                String.format(java.util.Locale.ROOT, "%.0f", d / 1000.0),
                                String.format(java.util.Locale.ROOT, "%.0f", soi / 1000.0), b.id());
                        voidMsg(pilot, "已进入" + b.zhName() + "引力影响球（真实 SOI，距中心 "
                                + String.format(java.util.Locale.ROOT, "%.0f", d / 1000.0) + " km）：N 体物理接管");
                        return;
                    }
                }
            } else if (!autoReturn) {
                // 已在某个行星中心系：检查其卫星 SOI（例如木星→木卫一/木卫二）
                for (CelestialBodies.Body child : SolarEphemeris.childrenOf(center)) {
                    if (autoPlanet && want != null && child != want) {
                        continue;
                    }
                    double soi = SolarEphemeris.soiRadius(child);
                    double[] rj = SolarEphemeris.relPos(child, center, t);
                    double[] vj = SolarEphemeris.relVel(child, center, t);
                    double dx = f.px() - rj[0], dy = f.py() - rj[1], dz = f.pz() - rj[2];
                    double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
                    if (d <= soi) {
                        f.enterBodyFrame(child, rj[0], rj[1], rj[2], vj[0], vj[1], vj[2]);
                        if (autoPlanet && child == want && c.phase <= 3) {
                            c.phase = 4;
                            c.subPhase = 0;
                            c.phaseT = f.missionTime();
                            c.corrPending = false;
                            c.transferLocked = true;
                        }
                        NewHorizonCore.LOG.info("[Void] {} 真实进入 {} 引力影响球（距中心 {} km）→ {} 中心 N 体物理",
                                pilot.getScoreboardName(), child.id(),
                                String.format(java.util.Locale.ROOT, "%.0f", d / 1000.0), child.id());
                        voidMsg(pilot, "已进入" + child.zhName() + "引力影响球：N 体物理接管");
                        return;
                    }
                }
            }
            // ── 终端实机下降转场（2026-12-23 用户要求，程序/手操通用）──
            // 目标天体上空指定高度（月球/火星/水星/谷神星等 1000 m；金星 3000 m；地球返回=卡门线）
            // 不再直接传送到地表：切换到目标维度上方对应高度，由实机实体继续物理下降（电脑算轨迹/测下方方块/
            // 择机点火，手操则由玩家自己减速；有大气星球的热盾/燃烧在虚空里已经开始）。
            if (f.inTargetFrame() && f.centerBody() != CelestialBodies.EARTH
                    && !(autoReturn && c.phase <= 3)) {
                CelestialBodies.Body tb = f.centerBody();
                if (PlanetDefs.get(tb.id()) != null && v.dockLeaderId == null && v.dockFollowerId == null) {
                    double entryAlt = terminalEntryAlt(tb);
                    if (f.altitude() <= entryAlt && f.altitude() > -2.0 && f.vr() < 0.5) {
                        beginTerminalTransfer(data, v, pilot, rt, tb, entryAlt);
                        return;
                    }
                }
            }
            // 返回地球：下降穿过卡门线（100 km）→ 进入主世界，实机再入（RCS 调姿 / 开伞 / 触地），不再虚空传送
            if (!f.inTargetFrame() && v.dockLeaderId == null && v.dockFollowerId == null
                    && f.launched() && f.altitude() <= terminalEntryAlt(CelestialBodies.EARTH)
                    && f.altitude() > -2.0 && f.vr() < -5.0) {
                beginTerminalTransfer(data, v, pilot, rt, CelestialBodies.EARTH, terminalEntryAlt(CelestialBodies.EARTH));
                return;
            }
        }
        // 在目标天体表面触地（手动或自动）：发起黑屏过场到目标维度落点
        if (f.inTargetFrame() && !f.launched() && !v.landingRequested) {
            CelestialBodies.Body tb = f.centerBody();
            if (tb == null || tb == CelestialBodies.EARTH || PlanetDefs.get(tb.id()) == null) {
                return;
            }
            if (v.dockLeaderId != null || v.dockFollowerId != null) {
                return;
            }
            v.landingRequested = true;
            LANDING_TARGET.put(pilot.getUUID(), new LandingRequest(tb.id(), f.latDeg(), f.lonDeg(), false));
            if (rt.hasComputer && rt.computer != null) {
                rt.computer.stop("已着陆" + tb.zhName() + String.format(java.util.Locale.ROOT,
                        "（落点 %.1f°, %.1f°）", f.latDeg(), f.lonDeg()));
            }
            data.touch();
            voidMsg(pilot, "已着陆" + tb.zhName() + "：正在转入地表…");
            NewHorizonCore.LOG.info("[Void] {} 在 {} 触地（落点 {}, {}，触地速度 {} m/s）→ 转入目标维度",
                    pilot.getScoreboardName(), tb.id(),
                    String.format(java.util.Locale.ROOT, "%.1f", f.latDeg()),
                    String.format(java.util.Locale.ROOT, "%.1f", f.lonDeg()),
                    String.format(java.util.Locale.ROOT, "%.1f", f.lastTouchdownMps()));
            requestLeave(pilot);
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        // 2026-12-26 修复：同一 JVM 从多人切回单人/重开存档时，上局服务器的 RUNTIMES/PENDING 等静态表
        // 还留在内存里，会和同 UUID 的玩家/火箭撞上，导致 requestEnter 被静默拒绝。换服即清空。
        if (activeServer != server) {
            clearTransientState();
            activeServer = server;
        }
        // 真实种子/群系星球贴图：后台采样各星球维度并广播给客户端（星图与虚空场景动态滚动用）
        me.moltea.newhorizon.worldgen.PlanetMapService.tick(server);

        if (!PENDING.isEmpty()) {
            List<UUID> ids = new ArrayList<>(PENDING.keySet());
            for (UUID id : ids) {
                Pending p = PENDING.get(id);
                if (p == null) {
                    continue;
                }
                if (server.getTickCount() >= p.deadline) {
                    ServerPlayer pl = server.getPlayerList().getPlayer(id);
                    PENDING.remove(id);
                    if (pl != null) {
                        complete(pl, p, true);
                    }
                }
            }
        }

        VoidVoyageData data = VoidVoyageData.get(server);
        // 2026-12-26 修复：玩家仍在线但人已不在虚空维度（在太空退出/重登落到主世界、旧档残留等）
        // 的航程记录属于死记录，必须清掉，否则会永久占住驾驶员 UUID，令之后 20 km 入空永远失败。
        // 注意：PENDING 期间（黑屏握手/转场中）驾驶员暂时不在虚空属于正常过程，不清理。
        for (VoidVoyageData.Voyage sv : new ArrayList<>(data.all())) {
            if (sv == null || data.get(sv.rocketId) != sv) {
                continue;
            }
            ServerPlayer sp = server.getPlayerList().getPlayer(sv.pilot);
            if (sp == null || PENDING.containsKey(sv.pilot)) {
                continue;
            }
            if (!VoidDimension.isVoid(sp.level())) {
                discardStaleVoyage(server, data, sv, "驾驶员在线但不在虚空维度（残留航程）");
            }
        }
        // 清理失效对接关系（搭档航程不存在/互指错误）
        if (!data.all().isEmpty()) {
            for (VoidVoyageData.Voyage v : new ArrayList<>(data.all())) {
                if (v.dockLeaderId != null) {
                    VoidVoyageData.Voyage lv = data.get(v.dockLeaderId);
                    if (lv == null || !v.rocketId.equals(lv.dockFollowerId)) {
                        clearVoyageDock(v);
                    }
                }
                if (v.dockFollowerId != null) {
                    VoidVoyageData.Voyage fv = data.get(v.dockFollowerId);
                    if (fv == null || !v.rocketId.equals(fv.dockLeaderId)) {
                        clearVoyageDock(v);
                    }
                }
            }
        }
        // 多人交会互锁：每 tick 在推进前重新计算所有在线航程的互锁状态
        if (!data.all().isEmpty()) {
            updateMultiplayerLocks(server, data);
        }
        if (!data.all().isEmpty()) {
            for (VoidVoyageData.Voyage v : new ArrayList<>(data.all())) {
                if (data.get(v.rocketId) != v) {
                    continue;
                }
                ServerPlayer pilot = server.getPlayerList().getPlayer(v.pilot);
                if (pilot == null) {
                    continue;
                }
                if (v.landingRequested) {
                    continue; // 已发起「转入目标维度实机下降」：黑屏转场期间冻结虚空物理，避免二次触发/坠落
                }
                Runtime rt = ensureRuntime(v, pilot);
                rt.flight.setLandingGear(outfitHasLandingGear(v.outfitCode));
                if (rt.computer != null) {
                    rt.computer.rocketKindId = rt.kind;
                    rt.computer.rocketVariant = v.variant;
                }
                // 火星载荷（variant=0）进金星大气：没做金星防热 → 高倍热流，燃烧中过热爆炸
                boolean marsToVenus = "proton".equalsIgnoreCase(v.kind) && v.variant == 0
                        && rt.flight.centerBody() == CelestialBodies.VENUS;
                rt.flight.setHeatVulnerability(marsToVenus ? 250.0 : 1.0);
                if (!VoidDimension.isVoid(pilot.level())) {
                    continue;
                }
                // 对接 follower：由 leader 的 tick 统一推进并回塞状态，这里跳过
                if (v.dockLeaderId != null) {
                    VoidVoyageData.Voyage lv = data.get(v.dockLeaderId);
                    ServerPlayer lp = lv == null ? null : server.getPlayerList().getPlayer(lv.pilot);
                    if (lv == null || lp == null || !VoidDimension.isVoid(lp.level()) || !v.rocketId.equals(lv.dockFollowerId)) {
                        clearVoyageDock(v);
                    } else {
                        continue;
                    }
                }
                // leader：校验 follower 并挂组合体质量
                VoidVoyageData.Voyage followerV = null;
                Runtime followerRt = null;
                if (v.dockFollowerId != null) {
                    VoidVoyageData.Voyage fv = data.get(v.dockFollowerId);
                    ServerPlayer fp = fv == null ? null : server.getPlayerList().getPlayer(fv.pilot);
                    if (fv == null || fp == null || !VoidDimension.isVoid(fp.level()) || !v.rocketId.equals(fv.dockLeaderId)) {
                        clearVoyageDock(v);
                    } else {
                        followerV = fv;
                        followerRt = ensureRuntime(fv, fp);
                        rt.flight.setDockConfig(true, followerRt.flight.totalMassKg(fv.stageMask));
                        followerRt.throttle = 0;
                        followerRt.autopilot = false;
                        followerRt.pendingPitch = 0;
                        followerRt.pendingYaw = 0;
                        v.dockPartnerVariant = fv.variant;
                        v.dockPartnerMask = fv.stageMask;
                    }
                }
                double tTickStart = rt.flight.missionTime();
                rt.docked = v.dockLeaderId != null || v.dockFollowerId != null;
                // 2026-12-25：紧急逃逸弹射段（5 秒）独立处理：径向高速上升，跳过程序/时间加速/常规损坏判定
                if (rt.escapeState == 1) {
                    tickVoidEscape(data, v, pilot, rt);
                    continue;
                }
                // 抵达段物理层服务：进入目标 SOI 自动切目标中心二体；触地后转场目标维度（手动/自动通用）
                serviceArrival(server, data, v, pilot, rt);
                // 对接结构程序拦截后的紧急径向抬轨（保持对接；脱离危险高度/开始上升后自动停止）
                if (rt.dockEntryGuard > 0) {
                    if (!rt.flight.launched() || rt.flight.altitude() > 160_000.0 || rt.flight.vr() > 5.0) {
                        rt.dockEntryGuard = 0;
                        rt.dockBurnWarned = false;
                        rt.flight.setExternalGuidance(false);
                        rt.throttle = 0;
                        if (rt.computer != null) {
                            rt.computer.stop("程序拦截完成：对接结构已脱离大气层危险，电脑待机");
                        }
                        voidMsg(pilot, "程序拦截完成：对接结构已抬升脱离大气层（未解除对接），电脑已待机");
                    } else {
                        double rGuard = Math.max(1.0, rt.flight.r());
                        rt.flight.setExternalGuidance(true);
                        rt.flight.setGuidanceDirection(rt.flight.px() / rGuard, rt.flight.py() / rGuard, rt.flight.pz() / rGuard);
                        rt.throttle = 100;
                        rt.autopilot = false;
                    }
                }
                // 对接结构手操强行再入警告（会在大气层燃烧至爆炸）
                if (rt.docked && rt.dockEntryGuard == 0 && rt.flight.launched()
                        && rt.flight.centerBody().hasAtmosphere() && rt.flight.altitude() < 100_000.0
                        && rt.flight.vr() < -1.0 && !rt.dockBurnWarned) {
                    boolean compControlled = rt.hasComputer && rt.computer != null && rt.computer.armed;
                    if (!compControlled) {
                        rt.dockBurnWarned = true;
                        voidMsg(pilot, "警告：对接结构正被手操带入大气层 —— 组合体将在大气层燃烧至爆炸！（未解除对接）");
                        ServerPlayer dockMate = dockPartnerPlayer(server, data, v, pilot);
                        if (dockMate != null) {
                            voidMsg(dockMate, "警告：对接组合体正被手操带入大气层 —— 将在大气层燃烧至爆炸！（未解除对接）");
                        }
                    }
                }
                if (!rt.autopilot && !(rt.hasComputer && rt.computer.armed)) {
                    if (rt.pendingPitch != 0) {
                        rt.flight.nudgePitch(rt.pendingPitch * LunarFlight.PITCH_RATE_DEG_S * 0.05);
                    }
                    if (rt.pendingYaw != 0) {
                        rt.flight.nudgeHeading(rt.pendingYaw * LunarFlight.YAW_RATE_DEG_S * 0.05);
                    }
                }
                rt.pendingPitch = 0;
                rt.pendingYaw = 0;
                // ── 时间加速（2026-12-22）：手动 ,/. 调档；程序电脑自动加速（滑行/等待窗口等）
                //    严格门控：点火中禁止任何加速；熄火后 5 秒冷却；关键程序段（节点倒计时/离轨/着陆）实时；
                //    每个物理子步固定 0.05 s（与 1× 相同），并在点火/阶段切换的那一子步立刻停止继续加速。
                boolean compActivePre = rt.hasComputer && rt.computer != null && rt.computer.armed;
                int manualWarp = WARP_STEPS[Math.max(0, Math.min(WARP_STEPS.length - 1, rt.warpIdx))];
                int autoWarp = autoWarpTarget(rt);
                boolean evaNow = EVA.contains(v.pilot);
                int wantWarp = evaNow ? 1 : Math.max(manualWarp, autoWarp);
                boolean ffJumped = false; // 本 tick 是否发生解析快进（jump 已把任务时间推进 jump/0.05 倍）
                if (!evaNow && rt.hasComputer && rt.computer != null && rt.computer.armed
                        && rt.computer.mode == RocketComputer.MODE_PLANET
                        && rt.computer.phase == 8 && rt.computer.subPhase == 0) {
                    CelestialBodies.Body ebCap = CelestialBodies.byPlanetId(rt.computer.targetId);
                    if (ebCap != null && ebCap.hasAtmosphere()) {
                        wantWarp = Math.max(1, Math.min(wantWarp, autoWarp));
                    }
                }
                boolean warpAllowed = warpAllowedNow(rt);
                if (!warpAllowed) {
                    wantWarp = 1;
                }
                rt.autoWarping = !evaNow && warpAllowed && autoWarp > manualWarp && autoWarp > 1;
                // 2026-12-25：已确认的机动节点 —— 自动逐 tick 滑行到节点前（无电脑/手动飞行也生效）；
                // 接近点火窗口（提前量 = 半个点火时长 + 转向余量）立刻交回实时闭环，不会冲过节点。
                if (!evaNow && rt.flight.nodeActive()) {
                    double lead = rt.flight.nodeLeadSec(rt.stageMask);
                    double toNode = rt.flight.nodeTime() - rt.flight.missionTime() - lead;
                    if (toNode > 0.25 && warpAllowed) {
                        double jumpN = fastForwardNode(rt);
                        if (jumpN > 0.0) {
                            rt.autoWarping = true;
                            rt.effectiveWarp = (int) Math.min(50_000_000.0, Math.max(1000.0, jumpN / 0.05));
                            ffJumped = true;
                            wantWarp = 1;
                        }
                    }
                    if (toNode <= 0.6) {
                        wantWarp = 1; // 节点点火窗口：强制实时（RCS 对准 + 提前点火）
                        rt.autoWarping = false;
                    } else if (wantWarp > 1) {
                        int maxSteps = (int) Math.max(1, Math.floor((toNode - 0.25) / 0.05));
                        wantWarp = Math.min(wantWarp, maxSteps); // 手动加速也不能一步冲过节点
                    }
                }
                // 解析快进（2026-12-22 提速）：等待窗口 / 转移滑行不再靠 500× 逐 tick 硬等，
                // 直接用通用二体解析推进一次跨过数小时~数月，实机 10 分钟内完成整趟任务。
                if (compActivePre && !evaNow && rt.hasComputer && rt.computer.armed) {
                    double jumped = fastForwardCoast(rt, server, data, v);
                    if (jumped > 0.0) {
                        rt.autoWarping = true;
                        rt.effectiveWarp = (int) Math.min(50_000_000.0, Math.max(1000.0, jumped / 0.05));
                        ffJumped = true;
                        wantWarp = 1;
                    }
                }
                // 2026-12-26：双向对接程序「双机同步解析快进」——两架火箭都开着对接程序、互为目标、
                // 都处于远程轨道滑行段时，给两架同时解析推进同一段任务时间（不改变相对几何），
                // 让 3~15 小时量级的同轨调相交会以几秒真实时间完成；任一方点火/调姿或接近终端时自动停下。
                if (compActivePre && !evaNow && rt.hasComputer && rt.computer.armed
                        && rt.computer.mode == RocketComputer.MODE_DOCK
                        && rt.dockWarpTick != server.getTickCount()) {
                    double dw = tryDockPairCoastWarp(server, data, rt, v);
                    if (dw > 0.0) {
                        rt.autoWarping = true;
                        rt.effectiveWarp = (int) Math.min(50_000_000.0, Math.max(1000.0, dw / 0.05));
                        ffJumped = true;
                        wantWarp = 1;
                    }
                }
                if (rt.hasComputer) {
                    rt.computer.tier = Math.max(RocketComputer.TIER_LV, rt.computerTier);
                    rt.flight.setAtmosphere(PlanetAtmosphere.byDimensionId(rt.flight.centerBody().id()));
                }
                boolean compActive = rt.hasComputer && rt.computer.armed;
                if (rt.hasComputer && !compActive) {
                    // 电脑待机/中断：只刷新解算状态给 HUD（保留「燃料不足，程序中断」状态），不接管物理
                    refreshDockTarget(server, data, rt, v);
                    rt.computer.control(rt.flight, v.spec(), v.rocketKind(), rt.stageMask, rt.compOut);
                }
                double td = 0.0;
                int doneSteps = 0;
                for (int wi = 0; wi < wantWarp; wi++) {
                    // 对接结构（保持对接）禁止程序带入大气层：进入 125 km 下降段即拦截、中止程序并紧急径向抬轨
                    if (compActive && rt.docked && rt.dockEntryGuard == 0 && rt.flight.launched()
                            && rt.flight.centerBody().hasAtmosphere()
                            && rt.flight.altitude() < 125_000.0 && rt.flight.vr() < -1.0) {
                        rt.computer.stop("程序拦截：对接结构未解除对接，禁止进入大气层（已中止程序并紧急抬轨）");
                        rt.dockEntryGuard = 1;
                        rt.autopilot = false;
                        rt.throttle = 100;
                        compActive = false;
                        wantWarp = 1;
                        double rGuard = Math.max(1.0, rt.flight.r());
                        rt.flight.setExternalGuidance(true);
                        rt.flight.setGuidanceDirection(rt.flight.px() / rGuard, rt.flight.py() / rGuard, rt.flight.pz() / rGuard);
                        voidMsg(pilot, "程序拦截：对接结构未解除对接，禁止进入大气层！已中止程序并紧急径向点火抬轨（保持对接）");
                        ServerPlayer dockMate = dockPartnerPlayer(server, data, v, pilot);
                        if (dockMate != null) {
                            voidMsg(dockMate, "程序拦截：对接搭档的程序试图进入大气层 —— 已中止程序并紧急径向点火抬轨（保持对接）");
                        }
                        NewHorizonCore.LOG.info("[Void] 对接结构程序拦截：leader {} 高度 {} km vr {} m/s → 中止程序/紧急抬轨",
                                v.rocketId, String.format(java.util.Locale.ROOT, "%.1f", rt.flight.altitude() / 1000.0),
                                String.format(java.util.Locale.ROOT, "%.1f", rt.flight.vr()));
                    }
                    if (compActive) {
                        refreshDockTarget(server, data, rt, v);
                        rt.computer.control(rt.flight, v.spec(), v.rocketKind(), rt.stageMask, rt.compOut);
                        RocketComputer.Control co = rt.compOut;
                        if (co.dock) {
                            boolean okDock = dockVoidByComputer(server, data, rt, v);
                            rt.computer.stop(okDock ? "对接程序完成：已对接（待机；[G] 解除 · [T] 交换燃料/电量）"
                                    : "对接程序待机：目标状态变化未能对接，请重新执行");
                            rt.flight.setExternalGuidance(false);
                            rt.flight.clearNode();
                            rt.autopilot = false;
                            rt.throttle = 0;
                            rt.pendingPitch = 0;
                            rt.pendingYaw = 0;
                            compActive = false;
                            break;
                        }
                        if (!rt.computer.armed) {
                            // 燃料不足（或对接目标丢失/程序失败）：立即中断并退回玩家手动操作
                            rt.flight.setExternalGuidance(false);
                            rt.flight.clearNode();
                            rt.autopilot = false;
                            rt.throttle = 0;
                            rt.pendingPitch = 0;
                            rt.pendingYaw = 0;
                            if (rt.computer.consumeNoFuelNotice()) {
                                voidMsg(pilot, "燃料不足，程序中断！已退回玩家手动操作；加注燃料后电脑恢复可用，但需重新选择程序");
                                NewHorizonCore.LOG.info("[Void] 火箭 {} 电脑程序因燃料不足中断", v.rocketId);
                            }
                            compActive = false;
                            break;
                        }
                        if (co.jettison) {
                            jettisonNext(pilot, rt, co.jettisonBit);
                        }
                        if (co.capsuleOnly && rt.kind != null && "proton".equalsIgnoreCase(rt.kind)) {
                            rt.flight.setCapsuleOnly(true); // 同时清 payloadOnly（互斥）
                            rt.capsuleOnly = true;
                            v.capsuleOnly = true;
                            rt.payloadOnly = false;
                            v.payloadOnly = false;
                            voidMsg(pilot, "返航地球：抛弃着陆级，返回舱单独再入");
                            NewHorizonCore.LOG.info("[Void] 火箭 {} 抛弃着陆级 → 仅返回舱再入", v.rocketId);
                        }
                        if (co.payloadOnly && rt.kind != null && "proton".equalsIgnoreCase(rt.kind)
                                && !rt.capsuleOnly) {
                            rt.flight.setPayloadOnly(true);
                            rt.payloadOnly = true;
                            v.payloadOnly = true;
                            voidMsg(pilot, "已抛弃三级推进级：仅荷载段（着陆器）继续下降着陆");
                            NewHorizonCore.LOG.info("[Void] 火箭 {} 抛弃三级推进级 → 仅荷载段（着陆器）", v.rocketId);
                        }
                        if (co.setNode) {
                            rt.flight.setNode(co.nodeTime, co.nodeDvP, co.nodeDvN, co.nodeDvR);
                        }
                        rt.flight.setExternalGuidance(co.external);
                        if (co.external) {
                            if (co.usePitchHeading) {
                                rt.flight.setGuidancePitchHeading(co.pitchDeg, co.headingDeg);
                            } else if (co.hasDir) {
                                rt.flight.setGuidanceDirection(co.dx, co.dy, co.dz);
                            }
                        }
                        rt.autopilot = co.autopilot;
                        rt.throttle = Math.max(0, Math.min(100, co.throttle));
                    }
                    // 控制之后：刚装订节点 / 进入关键段 / 刚点火 → 这一步仍按 0.05 s 走完，但本 tick 不再继续加速
                    boolean stopAfter = !warpAllowedNow(rt);
                    rt.flight.step(0.05, rt.stageMask, rt.throttle, rt.autopilot);
                    doneSteps++;
                    // 2026-12-24：目标天体大气/表面下降接近终端转场高度时立刻停止加速，交给下一 tick serviceArrival
                    // 转入目标维度实机下降（避免高倍率一次跨过 1 km/250 m 转场高度直接砸地）。
                    if (compActive && rt.flight.inTargetFrame()) {
                        CelestialBodies.Body tbChk = rt.flight.centerBody();
                        if (tbChk != null && tbChk != CelestialBodies.EARTH
                                && PlanetDefs.get(tbChk.id()) != null
                                && rt.flight.altitude() <= terminalEntryAlt(tbChk)
                                + Math.max(4.0, Math.min(120.0, Math.abs(rt.flight.vr()) * 0.25))) {
                            break;
                        }
                    }
                    double tdk = rt.flight.consumeTouchdown();
                    if (tdk > 0.0) {
                        td = tdk;
                    }
                    if (rt.flight.isEngineBurning()) {
                        rt.warpBlockUntil = Math.max(rt.warpBlockUntil, rt.flight.missionTime() + WARP_BURN_COOLDOWN_S);
                    }
                    if (stopAfter || !warpAllowedNow(rt)) {
                        break;
                    }
                    if (!rt.flight.launched() || rt.flight.shieldBurntOut()) {
                        break;
                    }
                }
                // 展示倍率：被点火/关键阶段中途打断的 tick 显示 ×1（说明此刻已回到实时）。
                // 2026-12-27 修复：解析快进 tick（ffJumped）实际已推进 jump 秒（=jump/0.05 倍），
                // 不能再用 doneSteps/wantWarp（本 tick 只做 1 个 0.05 s 子步）覆盖成 ×1，
                // 否则所有长时间滑行段 HUD 都显示「×1（自动）」，观感就是没有时间加速。
                if (!ffJumped) {
                    rt.effectiveWarp = doneSteps >= wantWarp ? wantWarp : 1;
                }
                if (td > 0.0) {
                    NewHorizonCore.LOG.info("[Void] 火箭 {} 触地 {} m/s（虚空模拟）",
                            v.rocketId, String.format("%.1f", td));
                }
                boolean burn = rt.flight.isEngineBurning();
                double targetHeat = burn ? ENGINE_HOT_K : AMBIENT_K;
                double diff = targetHeat - rt.heatK;
                if (Math.abs(diff) > 1.0E-6) {
                    double step = Math.min(Math.abs(diff),
                            (burn ? HEAT_RATE_K_PER_TICK : COOL_RATE_K_PER_TICK) * Math.max(1, doneSteps));
                    rt.heatK += Math.signum(diff) * step;
                }
                // 热盾烧穿（对接组合体 2.2× 累积）：整组爆炸、杀死驾驶员
                if (rt.flight.shieldBurntOut()) {
                    destroyVoidStack(server, v, "热盾烧穿（对接组合体热盾损伤率更高，需精确控制下降）");
                    continue;
                }
                updateVoidPower(rt, v, rt.flight.missionTime() - tTickStart, pilot);
                v.state = rt.flight.captureState();
                v.stageMask = rt.stageMask;
                v.capsuleOnly = rt.capsuleOnly;
                v.payloadOnly = rt.payloadOnly;
                v.escapeState = rt.escapeState;
                v.escapeTicks = rt.escapeTicks;
                v.throttle = rt.throttle;
                v.autopilot = rt.autopilot;
                v.nodeActive = rt.flight.nodeActive();
                v.nodeTime = rt.flight.nodeTime();
                v.nodeDvP = rt.flight.nodeDvP();
                v.nodeDvN = rt.flight.nodeDvN();
                v.nodeDvR = rt.flight.nodeDvR();
                // follower 同步 leader 运动学（保留自身推进剂/电量/伞）
                if (followerV != null && followerRt != null) {
                    followerRt.flight.syncKinematicsFrom(rt.flight);
                    followerRt.heatK = rt.heatK;
                    followerV.state = followerRt.flight.captureState();
                    followerV.stageMask = followerRt.stageMask;
                    followerV.throttle = 0;
                    followerV.autopilot = false;
                    followerV.dockPartnerVariant = v.variant;
                    followerV.dockPartnerMask = rt.stageMask;
                    ServerPlayer fp = server.getPlayerList().getPlayer(followerV.pilot);
                    if (fp != null) {
                        boolean fburn = false;
                        PacketDistributor.sendToPlayer(fp, VoidVoyagePayload.of(followerRt.entityId, followerV,
                                fburn, 0.0, followerRt.heatK, rt.effectiveWarp, rt.autoWarping));
                        sendComputerState(fp, rt.entityId, rt); // 对接组合体统一看主导方电脑状态
                    }
                }
                // 每 tick 把电脑完整运行态写回航程记录（世界保存/退出重进后仍能继续自动飞行与自动着陆）
                if (rt.computer != null) {
                    v.computerNbt = rt.computer.saveNbt(new net.minecraft.nbt.CompoundTag());
                }
                data.touch();
                PacketDistributor.sendToPlayer(pilot, VoidVoyagePayload.of(rt.entityId, v,
                        burn, rt.flight.nodeRemaining(), rt.heatK, rt.effectiveWarp, rt.autoWarping));
                sendComputerState(pilot, rt.entityId, rt);
                // 2026-12-23 修复（程序/手操通用）：卡门线（99 km）不再直接走「requestLeave 回出发维度」。
                // 旧逻辑在 99 km 就把飞船踢回 originDim（月球发射的即 unbound:moon），没有 LANDING_TARGET，
                // 状态仍是 launched 且服务中心为地球 → 实体在出发维度再次自动入空 → 99 km 又被踢回：
                // 表现为在卡门线附近反复黑屏进出、也看不到 100→45 km 的等离子燃烧动画。
                // 现在统一交给 serviceArrival 的终端转场：在 45 km 触发「转入主世界实机再入」（带燃烧动画与
                // RCS/开伞，程序与手操一致）。这里只保留真正触地/坠落后的兜底离开。
                if (rt.flight.centerBody() == CelestialBodies.EARTH && !rt.flight.launched() && !v.landingRequested) {
                    requestLeave(pilot);
                    if (followerV != null) {
                        ServerPlayer fp = server.getPlayerList().getPlayer(followerV.pilot);
                        if (fp != null) {
                            requestLeave(fp);
                        }
                    }
                }
            }
        }
        maintainEva(server, data);
        checkVoidCollisions(server, data);

        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!VoidDimension.isVoid(p.level())) {
                continue;
            }
            if (p.isDeadOrDying()) {
                continue; // 碰撞击杀后等原版重生流程处理，不驱赶尸体
            }
            VoidVoyageData.Voyage v = data.byPilot(p.getUUID());
            if (v == null) {
                evacToOverworld(p, "虚空航程记录不存在，已送回主世界");
                continue;
            }
            if (!p.isNoGravity()) {
                p.setNoGravity(true);
            }
            if (EVA.contains(p.getUUID())) {
                continue; // EVA 太空行走：自由漂浮，不能被下面的「锁回锚点」逻辑拽回火箭中心（会与火箭卡在一起）
            }
            double dx = p.getX() - VoidDimension.ANCHOR_X;
            double dy = p.getY() - VoidDimension.ANCHOR_Y;
            double dz = p.getZ() - VoidDimension.ANCHOR_Z;
            if (dx * dx + dy * dy + dz * dz > 0.0025 || p.getDeltaMovement().lengthSqr() > 1.0E-6 || p.fallDistance > 0.0F) {
                p.teleportTo(VoidDimension.ANCHOR_X, VoidDimension.ANCHOR_Y, VoidDimension.ANCHOR_Z);
                p.setDeltaMovement(Vec3.ZERO);
                p.fallDistance = 0.0F;
            }
        }
    }

    private static void evacToOverworld(ServerPlayer p, String why) {
        ServerLevel ow = p.getServer().overworld();
        p.teleportTo(ow, p.getX(), Math.max(ow.getSharedSpawnPos().getY() + 1, 80), p.getZ(),
                java.util.Set.of(), p.getYRot(), p.getXRot());
        p.setDeltaMovement(Vec3.ZERO);
        p.fallDistance = 0.0F;
        p.setNoGravity(false);
        PacketDistributor.sendToPlayer(p, VoidVoyagePayload.clear(-1));
        p.sendSystemMessage(Component.literal(why));
        NewHorizonCore.LOG.warn("[Void] 遣返 {}：{}", p.getScoreboardName(), why);
    }
}
