package me.moltea.newhorizon.client.map;

import java.util.ArrayList;
import java.util.List;

import me.moltea.newhorizon.network.LunarNodePayload;
import me.moltea.newhorizon.client.ClientFlightShare;
import me.moltea.newhorizon.client.EarthClient;
import me.moltea.newhorizon.client.PlanetMapClient;
import me.moltea.newhorizon.client.FlightSource;
import me.moltea.newhorizon.client.RocketFlightSource;
import me.moltea.newhorizon.client.VoidFlightSource;
import me.moltea.newhorizon.network.SharedFlightsPayload;
import me.moltea.newhorizon.rocket.CelestialBodies;
import me.moltea.newhorizon.rocket.LunarFlight;
import me.moltea.newhorizon.rocket.LunarRocketEntity;
import me.moltea.newhorizon.rocket.OrbitPath;
import me.moltea.newhorizon.rocket.SolarEphemeris;
import me.moltea.newhorizon.rocket.SolarEphemeris;
import me.moltea.newhorizon.rocket.PlanetBiomes;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * KSP 式 3D 星图（三渲二 · 像素风）：微缩太阳系 + 玩家轨道 + 轨迹 + 机动节点。
 *
 * <p>渲染方式：客户端软件 3D 投影 + 像素风扁平色阶（toon 分 3 档硬边明暗 + 深色描边 + 2px 像素块），
 * 与包内像素画风一致；不依赖地形/实体渲染，进出太空（含外部动画表现层）都能用。</p>
 *
 * <p>交互：左键拖动旋转视角、滚轮缩放、点击星球聚焦、点击轨道放置机动节点、拖节点 6 个手柄调 Δv
 * （顺行/逆行/法向/反法向/径向/反径向）、右键节点清除、F 聚焦火箭、Tab 切换焦点、M/ESC 关闭。</p>
 */
public final class StarMapScreen extends Screen {

    // ── 天体索引（与 SolarEphemeris.BODIES 顺序一致，覆盖整个太阳系）──
    private static final int SUN = 0, MERCURY = 1, VENUS = 2, EARTH = 3, MOON = 4, MARS = 5, CERES = 6,
            JUPITER = 7, IO = 8, EUROPA = 9, SATURN = 10, ENCELADUS = 11, TITAN = 12,
            URANUS = 13, MIRANDA = 14, NEPTUNE = 15, TRITON = 16, PLUTO = 17, CHARON = 18, ROCKET = 19;
    private static final int NB = SolarEphemeris.BODIES.length;
    private static final String[] BODY_NAMES = {"太阳", "水星", "金星", "地球", "月球", "火星", "谷神星",
            "木星", "木卫一", "木卫二", "土星", "土卫二", "土卫六", "天王星", "天卫五", "海王星", "海卫一", "冥王星", "冥卫一"};
    private static final int[] FOCUS_CYCLE = {ROCKET, EARTH, MOON, SUN, MERCURY, VENUS, MARS, CERES,
            JUPITER, IO, EUROPA, SATURN, ENCELADUS, TITAN, URANUS, MIRANDA, NEPTUNE, TRITON, PLUTO, CHARON};
    private static final double AU = CelestialBodies.EARTH.orbitRadius();
    private static final double MOON_R = CelestialBodies.MOON.orbitRadius();
    private static final double[] BODY_RADIUS = new double[NB];
    private static final double[] BODY_PERIOD_S = new double[NB];
    private static final double[] BODY_ORBIT_R = new double[NB];
    private static final double[] BODY_PHASE0 = new double[NB];
    private static final int[] BODY_PARENT = new int[NB];

    static {
        for (int i = 0; i < NB; i++) {
            CelestialBodies.Body b = SolarEphemeris.BODIES[i];
            BODY_RADIUS[i] = b.radius();
            BODY_PERIOD_S[i] = b.orbitalPeriodDays() * 86400.0;
            BODY_ORBIT_R[i] = b.orbitRadius();
            BODY_PHASE0[i] = SolarEphemeris.phaseOf(b);
            int pi = -1;
            for (int j = 0; j < NB; j++) {
                if (SolarEphemeris.BODIES[j] == b.parent()) {
                    pi = j;
                    break;
                }
            }
            BODY_PARENT[i] = pi;
        }
    }

    // ── 三渲二像素调色板（每颗天体：受光/中间/背光/描边/轨道线）──
    private static final int[] BODY_LIT = {0xFFFFFBE0, 0xFFD8D0C8, 0xFFFFE9B0, 0xFF63B8FF, 0xFFE8E4DA, 0xFFFF9A6A, 0xFFC8C0B4, 0xFFFFE0C0, 0xFFFFE680, 0xFFFFF8EA, 0xFFFFF0C8, 0xFFFFFFFF, 0xFFFFD090, 0xFFE0FFFF, 0xFFF0F0F0, 0xFF90B0FF, 0xFFE8E8F0, 0xFFFFE0D0, 0xFFE8E8E8};
    private static final int[] BODY_MID = {0xFFFFE066, 0xFF9C948C, 0xFFE0B870, 0xFF2F7BD8, 0xFFB4AEA2, 0xFFD8603A, 0xFF928A80, 0xFFE8B878, 0xFFF0C040, 0xFFE8DCC8, 0xFFE8C878, 0xFFE8F0F8, 0xFFE8A850, 0xFF90E0E8, 0xFFC8C8D0, 0xFF4878E8, 0xFFC8B8C8, 0xFFE0B8A0, 0xFFB8B8C0};
    private static final int[] BODY_DARK = {0xFFFFB030, 0xFF54504C, 0xFF8A6A38, 0xFF16428A, 0xFF66605A, 0xFF7A2C18, 0xFF504A44, 0xFFA07040, 0xFFC08020, 0xFFB0A894, 0xFFB89048, 0xFFB0C0D0, 0xFFB07030, 0xFF50A8B8, 0xFF909098, 0xFF2040A0, 0xFFA090A8, 0xFFA88070, 0xFF808088};
    private static final int[] BODY_OUTLINE = {0xFF7A3A08, 0xFF221E1C, 0xFF3A2A12, 0xFF0A1E3C, 0xFF26221E, 0xFF300F08, 0xFF201C18, 0xFF3A2410, 0xFF3A2A08, 0xFF302A20, 0xFF3A2C12, 0xFF202830, 0xFF3A2008, 0xFF103040, 0xFF202028, 0xFF0C1840, 0xFF302830, 0xFF302018, 0xFF202024};
    private static final int[] BODY_RING = {0xFFFFC040, 0xFF8A827A, 0xFFC8A860, 0xFF4A8AE0, 0xFFB0B4C0, 0xFFE06A40, 0xFF9A9288, 0xFFC8A060, 0xFFC8C080, 0xFFB8B8C0, 0xFFE0C080, 0xFFC0D0E0, 0xFFC89850, 0xFF80D8E0, 0xFFA8A8B8, 0xFF4878E8, 0xFFB8A8C0, 0xFFC8A090, 0xFFA0A0A8};

    // ── KSP 风格 UI 配色（与飞行 HUD 统一）──
    private static final int PANEL_BG = 0xC8101418;
    private static final int PANEL_EDGE = 0xFF3C4A58;
    private static final int KSP_GREEN = 0xFF7CFC4A;
    private static final int KSP_AMBER = 0xFFF0B040;
    private static final int KSP_YELLOW = 0xFFFFE04A;
    private static final int KSP_RED = 0xFFFF5A4A;
    private static final int KSP_CYAN = 0xFF5FE3FF;
    private static final int TEXT = 0xFFF2F5F8;
    private static final int DIM = 0xFF9AA7B8;
    private static final int ORBIT_COL = 0xFF5FE3FF;
    private static final int ORBIT_POST_COL = 0xFFFFC84A;
    private static final int TRAIL_COL = 0xA8CFE6FF;
    private static final int NODE_ANCHOR_COL = 0xFFFFFFFF;
    /** 6 个手柄：0=+P 1=-P 2=+N 3=-N 4=+R 5=-R */
    private static final int[] HANDLE_COL = {0xFF6CF06C, 0xFF6CF06C, 0xFFB078FF, 0xFFB078FF, 0xFF5FD8FF, 0xFF5FD8FF};
    private static final String[] HANDLE_NAME = {"+P", "-P", "+N", "-N", "+R", "-R"};

    private final FlightSource src;
    /** 自动驾驶火箭电脑选目标模式：点击星球/地球表面把目标发给服务端。 */
    private final boolean computerPick;
    /** 步行/未乘火箭时的多人观测星图：只显示其他玩家位置与 V 查看的轨道。 */
    private final boolean shareOnly;

    // ── 多人联机：其他玩家共享飞行器（位置标记 + V 切换查看轨道）──
    private List<SharedFlightsPayload.SharedFlight> remotes = new ArrayList<>();
    /** 正在查看轨迹的其他玩家 rocketId；-1 = 不查看。 */
    private int viewRemoteId = -1;
    private String viewRemoteName = "";
    private final List<double[]> remotePicks = new ArrayList<>(); // {sx, sy, rocketId}
    private static final int REMOTE_COL = 0xFFB8FF6A;
    private static final int REMOTE_SEL_COL = 0xFFFF7AE0;
    private static final int REMOTE_TRAJ_COL = 0xFFFF7AE0;

    // ── 相机（轨道相机：绕焦点转）──
    private double yawDeg = 38.0;
    private double pitchDeg = 24.0;
    private double camDist = 2.5E7;
    private int focus = ROCKET;
    private boolean cameraInit;

    // ── 本帧任务时间（种子群系表面 / 自转采样）与真实地图采样缓冲 ──
    private double frameT;
    /** 实时动态时间 = 任务时间 + 客户端实时秒（与虚空着色器 MissionTime 同一公式）。 */
    private double liveT;
    private String frameCenterId = "earth";
    private final int[] earthSample = new int[4];
    private boolean impactInfo;
    private double impactLatDeg;
    private double impactLonDeg;
    private String impactBiome = "";

    // ── 本帧相机快照（投影/拾取共用）──
    private int viewW = 480;
    private int viewH = 270;
    private double focal = 300.0;
    private final double[] focusPos = new double[3];
    private final double[] camPos = new double[3];
    private final double[] camR = new double[3];
    private final double[] camU = new double[3];
    private final double[] camF = new double[3];

    // ── 机动节点（本地编辑态，发送给服务端执行）──
    private boolean nodeOn;
    /** 当前节点是否已按 Enter 确认并发送给飞船（false=本地草稿，不会点火）。 */
    private boolean nodeSent;
    private double nodeTime = -1.0;
    private double dvP;
    private double dvN;
    private double dvR;

    // ── 交互状态 ──
    private boolean draggingCam;
    private boolean draggingHandle;
    private int dragHandleIndex = -1;
    private double pressX, pressY, lastX, lastY;
    private double handleDragStartDelta;
    private double handleDragDirX, handleDragDirY;
    private long lastNodeSendMs;
    private int mouseX, mouseY;

    // ── 本帧拾取缓存 ──
    private final List<double[]> trajPick = new ArrayList<>(); // {sx, sy, tSec}
    private final double[] handleSx = new double[6];
    private final double[] handleSy = new double[6];
    private boolean handlesVisible;
    private double anchorSx, anchorSy;
    private boolean anchorVisible;
    private double[] anchorPos = new double[3];
    private int clearBtnX, clearBtnY, clearBtnW = 62, clearBtnH = 14;
    private boolean clearBtnVisible;
    private boolean canPlaceNode;
    private boolean canEdit;

    /** 主世界：骑乘中的世界火箭实体。 */
    public StarMapScreen(LunarRocketEntity rocket) {
        this(new RocketFlightSource(rocket));
    }

    /** 虚空维度：星图存档记录（{@link VoidFlightSource}）——同一枚火箭、同一任务时间轴。 */
    public static StarMapScreen forVoid() {
        return new StarMapScreen(VoidFlightSource.INSTANCE);
    }

    /** 自动驾驶火箭电脑：打开星图选目标（点星球 = 目的地星球；点地球表面 = 坐标点对点目标）。 */
    public static StarMapScreen forComputer(FlightSource src) {
        return new StarMapScreen(src, true, false);
    }

    /** 步行/未乘火箭：多人观测星图（显示所有其他玩家的飞行器位置，按 V 查看轨道）。 */
    public static StarMapScreen forShared() {
        return new StarMapScreen(SharedMapSource.INSTANCE, false, true);
    }

    public StarMapScreen(FlightSource src) {
        this(src, false, false);
    }

    private StarMapScreen(FlightSource src, boolean computerPick, boolean shareOnly) {
        super(Component.literal(shareOnly ? "星图 · 多人观测" : computerPick ? "星图 · 自动驾驶电脑选目标" : "星图"));
        this.src = src;
        this.computerPick = computerPick;
        this.shareOnly = shareOnly;
        this.nodeOn = !shareOnly && src.nodeActive();
        this.nodeTime = src.nodeTime();
        this.dvP = src.nodeDvP();
        this.dvN = src.nodeDvN();
        this.dvR = src.nodeDvR();
        this.nodeSent = this.nodeOn;
        if (shareOnly) {
            this.focus = EARTH;
        }
    }

    @Override
    protected void init() {
        if (!cameraInit) {
            cameraInit = true;
            if (shareOnly) {
                camDist = 2.6E7;
                return;
            }
            LunarFlight.State st = SolarEphemeris.cruiseDisplayState(src.flightStateForMap());
            LunarFlight.Orbit o = SolarEphemeris.orbitOf(st);
            if (src.launched() && o.bound && o.semiMajor > 0.0) {
                camDist = clampD(o.semiMajor * 3.2, 2.0E4, 3.0E12);
            } else {
                camDist = 2.6E7;
            }
            camDist = Math.max(camDist, minCamDistFor(ROCKET));
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        // 关闭星图：未按 Enter 确认的草稿不发送（只清本地）；已确认的节点继续由飞船执行
        draggingHandle = false;
        draggingCam = false;
        super.onClose();
    }

    // ═══════════════════════════════════════════════════════════════════════
    // 渲染
    // ═══════════════════════════════════════════════════════════════════════

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        this.mouseX = mx;
        this.mouseY = my;
        Minecraft mc = this.minecraft;
        if (mc == null || mc.player == null || !src.available(mc)) {
            onClose();
            return;
        }
        Font font = this.font;
        canEdit = !shareOnly && src.canEdit(mc);
        // 多人共享其他玩家飞行器列表（排除本机）
        remotes = ClientFlightShare.others(shareOnly ? -1 : src.entityId(), mc.player.getUUID());
        SharedFlightsPayload.SharedFlight selectedRemote = findRemote(viewRemoteId);
        if (viewRemoteId >= 0 && selectedRemote == null) {
            viewRemoteId = -1;
            selectedRemote = null;
        }
        viewRemoteName = selectedRemote == null ? "" : selectedRemote.pilotName();
        double t = shareOnly
                ? (selectedRemote != null ? selectedRemote.state().missionTime()
                : (remotes.isEmpty() ? 0.0 : remotes.get(0).state().missionTime()))
                : src.missionT();
        this.frameT = t;
        // 实时动态 = 真实任务时间/位置（不再叠客户端墙钟或假自转：停在发射台不会滚，地图始终与实机落点群系一致）
        this.liveT = t;
        LunarFlight.State st = shareOnly
                ? (selectedRemote != null ? selectedRemote.state() : src.flightStateForMap())
                : src.flightStateForMap();
        // 行星际巡航（距当前中心天体超出 SOI）：星图轨道/根数以日心系显示，避免「远地点∞/负近地点」畸形双曲线
        LunarFlight.State dispSt = SolarEphemeris.cruiseDisplayState(st);
        this.frameCenterId = dispSt != null && dispSt.centerId() != null ? dispSt.centerId() : "earth";
        LunarFlight.Orbit orb = SolarEphemeris.orbitOf(dispSt);
        boolean flying = !shareOnly && src.launched() && (src.speedMps() > 1.0 || src.altM() > 5.0);

        // 节点被服务端执行完/清除：本地同步
        if (!shareOnly && nodeOn && nodeSent && !src.nodeActive() && t > nodeTime + 2.0) {
            nodeOn = false;
            nodeSent = false;
            dvP = dvN = dvR = 0.0;
        }

        double[] target;
        if (focus == ROCKET) {
            if (selectedRemote != null) {
                target = SolarEphemeris.displayPos(selectedRemote.state());
            } else {
                target = SolarEphemeris.displayPos(st);
            }
        } else {
            target = bodyPos(focus, t);
        }
        updateCamera(target);

        double sunPos[] = bodyPos(SUN, t);

        // 1) 背景：深空渐变条带 + 像素星点
        drawSpaceBackground(g, t);

        // 2) 天体屏幕位置预计算（聚焦/近处优先绘制，距离排序在 drawBodies 里做）
        double[][] bPos = new double[NB][3];
        double[][] bScreen = new double[NB][3]; // sx, sy, depth (-1 = 不可见)
        double[] bRpx = new double[NB];
        for (int i = 0; i < NB; i++) {
            bPos[i] = bodyPos(i, t);
            double[] p = new double[3];
            if (project(bPos[i][0], bPos[i][1], bPos[i][2], p)) {
                double rpx = BODY_RADIUS[i] * focal / p[2];
                // 微缩太阳系：远处天体保底 3px 可见（真尺度在屏幕外会小于 1px）
                if (i == SUN) {
                    rpx = Math.max(rpx, 4.0);
                } else {
                    rpx = Math.max(rpx, 2.5);
                }
                bScreen[i][0] = p[0];
                bScreen[i][1] = p[1];
                bScreen[i][2] = p[2];
                bRpx[i] = rpx;
            } else {
                bScreen[i][2] = -1.0;
            }
        }

        // 2.5) 先画天体本体（远→近）：轨道线/节点手柄等矢量元素后画，贴着星球表面的轨道与手柄不会被球体盖住
        drawBodies(g, font, t, bPos, bScreen, bRpx, sunPos, st, false);

        // 3) 行星绕日轨道环 / 月球绕地轨道环
        if (camDist > 1.2E9) {
            // 行星绕日轨道环
            for (int i = 1; i < NB; i++) {
                if (BODY_PARENT[i] >= 0) {
                    continue; // 卫星轨道环单独绕母行星画
                }
                drawCircle3D(g, sunPos[0], sunPos[1], sunPos[2], BODY_ORBIT_R[i], 0.42, BODY_RING[i], 1);
            }
        }
        // 卫星绕母行星轨道环（月球 / 木卫 / 土卫 / 天卫 / 海卫 / 冥卫）
        for (int i = 0; i < NB; i++) {
            int pi = BODY_PARENT[i];
            if (pi < 0 || camDist < Math.max(4.0E6, BODY_RADIUS[pi] * 6.0)) {
                continue;
            }
            double alpha = camDist > 3.0E7 ? 0.42 : 0.68;
            double[] pp = bPos[pi];
            drawCircle3D(g, pp[0], pp[1], pp[2], BODY_ORBIT_R[i], alpha, BODY_RING[i], 1);
        }

        // 4) 采样当前轨迹 / 节点预报轨迹
        trajPick.clear();
        List<OrbitPath.Pt> curPath = (!shareOnly && flying) ? OrbitPath.sampleOrbit(dispSt, 192) : List.of();
        canPlaceNode = !shareOnly && flying;

        // 5) 已飞轨迹已移除：长时间任务保留上千个历史点/多人残留轨迹会让星图每帧重绘卡到爆炸。
        //    星图只显示当前实时轨道 + 机动节点预报，不保留任何飞行残留轨迹。

        // 5.5) 落点群系预判（与星图撞击 X 标记同一末点；地面固连经度扣地球自转）
        impactInfo = false;
        impactBiome = "";
        if (!shareOnly && flying && curPath != null && !curPath.isEmpty()) {
            OrbitPath.Pt last = curPath.get(curPath.size() - 1);
            double lr = Math.sqrt(last.x() * last.x() + last.y() * last.y() + last.z() * last.z());
            if (lr <= LunarFlight.R_EARTH * 1.005) {
                impactLatDeg = Math.toDegrees(Math.asin(clamp(last.y() / Math.max(lr, 1.0), -1.0, 1.0)));
                impactLonDeg = norm180(Math.toDegrees(Math.atan2(last.x(), last.z())
                        - LunarFlight.OMEGA_EARTH * (t + last.tSec())));
                impactBiome = biomeAtFlightPoint(impactLatDeg, impactLonDeg);
                impactInfo = true;
            }
        }

        // 6) 当前轨道（青），带节点拾取缓存
        if (!shareOnly) {
            drawCurrentTrajectory(g, curPath);
            drawImpactLabel(g, font, curPath);
        }
        // 6.5) 多人：正在查看的其他玩家轨道（洋红）
        if (selectedRemote != null) {
            drawRemoteTrajectory(g, font, selectedRemote);
        }

        // 7) 远/近地点标记 + 撞击点
        if (!shareOnly && flying) {
            double[] apo = OrbitPath.apsis(dispSt, orb, true);
            if (apo != null && orb.bound && orb.apoAlt > 0.0) {
                drawMarkerLabel(g, font, apo[0], apo[1], apo[2], "Ap " + fmtDist(orb.apoAlt), KSP_GREEN, 0);
            }
            double[] peri = OrbitPath.apsis(dispSt, orb, false);
            if (peri != null && orb.periAlt > 0.0) {
                drawMarkerLabel(g, font, peri[0], peri[1], peri[2], "Pe " + fmtDist(orb.periAlt), KSP_YELLOW, 0);
            }
        }

        // 8) 节点锚点 + 预报轨迹 + 手柄
        handlesVisible = false;
        anchorVisible = false;
        double[] nodePrePos = null;
        LunarFlight.State postState = null;
        if (nodeOn) {
            LunarFlight.State pre = LunarFlight.arriveAtNode(st, nodeTime);
            if (pre != null) {
                nodePrePos = new double[]{pre.px(), pre.py(), pre.pz()};
                postState = LunarFlight.applyNodeAtArrival(st, nodeTime, dvP, dvN, dvR);
            }
            if (nodePrePos != null) {
                if (postState != null) {
                    LunarFlight.State postDisp = SolarEphemeris.cruiseDisplayState(postState);
                    List<OrbitPath.Pt> postPath = OrbitPath.sampleOrbit(postDisp, 192);
                    drawPolyline3D(g, ptsToArrays(postPath), ORBIT_POST_COL, 2, false);
                    LunarFlight.Orbit po = SolarEphemeris.orbitOf(postDisp);
                    if (po.bound && po.apoAlt > 0.0) {
                        double[] apo2 = OrbitPath.apsis(postDisp, po, true);
                        if (apo2 != null) {
                            drawMarkerLabel(g, font, apo2[0], apo2[1], apo2[2], "Ap' " + fmtDist(po.apoAlt), ORBIT_POST_COL, 1);
                        }
                        double[] peri2 = OrbitPath.apsis(postDisp, po, false);
                        if (peri2 != null && po.periAlt > 0.0) {
                            drawMarkerLabel(g, font, peri2[0], peri2[1], peri2[2], "Pe' " + fmtDist(po.periAlt), ORBIT_POST_COL, 1);
                        }
                    }
                }
                drawNodeGizmo(g, font, pre, nodePrePos, postState, t);
            }
        }

        // 9) 天体名牌（后画，压在轨道线/节点之上）
        drawBodies(g, font, t, bPos, bScreen, bRpx, sunPos, st, true);

        // 10) 玩家标记（本机火箭；shareOnly 模式无本机飞行器不画）
        if (!shareOnly) {
            drawRocketMarker(g, font, dispSt);
        }
        // 10.5) 其他玩家飞行器标记（位置常显，点击或 V 查看其轨道）
        drawRemoteMarkers(g, font, remotes, selectedRemote);

        // 11) UI
        drawTopBar(g, font, t, orb, flying);
        if (shareOnly) {
            drawSharedInfoPanel(g, font, remotes, selectedRemote);
        } else {
            drawInfoPanel(g, font, t, dispSt, orb, flying);
        }
        drawBottomHint(g, font, flying);
    }

    private SharedFlightsPayload.SharedFlight findRemote(int rocketId) {
        if (rocketId < 0) {
            return null;
        }
        for (SharedFlightsPayload.SharedFlight f : remotes) {
            if (f != null && f.rocketId() == rocketId) {
                return f;
            }
        }
        return null;
    }

    /** 其他玩家位置标记（菱形 + 名字/型号标签；选中为洋红高亮）。 */
    private void drawRemoteMarkers(GuiGraphics g, Font font, List<SharedFlightsPayload.SharedFlight> list,
                                   SharedFlightsPayload.SharedFlight selected) {
        remotePicks.clear();
        for (SharedFlightsPayload.SharedFlight f : list) {
            if (f == null || f.state() == null) {
                continue;
            }
            LunarFlight.State s = f.state();
            double[] p = new double[3];
            double[] gp = SolarEphemeris.displayPos(s);
            if (!project(gp[0], gp[1], gp[2], p) || p[2] <= 0.0) {
                continue;
            }
            int sx = (int) Math.round(p[0]);
            int sy = (int) Math.round(p[1]);
            if (sx < -40 || sx > viewW + 40 || sy < -40 || sy > viewH + 40) {
                continue;
            }
            boolean sel = selected != null && selected.rocketId() == f.rocketId();
            int col = sel ? REMOTE_SEL_COL : REMOTE_COL;
            int edge = 0xFF141A16;
            // 菱形标（像素风）
            g.fill(sx - 1, sy - 7, sx + 1, sy - 5, edge);
            g.fill(sx - 3, sy - 5, sx + 3, sy - 3, edge);
            g.fill(sx - 5, sy - 3, sx + 5, sy + 3, edge);
            g.fill(sx - 3, sy + 3, sx + 3, sy + 5, edge);
            g.fill(sx - 1, sy + 5, sx + 1, sy + 7, edge);
            g.fill(sx - 1, sy - 5, sx + 1, sy - 3, col);
            g.fill(sx - 3, sy - 3, sx + 3, sy + 3, col);
            g.fill(sx - 1, sy + 3, sx + 1, sy + 5, col);
            g.fill(sx - 1, sy - 1, sx + 1, sy + 1, 0xFFFFFFFF);
            String label = f.pilotName() + " · " + ("proton".equalsIgnoreCase(f.kind()) ? "质子号" : "登月火箭")
                    + (f.docked() ? " · 已对接" : "") + (sel ? "  [V 已选]" : "");
            int lw = font.width(label) + 6;
            int lx = sx + 10;
            int ly = sy - 6;
            if (lx + lw > viewW - 4) {
                lx = sx - 10 - lw;
            }
            if (lx < 4) {
                lx = 4;
            }
            g.fill(lx - 2, ly - 2, lx + lw - 2, ly + 10, 0x990C1016);
            g.drawString(font, label, lx, ly, col, false);
            remotePicks.add(new double[]{sx, sy, f.rocketId()});
        }
    }

    private void drawRemoteTrajectory(GuiGraphics g, Font font, SharedFlightsPayload.SharedFlight f) {
        if (f == null || f.state() == null) {
            return;
        }
        LunarFlight.State s = f.state();
        List<OrbitPath.Pt> path = OrbitPath.sampleOrbit(s, 192);
        drawPolyline3D(g, ptsToArrays(path), REMOTE_TRAJ_COL, 2, true);
        LunarFlight.Orbit o = SolarEphemeris.orbitOf(s);
        if (o.bound && o.apoAlt > 0.0) {
            double[] apo = OrbitPath.apsis(s, o, true);
            if (apo != null) {
                drawMarkerLabel(g, font, apo[0], apo[1], apo[2],
                        f.pilotName() + " Ap " + fmtDist(o.apoAlt), REMOTE_SEL_COL, 1);
            }
            if (o.periAlt > 0.0) {
                double[] peri = OrbitPath.apsis(s, o, false);
                if (peri != null) {
                    drawMarkerLabel(g, font, peri[0], peri[1], peri[2],
                            f.pilotName() + " Pe " + fmtDist(o.periAlt), REMOTE_SEL_COL, 1);
                }
            }
        }
    }

    /** 多人观测面板（步行打开星图时）：列出其他玩家飞行器简况 + 当前查看对象轨道信息。 */
    private void drawSharedInfoPanel(GuiGraphics g, Font font, List<SharedFlightsPayload.SharedFlight> list,
                                     SharedFlightsPayload.SharedFlight selected) {
        int x = 10, y = 34, w = 220;
        int rows = Math.min(8, list.size());
        int h = 38 + rows * 11 + (selected != null ? 54 : 16);
        g.fill(x, y, x + w, y + h, PANEL_BG);
        outline(g, x, y, w, h, PANEL_EDGE);
        int lx = x + 7;
        int ly = y + 6;
        g.drawString(font, "—— 多人飞行观测 ——", lx, ly, KSP_CYAN, false);
        ly += 13;
        if (list.isEmpty()) {
            g.drawString(font, "当前没有其他玩家在飞行", lx, ly, DIM, false);
            ly += 12;
        } else {
            for (int i = 0; i < rows; i++) {
                SharedFlightsPayload.SharedFlight f = list.get(i);
                LunarFlight.State s = f.state();
                double r = Math.sqrt(s.px() * s.px() + s.py() * s.py() + s.pz() * s.pz())
                        - SolarEphemeris.bodyFromId(s.centerId()).radius();
                boolean sel = selected != null && selected.rocketId() == f.rocketId();
                String line = (sel ? "▶ " : "  ") + f.pilotName() + " · "
                        + ("proton".equalsIgnoreCase(f.kind()) ? "质子号" : "登月火箭")
                        + "  ALT " + fmtDist(r - LunarFlight.R_EARTH)
                        + (f.docked() ? "  [已对接]" : "")
                        + (f.inVoid() ? "  [虚空]" : "");
                g.drawString(font, fitText(font, line, w - 14), lx, ly, sel ? REMOTE_SEL_COL : TEXT, false);
                ly += 11;
            }
            if (list.size() > rows) {
                g.drawString(font, "…… 另 " + (list.size() - rows) + " 架", lx, ly, DIM, false);
                ly += 11;
            }
        }
        ly += 2;
        g.fill(x + 5, ly - 2, x + w - 5, ly - 1, 0x553C4A58);
        ly += 2;
        if (selected != null) {
            LunarFlight.State s = selected.state();
            LunarFlight.Orbit o = SolarEphemeris.orbitOf(s);
            g.drawString(font, fitText(font, "查看: " + selected.pilotName() + "（洋红轨道）", w - 14), lx, ly, REMOTE_SEL_COL, false);
            ly += 11;
            if (o.bound) {
                g.drawString(font, "Ap " + fmtDist(o.apoAlt) + "  Pe " + fmtDist(o.periAlt), lx, ly, TEXT, false);
                ly += 11;
                g.drawString(font, String.format("ECC %.4f  INC %.1f°", o.ecc, o.inclinationDeg), lx, ly, DIM, false);
                ly += 11;
            }
            g.drawString(font, "V 切换他人 · 点击标记选择 · ESC 关闭", lx, ly, DIM, false);
        } else {
            g.drawString(font, "按 V 或点击标记查看他人轨道", lx, ly, KSP_AMBER, false);
            ly += 11;
            g.drawString(font, "拖动旋转 · 滚轮缩放 · ESC 关闭", lx, ly, DIM, false);
        }
    }

    private static String fitText(Font font, String s, int maxW) {
        if (font.width(s) <= maxW) {
            return s;
        }
        String cut = s;
        while (cut.length() > 1 && font.width(cut + "…") > maxW) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return cut + "…";
    }

    /** V 键/点击标记：选择或切换正在查看的其他玩家飞行器（循环后回到本机视角）。 */
    private void cycleRemoteView() {
        if (remotes.isEmpty()) {
            viewRemoteId = -1;
            viewRemoteName = "";
            return;
        }
        int idx = -1;
        for (int i = 0; i < remotes.size(); i++) {
            if (remotes.get(i) != null && remotes.get(i).rocketId() == viewRemoteId) {
                idx = i;
                break;
            }
        }
        if (idx >= 0 && idx + 1 >= remotes.size()) {
            // 轮完一圈：取消查看，回到本机/地球视角
            viewRemoteId = -1;
            viewRemoteName = "";
            focusOn(shareOnly ? EARTH : ROCKET);
            return;
        }
        SharedFlightsPayload.SharedFlight f = remotes.get(idx + 1);
        if (f == null || f.state() == null) {
            return;
        }
        selectRemote(f.rocketId());
    }

    private void selectRemote(int rocketId) {
        viewRemoteId = rocketId;
        focus = ROCKET;
        SharedFlightsPayload.SharedFlight f = findRemote(rocketId);
        if (f != null && f.state() != null) {
            viewRemoteName = f.pilotName();
            LunarFlight.State s = f.state();
            LunarFlight.Orbit o = SolarEphemeris.orbitOf(s);
            if (o.bound && o.semiMajor > 0.0) {
                camDist = clampD(o.semiMajor * 3.2, 2.0E4, 3.0E12);
            } else {
                camDist = 2.6E7;
            }
            camDist = Math.max(camDist, minCamDistFor(ROCKET));
        }
    }

    /** 星图自己画全屏宇宙背景，屏蔽菜单模糊/全景背景。 */
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // no-op
    }

    // ── 背景 ──

    private void drawSpaceBackground(GuiGraphics g, double t) {
        int bands = 18;
        int top = 0x06, topG = 0x08, topB = 0x14;
        int bot = 0x0E, botG = 0x16, botB = 0x2C;
        for (int i = 0; i < bands; i++) {
            double k = i / (double) (bands - 1);
            int r = (int) (0x05 + (bot - 0x05) * k);
            int gg = (int) (0x07 + (botG - 0x07) * k);
            int b = (int) (0x12 + (botB - 0x12) * k);
            int col = 0xFF000000 | (r << 16) | (gg << 8) | b;
            int y0 = viewH * i / bands;
            int y1 = viewH * (i + 1) / bands;
            g.fill(0, y0, viewW, y1, col);
        }
        // 像素星点（确定性伪随机，随视角轻微平移；2px 方块，与像素风统一）
        int n = 150;
        double shiftX = -yawDeg * 1.7;
        double shiftY = pitchDeg * 1.1;
        long seed = 0x5DEECE66DL;
        for (int i = 0; i < n; i++) {
            seed = (seed * 0x5DEECE66DL + 0xBL) & ((1L << 48) - 1);
            double rx = (seed >>> 16) / (double) (1 << 32);
            seed = (seed * 0x5DEECE66DL + 0xBL) & ((1L << 48) - 1);
            double ry = (seed >>> 16) / (double) (1 << 32);
            seed = (seed * 0x5DEECE66DL + 0xBL) & ((1L << 48) - 1);
            double rb = (seed >>> 16) / (double) (1 << 32);
            int sx = (int) Math.floor(mod(rx * viewW + shiftX, viewW));
            int sy = (int) Math.floor(mod(ry * viewH + shiftY, viewH));
            int size = rb > 0.92 ? 3 : (rb > 0.62 ? 2 : 1) * 2;
            int bright = (int) (140 + rb * 115);
            int col = 0xFF000000 | (bright << 16) | ((int) (bright * 0.95) << 8) | Math.min(255, bright + 20);
            int tw = rb > 0.8 ? (int) (bright * (0.75 + 0.25 * Math.sin(t * 1.7 + i))) : bright;
            col = 0xFF000000 | (tw << 16) | ((int) (tw * 0.95) << 8) | Math.min(255, tw + 20);
            g.fill(sx, sy, Math.min(viewW, sx + size), Math.min(viewH, sy + size), col);
        }
    }

    // ── 天体 ──

    private void drawBodies(GuiGraphics g, Font font, double t, double[][] bPos, double[][] bScreen, double[] bRpx, double[] sunPos, LunarFlight.State st, boolean labelsOnly) {
        Integer[] order = new Integer[NB];
        for (int i = 0; i < NB; i++) {
            order[i] = i;
        }
        java.util.Arrays.sort(order, (a, b) -> Double.compare(bScreen[b][2], bScreen[a][2]));
        for (int idx : order) {
            if (bScreen[idx][2] < 0.0) {
                continue;
            }
            int sx = (int) Math.round(bScreen[idx][0]);
            int sy = (int) Math.round(bScreen[idx][1]);
            double rpx = bRpx[idx];
            // 屏外剔除
            if (sx + rpx < -20 || sx - rpx > viewW + 20 || sy + rpx < -20 || sy - rpx > viewH + 20) {
                continue;
            }
            if (!labelsOnly) {
                // 光照方向（天体 → 太阳）转到相机基
                double lx, ly, lz;
                if (idx == SUN) {
                    lx = 0.0;
                    ly = 0.0;
                    lz = 1.0;
                } else {
                    double dx = sunPos[0] - bPos[idx][0];
                    double dy = sunPos[1] - bPos[idx][1];
                    double dz = sunPos[2] - bPos[idx][2];
                    double dl = Math.max(1.0E-9, Math.sqrt(dx * dx + dy * dy + dz * dz));
                    dx /= dl;
                    dy /= dl;
                    dz /= dl;
                    lx = dx * camR[0] + dy * camR[1] + dz * camR[2];
                    ly = dx * camU[0] + dy * camU[1] + dz * camU[2];
                    lz = -(dx * camF[0] + dy * camF[1] + dz * camF[2]); // 朝相机为正
                }
                drawBodySphere(g, sx, sy, rpx, idx, lx, ly, lz);
                continue;
            }

            // 标签
            String name = BODY_NAMES[idx];
            if (idx == EARTH) {
                double[] dsp = SolarEphemeris.displayPos(st);
                double altSt = Math.sqrt(dsp[0] * dsp[0] + dsp[1] * dsp[1] + dsp[2] * dsp[2]) - LunarFlight.R_EARTH;
                name = name + "  ALT " + fmtDist(altSt);
            } else if (idx == MOON) {
                name = name + "  距地 " + fmtDist(Math.sqrt(sq(bPos[MOON][0]) + sq(bPos[MOON][1]) + sq(bPos[MOON][2])));
            }
            int edge = (int) Math.min(rpx, viewW * 0.32);
            int tx = sx + edge + 5;
            int ty = sy - 4;
            if (tx + font.width(name) > viewW - 4) {
                tx = sx - edge - 5 - font.width(name);
            }
            if (tx < 4) {
                tx = 4;
            }
            int col = (idx == EARTH || idx == MOON) ? TEXT : DIM;
            g.drawString(font, name, tx, ty, col, true);
            if (idx == EARTH || idx == MOON) {
                g.drawString(font, focus == idx ? "● 聚焦" : "", tx, ty + 10, KSP_CYAN, true);
            }
        }
    }

    /** 像素三渲二球体：外圈描边 + 3 档硬边明暗（2px 像素块）+ 大气辉光。 */
    private void drawBodySphere(GuiGraphics g, int cx, int cy, double rpxd, int idx, double lx, double ly, double lz) {
        // 视口外整体剔除（贴脸放大时半径可达数千像素，必须裁行/裁列，否则整屏外循环卡死渲染线程）
        if (Math.abs(cx - viewW * 0.5) > viewW * 0.5 + rpxd + 16
                || Math.abs(cy - viewH * 0.5) > viewH * 0.5 + rpxd + 16) {
            return;
        }
        int R = (int) Math.round(rpxd);
        if (R < 1) {
            R = 1;
        }
        if (R > 60000) {
            R = 60000; // 硬上限（动态缩放下实际到不了这里）
        }
        // 大气辉光（像素环）
        if (idx == EARTH || idx == VENUS) {
            fillDisc(g, cx, cy, R + 5, 0x3848A8FF, 2);
            fillDisc(g, cx, cy, R + 3, 0x6648B8FF, 2);
        }
        if (idx == SUN) {
            fillDisc(g, cx, cy, R + 12, 0x22FFD860, 4);
            fillDisc(g, cx, cy, R + 6, 0x44FFE070, 2);
        }
        // 深色描边（比本体大 2px）
        fillDisc(g, cx, cy, R + 2, BODY_OUTLINE[idx], 2);
        if (R <= 4) {
            fillDiscGrid(g, cx - (cx & 1), cy - (cy & 1), R, BODY_MID[idx], 2);
            fillDiscGrid(g, cx - (cx & 1) - Math.max(1, R / 3) * 2, cy - (cy & 1) - Math.max(1, R / 3) * 2,
                    Math.max(1, R / 2), BODY_LIT[idx], 2);
            return;
        }
        // 贴脸大球：改用随半径自适应的粗像素块（直径保持约 80~100 块），不再逐 2px 块扫几百万格
        int flatAt = Math.max(260, (int) (Math.min(viewW, viewH) * 0.45));
        if (R > flatAt) {
            drawBodyFlat(g, cx, cy, R, idx, lx, ly, lz);
            return;
        }
        // 2px 像素块硬边分档明暗（受光 / 中间 / 背光）
        final int P = 2;
        int bx = cx - (cx & 1);
        int by = cy - (cy & 1);
        int r = R - 1;
        double r2 = (double) r * r;
        // 只遍历与视口相交的行/列（球心可能远离屏外而半径覆盖半屏）
        int dyStart = -r;
        int skip = (-by - P + 1) - dyStart; // 需 by + dy + P > 0
        if (skip > 0) {
            dyStart += ((skip + P - 1) / P) * P;
        }
        int dyLimit = Math.min(r, viewH - by); // 需 by + dy < viewH
        for (int dy = dyStart; dy < dyLimit; dy += P) {
            double yy = dy + P * 0.5;
            double hw2 = r2 - yy * yy;
            if (hw2 <= 0.0) {
                continue;
            }
            double hw = Math.sqrt(hw2);
            int xL = (int) Math.floor(-hw / P) * P;
            int xR = (int) Math.ceil(hw / P) * P;
            // 裁剪到视口列：bx + dx ∈ [0, viewW)
            int xStart = xL;
            int needL = -bx - xStart;
            if (needL > 0) {
                xStart += ((needL + P - 1) / P) * P;
            }
            int xEnd = xR;
            int overR = bx + xEnd - viewW;
            if (overR > 0) {
                xEnd -= ((overR + P - 1) / P) * P;
            }
            if (xStart >= xEnd) {
                continue;
            }
            int runStart = xStart;
            int runCol = 0; // 0 = 透明（球外）
            for (int dx = xStart; dx < xEnd; dx += P) {
                double xx = dx + P * 0.5;
                double d2 = (xx * xx + yy * yy) / r2;
                int col;
                if (d2 >= 1.0) {
                    col = 0;
                } else {
                    double nx = xx / r;
                    double ny = -yy / r;
                    double nz = Math.sqrt(Math.max(0.0, 1.0 - nx * nx - ny * ny));
                    double lam = nx * lx + ny * ly + nz * lz;
                    int band = lam > 0.42 ? 0 : (lam > -0.08 ? 1 : 2);
                    col = surfaceColor(idx, band, nx, ny, nz);
                }
                if (col != runCol) {
                    if (runCol != 0) {
                        g.fill(bx + runStart, by + dy, bx + dx, by + dy + P, runCol);
                    }
                    runCol = col;
                    runStart = dx;
                }
            }
            if (runCol != 0) {
                g.fill(bx + runStart, by + dy, bx + xEnd, by + dy + P, runCol);
            }
        }
    }

    /**
     * 贴脸放大时的星球（屏幕半径超过阈值）：粗像素块（块大小随半径自适应，保持直径约 80~100 块）
     * 逐块采样球面法线明暗与地貌，只遍历视口内的块，开销恒定（数千块/帧），杜绝百万级逐像素绘制卡死。
     */
    private void drawBodyFlat(GuiGraphics g, int cx, int cy, int R, int idx, double lx, double ly, double lz) {
        int B = Math.max(4, Math.min(48, (R / 48) / 2 * 2));
        double r2 = (double) R * R;
        for (int y0 = 0; y0 < viewH; y0 += B) {
            double yy = y0 + B * 0.5 - cy;
            int y1 = Math.min(viewH, y0 + B);
            for (int x0 = 0; x0 < viewW; x0 += B) {
                double xx = x0 + B * 0.5 - cx;
                double d2 = (xx * xx + yy * yy) / r2;
                if (d2 >= 1.0) {
                    continue;
                }
                double nx = xx / R;
                double ny = -yy / R;
                double nz = Math.sqrt(Math.max(0.0, 1.0 - nx * nx - ny * ny));
                double lam = nx * lx + ny * ly + nz * lz;
                int band = lam > 0.42 ? 0 : (lam > -0.08 ? 1 : 2);
                int col = surfaceColor(idx, band, nx, ny, nz);
                g.fill(x0, y0, Math.min(viewW, x0 + B), y1, col);
            }
        }
    }

    private static int bandColor(int idx, int band) {
        return switch (band) {
            case 0 -> BODY_LIT[idx];
            case 1 -> BODY_MID[idx];
            default -> BODY_DARK[idx];
        };
    }

    /**
     * 像素三渲二表面：3 档硬边明暗 × 种子+坐标程序化群系 / 地貌。
     * 地球：真实种子地形贴图覆盖区（EarthClient）优先，其余走 {@link PlanetBiomes} 的程序化种子群系；
     * 水星/金星/月球/火星/谷神星：与虚空场景着色器同一套 3D 值噪声 + 环形山 / 云带 / 峡谷极冠；
     * 太阳：原有日面米粒三档。所有行星表面随任务时间自转，与虚空实时画面为同一颗星球。
     */
    private int surfaceColor(int idx, int band, double nx, double ny, double nz) {
        // 相机基法线（右/上/朝相机）→ 星图世界方向
        double wx = nx * camR[0] + ny * camU[0] - nz * camF[0];
        double wy = nx * camR[1] + ny * camU[1] - nz * camF[1];
        double wz = nx * camR[2] + ny * camU[2] - nz * camF[2];
        if (idx == EARTH) {
            if (EarthClient.isFlatWorldLike()) {
                // 平坦世界（超平坦/平台）：整颗地球是同一块平原，没有海洋/陆地；超过真实贴图覆盖区也不回退到程序化海陆
                return EarthClient.flatLandColor(band);
            }
            // 不再使用烘焙好的本地固定贴图：统一由服务端真实种子数据层每帧现算
            // （真实群系索引→真实群系基色→真实高度明暗→实时云层→三档明暗），与虚空着色器同一套。
            int real = PlanetMapClient.color(idx, wx, wy, wz, liveT, band);
            if (real != 0) {
                return real;
            }
            return PlanetBiomes.color(PlanetBiomes.EARTH, wx, wy, wz, liveT, band);
        }
        if (idx == SUN) {
            if (Math.sin(nx * 10.0 + ny * 8.0) * Math.sin(nz * 9.0 + ny * 3.0) > 0.5) {
                return 0xFFFFF6A8;
            }
            return bandColor(idx, band);
        }
        // 月球及全部其它星球：优先用该维度真实种子/真实群系采样贴图（服务端生成，随任务时间自转滚动）
        int realBody = PlanetMapClient.color(idx, wx, wy, wz, liveT, band);
        if (realBody != 0) {
            return realBody;
        }
        if (idx >= 7) {
            // 外太阳系天体：程序化条带/冰面/云带（按各自色板 + 纬度条带噪声，不依赖 PlanetBiomes 的 0..6 索引表）
            double lat = wy * 0.85 + ny * 0.15;
            double bandN = Math.sin(lat * 21.0 + idx * 1.7 + Math.sin(wx * 5.0 + nz * 4.0 + idx) * 0.7);
            int base = bandColor(idx, band);
            double f = 0.80 + 0.20 * (0.5 + 0.5 * bandN);
            if ((idx == 4 || idx == 15) && Math.abs(lat) > 0.55) {
                f *= 0.86; // 海王星/卫星极区略暗
            }
            int r = (int) Math.min(255, ((base >> 16) & 255) * f);
            int g = (int) Math.min(255, ((base >> 8) & 255) * f);
            int b = (int) Math.min(255, (base & 255) * f);
            return 0xFF000000 | (r << 16) | (g << 8) | b;
        }
        return PlanetBiomes.color(idx, wx, wy, wz, liveT, band);
    }

    /**
     * 星图地球表面：把星图世界方向换算成地面经纬（物理自转轴 +Y，地面经度 = 惯性经度 − Ω·t，
     * 与 {link LunarFlight#latDeg()}/{link LunarFlight#lonDeg()} 同口径），再换成相对发射台的
     * 东/北米数 → 命中 EarthClient 真实种子地形贴图（±700 格）时取贴图色并按 3 档明暗着色。
     * @return 0 = 不在真实贴图覆盖区（调用方回退到程序化种子群系）
     */
    private int earthMapColor(double wx, double wy, double wz, int band) {
        double lat = Math.asin(clamp(wy, -1.0, 1.0));
        double lonGround = Math.atan2(wx, wz) - LunarFlight.OMEGA_EARTH * frameT;
        lonGround = ((lonGround + Math.PI) % (2.0 * Math.PI) + 2.0 * Math.PI) % (2.0 * Math.PI) - Math.PI;
        double eastM = LunarFlight.R_EARTH * Math.cos(lat) * lonGround;
        double northM = LunarFlight.R_EARTH * lat;
        double rad = EarthClient.mapRadiusBlocks();
        if (Math.abs(eastM) > rad || Math.abs(northM) > rad) {
            return 0;
        }
        if (!EarthClient.sampleWorld(EarthClient.centerX() + eastM, EarthClient.centerZ() - northM, earthSample)) {
            return 0;
        }
        double r = earthSample[0] / 255.0, g = earthSample[1] / 255.0, b = earthSample[2] / 255.0;
        double tr, tg, tb;
        if (band == 0) {
            tr = r; tg = g; tb = b;
        } else if (band == 1) {
            tr = r * 0.56 + 0.020; tg = g * 0.56 + 0.040; tb = b * 0.56 + 0.090;
        } else {
            tr = r * 0.12 + 0.008; tg = g * 0.12 + 0.016; tb = b * 0.12 + 0.040;
        }
        return 0xFF000000 | (c255(tr) << 16) | (c255(tg) << 8) | c255(tb);
    }

    /**
     * 当前中心天体的星下点/落点群系名：优先真实该维度 BiomeSource 采样贴图（PlanetMapClient），
     * 地球发射台附近 ±700 格用高精度真实种子局部地图，都未覆盖时才退回旧程序化种子群系。
     */
    private String biomeAtFlightPoint(double latDeg, double lonDeg) {
        String id = frameCenterId == null ? "earth" : frameCenterId;
        boolean earth = "earth".equalsIgnoreCase(id);
        if (earth) {
            if (EarthClient.isFlatWorldLike()) {
                return "平原（平坦世界）";
            }
            double lat = Math.toRadians(latDeg), lon = Math.toRadians(lonDeg);
            double eastM = LunarFlight.R_EARTH * Math.cos(lat) * lon;
            double northM = LunarFlight.R_EARTH * lat;
            double rad = EarthClient.mapRadiusBlocks();
            if (Math.abs(eastM) <= rad && Math.abs(northM) <= rad) {
                int[] smp = new int[4];
                if (EarthClient.sampleWorld(EarthClient.centerX() + eastM, EarthClient.centerZ() - northM, smp)) {
                    int cid = PlanetBiomes.classifyMapBiome(smp[0], smp[1], smp[2], smp[3] >= 128);
                    return PlanetBiomes.nameOf(PlanetBiomes.EARTH, cid);
                }
            }
        }
        String real = PlanetMapClient.biomeAtLatLon(id, latDeg, lonDeg);
        if (real != null && !real.isEmpty()) {
            return real;
        }
        if (earth) {
            return PlanetBiomes.earthBiomeAtLatLon(latDeg, lonDeg);
        }
        // 真实贴图尚未送达时用旧程序化群系名占位
        int bi = PlanetMapClient.bodyIndex(id);
        double lat = Math.toRadians(latDeg), lon = Math.toRadians(lonDeg);
        double x = Math.cos(lat) * Math.sin(lon), y = Math.sin(lat), z = Math.cos(lat) * Math.cos(lon);
        String n = PlanetBiomes.biomeName(bi, x, y, z, liveT);
        return n == null || n.isEmpty() ? "未知" : n;
    }

    /** 亚轨道撞击点旁标注落点群系（星图 X 标记右侧，靠边自动翻转）。 */
    private void drawImpactLabel(GuiGraphics g, Font font, List<OrbitPath.Pt> path) {
        if (!impactInfo || path == null || path.isEmpty()) {
            return;
        }
        OrbitPath.Pt last = path.get(path.size() - 1);
        double[] q = new double[3];
        if (!project(last.x(), last.y(), last.z(), q)) {
            return;
        }
        int sx = (int) Math.round(q[0]);
        int sy = (int) Math.round(q[1]);
        if (sx < -40 || sx > viewW + 40 || sy < -20 || sy > viewH + 20) {
            return;
        }
        String s = "落点·" + impactBiome;
        int w = font.width(s) + 8;
        int tx = sx + 10, ty = sy + 6;
        if (tx + w > viewW - 4) {
            tx = sx - 10 - w;
        }
        if (tx < 4) {
            tx = 4;
        }
        if (ty + 11 > viewH - 20) {
            ty = sy - 16;
        }
        g.fill(tx - 2, ty - 2, tx + w - 2, ty + 10, 0xAA0C1016);
        g.drawString(font, s, tx, ty, KSP_RED, false);
    }

    private static int c255(double v) {
        int n = (int) Math.round(v * 255.0);
        return n < 0 ? 0 : Math.min(255, n);
    }

    private static double norm180(double deg) {
        double r = ((deg + 180.0) % 360.0 + 360.0) % 360.0 - 180.0;
        return r;
    }

    private static double clamp(double v, double a, double b) {
        return v < a ? a : Math.min(v, b);
    }

    private void fillDisc(GuiGraphics g, int cx, int cy, int r, int color, int step) {
        if (r < 1) {
            r = 1;
        }
        // 只遍历与视口相交的行（贴脸放大时 r 可达数千像素，原实现会把整圈屏外行也走一遍）
        int dyStart = -r;
        int need = -cy - step + 1; // 需 cy + dy + step > 0
        if (need > dyStart) {
            dyStart += ((need - dyStart + step - 1) / step) * step;
        }
        int dyLimit = Math.min(r, viewH - cy); // 需 cy + dy < viewH
        for (int dy = dyStart; dy < dyLimit; dy += step) {
            double yy = dy + step * 0.5;
            double hw2 = (double) r * r - yy * yy;
            if (hw2 <= 0.0) {
                continue;
            }
            int hw = (int) Math.sqrt(hw2);
            int x0 = cx - hw;
            int x1 = cx + hw + 1;
            if (x1 <= 0 || x0 >= viewW) {
                continue;
            }
            if (x0 < 0) {
                x0 = 0;
            }
            if (x1 > viewW) {
                x1 = viewW;
            }
            g.fill(x0, cy + dy, x1, cy + dy + step, color);
        }
    }

    private static void fillDiscGrid(GuiGraphics g, int cx, int cy, int r, int color, int step) {
        int bx = cx - (cx & 1);
        int by = cy - (cy & 1);
        for (int dy = -r; dy < r; dy += step) {
            double yy = dy + step * 0.5;
            double hw2 = (double) r * r - yy * yy;
            if (hw2 <= 0.0) {
                continue;
            }
            int hw = (int) Math.sqrt(hw2);
            g.fill(bx - hw, by + dy, bx + hw + 1, by + dy + step, color);
        }
    }

    // ── 轨迹 / 轨道环 ──

    private void drawCurrentTrajectory(GuiGraphics g, List<OrbitPath.Pt> curPath) {
        if (curPath.isEmpty()) {
            return;
        }
        double[] p = new double[3];
        double[] q = new double[3];
        boolean prevVis = false;
        double prevSx = 0, prevSy = 0;
        for (OrbitPath.Pt pt : curPath) {
            boolean vis = project(pt.x(), pt.y(), pt.z(), p);
            double sx = p[0], sy = p[1];
            if (vis && p[2] > 0.0) {
                trajPick.add(new double[]{sx, sy, pt.tSec()});
            }
            if (prevVis && vis) {
                drawScreenLineClipped(g, prevSx, prevSy, sx, sy, ORBIT_COL, 2);
            }
            prevVis = vis;
            prevSx = sx;
            prevSy = sy;
        }
        // 亚轨道撞击点 X 标记：数值采样末点落到地面
        OrbitPath.Pt last = curPath.get(curPath.size() - 1);
        double lr = Math.sqrt(last.x() * last.x() + last.y() * last.y() + last.z() * last.z());
        if (lr <= LunarFlight.R_EARTH * 1.005) {
            if (project(last.x(), last.y(), last.z(), q)) {
                drawCross(g, (int) q[0], (int) q[1], 7, KSP_RED);
            }
        }
    }

    private static List<double[]> ptsToArrays(List<OrbitPath.Pt> pts) {
        List<double[]> out = new ArrayList<>(pts.size());
        for (OrbitPath.Pt p : pts) {
            out.add(new double[]{p.x(), p.y(), p.z(), p.tSec()});
        }
        return out;
    }

    /**
     * 自动驾驶电脑选目标：点其他玩家飞行器 → 对接程序目标（LV/HV 均可）；点星球 → 目的地星球；
     * 点地球表面 → 坐标点对点（经纬度从点击射线与地球求交）。
     */
    private void handleComputerPick(double mx, double my) {
        // 0) 优先拾取其他玩家飞行器标记 → 对接程序目标
        for (double[] rp : remotePicks) {
            if (Math.hypot(mx - rp[0], my - rp[1]) <= 13.0) {
                SharedFlightsPayload.SharedFlight f = findRemote((int) rp[2]);
                if (f == null || f.rocketUuid() == null) {
                    continue;
                }
                PacketDistributor.sendToServer(new me.moltea.newhorizon.network.LunarComputerPayload(
                        src.entityId(), me.moltea.newhorizon.network.LunarComputerPayload.ACT_SET_DOCK,
                        0.0, 0.0, f.rocketUuid().toString()));
                if (Minecraft.getInstance().player != null) {
                    Minecraft.getInstance().player.displayClientMessage(
                            Component.literal("自动驾驶电脑：对接目标 = " + f.pilotName()
                                    + "（同星球附近按 6 执行对接程序；太远无法使用）"), false);
                }
                minecraft.setScreen(null);
                return;
            }
        }
        for (int i = 0; i < NB; i++) {
            double[] t = bodyPos(i, src.missionT());
            double[] p = new double[3];
            if (!project(t[0], t[1], t[2], p)) {
                continue;
            }
            double rpx = Math.max(BODY_RADIUS[i] * focal / p[2], i == SUN ? 4.0 : 2.5);
            if (Math.hypot(mx - p[0], my - p[1]) > Math.max(rpx + 10.0, 14.0)) {
                continue;
            }
            if (i == EARTH && me.moltea.newhorizon.client.ComputerClientAPI.mode() != 2) {
                // 非坐标点对点模式：点地球 = 选择「返航地球」程序（从当前天体起飞/环轨返回地球再入）
                PacketDistributor.sendToServer(new me.moltea.newhorizon.network.LunarComputerPayload(
                        src.entityId(), me.moltea.newhorizon.network.LunarComputerPayload.ACT_SET_PLANET,
                        0.0, 0.0, "earth"));
                if (Minecraft.getInstance().player != null) {
                    Minecraft.getInstance().player.displayClientMessage(
                            Component.literal("自动驾驶电脑：返航地球（按 6 执行；从当前天体起飞/环轨返回并再入）"), false);
                }
                minecraft.setScreen(null);
                return;
            }
            if (i == EARTH) {
                // 坐标点对点模式：射线与地球球面求交 → 地面坐标目标
                double ax = (mx - viewW * 0.5) / focal;
                double ay = -(my - viewH * 0.5) / focal;
                double dx = camF[0] + ax * camR[0] + ay * camU[0];
                double dy = camF[1] + ax * camR[1] + ay * camU[1];
                double dz = camF[2] + ax * camR[2] + ay * camU[2];
                double dl = Math.sqrt(dx * dx + dy * dy + dz * dz);
                dx /= dl; dy /= dl; dz /= dl;
                double ox = camPos[0] - t[0], oy = camPos[1] - t[1], oz = camPos[2] - t[2];
                double b = 2.0 * (ox * dx + oy * dy + oz * dz);
                double c = ox * ox + oy * oy + oz * oz - BODY_RADIUS[EARTH] * BODY_RADIUS[EARTH];
                double disc = b * b - 4.0 * c;
                if (disc < 0.0) {
                    return;
                }
                double tt = (-b - Math.sqrt(disc)) * 0.5;
                if (tt <= 0.0) {
                    tt = (-b + Math.sqrt(disc)) * 0.5;
                }
                double sx = camPos[0] + dx * tt - t[0];
                double sy = camPos[1] + dy * tt - t[1];
                double sz = camPos[2] + dz * tt - t[2];
                double sr = Math.max(1.0, Math.sqrt(sx * sx + sy * sy + sz * sz));
                double lat = Math.toDegrees(Math.asin(clamp(sy / sr, -1.0, 1.0)));
                double lon = norm180(Math.toDegrees(Math.atan2(sx, sz) - LunarFlight.OMEGA_EARTH * src.missionT()));
                PacketDistributor.sendToServer(new me.moltea.newhorizon.network.LunarComputerPayload(
                        src.entityId(), me.moltea.newhorizon.network.LunarComputerPayload.ACT_SET_COORD,
                        lat, lon, ""));
                if (Minecraft.getInstance().player != null) {
                    Minecraft.getInstance().player.displayClientMessage(
                            Component.literal(String.format("自动驾驶电脑：坐标目标已装订 (%.2f°, %.2f°)", lat, lon)), false);
                }
                minecraft.setScreen(null);
                return;
            }
            String planet = (i == SUN) ? null : SolarEphemeris.BODIES[i].id();
            if (planet != null) {
                PacketDistributor.sendToServer(new me.moltea.newhorizon.network.LunarComputerPayload(
                        src.entityId(), me.moltea.newhorizon.network.LunarComputerPayload.ACT_SET_PLANET,
                        0.0, 0.0, planet));
                if (Minecraft.getInstance().player != null) {
                    Minecraft.getInstance().player.displayClientMessage(
                            Component.literal("自动驾驶电脑：目的地星球 = " + BODY_NAMES[i]), false);
                }
                minecraft.setScreen(null);
            } else if (Minecraft.getInstance().player != null) {
                Minecraft.getInstance().player.displayClientMessage(
                        Component.literal("太阳不能作为目的地；请选择行星或卫星"), false);
            }
            return;
        }
    }

    private void drawPolyline3D(GuiGraphics g, List<double[]> pts, int color, int thick, boolean byScreen) {
        if (pts == null || pts.size() < 2) {
            return;
        }
        double[] p = new double[3];
        double[] q = new double[3];
        boolean prevVis = false;
        double prevSx = 0, prevSy = 0;
        int stride = pts.size() > 1200 ? 4 : (pts.size() > 600 ? 2 : 1);
        for (int i = 0; i < pts.size(); i += stride) {
            double[] pt = pts.get(i);
            boolean vis = project(pt[0], pt[1], pt[2], p);
            if (prevVis && vis) {
                drawScreenLineClipped(g, prevSx, prevSy, p[0], p[1], color, thick);
            }
            prevVis = vis;
            prevSx = p[0];
            prevSy = p[1];
        }
        if (stride > 1) {
            double[] pt = pts.get(pts.size() - 1);
            if (project(pt[0], pt[1], pt[2], q)) {
                if (prevVis) {
                    drawScreenLineClipped(g, prevSx, prevSy, q[0], q[1], color, thick);
                }
            }
        }
    }

    /** 绕中心点（cx,cy,cz）在 XZ 平面画圆（行星/卫星公转轨道），alpha 0..1。 */
    private void drawCircle3D(GuiGraphics g, double cx, double cy, double cz, double radius, double alpha, int rgbColor, int thick) {
        int n = 128;
        int a = (int) Math.round(Math.max(0.0, Math.min(1.0, alpha)) * 255.0);
        int col = (a << 24) | (rgbColor & 0xFFFFFF);
        double[] p = new double[3];
        double[] q = new double[3];
        double px = 0, py = 0;
        boolean prev = false;
        for (int i = 0; i <= n; i++) {
            double th = 2.0 * Math.PI * i / n;
            boolean vis = project(cx + radius * Math.sin(th), cy, cz + radius * Math.cos(th), p);
            if (prev && vis) {
                drawScreenLineClipped(g, px, py, p[0], p[1], col, thick);
            }
            prev = vis;
            px = p[0];
            py = p[1];
        }
    }

    private void drawMarkerLabel(GuiGraphics g, Font font, double x, double y, double z, String text, int color, int style) {
        double[] p = new double[3];
        if (!project(x, y, z, p)) {
            return;
        }
        int sx = (int) Math.round(p[0]);
        int sy = (int) Math.round(p[1]);
        if (sx < -150 || sx > viewW + 150 || sy < -30 || sy > viewH + 30) {
            return;
        }
        if (style == 1) {
            // 预报轨迹远/近点：小圆点
            g.fill(sx - 2, sy - 2, sx + 2, sy + 2, color);
            g.fill(sx - 1, sy - 1, sx + 1, sy + 1, 0xFF000000);
        } else {
            // 当前轨迹远/近点：像素菱形
            g.fill(sx, sy - 3, sx + 1, sy - 2, color);
            g.fill(sx - 1, sy - 2, sx + 2, sy - 1, color);
            g.fill(sx - 2, sy - 1, sx + 3, sy + 1, color);
            g.fill(sx - 1, sy + 1, sx + 2, sy + 2, color);
            g.fill(sx, sy + 2, sx + 1, sy + 3, color);
        }
        g.drawString(font, text, sx + 6, sy - 4, color, true);
    }

    // ── 机动节点手柄 ──

    private void drawNodeGizmo(GuiGraphics g, Font font, LunarFlight.State pre, double[] pos, LunarFlight.State post, double t) {
        double[] p = new double[3];
        if (!project(pos[0], pos[1], pos[2], p)) {
            return;
        }
        anchorVisible = true;
        anchorSx = p[0];
        anchorSy = p[1];
        anchorPos = pos;

        // 局部轨道系：顺行 / 法向 / 径向
        double[] fr = LunarFlight.nodeFrame(pre.px(), pre.py(), pre.pz(), pre.vx(), pre.vy(), pre.vz());
        double hlen = Math.max(camDist * 0.16, 1.0);
        double[] dirs = {
                fr[0], fr[1], fr[2],
                -fr[0], -fr[1], -fr[2],
                fr[3], fr[4], fr[5],
                -fr[3], -fr[4], -fr[5],
                fr[6], fr[7], fr[8],
                -fr[6], -fr[7], -fr[8]};
        handlesVisible = true;
        for (int i = 0; i < 6; i++) {
            double ex = pos[0] + dirs[i * 3] * hlen;
            double ey = pos[1] + dirs[i * 3 + 1] * hlen;
            double ez = pos[2] + dirs[i * 3 + 2] * hlen;
            double[] hp = new double[3];
            if (!project(ex, ey, ez, hp)) {
                handleSx[i] = -9999;
                handleSy[i] = -9999;
                continue;
            }
            handleSx[i] = hp[0];
            handleSy[i] = hp[1];
            int hsx = (int) Math.round(hp[0]);
            int hsy = (int) Math.round(hp[1]);
            boolean hot = (int) Math.hypot(mouseX - hp[0], mouseY - hp[1]) <= 11;
            boolean cur = draggingHandle && dragHandleIndex == i;
            int col = HANDLE_COL[i];
            // 连接线（像素虚线感用细线）
            drawScreenLineClipped(g, anchorSx, anchorSy, hp[0], hp[1], (col & 0xFFFFFF) | 0x99000000, 1);
            // 手柄圆（描边 + 填充，2px 像素块）
            int r = hot || cur ? 9 : 7;
            fillDisc(g, hsx, hsy, r + 2, 0xFF0A0C10, 2);
            fillDisc(g, hsx, hsy, r + 1, hot || cur ? 0xFFFFFFFF : col, 2);
            fillDisc(g, hsx, hsy, r - 2, col, 2);
            g.drawString(font, HANDLE_NAME[i], hsx - font.width(HANDLE_NAME[i]) / 2, hsy - 4 + (hot || cur ? 0 : 0), 0xFF0A0C10, false);
        }

        // 节点锚点：白色像素环 + 十字
        int ax = (int) Math.round(anchorSx);
        int ay = (int) Math.round(anchorSy);
        fillDisc(g, ax, ay, 8, 0xFF0A0C10, 2);
        fillDisc(g, ax, ay, 7, NODE_ANCHOR_COL, 2);
        fillDisc(g, ax, ay, 4, 0xFF232A36, 2);
        g.fill(ax - 1, ay - 1, ax + 1, ay + 1, NODE_ANCHOR_COL);

        // 节点文字：到达倒计时 + Δv 合计（放锚点右上方，避免和手柄重叠）
        double remain = Math.sqrt(dvP * dvP + dvN * dvN + dvR * dvR);
        double toNode = nodeTime - t;
        String l1 = String.format((nodeSent ? "节点[已确认] T-%s  Δv %.0f m/s" : "节点[草稿] T-%s  Δv %.0f m/s"),
                fmtTime(Math.max(0.0, toNode)), remain);
        int lx = ax + 14;
        int ly = ay - 22;
        if (lx + font.width(l1) > viewW - 8) {
            lx = ax - 14 - font.width(l1);
        }
        if (ly < 28) {
            ly = ay + 14;
        }
        int bw = font.width(l1) + 8;
        g.fill(lx - 4, ly - 3, lx + bw - 4, ly + 12, 0xAA0C1016);
        outline(g, lx - 4, ly - 3, bw, 15, KSP_AMBER);
        g.drawString(font, l1, lx, ly, KSP_AMBER, false);
    }

    // ── 玩家标记 ──

    private void drawRocketMarker(GuiGraphics g, Font font, LunarFlight.State st) {
        double[] p = new double[3];
        double[] rp0 = SolarEphemeris.displayPos(st);
        if (!project(rp0[0], rp0[1], rp0[2], p)) {
            return;
        }
        int sx = (int) Math.round(p[0]);
        int sy = (int) Math.round(p[1]);
        if (sx < -30 || sx > viewW + 30 || sy < -30 || sy > viewH + 30) {
            return;
        }
        // 像素火箭标（向上三角形，深色描边 + 黄色芯 + 橙色尾）
        g.fill(sx - 1, sy - 9, sx + 1, sy - 7, 0xFF1A1E26);
        g.fill(sx - 3, sy - 7, sx + 3, sy - 5, 0xFF1A1E26);
        g.fill(sx - 5, sy - 5, sx + 5, sy - 1, 0xFF1A1E26);
        g.fill(sx - 3, sy - 1, sx + 3, sy + 3, 0xFF1A1E26);
        g.fill(sx - 2, sy + 3, sx + 2, sy + 6, 0xFF1A1E26);
        g.fill(sx - 1, sy - 7, sx + 1, sy - 5, KSP_YELLOW);
        g.fill(sx - 3, sy - 5, sx + 3, sy - 2, KSP_YELLOW);
        g.fill(sx - 2, sy - 2, sx + 2, sy + 1, KSP_YELLOW);
        g.fill(sx - 1, sy + 1, sx + 1, sy + 5, 0xFFF8A020);
        double rrM = Math.sqrt(st.px() * st.px() + st.py() * st.py() + st.pz() * st.pz());
        String label = "火箭  ALT " + fmtDist(rrM - SolarEphemeris.bodyFromId(st.centerId()).radius());
        int lw = font.width(label) + 6;
        int lx = sx + 10;
        int ly = sy - 6;
        if (lx + lw > viewW - 4) {
            lx = sx - 10 - lw;
        }
        g.fill(lx - 2, ly - 2, lx + lw - 2, ly + 10, 0x990C1016);
        g.drawString(font, label, lx, ly, KSP_YELLOW, false);
    }

    // ── UI 面板 ──

    private void drawTopBar(GuiGraphics g, Font font, double t, LunarFlight.Orbit orb, boolean flying) {
        g.fill(0, 0, viewW, 24, 0xD80C1016);
        g.fill(0, 24, viewW, 25, PANEL_EDGE);
        g.drawString(font, shareOnly ? "星图 · 多人观测" : "星图  STAR MAP", 10, 7, KSP_CYAN, false);
        String foc = "焦点: " + (focus == ROCKET
                ? (viewRemoteId >= 0 && !viewRemoteName.isEmpty() ? "他人 " + viewRemoteName : "火箭")
                : BODY_NAMES[focus]);
        g.drawString(font, foc, viewW / 2 - font.width(foc) / 2, 7, KSP_YELLOW, false);
        if (viewRemoteId >= 0 && !viewRemoteName.isEmpty()) {
            String sub = "正在查看 " + viewRemoteName + " 的轨道（V 切换）";
            g.drawString(font, sub, viewW / 2 - font.width(sub) / 2, 15, REMOTE_SEL_COL, false);
        }
        String scale = "1 px ≈ " + fmtDist(camDist / Math.max(focal, 1.0)) + "   T+ " + fmtTime(t);
        g.drawString(font, scale, viewW - 10 - font.width(scale), 7, DIM, false);
    }

    private void drawInfoPanel(GuiGraphics g, Font font, double t, LunarFlight.State st, LunarFlight.Orbit orb, boolean flying) {
        int x = 10;
        int y = 34;
        int w = 204;
        int h = 240 + (impactInfo ? 12 : 0);
        g.fill(x, y, x + w, y + h, PANEL_BG);
        outline(g, x, y, w, h, PANEL_EDGE);
        int lx = x + 7;
        int ly = y + 6;
        int lh = 12;

        g.drawString(font, "—— 飞行器 ——", lx, ly, KSP_CYAN, false);
        ly += lh;
        double rrI = Math.sqrt(st.px() * st.px() + st.py() * st.py() + st.pz() * st.pz());
        double altI = rrI - SolarEphemeris.bodyFromId(st.centerId()).radius();
        double spdI = Math.sqrt(st.vx() * st.vx() + st.vy() * st.vy() + st.vz() * st.vz());
        double vrI = rrI > 1.0 ? (st.px() * st.vx() + st.py() * st.vy() + st.pz() * st.vz()) / rrI : 0.0;
        boolean helioView = "sun".equals(st.centerId());
        g.drawString(font, "高度  " + fmtDist(altI), lx, ly, TEXT, false);
        g.drawString(font, "垂速  " + String.format("%+.1f m/s", vrI), lx + 104, ly, TEXT, false);
        ly += lh;
        g.drawString(font, "速度  " + String.format("%.0f m/s", spdI), lx, ly, KSP_GREEN, false);
        g.drawString(font, String.format("G %.2f", src.accelG()), lx + 104, ly, DIM, false);
        ly += lh;
        g.drawString(font, "远地点 " + fmtDist(orb.apoAlt), lx, ly, KSP_GREEN, false);
        g.drawString(font, "近地点 " + fmtDist(orb.periAlt), lx + 104, ly, orb.periAlt >= 0 ? KSP_GREEN : KSP_YELLOW, false);
        ly += lh;
        g.drawString(font, String.format("倾角 %.2f°", orb.inclinationDeg), lx, ly, DIM, false);
        g.drawString(font, String.format("偏心率 %.4f", orb.ecc), lx + 104, ly, DIM, false);
        ly += lh;
        g.drawString(font, "周期  " + (orb.bound && orb.periodSec > 0 ? fmtTime(orb.periodSec) : (orb.bound ? "—" : "逃逸/亚轨道")), lx, ly, TEXT, false);
        ly += lh;
        if (helioView) {
            g.drawString(font, "参考系  日心（行星际转移段）", lx, ly, TEXT, false);
            ly += lh;
            g.drawString(font, "轨道  绕日转移中（SOI 外）", lx, ly, KSP_GREEN, false);
        } else {
            g.drawString(font, String.format("星下点 %+.1f° %+.1f°", src.subLatDeg(), src.subLonDeg()), lx, ly, TEXT, false);
            ly += lh;
            g.drawString(font, "群系  " + biomeAtFlightPoint(src.subLatDeg(), src.subLonDeg()), lx, ly, KSP_GREEN, false);
        }
        ly += lh;
        g.drawString(font, String.format("姿态 P %+.0f° HDG %.0f°", src.pitchDeg(), src.headingDeg()), lx, ly, DIM, false);
        ly += lh;
        if (impactInfo) {
            g.drawString(font, "落点群系 " + impactBiome, lx, ly, KSP_RED, false);
            ly += lh;
        }
        ly += 2;
        g.fill(x + 5, ly - 2, x + w - 5, ly - 1, 0x553C4A58);

        // 机动节点
        g.drawString(font, "—— 机动节点 ——", lx, ly + 1, KSP_AMBER, false);
        ly += lh + 1;
        clearBtnVisible = false;
        if (nodeOn) {
            double remain = Math.sqrt(dvP * dvP + dvN * dvN + dvR * dvR);
            g.drawString(font, String.format("到达 T-%s", fmtTime(Math.max(0.0, nodeTime - t))), lx, ly, KSP_AMBER, false);
            g.drawString(font, String.format("Δv 总 %.0f", remain), lx + 104, ly, KSP_AMBER, false);
            ly += lh;
            g.drawString(font, String.format("顺行 P %+.0f m/s", dvP), lx, ly, HANDLE_COL[0], false);
            ly += lh;
            g.drawString(font, String.format("法向 N %+.0f m/s", dvN), lx, ly, HANDLE_COL[2], false);
            ly += lh;
            g.drawString(font, String.format("径向 R %+.0f m/s", dvR), lx, ly, HANDLE_COL[4], false);
            ly += lh;
            if (src.nodeActive() && src.nodeRemaining() > 0.05F && src.nodeRemaining() < remain - 1.0F) {
                g.drawString(font, String.format("点火中 剩余 %.0f m/s", src.nodeRemaining()), lx, ly, KSP_RED, false);
            } else if (!nodeSent) {
                g.drawString(font, "草稿：按 Enter 确认执行", lx, ly, KSP_AMBER, false);
            } else {
                g.drawString(font, "已确认：自动加速前往", lx, ly, KSP_GREEN, false);
            }
            ly += lh;
            g.drawString(font, nodeSent ? "已确认 · 到达前自动减速点火" : "未确认 · 修改后需重按 Enter", lx, ly,
                    nodeSent ? KSP_GREEN : KSP_AMBER, false);
            ly += lh;
            // 清除按钮（仅驾驶员）
            if (canEdit) {
                clearBtnX = lx;
                clearBtnY = ly;
                g.fill(clearBtnX, clearBtnY, clearBtnX + clearBtnW, clearBtnY + clearBtnH, 0xFF2A1616);
                outline(g, clearBtnX, clearBtnY, clearBtnW, clearBtnH, KSP_RED);
                g.drawString(font, "清除节点", clearBtnX + 7, clearBtnY + 3, KSP_RED, false);
                clearBtnVisible = true;
            } else {
                g.drawString(font, "仅驾驶员可操作节点", lx, ly + 2, DIM, false);
            }
        } else {
            String tip = !canEdit ? "乘坐位：仅可查看星图" : (canPlaceNode ? "点击轨道放置节点" : "起飞后可放置节点");
            g.drawString(font, tip, lx, ly, DIM, false);
            ly += lh;
            g.drawString(font, "拖 6 个手柄调 Δv", lx, ly, DIM, false);
            ly += lh;
            g.drawString(font, "Enter 确认 · 右键/Backspace 清除", lx, ly, DIM, false);
            ly += lh;
        }
        ly += 2;
        g.fill(x + 5, ly - 2, x + w - 5, ly - 1, 0x553C4A58);
        ly += 2;
        g.drawString(font, "青 当前轨道   黄 节点后预报", lx, ly, DIM, false);
        ly += lh;
        g.drawString(font, "蓝白 已飞轨迹   +P -P +N -N +R -R", lx, ly, DIM, false);
    }

    private void drawBottomHint(GuiGraphics g, Font font, boolean flying) {
        int h = 18;
        int y = viewH - h;
        g.fill(0, y, viewW, viewH, 0xD80C1016);
        g.fill(0, y, viewW, y + 1, PANEL_EDGE);
        String hint;
        if (shareOnly) {
            hint = viewRemoteId >= 0
                    ? "查看他人轨道: " + viewRemoteName + " · V 下一个 · 点击标记选择 · 拖动旋转 · 滚轮缩放 · ESC 关闭"
                    : "多人观测：按 V 或点击其他玩家标记查看其飞行轨道 · 拖动旋转 · 滚轮缩放 · ESC 关闭";
            if (font.width(hint) > viewW - 12) {
                hint = viewRemoteId >= 0 ? "V 下一个他人 · 点击标记选择 · 拖动旋转 · 滚轮缩放 · ESC 关闭"
                        : "V/点击标记查看他人轨道 · 拖动旋转 · 滚轮缩放 · ESC 关闭";
            }
        } else if (computerPick) {
            hint = me.moltea.newhorizon.client.ComputerClientAPI.mode() == 2
                    ? "电脑选点：点地球表面 = 坐标点对点目标 · 点其他玩家飞行器 = 对接程序 · M/ESC 关闭"
                    : "电脑选目标：点其他玩家飞行器 = 对接 · 点星球 = 目的地 · 点地球 = 返航地球程序 · M/ESC 关闭";
        } else {
            hint = "拖动 旋转  滚轮 缩放  点轨道放节点  拖手柄调Δv  Enter 确认节点  Backspace/右键 清除  F 火箭  Tab 焦点  M/ESC 关闭";
            if (font.width(hint) > viewW - 12) {
                hint = "拖动旋转 · 滚轮缩放 · 点轨道放节点 · 拖手柄Δv · Enter确认 · 右键清节点 · F火箭 · M/ESC关";
            }
        }
        g.drawString(font, hint, 6, y + 4, DIM, false);
    }

    // ═══════════════════════════════════════════════════════════════════════
    // 交互
    // ═══════════════════════════════════════════════════════════════════════

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        if (button == 0) {
            // 0) 多人：点击其他玩家飞行器标记 → 查看其飞行轨道（电脑选目标模式交给 clickAt 选为对接目标）
            if (!computerPick) {
                for (double[] rp : remotePicks) {
                    if (Math.hypot(mx - rp[0], my - rp[1]) <= 10.0) {
                        selectRemote((int) rp[2]);
                        return true;
                    }
                }
            }
            // 1) 清除节点按钮
            if (canEdit && clearBtnVisible && mx >= clearBtnX && mx <= clearBtnX + clearBtnW
                    && my >= clearBtnY && my <= clearBtnY + clearBtnH) {
                clearNode();
                return true;
            }
            // 2) 手柄命中
            if (canEdit && handlesVisible) {
                for (int i = 0; i < 6; i++) {
                    if (handleSx[i] > -9000 && Math.hypot(mx - handleSx[i], my - handleSy[i]) <= 12) {
                        if (nodeSent) {
                            // 2026-12-25：改动已确认节点 → 先撤销旧确认，改完必须重新 Enter 确认
                            sendNode(false);
                            nodeSent = false;
                        }
                        draggingHandle = true;
                        dragHandleIndex = i;
                        pressX = mx;
                        pressY = my;
                        lastX = mx;
                        lastY = my;
                        handleDragStartDelta = handleDelta(i);
                        double dx = handleSx[i] - anchorSx;
                        double dy = handleSy[i] - anchorSy;
                        double dl = Math.max(1.0E-6, Math.hypot(dx, dy));
                        handleDragDirX = dx / dl;
                        handleDragDirY = dy / dl;
                        return true;
                    }
                }
            }
            // 3) 节点锚点附近：开始旋转视角（避免误触）
            draggingCam = true;
            pressX = mx;
            pressY = my;
            lastX = mx;
            lastY = my;
            return true;
        } else if (button == 1) {
            // 右键：点节点锚点/手柄 → 清除节点
            boolean nearAnchor = anchorVisible && Math.hypot(mx - anchorSx, my - anchorSy) <= 18;
            boolean nearHandle = false;
            if (handlesVisible) {
                for (int i = 0; i < 6; i++) {
                    if (handleSx[i] > -9000 && Math.hypot(mx - handleSx[i], my - handleSy[i]) <= 12) {
                        nearHandle = true;
                        break;
                    }
                }
            }
            if (canEdit && nodeOn && (nearAnchor || nearHandle)) {
                clearNode();
                return true;
            }
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dragX, double dragY) {
        if (draggingHandle && button == 0) {
            // 沿手柄屏幕方向投影：向右上拖 = 增大该分量
            double along = (mx - pressX) * handleDragDirX + (my - pressY) * handleDragDirY;
            // 普通 4 m/s/px；按住 Shift 精调 0.5 m/s/px（星图界面里 Shift 不用于离开）
            double mpsPerPx = Screen.hasShiftDown() ? 0.5 : 4.0;
            double v = clampD(handleDragStartDelta + along * mpsPerPx, -8000.0, 8000.0);
            // 若拖动方向与手柄方向相反（用户往屏幕另一侧拉），按反向递减
            setHandleDelta(dragHandleIndex, Math.round(v));
            // 2026-12-25：拖动期间只改本地草稿，按 Enter 确认才发送（避免旧逻辑“一放就执行”）
            lastX = mx;
            lastY = my;
            return true;
        }
        if (draggingCam && button == 0) {
            double dx = mx - lastX;
            double dy = my - lastY;
            yawDeg -= dx * 0.35;
            pitchDeg = clampD(pitchDeg + dy * 0.3, -89.0, 89.0);
            lastX = mx;
            lastY = my;
            return true;
        }
        return super.mouseDragged(mx, my, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (draggingHandle && button == 0) {
            draggingHandle = false;
            dragHandleIndex = -1;
            return true;
        }
        if (draggingCam && button == 0) {
            draggingCam = false;
            double moved = Math.hypot(mx - pressX, my - pressY);
            if (moved < 5.0) {
                clickAt(mx, my);
            }
            return true;
        }
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double scrollX, double scrollY) {
        if (scrollY != 0.0) {
        // 滚轮缩放下限：相机不能钻进所聚焦的天体内部（否则星球屏幕半径上千万像素，逐像素块绘制直接卡死渲染线程）
        double lo = minCamDistFor(focus);
        camDist = clampD(camDist * Math.pow(0.84, scrollY), lo, 3.0E12);
        return true;
        }
        return super.mouseScrolled(mx, my, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_M) {
            onClose();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            // 2026-12-25：回车确认机动节点（草稿 → 发送给飞船执行；之后自动/手动加速到节点前点火）
            if (canEdit && nodeOn && !nodeSent) {
                sendNode(true);
                nodeSent = true;
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_BACKSPACE || keyCode == GLFW.GLFW_KEY_DELETE) {
            if (canEdit && nodeOn) {
                clearNode();
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_F) {
            focusOn(ROCKET);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_TAB) {
            int idx = 0;
            for (int i = 0; i < FOCUS_CYCLE.length; i++) {
                if (FOCUS_CYCLE[i] == focus) {
                    idx = i;
                    break;
                }
            }
            focusOn(FOCUS_CYCLE[(idx + 1) % FOCUS_CYCLE.length]);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_V) {
            cycleRemoteView();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    /** 相机到焦点的最小距离（米）：焦点天体时不能进入球体内部（留 12% 余量），火箭时保持 200 m。 */
    private static double minCamDistFor(int f) {
        if (f == ROCKET) {
            return 2.0E2;
        }
        return BODY_RADIUS[f] * 1.12 + 50.0;
    }

    private void focusOn(int f) {
        focus = f;
        if (f == ROCKET) {
            SharedFlightsPayload.SharedFlight sel = findRemote(viewRemoteId);
            LunarFlight.State st;
            boolean launched;
            if (sel != null && sel.state() != null) {
                st = sel.state();
                launched = st.launched();
            } else {
                st = src.flightStateForMap();
                launched = src.launched();
            }
            LunarFlight.Orbit o = SolarEphemeris.orbitOf(SolarEphemeris.cruiseDisplayState(st));
            if (launched && o.bound && o.semiMajor > 0.0) {
                camDist = clampD(o.semiMajor * 3.2, 2.0E4, 3.0E12);
            } else {
                camDist = 2.6E7;
            }
        } else if (f == EARTH) {
            camDist = 2.6E7;
        } else if (f == MOON) {
            camDist = 7.0E6;
        } else if (f == SUN) {
            camDist = 2.4E11;
        } else if (f >= 0 && f < NB) {
            // 行星/卫星按自身半径给合适观察距离（外太阳系也能直接聚焦）
            camDist = Math.max(BODY_RADIUS[f] * 14.0, BODY_PARENT[f] >= 0 ? 2.0E7 : 8.0E7);
        } else {
            camDist = 6.0E10;
        }
        camDist = Math.max(camDist, minCamDistFor(f));
    }

    /**
     * 点击（未拖动）：优先聚焦天体 → 已有节点时点别处不做事 → 点击轨迹放置节点。
     */
    private void clickAt(double mx, double my) {
        if (computerPick) {
            handleComputerPick(mx, my);
            return;
        }
        // 1) 天体命中（屏幕半径 + 8px）
        for (int i = 0; i < NB; i++) {
            // 重新投影（与当前相机一致）
            double[] t = bodyPos(i, src.missionT());
            double[] p = new double[3];
            if (!project(t[0], t[1], t[2], p)) {
                continue;
            }
            double rpx = Math.max(BODY_RADIUS[i] * focal / p[2], i == SUN ? 4.0 : 2.5);
            if (Math.hypot(mx - p[0], my - p[1]) <= Math.max(rpx + 8.0, 12.0)) {
                focusOn(i);
                return;
            }
        }
        // 2) 轨迹拾取 → 放节点（已有节点时先不清，提示右键/清除按钮）
        if (!canEdit || nodeOn || !canPlaceNode) {
            return;
        }
        double best = 14.0;
        double bestT = -1.0;
        for (double[] pt : trajPick) {
            double d = Math.hypot(mx - pt[0], my - pt[1]);
            if (d < best && pt[2] > 0.5) {
                best = d;
                bestT = pt[2];
            }
        }
        if (bestT > 0.0) {
            nodeOn = true;
            nodeTime = src.missionT() + bestT;
            dvP = 0.0;
            dvN = 0.0;
            dvR = 0.0;
            nodeSent = false; // 草稿：等待按 Enter 确认
            sendNodeThrottledClear();
        }
    }

    private double handleDelta(int i) {
        return switch (i) {
            case 0 -> dvP;
            case 1 -> -dvP;
            case 2 -> dvN;
            case 3 -> -dvN;
            case 4 -> dvR;
            default -> -dvR;
        };
    }

    /** 手柄方向拖出 v（沿该手柄正方向为正）→ 写回对应的 Δv 分量。 */
    private void setHandleDelta(int i, double v) {
        switch (i) {
            case 0 -> dvP = v;
            case 1 -> dvP = -v;
            case 2 -> dvN = v;
            case 3 -> dvN = -v;
            case 4 -> dvR = v;
            default -> dvR = -v;
        }
    }

    private void clearNode() {
        nodeOn = false;
        nodeSent = false;
        dvP = 0.0;
        dvN = 0.0;
        dvR = 0.0;
        nodeTime = -1.0;
        sendNode(false);
    }

    /** 放置新草稿时通知服务端清掉旧节点（若有）。 */
    private void sendNodeThrottledClear() {
        sendNode(false);
    }

    private void sendNodeThrottled(boolean force) {
        long now = System.currentTimeMillis();
        if (force && now - lastNodeSendMs >= 60) {
            sendNode(true);
        }
    }

    private void sendNode(boolean active) {
        lastNodeSendMs = System.currentTimeMillis();
        PacketDistributor.sendToServer(new LunarNodePayload(src.entityId(), active, nodeTime,
                (float) dvP, (float) dvN, (float) dvR));
    }

    // ═══════════════════════════════════════════════════════════════════════
    // 投影与几何工具
    // ═══════════════════════════════════════════════════════════════════════

    /** 相机：以 target 为中心、距离 camDist、偏航 yawDeg / 俯仰 pitchDeg。 */
    private void updateCamera(double[] target) {
        viewW = Math.max(1, this.width);
        viewH = Math.max(1, this.height);
        focusPos[0] = target[0];
        focusPos[1] = target[1];
        focusPos[2] = target[2];
        double yaw = Math.toRadians(yawDeg);
        double pit = Math.toRadians(pitchDeg);
        double cp = Math.cos(pit);
        double sp = Math.sin(pit);
        // 相机偏移方向（target → camera）
        double ox = cp * Math.sin(yaw);
        double oy = sp;
        double oz = cp * Math.cos(yaw);
        camF[0] = -ox;
        camF[1] = -oy;
        camF[2] = -oz;
        // right = normalize(cross(fwd, worldUp=(0,1,0))) = (-fz, 0, fx)
        double rx = -camF[2];
        double rz = camF[0];
        double rl = Math.sqrt(rx * rx + rz * rz);
        if (rl < 1.0E-6) {
            rx = 1.0;
            rz = 0.0;
            rl = 1.0;
        }
        camR[0] = rx / rl;
        camR[1] = 0.0;
        camR[2] = rz / rl;
        // up = right × fwd
        camU[0] = camR[1] * camF[2] - camR[2] * camF[1];
        camU[1] = camR[2] * camF[0] - camR[0] * camF[2];
        camU[2] = camR[0] * camF[1] - camR[1] * camF[0];
        focal = 0.5 * Math.min(viewW, viewH) / Math.tan(Math.toRadians(32.0));
        // 相机位于 target 沿 camF 反方向 camDist 处；camDist 才真正改变缩放/轨道半径
        camPos[0] = focusPos[0] - camF[0] * camDist;
        camPos[1] = focusPos[1] - camF[1] * camDist;
        camPos[2] = focusPos[2] - camF[2] * camDist;
    }

    /** 世界点（地心惯性系）→ 屏幕 {sx, sy, 深度}；在相机后方返回 false。 */
    private boolean project(double x, double y, double z, double[] out) {
        double dx = x - camPos[0];
        double dy = y - camPos[1];
        double dz = z - camPos[2];
        double vx = dx * camR[0] + dy * camR[1] + dz * camR[2];
        double vy = dx * camU[0] + dy * camU[1] + dz * camU[2];
        double vz = dx * camF[0] + dy * camF[1] + dz * camF[2];
        if (vz < 1.0) {
            return false;
        }
        out[0] = viewW * 0.5 + vx * focal / vz;
        out[1] = viewH * 0.5 - vy * focal / vz;
        out[2] = vz;
        return true;
    }

    /** 天体在「地心惯性系」的位置（m）：行星/太阳按圆轨道（与 CelestialBodies 一致），月球与飞行模型同相位。 */
    private static double[] bodyPos(int idx, double t) {
        // 2026-12-22 统一星历：星图天体位置与实机物理使用同一份 SolarEphemeris（地心显示系）
        CelestialBodies.Body b = SolarEphemeris.BODIES[idx];
        return SolarEphemeris.geoPos(b, t);
    }

    // ── 像素线绘制（Liang-Barsky 裁剪到屏幕 + 抗锯齿无，硬像素步进）──

    private void drawScreenLineClipped(GuiGraphics g, double x0, double y0, double x1, double y1, int color, int thick) {
        double t0 = 0.0, t1 = 1.0;
        double dx = x1 - x0;
        double dy = y1 - y0;
        // 快速屏外剔除
        if ((x0 < -2 && x1 < -2) || (x0 > viewW + 2 && x1 > viewW + 2)
                || (y0 < -2 && y1 < -2) || (y0 > viewH + 2 && y1 > viewH + 2)) {
            return;
        }
        double[] p = {-dx, dx, -dy, dy};
        double[] q = {x0 - (-2.0), (viewW + 2.0) - x0, y0 - (-2.0), (viewH + 2.0) - y0};
        for (int i = 0; i < 4; i++) {
            if (p[i] == 0.0) {
                if (q[i] < 0.0) {
                    return;
                }
            } else {
                double r = q[i] / p[i];
                if (p[i] < 0.0) {
                    if (r > t1) {
                        return;
                    }
                    if (r > t0) {
                        t0 = r;
                    }
                } else {
                    if (r < t0) {
                        return;
                    }
                    if (r < t1) {
                        t1 = r;
                    }
                }
            }
        }
        double ax = x0 + t0 * dx;
        double ay = y0 + t0 * dy;
        double bx = x0 + t1 * dx;
        double by = y0 + t1 * dy;
        int steps = (int) Math.ceil(Math.max(Math.abs(bx - ax), Math.abs(by - ay)));
        if (steps <= 0) {
            g.fill((int) Math.floor(ax), (int) Math.floor(ay), (int) Math.floor(ax) + thick, (int) Math.floor(ay) + thick, color);
            return;
        }
        // 像素步进：沿主轴每像素一个 thick×thick 方块（避免长斜线断点）
        if (steps > 4000) {
            steps = 4000;
        }
        for (int i = 0; i <= steps; i++) {
            double k = i / (double) steps;
            int px = (int) Math.floor(ax + (bx - ax) * k);
            int py = (int) Math.floor(ay + (by - ay) * k);
            g.fill(px, py, px + thick, py + thick, color);
        }
    }

    private static void drawCross(GuiGraphics g, int cx, int cy, int r, int color) {
        for (int i = -r; i <= r; i++) {
            g.fill(cx + i, cy + i, cx + i + 2, cy + i + 2, color);
            g.fill(cx + i, cy - i, cx + i + 2, cy - i + 2, color);
        }
    }

    private static void outline(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h, color);
        g.fill(x + w - 1, y, x + w, y + h, color);
    }

    private static double clampD(double v, double lo, double hi) {
        return v < lo ? lo : Math.min(v, hi);
    }

    private static double sq(double v) {
        return v * v;
    }

    private static double mod(double v, double m) {
        double r = v % m;
        return r < 0.0 ? r + m : r;
    }

    private static String fmtTime(double seconds) {
        if (!Double.isFinite(seconds) || seconds < 0.0) {
            return "—";
        }
        int s = (int) Math.round(seconds);
        int h = s / 3600;
        int m = (s % 3600) / 60;
        int sec = s % 60;
        if (h > 0) {
            return String.format("%d:%02d:%02d", h, m, sec);
        }
        return String.format("%02d:%02d", m, sec);
    }

    private static String fmtDist(double meters) {
        if (!Double.isFinite(meters)) {
            return "∞";
        }
        double a = Math.abs(meters);
        if (a >= 1.0E9) {
            return String.format("%.2f 百万km", meters / 1.0E9);
        }
        if (a >= 1.0E6) {
            return String.format("%.1f km", meters / 1000.0);
        }
        if (a >= 1000.0) {
            return String.format("%.1f km", meters / 1000.0);
        }
        return String.format("%.0f m", meters);
    }
}
