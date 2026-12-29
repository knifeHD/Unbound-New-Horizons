package me.moltea.newhorizon.rocket;

import java.util.List;
import java.util.UUID;

import net.minecraft.nbt.CompoundTag;

/**
 * 「自动驾驶火箭电脑」模块的制导/解算核心（2026-12-22）——纯 Java 无 Minecraft 依赖，主世界实体与虚空航程共用同一套。
 *
 * <p>功能（用户需求）：安装该模块后禁用玩家手动操纵，玩家只按 1~6 选择：</p>
 * <ol>
 *   <li>入轨（复用现有 AP：重力转弯 + 200 km 远地点圆化）；</li>
 *   <li>坐标点对点抵达：从起飞打弹道到目标经纬度（关机时机按预测落点 = 目标），或从 200 km 在轨离轨制动 +
 *       再入动力着陆到目标；</li>
 *   <li>目的地星球：从地面先入轨或从在轨直接等待转移窗口，霍曼/拼接圆锥转移点火（Δv 取自
 *       {@link TrajectoryCalculator#transfer}）；</li>
 *   <li>切换「从起飞直接抵达 / 从入轨开始」；</li>
 *   <li>星图选目标 / 输入坐标（客户端界面 → 服务端写配置）；</li>
 *   <li>执行 / 停止：执行前实时解算 Δv 是否足够，不够直接禀报「无法抵达」并拒绝执行。</li>
 * </ol>
 *
 * <p>制导使用 {@link LunarFlight#setExternalGuidance(boolean)} 直接给姿态方向与油门（不经过内置 AP），
 * 自动分级：逃逸塔 ≥1.2 km 抛、整流罩 ≥45 km 抛、当前推进级烧完立即抛。</p>
 */
public final class RocketComputer {

    // ── 模式 ─────────────────────────────────────────────────────────────
    public static final int MODE_NONE = 0;
    public static final int MODE_ORBIT = 1;
    public static final int MODE_COORD = 2;
    public static final int MODE_PLANET = 3;
    /** 对接程序（2026-12-22 用户定稿）：在星图选另一架玩家飞行器，同星球附近自主交会对接（LV/HV 均支持）。 */
    public static final int MODE_DOCK = 4;
    /** 返航地球：目标天体表面/轨道 → 上升入环 → 返回地球注入 → 滑行 → 地球卡门线实机再入。 */
    public static final int MODE_RETURN = 5;

    // ── 状态码 ───────────────────────────────────────────────────────────
    public static final int ST_STANDBY = 0;
    public static final int ST_RUNNING = 1;
    public static final int ST_DONE = 2;
    public static final int ST_CANNOT = 3;
    public static final int ST_FAILED = 4;
    /** 超出 LV 级电脑内存/算力范围（目标超出地月空间）：显示「超出内存，无法计算」。 */
    public static final int ST_OOM = 5;
    /** 燃料不足，程序中断（退回玩家手动操作；加注后复位为待机，需重新选择程序）。 */
    public static final int ST_NOFUEL = 6;

    /** 短距对接的快速 Δv 估算范围（m）：≤200 km 沿用近距闭环与简化 Δv 估算；更远改走多圈 Lambert 远距轨道交会规划。 */
    public static final double DOCK_PROGRAM_MAX_DIST_M = 200_000.0;
    /**
     * 2026-12-26：远距轨道交会（多圈 Lambert）交给近距闭环的切换距离（m）。
     * 60 km 内交给原有闭环对接律完成最后进近/停靠（已离线验证 50 km 内可靠）。
     */
    public static final double DOCK_TERMINAL_RANGE_M = 60_000.0;
    /** 远程交会制导解算周期（s）：滑行时 1.0 s，点火/调姿时 0.2 s。 */
    private static final double DOCK_GUIDE_DT_COAST = 1.0;
    private static final double DOCK_GUIDE_DT_BURN = 0.2;
    /** 双机同步快进滑行的单次最大跳秒（s，见 VoidService 对接协同快进）。 */
    public static final double DOCK_WARP_MAX_JUMP_S = 600.0;
    /** 对接程序最终停靠距离（m）：小于对接判定的 80 m 上限，留出姿态对齐漂移余量。 */
    public static final double DOCK_STANDOFF_M = 34.0;

    /** 月面 100 km 轨道返回地球的转移注入 Δv（Apollo TEI 量级 ≈1.03 km/s）。 */
    public static final double MOON_RETURN_DV = 1_030.0;

    /** 电脑等级：LV（短途/地月空间，最远月球）；HV（当前所有星球均可计算）。 */
    public static final int TIER_LV = 0;
    public static final int TIER_HV = 1;

    public static final String[] TARGET_PLANETS = {"moon", "mars", "venus", "mercury", "ceres",
            "jupiter", "io", "europa", "saturn", "enceladus", "titan", "uranus", "miranda",
            "neptune", "triton", "pluto", "charon"};

    // ── 持久配置（实体 NBT / 虚空运行时）────────────────────────────────────
    public int mode = MODE_NONE;
    public boolean fromOrbit = false;
    public double targetLat = 0.0;
    public double targetLon = 0.0;
    public String targetId = "moon";
    public int statusCode = ST_STANDBY;
    public String statusMsg = "待机：按 1 入轨 / 2 坐标点对点 / 3 目的地星球";
    public double reqDv = 0.0;
    public double availDv = 0.0;
    /** 是否已武装（执行中）。 */
    public boolean armed = false;
    /** 电脑等级（0=LV，1=HV；由实体模块/虚空航程记录设置）。 */
    public int tier = TIER_LV;
    /** 当前火箭型号 id（lunar/proton）与变体（质子号 0=火星载荷 / 1=金星载荷）：每次控制/解算前由实体/虚空运行时同步。 */
    public transient String rocketKindId = "";
    public transient int rocketVariant = 0;
    /** 对接程序目标：另一架玩家飞行器的 UUID 与驾驶员名。 */
    public UUID dockTargetRocketId;
    public String dockTargetName = "";
    /** 运行态：目标实时状态（每子步由主世界实体 / 虚空运行时刷新；不存档）。 */
    public transient LunarFlight.State dockTargetState;
    public transient RocketKind dockTargetKind = RocketKind.PROTON;
    public transient int dockTargetMask;
    // ── 2026-12-26：远距轨道交会（多圈 Lambert）运行态（transient：读档/切维后按当前状态自动重规划）──
    public transient boolean dockPlanValid = false;
    /** 计划到达时刻（本方 missionTime，s）。 */
    public transient double dockArrT = -1.0;
    public transient int dockPlanRevs = 0;
    public transient double dockPlanTof = 0.0;
    public transient double dockPlanDv = 0.0;
    /** evaluate() 规划结果缓存（未执行时 HUD 每 tick 查询，避免每 tick 重复规划）。 */
    public transient boolean dockEvalDone = false;
    public transient double dockEvalT = -1.0e30;
    public transient boolean dockEvalFeasible = false;
    public transient double dockEvalNeedDv = 0.0;
    public transient double dockEvalEta = 0.0;
    public transient int dockEvalRevs = 0;
    public transient String dockEvalReason = "";
    /** 远程交会制导：当前解算出的「所需速度」与解算时刻。 */
    public transient boolean dockGuideValid = false;
    public transient double dockGuideT = -1.0e30;
    public transient double dockGuideVx = 0.0, dockGuideVy = 0.0, dockGuideVz = 0.0;
    /** 当前解算对应的到达时速度匹配 Δv（用于剩余 Δv 安全检查）。 */
    public transient double dockGuideDv2 = 0.0;
    /** 分支参考速度（上一次所需速度/计划出发速度），用于多圈解分支连续性。 */
    public transient double dockRefVx = 0.0, dockRefVy = 0.0, dockRefVz = 0.0;
    /** 当前是否处于纯滑行段（远程交会未点火/未调姿）——VoidService 双机同步快进条件。 */
    public transient boolean dockCoasting = false;
    public transient boolean dockWasBurning = false;
    /** 远距交会一次修正点火的状态（滞回）：dockBurnActive / 固定点火方向。 */
    public transient boolean dockBurnActive = false;
    public transient double dockFarDirX = 0.0, dockFarDirY = 0.0, dockFarDirZ = 0.0;
    /** 平滑限速的指令姿态方向是否已初始化。 */
    public transient boolean dockCmdValid = false;
    /** 双向对接程序协同：本方为被动方（另一方主动交会停靠），只保持滑行不开火（由 VoidService 每 tick 设置）。 */
    public transient boolean dockPassive = false;
    /** 远程制导连续解算失败计数（达到阈值触发重新规划）。 */
    public transient int dockGuideMiss = 0;
    /** 2026-12-26：短脉冲修正点火状态机（0=滑行/解算，1=调姿对准，2=点火中）。 */
    public transient int dockShot = 0;
    public transient double dockShotDirX = 0.0, dockShotDirY = 0.0, dockShotDirZ = 0.0;
    /** 本次脉冲还需施加的 Δv（m/s）。 */
    public transient double dockShotRemain = 0.0;
    /** 规划到达点（惯性系位置，供椭圆跟踪律使用）与到达时速度匹配余量估计。 */
    public transient double dockArrX = 0.0, dockArrY = 0.0, dockArrZ = 0.0;
    public transient double dockPlanDv2 = 0.0;
    /** 实际状态与规划转移椭圆标称状态的位置/速度偏差（供双机同步快进安全门控）。 */
    public transient double dockNomPosErr = 0.0;
    public transient double dockNomVelErr = 0.0;
    /** 规划转移椭圆的出发点状态（r0, v0 与时刻），用于外推标称轨道速度做多圈解分支参考。 */
    public transient double dockNomT0 = 0.0;
    public transient double dockNomRX = 0.0, dockNomRY = 0.0, dockNomRZ = 0.0;
    public transient double dockNomVX = 0.0, dockNomVY = 0.0, dockNomVZ = 0.0;
    /** 燃料中断提示只弹一次（调用方 consume 后清零）。 */
    private transient boolean noFuelNotice;
    /** 执行前可行性：完成当前任务预计需程序工作秒数；当前剩余可用电量秒数（<0 = 调用方未提供，不检查电量）。 */
    public double reqPowerSec = 0.0;
    public transient double availPowerSec = -1.0;

    // ── 运行态（按飞行状态可重算；虚空/主世界切换时随 copy 一起带过去）──────────
    public int phase = 0;
    public double phaseT = 0.0;
    public double nodeSentT = -1.0;
    public double launchHeading = 90.0;
    /** 最近一次触地前的地固经纬度（LunarFlight 触地后会清零 missionTime，lonDeg 会跳变，先缓存）。 */
    public double lastLat = 0.0;
    public double lastLon = 0.0;
    /** 触地前一 tick 的速度（m/s），用于判断是否软着陆成功。 */
    public double lastSpeed = 0.0;
    /** 自适应记忆：本次转移目标比能（J/kg）与是否已锁定转移轨道（中断/重选后从实际状态恢复）。 */
    public transient double transferEpsTarget = Double.NaN;
    public transient boolean transferLocked = false;
    /** 行星际转移：实际注入完成时刻/计划抵达目标时刻（任务时秒）与下一次中途修正时刻；中途修正目标速度。 */
    public transient double injStartT = 0.0;
    public transient double injArrivalT = -1.0;
    public transient double nextCorrT = -1.0;
    public transient boolean corrPending = false;
    public transient double corrTvx = 0.0, corrTvy = 0.0, corrTvz = 0.0;
    /** 返航：计划返回注入点火任务时刻（s）；以及返航注入后计划抵达地球时刻。 */
    public transient double retBurnAt = -1.0;
    /** 返航窗口临近后是否已锁定 rhat_b 点火时刻（避免每 tick 追逐缓慢转动的目标方向导致永不收敛）。 */
    public transient boolean retAligned = false;
    /** 月球 TEI：锁定点火时刻时求出的目标月心速度向量（有限点火按该向量闭环，保证出射 v∞ 真正指向地球返航方向）。 */
    public transient double retTvx = 0.0, retTvy = 0.0, retTvz = 0.0;
    public transient boolean retTvValid = false;
    public transient double retDirX = 0.0, retDirY = 0.0, retDirZ = 1.0;
    /** 月球 TEI 实际使用的月心双曲余速（扣除月球 SOI 边界势能后的真 v∞）。 */
    public transient double retVinf = 0.0;
    public transient double retArrivalT = -1.0;
    /** 抵达段子状态（同一 phase 内细分：滑行 / 点火 / 圆化 / 离轨 / 动力下降）。 */
    public int subPhase = 0;
    /** 动力下降已进入末端垂直制动段（锁存：避免高速下坠时反复在「自由落体/点火」间抖动）。 */
    public transient boolean terminalBrake = false;
    /** 已触地（抵达段完成；VoidService 据此发起离开虚空并在目标维度落地）。 */
    public boolean landedFlag = false;
    /**
     * 返航上升 phase1 滑行锁存（2026-12-27）：一旦把远地点抬到停泊高度以上（带余量）并熄火滑行，
     * 在远地点因高层大气阻力略微下降时继续滑行，不要立刻重新点火——否则会在阈值附近
     * 反复开关引擎（油门每 1~2 秒切一次）并把时间加速冷却一直重置，卡在大气层里出不去。
     */
    private boolean retCoast = false;
    /** 返航上升 phase1 圆化锁存：一旦接近/到达远地点开始圆化，持续到入环完成（避免圆化油门与滑行状态互踢）。 */
    private boolean circLatch = false;

    /** 已转入目标星球维度实机下降（applyTerminalLanding 置位）：大气星球在此才开始点火动力下降。 */
    public transient boolean realSurfaceDescent = false;
    /** 触地落点（目标中心坐标系经纬度，转目标维度坐标用）。 */
    public double landingLat = 0.0;
    public double landingLon = 0.0;
    /** 目标停泊轨道高度（m）。 */
    public static final double ARRIVAL_PARK_ALT_M = 100_000.0;
    /** 月球引力影响球半径（m，真实值约 66,100 km）。 */
    public static final double MOON_SOI_M = 66_100_000.0;
    public transient double lastApoAlt = -1.0;
    public transient double lastPeriAlt = -1.0;
    public transient double lastStatusT = -1.0;

    public RocketComputer copy() {
        RocketComputer c = new RocketComputer();
        c.copyFrom(this);
        return c;
    }

    /**
     * 存档/切维持久化（2026-12-23）：主世界实体与虚空航程都完整保存程序运行态，
     * 读档/切维后电脑继续执行（不再一读档 armed=false 把自动着陆变成手动下坠）。
     */
    public CompoundTag saveNbt(CompoundTag t) {
        if (t == null) {
            t = new CompoundTag();
        }
        t.putInt("mode", mode);
        t.putBoolean("fromOrbit", fromOrbit);
        t.putDouble("targetLat", targetLat);
        t.putDouble("targetLon", targetLon);
        t.putString("targetId", targetId == null ? "moon" : targetId);
        t.putInt("statusCode", statusCode);
        t.putString("statusMsg", statusMsg == null ? "" : statusMsg);
        t.putDouble("reqDv", reqDv);
        t.putDouble("availDv", availDv);
        t.putBoolean("armed", armed);
        t.putInt("tier", tier);
        t.putInt("phase", phase);
        t.putInt("subPhase", subPhase);
        t.putBoolean("landedFlag", landedFlag);
        t.putDouble("landingLat", landingLat);
        t.putDouble("landingLon", landingLon);
        t.putDouble("phaseT", phaseT);
        t.putDouble("nodeSentT", nodeSentT);
        t.putDouble("launchHeading", launchHeading);
        t.putDouble("lastLat", lastLat);
        t.putDouble("lastLon", lastLon);
        t.putDouble("lastSpeed", lastSpeed);
        t.putDouble("transferEpsTarget", Double.isNaN(transferEpsTarget) ? Double.NaN : transferEpsTarget);
        t.putBoolean("transferLocked", transferLocked);
        t.putDouble("injStartT", injStartT);
        t.putDouble("injArrivalT", injArrivalT);
        t.putDouble("nextCorrT", nextCorrT);
        t.putBoolean("corrPending", corrPending);
        t.putDouble("corrTvx", corrTvx);
        t.putDouble("corrTvy", corrTvy);
        t.putDouble("corrTvz", corrTvz);
        t.putDouble("retBurnAt", retBurnAt);
        t.putBoolean("retAligned", retAligned);
        t.putDouble("retTvx", retTvx);
        t.putDouble("retTvy", retTvy);
        t.putDouble("retTvz", retTvz);
        t.putBoolean("retTvValid", retTvValid);
        t.putDouble("retDirX", retDirX);
        t.putDouble("retDirY", retDirY);
        t.putDouble("retDirZ", retDirZ);
        t.putDouble("retVinf", retVinf);
        t.putDouble("retArrivalT", retArrivalT);
        t.putBoolean("terminalBrake", terminalBrake);
        t.putBoolean("realSurfaceDescent", realSurfaceDescent);
        if (dockTargetRocketId != null) {
            t.putString("dockTargetRocketId", dockTargetRocketId.toString());
        }
        t.putString("dockTargetName", dockTargetName == null ? "" : dockTargetName);
        return t;
    }

    public void loadNbt(CompoundTag t) {
        if (t == null || !t.contains("mode")) {
            return;
        }
        mode = t.getInt("mode");
        fromOrbit = t.getBoolean("fromOrbit");
        targetLat = t.getDouble("targetLat");
        targetLon = t.getDouble("targetLon");
        targetId = t.contains("targetId") ? t.getString("targetId") : "moon";
        statusCode = t.getInt("statusCode");
        statusMsg = t.getString("statusMsg");
        reqDv = t.getDouble("reqDv");
        availDv = t.getDouble("availDv");
        armed = t.getBoolean("armed");
        tier = t.getInt("tier");
        phase = t.getInt("phase");
        subPhase = t.getInt("subPhase");
        landedFlag = t.getBoolean("landedFlag");
        landingLat = t.getDouble("landingLat");
        landingLon = t.getDouble("landingLon");
        phaseT = t.getDouble("phaseT");
        nodeSentT = t.contains("nodeSentT") ? t.getDouble("nodeSentT") : -1.0;
        launchHeading = t.contains("launchHeading") ? t.getDouble("launchHeading") : 90.0;
        lastLat = t.getDouble("lastLat");
        lastLon = t.getDouble("lastLon");
        lastSpeed = t.getDouble("lastSpeed");
        transferEpsTarget = t.contains("transferEpsTarget") ? t.getDouble("transferEpsTarget") : Double.NaN;
        transferLocked = t.getBoolean("transferLocked");
        injStartT = t.getDouble("injStartT");
        injArrivalT = t.getDouble("injArrivalT");
        nextCorrT = t.getDouble("nextCorrT");
        corrPending = t.getBoolean("corrPending");
        corrTvx = t.getDouble("corrTvx");
        corrTvy = t.getDouble("corrTvy");
        corrTvz = t.getDouble("corrTvz");
        retBurnAt = t.getDouble("retBurnAt");
        retAligned = t.getBoolean("retAligned");
        retTvx = t.getDouble("retTvx");
        retTvy = t.getDouble("retTvy");
        retTvz = t.getDouble("retTvz");
        retTvValid = t.getBoolean("retTvValid");
        retDirX = t.contains("retDirX") ? t.getDouble("retDirX") : 0.0;
        retDirY = t.contains("retDirY") ? t.getDouble("retDirY") : 0.0;
        retDirZ = t.contains("retDirZ") ? t.getDouble("retDirZ") : 1.0;
        retVinf = t.getDouble("retVinf");
        retArrivalT = t.getDouble("retArrivalT");
        terminalBrake = t.getBoolean("terminalBrake");
        realSurfaceDescent = t.getBoolean("realSurfaceDescent");
        if (t.contains("dockTargetRocketId")) {
            try {
                dockTargetRocketId = UUID.fromString(t.getString("dockTargetRocketId"));
            } catch (Throwable ignored) {
                dockTargetRocketId = null;
            }
        }
        dockTargetName = t.getString("dockTargetName");
    }

    public void copyFrom(RocketComputer o) {
        if (o == null) {
            return;
        }
        mode = o.mode;
        fromOrbit = o.fromOrbit;
        targetLat = o.targetLat;
        targetLon = o.targetLon;
        targetId = o.targetId == null ? "moon" : o.targetId;
        statusCode = o.statusCode;
        statusMsg = o.statusMsg == null ? "" : o.statusMsg;
        reqDv = o.reqDv;
        availDv = o.availDv;
        armed = o.armed;
        phase = o.phase;
        subPhase = o.subPhase;
        landedFlag = o.landedFlag;
        landingLat = o.landingLat;
        landingLon = o.landingLon;
        phaseT = o.phaseT;
        nodeSentT = o.nodeSentT;
        terminalBrake = o.terminalBrake;
        injStartT = o.injStartT;
        injArrivalT = o.injArrivalT;
        nextCorrT = o.nextCorrT;
        corrPending = o.corrPending;
        corrTvx = o.corrTvx;
        corrTvy = o.corrTvy;
        corrTvz = o.corrTvz;
        retBurnAt = o.retBurnAt;
        retAligned = o.retAligned;
        retArrivalT = o.retArrivalT;
        launchHeading = o.launchHeading;
        lastLat = o.lastLat;
        lastLon = o.lastLon;
        lastSpeed = o.lastSpeed;
        tier = o.tier;
        dockTargetRocketId = o.dockTargetRocketId;
        dockTargetName = o.dockTargetName == null ? "" : o.dockTargetName;
        noFuelNotice = false;
    }

    public String tierName() {
        return tier == TIER_HV ? "HV" : "LV";
    }

    /** 当前电脑等级是否能驱动该型号火箭：质子号程序电脑必须 HV 级及以上（LV 级不可安装/使用）。 */
    public boolean tierUsableFor(RocketSpec spec) {
        return spec != RocketSpec.PROTON || tier >= TIER_HV;
    }

    /** 目标是否在本级电脑的可计算范围内：LV 仅地月空间（最远月球）；HV 当前所有星球都可以。 */
    public boolean tierAllowsBody(CelestialBodies.Body body) {
        if (body == null) {
            return false;
        }
        if (tier == TIER_HV) {
            return true;
        }
        return body == CelestialBodies.MOON;
    }

    /**
     * 程序电脑可执行的目标限制（2026-12-23 用户设定）：
     * 现役登月火箭/质子号标准配置最多支持月球、金星、火星；水星、谷神星及外太阳系需要新发动机/燃料/更高 Δv。
     * 玩家手动飞行仍受同一套 N 体物理控制，理论上可在途中加注燃料尝试更远目标；程序电脑不执行中途加油的远程任务。
     */
    public static boolean programReachAllowed(RocketSpec spec, CelestialBodies.Body body) {
        return body == CelestialBodies.MOON || body == CelestialBodies.VENUS || body == CelestialBodies.MARS;
    }

    /** 火星载荷（质子号 variant=0）未做金星大气防热，程序禁止前往金星；强行手操进入金星大气会过热解体。 */
    public boolean marsPayloadBlockedTo(CelestialBodies.Body target) {
        return target == CelestialBodies.VENUS && "proton".equalsIgnoreCase(rocketKindId) && rocketVariant == 0;
    }

    /** 修改任务配置时调用：停止执行并回到待机重新解算。 */
    public void resetRun(String msg) {
        armed = false;
        phase = 0;
        subPhase = 0;
        landedFlag = false;
        phaseT = 0.0;
        nodeSentT = -1.0;
        transferEpsTarget = Double.NaN;
        transferLocked = false;
        injArrivalT = -1.0;
        nextCorrT = -1.0;
        corrPending = false;
        retBurnAt = -1.0;
        retAligned = false;
        retArrivalT = -1.0;
        lastApoAlt = -1.0;
        lastPeriAlt = -1.0;
        dockPlanValid = false;
        dockArrT = -1.0;
        dockPlanRevs = 0;
        dockPlanTof = 0.0;
        dockPlanDv = 0.0;
        dockGuideValid = false;
        dockGuideT = -1.0e30;
        dockGuideDv2 = 0.0;
        dockCoasting = false;
        dockWasBurning = false;
        dockBurnActive = false;
        dockCmdValid = false;
        dockShot = 0;
        dockShotRemain = 0.0;
        dockEvalDone = false;
        dockEvalT = -1.0e30;
        statusCode = ST_STANDBY;
        statusMsg = msg;
        retCoast = false;
        circLatch = false;
    }

    /** 由外部操作（按钮/命令）切换配置。 */
    public void selectMode(int m) {
        if (m < MODE_ORBIT || m > MODE_RETURN) {
            return;
        }
        mode = m;
        dockTargetRocketId = null;
        dockTargetName = "";
        resetRun(mode == MODE_ORBIT ? "已选：入轨（200 km 圆轨道）"
                : mode == MODE_COORD ? "已选：坐标点对点抵达（打开星图选点或输入坐标）"
                : mode == MODE_RETURN ? "已选：返航地球（从目标天体起飞 → 地球再入）"
                : "已选：目的地星球（打开星图选择目标星球）");
    }

    public void toggleFromOrbit() {
        fromOrbit = !fromOrbit;
        resetRun("起点已切换：" + (fromOrbit ? "从入轨开始" : "从起飞直接抵达"));
    }

    public void setCoordTarget(double lat, double lon) {
        mode = MODE_COORD;
        targetLat = clamp(lat, -89.0, 89.0);
        targetLon = wrap180(lon);
        resetRun(String.format("已选坐标目标：纬度 %.2f° 经度 %.2f°（%s）",
                targetLat, targetLon, fromOrbit ? "从入轨开始" : "从起飞直接抵达"));
    }

    public void setPlanetTarget(String id) {
        if (id == null) {
            return;
        }
        if ("earth".equalsIgnoreCase(id) || "hub".equalsIgnoreCase(id) || "overworld".equalsIgnoreCase(id)) {
            selectReturnMode();
            return;
        }
        for (String p : TARGET_PLANETS) {
            if (p.equalsIgnoreCase(id)) {
                targetId = p;
                mode = MODE_PLANET;
                resetRun("已选目的地：" + bodyZh(p) + "（" + (fromOrbit ? "从入轨开始" : "从起飞直接抵达") + "）");
                return;
            }
        }
    }

    /** 选择「对接程序」：必须有已通过星图选好的对接目标；未选目标返回 false。 */
    public boolean selectDockMode() {
        if (dockTargetRocketId == null) {
            return false;
        }
        mode = MODE_DOCK;
        String nm = dockTargetName == null || dockTargetName.isEmpty() ? "目标飞行器" : dockTargetName;
        resetRun("已选：对接程序（目标 " + nm + "；按 6 执行，自动规划轨道交会并停靠，Δv 足够即可启动）");
        return true;
    }

    /** 选择「返航地球」程序（目标天体表面/轨道起飞 → 环天体停泊 → 返回地球注入 → 卡门线实机再入）。 */
    public void selectReturnMode() {
        mode = MODE_RETURN;
        dockTargetRocketId = null;
        dockTargetName = "";
        resetRun("已选：返航地球（从当前天体起飞/脱离轨道 → 返回地球再入；按 6 执行）");
    }

    /** 星图选定另一架玩家飞行器作为对接目标（LV/HV 均支持）。 */
    public boolean selectDockTarget(UUID rocketId, String pilotName) {
        if (rocketId == null) {
            return false;
        }
        dockTargetRocketId = rocketId;
        dockTargetName = pilotName == null ? "" : pilotName;
        mode = MODE_DOCK;
        resetRun("已选对接目标：" + (dockTargetName.isEmpty() ? "玩家飞行器" : dockTargetName)
                + "（同星球附近按 6 执行对接程序）");
        return true;
    }

    /** 加注后：若此前是「燃料不足，程序中断」，复位全部程序状态（从零开始，玩家需重新选择程序）。 */
    public boolean resetAfterRefuelIfNeeded() {
        if (statusCode != ST_NOFUEL) {
            return false;
        }
        mode = MODE_NONE;
        dockTargetRocketId = null;
        dockTargetName = "";
        armed = false;
        phase = 0;
        phaseT = 0.0;
        nodeSentT = -1.0;
        statusCode = ST_STANDBY;
        statusMsg = "燃料已补充：电脑程序已复位，请重新选择程序";
        noFuelNotice = false;
        return true;
    }

    /** 取走一次「燃料不足，程序中断」即时提示（每个中断只返回一次 true）。 */
    public boolean consumeNoFuelNotice() {
        boolean v = noFuelNotice;
        noFuelNotice = false;
        return v;
    }

    /** 尝试执行：先解算，Δv 不够则禀报无法抵达并保持待机；足够则进入执行态。 */
    public boolean tryArm(LunarFlight flight, RocketSpec spec, int stageMask) {
        subPhase = 0;
        landedFlag = false;
        evaluate(flight, spec, stageMask);
        if (mode == MODE_NONE) {
            statusCode = ST_STANDBY;
            statusMsg = "请先按 1/2/3 选择任务";
            return false;
        }
        if (statusCode == ST_CANNOT || statusCode == ST_OOM) {
            armed = false;
            return false;
        }
        armed = true;
        phase = 0;
        phaseT = flight.missionTime();
        nodeSentT = -1.0;
        statusCode = ST_RUNNING;
        statusMsg = "执行中：" + modeName();
        return true;
    }

    public void stop(String msg) {
        armed = false;
        phase = 0;
        nodeSentT = -1.0;
        dockPlanValid = false;
        dockArrT = -1.0;
        dockGuideValid = false;
        dockCoasting = false;
        dockWasBurning = false;
        dockBurnActive = false;
        dockCmdValid = false;
        dockShot = 0;
        dockShotRemain = 0.0;
        dockEvalDone = false;
        statusCode = ST_STANDBY;
        statusMsg = msg;
    }

    public String modeName() {
        return switch (mode) {
            case MODE_ORBIT -> "入轨";
            case MODE_COORD -> "坐标点对点";
            case MODE_PLANET -> "目的地星球";
            case MODE_DOCK -> "对接程序";
            case MODE_RETURN -> "返航地球";
            default -> "未选择";
        };
    }

    public static String bodyZh(String id) {
        CelestialBodies.Body b = CelestialBodies.byPlanetId(id);
        return b == null ? id : b.zhName();
    }

    // ── 可行性实时解算 ─────────────────────────────────────────────────────

    /** 从当前状态入轨到 200 km 圆轨道的大致 Δv 需求（与离线标定一致：地面起飞约 8900 m/s）。 */
    public static double orbitNeed(LunarFlight f) {
        LunarFlight.Orbit o = f.orbit();
        if (o.bound && o.periAlt >= 180_000.0 && o.apoAlt <= 230_000.0 && Math.abs(f.vr()) < 250.0) {
            return 0.0;
        }
        if (f.altitude() < 70_000.0) {
            return 8_900.0;
        }
        double vc = Math.sqrt(LunarFlight.MU_EARTH / (LunarFlight.R_EARTH + 200_000.0));
        return Math.max(0.0, vc + 250.0 - f.speed());
    }

    /** 地球表面两点大圆中心角（度）。 */
    public static double centralAngleDeg(double lat1, double lon1, double lat2, double lon2) {
        double p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2);
        double dl = Math.toRadians(wrap180(lon2 - lon1));
        double c = Math.sin(p1) * Math.sin(p2) + Math.cos(p1) * Math.cos(p2) * Math.cos(dl);
        return Math.toDegrees(Math.acos(clamp(c, -1.0, 1.0)));
    }

    /**
     * 解析二体弹道落点（不含大气阻力）：{@code {latDeg, lonDeg(相对发射点, 地固), 到落点秒}}
     * 或 null（当前轨道近地点在地面以上、或已落地）。用于坐标点对点的关机/离轨时机判定。
     */
    public static double[] impactOf(LunarFlight f) {
        double rx = f.px(), ry = f.py(), rz = f.pz();
        double vx = f.vx(), vy = f.vy(), vz = f.vz();
        double r0 = Math.sqrt(rx * rx + ry * ry + rz * rz);
        if (r0 <= LunarFlight.R_EARTH) {
            return null;
        }
        double hx = ry * vz - rz * vy, hy = rz * vx - rx * vz, hz = rx * vy - ry * vx;
        double h2 = hx * hx + hy * hy + hz * hz;
        double h = Math.sqrt(h2);
        if (h < 1.0) {
            return null;
        }
        double mu = LunarFlight.MU_EARTH;
        double p = h2 / mu;
        double cx = vy * hz - vz * hy, cy = vz * hx - vx * hz, cz = vx * hy - vy * hx;
        double ex = cx / mu - rx / r0, ey = cy / mu - ry / r0, ez = cz / mu - rz / r0;
        double e = Math.sqrt(ex * ex + ey * ey + ez * ez);
        if (e < 1.0E-6) {
            return null; // 圆轨道
        }
        double val = (p / LunarFlight.R_EARTH - 1.0) / e;
        if (val < -1.0 || val > 1.0) {
            return null; // 不与地面相交（近地点在地面以上）
        }
        double nuHit = 2.0 * Math.PI - Math.acos(clamp(val, -1.0, 1.0)); // 下降段撞地点
        double pxh = ex / e, pyh = ey / e, pzh = ez / e;
        double hxh = hx / h, hyh = hy / h, hzh = hz / h;
        double qx = hyh * pzh - hzh * pyh, qy = hzh * pxh - hxh * pzh, qz = hxh * pyh - hyh * pxh;
        // 当前位置真近点角
        double rpx = rx * pxh + ry * pyh + rz * pzh;
        double rqx = rx * qx + ry * qy + rz * qz;
        double nu0 = Math.atan2(rqx, rpx);
        if (nu0 < 0.0) {
            nu0 += 2.0 * Math.PI;
        }
        double dnu = nuHit - nu0;
        if (dnu < 0.0) {
            dnu += 2.0 * Math.PI;
        }
        // 若当前已在下降段高度内，认为立即撞击
        double energy = 0.5 * (vx * vx + vy * vy + vz * vz) - mu / r0;
        if (energy >= -1.0E-6) {
            return null; // 双曲线逃逸
        }
        double a = -mu / (2.0 * energy);
        double n = Math.sqrt(mu / (a * a * a));
        double E0 = 2.0 * Math.atan2(Math.sqrt(1.0 - e) * Math.sin(nu0 * 0.5), Math.sqrt(1.0 + e) * Math.cos(nu0 * 0.5));
        double EH = 2.0 * Math.atan2(Math.sqrt(1.0 - e) * Math.sin(nuHit * 0.5), Math.sqrt(1.0 + e) * Math.cos(nuHit * 0.5));
        if (EH < 0.0) {
            EH += 2.0 * Math.PI;
        }
        double M0 = E0 - e * Math.sin(E0), MH = EH - e * Math.sin(EH);
        double dM = MH - M0;
        if (dM < 0.0) {
            dM += 2.0 * Math.PI;
        }
        double dt = dM / Math.max(n, 1.0E-12);
        double cosN = Math.cos(nuHit), sinN = Math.sin(nuHit);
        double ix = LunarFlight.R_EARTH * (cosN * pxh + sinN * qx);
        double iy = LunarFlight.R_EARTH * (cosN * pyh + sinN * qy);
        double iz = LunarFlight.R_EARTH * (cosN * pzh + sinN * qz);
        double lat = Math.toDegrees(Math.asin(clamp(iy / LunarFlight.R_EARTH, -1.0, 1.0)));
        double lon = wrap180(Math.toDegrees(Math.atan2(ix, iz) - LunarFlight.OMEGA_EARTH * (f.missionTime() + dt)));
        return new double[]{lat, lon, dt};
    }

    /** 从点 1 指向点 2 的初始大圆航向（KSP 口径：0=北 90=东）。 */
    public static double bearingDeg(double lat1, double lon1, double lat2, double lon2) {
        double p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2);
        double dl = Math.toRadians(wrap180(lon2 - lon1));
        double y = Math.sin(dl) * Math.cos(p2);
        double x = Math.cos(p1) * Math.sin(p2) - Math.sin(p1) * Math.cos(p2) * Math.cos(dl);
        if (Math.abs(x) < 1.0E-9 && Math.abs(y) < 1.0E-9) {
            return 90.0;
        }
        return norm360(Math.toDegrees(Math.atan2(y, x)));
    }

    /** 大气层弹道最优发射速度（能量最优弧，Δ=中心角弧度）：v = sqrt(2 μ s /(R(1+s)))，s=sin(Δ/2)。 */
    public static double ballisticLaunchSpeed(double deltaDeg) {
        double d = Math.toRadians(clamp(Math.abs(deltaDeg), 0.0, 179.0));
        double s = Math.sin(d * 0.5);
        return Math.sqrt(2.0 * LunarFlight.MU_EARTH * s / (LunarFlight.R_EARTH * (1.0 + s)));
    }

    /** 实时解算当前配置能否抵达（Δv 余量、等价信息写入 reqDv/availDv/statusMsg/statusCode）。 */
    /** 可行性解算（对外入口）：先算 Δv/任务状态，再叠加「电量是否撑得起本次任务」拦截。 */
    public void evaluate(LunarFlight f, RocketSpec spec, int stageMask) {
        if (armed) {
            return; // 执行中由 control 更新状态
        }
        evaluateBody(f, spec, stageMask);
        double needSec = estimatePowerNeedSec(f, spec, stageMask);
        reqPowerSec = needSec;
        if (statusCode == ST_STANDBY && availPowerSec >= 0.0 && needSec > availPowerSec) {
            statusCode = ST_CANNOT;
            statusMsg = String.format(java.util.Locale.ROOT,
                    "拦截：电量不足 —— 本次程序任务预计需工作 ≈%s，当前剩余电量仅可支撑 ≈%s（请先充电/加装电池模块或太阳能板）",
                    fmtDuration(needSec), fmtDuration(availPowerSec));
        } else if (statusCode == ST_STANDBY && availPowerSec >= 0.0) {
            // 2026-12-26 修复：电量后缀每 tick 都会追加一次，旧实现直接 statusMsg = statusMsg + 后缀，
            // 在 MODE_NONE（或任何未重置 statusMsg 的路径）下无限累积，超过网络包 512 字符上限后
            // 客户端同步 ComputerStatePayload 编码失败 → 玩家被踢“连接丢失”。
            // 追加前先剥掉旧的电量后缀，保证始终只保留一份。
            String base = statusMsg == null ? "" : statusMsg;
            int suffix = base.indexOf(" ｜ 电量可用 ≈");
            if (suffix >= 0) {
                base = base.substring(0, suffix);
            }
            statusMsg = base + String.format(java.util.Locale.ROOT, " ｜ 电量可用 ≈%s", fmtDuration(availPowerSec));
        }
    }

    private static String fmtDuration(double sec) {
        if (!(sec > 0.0)) {
            return "0 秒";
        }
        if (sec < 3600.0) {
            return String.format(java.util.Locale.ROOT, "%.0f 分钟", Math.max(1.0, sec / 60.0));
        }
        if (sec < 2.0 * 86_400.0) {
            return String.format(java.util.Locale.ROOT, "%.1f 小时", sec / 3600.0);
        }
        return String.format(java.util.Locale.ROOT, "%.1f 天", sec / 86_400.0);
    }

    /**
     * 完成当前所选程序预计需要的电脑工作时间（秒）——全部由当前实时状态/轨道动力学现算，不写固定脚本：
     * 点火时间 = Δv / 当前可用推力加速度；滑行时间取当前轨道周期/待机窗口/转移时间（星历实时求解）。
     */
    private double estimatePowerNeedSec(LunarFlight f, RocketSpec spec, int stageMask) {
        try {
            double aMax = Math.max(0.05, maxThrustAccel(f, spec, stageMask));
            double periods = 1.0;
            LunarFlight.Orbit orb = f.orbit();
            double orbitPeriod = orb.bound && orb.periodSec > 1.0 ? orb.periodSec : 0.0;
            switch (mode) {
                case MODE_ORBIT: {
                    double dv = orbitNeed(f);
                    double tBurn = dv / aMax;
                    double coast = (orb.bound && Double.isFinite(orb.timeToApoSec)) ? Math.max(0.0, orb.timeToApoSec) : 0.0;
                    return (tBurn + coast) * 1.35 + orbitPeriod;
                }
                case MODE_COORD: {
                    double dv = reqDv > 0.0 ? reqDv : orbitNeed(f);
                    double tBurn = dv / aMax;
                    double tFly = 0.0;
                    try {
                        double[] imp = impactOf(f);
                        if (imp != null && imp.length >= 3 && imp[2] > 0.0) {
                            tFly = imp[2];
                        }
                    } catch (Throwable ignored) {
                    }
                    if (tFly <= 0.0) {
                        double tp0 = f.timeToPeriapsisSec();
                        tFly = orbitPeriod + (orb.bound && Double.isFinite(tp0) ? Math.max(0.0, tp0) : 0.0);
                    }
                    return (tBurn + tFly) * 1.25;
                }
                case MODE_DOCK: {
                    // 实时交会时间：按当前距离/相对速度与当前可用加速度做 bang-bang 估算 + 姿态对准时间（按当前实际姿态差）
                    double dist = 10_000.0;
                    double rel = 0.0;
                    double attSec = 0.0;
                    if (dockTargetState != null) {
                        LunarFlight.State own = f.captureState();
                        dist = Math.max(0.0, Docking.distance(own, dockTargetState));
                        rel = Docking.relativeSpeed(own, dockTargetState);
                        double[] ownNose = f.attitude().noseInertial();
                        double[] q = VoidFlightFrame.attitudeQuat(dockTargetState);
                        double[] R = RocketAttitude.rotMatrix(q[0], q[1], q[2], q[3]);
                        double dotN = Math.max(-1.0, Math.min(1.0,
                                ownNose[0] * R[2] + ownNose[1] * R[5] + ownNose[2] * R[8]));
                        double angDeg = Math.toDegrees(Math.acos(dotN));
                        double rate = Math.max(0.1, Math.min(LunarFlight.PITCH_RATE_DEG_S, LunarFlight.YAW_RATE_DEG_S));
                        attSec = angDeg / rate / 0.45; // 姿态通道不是每步都满偏，按当前响应比例折算
                    }
                    double tTransfer = 2.0 * Math.sqrt(Math.max(0.0, dist) / aMax) + rel / aMax;
                    return (tTransfer + attSec) * 1.5;
                }
                case MODE_RETURN: {
                    CelestialBodies.Body home = f.centerBody();
                    double mu = f.mu();
                    double R = f.bodyRadius();
                    if (home == CelestialBodies.EARTH) {
                        double eta = Math.max(0.0, earthEntryEtaSec(f));
                        double dv = reqDv > 0.0 ? reqDv : 0.0;
                        double tBurn = dv / aMax;
                        double alt = Math.max(0.0, f.altitude());
                        double g = mu / Math.max(1.0, (R + alt) * (R + alt));
                        double tFall = Math.sqrt(2.0 * alt / Math.max(0.01, g));
                        return (eta + tBurn + tFall * 2.0) * 1.25;
                    }
                    double parkAlt = home == CelestialBodies.MOON ? 100_000.0 : 150_000.0;
                    TrajectoryCalculator.SurfaceLeg leg = TrajectoryCalculator.surfaceLeg(home, parkAlt);
                    double depDv;
                    try {
                        depDv = TrajectoryCalculator.transfer(home, CelestialBodies.EARTH, parkAlt, 200_000.0).departureDv();
                    } catch (Throwable t) {
                        depDv = Math.max(0.0, reqDv);
                    }
                    boolean inOrbit = f.launched() && orb.bound && orb.periAlt > 30_000.0;
                    double dv = (inOrbit ? 0.0 : leg.launchDv()) + depDv;
                    double tBurn = dv / aMax;
                    double wait = Math.max(0.0, returnWindowSeconds(f, home));
                    double tf = 5.0 * 86_400.0;
                    try {
                        tf = TrajectoryCalculator.transfer(home, CelestialBodies.EARTH, parkAlt, 200_000.0).transferSeconds();
                    } catch (Throwable ignored) {
                    }
                    double gEarth = LunarFlight.MU_EARTH / (LunarFlight.R_EARTH * LunarFlight.R_EARTH);
                    double tEntry = 2.0 * Math.sqrt(2.0 * LunarFlight.ATM_TOP / gEarth);
                    double coastNeed = inOrbit ? Math.max(0.0, orb.periodSec) : 0.0;
                    return (tBurn + wait + coastNeed + tf + tEntry) * 1.15;
                }
                case MODE_PLANET: {
                    CelestialBodies.Body body = CelestialBodies.byPlanetId(targetId);
                    if (body == null || body == CelestialBodies.EARTH) {
                        return 0.0;
                    }
                    CelestialBodies.Body nav = primaryOf(body);
                    if (nav == null || nav == CelestialBodies.EARTH) {
                        return 0.0;
                    }
                    TrajectoryCalculator.TransferPlan tr = TrajectoryCalculator.transfer(CelestialBodies.EARTH, nav,
                            200_000.0, TrajectoryCalculator.defaultParkingAlt(nav));
                    double wait = 0.0;
                    if (f.launched()) {
                        try {
                            wait = Math.max(0.0, secondsToPlanetWindow(f, body, tr));
                        } catch (Throwable ignored) {
                        }
                    }
                    double dvGround = orbitNeed(f) > 0.0 ? orbitNeed(f) : 0.0;
                    double dvOps = tr.departureDv() + tr.captureDv();
                    double tBurn = (dvGround + dvOps) / aMax;
                    double gT = body.mu() / (body.radius() * body.radius());
                    double tDescent = 2.0 * Math.sqrt(2.0 * LunarFlight.ATM_TOP / Math.max(0.01, gT));
                    double dive = (f.launched() && orb.bound) ? Math.max(0.0, orb.periodSec) : 0.0;
                    return (tBurn + wait + dive + tr.transferSeconds() + tDescent) * 1.15;
                }
                default:
                    return 0.0;
            }
        } catch (Throwable t) {
            return 0.0;
        }
    }

    /**
     * 分级角色 Δv 可行性（2026-12-24 用户定稿「不管 LV 还是 HV，计算都随机应变；氢氧真空比冲更高会明显剩油，
     * 程序会把仍有余油但角色已完成的箱级直接抛弃」）：
     * <ul>
     *   <li>按真实剩余推进剂（玩家燃料可能多可能少）逐级算「本级能提供的 Δv」；</li>
     *   <li>每个箱级只承担它的任务角色：超出本级角色的 Δv 会在抛级时随余油丢弃、不再计入后面级；
     *       本级不足的缺口按顺序结转到下一级补；</li>
     *   <li>最后一级仍不够 → 直接拦截（ST_CANNOT）。</li>
     * </ul>
     */
    private static double carriedShortfall(double need, double stageDv) {
        return Math.max(0.0, need - Math.max(0.0, stageDv));
    }

    /** 登月任务的按级角色核算（质子号：一级入轨 / 二级地月转移 / 三级荷载环月捕获+下降+上升+返回；登月火箭：一级入轨+转移 / 二级捕获+下降+上升+返回 / 三级返回舱）。 */
    private void evalMoonMission(LunarFlight f, RocketSpec spec, int stageMask, double avail,
                                 double orbitNeed, double tli, double loi, double desc, double asc, double tei) {
        double dv1 = f.dvStage(0, stageMask);
        double dv2 = f.dvStage(1, stageMask);
        double dv3 = f.dvStage(2, stageMask);
        double needOne;
        double needRound;
        String roleDetail;
        if (spec == RocketSpec.PROTON) {
            double rem1 = carriedShortfall(orbitNeed, dv1);
            double rem2 = carriedShortfall(rem1 + tli, dv2);
            needOne = rem2 + loi + desc;
            needRound = needOne + asc + tei;
            roleDetail = String.format(java.util.Locale.ROOT,
                    "分级角色：一级入轨 %.0f（可提供 %.0f）→ 二级地月转移 %.0f（可提供 %.0f）→ 三级荷载环月捕获 %.0f + 下降 %.0f + 上升 %.0f + 返回 %.0f（可提供 %.0f）",
                    orbitNeed, dv1, tli + rem1, dv2, loi, desc, asc, tei, dv3);
        } else {
            double rem1 = carriedShortfall(orbitNeed + tli, dv1);
            needOne = rem1 + loi + desc;
            needRound = needOne + asc + tei;
            roleDetail = String.format(java.util.Locale.ROOT,
                    "分级角色：一级入轨+转移 %.0f（可提供 %.0f）→ 二级环月捕获 %.0f + 下降 %.0f + 上升 %.0f + 返回 %.0f（二/三级可提供 %.0f）",
                    orbitNeed + tli, dv1, loi, desc, asc, tei, dv2 + dv3);
        }
        boolean okRound = (spec == RocketSpec.PROTON ? dv3 : dv2 + dv3) + 50.0 >= needRound;
        boolean okOne = (spec == RocketSpec.PROTON ? dv3 : dv2 + dv3) + 50.0 >= needOne;
        if (okRound) {
            reqDv = needRound;
            statusCode = ST_STANDBY;
            statusMsg = String.format(java.util.Locale.ROOT,
                    "可抵达（登月并返回）：%s；剩余 Δv %.0f m/s", roleDetail, avail);
        } else if (okOne) {
            reqDv = needOne;
            statusCode = ST_STANDBY;
            statusMsg = String.format(java.util.Locale.ROOT,
                    "可单程登月（无法返回）：%s；单程需 %.0f，剩余 Δv %.0f m/s",
                    roleDetail, needOne, avail);
        } else {
            reqDv = needRound;
            statusCode = ST_CANNOT;
            statusMsg = String.format(java.util.Locale.ROOT,
                    "拦截：登月 Δv 不足（%s；三级/后续级需 %.0f，剩余 Δv %.0f m/s）",
                    roleDetail, needOne, avail);
        }
    }

    /** 其他星球按级角色核算：质子号 一级入轨 / 二级转移+捕获+下降着陆 / 三级上升+返回注入+再入；登月火箭 一级入轨+出发 / 二级捕获+下降+上升+返回+再入。 */
    private void evalOtherMission(LunarFlight f, RocketSpec spec, int stageMask, double avail, String zhName,
                                  double orbitNeed, double dep, double cap, double descent,
                                  double ascent, double returnInject, double earthEntry) {
        double dv1 = f.dvStage(0, stageMask);
        double dv2 = f.dvStage(1, stageMask);
        double dv3 = f.dvStage(2, stageMask);
        double needOne;
        double needRound;
        String roleDetail;
        if (spec == RocketSpec.PROTON) {
            double rem1 = carriedShortfall(orbitNeed, dv1);
            double rem2 = carriedShortfall(rem1 + dep + cap + descent, dv2);
            needOne = rem2;
            needRound = rem2 + ascent + returnInject + earthEntry;
            roleDetail = String.format(java.util.Locale.ROOT,
                    "分级角色：一级入轨 %.0f（可提供 %.0f）→ 二级转移 %.0f + 捕获 %.0f + 下降 %.0f（可提供 %.0f）→ 三级上升 %.0f + 返回注入 %.0f + 再入 %.0f（可提供 %.0f）",
                    orbitNeed, dv1, dep, cap, descent, dv2, ascent, returnInject, earthEntry, dv3);
        } else {
            double rem1 = carriedShortfall(orbitNeed + dep, dv1);
            double restOne = cap + descent;
            double restRound = restOne + ascent + returnInject + earthEntry;
            needOne = rem1 + restOne;
            needRound = rem1 + restRound;
            roleDetail = String.format(java.util.Locale.ROOT,
                    "分级角色：一级入轨+出发 %.0f（可提供 %.0f）→ 二级捕获 %.0f + 下降 %.0f + 上升 %.0f + 返回 %.0f + 再入 %.0f（二/三级可提供 %.0f）",
                    orbitNeed + dep, dv1, cap, descent, ascent, returnInject, earthEntry, dv2 + dv3);
        }
        boolean okRound = spec == RocketSpec.PROTON ? dv3 + 50.0 >= needRound : (dv2 + dv3) + 50.0 >= needRound;
        boolean internalRound = needRound <= avail + 50.0;
        boolean okOne = spec == RocketSpec.PROTON ? dv3 + 50.0 >= needOne : (dv2 + dv3) + 50.0 >= needOne;
        if (okRound && internalRound) {
            reqDv = needRound;
            statusCode = ST_STANDBY;
            statusMsg = String.format(java.util.Locale.ROOT,
                    "可抵达（%s往返）：%s；剩余 Δv %.0f m/s", zhName, roleDetail, avail);
        } else if (okOne) {
            reqDv = needOne;
            statusCode = ST_STANDBY;
            statusMsg = String.format(java.util.Locale.ROOT,
                    "可单程抵达%s（无法返回）：%s；单程需 %.0f，剩余 Δv %.0f m/s",
                    zhName, roleDetail, needOne, avail);
        } else {
            reqDv = needRound;
            statusCode = ST_CANNOT;
            statusMsg = String.format(java.util.Locale.ROOT,
                    "无法抵达/拦截：%s Δv 不足（%s；剩余 Δv %.0f m/s）", zhName, roleDetail, avail);
        }
    }

    private void evaluateBody(LunarFlight f, RocketSpec spec, int stageMask) {
        if (armed) {
            return; // 执行中由 control 更新状态
        }
        if (!tierUsableFor(spec)) {
            reqDv = 0.0;
            statusCode = ST_CANNOT;
            statusMsg = "拦截：质子号必须使用 HV 级程序电脑——LV 级程序电脑不可安装在质子号上，请更换 HV 级电脑模块";
            return;
        }
        double avail = f.dvTotal(stageMask);
        availDv = avail;
        switch (mode) {
            case MODE_NONE -> {
                // 2026-12-26 修复：未选程序时也必须每帧重置状态文本（旧代码漏了 case 0，
                // 导致 evaluate() 在旧文本上不断追加电量后缀）。
                statusCode = ST_STANDBY;
                statusMsg = "待机：按 1 入轨 / 2 坐标点对点 / 3 目的地星球";
            }
            case MODE_ORBIT -> {
                double need = orbitNeed(f);
                reqDv = need;
                if (need <= avail + 50.0) {
                    statusCode = ST_STANDBY;
                    statusMsg = String.format("可执行：入轨 ≈%.0f m/s，剩余 Δv %.0f m/s（按 6 执行）", need, avail);
                } else {
                    statusCode = ST_CANNOT;
                    statusMsg = String.format("无法抵达：入轨 Δv 不足（需 ≈%.0f，剩余 %.0f m/s）", need, avail);
                }
            }
            case MODE_COORD -> {
                double curLat = f.latDeg(), curLon = f.lonDeg();
                double delta = centralAngleDeg(curLat, curLon, targetLat, targetLon);
                if (fromOrbit) {
                    double orbNeed = orbitNeed(f);
                    // 从入轨开始：先入轨（若尚未在轨）+ 离轨制动命中（再入段按弹道命中目标）
                    double need = orbNeed + 280.0;
                    reqDv = need;
                    if (need <= avail + 50.0) {
                        statusCode = ST_STANDBY;
                        statusMsg = String.format("可抵达：%s200 km 轨道离轨命中目标坐标（需 ≈%.0f m/s，剩余 Δv %.0f m/s）",
                                orbNeed > 150.0 ? "先入轨再" : "从", need, avail);
                    } else {
                        statusCode = ST_CANNOT;
                        statusMsg = String.format("无法抵达：Δv 不足（需 ≈%.0f，剩余 %.0f m/s）——先入轨再离轨命中", need, avail);
                    }
                    return;
                }
                double v = ballisticLaunchSpeed(delta);
                // 起飞弹道 Δv + 终端反推制动 Δv + 重力/姿态余量（离线 5°/8°/9° 射程验证后标定）
                double need = v * 1.15 + v * 1.05 + 300.0;
                reqDv = need;
                double rangeKm = delta * Math.PI / 180.0 * LunarFlight.R_EARTH / 1000.0;
                String extra = String.format("射程 %.0f km，弹道 %.0f m/s + 反推制动", rangeKm, v);
                final double V_MAX_SOFT = 3_100.0;
                if (v > V_MAX_SOFT) {
                    statusCode = ST_CANNOT;
                    statusMsg = String.format("无法抵达：目标过远（弹道速度 %.0f > %.0f m/s 上限），终端反推推力不足以安全着陆（%s）", v, V_MAX_SOFT, extra);
                } else if (need <= avail + 50.0) {
                    statusCode = ST_STANDBY;
                    statusMsg = String.format("可抵达：%s，需 ≈%.0f m/s，剩余 Δv %.0f m/s", extra, need, avail);
                } else {
                    statusCode = ST_CANNOT;
                    statusMsg = String.format("无法抵达：Δv 不足（需 ≈%.0f，剩余 %.0f m/s）——%s", need, avail, extra);
                }
            }
            case MODE_DOCK -> {
                if (dockTargetRocketId == null) {
                    reqDv = 0.0;
                    statusCode = ST_CANNOT;
                    statusMsg = "无法对接：请先在星图（按 5）选择另一架玩家飞行器作为对接目标";
                    return;
                }
                String tName = dockTargetName == null || dockTargetName.isEmpty() ? "目标飞行器" : dockTargetName;
                if (!(spec == RocketSpec.PROTON) || dockTargetKind != RocketKind.PROTON) {
                    reqDv = 0.0;
                    statusCode = ST_CANNOT;
                    statusMsg = "无法对接：只有带对接口的质子号可以对接（登月火箭没有对接口）";
                    return;
                }
                LunarFlight.State ts = dockTargetState;
                if (ts == null) {
                    reqDv = 0.0;
                    statusCode = ST_CANNOT;
                    statusMsg = "无法对接：目标 " + tName + " 不在线/不在同一区域（需双方都在同一星球附近的太空中）";
                    return;
                }
                LunarFlight.State own = f.captureState();
                double dist = Docking.distance(own, ts);
                double rel = Docking.relativeSpeed(own, ts);
                if (!own.launched() || !ts.launched()) {
                    reqDv = 0.0;
                    statusCode = ST_CANNOT;
                    statusMsg = "无法对接：双方都必须已升空入轨（对接程序负责在轨交会，不负责起飞）";
                    return;
                }
                if (dist > DOCK_PROGRAM_MAX_DIST_M) {
                    // 2026-12-26：取消 200 km 硬上限 —— 远距改由多圈 Lambert 规划真实轨道交会，
                    // 只要存在不撞天体的安全交会轨道且所需 Δv 足够即可启动对接程序。
                    double reserve = dockReserveDv(avail);
                    if (!dockEvalDone || Math.abs(f.missionTime() - dockEvalT) > 1.0) {
                        OrbitalRendezvous.Plan p = OrbitalRendezvous.plan(f, ts, avail, reserve);
                        dockEvalDone = true;
                        dockEvalT = f.missionTime();
                        dockEvalFeasible = p.feasible;
                        if (p.feasible) {
                            dockEvalNeedDv = p.needDv;
                            dockEvalEta = p.tof;
                            dockEvalRevs = p.sol.revs;
                            dockEvalReason = "";
                        } else {
                            dockEvalNeedDv = p.minNeedDv;
                            dockEvalEta = 0.0;
                            dockEvalRevs = 0;
                            dockEvalReason = p.reason == null ? "" : p.reason;
                        }
                    }
                    if (dockEvalFeasible) {
                        reqDv = dockEvalNeedDv;
                        statusCode = ST_STANDBY;
                        statusMsg = String.format(java.util.Locale.ROOT,
                                "可对接（远程轨道交会）：目标 %s · 相距 %.1f km · 需 Δv ≈%.0f m/s（%d 圈转移，预计 %s后接触）· 剩余 Δv %.0f m/s（按 6 执行）",
                                tName, dist / 1000.0, dockEvalNeedDv, dockEvalRevs, fmtEta(dockEvalEta), avail);
                    } else if (Double.isFinite(dockEvalNeedDv)) {
                        reqDv = 0.0;
                        statusCode = ST_CANNOT;
                        statusMsg = String.format(java.util.Locale.ROOT,
                                "无法抵达：轨道交会 Δv 不足（最省方案需 ≈%.0f m/s，剩余 %.0f m/s）", dockEvalNeedDv, avail);
                    } else {
                        reqDv = 0.0;
                        statusCode = ST_CANNOT;
                        statusMsg = "无法对接：" + (dockEvalReason.isEmpty() ? "当前轨道无法建立安全交会轨道" : dockEvalReason);
                    }
                    return;
                }
                // 近距（≤200 km）：实时 Δv 需求：相对速度修正 + 距离交会往返制动（2*sqrt(a·d)）+ 终端姿态余量
                double aMaxDock = Math.max(0.05, maxThrustAccel(f, spec, stageMask));
                double dockDist = Math.max(0.0, dist - DOCK_STANDOFF_M);
                double need = (rel * 1.6 + 2.0 * Math.sqrt(aMaxDock * dockDist) * 1.25) * 1.02;
                reqDv = need;
                if (avail < need) {
                    statusCode = ST_CANNOT;
                    statusMsg = String.format(java.util.Locale.ROOT,
                            "无法抵达：对接 Δv 不足（需 ≈%.0f，剩余 %.0f m/s）", need, avail);
                    return;
                }
                statusCode = ST_STANDBY;
                statusMsg = String.format(java.util.Locale.ROOT,
                        "可对接：目标 %s · 相距 %.1f km · 相对速度 %.1f m/s · 实时需 Δv ≈%.0f m/s · 剩余 Δv %.0f m/s（按 6 执行）",
                        tName, dist / 1000.0, rel, need, avail);
            }
            case MODE_RETURN -> {
                CelestialBodies.Body home = f.centerBody();
                if (home == CelestialBodies.EARTH) {
                    if (!f.launched()) {
                        reqDv = 0.0;
                        statusCode = ST_CANNOT;
                        statusMsg = "无法返航：火箭已在地球表面";
                        return;
                    }
                    LunarFlight.Orbit o0 = f.orbit();
                    double need = 0.0;
                    if (f.altitude() > LunarFlight.KARMAN_ALT_M) {
                        boolean goodCorridor = Double.isFinite(o0.periAlt) && o0.periAlt <= 60_000.0
                                && o0.periAlt > -f.bodyRadius() * 0.9;
                        if (!goodCorridor) {
                            double r0 = Math.max(1.0, f.r());
                            double v0 = Math.max(1.0, f.speed());
                            double ux0 = f.px() / r0, uy0 = f.py() / r0, uz0 = f.pz() / r0;
                            double cosG = (f.vx() * ux0 + f.vy() * uy0 + f.vz() * uz0) / v0;
                            double vDes = speedForPerigee(r0, cosG, LunarFlight.MU_EARTH, LunarFlight.R_EARTH, 20_000.0, v0);
                            if (vDes > 0.0) {
                                need = Math.abs(vDes - v0);
                            }
                        }
                    }
                    reqDv = need;
                    if (need <= avail) {
                        statusCode = ST_STANDBY;
                        statusMsg = String.format(java.util.Locale.ROOT,
                                "可执行：在地球轨道/中心系 → 自动选择非海洋平坦落点再入降落（离轨/走廊修正 ≈%.0f m/s，剩余 Δv %.0f m/s；按 6 执行）",
                                need, avail);
                    } else {
                        statusCode = ST_CANNOT;
                        statusMsg = String.format(java.util.Locale.ROOT,
                                "拦截：返航 Δv 不足（按当前轨道实时解算离轨/走廊修正需 ≈%.0f m/s，剩余 %.0f m/s）", need, avail);
                    }
                    return;
                }
                double parkAlt = home == CelestialBodies.MOON ? 100_000.0 : 150_000.0;
                TrajectoryCalculator.SurfaceLeg leg = TrajectoryCalculator.surfaceLeg(home, parkAlt);
                double retInj;
                if (home == CelestialBodies.MOON) {
                    retInj = MOON_RETURN_DV * 0.85;
                } else {
                    try {
                        retInj = TrajectoryCalculator.transfer(home, CelestialBodies.EARTH, parkAlt, 200_000.0).departureDv();
                    } catch (Throwable t) {
                        retInj = 3_200.0;
                    }
                }
                LunarFlight.Orbit oh = f.orbit();
                boolean inHomeOrbit = f.launched() && oh.bound && oh.periAlt > 30_000.0;
                double ascendNeed = inHomeOrbit ? 0.0 : leg.launchDv();
                double need = (ascendNeed + retInj) * 1.02;
                if (spec == RocketSpec.PROTON) {
                    // 质子号分级角色：上升段可先用二级（若还在位），入环后按余量/角色抛离；进入返回注入必须由三级（着陆级/返回器）承担。
                    // 三级不足则直接拦截（余油二级不会带着去返回注入——那只会白白增加死重）。
                    double dv2 = f.dvStage(1, stageMask);
                    double dv3 = f.dvStage(2, stageMask);
                    double carried = carriedShortfall(ascendNeed, dv2);
                    need = (carried + retInj) * 1.02;
                    reqDv = need;
                    if (dv3 + 50.0 >= need) {
                        statusCode = ST_STANDBY;
                        statusMsg = String.format(java.util.Locale.ROOT,
                                "可返航地球：%s%s + 返回注入 %.0f（二级可分担上升 %.0f、三级需 %.0f m/s）≈ %.0f m/s；剩余 Δv %.0f m/s（自动选非海洋平坦落点，按 6 执行）",
                                home.zhName(), inHomeOrbit ? "已在轨（免上升）" : String.format(java.util.Locale.ROOT, "上升 %.0f", leg.launchDv()),
                                retInj, Math.min(dv2, ascendNeed), (carried + retInj) * 1.02, need, dv3);
                    } else {
                        statusCode = ST_CANNOT;
                        statusMsg = String.format(java.util.Locale.ROOT,
                                "拦截：返航地球 Δv 不足（三级需 ≈%.0f：补上升 %.0f + 返回注入 %.0f；三级可提供 %.0f m/s）",
                                need, carried, retInj, dv3);
                    }
                } else if (need <= avail) {
                    statusCode = ST_STANDBY;
                    statusMsg = String.format(java.util.Locale.ROOT,
                            "可返航地球：%s%s + 返回注入 %.0f ≈ %.0f m/s；剩余 Δv %.0f m/s（自动选非海洋平坦落点，按 6 执行）",
                            home.zhName(), inHomeOrbit ? "已在轨（免上升）" : String.format(java.util.Locale.ROOT, "上升 %.0f", leg.launchDv()),
                            retInj, need, avail);
                } else {
                    statusCode = ST_CANNOT;
                    statusMsg = String.format(java.util.Locale.ROOT,
                            "拦截：返航地球 Δv 不足（需 ≈%.0f，剩余 %.0f m/s）", need, avail);
                }
            }
            case MODE_PLANET -> {
                CelestialBodies.Body body = CelestialBodies.byPlanetId(targetId);
                if (body == null || body == CelestialBodies.EARTH) {
                    statusCode = ST_CANNOT;
                    statusMsg = "无法抵达：目标星球无效";
                    return;
                }
                if (!tierAllowsBody(body)) {
                    reqDv = 0.0;
                    statusCode = ST_OOM;
                    statusMsg = String.format("超出内存，无法计算：目标 %s 超出 %s 级电脑容量（仅支持短途/地月空间，最远月球；远航请更换 HV 级电脑）",
                            body.zhName(), tierName());
                    return;
                }
                if (marsPayloadBlockedTo(body)) {
                    reqDv = 0.0;
                    statusCode = ST_CANNOT;
                    statusMsg = "程序拦截：本火箭是质子号火星载荷，未配备金星大气防热/着陆设备，不能前往金星；"
                            + "强行手操进入金星大气会在燃烧中过热解体（请换装金星载荷）";
                    return;
                }
                if (!programReachAllowed(spec, body)) {
                    reqDv = 0.0;
                    statusCode = ST_CANNOT;
                    statusMsg = String.format("无法抵达：%s 超出本火箭程序航程（现役配置仅支持月球/金星/火星）；"
                            + "需要新的发动机/燃料/更高Δv，或由玩家手动飞行途中加注燃料尝试（程序电脑不允许中途加注远程任务）",
                            body.zhName());
                    return;
                }
                CelestialBodies.Body navBody = primaryOf(body);
                if (navBody == null || navBody == CelestialBodies.EARTH) {
                    statusCode = ST_CANNOT;
                    statusMsg = "无法抵达：目标星球无效";
                    return;
                }
                TrajectoryCalculator.TransferPlan tr = TrajectoryCalculator.transfer(CelestialBodies.EARTH, navBody,
                        200_000.0, TrajectoryCalculator.defaultParkingAlt(navBody));
                // 2026-12-24 用户定稿：玩家已在轨飞行时，选择目标星球只要 Δv 与电量足够「抵达该星球并入轨」
                // 就开始执行；不足则拦截并提示。已在轨不再按地面起飞/完整往返剖面卡 Δv。
                LunarFlight.Orbit orbNow0 = f.orbit();
                boolean inEarthOrbit = f.launched() && f.centerBody() == CelestialBodies.EARTH
                        && orbNow0.bound && orbNow0.periAlt > 70_000.0 && orbNow0.apoAlt > 70_000.0;
                if (inEarthOrbit) {
                    double dep = tr.departureDv();
                    double cap = tr.captureDv();
                    double hop = (body.parent() != null && body.parent() != CelestialBodies.EARTH)
                            ? 2.0 * body.circularSpeed(body.radius() + TrajectoryCalculator.DEFAULT_PARKING_ALT) : 0.0;
                    double capAll = cap + hop;
                    double descent = TrajectoryCalculator.surfaceLeg(body, TrajectoryCalculator.defaultParkingAlt(body)).landingDv();
                    double needTotal = (dep + capAll + descent) * 1.02;
                    boolean ok;
                    double needRole;
                    String roleTxt;
                    if (spec == RocketSpec.PROTON) {
                        // 在轨启动行星程序时一级会按角色先抛掉；二级负责地月/行星际转移，三级（返回器/荷载）负责捕获+下降着陆
                        double dv2 = f.dvStage(1, stageMask);
                        double dv3 = f.dvStage(2, stageMask);
                        double rem = carriedShortfall(dep, dv2);
                        needRole = rem + capAll + descent;
                        ok = dv3 + 50.0 >= needRole * 1.02;
                        roleTxt = String.format(java.util.Locale.ROOT,
                                "在轨角色：二级转移 %.0f（可提供 %.0f）→ 三级捕获 %.0f + 下降 %.0f（需补前级缺口 %.0f，可提供 %.0f）",
                                dep, dv2, capAll, descent, rem, dv3);
                    } else {
                        double dv1 = f.dvStage(0, stageMask);
                        double dv2 = f.dvStage(1, stageMask);
                        double dv3 = f.dvStage(2, stageMask);
                        double rem = carriedShortfall(dep, dv1);
                        needRole = rem + capAll + descent;
                        ok = (dv2 + dv3) + 50.0 >= needRole * 1.02;
                        roleTxt = String.format(java.util.Locale.ROOT,
                                "在轨角色：转移 %.0f（一/二级可分担 %.0f）+ 捕获 %.0f + 下降 %.0f（二/三级可提供 %.0f）",
                                dep, dv1, capAll, descent, dv2 + dv3);
                    }
                    reqDv = Math.max(needTotal, needRole);
                    if (ok) {
                        statusCode = ST_STANDBY;
                        statusMsg = String.format(java.util.Locale.ROOT,
                                "可从当前轨道出发抵达%s并着陆：%s；剩余 Δv %.0f m/s（按 6 执行）",
                                body.zhName(), roleTxt, avail);
                    } else {
                        statusCode = ST_CANNOT;
                        statusMsg = String.format(java.util.Locale.ROOT,
                                "拦截：Δv 不足，无法从当前轨道抵达%s并着陆（%s；剩余 %.0f m/s）",
                                body.zhName(), roleTxt, avail);
                    }
                    return;
                }
                double orbitNeed = orbitNeed(f);
                if (body == CelestialBodies.MOON) {
                    // 登月任务按完整往返剖面 + 分级角色核算：入轨 + 地月转移 + 环月捕获 + 动力下降 + 月面起飞 + 返回地球
                    // 质子号角色：一级入轨 / 二级地月转移 / 三级（荷载·着陆级）捕获+下降+上升+返回；余油随抛级丢弃
                    TrajectoryCalculator.SurfaceLeg legM = TrajectoryCalculator.surfaceLeg(
                            CelestialBodies.MOON, TrajectoryCalculator.DEFAULT_PARKING_ALT);
                    double tli = tr.departureDv();
                    double loi = tr.captureDv();
                    double desc = legM.landingDv();
                    double asc = legM.launchDv();
                    double tei = MOON_RETURN_DV;
                    evalMoonMission(f, spec, stageMask, avail, orbitNeed, tli, loi, desc, asc, tei);
                    return;
                }
                // 其他星球：按「出发 → 捕获 → 下降着陆 → 上升 → 返回地球转移 → 再入」完整往返剖面 + 分级角色核算
                TrajectoryCalculator.SurfaceLeg legP = TrajectoryCalculator.surfaceLeg(
                        body, TrajectoryCalculator.defaultParkingAlt(body));
                TrajectoryCalculator.TransferPlan back = TrajectoryCalculator.transfer(navBody, CelestialBodies.EARTH,
                        TrajectoryCalculator.defaultParkingAlt(navBody), 200_000.0);
                // 外行星卫星：母行星捕获 + 卫星局部捕获/脱离的估算余量
                double moonHop = (body.parent() != null && body.parent() != CelestialBodies.EARTH)
                        ? 2.0 * body.circularSpeed(body.radius() + TrajectoryCalculator.DEFAULT_PARKING_ALT) : 0.0;
                double descent = legP.landingDv();
                double ascent = legP.launchDv();
                double returnInject = back.departureDv();
                double earthEntry = MOON_RETURN_DV; // 返回舱近地再入/着陆段（与登月返回同口径）
                double depDv = tr.departureDv();
                double capDv = tr.captureDv() + moonHop;
                evalOtherMission(f, spec, stageMask, avail, body.zhName(), orbitNeed, depDv, capDv,
                        descent, ascent, returnInject, earthEntry);
            }
        }
    }

    // ── 控制输出 ───────────────────────────────────────────────────────────

    /** 每个物理子步由主世界实体 / 虚空运行时填入，随后按其执行。 */
    public static final class Control {
        public boolean autopilot = true;
        public boolean external = false;
        public boolean hasDir = false;
        public double dx, dy, dz;
        public int throttle = 0;
        public boolean jettison = false;
        /** 要抛离的分级位（塔 bit8 / 整流罩 bit16 / 一级 bit1 / 二级 bit2）；0 = 由调用方按抛离顺序取第一个。 */
        public int jettisonBit = 0;
        /** 2=塔/整流罩策略；0=按抛离顺序抛下一级 */
        public boolean setNode = false;
        public double nodeTime, nodeDvP, nodeDvN, nodeDvR;
        /** 对接程序：本步条件已满足，调用方立即执行对接并结束程序。 */
        public boolean dock = false;
        /** 对接姿态对准：直接给俯仰/航向目标（与目标飞行器实际姿态一致）。 */
        public boolean usePitchHeading = false;
        public double pitchDeg = 0.0, headingDeg = 0.0;
        /**
         * 质子号再入前「抛弃着陆级、只留返回舱」（2026-12-24 用户定稿）：调用方把三级推进剂清零、
         * 切换为仅返回舱质量/外观（proton_*_return 模型 + 伞降）；分级掩码不变（仍带 bit4，舱位/重量口径连续）。
         */
        public boolean capsuleOnly = false;
        /** 质子号抛弃三级推进级 → 仅荷载段（着陆器）继续（2026-12-24）。 */
        public boolean payloadOnly = false;

        public void reset() {
            autopilot = true;
            external = false;
            hasDir = false;
            dx = dy = dz = 0.0;
            throttle = 0;
            jettison = false;
            jettisonBit = 0;
            setNode = false;
            dock = false;
            usePitchHeading = false;
            pitchDeg = 0.0;
            headingDeg = 0.0;
            nodeTime = -1.0;
            nodeDvP = nodeDvN = nodeDvR = 0.0;
            capsuleOnly = false;
            payloadOnly = false;
        }
    }

    /** 主控制步：每物理子步调用一次（dt = 0.05 s）。 */
    public void control(LunarFlight f, RocketSpec spec, RocketKind kind, int stageMask, Control out) {
        out.reset();
        if (!armed) {
            if (statusCode != ST_NOFUEL && statusCode != ST_DONE) {
                evaluate(f, spec, stageMask); // 燃料中断/已完成提示保留
            }
            out.autopilot = false;
            out.external = false;
            out.throttle = 0;
            return;
        }
        if (!tierUsableFor(spec)) {
            fail("拦截：质子号必须使用 HV 级程序电脑（LV 级程序电脑不可安装/使用）");
            out.autopilot = false;
            out.external = false;
            out.throttle = 0;
            return;
        }
        statusCode = ST_RUNNING;
        // 1) 自动分级策略（塔/整流罩定时抛离；推进级烧完立即抛）
        if (!autoStage(f, kind, stageMask, out)) {
            out.autopilot = false;
            out.external = false;
            out.throttle = 0;
            return; // 已抛级：本子步不点火，下一子步按新掩码继续
        }
        switch (mode) {
            case MODE_ORBIT -> controlOrbit(f, spec, stageMask, kind, out);
            case MODE_COORD -> controlCoord(f, spec, stageMask, out);
            case MODE_PLANET -> controlPlanet(f, spec, stageMask, out);
            case MODE_DOCK -> controlDock(f, spec, stageMask, kind, out);
            case MODE_RETURN -> controlReturn(f, spec, stageMask, kind, out);
            default -> {
                out.throttle = 0;
                out.autopilot = false;
            }
        }
        // 1.5) 燃料不足自适应判定：只在该阶段确实还需要推进时才中断（转移滑行等无动力段不误报）；
        //      一旦控制步里已经 done()/fail()/停靠，armed=false 就不再覆盖结果
        if (armed && f.launched() && exhaustGuard(f, stageMask) && missionStillNeedsProp(f, out)) {
            failNoFuel(String.format(java.util.Locale.ROOT, "高度 %.1f km，剩余 Δv %.0f m/s",
                    f.altitude() / 1000.0, f.dvTotal(stageMask)));
            out.autopilot = false;
            out.external = false;
            out.hasDir = false;
            out.throttle = 0;
            out.jettison = false;
            out.setNode = false;
        }
    }

    /** 当前阶段是否必须还有推进剂（滑行/等待窗口/转移巡航不强求；需要点火或变轨时才判燃料不足）。 */
    private boolean missionStillNeedsProp(LunarFlight f, Control out) {
        if (mode == MODE_PLANET) {
            // phase 3 = 已进入转移巡航：无动力滑行，不因燃料见底误报中断
            return phase < 3 || out.throttle > 0;
        }
        if (mode == MODE_COORD) {
            // 离轨滑行/再入段若已不开油门可先滑行，但最终动力着陆仍需燃料；只有控制输出要推力时判
            return phase <= 2 || out.throttle > 0;
        }
        if (mode == MODE_RETURN) {
            // 返航：只在真正需要推进的阶段要求还有推进剂（月面起飞/上升/注入/中途修正/再入走廊修正），
            // 入轨弹道滑行、窗口等待、再入 RCS+开伞阶段绝不因推进剂耗尽误报「燃料不足」
            if (phase == 6 || phase == 5) {
                return false;
            }
            if (phase == 3) {
                return corrPending || out.throttle > 0;
            }
            return phase <= 2 || phase == 4;
        }
        return true;
    }

    /**
     * 自适应自动分级（2026-12-22 重写）：不按固定时间表，而是每个控制子步按真实状态判断：
     * <ul>
     *   <li>逃逸塔：高度 ≥ 1.2 km 或（≥ 450 m 且已建立向上速度 ≥ 60 m/s）即抛，避免低空早抛撞塔/晚抛拖死重；</li>
     *   <li>整流罩：高度 ≥ 45 km 或（≥ 28 km 且实际动压 q < 1800 Pa）即抛；</li>
     *   <li>推进级：正在工作的那一级推进剂真正耗尽（≤ 1e-6 kg）就立刻抛离；并持续检查
     *       「在位最低推进级已空」的死重，无论当前是否正在点火都抛掉，避免一级烧完拖着不走；</li>
     *   <li>抛离请求带明确分级位 {@code out.jettisonBit}，调用方不再盲抛「抛离顺序第一个」，防止误抛还在工作的级。</li>
     * </ul>
     * @return false = 本步刚请求抛级（调用方应抛后再继续）
     */
    private boolean autoStage(LunarFlight f, RocketKind kind, int stageMask, Control out) {
        if (!f.launched()) {
            return true;
        }
        double alt = f.altitude();
        double q = f.lastQPa();
        RocketKind.StageDef tower = kind.tower();
        if (tower != null && (stageMask & tower.bit()) != 0
                && (alt >= 1_200.0 || (alt >= 450.0 && f.verticalSpeed() >= 60.0))) {
            out.jettison = true;
            out.jettisonBit = tower.bit();
            return false;
        }
        // 2026-12-24 用户定稿：质子号整流罩只能在虚空维度随一级分离一并抛离（VoidService 处理），
        // 大气层内（实体上升段）绝不自动抛整流罩，否则登乘起飞的火箭会变成“没整流罩的不完整外观”。
        RocketKind.StageDef fairing = kind.fairing();
        // 1) 正在工作的推进级烧完：立刻抛（绑定位，不误抛其它级）
        int act = f.activeStage();
        if (act >= 0) {
            RocketKind.StageDef d = kind.byEngineIndex(act);
            if (d != null && d.jettisonable() && (stageMask & d.bit()) != 0 && d != tower && d != fairing
                    && f.prop(act) <= 1.0E-6) {
                out.jettison = true;
                out.jettisonBit = d.bit();
                return false;
            }
        }
        // 2) 死重检查：在位的最低推进级已经空了（例如上一子步刚烧完但还没轮到它做 active）也抛
        for (RocketKind.StageDef d : kind.jettisonOrder()) {
            if ((stageMask & d.bit()) == 0 || d == tower || d == fairing || d.engineIndex() < 0
                    || !d.jettisonable()) {
                continue;
            }
            if (f.prop(d.engineIndex()) <= 1.0E-6) {
                out.jettison = true;
                out.jettisonBit = d.bit();
                return false;
            }
            break; // 只检查最低在位推进级；它还有油就说明上面级不能动
        }
        // 3) 任务分工达到后主动分离已完成职责的下级（即使还有残余燃料，也不带着死重继续飞）：
        //    2026-12-24 用户定稿：
        //      - 对接程序绝不主动抛弃余油级：会把油用到耗尽为止再抛（见下方 FR-DOCK 规则）；
        //      - 登月火箭：一级完成入轨+地月转移后（phase>=3）分离；二级负责捕获/下降/上升/返回，返回地球 115 km 抛离；
        //      - 质子号：一级入轨后（phase>=2）分离；登月时二级只负责地月转移（phase>=3 余油抛离），
        //        之后仅荷载段（三级）完成环月捕获/下降/上升/返回；火星/金星二级负责转移+捕获+下降，返航离开轨道后抛离。
        if (mode == MODE_PLANET) {
            if (kind == RocketKind.LUNAR && phase >= 3 && (stageMask & 1) != 0 && (stageMask & 2) != 0) {
                out.jettison = true;
                out.jettisonBit = 1;
                return false;
            }
            if (kind == RocketKind.PROTON) {
                if (phase >= 2 && (stageMask & 1) != 0 && (stageMask & 2) != 0) {
                    out.jettison = true;
                    out.jettisonBit = 1;
                    return false;
                }
                // 2026-12-24 用户定稿：质子号二级只负责行星际转移注入 —— 无论登月/火星/金星，
                // 进入滑行/抵达段（phase>=3）立即带余油抛离二级（绝不允许带二级用到目标星球）；
                // 之后由三级完成捕获、离轨，着陆前抛弃三级推进级，仅荷载段着陆。
                if (phase >= 3 && (stageMask & 2) != 0 && (stageMask & 4) != 0) {
                    out.jettison = true;
                    out.jettisonBit = 2;
                    return false;
                }
            }
        }
        if (mode == MODE_RETURN && kind == RocketKind.PROTON
                && f.centerBody() != CelestialBodies.EARTH
                && phase >= 2 && (stageMask & 2) != 0 && (stageMask & 4) != 0) {
            // 质子号返航：二级只承担上升段；入停泊轨道后其职责结束，余油随级抛弃，返回注入交给三级（返回器/着陆级）
            out.jettison = true;
            out.jettisonBit = 2;
            return false;
        }
        // 对接程序（MODE_DOCK）：上面已处理「耗尽才抛」，这里不做任何余油主动抛级（用户 2026-12-24 定稿）。
        return true;
    }

    private void fail(String msg) {
        armed = false;
        statusCode = ST_FAILED;
        statusMsg = msg;
    }

    /** 燃料不足：立即中断程序、退回手动；提示消息固定前缀「燃料不足，程序中断」。 */
    private void failNoFuel(String detail) {
        String extra = detail == null || detail.isEmpty() ? "" : "（" + detail + "）";
        armed = false;
        phase = 0;
        nodeSentT = -1.0;
        statusCode = ST_NOFUEL;
        statusMsg = "燃料不足，程序中断：已退回玩家手动操作，请加注燃料后重新选择程序" + extra;
        noFuelNotice = true;
    }

    private void done(String msg) {
        armed = false;
        statusCode = ST_DONE;
        statusMsg = msg;
    }

    private boolean exhaustGuard(LunarFlight f, int stageMask) {
        return f.dvTotal(stageMask) <= 1.0;
    }

    // ── 模式 4：对接程序（同星球附近交会 → 停靠 → 姿态对准 → 自动对接）─────────────

    /**
     * 对接程序制导：每物理子步读取目标飞行器实时状态（主世界/虚空运行时刷新到
     * {@link #dockTargetState}），用相对运动反馈控制接近速度与位置，在 34 m 停靠点匹配相对速度，
     * 再对准目标实际俯仰/航向；{@link Docking#check} 全部满足后置 {@code out.dock=true} 由调用方执行对接。
     *
     * <p>控制器对目标机动/风阻/重力梯度「随机应变」：相对速度与距离每 0.05 s 重新测量，
     * 接近速度按制动距离开方限幅（距离越近越慢），姿态没对准前不点火（避免大推力歪喷）；
     * 停靠点附近相对速度/距离越界会自动回到修正段。</p>
     */
    private void controlDock(LunarFlight f, RocketSpec spec, int stageMask, RocketKind kind, Control out) {
        LunarFlight.State T = dockTargetState;
        String tName = dockTargetName == null || dockTargetName.isEmpty() ? "目标飞行器" : dockTargetName;
        if (T == null) {
            fail("对接中断：目标 " + tName + " 不在线或不在同一区域");
            return;
        }
        // 2026-12-24 用户定稿：一级未分离太重禁止对接（带二级可对接）；程序电脑同样拦截一级未抛离
        if (Docking.hasHeavyLaunchStages(stageMask) || Docking.hasHeavyLaunchStages(dockTargetMask)) {
            fail("程序拦截：飞船仍带着一级，太重无法对接 —— 请先抛离一级火箭再启动对接程序（带二级可对接）");
            return;
        }
        LunarFlight.State own = f.captureState();
        double rx = T.px() - own.px();
        double ry = T.py() - own.py();
        double rz = T.pz() - own.pz();
        double dist = Math.sqrt(rx * rx + ry * ry + rz * rz);
        // 2026-12-26：> 60 km 走远程轨道交会（多圈 Lambert 闭环绕飞制导）；进入终端范围后交给下方原有近距闭环律。
        if (dist > DOCK_TERMINAL_RANGE_M) {
            controlDockFar(f, spec, stageMask, kind, own, T, dist, tName, out);
            return;
        }
        dockPlanValid = false;
        dockArrT = -1.0;
        dockGuideValid = false;
        dockCoasting = false;
        dockWasBurning = false;
        dockBurnActive = false;
        dockCmdValid = false;
        dockShot = 0;
        dockShotRemain = 0.0;
        dockEvalDone = false;
        Docking.Check chk = Docking.check(own, kind, stageMask, T, dockTargetKind, dockTargetMask);
        if (chk.ok()) {
            out.autopilot = true;
            out.external = true;
            out.throttle = 0;
            out.dock = true;
            statusCode = ST_RUNNING;
            statusMsg = "对接程序完成：" + chk.reason();
            return;
        }
        double rvx = T.vx() - own.vx();
        double rvy = T.vy() - own.vy();
        double rvz = T.vz() - own.vz();
        double rel = Math.sqrt(rvx * rvx + rvy * rvy + rvz * rvz);
        double inv = dist > 1.0E-6 ? 1.0 / dist : 0.0;
        double ux = rx * inv, uy = ry * inv, uz = rz * inv;

        // 2026-12-24 实时闭环对接：每个物理子步都按「目标最新状态」重算期望速度/加速度并限幅，
        // 目标机动/漂移后立刻重新规划（不是按最初设定硬飞）。
        // 2026-12-26：控制律用的加速度上限额外限到 ≤1.2 m/s² —— 质子号上面级全油门可达 ~50~100 m/s²，
        // 若直接把全油门当控制权限，「可刹停接近速度」会被算到上千 m/s（先猛加速再刹车，白烧几 km/s Δv）；
        // 实际油门按物理满油门百分比折算（1% ≈ 0.5~1 m/s²），既省油又让姿态/速度收敛平滑。
        double aPhys = Math.max(0.05, maxThrustAccel(f, spec, stageMask));
        double aMax = Math.min(aPhys * 0.90, 2.0);
        boolean alignPhase = dist <= 76.0 && dist >= 22.0 && rel <= 2.0;

        if (!alignPhase) {
            double dErr = dist - DOCK_STANDOFF_M;
            // 期望接近速度：按「当前距离内可刹停」约束（制动能力取当前实时加速度的一部分），近端线性柔顺收敛
            double vClose = 0.0;
            if (dErr > 1.0) {
                double aBrake = Math.max(0.08, aMax * 0.60);
                double vBrake = Math.sqrt(2.0 * aBrake * dErr);
                vClose = Math.min(vBrake * 0.90, 0.16 * dErr + 0.35);
                vClose = Math.min(vClose, 0.35 * Math.sqrt(2.0 * aMax * dErr));
            } else if (dist < DOCK_STANDOFF_M - 6.0) {
                vClose = -Math.min(8.0, (DOCK_STANDOFF_M - 6.0 - dist) * 0.10 + 0.20);
            }
            double wvx = -vClose * ux, wvy = -vClose * uy, wvz = -vClose * uz;
            // 误差速度分解：沿视线轴 eA + 横向 eL；横向单独更强阻尼，目标横向机动时快速抹平错位
            double ex = rvx - wvx, ey = rvy - wvy, ez = rvz - wvz;
            double eA = ex * ux + ey * uy + ez * uz;
            double lx = ex - eA * ux, ly = ey - eA * uy, lz = ez - eA * uz;
            double lmag = Math.sqrt(lx * lx + ly * ly + lz * lz);
            double kpA = 1.00, kpL = 1.35;
            // 若正在快速靠近且剩余距离已不够刹停（目标突然靠近 / 自身速度过快），立刻把轴向指令压成强减速
            double closingSpeed = -(rvx * ux + rvy * uy + rvz * uz);
            if (dErr > 0.5 && closingSpeed > 0.0) {
                double vStop = Math.sqrt(2.0 * Math.max(0.08, aMax * 0.55) * dErr);
                if (closingSpeed > vStop) {
                    eA = Math.min(eA, -(closingSpeed - vStop) * 1.8);
                }
            }
            double cAx = eA * kpA * ux, cAy = eA * kpA * uy, cAz = eA * kpA * uz;
            double ax = cAx + lx * kpL, ay = cAy + ly * kpL, az = cAz + lz * kpL;
            double amag = Math.sqrt(ax * ax + ay * ay + az * az);
            if (amag < 0.015) {
                if (dist <= 76.0 && dist >= 22.0) {
                    alignPhase = true; // 相对速度已匹配且落在终端窗口：转姿态对准
                } else {
                    out.autopilot = true;
                    out.external = true;
                    out.hasDir = true;
                    out.dx = ux; out.dy = uy; out.dz = uz;
                    out.throttle = 0;
                    statusMsg = String.format(java.util.Locale.ROOT,
                            "对接保持：距 %s %.1f km · 相对速度 %.2f m/s · 等待目标进入交会窗口",
                            tName, dist / 1000.0, rel);
                    return;
                }
            } else {
                double cap = aMax * 0.95;
                if (amag > cap) {
                    double sc = cap / amag;
                    ax *= sc; ay *= sc; az *= sc; amag = cap;
                }
                double dxn = ax / amag, dyn = ay / amag, dzn = az / amag;
                out.autopilot = true;
                out.external = true;
                out.hasDir = true;
                out.dx = dxn; out.dy = dyn; out.dz = dzn;
                double[] nose = f.attitude().noseInertial();
                double dot = nose[0] * dxn + nose[1] * dyn + nose[2] * dzn;
                if (dot > 0.62) {
                    double thr = amag / Math.max(aPhys, 0.05);
                    out.throttle = amag < 0.04 ? 0 : Math.max(1, Math.min(100, (int) Math.round(thr * 100.0)));
                } else {
                    out.throttle = 0; // 等姿态转向推力方向（每一子步重新判定）
                }
                statusMsg = String.format(java.util.Locale.ROOT,
                        "对接%s：距 %s %.1f km · 相对速度 %.1f m/s · 接近速度 %.1f m/s · 横向 %.1f m/s · 剩余 Δv %.0f m/s",
                        dot > 0.62 ? "实时交会中" : "调整推力姿态", tName, dist / 1000.0, rel,
                        Math.abs(vClose), lmag, f.dvTotal(stageMask));
                return;
            }
        }

        // 终端姿态对准：油门 0，姿态目标 = 目标飞行器当前实际俯仰/航向（Docking.check 的判定口径）
        out.autopilot = true;
        out.external = true;
        out.throttle = 0;
        out.usePitchHeading = true;
        out.pitchDeg = LunarFlight.statePitchDeg(T);
        out.headingDeg = LunarFlight.stateHeadingDeg(T);
        double[] ownNose = f.attitude().noseInertial();
        double[] q = VoidFlightFrame.attitudeQuat(T);
        double[] R = RocketAttitude.rotMatrix(q[0], q[1], q[2], q[3]);
        double tnx = R[2], tny = R[5], tnz = R[8];
        double dotN = Math.max(-1.0, Math.min(1.0, ownNose[0] * tnx + ownNose[1] * tny + ownNose[2] * tnz));
        double ang = Math.toDegrees(Math.acos(dotN));
        statusMsg = String.format(java.util.Locale.ROOT,
                "对接终端：距 %s %.0f m · 相对速度 %.2f m/s · 姿态差 %.1f°（对准后自动锁定）",
                tName, dist, rel, ang);
    }

    /** 对接程序保留的终端机动/姿态余量 Δv（m/s）。 */
    public static double dockReserveDv(double availDv) {
        return Math.max(60.0, Math.min(160.0, availDv * 0.03));
    }

    /** 时长文案（秒 → 秒/分钟/小时）。 */
    public static String fmtEta(double sec) {
        if (!Double.isFinite(sec) || sec <= 0.0) {
            return "0 秒";
        }
        if (sec < 90.0) {
            return String.format(java.util.Locale.ROOT, "%.0f 秒", sec);
        }
        if (sec < 5400.0) {
            return String.format(java.util.Locale.ROOT, "%.1f 分钟", sec / 60.0);
        }
        return String.format(java.util.Locale.ROOT, "%.2f 小时", sec / 3600.0);
    }

    /**
     * 2026-12-26 新增：远程轨道交会制导（多圈 Lambert 闭环）。
     *
     * <p>先用 {@link OrbitalRendezvous#plan} 找一条不撞天体的转移椭圆（0~12 整圈，总 Δv 在剩余
     * Δv 内，按 Δv + 时间权重选优）；随后固定到达时刻，周期性地按「当前位置 + 目标在到达时刻的
     * 预测位置」重新解算所需速度（选与上一次所需速度最接近的分支保持连续），把实际速度驱动到所需
     * 速度上（有限点火、初始入轨、中途修正都在同一闭环绕飞制导里自动吸收）。距离 ≤60 km 后由
     * {@link #controlDock} 的交回近距闭环律完成最后进近与停靠。</p>
     */
    private void controlDockFar(LunarFlight f, RocketSpec spec, int stageMask, RocketKind kind,
                                LunarFlight.State own, LunarFlight.State T, double dist, String tName, Control out) {
        double now = f.missionTime();
        double avail = f.dvTotal(stageMask);
        if (dockPassive) {
            // 双方都开着对接程序且互为目标：由 rocketId 较小的一方主动交会，本方保持弹道滑行等待被对接
            out.autopilot = false;
            out.external = false;
            out.hasDir = false;
            out.throttle = 0;
            dockCoasting = true;
            dockWasBurning = false;
            statusCode = ST_RUNNING;
            if (now - lastStatusT >= 1.0) {
                lastStatusT = now;
                statusMsg = String.format(java.util.Locale.ROOT,
                        "对接协同：由 %s 主动交会停靠（双机同步加速中）· 距 %.1f km，保持滑行等待",
                        tName, dist / 1000.0);
            }
            return;
        }
        // 1) 规划 / 到达时刻已过仍未进终端时重规划
        if (!dockPlanValid || dockArrT <= 0.0 || now > dockArrT + 25.0) {
            OrbitalRendezvous.Plan p = OrbitalRendezvous.plan(f, T, avail, dockReserveDv(avail));
            if (!p.feasible) {
                dockPlanValid = false;
                dockCoasting = false;
                dockShot = 0;
                if (Double.isFinite(p.minNeedDv)) {
                    fail(String.format(java.util.Locale.ROOT,
                            "对接中断：轨道交会 Δv 不足（需 ≈%.0f m/s，剩余 %.0f m/s）", p.minNeedDv, avail));
                } else {
                    fail("对接中断：" + (p.reason == null || p.reason.isEmpty()
                            ? "当前轨道无法建立安全交会轨道" : p.reason));
                }
                return;
            }
            dockPlanValid = true;
            dockArrT = now + p.tof;
            dockPlanTof = p.tof;
            dockPlanRevs = p.sol.revs;
            dockPlanDv = p.sol.totalDv;
            dockRefVx = p.sol.v1[0];
            dockRefVy = p.sol.v1[1];
            dockRefVz = p.sol.v1[2];
            dockNomT0 = now;
            dockNomRX = f.px();
            dockNomRY = f.py();
            dockNomRZ = f.pz();
            dockNomVX = p.sol.v1[0];
            dockNomVY = p.sol.v1[1];
            dockNomVZ = p.sol.v1[2];
            dockArrX = p.targetArrival[0];
            dockArrY = p.targetArrival[1];
            dockArrZ = p.targetArrival[2];
            dockPlanDv2 = p.sol.dv2;
            dockGuideValid = false;
            dockGuideT = -1.0e30;
            dockGuideMiss = 0;
            dockCoasting = false;
            dockWasBurning = false;
            dockShot = 0;
            dockShotRemain = 0.0;
            dockCmdValid = false;
        }
        double rem = dockArrT - now;
        if (!(rem > 0.5)) {
            dockPlanValid = false;
            dockCoasting = false;
            dockShot = 0;
            double vv0 = Math.max(1.0e-6, f.speed());
            out.autopilot = true;
            out.external = true;
            out.hasDir = true;
            out.dx = f.vx() / vv0;
            out.dy = f.vy() / vv0;
            out.dz = f.vz() / vv0;
            out.throttle = 0;
            statusCode = ST_RUNNING;
            statusMsg = "远程交会：已到预计接触时刻仍未进入终端区，重新规划轨道交会…";
            return;
        }

        // 2) 重算「当前期望速度」：固定转移椭圆投影跟踪 + 到达时刻切向微调。
        //    必须每个物理子步（0.05 s）重算：轨道速度每秒被重力改变约 9 m/s，若缓存 0.5 s，到期误差向量会被
        //    重力冲出一个大跳变（误差本已只剩几 m/s 时方向乱翻，姿态无法跟踪）。本律纯解析、无 Lambert 迭代，开销可忽略。
        if (!dockGuideValid || now - dockGuideT >= 0.04) {
            double[] r0v = {dockNomRX, dockNomRY, dockNomRZ};
            double[] v0v = {dockNomVX, dockNomVY, dockNomVZ};
            double[] ract = {f.px(), f.py(), f.pz()};
            double[] rArr = {dockArrX, dockArrY, dockArrZ};
            double[] vReq = OrbitalRendezvous.trackVelocity(r0v, v0v, ract, now - dockNomT0, rArr, rem, f.mu());
            double[] nomSt = OrbitalRendezvous.keplerState(r0v, v0v, now - dockNomT0, f.mu());
            if (nomSt != null) {
                double ddx = f.px() - nomSt[0], ddy = f.py() - nomSt[1], ddz = f.pz() - nomSt[2];
                double dvx = f.vx() - nomSt[3], dvy = f.vy() - nomSt[4], dvz = f.vz() - nomSt[5];
                dockNomPosErr = Math.sqrt(ddx * ddx + ddy * ddy + ddz * ddz);
                dockNomVelErr = Math.sqrt(dvx * dvx + dvy * dvy + dvz * dvz);
            }
            if (vReq != null) {
                dockGuideVx = vReq[0];
                dockGuideVy = vReq[1];
                dockGuideVz = vReq[2];
                dockGuideDv2 = dockPlanDv2;
                dockGuideT = now;
                dockGuideValid = true;
                dockGuideMiss = 0;
            } else {
                dockGuideMiss++;
                if (dockGuideMiss >= 3) {
                    dockPlanValid = false;
                    dockGuideValid = false;
                    dockGuideMiss = 0;
                }
            }
        }
        if (!dockGuideValid) {
            double vv = Math.max(1.0e-6, f.speed());
            out.autopilot = true;
            out.external = true;
            out.hasDir = true;
            out.dx = f.vx() / vv;
            out.dy = f.vy() / vv;
            out.dz = f.vz() / vv;
            out.throttle = 0;
            dockCoasting = true;
            dockShot = 0;
            dockWasBurning = false;
            statusCode = ST_RUNNING;
            statusMsg = String.format(java.util.Locale.ROOT,
                    "远程交会：重新规划交会轨道（目标 %s 距 %.1f km）", tName, dist / 1000.0);
            return;
        }
        double ex = dockGuideVx - f.vx();
        double ey = dockGuideVy - f.vy();
        double ez = dockGuideVz - f.vz();
        double err = Math.sqrt(ex * ex + ey * ey + ez * ez);
        // 3) 连续闭环制导（期望速度来自固定转移椭圆投影跟踪，方向平滑演化）：
        //    - 误差 >0.5 m/s 进入修正态：姿态对准误差方向，用 1% 最小油门缓慢消差（高推重比末级下 ≈0.5~1 m/s²，
        //      姿态可稳定跟踪、横向误差小）；误差 <0.15 m/s 退出修正态纯滑行。
        //    - 误差 <2 m/s 的收尾阶段按「一子步恰好烧完残差」给比例油门，避免 1% 最小脉冲来回过冲。
        //    - 滑行时姿态跟随期望速度方向（≈轨道切向），下次修正无需大角度转动。
        double vv = Math.max(1.0e-6, f.speed());
        double aMax = dockThrustAccel(f, spec, stageMask);
        if (err > 0.8) {
            dockBurnActive = true;
        } else if (err < 0.2) {
            dockBurnActive = false;
        }
        double desX, desY, desZ;
        if (dockBurnActive && err > 1.0e-6) {
            desX = ex / err;
            desY = ey / err;
            desZ = ez / err;
        } else {
            double vm = Math.sqrt(dockGuideVx * dockGuideVx + dockGuideVy * dockGuideVy + dockGuideVz * dockGuideVz);
            if (vm > 1.0e-6) {
                desX = dockGuideVx / vm;
                desY = dockGuideVy / vm;
                desZ = dockGuideVz / vm;
            } else {
                desX = f.vx() / vv;
                desY = f.vy() / vv;
                desZ = f.vz() / vv;
            }
        }
        out.autopilot = true;
        out.external = true;
        out.hasDir = true;
        out.dx = desX;
        out.dy = desY;
        out.dz = desZ;
        double[] nose = f.attitude().noseInertial();
        double dot = nose[0] * desX + nose[1] * desY + nose[2] * desZ;
        boolean burning = false;
        if (dockBurnActive && dot > 0.94) {
            // 修正加速度按 0.6 s 时间常数取 err/0.6，限制在 0.15 ~ 4 m/s²（0.15~4% 油门）：
            // 既不会像全油门那样一子步打飞几 m/s，又能把几十 m/s 的注入/修正压缩到十几秒内完成。
            double aWant = Math.max(0.15, Math.min(4.0, err / 0.6));
            int thr = (int) Math.round(Math.max(0.01, Math.min(1.0, aWant / Math.max(aMax, 0.05))) * 100.0);
            out.throttle = Math.max(1, Math.min(100, thr));
            burning = true;
            dockCoasting = false;
        } else {
            out.throttle = 0;
            dockCoasting = true;
        }
        dockWasBurning = burning;
        if (now - lastStatusT >= 0.5) {
            lastStatusT = now;
            statusMsg = String.format(java.util.Locale.ROOT,
                    "远程交会（%s）：距 %s %.1f km · 速度修正 %.1f m/s · 预计 %s后到达（%d 圈转移）· 剩余 Δv %.0f m/s",
                    burning ? "点火" : (dockBurnActive ? "调姿" : "轨道滑行"), tName, dist / 1000.0, err,
                    fmtEta(rem), dockPlanRevs, avail);
        }
        statusCode = ST_RUNNING;
    }

    /** 当前实际推力加速度（用当前总质量重算，避免首步前 lastMassKg 未刷新导致的错误加速度）。 */
    private static double dockThrustAccel(LunarFlight f, RocketSpec spec, int stageMask) {
        int act = -1;
        for (int i = 0; i < 3; i++) {
            if ((stageMask & (1 << i)) != 0) {
                act = i;
                break;
            }
        }
        if (act < 0) {
            return 0.05;
        }
        LunarRocketSpec.Stage st = spec.stages[Math.min(act, spec.stages.length - 1)];
        double alt = f.altitude();
        double pr = alt < LunarFlight.ATM_TOP && alt >= 0.0 ? Math.exp(-alt / LunarFlight.H_SCALE) : 0.0;
        double F = st.thrustVacN() + (st.thrustSlN() - st.thrustVacN()) * pr;
        return Math.max(0.05, F / Math.max(1.0, f.totalMassKg(stageMask)));
    }

    /**
     * 2026-12-26：远程交会处于纯滑行段时，允许 VoidService 对「双方都开对接程序、互为目标」的两架火箭
     * 做同步解析快进的最大跳秒（0=不允许）。仅当在本机上主义务已经稳定跟踪到转移轨道（滑行状态）且
     * 尚未接近到达时刻时允许，避免跳过点火窗口/终端进近。
     */
    public double dockWarpAllowedSec(LunarFlight f) {
        if (!armed || mode != MODE_DOCK || f == null) {
            return 0.0;
        }
        if (dockPassive) {
            return DOCK_WARP_MAX_JUMP_S; // 被动方保持弹道，由主动方的转移计划限制跳进
        }
        if (!dockPlanValid || !dockGuideValid) {
            return 0.0;
        }
        if (f.isEngineBurning()) {
            return 0.0;
        }
        // 真实状态与规划转移椭圆基本重合才允许快进（偏差小 → 跳跃不放大误差；否则会陷入
        // 「跳 600 s → 烧十几秒修正 → 再跳」的停顿）。门限取 1.5 km / 3 m/s，约注入后十余秒即达标。
        if (dockNomPosErr > 8000.0 || dockNomVelErr > 4.0) {
            return 0.0;
        }
        double rem = dockArrT - f.missionTime();
        if (rem <= 70.0) {
            return 0.0;
        }
        return Math.min(DOCK_WARP_MAX_JUMP_S, rem - 60.0);
    }

    // ── 模式 5：返航地球（上升入环 → 返回注入 → 滑行 → 卡门线实机再入） ──────────────

    /** 地球中心系里距进入大气层（卡门线 100 km）的大致剩余秒数；无法估算返回 -1。 */
    private static double earthEntryEtaSec(LunarFlight f) {
        if (f == null || f.centerBody() != CelestialBodies.EARTH) {
            return -1.0;
        }
        double alt = f.altitude();
        if (alt <= LunarFlight.KARMAN_ALT_M) {
            return 0.0;
        }
        if (f.vr() < -10.0) {
            double est = (alt - LunarFlight.KARMAN_ALT_M) / Math.max(10.0, -f.vr());
            if (est < 40.0 * 86_400.0) {
                return est;
            }
        }
        double tp = f.timeToPeriapsisSec();
        if (Double.isFinite(tp) && tp > 0.0) {
            return tp;
        }
        return -1.0;
    }

    /** 返航注入目标向量：返回 {ux, uy, uz, vInfMag}（当前中心体惯性系中的双曲剩余速度方向/大小）。 */
    private static double[] returnInjectionVector(LunarFlight f, CelestialBodies.Body home, double parkAlt) {
        double t = f.missionTime();
        if (home == CelestialBodies.MOON) {
            double[] rm = SolarEphemeris.relPos(CelestialBodies.MOON, CelestialBodies.EARTH, t);
            double[] vm = SolarEphemeris.relVel(CelestialBodies.MOON, CelestialBodies.EARTH, t);
            double rM = Math.sqrt(rm[0] * rm[0] + rm[1] * rm[1] + rm[2] * rm[2]);
            double vM = Math.sqrt(vm[0] * vm[0] + vm[1] * vm[1] + vm[2] * vm[2]);
            if (vM < 1.0) {
                return new double[]{0.0, 0.0, -1.0, 830.0};
            }
            double rp = CelestialBodies.EARTH.radius() + 80_000.0;
            double va = Math.sqrt(LunarFlight.MU_EARTH * (2.0 / Math.max(rM, rp * 2.0) - 2.0 / (Math.max(rM, rp * 2.0) + rp)));
            double vinf = va - vM; // 沿月球地心速度方向为负（需要反方向减速返回）
            double s = vinf >= 0.0 ? 1.0 : -1.0;
            double mag = Math.abs(vinf);
            return new double[]{s * vm[0] / vM, s * vm[1] / vM, s * vm[2] / vM, mag};
        }
        double dv;
        TrajectoryCalculator.TransferPlan tr = null;
        try {
            tr = TrajectoryCalculator.transfer(home, CelestialBodies.EARTH, parkAlt, 200_000.0);
            dv = tr.heliocentricDv1();
        } catch (Throwable ex) {
            dv = -2_600.0;
        }
        double[] vh = SolarEphemeris.helioVel(home, t);
        double vhm = Math.sqrt(vh[0] * vh[0] + vh[1] * vh[1] + vh[2] * vh[2]);
        if (vhm < 1.0) {
            return new double[]{0.0, 0.0, -1.0, Math.abs(dv)};
        }
        double sgm = dv >= 0.0 ? 1.0 : -1.0;
        return new double[]{sgm * vh[0] / vhm, sgm * vh[1] / vhm, sgm * vh[2] / vhm, Math.abs(dv)};
    }

    /** 返航窗口（从 home 低轨出发返回地球的相位窗口剩余秒数；月球无窗口返回 0）。 */
    private static double returnWindowSeconds(LunarFlight f, CelestialBodies.Body home) {
        if (home == CelestialBodies.MOON) {
            return 0.0;
        }
        double t = f.missionTime();
        TrajectoryCalculator.TransferPlan tr;
        try {
            tr = TrajectoryCalculator.transfer(home, CelestialBodies.EARTH,
                    home == CelestialBodies.MOON ? 100_000.0 : 150_000.0, 200_000.0);
        } catch (Throwable ex) {
            return 0.0;
        }
        double[] pe = SolarEphemeris.helioPos(CelestialBodies.EARTH, t);
        double[] po = SolarEphemeris.helioPos(home, t);
        double lonT = Math.toDegrees(Math.atan2(pe[0], pe[2]));
        double lonO = Math.toDegrees(Math.atan2(po[0], po[2]));
        double now = normalize180(lonT - lonO);
        double wT = 2.0 * Math.PI / Math.max(1.0, CelestialBodies.EARTH.orbitalPeriodDays() * 86_400.0);
        double wO = 2.0 * Math.PI / Math.max(1.0, home.orbitalPeriodDays() * 86_400.0);
        double rate = wT - wO;
        if (Math.abs(rate) < 1.0E-12) {
            return 0.0;
        }
        double syn = Math.abs(2.0 * Math.PI / rate);
        double delta = Math.toRadians(normalize180(tr.phaseAngleDeg() - now));
        double ts = delta / rate;
        ts = ((ts % syn) + syn) % syn;
        return ts;
    }

    /** 固定当前速度方向（径向余弦 cosG）时，求使轨道近地点高度 = targetPeriAlt 的速度大小（返回 -1 表示无解）。 */
    private static double speedForPerigee(double r, double cosG, double mu, double R, double targetPeriAlt, double vCur) {
        double lo = Math.max(0.5, vCur * 0.05);
        double hi = Math.max(vCur * 3.0, Math.sqrt(2.0 * mu / Math.max(r, 1.0)) * 1.8);
        double prevV = lo;
        double prevF = perigeeAltAtSpeed(r, prevV, cosG, mu, R) - targetPeriAlt;
        // 2026-12-23 修复：原实现把「网格最近采样点」和「变号区间求出的根」共存在 bestV 里，
        // 近地点 634 km 需减速 ~8 m/s 时，网格点恰好比真根更接近当前速度 → 真根被丢弃 → 需 Δv 显示 0.0、
        // phase4 永不修正、自动时间加速永远 ×1（地月返回在 38.8 万 km 卡死）。现在根与采样点分开记录。
        double bestRoot = -1.0;
        double bestRootDist = Double.MAX_VALUE;
        double nearestV = lo;
        double nearestAbs = Math.abs(prevF);
        int N = 320;
        for (int i = 1; i <= N; i++) {
            double v = lo + (hi - lo) * i / N;
            double f = perigeeAltAtSpeed(r, v, cosG, mu, R) - targetPeriAlt;
            double af = Math.abs(f);
            if (af < nearestAbs) {
                nearestAbs = af;
                nearestV = v;
            }
            if ((prevF <= 0.0 && f >= 0.0) || (prevF >= 0.0 && f <= 0.0)) {
                double a = prevV, b = v, fa = prevF;
                for (int it = 0; it < 60; it++) {
                    double m = 0.5 * (a + b);
                    double fm = perigeeAltAtSpeed(r, m, cosG, mu, R) - targetPeriAlt;
                    if ((fa <= 0.0 && fm <= 0.0) || (fa >= 0.0 && fm >= 0.0)) {
                        a = m; fa = fm;
                    } else {
                        b = m;
                    }
                }
                double vRoot = 0.5 * (a + b);
                double d = Math.abs(vRoot - vCur);
                if (d < bestRootDist) {
                    bestRootDist = d;
                    bestRoot = vRoot;
                }
            }
            prevV = v;
            prevF = f;
        }
        if (bestRoot > 0.0) {
            return bestRoot; // 取距当前速度最近的真实根（Δv 最小的可行修正）
        }
        // 无变号（极端构型）：退回最接近目标近地点的采样点
        return nearestV;
    }

    private static double perigeeAltAtSpeed(double r, double v, double cosG, double mu, double R) {
        double sin2 = Math.max(0.0, 1.0 - cosG * cosG);
        double h = r * v * Math.sqrt(sin2);
        double energy = 0.5 * v * v - mu / r;
        double e2 = 1.0 + 2.0 * energy * h * h / (mu * mu);
        double ecc = Math.sqrt(Math.max(0.0, e2));
        double p = h * h / mu;
        double rp = p / (1.0 + ecc);
        return rp - R;
    }

    /**
     * 求「在月心位置 r 处点火后，立即达到的月心速度向量」，使随后的双曲逃逸出射余速方向 =
     * 给定单位向量 u、大小 = vinf（用于月球 TEI：出射后地心速度 = 月球地心速度 + vinf·u）。
     *
     * <p>推导：双曲轨道偏心率矢量 e_vec 满足在无穷远出射方向 u 上 e_vec·u = -1；
     * 固定 |v| = sqrt(vinf² + 2μ/r)，在由 r̂ 与 u 张成的平面内数值求根，取与当前轨道速度夹角最小（Δv 最小）的解。</p>
     */
    private static double[] hyperbolicExitVelocity(double rx, double ry, double rz,
                                                   double ux, double uy, double uz,
                                                   double vinf, double mu, double cvx, double cvy, double cvz,
                                                   double minPeriRadius) {
        double r = Math.sqrt(rx * rx + ry * ry + rz * rz);
        if (r < 1.0 || mu <= 0.0) {
            return null;
        }
        double e1x = rx / r, e1y = ry / r, e1z = rz / r;
        double u1 = ux * e1x + uy * e1y + uz * e1z;
        double upx = ux - u1 * e1x, upy = uy - u1 * e1y, upz = uz - u1 * e1z;
        double u2 = Math.sqrt(upx * upx + upy * upy + upz * upz);
        double e2x, e2y, e2z;
        if (u2 < 1.0E-7) {
            // u 与 r 平行：任取垂直于 r 的当前速度分量方向作为平面基
            double cx = cvx - (cvx * e1x + cvy * e1y + cvz * e1z) * e1x;
            double cy = cvy - (cvx * e1x + cvy * e1y + cvz * e1z) * e1y;
            double cz = cvz - (cvx * e1x + cvy * e1y + cvz * e1z) * e1z;
            double cl = Math.sqrt(cx * cx + cy * cy + cz * cz);
            if (cl < 1.0E-7) {
                return null;
            }
            e2x = cx / cl; e2y = cy / cl; e2z = cz / cl;
            u2 = 0.0;
        } else {
            e2x = upx / u2; e2y = upy / u2; e2z = upz / u2;
        }
        double vt = Math.sqrt(vinf * vinf + 2.0 * mu / r);
        double A = vt * vt;
        double B = mu / r;
        // f(alpha) = (r/mu)[ u1(A-B) - A cosα(u1 cosα + u2 sinα) ] + 1 = 0
        final int N = 1440;
        double bestErr = Double.MAX_VALUE;
        double bestC = 0.0, bestS = 0.0;
        double prevF = 0.0, prevA = 0.0;
        for (int i = 0; i <= N; i++) {
            double a = 2.0 * Math.PI * i / N;
            double f = funcExitAngle(a, A, B, r, mu, u1, u2);
            if (i > 0 && ((prevF <= 0.0 && f >= 0.0) || (prevF >= 0.0 && f <= 0.0))) {
                double lo = prevA, hi = a, flo = prevF;
                for (int it = 0; it < 45; it++) {
                    double mid = 0.5 * (lo + hi);
                    double fm = funcExitAngle(mid, A, B, r, mu, u1, u2);
                    if ((flo <= 0.0 && fm <= 0.0) || (flo >= 0.0 && fm >= 0.0)) {
                        lo = mid; flo = fm;
                    } else {
                        hi = mid;
                    }
                }
                double ar = 0.5 * (lo + hi);
                double ca = Math.cos(ar), sa = Math.sin(ar);
                double vx = vt * (ca * e1x + sa * e2x);
                double vy = vt * (ca * e1y + sa * e2y);
                double vz = vt * (ca * e1z + sa * e2z);
                // 过滤会撞上月面的根：反解偏心率/角动量求近月点半径
                double hx2 = ry * vz - rz * vy;
                double hy2 = rz * vx - rx * vz;
                double hz2 = rx * vy - ry * vx;
                double h2 = Math.sqrt(hx2 * hx2 + hy2 * hy2 + hz2 * hz2);
                double v2 = vx * vx + vy * vy + vz * vz;
                double rdotv = rx * vx + ry * vy + rz * vz;
                double evx = ((v2 - mu / r) * rx - rdotv * vx) / mu;
                double evy = ((v2 - mu / r) * ry - rdotv * vy) / mu;
                double evz = ((v2 - mu / r) * rz - rdotv * vz) / mu;
                double evec = Math.sqrt(evx * evx + evy * evy + evz * evz);
                double rp = (h2 * h2 / mu) / Math.max(1.0E-9, 1.0 + evec);
                if (rp < minPeriRadius) {
                    prevF = f;
                    prevA = a;
                    continue;
                }
                // 只接受「出射渐近线方向 = 目标 u」的那个根（e·u=-1 同时包含入射渐近线的镜像解，
                // 选错会烧成朝月球/离心方向飞，星图冲出去）
                double phx = evx / Math.max(1.0E-9, evec);
                double phy = evy / Math.max(1.0E-9, evec);
                double phz = evz / Math.max(1.0E-9, evec);
                double hhx = hx2 / Math.max(1.0E-9, h2);
                double hhy = hy2 / Math.max(1.0E-9, h2);
                double hhz = hz2 / Math.max(1.0E-9, h2);
                // qhat = hhat × phat
                double qhx = hhy * phz - hhz * phy;
                double qhy = hhz * phx - hhx * phz;
                double qhz = hhx * phy - hhy * phx;
                double sinInf = Math.sqrt(Math.max(0.0, 1.0 - 1.0 / (evec * evec)));
                double outx = (-1.0 / evec) * phx + sinInf * qhx;
                double outy = (-1.0 / evec) * phy + sinInf * qhy;
                double outz = (-1.0 / evec) * phz + sinInf * qhz;
                if (outx * ux + outy * uy + outz * uz < 0.995) {
                    prevF = f;
                    prevA = a;
                    continue;
                }
                // 取与当前轨道速度最接近（点火 Δv 最小）的那个根
                double ddx = vx - cvx, ddy = vy - cvy, ddz = vz - cvz;
                double err = ddx * ddx + ddy * ddy + ddz * ddz;
                if (err < bestErr) {
                    bestErr = err;
                    bestC = ca;
                    bestS = sa;
                }
            }
            prevF = f;
            prevA = a;
        }
        if (bestErr == Double.MAX_VALUE) {
            return null;
        }
        return new double[]{vt * (bestC * e1x + bestS * e2x), vt * (bestC * e1y + bestS * e2y),
                vt * (bestC * e1z + bestS * e2z)};
    }

    private static double funcExitAngle(double a, double A, double B, double r, double mu,
                                        double u1, double u2) {
        double c = Math.cos(a), s = Math.sin(a);
        double term = u1 * (A - B) - A * c * (u1 * c + u2 * s);
        return (r / mu) * term + 1.0;
    }

    /** 月心双曲逃逸从近月点附近飞到月球 SOI 边界所需时间（s，用于预判月球公转后的地心速度方向）。 */
    private static double moonEscapeTimeToSoi(double vinf, double mu, double rNow, double soi) {
        if (vinf < 1.0) {
            return 0.0;
        }
        double a = mu / (vinf * vinf);
        double e = 1.0 + rNow * vinf * vinf / mu;
        double coshH = (soi / a + 1.0) / Math.max(1.0 + 1.0E-9, e);
        if (coshH <= 1.0) {
            return 0.0;
        }
        double H = Math.log(coshH + Math.sqrt(coshH * coshH - 1.0));
        double sinhH = Math.sqrt(Math.max(0.0, coshH * coshH - 1.0));
        return Math.sqrt(a * a * a / mu) * Math.max(0.0, e * sinhH - H);
    }

    /** 当前停泊轨道上选择月球 TEI 最省 Δv 的点火位置（半径 r 近似圆轨道采样 72 点），返回单位半径方向。 */
    private static double[] bestMoonTeiBurnDir(LunarFlight f, double ux, double uy, double uz, double vinf,
                                               double minPeriRadius) {
        double rx = f.px(), ry = f.py(), rz = f.pz();
        double vx = f.vx(), vy = f.vy(), vz = f.vz();
        double r = Math.sqrt(rx * rx + ry * ry + rz * rz);
        double mu = f.mu();
        if (r < 1.0) {
            return null;
        }
        double rhatx = rx / r, rhaty = ry / r, rhatz = rz / r;
        double hx = ry * vz - rz * vy;
        double hy = rz * vx - rx * vz;
        double hz = rx * vy - ry * vx;
        double hl = Math.sqrt(hx * hx + hy * hy + hz * hz);
        if (hl < 1.0E-6) {
            return null;
        }
        double nx = hx / hl, ny = hy / hl, nz = hz / hl;
        double tx = ny * rhatz - nz * rhaty;
        double ty = nz * rhatx - nx * rhatz;
        double tz = nx * rhaty - ny * rhatx;
        double vc = Math.sqrt(mu / r);
        double bestDv = Double.MAX_VALUE;
        double[] best = null;
        for (int i = 0; i < 72; i++) {
            double a = 2.0 * Math.PI * i / 72.0;
            double ca = Math.cos(a), sa = Math.sin(a);
            double dx = ca * rhatx + sa * tx;
            double dy = ca * rhaty + sa * ty;
            double dz = ca * rhatz + sa * tz;
            double cvx = vc * (-sa * rhatx + ca * tx);
            double cvy = vc * (-sa * rhaty + ca * ty);
            double cvz = vc * (-sa * rhatz + ca * tz);
            double[] tv = hyperbolicExitVelocity(dx * r, dy * r, dz * r, ux, uy, uz, vinf, mu,
                    cvx, cvy, cvz, minPeriRadius);
            if (tv == null) {
                continue;
            }
            double ddx = tv[0] - cvx, ddy = tv[1] - cvy, ddz = tv[2] - cvz;
            double dv = Math.sqrt(ddx * ddx + ddy * ddy + ddz * ddz);
            if (dv < bestDv) {
                bestDv = dv;
                best = new double[]{dx, dy, dz, tv[0], tv[1], tv[2], dv};
            }
        }
        return best;
    }

    /**
     * 当前停泊轨道（开普勒）从此刻飞到「半径指向 rb 方向」所需时间（秒，正向，0..一个周期）。
     * 用精确轨道周期/偏近点角换算，而不是 2πr²/h 近似 —— 火星/金星等要等数月窗口、绕行上千圈，
     * 近似周期累计相位误差会把点火点甩偏半圈（返航会朝外太阳系飞去）。
     */
    private static double timeToDirectionOnOrbit(LunarFlight f, double bx, double by, double bz,
                                                 LunarFlight.Orbit o) {
        double r = Math.max(1.0, f.r());
        double rx = f.px() / r, ry = f.py() / r, rz = f.pz() / r;
        double bl = Math.sqrt(bx * bx + by * by + bz * bz);
        if (!(bl > 1.0E-9)) {
            return 0.0;
        }
        bx /= bl; by /= bl; bz /= bl;
        double hx = f.py() * f.vz() - f.pz() * f.vy();
        double hy = f.pz() * f.vx() - f.px() * f.vz();
        double hz = f.px() * f.vy() - f.py() * f.vx();
        double hm = Math.sqrt(hx * hx + hy * hy + hz * hz);
        if (hm < 1.0E-6) {
            return 0.0;
        }
        double nx = hx / hm, ny = hy / hm, nz = hz / hm;
        double cosT = rx * bx + ry * by + rz * bz;
        double sinT = (ry * bz - rz * by) * nx + (rz * bx - rx * bz) * ny + (rx * by - ry * bx) * nz;
        double theta = Math.atan2(sinT, cosT);
        if (theta < 0.0) {
            theta += 2.0 * Math.PI;
        }
        double mu = f.mu();
        double a = o.semiMajor;
        if (!(a > 0.0) || !o.bound) {
            double omega = hm / (r * r);
            return theta / Math.max(1.0E-9, omega);
        }
        double n = Math.sqrt(mu / (a * a * a));
        // 显式偏心率矢量求当前真近点角（不依赖 Orbit 缓存的符号约定；近圆时直接 θ/n）
        double rpx = f.px(), rpy = f.py(), rpz = f.pz();
        double vx = f.vx(), vy = f.vy(), vz = f.vz();
        double evx = (vy * hz - vz * hy) / mu - rx;
        double evy = (vz * hx - vx * hz) / mu - ry;
        double evz = (vx * hy - vy * hx) / mu - rz;
        double e = Math.sqrt(evx * evx + evy * evy + evz * evz);
        if (e < 1.0E-5) {
            return theta / Math.max(1.0E-9, n);
        }
        double cosNu = (evx * rx + evy * ry + evz * rz) / e;
        // sinν = ((e_vec × rhat) · n) / e
        double cx = evy * rz - evz * ry;
        double cy = evz * rx - evx * rz;
        double cz = evx * ry - evy * rx;
        double sinNu = (cx * nx + cy * ny + cz * nz) / e;
        double nuCur = Math.atan2(sinNu, cosNu);
        double nuB = nuCur + theta;
        double eCur = eccentricAnomaly(nuCur, e);
        double eB = eccentricAnomaly(nuB, e);
        double mCur = eCur - e * Math.sin(eCur);
        double mB = eB - e * Math.sin(eB);
        double dm = ((mB - mCur) % (2.0 * Math.PI) + 2.0 * Math.PI) % (2.0 * Math.PI);
        return dm / Math.max(1.0E-9, n);
    }

    private static double eccentricAnomaly(double nu, double e) {
        return 2.0 * Math.atan2(Math.sqrt(Math.max(0.0, 1.0 - e)) * Math.sin(nu * 0.5),
                Math.sqrt(1.0 + e) * Math.cos(nu * 0.5));
    }

    /**
     * 返航地球控制（2026-12-23 全流程物理）：
     * phase0 起飞垂直上升 → phase1 上升入环（目标天体低轨，平面含返回注入方向）
     * → phase2 等窗口/对准 + 返回地球注入点火（月球 TEI / 火星金星日心返回）
     * → phase3 返航滑行（N 体；行星返回含射击法中途修正；月球脱离 SOI 后由服务层切地球中心系）
     * → phase4 地球中心系中途修正/滑行（瞄准再入走廊 80 km 近地点）
     * → phase5 滑行进入大气，卡门线处由 VoidService 转入主世界实机再入（RCS/开伞/触地）。
     */
    private void controlReturn(LunarFlight f, RocketSpec spec, int stageMask, RocketKind kind, Control out) {
        out.autopilot = false;
        out.external = false;
        out.hasDir = false;
        out.throttle = 0;
        CelestialBodies.Body home = f.centerBody();

        // ── 已在地球中心系：地球再入走廊修正 + 滑行 ──
        if (home == CelestialBodies.EARTH) {
            if (phase < 4) {
                phase = 4;
                subPhase = 0;
                phaseT = f.missionTime();
            }
            if (!f.launched()) {
                out.throttle = 0;
                out.autopilot = false;
                out.external = false;
                out.hasDir = false;
                if (phase == 6) {
                    done(String.format(java.util.Locale.ROOT, "返航完成：程序控制再入着陆地球（高度 %.0f m，触地 %.1f m/s）",
                            f.altitude(), f.lastTouchdownMps()));
                } else {
                    statusMsg = "已在地球表面：返航完成";
                }
                return;
            }
            // 2026-12-24 用户定稿（质子号）：着陆级（三级）把返回器送回地球，到大气层附近（≤115 km）抛弃着陆级，
            // 只留返回舱单独再入伞降。放在最前面判定：无论当前处于 corridor 完成（phase 5）还是直接切再入（phase 6）都先抛。
            boolean protonCapsuleReady = spec == RocketSpec.PROTON && (stageMask & 7) == 4 && !f.isCapsuleOnly()
                    && f.launched() && f.altitude() <= 115_000.0
                    && (phase == 5 || phase == 6
                    || (phase >= 4 && f.altitude() <= LunarFlight.KARMAN_ALT_M && f.vr() < -1.0));
            if (protonCapsuleReady) {
                out.capsuleOnly = true;
                statusMsg = "返航地球：抛弃着陆级，返回舱单独再入";
                return;
            }
            // 大气再入段（由 VoidService 终端转场在卡门线 100 km 切入主世界后保持电脑 armed）：
            // 程序代替玩家操纵 RCS（防热大底迎风）并自动开伞，直到触地。
            if (phase == 6 || (phase >= 4 && f.altitude() <= LunarFlight.KARMAN_ALT_M && f.vr() < -1.0)) {
                if (phase != 6) {
                    phase = 6;
                    subPhase = 0;
                    phaseT = f.missionTime();
                }
                out.autopilot = false;
                out.external = true;
                out.hasDir = true;
                out.throttle = 0;
                double[] wv = f.relativeVelocity();
                double ws = Math.sqrt(wv[0] * wv[0] + wv[1] * wv[1] + wv[2] * wv[2]);
                double r6 = Math.max(1.0, f.r());
                if (ws > 2.0) {
                    // 箭尖指向相对来流反方向 = 底部防热大底迎风（RCS 姿态保持）
                    out.dx = -wv[0] / ws;
                    out.dy = -wv[1] / ws;
                    out.dz = -wv[2] / ws;
                } else {
                    out.dx = f.px() / r6;
                    out.dy = f.py() / r6;
                    out.dz = f.pz() / r6;
                }
                double alt6 = f.altitude();
                boolean chuteNote = false;
                if (!f.chuteDeployed() && alt6 <= 2_000.0 && f.vr() < -3.0) {
                    if (f.deployChute()) {
                        chuteNote = true;
                    }
                }
                statusMsg = String.format(java.util.Locale.ROOT,
                        "地球再入（程序 RCS 调姿%s）：高度 %.1f km，速度 %.0f m/s，垂直 %.0f m/s",
                        f.chuteDeployed() ? "·已开伞减速" : "·等待开伞高度",
                        alt6 / 1000.0, f.speed(), f.vr());
                if (chuteNote) {
                    statusMsg = String.format(java.util.Locale.ROOT,
                            "地球再入（程序）：高度 %.1f km 已自动开伞，RCS 保持防热大底迎风下降", alt6 / 1000.0);
                }
                return;
            }
            if (phase == 4) {
                LunarFlight.Orbit o = f.orbit();
                boolean good = Double.isFinite(o.periAlt) && o.periAlt <= 60_000.0 && o.periAlt > -f.bodyRadius() * 0.9;
                if (good) {
                    phase = 5;
                    subPhase = 0;
                    phaseT = f.missionTime();
                    double etaC = earthEntryEtaSec(f);
                    statusMsg = String.format(java.util.Locale.ROOT,
                            "返回轨道已对准：近地点 %.0f km，距地球 %.1f 万 km%s",
                            Math.max(0.0, o.periAlt) / 1000.0, f.r() / 1.0E7,
                            etaC > 0 ? String.format(java.util.Locale.ROOT, "，约 %.1f 天后进入大气层", etaC / 86_400.0) : "");
                    return;
                }
                double r = Math.max(1.0, f.r());
                double v = Math.max(1.0, f.speed());
                double ux = f.px() / r, uy = f.py() / r, uz = f.pz() / r;
                double cosG = (f.vx() * ux + f.vy() * uy + f.vz() * uz) / v;
                // 目标近地点 20 km（留出余量；大气顶 70 km，只有 ≤60 km 才算真正再入走廊）
                double vDes = speedForPerigee(r, cosG, LunarFlight.MU_EARTH, LunarFlight.R_EARTH, 20_000.0, v);
                if (vDes <= 0.0) {
                    phase = 5;
                    subPhase = 0;
                    phaseT = f.missionTime();
                    return;
                }
                out.autopilot = false;
                out.external = true;
                out.hasDir = true;
                double dirx = f.vx() / v, diry = f.vy() / v, dirz = f.vz() / v;
                double errDv = Math.abs(vDes - v);
                boolean stopped = errDv < 0.04 || velocityBurn(f, spec, stageMask, out,
                        dirx * vDes, diry * vDes, dirz * vDes, 0.08, 1.2);
                LunarFlight.Orbit oo = f.orbit();
                double peri = oo.periAlt;
                // 必须真正进入大气层（大气顶 70 km）：近地点 ≤60 km 才算再入走廊
                boolean goodNow = Double.isFinite(peri) && peri <= 60_000.0 && peri > -f.bodyRadius() * 0.9;
                // 2026-12-27 修复「返回段一抽一抽点火/不加速」根因之一：
                // 旧逻辑只要近地点刚掉到 60 km 就切 phase5 并关油门，实际只烧了 1~2 m/s，走廊余量为 0；
                // 日月潮汐影响下 1 小时后近地点又回到 60+ km → phase5 继续微修正，循环触发。
                // 现在必须把闭环速度真正烧到目标附近（errDv < 0.5 m/s ≈ 近地点 20 km 靶值）才切 phase5，
                // 留足余量让后续纯滑行快进一次跨多圈。
                if (goodNow && errDv < 0.5) {
                    phase = 5;
                    subPhase = 0;
                    phaseT = f.missionTime();
                    out.throttle = 0;
                    out.external = false;
                    out.hasDir = false;
                    double etaC = earthEntryEtaSec(f);
                    statusMsg = String.format(java.util.Locale.ROOT,
                            "返回轨道已对准：近地点 %.0f km，距地球 %.1f 万 km%s",
                            peri / 1000.0, f.r() / 1.0E7,
                            etaC > 0 ? String.format(java.util.Locale.ROOT, "，约 %.1f 天后进入大气层", etaC / 86_400.0) : "");
                    return;
                }
                if (stopped) {
                    // 本轮小修正把速度调到目标但近地点仍偏高：下一 tick 继续（不强行进入 phase5）
                    out.throttle = 0;
                }
                if (out.throttle <= 0) {
                    double[] nz0 = f.attitude().noseInertial();
                    double dl0 = Math.sqrt(dirx * dirx + diry * diry + dirz * dirz);
                    double al0 = dl0 > 1.0E-9 ? (nz0[0] * dirx + nz0[1] * diry + nz0[2] * dirz) / dl0 : 0.0;
                    if (al0 < 0.985) {
                        double ang = Math.toDegrees(Math.acos(Math.max(-1.0, Math.min(1.0, al0))));
                        statusMsg = String.format(java.util.Locale.ROOT,
                                "返回轨道修正：先调姿对准反推方向（还差 %.0f°，对准后自动点火，需 Δv %.1f m/s）",
                                ang, errDv);
                        return;
                    }
                }
                statusMsg = String.format(java.util.Locale.ROOT,
                        "返回轨道修正：距地球 %.1f 万 km，近地点 %.0f km → 目标 20 km（需 Δv %.1f m/s）",
                        f.r() / 1.0E7, peri / 1000.0, errDv);
                return;
            }
            // 2026-12-27 修复「接近地球被弹出」的另一半原因：进入地球 SOI 时算出的双曲轨道近地点是
            // 按「地心纯二体」得到的（例：-109 km，看似直冲大气），但 phase 5 实际用 N 体 + 日月潮汐滑行，
            // 3.6 天下降过程中月球/太阳摄动会把真实近地点抬到 ~522 km —— 擦着大气顶飞过去又被甩回深空，
            // 旧代码 phase 5 只会滑行/抛级，没有任何走廊维持。现在 phase 5（105 km 以上、尚未再入）持续监测
            // 当前轨道的近地点：若偏高（>60 km，会擦过大气）或过低（<-0.9R），就按原 phase 4 同一套
            // speedForPerigee 闭环点火把近地点重新压回 20 km 再入走廊；正常在走廊内则保持关机滑行。
            if (phase == 5 && f.launched() && f.altitude() > 105_000.0) {
                LunarFlight.Orbit o5 = f.orbit();
                boolean good5 = Double.isFinite(o5.periAlt) && o5.periAlt <= 60_000.0
                        && o5.periAlt > -f.bodyRadius() * 0.9;
                // 2026-12-27 修复「返回段一抽一抽点火/一直不加速」：
                // 旧逻辑只要近地点刚掉到 ≤60 km 就立刻关油门（goodNow5），每轮只修正 0.5~2 m/s，压到 59 km
                // 就停；下一小时潮汐漂移把近地点抬回 60+ km → 又 1 tick 微点火 → 每次点火强制 5 s 实时冷却，
                // 实际 90% 时间在冷却中，观感是「每 5 秒抽一下点火、不时间加速」。
                // 现在用 subPhase 作「修正进行中」锁存：一旦触发就把闭环烧到目标速度附近（errDv5 < 0.4 m/s，
                // 近地点真正压回 ≈20 km 靶值）才结束；此后 20→60 km 的余量可纯滑行快进约 10 小时才需再修。
                if (!good5) {
                    subPhase = 1;
                }
                if (subPhase == 1) {
                    double r5 = Math.max(1.0, f.r());
                    double v5 = Math.max(1.0, f.speed());
                    double ux5 = f.px() / r5, uy5 = f.py() / r5, uz5 = f.pz() / r5;
                    double cosG5 = (f.vx() * ux5 + f.vy() * uy5 + f.vz() * uz5) / v5;
                    double vDes5 = speedForPerigee(r5, cosG5, LunarFlight.MU_EARTH, LunarFlight.R_EARTH, 20_000.0, v5);
                    if (vDes5 > 0.0) {
                        out.autopilot = false;
                        out.external = true;
                        out.hasDir = true;
                        double dirx5 = f.vx() / v5, diry5 = f.vy() / v5, dirz5 = f.vz() / v5;
                        double errDv5 = Math.abs(vDes5 - v5);
                        if (errDv5 < 0.4) {
                            subPhase = 0; // 修正完成 → 回到纯滑行快进
                            out.throttle = 0;
                            out.external = false;
                            out.hasDir = false;
                            LunarFlight.Orbit o5b = f.orbit();
                            statusMsg = String.format(java.util.Locale.ROOT,
                                    "再入走廊已修正：近地点 %.0f km，距地球 %.1f 万 km（继续滑行等待再入）",
                                    o5b.periAlt / 1000.0, f.r() / 1.0E7);
                            return;
                        }
                        velocityBurn(f, spec, stageMask, out,
                                dirx5 * vDes5, diry5 * vDes5, dirz5 * vDes5, 0.08, 1.2);
                        statusMsg = String.format(java.util.Locale.ROOT,
                                "再入走廊维持：近地点 %.0f km → 目标 20 km，距地球 %.1f 万 km（需 Δv %.1f m/s）",
                                o5.periAlt / 1000.0, f.r() / 1.0E7, errDv5);
                        return;
                    }
                    subPhase = 0; // 目标速度无解：放弃修正，交回纯滑行
                }
            }
            // phase 5：滑行进入大气层；在 115 km 前抛离服务舱/上面级（登月二级 / 质子二级），
            // 返回舱单独再入（带着几十吨空壳会拖慢减速并让伞降速度超限；抛级必须放在再入走廊修正完成之后，
            // 否则修正会只剩返回舱小油箱 → 报「燃料不足」）。
            out.throttle = 0;
            out.external = false;
            out.hasDir = false;
            if (f.launched() && f.altitude() <= 115_000.0) {
                if (spec == RocketSpec.PROTON && (stageMask & 7) == 4) {
                    // 质子号：三级（着陆级）送返回地球 → 大气层附近抛弃着陆级，仅返回舱再入伞降
                    if (!f.isCapsuleOnly()) {
                        out.capsuleOnly = true;
                        statusMsg = "返航地球：抛弃着陆级，返回舱单独再入";
                        return;
                    }
                } else {
                    int lowerBit = (stageMask & 1) != 0 ? 1 : ((stageMask & 2) != 0 ? 2 : 0);
                    if (lowerBit != 0) {
                        out.jettison = true;
                        out.jettisonBit = lowerBit;
                        statusMsg = "返航地球：抛离服务舱/上面级，返回舱单独再入";
                        return;
                    }
                }
            }
            double eta5 = earthEntryEtaSec(f);
            statusMsg = String.format(java.util.Locale.ROOT,
                    "返回地球滑行中：距地球 %.1f 万 km，速度 %.1f km/s%s（距离还远，可时间加速）",
                    f.r() / 1.0E7, f.speed() / 1000.0,
                    eta5 > 0 ? String.format(java.util.Locale.ROOT, "，约 %.1f 天后进入大气层", eta5 / 86_400.0) : "");
            return;
        }

        double parkAlt = home == CelestialBodies.MOON ? 100_000.0 : 150_000.0;
        double mu = home.mu();
        double R = home.radius();

        // 2026-12-24 用户定稿（再次强调）：飞行器已在轨（绕当前天体飞行的闭合轨道）时选择「返航」=
        // 不再做任何「表面起飞/垂直上升」动作，直接以当前停泊轨道进入返回地球注入程序（phase 2）；
        // 绕地球轨道时上面 home==EARTH 分支已直接进入离轨再入着陆程序。
        if (phase == 0 && f.launched()) {
            LunarFlight.Orbit oo0 = f.orbit();
            // 仅在「返航程序一开始就已在近圆停泊轨道」时才跳过表面起飞；
            // 原来 phase<2 + 仅 peri>30km 会在上升段到达 150×32km 弹道椭圆时误判为停泊轨道直接跳注入，
            // 火星稀薄大气里 32km 近点三天内衰减到角动量≈0 → "返航失败：停泊轨道角动量为零"。
            boolean circularPark = Math.abs(oo0.periAlt - oo0.apoAlt) < 25_000.0
                    && oo0.periAlt > 40_000.0;
            if (oo0.bound && circularPark && f.altitude() > 30_000.0) {
                phase = 2;
                subPhase = 0;
                phaseT = f.missionTime();
                retAligned = false;
                retBurnAt = -1.0;
                retTvValid = false;
                out.throttle = 0;
                out.autopilot = false;
                out.external = false;
                out.hasDir = false;
                statusMsg = String.format(java.util.Locale.ROOT,
                        "已在环%s停泊轨道：跳过表面起飞，直接计算返回地球注入窗口（剩余 Δv %.0f m/s）",
                        home.zhName(), f.dvTotal(stageMask));
                return;
            }
        }
        // ── phase 0：从目标天体表面起飞（垂直上升；返航前回收降落伞重新装伞） ──
        if (phase == 0) {
            if (f.chuteDeployed()) {
                f.stowChute();
            }
            if (f.launched() && (f.altitude() > 120.0 || (f.altitude() > 40.0 && f.verticalSpeed() > 90.0))) {
                phase = 1;
                phaseT = f.missionTime();
            } else {
                double r = Math.max(1.0, f.r());
                double ux = f.px() / r, uy = f.py() / r, uz = f.pz() / r;
                out.autopilot = false;
                out.external = true;
                out.hasDir = true;
                out.dx = ux;
                out.dy = uy;
                out.dz = uz;
                out.throttle = 100;
                statusMsg = String.format(java.util.Locale.ROOT,
                        "返航起飞（%s）：垂直上升中，高度 %.0f m，剩余 Δv %.0f m/s",
                        home.zhName(), f.altitude(), f.dvTotal(stageMask));
                return;
            }
        }

        // ── phase 1：上升入环（短促满推力抬升远地点 → 弹道滑行（可自动加速）→ 远地点圆化） ──
        if (phase == 1) {
            double r = Math.max(1.0, f.r());
            double ux = f.px() / r, uy = f.py() / r, uz = f.pz() / r;
            double alt = Math.max(0.0, r - R);
            double vr = f.vx() * ux + f.vy() * uy + f.vz() * uz;
            // 轨道面顺行切向：初速近垂直时以 v∞ 水平投影定轨道面，其余按实际角动量顺行
            double[] inj = returnInjectionVector(f, home, parkAlt);
            double dInj = inj[0] * ux + inj[1] * uy + inj[2] * uz;
            double hx = inj[0] - dInj * ux, hy = inj[1] - dInj * uy, hz = inj[2] - dInj * uz;
            double hl = Math.sqrt(hx * hx + hy * hy + hz * hz);
            if (hl < 1.0E-4) {
                double[] th = progradeTangent(f);
                hx = th[0]; hy = th[1]; hz = th[2];
            } else {
                hx /= hl; hy /= hl; hz /= hl;
            }
            double qox = f.py() * f.vz() - f.pz() * f.vy();
            double qoy = f.pz() * f.vx() - f.px() * f.vz();
            double qoz = f.px() * f.vy() - f.py() * f.vx();
            double qom = Math.sqrt(qox * qox + qoy * qoy + qoz * qoz);
            if (qom > 1.0E-3) {
                double nxx = qox / qom, nyy = qoy / qom, nzz = qoz / qom;
                double tx = nyy * uz - nzz * uy;
                double ty = nzz * ux - nxx * uz;
                double tz = nxx * uy - nyy * ux;
                double tl = Math.sqrt(tx * tx + ty * ty + tz * tz);
                if (tl > 1.0E-6) {
                    hx = tx / tl; hy = ty / tl; hz = tz / tl;
                }
            }
            double g = mu / (r * r);
            LunarFlight.Orbit o = f.orbit();
            double aMaxEst = Math.max(0.1, maxThrustAccel(f, spec, stageMask));
            // 圆化点火提前量：按「圆化所需 Δv ÷ 推力加速度」估点火时长，提前一点起飞，正好在远地点烧完。
            double circLead = 3.0 + Math.max(0.0, Math.sqrt(mu / (R + Math.max(parkAlt, alt))) - (f.vx() * hx + f.vy() * hy + f.vz() * hz)) / aMaxEst;
            circLead = clamp(circLead, 4.0, 60.0);
            // 2026-12-26：圆化时机按「是否已到远地点」来定，而不是一过停车高度就点火：
            // 还在快速爬升的转移椭圆应该在远地点附近圆化（顺行点火抬高近地点），
            // 提前在上升段圆化只能靠向内「倒扣喷」压掉径向速度，而上升段禁止倒扣 → 永远追不上目标。
            // 只有已经高过停车高度且不再明显爬升（下降 / 已近圆 / 已接近远地点 / 非束缚）时才就地圆化；
            // 正在爬升去远地点途中的，下面走「滑行等远地点」分支。
            boolean abovePark = alt >= parkAlt - 8_000.0;
            boolean nearCircular = o.bound && (o.apoAlt - o.periAlt) < 25_000.0;
            boolean circularizing;
            if (abovePark) {
                // 2026-12-27：圆化锁存 —— 到达/临近远地点后的圆化过程必须一次连续烧完，
                // 否则「顺行点火 → timeToApo 变大 → circularizing 变回 false → coastToApo 又关火」
                // 会在远地点附近每 0.1~0.5 s 开关一次油门（高推重比末级圆化时肉眼看就是引擎狂闪）。
                if (vr <= 0.5 || nearCircular || !o.bound || (o.bound && o.timeToApoSec < circLead)) {
                    circLatch = true;
                }
                circularizing = circLatch;
            } else {
                circLatch = false;
                circularizing = o.bound && o.timeToApoSec < Math.min(20.0, circLead + 2.0)
                        && o.apoAlt > parkAlt - 12_000.0;
            }
            // 2026-12-26：圆化目标高度按当前状态自适应：在停泊轨道以下照旧瞄准 parkAlt；
            // 如果已经高于/接近停泊轨道（上升冲高 / 从更高轨道回来 / 远地点圆化），就地按当前高度圆化 ——
            // 旧逻辑始终死盯 parkAlt，从 180 km 往 100 km 慢吞吞下降要几十分钟且几乎不点火，
            // 表现为「返航程序停在这里一动不动」。
            double circAlt = circularizing ? Math.max(alt, parkAlt - 8_000.0) : parkAlt;
            // 2026-12-27：有大气天体把上升段关机的远地点目标抬高 6 km（156 km 而非 150 km）——
            // 关火后还要从 ~50 km 靠惯性爬出大气，沿途火星高层稀薄大气阻力会吃掉几十 m/s（远地点掉 10~20 km），
            // 旧目标刚好卡在 150 km 边缘，阻力一拉就掉到停机高度以下 → 反复补火、永远在大气里蹭。
            boolean atmoBody = f.atmosphere() != null && f.atmosphere().hasAtmosphere() && f.atmosphere().rho0() > 1.0E-3;
            double apoGoal = parkAlt + (atmoBody ? 6_000.0 : 0.0);
            double ra = R + (circularizing ? circAlt : apoGoal);
            double vcF = Math.sqrt(mu / ra);
            double vEll = Math.sqrt(Math.max(0.0, mu * (2.0 / r - 2.0 / (r + ra))));
            double vtAlong = f.vx() * hx + f.vy() * hy + f.vz() * hz;

            // 滑行锁存（带滞回）：远地点抬到目标附近即关机滑行；滑行途中因阻力远地点回落，
            // 只要还高于 parkAlt-12 km 就继续滑行（等快到时再圆化/补火），低于则解除锁存重新加速。
            if (o.bound && o.apoAlt >= apoGoal - 2_000.0) {
                retCoast = true;
            }
            if (retCoast && (!o.bound || o.apoAlt < parkAlt - 12_000.0 || (abovePark && circularizing))) {
                retCoast = false;
            }
            // 2026-12-27：检测到「已经在滑行段（锁存）」时一律保持关机滑行，不再按阈值 ±2 km 抖振开关引擎；
            // 新进入滑行仍要求 vr>5 且尚未到停车高度，避免上升中途误切。
            boolean coastToApo = o.bound && (retCoast
                    ? (alt < parkAlt - 4_000.0 || abovePark)
                    : ((vr > 5.0 && alt < parkAlt - 8_000.0 && o.apoAlt >= apoGoal - 2_000.0)
                        || (abovePark && !circularizing)));
            if (coastToApo) {
                out.autopilot = false;
                out.external = true;
                out.hasDir = true;
                out.dx = hx; out.dy = hy; out.dz = hz;
                out.throttle = 0;
                statusMsg = String.format(java.util.Locale.ROOT,
                        "返航上升滑行（%s）：高度 %.1f km，远地点 %.0f km，剩余 Δv %.0f m/s",
                        home.zhName(), alt / 1000.0, o.apoAlt / 1000.0, f.dvTotal(stageMask));
                return;
            }
            double wantVt, wantVr;
            PlanetAtmosphere patm = f.atmosphere();
            boolean denseAtmo = patm.hasAtmosphere() && patm.rho0() > 1.0E-3;
            // 有大气天体：先垂直冲出稠密大气（避免低空高速烧阻力/解），再按转移椭圆加速；真空天体直接重力转弯
            double clearAlt = 0.0;
            if (denseAtmo) {
                clearAlt = patm.scaleHeight() * Math.log(Math.max(10.0, patm.rho0() / 0.005));
                clearAlt = Math.min(clearAlt, patm.topAlt() * 0.92);
                // 2026-12-25：金星浓密大气按低阻上升剖面，垂直爬升段压到 12 km 后即转入椭圆加速，减少重力损失
                if (home == CelestialBodies.VENUS) {
                    clearAlt = Math.min(clearAlt, 2_000.0);
                }
            }
            if (circularizing) {
                wantVt = vcF;
                // 圆化时目标径向速度 = 0：既不在远地点附近向上顶（会把圆轨道又顶成偏心椭圆、多耗一轮），
                // 也不向下压 —— 下方（vr<0）用 aV>0 的向上推力自然刹住下降。
                wantVr = 0.0;
            } else if (denseAtmo && alt < clearAlt) {
                wantVt = 0.0;      // 垂直爬升出大气
                wantVr = 420.0;
            } else if (denseAtmo) {
                if (home == CelestialBodies.VENUS) {
                    // 2026-12-25：金星低阻上升按连续重力转弯（2 km 起逐渐压低俯仰，55 km 全水平），
                    // 不再 12 km 处从垂直瞬间跳到 85° 水平（姿态跟不上→ align 掉阈→关油门→回落翻箭）。
                    double bend = smoothstep(1_000.0, 40_000.0, alt);
                    wantVt = vEll * bend;
                    // 不再全程 420 m/s 硬爬升到 125 km（350 s × 8.87 = 3.1 km/s 重力损失 → 金星返航燃料耗尽）：
                    // 压低垂直速度，靠水平加速把远地点抬到停泊高度后滑行到远地点圆化（标准入轨剖面）。
                    wantVr = Math.max(0.0, Math.min(80.0, (parkAlt - alt) / 200.0));
                } else {
                    wantVt = vEll;
                    wantVr = Math.max(0.0, Math.min(120.0, (parkAlt - alt) / 60.0));
                }
            } else if (alt < 500.0) {
                wantVt = vEll;
                wantVr = 140.0;
            } else {
                wantVt = vEll;
                wantVr = Math.max(0.0, Math.min(80.0, (parkAlt - alt) / 200.0));
            }
            double aMax = Math.max(0.1, maxThrustAccel(f, spec, stageMask));
            double cap = aMax * 0.90;
            double vdx = hx * wantVt + ux * wantVr;
            double vdy = hy * wantVt + uy * wantVr;
            double vdz = hz * wantVt + uz * wantVr;
            double kp = 0.7;
            // 2026-12-26：径向加速度需求必须扣掉离心加速度 vh²/r（V·dV/dt 里的向心项），
            // 否则在高推重比末级（登月二级 TWR≈28）上，误差只剩零点几 m/s² 时算出的 amag 远大于真实需求，
            // 油门/姿态门控会反复关断，轨道长期不圆化。
            double vtNow = Math.max(0.0, f.speed() * f.speed() - vr * vr);
            double aVreq = kp * (wantVr - vr) + g - vtNow / r;
            double vrx = f.vx() * ux + f.vy() * uy + f.vz() * uz;
            double dvx = vdx - f.vx(), dvy = vdy - f.vy(), dvz = vdz - f.vz();
            double dvRad = dvx * ux + dvy * uy + dvz * uz;
            double aHx = kp * (dvx - dvRad * ux);
            double aHy = kp * (dvy - dvRad * uy);
            double aHz = kp * (dvz - dvRad * uz);
            double aHmag = Math.sqrt(aHx * aHx + aHy * aHy + aHz * aHz);
            // 2026-12-27 修复火星/金星返航上升剧烈乱晃：稠密大气垂直爬升段（alt < clearAlt）不做任何水平修正——
            // 目标速度里 wantVt=0，而火箭起飞时自带星球自转的横向惯性速度（火星 ~240 m/s、金星更小、地球 465），
            // 旧逻辑把这 240 m/s 当成误差去抵消：随垂直速度接近 420 m/s，径向油门需求降到低于推力上限，
            // 剩余的横向推力权限突然把指令方向从「竖直」掰到斜向 25°~85°（angErr 瞬间 30°+）→ 姿态对齐门限
            // 把油门切到 0 → 垂直速度回落 → 指令又掰回竖直 → 油门反复开关、目标方向来回甩 → 全程乱晃。
            // 垂直段只沿径向推、保留自转横速（本来就是正确的入轨初速方向），出了大气再开始水平加速。
            if (denseAtmo && alt < clearAlt) {
                aHx = 0.0;
                aHy = 0.0;
                aHz = 0.0;
                aHmag = 0.0;
            }
            // 2026-12-26：上升段不向下「倒扣喷」—— 需要减小上升速度时把径向推力置 0 让重力自然减速，
            // 否则姿态会被指令翻到朝向星球（pitch≈-90°），最小节流脉冲又来回过冲 → 姿态反复翻转、油门锁死。
            double aV = clamp(aVreq, 0.0, cap);
            double aHcap = Math.sqrt(Math.max(0.0, cap * cap - aV * aV));
            if (aHmag > aHcap && aHmag > 1.0E-9) {
                double sc = aHcap / aHmag;
                aHx *= sc; aHy *= sc; aHz *= sc; aHmag = aHcap;
            }
            double ax = aV * ux + aHx;
            double ay = aV * uy + aHy;
            double az = aV * uz + aHz;
            double amag = Math.sqrt(ax * ax + ay * ay + az * az);
            double thrFrac = amag / Math.max(aMax * 0.95, 0.1);
            // 2026-12-26：高推重比末级在停泊高度附近只需 <0.5% 推力，旧阈值 thrFrac>0.004 会把这些
            // 微小修正全部判成 0 → 永远不点火、卡在「高度 xxx km / 垂直 -77 m/s」；
            // 现在只要需求超过极小死区（0.04 m/s² 且 ≥0.06% 推力）就按最小 1% 节流脉冲点火。
            // 死区内不点火、也不把微小残余向量归一化成指令姿态（否则火箭会朝随机方向翻转，
            // 出现 pitch=-75°；真需要点火时对准阈值又把油门锁死）——统一保持顺行切向姿态。
            // 死区按「1% 最小节流能产生的加速度」定比例：需求远小于 1% 油门的推力时干脆不点，
            // 否则最小 1% 脉冲也会过冲 → 修正量正负反复 → 姿态在顺行/倒扣之间来回翻转。
            boolean needBurn = thrFrac > 0.001 && amag > 0.05;
            double dx, dy, dz;
            if (needBurn) {
                dx = ax / amag;
                dy = ay / amag;
                dz = az / amag;
            } else {
                dx = hx;
                dy = hy;
                dz = hz;
            }
            double[] nose = f.attitude().noseInertial();
            double align = nose[0] * dx + nose[1] * dy + nose[2] * dz;
            out.autopilot = false;
            out.external = true;
            out.hasDir = true;
            out.dx = dx; out.dy = dy; out.dz = dz;
            // 金星表面上升：姿态在稀薄化处理下无气动辅助，允许较低对准阈值继续点火（保留 TVC 纠偏力矩）
            double alignMin = (home == CelestialBodies.VENUS && denseAtmo && alt < patm.topAlt()) ? 0.45 : 0.86;
            out.throttle = (align > alignMin && needBurn)
                    ? Math.max(1, Math.min(100, (int) Math.round(100.0 * thrFrac))) : 0;
            double vhCur = Math.sqrt(Math.max(0.0, f.speed() * f.speed() - vr * vr));
            // 2026-12-26：入环判据改为「安全近地点之上的近圆轨道」，不再死卡 parkAlt±20 km；
            // 已就地圆化在更高轨道时同样放行，phase 2 的返回注入按当前圆轨道精确求解。
            double periFloor = (patm != null && patm.hasAtmosphere())
                    ? Math.max(80_000.0, parkAlt - 40_000.0) : Math.max(50_000.0, parkAlt - 25_000.0);
            boolean goodOrbit = o.bound && alt > parkAlt - 8_000.0 && vhCur > vcF - 30.0
                    && Math.abs(vr) < 45.0
                    && o.periAlt > periFloor
                    && (o.apoAlt - o.periAlt) < 8_000.0
                    && o.apoAlt < 1_000_000.0;
            if (goodOrbit) {
                phase = 2;
                subPhase = 0;
                phaseT = f.missionTime();
                retCoast = false;
                circLatch = false;
                retBurnAt = -1.0;
                retAligned = false;
                out.throttle = 0;
                out.external = false;
                out.hasDir = false;
                statusMsg = String.format(java.util.Locale.ROOT,
                        "返航上升入环完成：%s %.0f × %.0f km，开始计算返回地球注入窗口",
                        home.zhName(), o.apoAlt / 1000.0, o.periAlt / 1000.0);
                return;
            }
            statusMsg = String.format(java.util.Locale.ROOT,
                    "返航上升（%s）：高度 %.1f km，水平速度 %.0f / %.0f m/s，垂直 %.0f m/s，剩余 Δv %.0f m/s",
                    home.zhName(), alt / 1000.0, vtAlong, vcF, vr, f.dvTotal(stageMask));
            return;
        }

        // ── phase 2：返回地球注入（等待窗口/轨道对准 → 有限点火进入返回轨迹） ──
        if (phase == 2) {
            double r = Math.max(1.0, f.r());
            double[] inj = returnInjectionVector(f, home, parkAlt);
            double ix = inj[0], iy = inj[1], iz = inj[2], vinf = inj[3];
            if (vinf < 1.0) {
                fail("返航参数异常：无法计算返回注入方向");
                return;
            }
            if (subPhase == 0) {
                out.throttle = 0;
                out.autopilot = false;
                out.external = false;
                out.hasDir = false;
                double rbx, rby, rbz, tAlign;
                LunarFlight.Orbit orbNow = f.orbit();
                double period = orbNow.periodSec > 1.0 ? orbNow.periodSec : 2.0 * Math.PI * Math.sqrt(Math.pow(Math.max(r, 1.0), 3) / mu);
                if (home == CelestialBodies.MOON) {
                    // 月球 TEI（2026-12-23 可靠化）：在停泊轨道上采样 72 个点火点，对每个点精确求
                    // 「使月心出射 v∞ 精确指向 -月球地心速度」的目标速度矢量，选 Δv 最小处点火并锁定。
                    // 只在锁定那一刻算一次（每 tick 只做一次时间换算，避免 72×1440 采样拖慢服务端）。
                    if (!retAligned || retBurnAt < f.missionTime() - 30.0 || !retTvValid) {
                        // 出射 v∞ 必须对准「抵达月球 SOI 边界那一刻」的 -月球地心速度方向：
                        // 月球在 18 小时逃逸期间会公转约 10°，若按点火时刻方向注入，抵达地球时速度会带 180 m/s
                        // 径向分量 → 变成陡峭撞击轨道（再入过载爆/星图异常）。
                        double soiM = SolarEphemeris.soiRadius(CelestialBodies.MOON);
                        // 701: 目标地心转移椭圆在月球距离处速度 va≈185 m/s；月心相对该速度在 SOI 边界应为 va-vM。
                        // 双曲余速 v∞ = sqrt(v_boundary² - 2μ_moon/r_soi)，否则出射后地心速度会小 ~50 m/s、轨道变径向。
                        double vBoundary = Math.max(50.0, 1018.0 - 185.0);
                        double vinfTei = Math.sqrt(Math.max(1.0, vBoundary * vBoundary
                                - 2.0 * mu / soiM));
                        // 用当前轨道高度重新算一次边界相对速度（va 由 returnInjectionVector 给出）
                        double vaNow = Math.sqrt(Math.max(1.0, LunarFlight.MU_EARTH * (2.0 / 384_400_000.0
                                - 2.0 / (384_400_000.0 + CelestialBodies.EARTH.radius() + 80_000.0))));
                        double vmNow = Math.sqrt(Math.max(1.0, LunarFlight.MU_EARTH / 384_400_000.0));
                        double vRelB = Math.max(50.0, vmNow - vaNow);
                        vinfTei = Math.sqrt(Math.max(1.0, vRelB * vRelB - 2.0 * mu / soiM));
                        retVinf = vinfTei;
                        double tof = moonEscapeTimeToSoi(vinfTei, mu, r, soiM);
                        double tEst = f.missionTime() + period * 0.5 + tof;
                        double[] bestDir = null;
                        for (int iter = 0; iter < 2; iter++) {
                            double[] mv = SolarEphemeris.relVel(CelestialBodies.MOON, CelestialBodies.EARTH, tEst);
                            double vml = Math.sqrt(mv[0] * mv[0] + mv[1] * mv[1] + mv[2] * mv[2]);
                            if (vml < 1.0) {
                                break;
                            }
                            double uex = -mv[0] / vml, uey = -mv[1] / vml, uez = -mv[2] / vml;
                            bestDir = bestMoonTeiBurnDir(f, uex, uey, uez, vinfTei,
                                    CelestialBodies.MOON.radius() + 2_000.0);
                            if (bestDir == null) {
                                break;
                            }
                            retDirX = bestDir[0];
                            retDirY = bestDir[1];
                            retDirZ = bestDir[2];
                            retTvx = bestDir[3];
                            retTvy = bestDir[4];
                            retTvz = bestDir[5];
                            double tFirst = timeToDirectionOnOrbit(f, retDirX, retDirY, retDirZ, orbNow);
                            retBurnAt = f.missionTime() + tFirst;
                            tEst = retBurnAt + tof;
                        }
                        if (bestDir == null) {
                            fail("返航失败：无法求解月球返回注入方向，请调整停泊轨道后重试");
                            return;
                        }
                        retTvValid = true;
                        retAligned = true;
                    }
                    rbx = retDirX; rby = retDirY; rbz = retDirZ;
                    tAlign = timeToDirectionOnOrbit(f, rbx, rby, rbz, orbNow);
                } else {
                    double hx = f.py() * f.vz() - f.pz() * f.vy();
                    double hy = f.pz() * f.vx() - f.px() * f.vz();
                    double hz = f.px() * f.vy() - f.py() * f.vx();
                    double hMag = Math.sqrt(hx * hx + hy * hy + hz * hz);
                    if (hMag < 1.0E-3) {
                        fail("返航失败：停泊轨道角动量为零");
                        return;
                    }
                    double nx = hx / hMag, ny = hy / hMag, nz = hz / hMag;
                    double dn = ix * nx + iy * ny + iz * nz;
                    double ux = ix - dn * nx, uy = iy - dn * ny, uz = iz - dn * nz;
                    double ul = Math.sqrt(ux * ux + uy * uy + uz * uz);
                    if (ul < 0.05) {
                        fail("返航失败：停泊轨道面与返回注入方向夹角过大（请手动抛级/调整后再试）");
                        return;
                    }
                    ux /= ul; uy /= ul; uz /= ul;
                    double e = 1.0 + r * vinf * vinf / mu;
                    double alpha = Math.acos(Math.max(-1.0, Math.min(1.0, -1.0 / e)));
                    double ca = Math.cos(-alpha), sa = Math.sin(-alpha);
                    double dot = nx * ux + ny * uy + nz * uz;
                    double crx = ny * uz - nz * uy, cry = nz * ux - nx * uz, crz = nx * uy - ny * ux;
                    rbx = ux * ca + crx * sa + nx * dot * (1.0 - ca);
                    rby = uy * ca + cry * sa + ny * dot * (1.0 - ca);
                    rbz = uz * ca + crz * sa + nz * dot * (1.0 - ca);
                    tAlign = timeToDirectionOnOrbit(f, rbx, rby, rbz, orbNow);
                    double wait = returnWindowSeconds(f, home);
                    if (wait > period * 1.05 + 120.0) {
                        retAligned = false;
                        retBurnAt = f.missionTime() + Math.max(30.0, wait - period * 0.5);
                        statusMsg = String.format(java.util.Locale.ROOT,
                                "环%s停泊轨道等待返回地球窗口：T-%.0f s（约 %.1f 天后；双曲 v∞ ≈%.0f m/s，剩余 Δv %.0f m/s）",
                                home.zhName(), Math.max(0.0, wait), wait / 86_400.0, vinf, f.dvTotal(stageMask));
                        return;
                    }
                    if (!retAligned || retBurnAt < f.missionTime() - 30.0) {
                        retBurnAt = f.missionTime() + tAlign;
                        retAligned = true;
                    }
                }
                double untilBurn = Math.max(0.0, retBurnAt - f.missionTime());
                statusMsg = String.format(java.util.Locale.ROOT,
                        "环%s停泊轨道准备返回地球注入：T-%.0f s（注入点相位 %.0f s，双曲 v∞ ≈%.0f m/s，剩余 Δv %.0f m/s）",
                        home.zhName(), untilBurn, tAlign, vinf, f.dvTotal(stageMask));
                if (untilBurn <= 8.0) {
                    subPhase = 1;
                    phaseT = f.missionTime();
                }
                return;
            }
            // 注入点火：沿当前顺行方向加速到 vNeed = sqrt(v∞² + 2μ/r)，能量达标即进入返回滑行
            double vinfUse = (home == CelestialBodies.MOON && retVinf > 1.0) ? retVinf : vinf;
            double vNeed = Math.sqrt(vinfUse * vinfUse + 2.0 * mu / r);
            double[] th = progradeTangent(f);
            boolean stopped;
            if (home == CelestialBodies.MOON && retTvValid) {
                // 月球 TEI：按锁定的月心目标速度矢量闭环（不是只烧到标量速度，保证 v∞ 方向真正朝地球）
                stopped = velocityBurn(f, spec, stageMask, out, retTvx, retTvy, retTvz, 2.5, 0.7);
            } else {
                stopped = velocityBurn(f, spec, stageMask, out, th[0] * vNeed, th[1] * vNeed, th[2] * vNeed, 2.5, 0.7);
            }
            double rNow = Math.max(1.0, f.r());
            double energy = 0.5 * f.speed() * f.speed() - mu / rNow;
            boolean escaped = energy >= 0.47 * vinfUse * vinfUse;
            if (stopped || escaped) {
                phase = 3;
                subPhase = 0;
                phaseT = f.missionTime();
                retAligned = false;
                retTvValid = false;
                retVinf = 0.0;
                corrPending = false;
                nextCorrT = -1.0;
                if (home == CelestialBodies.MOON) {
                    retArrivalT = -1.0;
                } else {
                    try {
                        TrajectoryCalculator.TransferPlan trb = TrajectoryCalculator.transfer(home, CelestialBodies.EARTH,
                                parkAlt, 200_000.0);
                        retArrivalT = f.missionTime() + trb.transferSeconds();
                        nextCorrT = f.missionTime() + Math.max(1_800.0, Math.min(trb.transferSeconds() * 0.12, 30.0 * 86_400.0));
                    } catch (Throwable t) {
                        retArrivalT = f.missionTime() + 200.0 * 86_400.0;
                        nextCorrT = f.missionTime() + 3_600.0;
                    }
                }
                out.throttle = 0;
                out.external = false;
                out.hasDir = false;
                retBurnAt = -1.0;
                statusMsg = String.format(java.util.Locale.ROOT,
                        "返回注入完成（%s出发）：v∞ %.0f m/s，开始返航滑行（剩余 Δv %.0f m/s）",
                        home.zhName(), vinf, f.dvTotal(stageMask));
                return;
            }
            statusMsg = String.format(java.util.Locale.ROOT,
                    "返回地球注入点火（%s）：目标速度 %.0f m/s，当前 %.0f m/s（需 v∞ %.0f m/s）",
                    home.zhName(), vNeed, f.speed(), vinf);
            return;
        }

        // ── phase 3：返航滑行（月球：脱离 SOI；火星/金星：N 体巡航 + 射击法修正瞄准地球） ──
        if (phase == 3) {
            out.throttle = 0;
            out.autopilot = false;
            out.external = false;
            out.hasDir = false;
            if (home == CelestialBodies.MOON) {
                statusMsg = String.format(java.util.Locale.ROOT,
                        "返航滑行（月球中心系）：距月心 %.0f km，脱离月球引力影响球后进入地球返回轨道",
                        f.r() / 1000.0);
                return;
            }
            double t = f.missionTime();
            if (retArrivalT <= 0.0) {
                retArrivalT = t + 200.0 * 86_400.0;
            }
            if (nextCorrT <= 0.0) {
                nextCorrT = t + 1_800.0;
            }
            if (corrPending) {
                boolean stopped = velocityBurn(f, spec, stageMask, out, corrTvx, corrTvy, corrTvz, 0.9, 0.55);
                if (stopped) {
                    corrPending = false;
                    double remain = Math.max(0.0, retArrivalT - f.missionTime());
                    nextCorrT = f.missionTime() + Math.max(600.0, remain * 0.25);
                    out.throttle = 0;
                    out.external = false;
                    out.hasDir = false;
                    statusMsg = String.format(java.util.Locale.ROOT, "返航中途修正完成（剩余 Δv %.0f m/s）", f.dvTotal(stageMask));
                } else {
                    statusMsg = String.format(java.util.Locale.ROOT, "返航中途修正：调整弹道瞄准地球（剩余 Δv %.0f m/s）", f.dvTotal(stageMask));
                }
                return;
            }
            if (t >= nextCorrT && retArrivalT - t > 300.0) {
                double[] dv = new double[3];
                if (shootPlanetCorrection(f, CelestialBodies.EARTH, retArrivalT, dv)) {
                    double mag = Math.sqrt(dv[0] * dv[0] + dv[1] * dv[1] + dv[2] * dv[2]);
                    if (mag < 0.4) {
                        double remain = Math.max(0.0, retArrivalT - t);
                        nextCorrT = t + Math.max(600.0, remain * 0.25);
                    } else if (mag < 4000.0) {
                        corrTvx = f.vx() + dv[0];
                        corrTvy = f.vy() + dv[1];
                        corrTvz = f.vz() + dv[2];
                        corrPending = true;
                        statusMsg = String.format(java.util.Locale.ROOT, "返航弹道偏差：安排中途修正 Δv %.1f m/s（对准后点火）", mag);
                        return;
                    } else {
                        nextCorrT = t + 60.0;
                    }
                } else {
                    nextCorrT = t + 60.0;
                }
            }
            double[] rel = SolarEphemeris.relPos(CelestialBodies.EARTH, home, t);
            double dx = f.px() - rel[0], dy = f.py() - rel[1], dz = f.pz() - rel[2];
            double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
            statusMsg = String.format(java.util.Locale.ROOT,
                    "返航地球滑行（%s中心系）：距地球 %.0f 万 km，计划剩余 %.1f 天（剩余 Δv %.0f m/s）",
                    home.zhName(), dist / 1.0E7, Math.max(0.0, retArrivalT - t) / 86_400.0, f.dvTotal(stageMask));
            return;
        }
    }

    // ── 模式 1：入轨 ───────────────────────────────────────────────────────
    private void controlOrbit(LunarFlight f, RocketSpec spec, int stageMask, RocketKind kind, Control out) {
        if (f.isApDone()) {
            out.throttle = 0;
            done("入轨完成：200 km 圆轨道（AP 圆化结束）");
            return;
        }
        out.autopilot = true;
        out.external = false;
        out.throttle = 100;
        statusMsg = String.format("入轨中：高度 %.1f km，速度 %.0f m/s，剩余 Δv %.0f m/s",
                f.altitude() / 1000.0, f.speed(), f.dvTotal(stageMask));
        if (f.launched() && exhaustGuard(f, stageMask) && !f.isEngineBurning() && !f.isApDone()) {
            failNoFuel(String.format(java.util.Locale.ROOT, "入轨失败：高度 %.1f km，近地点 %.0f km",
                    f.altitude() / 1000.0, f.orbit().periAlt / 1000.0));
        }
    }

    // ── 模式 2：坐标点对点 ──────────────────────────────────────────────────
    private void controlCoord(LunarFlight f, RocketSpec spec, int stageMask, Control out) {
        if (fromOrbit) {
            controlCoordFromOrbit(f, spec, stageMask, out);
        } else {
            controlCoordFromLaunch(f, spec, stageMask, out);
        }
    }

    private void controlCoordFromLaunch(LunarFlight f, RocketSpec spec, int stageMask, Control out) {
        if (f.missionTime() > 0.5) {
            lastLat = f.latDeg();
            lastLon = f.lonDeg();
            double[] rvNow = f.relativeVelocity();
            lastSpeed = Math.sqrt(rvNow[0] * rvNow[0] + rvNow[1] * rvNow[1] + rvNow[2] * rvNow[2]);
        }
        double curLat = lastLat, curLon = lastLon;
        double delta = centralAngleDeg(curLat, curLon, targetLat, targetLon);
        double rangeTargetM = Math.toRadians(delta) * LunarFlight.R_EARTH;
        double aMax = maxThrustAccel(f, spec, stageMask);
        if (phase == 0) {
            out.autopilot = true;
            out.external = true;
            if (f.altitude() < 120.0 && f.speed() < 500.0) {
                out.hasDir = true;
                out.dx = 0.0; out.dy = 0.0; out.dz = 1.0;
                out.throttle = 100;
                statusMsg = String.format("起飞…目标 %.0f km，方位角 %.0f°，需 ≈%.0f m/s",
                        rangeTargetM / 1000.0, bearingDeg(curLat, curLon, targetLat, targetLon), reqDv);
                return;
            }
            double heading = bearingDeg(curLat, curLon, targetLat, targetLon);
            double k = smoothstep(200.0, 50_000.0, f.altitude());
            double pitch = 90.0 - 80.0 * k;
            double[] d = LunarFlight.thrustDirection(f.px(), f.py(), f.pz(), pitch, heading);
            out.hasDir = true;
            out.dx = d[0]; out.dy = d[1]; out.dz = d[2];
            out.throttle = 100;
            double[] imp = impactOf(f);
            if (imp != null) {
                double rangePredDeg = centralAngleDeg(curLat, curLon, imp[0], imp[1]);
                double rangePredM = Math.toRadians(rangePredDeg) * LunarFlight.R_EARTH;
                double marginM = Math.max(5_000.0, rangeTargetM * 0.02);
                statusMsg = String.format("弹道上升：预测射程 %.0f km / 目标 %.0f km，剩余 Δv %.0f m/s",
                        rangePredM / 1000.0, rangeTargetM / 1000.0, f.dvTotal(stageMask));
                if (rangePredM >= rangeTargetM + marginM) {
                    phase = 1;
                    phaseT = f.missionTime();
                    out.throttle = 0;
                    statusMsg = String.format("上升段关机：预测落点偏差 %.0f km，转入滑行",
                            Math.abs(rangeTargetM - rangePredM) / 1000.0);
                }
            } else if (f.orbit().bound && f.orbit().periAlt > 0.0) {
                phase = 1;
                phaseT = f.missionTime();
                out.throttle = 0;
                statusMsg = "上升段关机：能量已超出弹道目标，转入滑行";
            } else {
                statusMsg = String.format("弹道上升：高度 %.1f km，速度 %.0f m/s，目标 %.0f km",
                        f.altitude() / 1000.0, f.speed(), rangeTargetM / 1000.0);
            }
            if (exhaustGuard(f, stageMask) && !f.isEngineBurning() && phase == 0) {
                failNoFuel(String.format(java.util.Locale.ROOT, "抵达失败：射程不足，目标 %.0f km", rangeTargetM / 1000.0));
            }
            return;
        }
        // 滑行 / 动力着陆（只在下沉阶段判断点火高度，避免上升/滑行初段误点火悬停烧油）
        double alt = Math.max(0.0, f.altitude());
        double[] rv = f.relativeVelocity();
        double v = Math.sqrt(rv[0] * rv[0] + rv[1] * rv[1] + rv[2] * rv[2]);
        double g = LunarFlight.MU_EARTH / Math.pow(f.r(), 2);
        double vDown = Math.max(0.0, -f.vr());
        double aLand = landingAMax(f, spec, stageMask);
        double stopDist = vDown * vDown / (2.0 * Math.max(0.5, aLand * 0.75 - g));
        if (phase == 1) {
            out.autopilot = true;
            out.external = true;
            out.hasDir = true;
            // 滑行段提前把姿态翻到「反推方向」（逆速度），着陆点火时零延迟（否则大质量火箭翻转 180° 会错过制动窗口）
            if (v > 1.0E-3) { out.dx = -rv[0] / v; out.dy = -rv[1] / v; out.dz = -rv[2] / v; }
            else { out.dx = 0; out.dy = 0; out.dz = 1; }
            out.throttle = 0;
            double rem = centralAngleDeg(curLat, curLon, targetLat, targetLon) / 360.0 * 2.0 * Math.PI * LunarFlight.R_EARTH;
            statusMsg = String.format("滑行：高度 %.1f km，速度 %.0f m/s，距目标约 %.0f km", alt / 1000.0, v, rem / 1000.0);
            if (f.vr() < 0.0 && alt <= stopDist * 1.55 + 1_500.0) {
                phase = 2;
                phaseT = f.missionTime();
            }
            if (!f.launched()) {
                finishLanding(f, rangeTargetM);
            }
            return;
        }
        steerLanding(f, spec, stageMask, out);
        statusMsg = String.format("动力着陆：高度 %.0f m，速度 %.0f m/s，油门 %d%%", alt, v, out.throttle);
        if (!f.launched()) {
            finishLanding(f, rangeTargetM);
        }
    }

    /** 反推着陆制导：径向用 suicide-burn 垂直速度闭环，水平速度按落点制动，合成推力方向与油门。 */
    private void steerLanding(LunarFlight f, RocketSpec spec, int stageMask, Control out) {
        out.autopilot = true;
        out.external = true;
        double rr = Math.max(1.0, f.r());
        double rhx = f.px() / rr, rhy = f.py() / rr, rhz = f.pz() / rr;
        double[] rv = f.relativeVelocity();
        double vr = rv[0] * rhx + rv[1] * rhy + rv[2] * rhz; // 径向（+ = 上升）
        double vhx = rv[0] - vr * rhx, vhy = rv[1] - vr * rhy, vhz = rv[2] - vr * rhz;
        double vh = Math.sqrt(vhx * vhx + vhy * vhy + vhz * vhz);
        double alt = Math.max(1.0, f.altitude());
        double g = LunarFlight.MU_EARTH / (rr * rr);
        double aMax = Math.max(0.5, maxThrustAccel(f, spec, stageMask));
        double vDown = Math.max(0.0, -vr);
        double aUp = Math.max(0.0, (vDown * vDown - 16.0) / (2.0 * alt) + g * 0.92);
        double aH = Math.min(aMax * 0.65, vh * vh / (2.0 * alt) + 0.05);
        double ax = aUp * rhx - (vh > 0.05 ? aH * vhx / vh : 0.0);
        double ay = aUp * rhy - (vh > 0.05 ? aH * vhy / vh : 0.0);
        double az = aUp * rhz - (vh > 0.05 ? aH * vhz / vh : 0.0);
        double amag = Math.sqrt(ax * ax + ay * ay + az * az);
        out.hasDir = true;
        if (amag > 0.05) {
            out.dx = ax / amag; out.dy = ay / amag; out.dz = az / amag;
        } else {
            out.dx = rhx; out.dy = rhy; out.dz = rhz;
        }
        double speed = Math.sqrt(rv[0] * rv[0] + rv[1] * rv[1] + rv[2] * rv[2]);
        if (alt < 18.0 && speed < 10.0) {
            out.throttle = 0;
        } else {
            out.throttle = (int) Math.round(clamp(amag / aMax, 0.0, 1.0) * 100.0);
        }
    }

    private void finishLanding(LunarFlight f, double rangeTargetM) {
        double dist = centralAngleDeg(lastLat, lastLon, targetLat, targetLon) / 360.0 * 2.0 * Math.PI * LunarFlight.R_EARTH;
        boolean soft = lastSpeed <= 14.0;
        if (dist <= Math.max(250_000.0, rangeTargetM * 0.15) && soft) {
            done(String.format("已抵达目标坐标并安全着陆：落点偏差约 %.0f km，触地速度约 %.1f m/s", dist / 1000.0, lastSpeed));
        } else if (!soft) {
            fail(String.format("抵达失败：着陆速度过快（约 %.0f m/s），落点偏差约 %.0f km", lastSpeed, dist / 1000.0));
        } else {
            fail(String.format("抵达偏差过大：落点距目标约 %.0f km", dist / 1000.0));
        }
    }

    private void controlCoordFromOrbit(LunarFlight f, RocketSpec spec, int stageMask, Control out) {
        if (f.missionTime() > 0.5) {
            lastLat = f.latDeg();
            lastLon = f.lonDeg();
            double[] rvNow = f.relativeVelocity();
            lastSpeed = Math.sqrt(rvNow[0] * rvNow[0] + rvNow[1] * rvNow[1] + rvNow[2] * rvNow[2]);
        }
        double curLat = lastLat, curLon = lastLon;
        double ahead = norm360(targetLon - curLon);
        if (phase == 0) {
            if (f.isApDone()) {
                phase = 1;
                phaseT = f.missionTime();
                out.throttle = 0;
                return;
            }
            out.autopilot = true; out.external = false; out.throttle = 100;
            statusMsg = String.format("先入轨（从入轨开始）：高度 %.1f km，剩余 Δv %.0f m/s",
                    f.altitude() / 1000.0, f.dvTotal(stageMask));
            return;
        }
        if (phase == 1) {
            out.autopilot = true;
            out.external = false;
            out.throttle = 0;
            if (ahead <= 170.0 && ahead >= 100.0) {
                phase = 2;
                phaseT = f.missionTime();
            } else {
                statusMsg = String.format("在轨等待离轨窗口：目标前方 %.0f°（剩余 Δv %.0f m/s）",
                        ahead, f.dvTotal(stageMask));
            }
            return;
        }
        if (phase == 2) {
            out.autopilot = true;
            out.external = true;
            double[] v = {f.vx(), f.vy(), f.vz()};
            double vl = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
            out.hasDir = true;
            out.dx = -v[0] / Math.max(vl, 1.0);
            out.dy = -v[1] / Math.max(vl, 1.0);
            out.dz = -v[2] / Math.max(vl, 1.0);
            // 姿态没翻到逆速度前不开油门（返回舱只剩 RCS，180° 翻转要好几秒；否则先顺行加速把轨道推高）
            double[] nose = f.attitude().noseInertial();
            double alignDot = nose[0] * out.dx + nose[1] * out.dy + nose[2] * out.dz;
            if (alignDot < 0.985) {
                out.throttle = 0;
                statusMsg = String.format("调整离轨姿态：对准逆速度方向（余弦 %.2f），剩余 Δv %.0f m/s", alignDot, f.dvTotal(stageMask));
                return;
            }
            double[] imp = impactOf(f);
            if (imp != null) {
                double diff = wrap180(imp[1] - targetLon); // 预测落点在目标以东为正
                out.throttle = diff > 0.30 ? 100 : 0;
                statusMsg = String.format("离轨制动：预测落点 Δlon %+.2f° Δlat %+.2f°，剩余 Δv %.0f m/s",
                        diff, imp[0] - targetLat, f.dvTotal(stageMask));
                if (diff <= 0.30) {
                    out.throttle = 0;
                    double distKm = centralAngleDeg(imp[0], imp[1], targetLat, targetLon) / 360.0 * 2.0 * Math.PI * LunarFlight.R_EARTH / 1000.0;
                    done(String.format("已离轨并锁定目标坐标：预测落点偏差约 %.0f km（再入命中）", distKm));
                    return;
                }
            } else {
                // 还没降到与地面相交：继续反推，直到预测落点出现
                out.throttle = 100;
                statusMsg = String.format("离轨制动中：等待预测落点（目标前方 %.0f°），剩余 Δv %.0f m/s", ahead, f.dvTotal(stageMask));
                if (ahead < 20.0) {
                    out.throttle = 0;
                    phase = 3;
                    phaseT = f.missionTime();
                }
            }
            if (exhaustGuard(f, stageMask) && out.throttle > 0) {
                failNoFuel("离轨失败");
            }
            return;
        }
        if (phase == 3) {
            out.autopilot = true;
            out.external = true;
            double[] rv = f.relativeVelocity();
            double v = Math.sqrt(rv[0] * rv[0] + rv[1] * rv[1] + rv[2] * rv[2]);
            out.hasDir = true;
            if (v > 1.0E-3) { out.dx = -rv[0] / v; out.dy = -rv[1] / v; out.dz = -rv[2] / v; }
            else { out.dx = 0; out.dy = 0; out.dz = 1; }
            out.throttle = 0;
            statusMsg = String.format("再入滑行：高度 %.1f km，速度 %.0f m/s", f.altitude() / 1000.0, v);
            double aLand = landingAMax(f, spec, stageMask);
            double g = LunarFlight.MU_EARTH / Math.pow(f.r(), 2);
            double vDown2 = Math.max(0.0, -f.vr());
            double stopDist = vDown2 * vDown2 / (2.0 * Math.max(0.5, aLand * 0.75 - g));
            if (f.vr() < 0.0 && f.altitude() < Math.max(15_000.0, stopDist * 1.55 + 1_500.0)) {
                phase = 4;
                phaseT = f.missionTime();
            }
            if (!f.launched()) {
                finishLanding(f, 0.0);
            }
            return;
        }
        steerLanding(f, spec, stageMask, out);
        statusMsg = String.format("再入动力着陆：高度 %.0f m，速度 %.0f m/s，油门 %d%%",
                Math.max(0.0, f.altitude()), f.speed(), out.throttle);
        if (!f.launched()) {
            finishLanding(f, 0.0);
        }
    }

    // ── 模式 3：目的地星球 ──────────────────────────────────────────────────
    // ── 模式 3：目的地星球（自适应闭环版本，2026-12-22）────────────────────────

    /** 当前比机械能 J/kg（地球二体）。 */
    private static double specificEnergy(LunarFlight f) {
        double vx = f.vx(), vy = f.vy(), vz = f.vz();
        return 0.5 * (vx * vx + vy * vy + vz * vz) - LunarFlight.MU_EARTH / Math.max(1.0, f.r());
    }

    /** 是否已进入稳定近圆停泊轨道（入轨段结束的实测判据；不依赖单次标志位）。 */
    private static boolean circularOrbitReached(LunarFlight f) {
        LunarFlight.Orbit o = f.orbit();
        if (!o.bound || f.altitude() < 120_000.0) {
            return false;
        }
        // 必须真的接近 200 km 圆轨道：近地点不能低（之前只看瞬时高度，把 199×81 km 的椭圆误判成"入轨完成"）
        return o.periAlt >= 185_000.0 && o.periAlt <= 215_000.0
                && o.apoAlt >= 185_000.0 && o.apoAlt <= 215_000.0
                && Math.abs(o.apoAlt - o.periAlt) <= 25_000.0
                && Math.abs(f.vr()) < 30.0;
    }

    /** 任务阶段完成后主动抛掉已完成职责的下级（即使还有少量残余推进剂，也作为死重分离）。 */
    private void jettisonRoleStage(RocketKind kind, int stageMask, int engineIndex, Control out) {
        if (kind == null || engineIndex < 0) {
            return;
        }
        RocketKind.StageDef d = kind.byEngineIndex(engineIndex);
        if (d == null || (stageMask & d.bit()) == 0 || !d.jettisonable()) {
            return;
        }
        // 必须还有更高一级在箭上，否则别把自己抛成空壳
        boolean higher = false;
        for (RocketKind.StageDef h : kind.stages()) {
            if (h.engineIndex() > engineIndex && (stageMask & h.bit()) != 0) {
                higher = true;
                break;
            }
        }
        if (higher) {
            out.jettison = true;
            out.jettisonBit = d.bit();
        }
    }

    /** 到达目标转移轨道所需的目标比能：月球=地月转移椭圆；其他行星=转移注入后的双曲/日心出发能量。 */
    private static double transferTargetEnergy(LunarFlight f, TrajectoryCalculator.TransferPlan tr,
                                               CelestialBodies.Body body) {
        double r0 = LunarFlight.R_EARTH + 200_000.0;
        if (body == CelestialBodies.MOON) {
            double aT = 0.5 * (r0 + LunarFlight.MOON_ORBIT_R);
            return -LunarFlight.MU_EARTH / (2.0 * aT);
        }
        double v0 = Math.sqrt(LunarFlight.MU_EARTH / r0);
        double vAfter = v0 + Math.max(0.0, tr.departureDv());
        return 0.5 * vAfter * vAfter - LunarFlight.MU_EARTH / r0;
    }

    /** 从当前实测状态到目标必能还差多少顺行 Δv（m/s）；已超过返回 0。 */
    private static double transferDvNeeded(LunarFlight f, double epsTarget) {
        double r = Math.max(1.0, f.r());
        double needV2 = 2.0 * (epsTarget + LunarFlight.MU_EARTH / r);
        if (needV2 <= 0.0) {
            return 0.0;
        }
        return Math.max(0.0, Math.sqrt(needV2) - f.speed());
    }

    /**
     * 自适应星球任务：
     * <ul>
     *   <li>phase 0/1：按实测入轨判据（isApDone 或近圆轨道）决定是否结束上升，不靠固定时间；</li>
     *   <li>phase 2：每次循环重算「当前状态离目标转移能量还差多少 Δv」，只在窗口临近时装订节点；
     *       点火结束若因分级/时间加速/姿态偏差没打够，会自动补一次修正点火，直到实测能量达标；</li>
     *   <li>phase 3：转移滑行（无动力，可自动时间加速）；到达目标附近（月球按距离，其他按转移时间）进入 phase 4；</li>
     *   <li>重新选择目的地时，如果已经在途（能量已达标/已在转移轨道），直接接管为 phase 3 继续飞，
     *       不再重新装订转移点火，避免把转移轨道打歪（2026-12-22 修复）。</li>
     * </ul>
     */
    /** 目标所属主行星（月球→地球体系单独处理；外行星卫星先转移到母行星）。 */
    private static CelestialBodies.Body primaryOf(CelestialBodies.Body target) {
        if (target == null || target == CelestialBodies.MOON) {
            return target;
        }
        CelestialBodies.Body b = target;
        while (b.parent() != null && b.parent() != CelestialBodies.EARTH) {
            b = b.parent();
        }
        return b;
    }

    /** 从当前 LEO 圆轨道瞬间加速到 v∞ 所需的顺行 Δv 估计（用于状态文本）。 */
    private static double injectionNeed(LunarFlight f, double vInf) {
        double r = Math.max(1.0, f.r());
        double mu = LunarFlight.MU_EARTH;
        return Math.max(0.0, Math.sqrt(vInf * vInf + 2.0 * mu / r) - f.speed());
    }

    /**
     * 自适应星球任务（2026-12-22 统一 N 体版本）：
     * <ul>
     *   <li>phase 0/1：按实测入轨判据（近圆轨道）决定是否结束上升；</li>
     *   <li>phase 2：月球=霍曼地月转移注入（Node 按实测比能闭环）；行星=等待日心相位窗口后，
     *       在停车轨道正确位置做真实的日心转移注入（外行星在背日侧顺行加速，内行星在向日侧反向降速），
     *       按目标日心转移轨道所需的双曲剩余速度 v∞ 闭环烧到实测能量达标；</li>
     *   <li>phase 3：真实行星际滑行（N 体：太阳+全部行星/卫星）。每隔一段时间用有限差分射击法
     *       对目标抵达时刻做中途弹道修正（瞄准 100 km 近心点 B 平面），只有真实进入目标 SOI 才切目标中心系；</li>
     *   <li>phase 4+：目标 SOI 双曲接近 → 捕获制动 → 环目标停泊轨道 → 择机离轨 → 着陆腿 → 下降软着陆。</li>
     * </ul>
     */
    private void controlPlanet(LunarFlight f, RocketSpec spec, int stageMask, Control out) {
        CelestialBodies.Body target = CelestialBodies.byPlanetId(targetId);
        if (target == null || target == CelestialBodies.EARTH || target == CelestialBodies.SUN || target == CelestialBodies.MOON
                && false) {
            fail("目标星球无效");
            return;
        }
        if (!tierAllowsBody(target)) {
            fail(String.format("超出内存，无法计算：目标 %s 超出 %s 级电脑容量（仅支持地月空间，最远月球；远航请更换 HV 级电脑）",
                    target.zhName(), tierName()));
            return;
        }
        if (marsPayloadBlockedTo(target)) {
            fail("程序拦截：本火箭是质子号火星载荷，未配备金星大气防热/着陆设备，不能前往金星；"
                    + "强行手操进入金星大气会在燃烧中过热解体（请换装金星载荷）");
            return;
        }
        if (!programReachAllowed(spec, target)) {
            fail(String.format("程序不执行：%s 超出本火箭程序航程（仅支持月球/金星/火星）；"
                    + "需更换新发动机/燃料/更高Δv 或手动途中加注尝试", target.zhName()));
            return;
        }
        CelestialBodies.Body nav = primaryOf(target);
        if (nav == null || nav == CelestialBodies.EARTH) {
            fail("目标星球无效");
            return;
        }
        boolean moonMission = target == CelestialBodies.MOON;
        boolean finalTargetIsMoon = !moonMission && target != nav;
        TrajectoryCalculator.TransferPlan tr = TrajectoryCalculator.transfer(CelestialBodies.EARTH, nav,
                200_000.0, TrajectoryCalculator.defaultParkingAlt(nav));

        // 已在目标中心系（由 serviceArrival 按真实 SOI 距离切入，或离线仿真直接切入）
        if (f.inTargetFrame() && f.centerBody() == target) {
            if (phase < 4) {
                phase = 4;
                subPhase = 0;
                phaseT = f.missionTime();
                corrPending = false;
                transferLocked = true;
            }
            out.hasDir = false;
            controlArrival(f, spec, stageMask, out, target, tr);
            return;
        }

        if (phase == 0) {
            phase = circularOrbitReached(f) || f.isApDone() ? 2 : 1;
            phaseT = f.missionTime();
            nodeSentT = -1.0;
        }
        if (phase == 1) {
            // 必须同时满足「内置 AP 判定完成」且实测接近 200 km 圆轨道；只满足一个就继续圆化
            if ((f.isApDone() || circularOrbitReached(f)) && circularOrbitReached(f)) {
                phase = 2;
                phaseT = f.missionTime();
                nodeSentT = -1.0;
                out.throttle = 0;
                out.autopilot = false;
                if (spec == RocketSpec.PROTON) {
                    jettisonRoleStage(RocketKind.PROTON, stageMask, 0, out);
                }
                statusMsg = String.format("入轨完成：高度 %.1f km，开始计算%s转移窗口",
                        f.altitude() / 1000.0, target.zhName());
                return;
            }
            out.autopilot = true;
            out.external = false;
            out.throttle = 100;
            statusMsg = String.format("前往%s·上升入轨（高度 %.1f km，远/近地点 %.0f/%.0f km，剩余 Δv %.0f m/s）",
                    target.zhName(), f.altitude() / 1000.0, f.orbit().apoAlt / 1000.0,
                    f.orbit().periAlt / 1000.0, f.dvTotal(stageMask));
            return;
        }
        if (phase == 2) {
            if (moonMission) {
                controlMoonInjection(f, spec, stageMask, tr, out);
            } else {
                controlPlanetInjection(f, spec, stageMask, nav, tr, out);
            }
            return;
        }
        if (phase == 3) {
            controlPlanetCruise(f, spec, stageMask, target, nav, tr, out);
            return;
        }
        if (phase >= 4) {
            controlArrival(f, spec, stageMask, out, target, tr);
            return;
        }
        phase = 0;
        statusMsg = "阶段状态异常：重新评估任务";
    }

    /** 月球：地月霍曼转移注入（地球二体椭圆，Node 对称点火；之后 phase 3 做真实近月修正）。 */
    private void controlMoonInjection(LunarFlight f, RocketSpec spec, int stageMask,
                                      TrajectoryCalculator.TransferPlan tr, Control out) {
        CelestialBodies.Body body = CelestialBodies.MOON;
        double epsT = transferTargetEnergy(f, tr, body);
        transferEpsTarget = epsT;
        double dvNeed = transferDvNeeded(f, epsT);
        // 已在转移轨道：直接进入滑行
        if (f.launched() && f.r() > 160_000_000.0 && dvNeed <= 25.0 && !f.nodeActive()) {
            phase = 3;
            phaseT = f.missionTime();
            transferLocked = true;
            injArrivalT = phaseT + tr.transferSeconds();
            nextCorrT = phaseT + Math.max(1800.0, Math.min(tr.transferSeconds() * 0.08, 86_400.0));
            out.throttle = 0;
            out.autopilot = false;
            out.external = false;
            statusMsg = "已在地月转移轨道：进入真实滑行";
            return;
        }
        if (dvNeed <= 8.0 && !f.nodeActive()) {
            phase = 3;
            phaseT = f.missionTime();
            transferLocked = true;
            nodeSentT = -1.0;
            injArrivalT = phaseT + tr.transferSeconds();
            nextCorrT = phaseT + Math.max(1800.0, Math.min(tr.transferSeconds() * 0.08, 86_400.0));
            out.throttle = 0;
            out.autopilot = false;
            out.external = false;
            out.setNode = false;
            if (spec == RocketSpec.PROTON) {
                // 质子号登月：二级完成地月转移后带余油抛离 → 仅荷载段（三级）继续飞向月球并着陆
                jettisonRoleStage(RocketKind.PROTON, stageMask, 1, out);
            } else {
                jettisonRoleStage(RocketKind.LUNAR, stageMask, 0, out);
            }
            statusMsg = String.format("已进入地月转移轨道（剩余 Δv %.0f m/s），开始滑行", f.dvTotal(stageMask));
            return;
        }
        if (f.nodeActive()) {
            out.throttle = 0;
            out.autopilot = false;
            out.external = false;
            statusMsg = String.format("地月转移点火中：剩余节点 Δv %.0f m/s（当前还差 %.0f m/s）",
                    Math.max(0.0, f.nodeRemaining()), dvNeed);
            return;
        }
        if (nodeSentT >= 0.0) {
            if (f.missionTime() > nodeSentT + 0.6) {
                if (dvNeed > 8.0) {
                    double corrAt = f.missionTime() + 2.0;
                    out.setNode = true;
                    out.nodeTime = corrAt;
                    out.nodeDvP = dvNeed;
                    out.nodeDvN = 0.0;
                    out.nodeDvR = 0.0;
                    nodeSentT = corrAt;
                    out.throttle = 0;
                    statusMsg = String.format("转移点火未达标：实测还差 %.0f m/s，T+2 s 自动补燃修正", dvNeed);
                    return;
                }
            }
            out.throttle = 0;
            statusMsg = String.format("地月转移点火收尾：节点剩余 %.0f m/s，实测还差 %.0f m/s",
                    Math.max(0.0, f.nodeRemaining()), dvNeed);
            return;
        }
        double wait = secondsToPlanetWindow(f, body, tr);
        double nodeAt = f.missionTime() + Math.max(2.5, wait);
        if (wait <= 26.0) {
            out.throttle = 0;
            out.autopilot = false;
            out.setNode = true;
            out.nodeTime = nodeAt;
            out.nodeDvP = Math.max(1.0, dvNeed);
            out.nodeDvN = 0.0;
            out.nodeDvR = 0.0;
            nodeSentT = nodeAt;
            statusMsg = String.format("地月转移点火装订：T+%.0f s 顺行 Δv %.0f m/s（按当前实测速度实时解算）→ 月球",
                    nodeAt, dvNeed);
            return;
        }
        out.throttle = 0;
        out.autopilot = false;
        out.external = false;
        statusMsg = String.format("在轨等待地月转移窗口：T-%.0f s（相位差 %.1f°，需 %.1f°；当前还差 Δv %.0f m/s）",
                Math.max(0.0, wait), phaseNowDeg(f, body), tr.phaseAngleDeg(), dvNeed);
    }

    /**
     * 行星际注入：在 200 km 停车轨道上等到日心相位窗口与注入点同时到达，然后真实点火进入日心转移轨道。
     * 不写死点火时刻：外行星在背日侧顺行加速（提高日心速度），内行星在向日侧顺行点火（相对地球减速）。
     */
    /** 距离「行星际注入点火起点」的秒数（用于自动解析快进等待窗口与注入点相位同时到位，避免跳窗口错过注入点）。 */
    public static double secondsToInjectionStart(LunarFlight f, CelestialBodies.Body nav, TrajectoryCalculator.TransferPlan tr) {
        double mu = LunarFlight.MU_EARTH;
        double vInf = Math.abs(tr.heliocentricDv1());
        double tNow = f.missionTime();
        double[] vE = SolarEphemeris.helioVel(CelestialBodies.EARTH, tNow);
        double vEl = Math.max(1.0, Math.sqrt(vE[0] * vE[0] + vE[2] * vE[2]));
        double sign = nav.orbitRadius() >= CelestialBodies.EARTH.orbitRadius() ? 1.0 : -1.0;
        double ux = sign * vE[0] / vEl, uz = sign * vE[2] / vEl;
        // 双曲注入：LEO 近心点切向与 v∞ 方向相差 δ=asin(1/e)（地球引力会把速度继续拉弯），
        // 所以注入点要提前 δ 角，才能在逃逸后得到沿 u（外行星顺行/内行星逆行）的 v∞
        double rpOrb = LunarFlight.R_EARTH + 200_000.0;
        double eHyp = 1.0 + rpOrb * vInf * vInf / mu;
        double deltaInf = Math.asin(Math.min(0.999, 1.0 / Math.max(1.0, eHyp)));
        double cdI = Math.cos(deltaInf), sdI = Math.sin(deltaInf);
        double pxT = -(uz * cdI + ux * sdI);
        double pzT = ux * cdI - uz * sdI;
        double rx = f.px(), rz = f.pz();
        double rxz = Math.max(1.0, Math.sqrt(rx * rx + rz * rz));
        double hx = f.py() * f.vz() - f.pz() * f.vy();
        double hy = f.pz() * f.vx() - f.px() * f.vz();
        double hz = f.px() * f.vy() - f.py() * f.vx();
        double hh = Math.sqrt(hx * hx + hy * hy + hz * hz);
        if (hh < 1.0E-3) {
            return 600.0;
        }
        double dot = (rx * pxT + rz * pzT) / rxz;
        double sin = (rz * pxT - rx * pzT) * Math.signum(hy) / rxz;
        double ang = Math.atan2(sin, dot);
        if (ang < 0.0) {
            ang += 2.0 * Math.PI;
        }
        double omega = hh / Math.max(1.0, f.r() * f.r());
        double period = 2.0 * Math.PI / Math.max(omega, 1.0E-9);
        double tAlign = ang / Math.max(omega, 1.0E-9);
        double wait = secondsToPlanetWindow(f, nav, tr);
        double syn = tr.synodicDays() > 0.0 ? tr.synodicDays() * 86_400.0 : period;
        if (syn < period) {
            syn = period;
        }
        if (wait < tAlign + 1.0) {
            wait += syn; // 本窗口的注入点已过：等下一个会合窗口
        }
        double tInject = tAlign + Math.floor((wait - tAlign) / period) * period; // 窗口前最近的一个注入点
        return Math.max(0.0, tInject - 600.0); // 留 600 s 给实时自动驾驶接管（收尾对准与点火）
    }

        /** 距离「行星际注入点火起点 tStart」的剩余秒数（自动平滑快进用；与 controlPlanetInjection 同一套相位/点火时长计算）。 */
    public static double secondsToPlanetInjectionStart(LunarFlight f, RocketSpec spec, int stageMask,
                                                       CelestialBodies.Body nav, TrajectoryCalculator.TransferPlan tr) {
        double mu = LunarFlight.MU_EARTH;
        double vInf = Math.abs(tr.heliocentricDv1());
        if (vInf < 1.0) {
            return 600.0;
        }
        double tNow = f.missionTime();
        double[] vE = SolarEphemeris.helioVel(CelestialBodies.EARTH, tNow);
        double vEl = Math.max(1.0, Math.sqrt(vE[0] * vE[0] + vE[2] * vE[2]));
        double sign = nav.orbitRadius() >= CelestialBodies.EARTH.orbitRadius() ? 1.0 : -1.0;
        double ux = sign * vE[0] / vEl, uz = sign * vE[2] / vEl;
        double rpOrb = LunarFlight.R_EARTH + 200_000.0;
        double eHyp = 1.0 + rpOrb * vInf * vInf / mu;
        double deltaInf = Math.asin(Math.min(0.999, 1.0 / Math.max(1.0, eHyp)));
        double cdI = Math.cos(deltaInf), sdI = Math.sin(deltaInf);
        double pxT = -(uz * cdI + ux * sdI);
        double pzT = ux * cdI - uz * sdI;
        double rx = f.px(), rz = f.pz();
        double rxz = Math.max(1.0, Math.sqrt(rx * rx + rz * rz));
        double hx = f.py() * f.vz() - f.pz() * f.vy();
        double hy = f.pz() * f.vx() - f.px() * f.vz();
        double hz = f.px() * f.vy() - f.py() * f.vx();
        double hh = Math.sqrt(hx * hx + hy * hy + hz * hz);
        if (hh < 1.0E-3) {
            return 600.0;
        }
        double dot = (rx * pxT + rz * pzT) / rxz;
        double sin = (rz * pxT - rx * pzT) * Math.signum(hy) / rxz;
        double ang = Math.atan2(sin, dot);
        if (ang < 0.0) {
            ang += 2.0 * Math.PI;
        }
        double omega = hh / Math.max(1.0, f.r() * f.r());
        double period = 2.0 * Math.PI / Math.max(omega, 1.0E-9);
        double tAlign = ang / Math.max(omega, 1.0E-9);
        double aMax = maxThrustAccel(f, spec, stageMask);
        double rr = Math.max(1.0, f.r());
        double vNeed0 = Math.sqrt(vInf * vInf + 2.0 * mu / rr);
        double tBurn = aMax > 0.05 ? Math.max(1.0, (vNeed0 - f.speed()) / aMax) : 1.0E9;
        double wait = secondsToPlanetWindow(f, nav, tr);
        double syn = tr.synodicDays() > 0.0 ? tr.synodicDays() * 86_400.0 : period;
        if (syn < period) {
            syn = period;
        }
        double w = wait;
        if (w < tAlign + 1.0) {
            w += syn;
        }
        double tInject = tAlign + Math.floor((w - tAlign) / period) * period;
        return Math.max(0.0, tInject - tBurn * 0.5);
    }

    private void controlPlanetInjection(LunarFlight f, RocketSpec spec, int stageMask, CelestialBodies.Body nav,
                                        TrajectoryCalculator.TransferPlan tr, Control out) {
        double mu = LunarFlight.MU_EARTH;
        double r0 = LunarFlight.R_EARTH + 200_000.0;
        double vInf = Math.abs(tr.heliocentricDv1());
        if (vInf < 1.0) {
            fail("行星转移参数无效");
            return;
        }
        double tNow = f.missionTime();
        double[] vE = SolarEphemeris.helioVel(CelestialBodies.EARTH, tNow);
        double vEl = Math.max(1.0, Math.sqrt(vE[0] * vE[0] + vE[2] * vE[2]));
        double sign = nav.orbitRadius() >= CelestialBodies.EARTH.orbitRadius() ? 1.0 : -1.0;
        // 注入点：顺行轨道上切向 = 目标双曲剩余速度方向的位置（外行星背日侧 / 内行星向日侧）
        double ux = sign * vE[0] / vEl, uz = sign * vE[2] / vEl;
        // 双曲注入：LEO 近心点切向与 v∞ 方向相差 δ=asin(1/e)（地球引力会把速度继续拉弯），
        // 所以注入点要提前 δ 角，才能在逃逸后得到沿 u（外行星顺行/内行星逆行）的 v∞
        double rpOrb = LunarFlight.R_EARTH + 200_000.0;
        double eHyp = 1.0 + rpOrb * vInf * vInf / mu;
        double deltaInf = Math.asin(Math.min(0.999, 1.0 / Math.max(1.0, eHyp)));
        double cdI = Math.cos(deltaInf), sdI = Math.sin(deltaInf);
        double pxT = -(uz * cdI + ux * sdI);
        double pzT = ux * cdI - uz * sdI; // unit, XZ plane

        double rx = f.px(), rz = f.pz();
        double rxz = Math.max(1.0, Math.sqrt(rx * rx + rz * rz));
        double hx = f.py() * f.vz() - f.pz() * f.vy();
        double hy = f.pz() * f.vx() - f.px() * f.vz();
        double hz = f.px() * f.vy() - f.py() * f.vx();
        double hh = Math.sqrt(hx * hx + hy * hy + hz * hz);
        if (hh < 1.0E-3) {
            fail("停车轨道角动量为零");
            return;
        }
        // 轨道面内从当前位置到注入点的顺行夹角（绕角动量方向）
        double dot = (rx * pxT + rz * pzT) / rxz;
        double sin = (rz * pxT - rx * pzT) * Math.signum(hy) / rxz;
        double ang = Math.atan2(sin, dot);
        if (ang < 0.0) {
            ang += 2.0 * Math.PI;
        }
        double omega = hh / Math.max(1.0, f.r() * f.r());
        double period = 2.0 * Math.PI / Math.max(omega, 1.0E-9);
        double tAlign = ang / Math.max(omega, 1.0E-9);
        double aMax = maxThrustAccel(f, spec, stageMask);
        double rr = Math.max(1.0, f.r());
        double vNeed0 = Math.sqrt(vInf * vInf + 2.0 * mu / rr);
        double tBurn = aMax > 0.05 ? Math.max(1.0, (vNeed0 - f.speed()) / aMax) : 1.0E9;
        double wait = secondsToPlanetWindow(f, nav, tr);

        if (subPhase == 0) {
            // 找「窗口之前最近的一个注入点」：注入点提前半个点火时长开始烧（有限点火中心对齐窗口）
            double syn = tr.synodicDays() > 0.0 ? tr.synodicDays() * 86_400.0 : period;
            if (syn < period) {
                syn = period;
            }
            double w = wait;
            if (w < tAlign + 1.0) {
                w += syn; // 本窗口注入点已过：顺延到下一次会合
            }
            double tInject = tAlign + Math.floor((w - tAlign) / period) * period;
            double tStart = tInject - tBurn * 0.5;
            if (tStart <= 0.4) {
                subPhase = 1;
                phaseT = tNow;
                injStartT = tNow;
                statusMsg = String.format("开始%s行星际注入：双曲剩余速度 v∞ %.0f m/s（%s）",
                        nav.zhName(), vInf, sign > 0 ? "背日侧顺行加速" : "向日侧顺行减速");
                out.throttle = 0;
                out.autopilot = false;
                out.external = false;
                return;
            }
            out.throttle = 0;
            out.autopilot = false;
            out.external = false;
            out.hasDir = false;
            statusMsg = String.format("在轨等待%s转移窗口：T-%.0f s（相位差 %.1f°，需 %.1f°；距注入点 %.0f s，需 Δv %.0f m/s）",
                    nav.zhName(), Math.max(0.0, wait), phaseNowDeg(f, nav), tr.phaseAngleDeg(),
                    tAlign, injectionNeed(f, vInf));
            return;
        }

        // subPhase 1：有限点火沿当前速度方向（真实顺行加速，不强行抹径向速度）直到双曲剩余能量 ½v∞² 达标
        double r = Math.max(1.0, f.r());
        double vNeed = Math.sqrt(vInf * vInf + 2.0 * mu / r);
        double spd = f.speed();
        double dvErr = vNeed - spd;
        out.autopilot = false;
        out.external = true;
        out.hasDir = true;
        double vlen = Math.max(1.0E-6, spd);
        double vhx = f.vx() / vlen, vhy = f.vy() / vlen, vhz = f.vz() / vlen;
        out.dx = vhx;
        out.dy = vhy;
        out.dz = vhz;
        boolean stopped = dvErr <= 2.0;
        if (stopped) {
            out.throttle = 0;
            out.hasDir = false;
        } else {
            double aMaxNow = maxThrustAccel(f, spec, stageMask);
            double[] nose = f.attitude().noseInertial();
            double align = nose[0] * vhx + nose[1] * vhy + nose[2] * vhz;
            if (aMaxNow < 0.01 || align < 0.985) {
                out.throttle = 0;
            } else {
                double aReq = Math.max(0.2, dvErr / 0.55);
                int thr = (int) Math.round(clamp(aReq / aMaxNow, 0.02, 1.0) * 100.0);
                out.throttle = Math.max(1, thr);
            }
        }
        if (stopped) {
            phase = 3;
            subPhase = 0;
            phaseT = f.missionTime();
            transferLocked = true;
            nodeSentT = -1.0;
            corrPending = false;
            injArrivalT = 0.5 * (injStartT + f.missionTime()) + tr.transferSeconds();
            nextCorrT = f.missionTime() + Math.max(600.0, tr.transferSeconds() * 0.12);
            out.throttle = 0;
            out.autopilot = false;
            out.external = false;
            out.hasDir = false;
            if (spec == RocketSpec.PROTON) {
                // 二级完成行星际转移注入后立即带余油抛离（三级接手目标捕获/离轨/荷载着陆）
                jettisonRoleStage(RocketKind.PROTON, stageMask, 1, out);
            } else {
                jettisonRoleStage(RocketKind.LUNAR, stageMask, 0, out);
            }
            statusMsg = String.format("%s行星际转移注入完成（抛离二级）：v∞ %.0f m/s，日心转移 %.1f 天，剩余 Δv %.0f m/s",
                    nav.zhName(), vInf, tr.transferDays(), f.dvTotal(stageMask));
            return;
        }
        statusMsg = String.format("%s行星际注入点火：目标速度 %.0f m/s，当前 %.0f m/s（还差 %.0f m/s，v∞ %.0f）",
                nav.zhName(), vNeed, f.speed(), Math.max(0.0, vNeed - f.speed()), vInf);
    }

    /**
     * 日心转移滑行（N 体）+ 自适应中途修正：
     * 每隔一段飞行时间用射击法重新解算到「目标抵达时刻的 100 km 近心点 B 平面」所需速度修正，
     * 姿态对准后小推力闭环修正；只有真实进入目标 SOI 才由 serviceArrival 切换目标中心系。
     */
    private void controlPlanetCruise(LunarFlight f, RocketSpec spec, int stageMask, CelestialBodies.Body target,
                                     CelestialBodies.Body nav, TrajectoryCalculator.TransferPlan tr, Control out) {
        out.throttle = 0;
        out.autopilot = false;
        out.external = false;
        out.hasDir = false;
        if (f.inTargetFrame()) {
            if (f.centerBody() == target) {
                phase = 4;
                subPhase = 0;
                phaseT = f.missionTime();
                corrPending = false;
                return;
            }
            if (f.centerBody() != nav || target == nav) {
                statusMsg = "已进入其他天体引力影响球（非任务目标）";
                return;
            }
            // 目标为外行星卫星：已切入母行星 SOI，仍属行星际/行星中心转移段，继续用 N 体滑行+射击修正飞向卫星
        }
        double t = f.missionTime();
        if (corrPending) {
            boolean stopped = velocityBurn(f, spec, stageMask, out, corrTvx, corrTvy, corrTvz, 0.9, 0.55);
            if (stopped) {
                corrPending = false;
                double remain = Math.max(0.0, injArrivalT - f.missionTime());
                double interval = Math.max(600.0, Math.min(tr.transferSeconds() * 0.12, Math.max(600.0, remain * 0.25)));
                nextCorrT = f.missionTime() + interval;
                out.throttle = 0;
                out.external = false;
                out.hasDir = false;
                statusMsg = String.format("%s转移中途修正完成（剩余 Δv %.0f m/s）", nav.zhName(), f.dvTotal(stageMask));
            } else {
                statusMsg = String.format("%s转移中途修正：姿态对准并修正弹道（剩余 Δv %.0f m/s）",
                        nav.zhName(), f.dvTotal(stageMask));
            }
            return;
        }
        if (injArrivalT <= 0.0) {
            injArrivalT = t + tr.transferSeconds();
        }
        double tof = injArrivalT - t;
        if (nextCorrT < 0.0) {
            nextCorrT = t + Math.max(1800.0, Math.min(tr.transferSeconds() * 0.08, 86_400.0));
        }
        if (t >= nextCorrT && tof > 120.0) {
            double[] dv = new double[3];
            if (shootPlanetCorrection(f, target, injArrivalT, dv)) {
                double mag = Math.sqrt(dv[0] * dv[0] + dv[1] * dv[1] + dv[2] * dv[2]);
                if (mag < 0.25) {
                    double remain = Math.max(0.0, injArrivalT - t);
                    nextCorrT = t + Math.max(600.0, Math.min(tr.transferSeconds() * 0.12, Math.max(600.0, remain * 0.25)));
                } else if (mag < 6000.0) {
                    corrTvx = f.vx() + dv[0];
                    corrTvy = f.vy() + dv[1];
                    corrTvz = f.vz() + dv[2];
                    corrPending = true;
                    statusMsg = String.format("%s转移弹道偏差：安排中途修正 Δv %.1f m/s（对准后点火）",
                            nav.zhName(), mag);
                    return;
                } else {
                    nextCorrT = t + 60.0;
                }
            } else {
                nextCorrT = t + 60.0;
            }
        }
        double[] rel = SolarEphemeris.relPos(target, f.centerBody(), t);
        double dx = f.px() - rel[0], dy = f.py() - rel[1], dz = f.pz() - rel[2];
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        statusMsg = String.format(java.util.Locale.ROOT,
                "%s转移滑行（N 体）：距目标 %.0f 万 km，计划剩余 %s，距目标 SOI %.0f 万 km（剩余 Δv %.0f m/s）",
                target.zhName(), dist / 1.0E7, fmtDays(tof),
                Math.max(0.0, dist - SolarEphemeris.soiRadius(target)) / 1.0E7, f.dvTotal(stageMask));
    }

    private static String fmtDays(double sec) {
        if (sec < 0) return "0 s";
        if (sec > 172800.0) return String.format(java.util.Locale.ROOT, "%.1f 天", sec / 86400.0);
        if (sec > 7200.0) return String.format(java.util.Locale.ROOT, "%.1f 小时", sec / 3600.0);
        return String.format(java.util.Locale.ROOT, "%.0f s", sec);
    }

    /**
     * 射击法中途修正解算：当前日心 N 体状态 → 推进到计划抵达时刻，求使弹道经过目标 100 km 近心点
     * （B 平面顺行偏移）所需的初始速度增量 Δv（地球中心惯性系）。模型与实机完全一致。
     */
    private static boolean shootPlanetCorrection(LunarFlight f, CelestialBodies.Body target, double arrivalT, double[] dvOut) {
        double t = f.missionTime();
        double tof = arrivalT - t;
        if (!(tof > 60.0)) {
            return false;
        }
        double[] rv = SolarEphemeris.toHelio(f.centerBody(), f.px(), f.py(), f.pz(), f.vx(), f.vy(), f.vz(), t);
        double maxStep = tof > 100.0 * 86_400.0 ? 3.0 * 86_400.0 : (tof > 2.0 * 86_400.0 ? 21_600.0 : 3_600.0);
        double[] base = SolarEphemeris.propagateHelio(rv, t, tof, maxStep, target);
        if (base == null) {
            return false;
        }
        double[] tp = SolarEphemeris.helioPos(target, arrivalT);
        double[] tv = SolarEphemeris.helioVel(target, arrivalT);
        double rvx = base[3] - tv[0], rvy = base[4] - tv[1], rvz = base[5] - tv[2];
        double vinf = Math.sqrt(rvx * rvx + rvy * rvy + rvz * rvz);
        if (vinf < 1.0E-3) {
            return false;
        }
        // 目标近心点 100 km 对应的 3D 瞄准点（B 平面：垂直于入射 v∞，选使绕目标角动量朝 +Y 的顺行侧）
        double rp = target.radius() + ARRIVAL_PARK_ALT_M;
        double b = rp * Math.sqrt(1.0 + 2.0 * target.mu() / (vinf * vinf * rp));
        double ux = rvx / vinf, uy = rvy / vinf, uz = rvz / vinf;
        double nx = -uz, ny = 0.0, nz = ux;
        double nl = Math.sqrt(nx * nx + nz * nz);
        if (nl < 1.0E-6) {
            nx = 1.0; ny = 0.0; nz = 0.0; nl = 1.0;
        }
        nx /= nl; nz /= nl;
        double aimX = tp[0] + nx * b, aimY = tp[1] + ny * b, aimZ = tp[2] + nz * b;

        double eps = 1.0; // 1 m/s 有限差分：对 vx / vy / vz 三个方向求 3×3 状态转移矩阵，含倾角修正
        double[] rvx2 = rv.clone(); rvx2[3] += eps;
        double[] rvy2 = rv.clone(); rvy2[4] += eps;
        double[] rvz2 = rv.clone(); rvz2[5] += eps;
        double[] px1 = SolarEphemeris.propagateHelio(rvx2, t, tof, maxStep, target);
        double[] py1 = SolarEphemeris.propagateHelio(rvy2, t, tof, maxStep, target);
        double[] pz1 = SolarEphemeris.propagateHelio(rvz2, t, tof, maxStep, target);
        if (px1 == null || py1 == null || pz1 == null) {
            return false;
        }
        double[][] jac = {
                {(px1[0] - base[0]) / eps, (py1[0] - base[0]) / eps, (pz1[0] - base[0]) / eps},
                {(px1[1] - base[1]) / eps, (py1[1] - base[1]) / eps, (pz1[1] - base[1]) / eps},
                {(px1[2] - base[2]) / eps, (py1[2] - base[2]) / eps, (pz1[2] - base[2]) / eps}
        };
        double[] rhs = {aimX - base[0], aimY - base[1], aimZ - base[2]};
        double[] dv = solve3(jac, rhs);
        if (dv == null || !Double.isFinite(dv[0]) || !Double.isFinite(dv[1]) || !Double.isFinite(dv[2])) {
            return false;
        }
        double dvx = dv[0], dvy = dv[1], dvz = dv[2];
        dvOut[0] = dvx;
        dvOut[1] = dvy;
        dvOut[2] = dvz;
        return true;
    }

    /** 3×3 线性方程组求解（列主元高斯消元）；奇异返回 null。 */
    private static double[] solve3(double[][] m, double[] b) {
        double[][] a = new double[3][4];
        for (int i = 0; i < 3; i++) {
            for (int j = 0; j < 3; j++) {
                a[i][j] = m[i][j];
            }
            a[i][3] = b[i];
        }
        for (int c = 0; c < 3; c++) {
            int p = c;
            for (int r = c + 1; r < 3; r++) {
                if (Math.abs(a[r][c]) > Math.abs(a[p][c])) {
                    p = r;
                }
            }
            if (Math.abs(a[p][c]) < 1.0E-9) {
                return null;
            }
            double[] tmp = a[c]; a[c] = a[p]; a[p] = tmp;
            double div = a[c][c];
            for (int j = c; j < 4; j++) {
                a[c][j] /= div;
            }
            for (int r = 0; r < 3; r++) {
                if (r == c) {
                    continue;
                }
                double f = a[r][c];
                for (int j = c; j < 4; j++) {
                    a[r][j] -= f * a[c][j];
                }
            }
        }
        return new double[]{a[0][3], a[1][3], a[2][3]};
    }

    // ── 抵达段：SOI 双曲接近 → 捕获制动 LOI-1 → 近心点圆化 LOI-2 → 环轨择机 → 离轨 DOI → 着陆腿 → 动力下降 ──

    /** 目标天体引力影响球半径（m）：a·(m/M)^(2/5) 的近似（按 orbitRadius/radius 和 μ 之比）。 */
    private static double soiRadius(CelestialBodies.Body body) {
        if (body == CelestialBodies.MOON) {
            return MOON_SOI_M;
        }
        // 行星 SOI 真实值量级（m）：金星≈614,000 km，火星≈1,443,000 km，水星≈112,000 km，谷神星≈1,300 km
        if (body == CelestialBodies.VENUS) {
            return 6.14E8;
        }
        if (body == CelestialBodies.MARS) {
            return 1.443E9;
        }
        if (body == CelestialBodies.MERCURY) {
            return 1.12E8;
        }
        if (body == CelestialBodies.CERES) {
            return 2.2E6;
        }
        return Math.max(body.radius() * 6.0, 1.0E7);
    }

    /**
     * 解析推进到下降段指定高度（二分查找时间点，返回需 coastUniversal 推进的秒数；0=不需要）。
     * 用于真空天体离轨椭圆：让动力下降从约 10 km 高度（带明显下降速度）开始，而不是在近心点附近干等自由落体。
     */
    public static double coastToAltitude(LunarFlight f, double targetAlt) {
        double tPeri = f.timeToPeriapsisSec();
        if (!Double.isFinite(tPeri) || tPeri <= 1.0 || f.altitude() <= targetAlt) {
            return 0.0;
        }
        LunarFlight.State snap = f.captureState();
        double lo = 0.0;
        double hi = 1.0;
        for (int it = 0; it < 16; it++) {
            double mid = (lo + hi) * 0.5;
            f.applyState(snap);
            boolean ok = f.coastUniversal(tPeri * mid);
            if (ok && f.altitude() > targetAlt) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        f.applyState(snap);
        return tPeri * lo;
    }

    /**
     * 切入目标 SOI 的标准双曲入口（自适应）：从 r_e（SOI 内 0.35×半径）以到达 v∞ 瞄准高度 100 km 的近心点，
     * 之后完全由目标中心二体动力学积分，不是传送。
     */
    public static void enterStandardEntry(LunarFlight f, CelestialBodies.Body body,
                                           TrajectoryCalculator.TransferPlan tr) {
        double mu = body.mu();
        double rp = body.radius() + ARRIVAL_PARK_ALT_M;
        double vin = Math.max(60.0, tr.arrivalVinf());
        double soi = soiRadius(body);
        double re = Math.max(rp * 6.0, Math.min(soi * 0.35, 6.0E8));
        re = Math.min(re, soi * 0.5);
        double vp = Math.sqrt(vin * vin + 2.0 * mu / rp);
        double h = rp * vp;
        double vt = h / re;
        double v2 = vin * vin + 2.0 * mu / re;
        double vr2 = v2 - vt * vt;
        if (vr2 <= 1.0) {
            vt = Math.sqrt(Math.max(0.0, v2 * 0.45));
            vr2 = Math.max(1.0, v2 - vt * vt);
        }
        double vr = -Math.sqrt(Math.max(0.0, vr2));
        f.setTargetEntry(body, re, 0.0, 0.0, vr, vt, 0.0);
    }

    /** 当前轨道顺行切向单位向量（v 去掉径向分量；退化时用 h×r̂）。 */
    private static double[] progradeTangent(LunarFlight f) {
        double r = Math.max(1.0, f.r());
        double ux = f.px() / r, uy = f.py() / r, uz = f.pz() / r;
        double vr = f.vx() * ux + f.vy() * uy + f.vz() * uz;
        double tx = f.vx() - vr * ux, ty = f.vy() - vr * uy, tz = f.vz() - vr * uz;
        double tl = Math.sqrt(tx * tx + ty * ty + tz * tz);
        if (tl > 1.0E-6) {
            return new double[]{tx / tl, ty / tl, tz / tl};
        }
        double hx = f.py() * f.vz() - f.pz() * f.vy();
        double hy = f.pz() * f.vx() - f.px() * f.vz();
        double hz = f.px() * f.vy() - f.py() * f.vx();
        double cx = hy * uz - hz * uy, cy = hz * ux - hx * uz, cz = hx * uy - hy * ux;
        double cl = Math.sqrt(cx * cx + cy * cy + cz * cz);
        if (cl > 1.0E-6) {
            return new double[]{cx / cl, cy / cl, cz / cl};
        }
        return new double[]{1.0, 0.0, 0.0};
    }

    /**
     * 自适应速度矢量闭环点火：把当前惯性速度矢量推到 target（m/s）。
     * 姿态未对准前不点火；油门按误差/时间常数连续比例给出（大推力级也不冲过头）；误差 ≤ tol 视为完成。
     *
     * @return true = 已达标（本步熄火）
     */
    private boolean velocityBurn(LunarFlight f, RocketSpec spec, int stageMask, Control out,
                                 double tvx, double tvy, double tvz, double tol, double tau) {
        out.autopilot = false;
        out.external = true;
        double ex = tvx - f.vx(), ey = tvy - f.vy(), ez = tvz - f.vz();
        double em = Math.sqrt(ex * ex + ey * ey + ez * ez);
        if (em <= tol) {
            out.throttle = 0;
            out.hasDir = false;
            return true;
        }
        double dx = ex / em, dy = ey / em, dz = ez / em;
        out.hasDir = true;
        out.dx = dx;
        out.dy = dy;
        out.dz = dz;
        double[] nose = f.attitude().noseInertial();
        double align = nose[0] * dx + nose[1] * dy + nose[2] * dz;
        double aMax = maxThrustAccel(f, spec, stageMask);
        if (aMax < 0.01 || align < 0.985) {
            out.throttle = 0;
            return false;
        }
        double aReq = em / Math.max(0.05, tau);
        int thr = (int) Math.round(clamp(aReq / aMax, 0.0, 1.0) * 100.0);
        if (thr < 1) {
            thr = 1;
        }
        out.throttle = thr;
        return false;
    }

    /** 抵达段主控制（完全实测闭环：每一子步由当前真实状态决定，不按固定时刻表）。 */
    private void controlArrival(LunarFlight f, RocketSpec spec, int stageMask,
                                Control out, CelestialBodies.Body body, TrajectoryCalculator.TransferPlan tr) {
        if (!f.inTargetFrame()) {
            // 不再瞬移进目标 SOI：若因外部原因回到地球中心系，退回转移滑行阶段，由真实 N 体轨道重新进入
            phase = 3;
            subPhase = 0;
            phaseT = f.missionTime();
            out.throttle = 0;
            out.autopilot = false;
            out.external = false;
            out.hasDir = false;
            return;
        }
        double mu = f.mu();
        double R = f.bodyRadius();
        double rPark = R + ARRIVAL_PARK_ALT_M;
        double alt = f.altitude();

        // 触地优先判定（任何抵达子阶段/玩家手动接管后触地都走到这里）
        if (!f.launched()) {
            landedFlag = true;
            landingLat = f.latDeg();
            landingLon = f.lonDeg();
            phase = 9;
            subPhase = 0;
            out.throttle = 0;
            out.autopilot = false;
            out.external = false;
            out.hasDir = false;
            done(String.format(java.util.Locale.ROOT, "已着陆%s：落点 %.1f°, %.1f°（触地速度 %.1f m/s）",
                    body.zhName(), landingLat, landingLon, f.lastTouchdownMps()));
            return;
        }

        // ── phase 4：SOI 双曲接近（无动力滑行，可加速）→ 自适应触发捕获 ──
        if (phase == 4) {
            subPhase = 0;
            out.throttle = 0;
            out.autopilot = false;
            out.external = false;
            out.hasDir = false;
            LunarFlight.Orbit o = f.orbit();
            double aMax = maxThrustAccel(f, spec, stageMask);
            double r = f.r();
            double rpT = Math.min(rPark, Math.max(R + 20_000.0, o.periAlt + R));
            double vtApo = r > rpT * 1.001
                    ? Math.sqrt(mu * (2.0 / r - 2.0 / (r + rpT)))
                    : Math.sqrt(mu / r);
            double dvEst = Math.max(0.0, f.speed() - vtApo);
            double tBurn = aMax > 0.05 ? dvEst / (aMax * 0.8) : 1.0E9;
            // 2026-12-27：危险判定只在近星段（< 4 万 km）生效。SOI 边界附近（~60 万 km）太阳潮汐与行星引力同量级，
            // 瞬时二体“近心点”会被摄动快速拉低（155→73 km/2 小时），旧逻辑一看到 danger 就在 SOI 边沿提前点火
            // 捕获（烧 ~2.8 km/s 换来 60 万 × 150 km 的巨椭圆，滑到近心点要 7 天，实机等 4 分钟以上）！
            // 近距离才用近心点判危险；远处一律按 alt<=startAlt 的正常逆推窗口点火。
            boolean danger = alt < 4.0E7 && o.periAlt < ARRIVAL_PARK_ALT_M - 25_000.0;
            double margin = Math.max(130_000.0, tBurn * Math.max(0.0, -f.vr()) * 1.8 + 80_000.0);
            double startAlt = ARRIVAL_PARK_ALT_M + margin;
            double tPeri = f.timeToPeriapsisSec();
            boolean nearPeri = Double.isFinite(tPeri) && tPeri <= Math.max(8.0, tBurn * 2.2 + 4.0);
            if (danger || nearPeri || alt <= startAlt) {
                phase = 5;
                subPhase = 0;
                phaseT = f.missionTime();
                statusMsg = String.format(java.util.Locale.ROOT,
                        "进入%s捕获窗口：近心点逆推制动开始（高度 %.0f km，相对速度 %.0f m/s，需 Δv ≈ %.0f m/s）",
                        body.zhName(), alt / 1000.0, f.speed(), dvEst);
                return;
            }
            statusMsg = String.format(java.util.Locale.ROOT,
                    "双曲接近%s：高度 %.0f km，相对速度 %.0f m/s，近心点 %.0f km，距捕获窗口 %.0f s（逆推约 %.0f m/s）",
                    body.zhName(), alt / 1000.0, f.speed(), Math.max(0.0, o.periAlt) / 1000.0,
                    Double.isFinite(tPeri) ? Math.max(0.0, tPeri) : -1.0, dvEst);
            return;
        }

        // ── phase 5：捕获制动 LOI-1 → 进入 rp = 100 km 的环目标椭圆轨道 ──
        if (phase == 5) {
            double r = f.r();
            double vtApo = r > rPark * 1.002
                    ? Math.sqrt(mu * (2.0 / r - 2.0 / (r + rPark)))
                    : Math.sqrt(mu / r);
            double[] th = progradeTangent(f);
            boolean stopped = velocityBurn(f, spec, stageMask, out,
                    th[0] * vtApo, th[1] * vtApo, th[2] * vtApo, 1.2, 0.55);
            LunarFlight.Orbit o = f.orbit();
            boolean safeEllipse = o.bound && o.periAlt >= 40_000.0 && o.apoAlt <= 320_000.0 && alt > 35_000.0;
            if ((stopped || safeEllipse) && o.bound && o.periAlt >= 30_000.0) {
                out.throttle = 0;
                phase = 6;
                subPhase = 0;
                phaseT = f.missionTime();
                out.throttle = 0;
                out.external = false;
                out.hasDir = false;
                statusMsg = String.format(java.util.Locale.ROOT,
                        "捕获制动完成：进入环%s椭圆轨道（远心点 %.0f km × 近心点 %.0f km），滑向近心点圆化",
                        body.zhName(), o.apoAlt / 1000.0, o.periAlt / 1000.0);
                return;
            }
            statusMsg = String.format(java.util.Locale.ROOT,
                    "%s捕获制动 LOI-1：目标切向速度 %.0f m/s，当前 %.0f m/s（还差 %.0f m/s），高度 %.0f km",
                    body.zhName(), vtApo, f.speed(), Math.max(0.0, f.speed() - vtApo), alt / 1000.0);
            return;
        }

        // ── phase 6：捕获椭圆滑行 → 近心点圆化 LOI-2 → 100 km 停泊圆轨道 ──
        if (phase == 6) {
            if (subPhase == 0) {
                out.throttle = 0;
                out.autopilot = false;
                out.external = false;
                out.hasDir = false;
                LunarFlight.Orbit o = f.orbit();
                if (!o.bound || o.periAlt <= 0.0) {
                    phase = 5;
                    phaseT = f.missionTime();
                    statusMsg = "捕获椭圆异常（近心点过低）：重新点火抬高近心点";
                    return;
                }
                double triggerAlt = ARRIVAL_PARK_ALT_M + 25_000.0;
                double tPeri = f.timeToPeriapsisSec();
                boolean nearPeriTime = Double.isFinite(tPeri) && tPeri <= 4.0;
                if (alt <= triggerAlt || nearPeriTime) {
                    subPhase = 1;
                    phaseT = f.missionTime();
                    return;
                }
                statusMsg = String.format(java.util.Locale.ROOT,
                        "环%s椭圆轨道滑行：高度 %.0f km（%.0f × %.0f km），距离近心点圆化 %.0f s",
                        body.zhName(), alt / 1000.0, o.apoAlt / 1000.0, o.periAlt / 1000.0,
                        Double.isFinite(tPeri) ? tPeri : -1.0);
                return;
            }
            // LOI-2：在当前点圆化到 vc(r)（自适应，径向分量一并清零）
            double r = f.r();
            double vc = Math.sqrt(mu / r);
            double[] th = progradeTangent(f);
            boolean stopped = velocityBurn(f, spec, stageMask, out,
                    th[0] * vc, th[1] * vc, th[2] * vc, 1.0, 0.5);
            LunarFlight.Orbit o = f.orbit();
            boolean nearCircular = o.bound && o.ecc <= 0.015 && Math.abs(o.apoAlt - o.periAlt) <= 40_000.0;
            if ((stopped || nearCircular) && o.bound && Math.abs(o.apoAlt - o.periAlt) <= 80_000.0) {
                out.throttle = 0;
                phase = 7;
                subPhase = 0;
                phaseT = f.missionTime();
                out.throttle = 0;
                out.external = false;
                out.hasDir = false;
                statusMsg = String.format(java.util.Locale.ROOT,
                        "已进入环%s停泊轨道：%.0f km × %.0f km（剩余 Δv %.0f m/s），开始择机离轨",
                        body.zhName(), o.apoAlt / 1000.0, o.periAlt / 1000.0, f.dvTotal(stageMask));
                return;
            }
            statusMsg = String.format(java.util.Locale.ROOT,
                    "%s近心点圆化 LOI-2：高度 %.0f km，圆轨道速度 %.0f m/s，当前 %.0f m/s",
                    body.zhName(), alt / 1000.0, vc, f.speed());
            return;
        }

        // ── phase 7：环目标停泊轨道择机 → 离轨制动 DOI → 展开着陆腿 ──
        if (phase == 7) {
            if (subPhase == 0) {
                out.throttle = 0;
                out.autopilot = false;
                out.external = false;
                out.hasDir = false;
                double wait = 10.0;
                double dtWait = f.missionTime() - phaseT;
                if (dtWait >= wait) {
                    subPhase = 1;
                    phaseT = f.missionTime();
                } else {
                    LunarFlight.Orbit o = f.orbit();
                    statusMsg = String.format(java.util.Locale.ROOT,
                            "环%s停泊轨道 %.0f × %.0f km 择机：离轨窗口 T-%.1f s（剩余 Δv %.0f m/s）",
                            body.zhName(), o.apoAlt / 1000.0, o.periAlt / 1000.0,
                            Math.max(0.0, wait - dtWait), f.dvTotal(stageMask));
                    return;
                }
            }
            double r = f.r();
            double deAlt = body.hasAtmosphere() ? 35_000.0 : 2_500.0;
            double rDe = R + deAlt;
            double vApo = Math.sqrt(mu * (2.0 / r - 2.0 / (r + rDe)));
            double[] th = progradeTangent(f);
            boolean stopped = velocityBurn(f, spec, stageMask, out,
                    th[0] * vApo, th[1] * vApo, th[2] * vApo, 0.8, 0.4);
            LunarFlight.Orbit o = f.orbit();
            boolean deDone = o.periAlt <= deAlt + 1_500.0 && o.periAlt >= 1_000.0;
            if (stopped || deDone) {
                if (o.periAlt < 1_000.0 && o.periAlt > -1.0E9) {
                    // 过冲保护：近心点过低会撞毁 → 重新圆化后再择机
                    phase = 5;
                    subPhase = 0;
                    phaseT = f.missionTime();
                    statusMsg = "离轨过冲（近心点过低）：紧急逆推修正，重新抬高近心点";
                    return;
                }
                if (spec == RocketSpec.PROTON && (stageMask & 4) != 0 && !f.isPayloadOnly()) {
                    // 2026-12-24 用户定稿：质子号用荷载段（着陆器）着陆，不是连着三级一起着陆 ——
                    // 离轨制动完成即抛弃三级（БУЛКА 推进级含余油），仅荷载段下降/着陆/上升。
                    out.throttle = 0;
                    out.autopilot = false;
                    out.external = false;
                    out.hasDir = false;
                    out.payloadOnly = true;
                    statusMsg = "离轨制动完成：抛弃三级推进级，仅荷载段（着陆器）下降着陆";
                    return;
                }
                f.deployLandingGear();
                phase = 8;
                subPhase = 0;
                terminalBrake = false;
                phaseT = f.missionTime();
                out.throttle = 0;
                out.external = false;
                out.hasDir = false;
                statusMsg = String.format(java.util.Locale.ROOT,
                        "离轨制动完成：近心点 %.0f km；着陆腿已展开 → %s下降滑行",
                        o.periAlt / 1000.0, body.hasAtmosphere() ? "大气再入 + " : "");
                return;
            }
            statusMsg = String.format(java.util.Locale.ROOT,
                    "%s离轨制动 DOI：目标近心点 %.0f km，当前 %.0f m/s → %.0f m/s（还差 %.0f m/s）",
                    body.zhName(), deAlt / 1000.0, f.speed(), vApo, Math.max(0.0, f.speed() - vApo));
            return;
        }

        // ── phase 8：下降（subPhase 0 = 无动力滑行/大气减速；1 = 动力下降软着陆）──
        if (phase == 8) {
            boolean atmo = body.hasAtmosphere();
            if (subPhase == 0) {
                out.throttle = 0;
                out.autopilot = false;
                out.external = false;
                out.hasDir = false;
                double q = f.lastQPa();
                // 大气星球（火星/金星）下降：虚空内先经历大气燃烧、RCS 保持防热大底迎风，
                // 转入目标维度（realSurfaceDescent）后才由着陆器点火缓冲软着陆——不开伞（伞只用于地球返回舱）。
                if (atmo && alt < 110_000.0) {
                    double[] wv = f.relativeVelocity();
                    double ws = Math.sqrt(wv[0] * wv[0] + wv[1] * wv[1] + wv[2] * wv[2]);
                    out.external = true;
                    out.hasDir = true;
                    if (ws > 2.0) {
                        out.dx = -wv[0] / ws;
                        out.dy = -wv[1] / ws;
                        out.dz = -wv[2] / ws;
                    } else {
                        out.dx = f.px() / Math.max(1.0, f.r());
                        out.dy = f.py() / Math.max(1.0, f.r());
                        out.dz = f.pz() / Math.max(1.0, f.r());
                    }
                }
                double powerAlt = atmo ? 3_500.0 : 12_000.0;
                boolean startPower = atmo ? (realSurfaceDescent && alt <= powerAlt) : (alt <= powerAlt);
                if (startPower) {
                    subPhase = 1;
                    phaseT = f.missionTime();
                    statusMsg = String.format(java.util.Locale.ROOT,
                            "到达%s动力下降起点：高度 %.0f m，速度 %.0f m/s，着陆腿已展开",
                            body.zhName(), alt, f.speed());
                    return;
                }
                statusMsg = atmo
                        ? String.format(java.util.Locale.ROOT,
                        "%s大气再入（RCS 防热大底迎风）：高度 %.0f km，速度 %.0f m/s，动压 %.0f Pa，热盾 %.0f%%",
                        body.zhName(), alt / 1000.0, f.speed(), q, Math.min(100.0, f.shieldDamage() * 100.0))
                        : String.format(java.util.Locale.ROOT,
                        "环%s离轨下降：高度 %.0f km，速度 %.0f m/s（近心点 %.0f km）",
                        body.zhName(), alt / 1000.0, f.speed(), f.orbit().periAlt / 1000.0);
                return;
            }
            poweredDescent(f, spec, stageMask, out, body);
            return;
        }
        if (phase == 9) {
            out.throttle = 0;
            out.autopilot = false;
            out.external = false;
            out.hasDir = false;
            return;
        }
    }

    /** 动力下降闭环（水平逆推减速 + 末端自杀制动曲线软着陆；姿态/油门每步按实测高度速度重算）。 */
    private void poweredDescent(LunarFlight f, RocketSpec spec, int stageMask, Control out, CelestialBodies.Body body) {
        double r = Math.max(1.0, f.r());
        double mu = f.mu();
        double g = mu / (r * r);
        double alt = Math.max(0.0, r - f.bodyRadius());
        double ux = f.px() / r, uy = f.py() / r, uz = f.pz() / r;
        double vrx = f.vx(), vry = f.vy(), vrz = f.vz();
        double vr = vrx * ux + vry * uy + vrz * uz;
        double hx = vrx - vr * ux, hy = vry - vr * uy, hz = vrz - vr * uz;
        double vh = Math.sqrt(hx * hx + hy * hy + hz * hz);
        double aMax = maxThrustAccel(f, spec, stageMask);
        out.autopilot = false;
        out.external = true;
        out.hasDir = true;
        double ax, ay, az;
        if (vh > 12.0 && aMax > 0.05) {
            // ── 水平制动段：先留出「抵消重力 + 稳高度」的向上分量，再用剩余推力逆速度水平分量减速 ──
            // （2026-12-23：以前只在 alt<1.5 km 才补重力，水星 3 km/s 水平速度在 10 km 高空边减速边下坠砸地）
            double aV = g + (0.0 - vr) / 0.35;
            if (aV < 0.0) {
                aV = 0.0;
            }
            double aVCap = aMax * 0.85;
            if (aV > aVCap) {
                aV = aVCap;
            }
            double aH = Math.sqrt(Math.max(0.0, aMax * aMax * 0.92 - aV * aV));
            aH = Math.min(aH, vh / 0.5);
            ax = ux * aV - hx / vh * aH;
            ay = uy * aV - hy / vh * aH;
            az = uz * aV - hz / vh * aH;
        } else {
            // ── 末端垂直下降段：自由落体降速积累 → 到达「可用制动力能刹停」的高度后按速度曲线持续反推制动 ──
            // aBrake 取接近可用净减速（90% 推力扣重力）；最后 25 m 交给轻触速度控制，避免高空悬停耗光燃料
            terminalBrake = true;
            double aBrake = Math.max(0.5, Math.min(aMax * 0.9 - g, Math.max(3.0, g * 0.5 + 5.0))); // cap：低重力/高推重比时避免最小 1% 油门就超过悬停推力而卡在半空
            double touchAlt = 120.0;
            double vDownCur = Math.max(0.0, -vr);
            double vAllow = Math.sqrt(2.0 * aBrake * Math.max(0.0, alt - touchAlt));
            boolean brakeNow = alt < touchAlt || vDownCur >= 0.82 * vAllow || terminalBrake;
            double aUp;
            if (!brakeNow) {
                aUp = 0.0;
            } else if (alt < touchAlt) {
                aUp = g + (-1.5 - vr) / 0.20;
            } else {
                // 沿保守制动速度曲线 v = 0.58·sqrt(2·aBrake·h) 持续反推（留有制动能力余量给姿态/离散延迟）
                double vTgt = -2.5 - 0.58 * Math.sqrt(2.0 * aBrake * Math.max(0.0, alt - touchAlt));
                aUp = g + aBrake * 0.36 + (vTgt - vr) / 0.30;
                if (aUp > aMax * 0.98) {
                    aUp = aMax * 0.98;
                }
            }
            if (aUp < 0.0) {
                aUp = 0.0;
            }
            if (aUp <= 1.0E-6) {
                ax = 0.0;
                ay = 0.0;
                az = 0.0;
            } else {
                ax = ux * aUp;
                ay = uy * aUp;
                az = uz * aUp;
                // 水平残余速度修正（小倾角，避免近地时把推力方向偏过多导致姿态未对准而熄火）
                if (vh > 1.5) {
                    double aH = Math.min(aUp * 0.06, Math.min(aMax * 0.06, vh / 0.8));
                    ax -= hx / vh * aH;
                    ay -= hy / vh * aH;
                    az -= hz / vh * aH;
                }
            }
        }
        double amag = Math.sqrt(ax * ax + ay * ay + az * az);
        if (amag < 1.0E-4 || aMax < 0.01) {
            out.dx = ux;
            out.dy = uy;
            out.dz = uz;
            out.throttle = 0;
        } else {
            double dx = ax / amag, dy = ay / amag, dz = az / amag;
            out.dx = dx;
            out.dy = dy;
            out.dz = dz;
            double[] nose = f.attitude().noseInertial();
            double align = nose[0] * dx + nose[1] * dy + nose[2] * dz;
            int thr = (int) Math.round(clamp(amag / aMax, 0.0, 1.0) * 100.0);
            if (thr > 0 && thr < 1) {
                thr = 1;
            }
            if (align < 0.955) {
                // 姿态与目标推力方向有夹角时不再直接熄火（0% 油门）：低空动力下降接手瞬间若横向修正要求方向
                // 偏离当前竖直姿态二十多度，直接熄火会白掉 1 km 制动窗口砸地（金星/火星着陆实测）。
                // 改为按夹角平滑降推力：夹角 45° 以下仍保留大部分推力先制动，同时姿态继续对齐。
                double trust = clamp((align - 0.60) / 0.355, 0.0, 1.0);
                thr = (int) Math.round(thr * trust);
            }
            out.throttle = thr <= 0 ? 0 : Math.max(1, thr);
        }
        if (!f.launched()) {
            landedFlag = true;
            landingLat = f.latDeg();
            landingLon = f.lonDeg();
            phase = 9;
            subPhase = 0;
            out.throttle = 0;
            out.external = false;
            out.hasDir = false;
            done(String.format(java.util.Locale.ROOT, "已着陆%s：动力下降完成，落点 %.1f°, %.1f°（触地速度 %.1f m/s）",
                    body.zhName(), landingLat, landingLon, f.lastTouchdownMps()));
            return;
        }
        statusMsg = String.format(java.util.Locale.ROOT,
                "动力下降（%s）：高度 %.0f m，垂直 %.0f m/s，水平 %.0f m/s，油门 %d%%",
                body.zhName(), alt, -vr, vh, out.throttle);
    }

    /**
     * 当前出发相位角：对月球 = 月球地心黄经 − 飞船绕地经度（度）；对行星 = 目标日心黄经 − 地球日心黄经（度）。
     */
    private static double phaseNowDeg(LunarFlight f, CelestialBodies.Body target) {
        if (target == CelestialBodies.MOON) {
            double ship = Math.toDegrees(Math.atan2(f.px(), f.pz()));
            double moon = Math.toDegrees(SolarEphemeris.phaseOf(CelestialBodies.MOON)
                    + 2.0 * Math.PI * f.missionTime() / LunarFlight.MOON_PERIOD_S);
            return normalize180(moon - ship);
        }
        // 行星：目标与地球的日心黄经差（与星图同一星历）
        double[] tp = SolarEphemeris.helioPos(target, f.missionTime());
        double[] ep = SolarEphemeris.helioPos(CelestialBodies.EARTH, f.missionTime());
        double lonT = Math.toDegrees(Math.atan2(tp[0], tp[2]));
        double lonE = Math.toDegrees(Math.atan2(ep[0], ep[2]));
        return normalize180(lonT - lonE);
    }

    /** 距离下一次目标行星转移窗口秒数（正）；纯日心相对相位运动，与飞船在 LEO 的轨道相位无关。 */
    public static double secondsToPlanetWindow(LunarFlight f, CelestialBodies.Body target, TrajectoryCalculator.TransferPlan tr) {
        if (target == CelestialBodies.MOON) {
            LunarFlight.Orbit o = f.orbit();
            double w = f.secondsToWindow(o);
            if (w >= 0.0) {
                return w;
            }
        }
        double targetPeriodS = target.orbitalPeriodDays() * 86_400.0;
        double earthPeriodS = CelestialBodies.EARTH.orbitalPeriodDays() * 86_400.0;
        double wTar = 2.0 * Math.PI / Math.max(1.0, targetPeriodS);
        double wEarth = 2.0 * Math.PI / earthPeriodS;
        double rate = wTar - wEarth; // 目标相对地球的日心角速度
        if (Math.abs(rate) < 1.0E-12) {
            return 0.0;
        }
        double delta = Math.toRadians(normalize180(tr.phaseAngleDeg() - phaseNowDeg(f, target)));
        double synodic = Math.abs(2.0 * Math.PI / rate);
        double t = delta / rate;
        t = ((t % synodic) + synodic) % synodic;
        return t;
    }

    // ── 工具 ───────────────────────────────────────────────────────────────

    /**
     * 着陆段可用的保守推力加速度：当前级推进剂不足 25% 时按下一在位级的推力/质量估算，
     * 避免拿「马上烧完的一级」大推力去算制动距离导致点火太晚（2026-12-22 离线标定）。
     */
    private static double landingAMax(LunarFlight f, RocketSpec spec, int stageMask) {
        int act = f.activeStage();
        if (act < 0 || act > 2) {
            return maxThrustAccel(f, spec, stageMask);
        }
        double propKg = f.prop(act);
        double frac = propKg / Math.max(1.0, spec.stages[act].propKg());
        int use = act;
        if (frac < 0.25) {
            for (int i = act + 1; i < 3; i++) {
                if ((stageMask & (1 << i)) != 0) {
                    use = i;
                    break;
                }
            }
        }
        LunarRocketSpec.Stage st = spec.stages[Math.min(use, spec.stages.length - 1)];
        double alt = f.altitude();
        double pr = alt < LunarFlight.ATM_TOP ? Math.exp(-Math.max(0.0, alt) / LunarFlight.H_SCALE) : 0.0;
        double F = st.thrustVacN() + (st.thrustSlN() - st.thrustVacN()) * pr;
        double m = Math.max(1.0, f.lastMassKg());
        return F / m;
    }

    public static double maxThrustAccel(LunarFlight f, RocketSpec spec, int stageMask) {
        int act = f.activeStage();
        if (act < 0) {
            for (int i = 0; i < 3; i++) {
                if ((stageMask & (1 << i)) != 0) {
                    act = i;
                    break;
                }
            }
        }
        if (act < 0) {
            return 0.0;
        }
        LunarRocketSpec.Stage st = spec.stages[Math.min(act, spec.stages.length - 1)];
        double alt = f.altitude();
        double pr = alt < LunarFlight.ATM_TOP ? Math.exp(-Math.max(0.0, alt) / LunarFlight.H_SCALE) : 0.0;
        double F = st.thrustVacN() + (st.thrustSlN() - st.thrustVacN()) * pr;
        double m = Math.max(1.0, f.lastMassKg());
        return F / m;
    }

    public static double smoothstep(double a, double b, double x) {
        double t = clamp((x - a) / (b - a), 0.0, 1.0);
        return t * t * (3.0 - 2.0 * t);
    }

    public static double clamp(double v, double a, double b) {
        return v < a ? a : (v > b ? b : v);
    }

    public static double norm360(double deg) {
        double d = deg % 360.0;
        if (d < 0.0) {
            d += 360.0;
        }
        return d;
    }

    public static double wrap180(double deg) {
        double d = ((deg + 180.0) % 360.0 + 360.0) % 360.0 - 180.0;
        return d;
    }

    private static double normalize180(double deg) {
        return wrap180(deg);
    }
}
