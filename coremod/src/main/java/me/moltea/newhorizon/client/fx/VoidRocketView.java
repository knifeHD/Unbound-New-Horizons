package me.moltea.newhorizon.client.fx;

import com.mojang.blaze3d.platform.NativeImage;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.client.VoidClient;
import me.moltea.newhorizon.rocket.LunarFlight;
import me.moltea.newhorizon.rocket.PlanetAtmosphere;
import me.moltea.newhorizon.rocket.RocketKind;
import me.moltea.newhorizon.rocket.RocketPlume;
import me.moltea.newhorizon.rocket.VoidDimension;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.InputEvent;
import org.lwjgl.glfw.GLFW;

/**
 * 虚空飞行实机 · 过场级三渲二火箭实时渲染 + 自由镜头 + 舱内第一人称。
 *
 * <p>不再是烘焙视频：每帧由 {@link SoftRocketRenderer} 对真实分级模型做软件光栅化
 * （640×360 像素画布，逐像素最近邻采样 + 法线 8 档着色 + 1px 描边），写入动态贴图后
 * 作为半透明层叠在虚空场景（星野/地球/月球）之上；分级、尾焰状态、型号变体全部实时跟随
 * {@link VoidClient} 的星图记录。</p>
 *
 * <p><b>F5 两种视角</b>（{@link #togglePerspective}）：</p>
 * <ul>
 *   <li><b>第三人称 · KSP 式环绕镜头</b>（默认）：鼠标只转镜头，火箭按真实飞行姿态旋转；
 *       <b>W / S</b> 俯仰、<b>A / D</b> 方位、<b>Q / E</b> 翻滚、<b>R</b> 复位、鼠标直接环绕、滚轮缩放；</li>
 *   <li><b>第一人称 · 舱内视角</b>：相机固定在载人舱座位眼位（与主世界舱内第一人称同一眼位），
 *       渲染载人舱内壁/仪表台（cabin / cabin_shell 骨骼）；鼠标自由环视（偏航 ±150°、俯仰 ±85°），
 *       WASD 也能转头，R 回正；背景星空/地球/月球与箭体真实姿态严格同步（同一套 model→B 相机基）。</li>
 * </ul>
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, value = Dist.CLIENT)
public final class VoidRocketView {

    private static final ResourceLocation TEX_ID =
            ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "void_rocket_live");

    private static final float DEF_YAW = 35.0F;
    private static final float DEF_PITCH = 12.0F;
    private static final float DEF_ROLL = 0.0F;
    private static final float DEF_ZOOM = 1.0F;

    private static final float KEY_YAW_RATE = 85.0F;    // 度/秒
    private static final float KEY_PITCH_RATE = 70.0F;
    private static final float KEY_ROLL_RATE = 75.0F;
    private static final float MOUSE_SENS = 0.16F;      // 度/像素（第三人称环绕）
    private static final float FP_MOUSE_SENS = 0.18F;   // 度/像素（第一人称舱内环视）
    private static final float FP_YAW_LIMIT = 150.0F;   // 舱内左右环视限位（度）
    private static final float FP_PITCH_LIMIT = 85.0F;  // 舱内上下环视限位（度）
    private static final float ZOOM_MIN = 0.28F;
    private static final float ZOOM_MAX = 3.0F;
    /** 光栅化节拍：约 30 FPS（实际单帧 2–5 ms，余量充足）。 */
    private static final long RASTER_INTERVAL_NS = 33_000_000L;

    private static float tgtYaw = DEF_YAW, tgtPitch = DEF_PITCH, tgtRoll = DEF_ROLL, tgtZoom = DEF_ZOOM;
    private static float curYaw = DEF_YAW, curPitch = DEF_PITCH, curRoll = DEF_ROLL, curZoom = DEF_ZOOM;
    /** 第一人称舱内环视（相对箭体「正对仪表台」方向的偏航/俯仰，度；+偏航=向右看，+俯仰=抬头）。 */
    private static float fpTgtYaw = 0.0F, fpTgtPitch = 0.0F;
    private static float fpCurYaw = 0.0F, fpCurPitch = 0.0F;
    /** 当前是否舱内第一人称（F5 切换；默认第三人称 KSP 环绕镜头）。 */
    private static boolean firstPerson = false;
    private static long lastFrameNs = System.nanoTime();
    private static long lastRasterNs = 0L;
    private static boolean wasActive;
    private static boolean sceneDirty = true;
    private static float lastPlasma;
    private static SoftRocketRenderer raster;
    private static DynamicTexture texture;
    private static String lastAsmKey = "";
    private static SoftRocketRenderer.Assembly sceneAssembly;
    private static String sceneAssemblyKey = "";
    /** 尾焰光斑/粒子帧缓冲（每帧重建内容、复用 List）。 */
    private static final java.util.List<RocketPlume.Sprite> plumeSprites = new java.util.ArrayList<>();

    private VoidRocketView() {
    }

    // ── 状态查询 ─────────────────────────────────────────────────────────

    /** 本地玩家是否正处在虚空飞行表现层（虚空维度 + 星图记录已同步）。 */
    public static boolean isActive() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level != null && mc.player != null
                && VoidDimension.isVoid(mc.level) && VoidClient.active()
                && !me.moltea.newhorizon.client.VoidEvaClient.isEva();
    }

    /** 当前是否处于舱内第一人称视角。 */
    public static boolean isFirstPerson() {
        return firstPerson;
    }

    /**
     * 实时软光栅模型是否可用（给 {@link VoidSceneRenderer} 决定是否关闭旧着色器火箭兜底）。
     * 首次调用会同步加载当前型号的模型（一次性，约百毫秒），之后走缓存。
     */
    public static boolean modelAvailable() {
        return isActive() && modelAvailableIgnoringDimension();
    }

    /** 跨维度转场桥用：不要求当前已身处虚空维度，其余与 {@link #modelAvailable()} 相同。 */
    public static boolean modelAvailableIgnoringDimension() {
        if (VoidClient.escapeState() > 0) {
            return SoftRocketAssets.assembleEscapeCapsule(VoidClient.kind(), VoidClient.variant(),
                    VoidClient.escapeState(), 0.0F) != null;
        }
        if (VoidClient.capsuleOnly()) {
            return SoftRocketAssets.assembleCapsule(VoidClient.variant(), 0.0F) != null;
        }
        if (VoidClient.payloadOnly()) {
            return SoftRocketAssets.assemblePayloadOnly(VoidClient.variant(), false) != null;
        }
        return SoftRocketAssets.assemble(VoidClient.kind(), VoidClient.variant(), VoidClient.stageMask(),
                0.0F, VoidClient.outfitCode()) != null;
    }

    // ── 视角切换 ─────────────────────────────────────────────────────────

    /**
     * F5：第三人称 KSP 环绕镜头 ⇄ 舱内第一人称（同步原版 CameraType，方便 EVA/回主世界连续）。
     */
    public static void togglePerspective(Minecraft mc) {
        firstPerson = !firstPerson;
        fpTgtYaw = fpCurYaw = 0.0F;
        fpTgtPitch = fpCurPitch = 0.0F;
        sceneDirty = true;
        if (mc != null && mc.options != null) {
            mc.options.setCameraType(firstPerson ? CameraType.FIRST_PERSON : CameraType.THIRD_PERSON_BACK);
        }
    }

    /** 离开虚空 / 重新登舰：回到默认第三人称环绕镜头。 */
    public static void resetForNewFlight() {
        firstPerson = false;
        fpTgtYaw = fpCurYaw = 0.0F;
        fpTgtPitch = fpCurPitch = 0.0F;
        resetOrbitView();
    }

    private static void resetOrbitView() {
        tgtYaw = curYaw = DEF_YAW;
        tgtPitch = curPitch = DEF_PITCH;
        tgtRoll = curRoll = DEF_ROLL;
        tgtZoom = curZoom = DEF_ZOOM;
        sceneDirty = true;
    }

    // ── 输入 ─────────────────────────────────────────────────────────────

    /** 鼠标移动（由 MouseHandlerMixin 转发；单位：屏幕像素增量）。 */
    public static void onMouseDelta(double dx, double dy) {
        if (!isActive()) {
            return;
        }
        if (Math.abs(dx) + Math.abs(dy) > 600.0) {
            return; // 窗口重新聚焦等异常跳变，丢弃
        }
        if (firstPerson) {
            fpTgtYaw = clamp(fpTgtYaw + (float) (dx * FP_MOUSE_SENS), -FP_YAW_LIMIT, FP_YAW_LIMIT);
            fpTgtPitch = clamp(fpTgtPitch - (float) (dy * FP_MOUSE_SENS), -FP_PITCH_LIMIT, FP_PITCH_LIMIT);
            return;
        }
        tgtYaw -= (float) (dx * MOUSE_SENS);
        tgtPitch = clamp(tgtPitch - (float) (dy * MOUSE_SENS), -85.0F, 85.0F);
    }

    private static void onScroll(double dy) {
        if (dy == 0.0) {
            return;
        }
        tgtZoom = clamp((float) (tgtZoom * Math.exp(-dy * 0.15)), ZOOM_MIN, ZOOM_MAX);
    }

    @SubscribeEvent
    public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen == null && isActive()) {
            if (!firstPerson) {
                onScroll(event.getScrollDeltaY()); // 第一人称舱内不缩放
            }
            event.setCanceled(true); // 虚空里滚轮只用于镜头缩放，不切快捷栏
        }
    }

    /** 每客户端 tick 轮询 WASD / QE / R（虚空里 WASD 专门控制镜头；飞行操纵改到方向键）。 */
    public static void tickKeys(Minecraft mc) {
        if (!isActive()) {
            if (wasActive) {
                resetForNewFlight();
            }
            wasActive = false;
            return;
        }
        wasActive = true;
        if (mc.screen != null) {
            return;
        }
        float dt = 0.05F; // 1 tick
        if (firstPerson) {
            // 2026-12-24 用户定稿：虚空里 WASD 专门控制火箭（俯仰/偏航/油门），镜头只用鼠标拖动；
            // R 仍可回正视线。
            if (key(mc, GLFW.GLFW_KEY_R)) {
                fpTgtYaw = 0.0F;
                fpTgtPitch = 0.0F;
                sceneDirty = true;
            }
            return;
        }
        if (key(mc, GLFW.GLFW_KEY_R)) {
            resetView();
        }
    }

    private static boolean key(Minecraft mc, int code) {
        return mc.getWindow() != null && GLFW.glfwGetKey(mc.getWindow().getWindow(), code) == GLFW.GLFW_PRESS;
    }

    /** 复位（R 键：第三人称回默认 3/4 视角；第一人称回正对仪表台）。 */
    public static void resetView() {
        if (firstPerson) {
            fpTgtYaw = fpCurYaw = 0.0F;
            fpTgtPitch = fpCurPitch = 0.0F;
            sceneDirty = true;
            return;
        }
        resetOrbitView();
    }

    private static float clamp(float v, float a, float b) {
        return v < a ? a : (v > b ? b : v);
    }

    /** 镜头角度指数平滑（帧率无关）；主渲染与背景场景渲染共用同一份平滑结果。 */
    private static void advanceSmoothing() {
        long now = System.nanoTime();
        float dt = Math.min(0.10F, Math.max(0.0F, (now - lastFrameNs) / 1.0E9F));
        lastFrameNs = now;
        if (dt > 0.0F) {
            float k = 1.0F - (float) Math.exp(-dt * 16.0F);
            curYaw += (tgtYaw - curYaw) * k;
            curPitch += (tgtPitch - curPitch) * k;
            curRoll += (tgtRoll - curRoll) * k;
            curZoom += (tgtZoom - curZoom) * k;
            fpCurYaw += (fpTgtYaw - fpCurYaw) * k;
            fpCurPitch += (fpTgtPitch - fpCurPitch) * k;
        }
    }

    /** 3×3 行主序矩阵乘列向量。 */
    private static double[] mul3(double[] m, double x, double y, double z) {
        return new double[]{
                m[0] * x + m[1] * y + m[2] * z,
                m[3] * x + m[4] * y + m[5] * z,
                m[6] * x + m[7] * y + m[8] * z};
    }

    /**
     * 第一人称舱内相机（B 空间）：返回 {eye(3), right(3), up(3), forward(3)}，单位模型像素/方块同尺度。
     *
     * <p>机位 = 载人舱座位眼位（与主世界第一人称同一套 {@code RocketSeats.Layout} 眼位，软光栅模型坐标系
     * 与 geo 原始坐标一致：质子号舱室居中在 raw x=-8/z=-8（2026-12-24 对齐修正），登月舱居中 x≈0）；基准朝向 = 座位正对的
     * 仪表台方向（模型 -Z）、上 = 箭尖方向（模型 +Y）；
     * 叠加上鼠标环视（偏航绕 +Y、俯仰绕相机右轴），再乘当前真实飞行姿态四元数（model→B）。</p>
     */
    private static double[] fpCameraB() {
        LunarFlight.State st = VoidClient.state();
        if (st == null) {
            return null;
        }
        RocketKind kind = "proton".equalsIgnoreCase(VoidClient.kind()) ? RocketKind.PROTON : RocketKind.LUNAR;
        me.moltea.unbound.rocket.RocketSeats.Layout layout =
                me.moltea.unbound.rocket.RocketSeats.of(kind.tier, VoidClient.variant());
        int vmask = VoidClient.stageMask() == 0 ? kind.allMask() : VoidClient.stageMask();
        boolean lunarLanded = kind == RocketKind.LUNAR && RocketKind.lunarLandedConfig(vmask,
                st != null && st.gearDeployed(), true);
        float[] eyePx = layout != null ? layout.eye(layout.driver,
                lunarLanded ? me.moltea.unbound.rocket.RocketSeats.MODEL_LANDED
                        : me.moltea.unbound.rocket.RocketSeats.MODEL_WHOLE) : null;
        if (eyePx != null) {
            eyePx = eyePx.clone();
            if (lunarLanded) {
                // 落月整模（lunar_rocket_landed）坐标 + 56px 与整箭分段栈对齐（见 SoftRocketAssets.assembleLunarLanded）
                eyePx[1] += 56.0F;
            }
            // 主驾驶固定机位：登月火箭固定左座、质子号固定中线。
            // 注意：软光栅模型使用 geo 原始坐标（未像主世界 GeckoLib 那样镜像 X）：
            // 主世界里「左座」raw x=+2 经 GeckoLib 镜像后落在屏幕左侧；虚空中 raw +x 直接就是屏幕右侧，
            // 所以虚空里必须取 x=-2.0 才显示在左边（之前设 +2 正是用户看到“虚空机位在右边”的原因）。
            eyePx[0] = kind == RocketKind.PROTON ? -8.0F : -2.0F;
            // 2026-12-27：虚空舱内第一人称机位与主世界一致——着陆器/返回舱模型 raw 轴心 +8（整箭 -8）
            if (kind == RocketKind.PROTON && (VoidClient.capsuleOnly() || VoidClient.payloadOnly())) {
                eyePx[0] = 8.0F;
            }
            // 2026-12-27：虚空舱内第一人称机位与主世界一致——着陆器/返回舱模型 raw 轴心 +8（整箭 -8）
            if (kind == RocketKind.PROTON && (VoidClient.capsuleOnly() || VoidClient.payloadOnly())) {
                eyePx[0] = 8.0F;
            }
            // 2026-12-24：质子号上部舱内已统一为整箭装配模型同一套返回舱坐标（模型轴心 raw x=-8），
            // 不再按三级/飞船形态上移眼位（原先 +28/+24 会让相机跑到舱内几何外面）。
        }
        if (eyePx != null && kind == RocketKind.PROTON) {
            int pm = VoidClient.stageMask() == 0 ? kind.allMask() : VoidClient.stageMask();
            boolean hasStage3 = (pm & RocketKind.PROTON.stages()[2].bit()) != 0;
            // 新三级 = БУЛКА 油箱(68) + 着陆器（着陆器下移 45px、底加引擎），舱内中心 stack y≈411.5；纯飞船用 y≈55.5
            eyePx[1] = VoidClient.capsuleOnly() ? 14.0F
                    : (VoidClient.payloadOnly()
                    ? (VoidClient.variant() == 1 ? 50.5F : 55.5F) // 金星着陆器 68px 模型舱中心 50.5
                    : (hasStage3 ? 411.5F : 55.5F));
        }
        if (eyePx == null) {
            int mask = VoidClient.stageMask() == 0 ? kind.allMask() : VoidClient.stageMask();
            eyePx = new float[]{0.0F, kind.topPx(mask) * 0.85F, 0.0F};
        }
        double ex = eyePx[0], ey = eyePx[1], ez = eyePx[2];
        double yw = Math.toRadians(fpCurYaw), pt = Math.toRadians(fpCurPitch);
        double cy = Math.cos(yw), sy = Math.sin(yw), cp = Math.cos(pt), sp = Math.sin(pt);
        // F = cp*(sy,0,-cy) + sp*(0,1,0)；U = cp*(0,1,0) - sp*(sy,0,-cy)；R = (cy,0,sy)
        double fx = cp * sy, fy = sp, fz = -cp * cy;
        double ux = -sp * sy, uy = cp, uz = sp * cy;
        double rx = cy, ry = 0.0, rz = sy;

        SoftRocketRenderer.Assembly base = VoidClient.escapeState() > 0
                ? SoftRocketAssets.assembleEscapeCapsule(VoidClient.kind(), VoidClient.variant(),
                VoidClient.escapeState(), 0.0F)
                : (VoidClient.capsuleOnly()
                ? SoftRocketAssets.assembleCapsule(VoidClient.variant(), 0.0F)
                : (VoidClient.payloadOnly()
                ? SoftRocketAssets.assemblePayloadOnly(VoidClient.variant(), false)
                : (lunarLanded
                ? SoftRocketAssets.assembleLunarLanded(VoidClient.outfitCode())
                : SoftRocketAssets.assemble(VoidClient.kind(), VoidClient.variant(),
                        VoidClient.stageMask(), 0.0F, VoidClient.outfitCode()))));
        double cx = base != null ? base.cx : 0.0, cyy = base != null ? base.cy : 0.0, cz = base != null ? base.cz : 0.0;
        double[] rot = me.moltea.newhorizon.rocket.VoidFlightFrame.modelToB(st);
        double[] eB = mul3(rot, ex - cx, ey - cyy, ez - cz);
        double[] rB = mul3(rot, rx, ry, rz);
        double[] uB = mul3(rot, ux, uy, uz);
        double[] fB = mul3(rot, fx, fy, fz);
        return new double[]{
                cx + eB[0], cyy + eB[1], cz + eB[2],
                rB[0], rB[1], rB[2],
                uB[0], uB[1], uB[2],
                fB[0], fB[1], fB[2]};
    }

    /**
     * 给虚空场景着色器（VoidSceneRenderer）的相机三轴：按轨道局部系 (E,R,N) 算出的环绕相机
     * 转成着色器伪世界坐标 D（着色器做 L=(D.z,D.y,D.x)，即 D=(-zB, yB, xB)）。
     * 返回 [right(3), up(3), forward(3)]，与软光栅相机（第三人称环绕或第一人称舱内）完全一致。
     */
    public static float[] cameraBasisForShader() {
        advanceSmoothing();
        if (firstPerson) {
            double[] c = fpCameraB();
            if (c != null) {
                return new float[]{
                        (float) (-c[5]), (float) c[4], (float) c[3],
                        (float) (-c[8]), (float) c[7], (float) c[6],
                        (float) (-c[11]), (float) c[10], (float) c[9]};
            }
        }
        double az = Math.toRadians(curYaw);
        double el = Math.toRadians(clamp(curPitch, -85.0F, 85.0F));
        double roll = Math.toRadians(curRoll);
        double ce = Math.cos(el), se = Math.sin(el);
        double dx = Math.sin(az) * ce, dy = se, dz = Math.cos(az) * ce;
        double fx = -dx, fy = -dy, fz = -dz;
        // up0 = normalize(Y - (Y·f) f)
        double ux = -fy * fx, uy = 1.0 - fy * fy, uz = -fy * fz;
        double ul = Math.sqrt(ux * ux + uy * uy + uz * uz);
        if (ul < 1.0E-6) {
            ux = 1.0; uy = 0.0; uz = 0.0; ul = 1.0;
        }
        ux /= ul; uy /= ul; uz /= ul;
        // right = normalize(cross(f, up0))
        double rx = fy * uz - fz * uy, ry = fz * ux - fx * uz, rz = fx * uy - fy * ux;
        double rl = Math.sqrt(rx * rx + ry * ry + rz * rz);
        if (rl < 1.0E-9) {
            rx = 1.0; ry = 0.0; rz = 0.0; rl = 1.0;
        }
        rx /= rl; ry /= rl; rz /= rl;
        // up = cross(right, forward)
        double ax = ry * fz - rz * fy, ay = rz * fx - rx * fz, az2 = rx * fy - ry * fx;
        double c = Math.cos(roll), sn = Math.sin(roll);
        double r2x = rx * c + ax * sn, r2y = ry * c + ay * sn, r2z = rz * c + az2 * sn;
        double u2x = ax * c - rx * sn, u2y = ay * c - ry * sn, u2z = az2 * c - rz * sn;
        return new float[]{
                (float) (-r2z), (float) r2y, (float) r2x,
                (float) (-u2z), (float) u2y, (float) u2x,
                (float) (-fz), (float) fy, (float) fx};
    }

    // ── 渲染（在 new_horizoncore:lunar_seat_hud GUI 层最前面调用）────────────

    public static void render(GuiGraphics gfx) {
        Minecraft mc = Minecraft.getInstance();
        if (!isActive() || mc.screen != null) {
            return; // 打开星图/暂停等界面时让位给界面
        }
        if (VoidClient.escapeState() > 0) {
            firstPerson = false; // 逃逸弹射/胶囊阶段统一用第三人称环绕镜头（舱内相机不再适用）
        }
        LunarFlight.State vst = VoidClient.state();
        float chuteFill = (vst != null && vst.chuteDeployed()) ? (float) vst.chuteFill() : 0.0F;
        boolean docked = VoidClient.dockRole() != 0;
        int dockPV = VoidClient.dockPartnerVariant();
        int dockPM = VoidClient.dockPartnerMask();
        double[] ownM = vst != null ? me.moltea.newhorizon.rocket.VoidFlightFrame.modelToB(vst) : null;
        double[] ownFr = vst != null ? me.moltea.newhorizon.rocket.VoidFlightFrame.orbitalFrame(vst) : null;
        // 虚空近距其他玩家飞行器：共享快照里同处虚空、真实距离 ≤ VOID_OTHER_RANGE_M 的飞行器（对接组合体按代表共享）
        final double VOID_OTHER_RANGE_M = 150.0;
        java.util.List<SoftRocketAssets.NearbySpec> nearby = new java.util.ArrayList<>();
        StringBuilder nkey = new StringBuilder();
        if (vst != null && mc.player != null) {
            int myId = VoidClient.rocketEntityId();
            java.util.UUID myUuid = mc.player.getUUID();
            for (me.moltea.newhorizon.network.SharedFlightsPayload.SharedFlight f
                    : me.moltea.newhorizon.client.ClientFlightShare.others(myId, myUuid)) {
                if (!f.inVoid() || f.state() == null) {
                    continue;
                }
                double dx = f.state().px() - vst.px();
                double dn = f.state().py() - vst.py();
                double du = f.state().pz() - vst.pz();
                double d = Math.sqrt(dx * dx + dn * dn + du * du);
                if (d > VOID_OTHER_RANGE_M) {
                    continue;
                }
                if (docked && d < 2.0) {
                    continue; // 已对接搭档由本机对接组合体渲染，避免重叠
                }
                float ofill = f.state().chuteDeployed() ? (float) f.state().chuteFill() : 0.0F;
                // 近距飞行器相对位置（惯性系）→ 本箭模型坐标（模型随真实姿态旋转，光栅器统一旋转）
                double[] pM = {dx, du, dn};
                double[] rotNear = null;
                if (ownM != null && ownFr != null) {
                    double bx = dx * ownFr[0] + dn * ownFr[1] + du * ownFr[2];
                    double by = dx * ownFr[3] + dn * ownFr[4] + du * ownFr[5];
                    double bz = -(dx * ownFr[6] + dn * ownFr[7] + du * ownFr[8]);
                    pM[0] = ownM[0] * bx + ownM[3] * by + ownM[6] * bz;
                    pM[1] = ownM[1] * bx + ownM[4] * by + ownM[7] * bz;
                    pM[2] = ownM[2] * bx + ownM[5] * by + ownM[8] * bz;
                    double[] nearM = me.moltea.newhorizon.rocket.VoidFlightFrame.modelToB(f.state());
                    // 近距飞行器姿态 → 本箭模型空间：R = ownM^T * nearM
                    rotNear = new double[9];
                    for (int i = 0; i < 3; i++) {
                        for (int j = 0; j < 3; j++) {
                            double sum = 0.0;
                            for (int kk = 0; kk < 3; kk++) {
                                sum += ownM[kk * 3 + i] * nearM[kk * 3 + j];
                            }
                            rotNear[i * 3 + j] = sum;
                        }
                    }
                }
                nearby.add(new SoftRocketAssets.NearbySpec(f.kind(), f.variant(), f.stageMask(), ofill, f.outfitCode(),
                        pM[0], pM[2], pM[1], f.docked(), f.dockPartnerVariant(), f.dockPartnerMask(), rotNear));
                nkey.append(f.rocketId()).append(':').append(f.stageMask()).append(':').append(f.outfitCode()).append(':')
                        .append(f.docked() ? "D" : "S").append(':')
                        .append(Math.round(pM[0] * 2.0)).append(',').append(Math.round(pM[1] * 2.0)).append(',')
                        .append(Math.round(pM[2] * 2.0)).append(';');
                if (rotNear != null) {
                    for (double rr : rotNear) {
                        nkey.append(Math.round(rr * 10.0)).append(',');
                    }
                }
            }
        }
        boolean lunarShip = !"proton".equalsIgnoreCase(VoidClient.kind());
        // 2026-12-24：着陆腿只按真实展开状态显示（不再低空自动“画腿”）；手动模式需玩家按 L 展开，程序模式由电脑展开。
        boolean gearOn = vst != null && lunarShip && vst.gearDeployed();
        boolean solarOn = VoidClient.solarOpen() && !firstPerson;
        String asmKey = (firstPerson ? "FP|" : "TP|") + VoidClient.kind() + ":" + VoidClient.variant() + ":"
                + VoidClient.stageMask()
                + ":" + Math.round(Math.max(0.0F, Math.min(1.0F, chuteFill)) * 20.0F)
                + ":O" + VoidClient.outfitCode()
                + ":G" + (gearOn ? "1" : "0")
                + ":S" + (solarOn ? "1" : "0")
                + ":D" + VoidClient.dockRole() + ":" + dockPV + ":" + dockPM
                + ":C" + (VoidClient.capsuleOnly() ? "1" : "0")
                + ":P" + (VoidClient.payloadOnly() ? "1" : "0")
                + ":E" + VoidClient.escapeState() + "|" + nkey;
        if (sceneAssembly == null || !asmKey.equals(sceneAssemblyKey)) {
            sceneAssembly = SoftRocketAssets.assembleScene(
                    VoidClient.kind(), VoidClient.variant(), VoidClient.stageMask(), chuteFill,
                    VoidClient.outfitCode(), docked, dockPV, dockPM, nearby, firstPerson, gearOn, solarOn,
                    VoidClient.capsuleOnly(), VoidClient.payloadOnly(), VoidClient.escapeState());
            sceneAssemblyKey = asmKey;
        }
        SoftRocketRenderer.Assembly asm = sceneAssembly;
        if (asm == null) {
            return; // 资源缺失：VoidSceneRenderer 的旧着色器火箭兜底仍会画
        }
        long now = System.nanoTime();
        float pYaw = curYaw, pPitch = curPitch, pRoll = curRoll, pZoom = curZoom;
        float pFpYaw = fpCurYaw, pFpPitch = fpCurPitch;
        advanceSmoothing();

        boolean keyChanged = !asmKey.equals(lastAsmKey);
        boolean moved = firstPerson
                ? Math.abs(fpCurYaw - pFpYaw) > 1.0E-3F || Math.abs(fpCurPitch - pFpPitch) > 1.0E-3F
                : Math.abs(curYaw - pYaw) > 1.0E-3F || Math.abs(curPitch - pPitch) > 1.0E-3F
                || Math.abs(curRoll - pRoll) > 1.0E-3F || Math.abs(curZoom - pZoom) > 1.0E-4F;
        boolean plasmaOn = !firstPerson
                && (Math.abs((float) VoidClient.reentryPlasma() - lastPlasma) > 0.008F
                || VoidClient.reentryPlasma() > 0.01);
        if (mc.screen == null && (keyChanged || moved || plasmaOn || sceneDirty || now - lastRasterNs >= RASTER_INTERVAL_NS)) {
            if (raster == null) {
                raster = new SoftRocketRenderer();
            }
            float tsec = (float) ((now % 1_000_000_000_000L) / 1.0E9);
            double[] rot = vst != null ? me.moltea.newhorizon.rocket.VoidFlightFrame.modelToB(vst) : null;
            if (firstPerson) {
                double[] c = fpCameraB();
                if (c != null) {
                    float fov = 70.0F;
                    try {
                        if (mc.options != null) {
                            fov = mc.options.fov().get();
                        }
                    } catch (Throwable ignored) {
                    }
                    int[] px = raster.renderCamera(asm, c[0], c[1], c[2],
                            new double[]{c[3], c[4], c[5]}, new double[]{c[6], c[7], c[8]},
                            new double[]{c[9], c[10], c[11]}, fov, 0.0F, tsec, rot, null, null);
                    upload(mc, px);
                    lastRasterNs = now;
                    lastAsmKey = asmKey;
                    sceneDirty = false;
                }
            } else {
                float plasma = (float) VoidClient.reentryPlasma();
                // 尾焰：贴图光斑 + 粒子（大气线束 → 真空扩散由环境压力比连续驱动；虚空基本为完全扩散）
                java.util.List<RocketPlume.Sprite> sprites = null;
                SoftRocketModel.Tex stex = null;
                if (VoidClient.burning() && VoidClient.throttle() > 0 && vst != null) {
                    RocketKind pk = "proton".equalsIgnoreCase(VoidClient.kind())
                            ? RocketKind.PROTON : RocketKind.LUNAR;
                    double rr = Math.sqrt(vst.px() * vst.px() + vst.py() * vst.py() + vst.pz() * vst.pz());
                    double altM = Math.max(0.0, rr - LunarFlight.R_EARTH);
                    double pr = PlanetAtmosphere.EARTH.pressureRatio(altM);
                    RocketPlume.buildSprites(pk, VoidClient.stageMask(), pr,
                            VoidClient.throttle() / 100.0, tsec, plumeSprites,
                            VoidClient.payloadOnly() && pk == RocketKind.PROTON,
                            VoidClient.capsuleOnly() && pk == RocketKind.PROTON, VoidClient.fuelType());
                    sprites = plumeSprites;
                    stex = SoftRocketAssets.plumeSpriteTex();
                }
                int[] px = raster.render(asm, curYaw, curPitch, curRoll, curZoom, plasma, tsec, rot,
                        sprites, stex);
                upload(mc, px);
                lastRasterNs = now;
                lastAsmKey = asmKey;
                lastPlasma = plasma;
                sceneDirty = false;
            }
        } else if (texture == null) {
            return;
        }

        int gw = mc.getWindow().getGuiScaledWidth();
        int gh = mc.getWindow().getGuiScaledHeight();
        // 全屏叠在虚空场景之上（640×360 贴图最近邻放大，保持像素颗粒感）
        gfx.blit(TEX_ID, 0, 0, gw, gh, 0.0F, 0.0F, 640, 360, 640, 360);

        // 操作提示 + 实时镜头读数
        var font = mc.font;
        String hint;
        String state;
        if (firstPerson) {
            hint = "舱内第一人称：鼠标环视 / R 回正 / F5 第三人称 ｜ 火箭：WASD 俯仰·偏航 / Z·X 油门 / 空格 分级 / T 聊天";
            state = String.format("舱内视角  偏航 %+03d°  俯仰 %+03d°",
                    Math.round(fpCurYaw), Math.round(fpCurPitch));
        } else {
            hint = "镜头：鼠标拖动环绕 / 滚轮缩放 / R 复位 / F5 第一人称 ｜ 火箭：WASD 俯仰·偏航 / Z·X 油门 / 空格 分级 / T 聊天";
            state = String.format("AZ %03d°  EL %+03d°  ROLL %03d°  ZOOM ×%.2f",
                    (int) (((curYaw % 360.0F) + 360.0F) % 360.0F),
                    (int) Math.round(curPitch),
                    (int) (((curRoll % 360.0F) + 360.0F) % 360.0F),
                    1.0F / Math.max(0.05F, curZoom));
        }
        gfx.fill(6, gh - 19, 6 + font.width(hint) + 8, gh - 5, 0x77101418);
        gfx.drawString(font, hint, 10, gh - 16, 0xFFB8CDEA, false);
        gfx.fill(gw - font.width(state) - 14, 5, gw - 4, 19, 0x77101418);
        gfx.drawString(font, state, gw - font.width(state) - 9, 8, 0xFFFFECAA, false);
        // 时间加速状态（虚空内手动 ,/. 调档 + 程序电脑自动加速；点火中/熄火 5 s 内强制 ×1）
        int wp = VoidClient.warp();
        boolean autoWp = VoidClient.autoWarp();
        String wTxt = "时间加速 ×" + wp + (autoWp ? "（自动）" : "") + "  , / . 调档";
        int ww = font.width(wTxt);
        gfx.fill(gw - ww - 14, 24, gw - 4, 38, 0x77101418);
        gfx.drawString(font, wTxt, gw - ww - 9, 27, wp > 1 ? 0xFFFFD24A : 0xFFB8CDEA, false);
    }

    private static void upload(Minecraft mc, int[] px) {
        if (texture == null || mc.getTextureManager().getTexture(TEX_ID) != texture) {
            DynamicTexture tex = new DynamicTexture(640, 360, true);
            tex.setFilter(false, false); // 最近邻采样
            mc.getTextureManager().register(TEX_ID, tex);
            texture = tex;
        }
        NativeImage img = texture.getPixels();
        if (img == null) {
            return;
        }
        int p = 0;
        for (int y = 0; y < 360; y++) {
            for (int x = 0; x < 640; x++) {
                img.setPixelRGBA(x, y, px[p++]);
            }
        }
        texture.upload();
    }
}
