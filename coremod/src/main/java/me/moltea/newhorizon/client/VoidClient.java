package me.moltea.newhorizon.client;

import me.moltea.newhorizon.network.VoidVoyagePayload;
import me.moltea.newhorizon.rocket.LunarFlight;
import me.moltea.newhorizon.rocket.RocketSpec;

/**
 * 客户端虚空表现层状态（三渲二动画层 / 星图 / HUD 的统一数据入口）。
 *
 * <p>进入虚空后服务端每 tick 推进星图记录并通过 {@link VoidVoyagePayload} 推送；
 * 客户端自身的世界实体已冻结，只负责按这份记录画三渲二画面并转发驾驶输入。</p>
 */
public final class VoidClient {

    private VoidClient() {
    }

    /** 当前虚空航程快照（null = 不在虚空表现层）。 */
    private static volatile LunarFlight.State state;
    /** 上一帧快照与到达时刻：用于 60fps 帧间插值，让加速滑行连续平滑（不再 20Hz 一顿一顿/点状跳跃）。 */
    private static volatile LunarFlight.State prevState;
    private static volatile long lastAcceptNanos;
    private static volatile long acceptIntervalNanos = 50_000_000L;
    private static volatile LunarFlight.State interpCache;
    private static volatile long interpCacheNanos;
    private static volatile int rocketEntityId = -1;
    private static volatile String kind = "";
    private static volatile int variant;
    private static volatile int outfitCode;
    private static volatile int tank = 1;
    private static volatile int charge = 0;
    private static volatile int chargeCap = 1;
    private static volatile boolean solarOpen = false;
    /** 质子号已抛弃着陆级、仅返回舱再入态（2026-12-24）。 */
    private static volatile boolean capsuleOnly = false;
    /** 质子号已抛弃三级推进级、仅荷载段（着陆器）态（2026-12-24）。 */
    private static volatile boolean payloadOnly = false;
    private static volatile int escapeState = 0;
    private static volatile int escapeTicks = 0;
    private static volatile double heatK;
    private static volatile boolean burning;
    private static volatile double nodeRem;
    private static volatile int stageMask;
    private static volatile int throttle;
    private static volatile boolean autopilot;
    private static volatile boolean nodeActive;
    private static volatile double nodeTime = -1.0;
    private static volatile double nodeDvP, nodeDvN, nodeDvR;
    private static volatile int dockRole;
    private static volatile int dockPartnerVariant;
    private static volatile int dockPartnerMask;
    private static volatile long frozenGameTime;
    /** 虚空时间加速：当前生效倍率与是否来自电脑自动加速。 */
    private static volatile int warp = 1;
    private static volatile boolean autoWarp;
    /** 燃料种类（0 煤油 RP-1 / 1 氢氧燃料）：决定虚空内尾焰颜色（煤油黄 / 氢氧白）。 */
    private static volatile int fuelType = me.moltea.newhorizon.rocket.RocketFuel.KEROSENE;
    /** 每次收到新快照 +1，渲染层可据此刷新缓存。 */
    private static volatile long revision;
    /** 退出虚空转场桥：服端已 CLEAR，但转场期间暂留最后一份快照继续画面（不冻结，星图时间继续走）。 */
    private static volatile boolean bridging;
    private static volatile long bridgeLastNanos;

    /** 由当前快照构造的只读模拟实例（遥测/预测与主世界同一套 LunarFlight 公式），按快照对象缓存。 */
    private static volatile LunarFlight sim;
    private static volatile LunarFlight.State simFor;

    public static void accept(VoidVoyagePayload p) {
        long now = System.nanoTime();
        if (lastAcceptNanos > 0L) {
            long dt = now - lastAcceptNanos;
            if (dt > 1_000_000L && dt < 1_000_000_000L) {
                acceptIntervalNanos = (long) (acceptIntervalNanos * 0.7 + dt * 0.3); // 平滑包间隔（通常 ~50 ms）
            }
        }
        bridging = false;
        bridgeLastNanos = 0L;
        prevState = state;
        lastAcceptNanos = now;
        interpCache = null;
        state = new LunarFlight.State(p.px(), p.py(), p.pz(), p.vx(), p.vy(), p.vz(),
                p.prop0(), p.prop1(), p.prop2(), p.missionTime(), p.launched(), p.apDone(),
                p.pitchDeg(), p.headingDeg(),
                p.qw(), p.qx(), p.qy(), p.qz(), p.wx(), p.wy(), p.wz(),
                p.chuteDeployed(), p.chuteFill(), p.shieldDamage(),
                p.centerId() == null ? "earth" : p.centerId(), p.gearDeployed());
        rocketEntityId = p.rocketEntityId();
        kind = p.kind() == null ? "" : p.kind();
        variant = p.variant();
        outfitCode = p.outfitCode();
        tank = Math.max(1, p.tank());
        charge = Math.max(0, p.charge());
        chargeCap = Math.max(1, p.chargeCap());
        solarOpen = p.solarOpen();
        capsuleOnly = p.capsuleOnly();
        payloadOnly = p.payloadOnly();
        escapeState = p.escapeState();
        escapeTicks = p.escapeTicks();
        heatK = p.heatK();
        burning = p.burning();
        nodeRem = p.nodeRem();
        stageMask = p.stageMask();
        throttle = p.throttle();
        autopilot = p.autopilot();
        nodeActive = p.nodeActive();
        nodeTime = p.nodeTime();
        nodeDvP = p.nodeDvP();
        nodeDvN = p.nodeDvN();
        nodeDvR = p.nodeDvR();
        dockRole = p.dockRole();
        dockPartnerVariant = p.dockPartnerVariant();
        dockPartnerMask = p.dockPartnerMask();
        frozenGameTime = p.frozenGameTime();
        warp = Math.max(1, p.warp());
        autoWarp = p.autoWarp();
        fuelType = me.moltea.newhorizon.rocket.RocketFuel.clampType(p.fuelType());
        revision++;
    }

    public static void clear() {
        bridging = false;
        bridgeLastNanos = 0L;
        state = null;
        prevState = null;
        interpCache = null;
        lastAcceptNanos = 0L;
        sim = null;
        simFor = null;
        rocketEntityId = -1;
        kind = "";
        variant = 0;
        outfitCode = 0;
        tank = 1;
        charge = 0;
        chargeCap = 1;
        solarOpen = false;
        capsuleOnly = false;
        payloadOnly = false;
        escapeState = 0;
        escapeTicks = 0;
        heatK = 0.0;
        burning = false;
        nodeRem = 0.0;
        stageMask = 0;
        throttle = 0;
        autopilot = false;
        nodeActive = false;
        nodeTime = -1.0;
        nodeDvP = nodeDvN = nodeDvR = 0.0;
        dockRole = 0;
        dockPartnerVariant = 0;
        dockPartnerMask = 0;
        warp = 1;
        autoWarp = false;
        fuelType = me.moltea.newhorizon.rocket.RocketFuel.KEROSENE;
        revision++;
    }

    public static boolean active() {
        return state != null;
    }

    /** 转场桥接管：服端 CLEAR 时保留最后快照（位置/姿态定格在离开瞬间，星图时间继续推进让画面自然呼吸）。 */
    public static void beginBridge() {
        bridging = true;
        bridgeLastNanos = System.nanoTime();
    }

    public static boolean isBridging() {
        return bridging;
    }

    public static void stopBridge() {
        bridging = false;
        bridgeLastNanos = 0L;
    }

    /** 转场桥每 tick：不接服端新包，只推进任务时间（行星自转/星历微动/月相），保持太空画面是活的。 */
    public static void tickBridge() {
        if (!bridging) {
            return;
        }
        LunarFlight.State cur = state;
        if (cur == null) {
            return;
        }
        long now = System.nanoTime();
        if (bridgeLastNanos <= 0L) {
            bridgeLastNanos = now;
            return;
        }
        double dt = Math.min(0.15, (now - bridgeLastNanos) / 1_000_000_000.0);
        if (dt < 0.008) {
            return;
        }
        bridgeLastNanos = now;
        LunarFlight.State next = new LunarFlight.State(
                cur.px(), cur.py(), cur.pz(), cur.vx(), cur.vy(), cur.vz(),
                cur.prop0(), cur.prop1(), cur.prop2(), cur.missionTime() + dt,
                cur.launched(), cur.apDone(), cur.pitchDeg(), cur.headingDeg(),
                cur.qw(), cur.qx(), cur.qy(), cur.qz(), cur.wx(), cur.wy(), cur.wz(),
                cur.chuteDeployed(), cur.chuteFill(), cur.shieldDamage(), cur.centerId(), cur.gearDeployed());
        prevState = cur;
        state = next;
        lastAcceptNanos = now;
        acceptIntervalNanos = Math.max(20_000_000L, (long) (dt * 1_000_000_000.0));
        interpCache = null;
        revision++;
    }

    /**
     * 当前快照（帧间线性插值版）：服务端每 tick（50 ms）推一份，渲染按实际经过时间在上一帧/当前帧间插值，
     * 60fps 下轨迹、火箭位置、速度读数连续变化——时间加速时是「快速连续飞行」而不是一次一次跳点。
     */
    public static LunarFlight.State state() {
        LunarFlight.State cur = state;
        LunarFlight.State prev = prevState;
        if (cur == null) {
            return null;
        }
        if (prev == null || !cur.launched() || !prev.launched()
                || !cur.centerId().equals(prev.centerId())) {
            return cur;
        }
        long now = System.nanoTime();
        LunarFlight.State cached = interpCache;
        if (cached != null && now - interpCacheNanos < 6_000_000L) {
            return cached;
        }
        double f = (now - lastAcceptNanos) / (double) Math.max(10_000_000L, acceptIntervalNanos);
        if (f < 0.0) {
            f = 0.0;
        }
        if (f >= 0.999) {
            return cur;
        }
        LunarFlight.State is = new LunarFlight.State(
                lerp(prev.px(), cur.px(), f), lerp(prev.py(), cur.py(), f), lerp(prev.pz(), cur.pz(), f),
                lerp(prev.vx(), cur.vx(), f), lerp(prev.vy(), cur.vy(), f), lerp(prev.vz(), cur.vz(), f),
                cur.prop0(), cur.prop1(), cur.prop2(),
                lerp(prev.missionTime(), cur.missionTime(), f),
                cur.launched(), cur.apDone(),
                lerpAngle(prev.pitchDeg(), cur.pitchDeg(), f), lerpAngle(prev.headingDeg(), cur.headingDeg(), f),
                lerp(prev.qw(), cur.qw(), f), lerp(prev.qx(), cur.qx(), f),
                lerp(prev.qy(), cur.qy(), f), lerp(prev.qz(), cur.qz(), f),
                lerp(prev.wx(), cur.wx(), f), lerp(prev.wy(), cur.wy(), f), lerp(prev.wz(), cur.wz(), f),
                cur.chuteDeployed(), lerp(prev.chuteFill(), cur.chuteFill(), f),
                lerp(prev.shieldDamage(), cur.shieldDamage(), f), cur.centerId(), cur.gearDeployed());
        interpCache = is;
        interpCacheNanos = now;
        return is;
    }

    private static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }

    private static double lerpAngle(double a, double b, double t) {
        double d = ((b - a) % 360.0 + 540.0) % 360.0 - 180.0;
        return a + d * t;
    }

    public static int rocketEntityId() {
        return rocketEntityId;
    }

    public static String kind() {
        return kind;
    }

    public static int variant() {
        return variant;
    }

    public static int outfitCode() {
        return outfitCode;
    }

    public static int tank() {
        return tank;
    }

    public static int charge() {
        return charge;
    }

    public static int chargeCap() {
        return Math.max(1, chargeCap);
    }

    public static boolean capsuleOnly() {
        return capsuleOnly;
    }

    /** 紧急逃逸状态：0=无 1=逃逸弹射中 2=已抛塔仅返回舱。 */
    public static int escapeState() {
        return escapeState;
    }

    /** 逃逸弹射剩余 tick（5 秒 = 100 tick）。 */
    public static int escapeTicks() {
        return escapeTicks;
    }

    public static boolean payloadOnly() {
        return payloadOnly;
    }

    public static boolean solarOpen() {
        return solarOpen;
    }

    public static double heatK() {
        return heatK;
    }

    /** 再入大气等离子体强度 0..1（由当前快照实时推导：相对自转大气的速度 × 指数大气密度）。 */
    public static double reentryPlasma() {
        return LunarFlight.reentryPlasma(state);
    }

    public static boolean burning() {
        return burning;
    }

    public static double nodeRem() {
        return nodeRem;
    }

    public static int stageMask() {
        return stageMask;
    }

    public static int throttle() {
        return throttle;
    }

    public static boolean autopilot() {
        return autopilot;
    }

    public static boolean nodeActive() {
        return nodeActive;
    }

    public static double nodeTime() {
        return nodeTime;
    }

    public static double nodeDvP() {
        return nodeDvP;
    }

    public static double nodeDvN() {
        return nodeDvN;
    }

    public static double nodeDvR() {
        return nodeDvR;
    }

    public static int dockRole() {
        return dockRole;
    }

    public static int dockPartnerVariant() {
        return dockPartnerVariant;
    }

    public static int dockPartnerMask() {
        return dockPartnerMask;
    }

    public static long frozenGameTime() {
        return frozenGameTime;
    }

    public static long revision() {
        return revision;
    }

    /** 当前生效的时间加速倍率（虚空内；1 = 实时）。 */
    /** 燃料种类（0 煤油 RP-1 / 1 氢氧燃料）。 */
    public static int fuelType() {
        return fuelType;
    }

    public static int warp() {
        return warp;
    }

    /** 当前时间加速是否由飞行电脑自动触发。 */
    public static boolean autoWarp() {
        return autoWarp;
    }

    /** 按当前星图记录构造独立的飞行模拟实例（只读快照；同快照复用同一实例）。 */
    public static LunarFlight simulation() {
        LunarFlight.State s = state;
        if (s == null) {
            return null;
        }
        if (sim == null || simFor != s) {
            sim = "proton".equalsIgnoreCase(kind)
                    ? LunarFlight.fromState(s, RocketSpec.PROTON)
                    : LunarFlight.fromState(s, RocketSpec.LUNAR);
            simFor = s;
        }
        return sim;
    }
}
