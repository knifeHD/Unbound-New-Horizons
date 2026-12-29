package me.moltea.newhorizon.client.fx;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.client.SkyShaders;
import me.moltea.newhorizon.client.VoidClient;
import me.moltea.newhorizon.rocket.CelestialBodies;
import me.moltea.newhorizon.client.EarthClient;
import me.moltea.newhorizon.client.PlanetMapClient;
import me.moltea.newhorizon.rocket.LunarFlight;
import me.moltea.newhorizon.rocket.VoidDimension;
import net.minecraft.Util;
import net.minecraft.util.Mth;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * 虚空维度三渲二太空场景渲染器（客户端，AFTER_SKY 全屏 pass）。
 *
 * <p>数据只来自星图记录快照 {@link VoidClient}（与主世界实体同一份 {@link LunarFlight} 状态），
 * 不读任何世界实体：</p>
 * <ul>
 *   <li>本地轨道系：径向向外 R、顺行 E（速度在水平面投影）、轨道法向 N = R×E；
 *       着色器内世界方向 (x,y,z) 映射为 (顺行, 径向, 法向) = (z,y,x) → 世界 +Y 即天顶；</li>
 *   <li>地球：下视 -R，角半径 asin(R_earth / r)（随真实轨道高度变化）；</li>
 *   <li>月球：惯性系 (sin θ, 0, cos θ)，θ = 2π·missionTime / 月球周期（与星图相位同一公式）；</li>
 *   <li>太阳：固定惯性方向（三渲二场景光源）；</li>
 *   <li>前景火箭：真实俯仰角（90° 竖直 → 0° 顺行水平）驱动画面倾角，节流阀/点火驱动尾焰。</li>
 * </ul>
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, value = Dist.CLIENT)
public final class VoidSceneRenderer {

    /** 太阳惯性方向（归一化后的常量，三渲二场景光源；行星按它作黄道锚点展开）。 */
    private static final double SUN_X = 0.4165;
    private static final double SUN_Y = 0.2082;
    private static final double SUN_Z = 0.8850;
    /** 月球视觉角半径（弧度，夸张化便于观察相位；真实约 0.0045）。 */
    private static final float MOON_ANG = 0.050F;

    // ── 行星星历（与 StarMapScreen.bodyPos 同一套：圆轨道半径 / 周期 / 初始相位）──
    private static final double AU = CelestialBodies.EARTH.orbitRadius();
    private static final double[] PLANET_R = {
            0.0, CelestialBodies.MERCURY.orbitRadius(), CelestialBodies.VENUS.orbitRadius(),
            0.0, 0.0, CelestialBodies.MARS.orbitRadius(), CelestialBodies.CERES.orbitRadius()};
    private static final double[] PLANET_T = {
            0.0, CelestialBodies.MERCURY.orbitalPeriodDays() * 86400.0,
            CelestialBodies.VENUS.orbitalPeriodDays() * 86400.0, 0.0, 0.0,
            CelestialBodies.MARS.orbitalPeriodDays() * 86400.0,
            CelestialBodies.CERES.orbitalPeriodDays() * 86400.0};
    private static final double[] PLANET_PHASE0 = {0.0, 0.8, 2.3, 0.0, 0.0, 4.1, 5.4};

    // 视觉角半径（夸张保底：真实视直径远小于 1px，放大到可见的迷你星球）
    private static final float SUN_ANG = 0.055F;
    private static final float MER_ANG = 0.042F;
    private static final float VEN_ANG = 0.055F;
    private static final float MAR_ANG = 0.048F;
    private static final float CER_ANG = 0.038F;

    private VoidSceneRenderer() {
    }

    /** 最近一帧世界渲染的投影逆矩阵（含正确 FOV/宽高比），转场桥在 GUI 层重画太空场景时复用。 */
    private static final Matrix4f LAST_INV_PROJ = new Matrix4f();
    private static boolean hasLastInvProj = false;

    @SubscribeEvent
    public static void onStage(RenderLevelStageEvent event) {
        // 每帧记录世界投影逆矩阵（不分维度），供跨维度转场桥在别的维度重画太空场景用
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            try {
                LAST_INV_PROJ.set(event.getProjectionMatrix()).invert();
                hasLastInvProj = true;
            } catch (Throwable ignored) {
            }
        }
        // 驾驶舱视角：空间场景在最末 AFTER_LEVEL 全屏覆盖（遮住虚空世界里玩家的 YSM/原版模型及实体）；
        // EVA 太空行走：改在 AFTER_SKY 画背景，让世界里的火箭/宇航员正常叠在太空上。
        boolean eva = me.moltea.newhorizon.client.VoidEvaClient.isEva();
        RenderLevelStageEvent.Stage want = eva
                ? RenderLevelStageEvent.Stage.AFTER_SKY : RenderLevelStageEvent.Stage.AFTER_LEVEL;
        if (event.getStage() != want) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !VoidDimension.isVoid(mc.level)) {
            return;
        }
        if (!VoidClient.active()) {
            return;
        }
        if (SkyShaders.voidScene() == null) {
            return;
        }
        Camera cam = event.getCamera();
        if (cam == null || cam.getPosition() == null) {
            return;
        }
        Matrix4f invProj;
        try {
            invProj = new Matrix4f(event.getProjectionMatrix()).invert();
        } catch (Exception e) {
            return;
        }
        Vector3f right;
        Vector3f up;
        Vector3f fwd;
        if (eva) {
            // EVA：背景与虚空世界坐标对齐（世界 x=法向、y=径向、z=顺行），用玩家真实相机
            right = new Vector3f(cam.getLeftVector()).negate().normalize();
            up = new Vector3f(cam.getUpVector()).normalize();
            fwd = new Vector3f(cam.getLookVector()).normalize();
        } else {
            // 驾驶舱：KSP 式环绕相机（鼠标只转镜头；火箭按真实飞行姿态旋转），由 VoidRocketView 提供
            float[] cbas = VoidRocketView.cameraBasisForShader();
            right = new Vector3f(cbas[0], cbas[1], cbas[2]);
            up = new Vector3f(cbas[3], cbas[4], cbas[5]);
            fwd = new Vector3f(cbas[6], cbas[7], cbas[8]);
        }
        drawScene(mc, eva, invProj, right, up, fwd, 1.0F, false);
    }

    /**
     * 太空飞行转场桥（跨维度实时画面，不是冻结帧）：在当前画面之上用 alpha 叠加实时太空场景。
     * 进入虚空时把太空场景淡入盖住主世界高空画面；退出虚空后在新区块加载期间继续画太空场景（星野闪动、
     * 行星自转、尾焰跳动、任务时间继续走），区块就绪后由调用方把 alpha 淡到 0 交叉揭幕。
     * 转入期间无论当前维度都会叠加（在虚空里真实渲染也画同一场景，像素一致；叠加层同时遮住加载期的 HUD）。
     */
    public static boolean renderBridge(Minecraft mc, float alpha) {
        if (mc == null || mc.player == null || alpha <= 0.002F) {
            return false;
        }
        if (!VoidClient.active() || !hasLastInvProj) {
            return false;
        }
        if (SkyShaders.voidScene() == null) {
            return false;
        }
        try {
            float[] cbas = VoidRocketView.cameraBasisForShader();
            Vector3f right = new Vector3f(cbas[0], cbas[1], cbas[2]);
            Vector3f up = new Vector3f(cbas[3], cbas[4], cbas[5]);
            Vector3f fwd = new Vector3f(cbas[6], cbas[7], cbas[8]);
            return drawScene(mc, false, LAST_INV_PROJ, right, up, fwd, Mth.clamp(alpha, 0.0F, 1.0F), true);
        } catch (Throwable t) {
            return false;
        }
    }

    private static boolean drawScene(Minecraft mc, boolean eva, Matrix4f invProj, Vector3f right, Vector3f up,
                                     Vector3f fwd, float alpha, boolean bridgeMode) {
        LunarFlight.State s = VoidClient.state();
        ShaderInstance sh = SkyShaders.voidScene();
        if (s == null || sh == null) {
            return false;
        }

        // ── 本地轨道系：R 径向、E 顺行、N 法向 ─────────────────────────────
        double px = s.px(), py = s.py(), pz = s.pz();
        double vx = s.vx(), vy = s.vy(), vz = s.vz();
        double r = Math.sqrt(px * px + py * py + pz * pz);
        if (r < 1.0) {
            return false;
        }
        double rx = px / r, ry = py / r, rz = pz / r;
        double vr = vx * rx + vy * ry + vz * rz;
        double ex = vx - vr * rx, ey = vy - vr * ry, ez = vz - vr * rz;
        double el = Math.sqrt(ex * ex + ey * ey + ez * ez);
        if (el < 1.0E-6) {
            // 退化（几乎无水平速度）：任取一个与 R 正交的方向
            double ax = Math.abs(ry) < 0.9 ? 0.0 : 1.0;
            double ay = Math.abs(ry) < 0.9 ? 1.0 : 0.0;
            double d = ax * rx + ay * ry;
            ex = ax - d * rx;
            ey = ay - d * ry;
            ez = -d * rz;
            el = Math.sqrt(ex * ex + ey * ey + ez * ez);
            if (el < 1.0E-9) {
                return false;
            }
        }
        ex /= el;
        ey /= el;
        ez /= el;
        // N = R × E
        double nx = ry * ez - rz * ey;
        double ny = rz * ex - rx * ez;
        double nz = rx * ey - ry * ex;

        // 太阳惯性方向 → 本地系（所有坐标系通用）
        float sunE = (float) (SUN_X * ex + SUN_Y * ey + SUN_Z * ez);
        float sunR = (float) (SUN_X * rx + SUN_Y * ry + SUN_Z * rz);
        float sunN = (float) (SUN_X * nx + SUN_Y * ny + SUN_Z * nz);

        // 当前飞行所处中心天体：地球段按原星历显示地球 + 月球 + 行星；
        // 抵达段（目标中心系）把目标本体放在天底方向（-径向），角半径随真实高度连续变大
        CelestialBodies.Body cb = LunarFlight.centerFromId(s.centerId());
        boolean targetFrame = cb != CelestialBodies.EARTH;
        float moonE = 0.0F, moonR = -1.0F, moonN = 0.0F;
        float merE = 0.0F, merR = 0.0F, merN = 0.0F;
        float venE = 0.0F, venR = 0.0F, venN = 0.0F;
        float marE = 0.0F, marR = 0.0F, marN = 0.0F;
        float cerE = 0.0F, cerR = 0.0F, cerN = 0.0F;
        float moonAng = 0.0F, merAng = 0.0F, venAng = 0.0F, marAng = 0.0F, cerAng = 0.0F;
        float earthAng = 0.0F;
        if (!targetFrame) {
            // 月球惯性方向 (sin θ, 0, cos θ) → 本地系
            double ma = 2.0 * Math.PI * s.missionTime() / LunarFlight.MOON_PERIOD_S;
            double mx = Math.sin(ma), mz = Math.cos(ma);
            moonE = (float) (mx * ex + mz * ez);
            moonR = (float) (mx * rx + mz * rz);
            moonN = (float) (mx * nx + mz * nz);
            // 行星星历（与 StarMapScreen 同一套）：以 SunDir 为锚点的本地黄道基展开
            double b1l = Math.sqrt(SUN_X * SUN_X + SUN_Y * SUN_Y + SUN_Z * SUN_Z);
            double b1x = SUN_X / b1l, b1y = SUN_Y / b1l, b1z = SUN_Z / b1l;
            double b2x = -b1y * b1x, b2y = 1.0 - b1y * b1y, b2z = -b1y * b1z;
            double b2l = Math.sqrt(b2x * b2x + b2y * b2y + b2z * b2z);
            b2x /= b2l; b2y /= b2l; b2z /= b2l;
            double b3x = b1y * b2z - b1z * b2y;
            double b3y = b1z * b2x - b1x * b2z;
            double b3z = b1x * b2y - b1y * b2x;
            double[] b1 = {b1x, b1y, b1z};
            double[] b2 = {b2x, b2y, b2z};
            double[] b3 = {b3x, b3y, b3z};
            double earthLon = 2.0 * Math.PI * s.missionTime()
                    / (CelestialBodies.EARTH.orbitalPeriodDays() * 86400.0);
            float[] merD = planetDirL(1, s.missionTime(), earthLon, b1, b2, b3);
            float[] venD = planetDirL(2, s.missionTime(), earthLon, b1, b2, b3);
            float[] marD = planetDirL(5, s.missionTime(), earthLon, b1, b2, b3);
            float[] cerD = planetDirL(6, s.missionTime(), earthLon, b1, b2, b3);
            merE = merD[0]; merR = merD[1]; merN = merD[2];
            venE = venD[0]; venR = venD[1]; venN = venD[2];
            marE = marD[0]; marR = marD[1]; marN = marD[2];
            cerE = cerD[0]; cerR = cerD[1]; cerN = cerD[2];
            moonAng = MOON_ANG;
            merAng = MER_ANG;
            venAng = VEN_ANG;
            marAng = MAR_ANG;
            cerAng = CER_ANG;
            earthAng = r > LunarFlight.R_EARTH
                    ? (float) Math.asin(Math.min(1.0, LunarFlight.R_EARTH / r)) : 1.5F;
        } else {
            float tAng = (float) Math.asin(Math.min(1.0, cb.radius() / Math.max(r, 1.0)));
            switch (cb.id()) {
                case "moon" -> { moonE = 0.0F; moonR = -1.0F; moonN = 0.0F; moonAng = tAng; }
                case "mercury" -> { merE = 0.0F; merR = -1.0F; merN = 0.0F; merAng = tAng; }
                case "venus" -> { venE = 0.0F; venR = -1.0F; venN = 0.0F; venAng = tAng; }
                case "mars" -> { marE = 0.0F; marR = -1.0F; marN = 0.0F; marAng = tAng; }
                case "ceres" -> { cerE = 0.0F; cerR = -1.0F; cerN = 0.0F; cerAng = tAng; }
                default -> { }
            }
        }
        float pixelSize = Math.max(2.0F, 2.0F * (float) Math.max(1.0, mc.getWindow().getGuiScale()));
        float screenW = (float) mc.getWindow().getWidth();
        float screenH = (float) mc.getWindow().getHeight();

        sh.safeGetUniform("InvProj").set(invProj);
        sh.safeGetUniform("CameraRight").set(right);
        sh.safeGetUniform("CameraUp").set(up);
        sh.safeGetUniform("CameraForward").set(fwd);
        sh.safeGetUniform("SunDir").set(sunE, sunR, sunN);
        // 本地场景基 (E,R,N) 在惯性系里的三个基向量：着色器用它把星图法线换算回与星图一致的惯性坐标
        sh.safeGetUniform("LocalE").set((float) ex, (float) ey, (float) ez);
        sh.safeGetUniform("LocalR").set((float) rx, (float) ry, (float) rz);
        sh.safeGetUniform("LocalN").set((float) nx, (float) ny, (float) nz);
        sh.safeGetUniform("MoonDir").set(moonE, moonR, moonN);
        sh.safeGetUniform("MerDir").set(merE, merR, merN);
        sh.safeGetUniform("VenDir").set(venE, venR, venN);
        sh.safeGetUniform("MarDir").set(marE, marR, marN);
        sh.safeGetUniform("CerDir").set(cerE, cerR, cerN);
        sh.safeGetUniform("SunAng").set(SUN_ANG);
        sh.safeGetUniform("EarthAng").set(earthAng);
        // 平坦世界（超平坦/平台）：地球整面平原，不画程序化海洋/陆地与夜灯城市
        sh.safeGetUniform("EarthFlat").set(EarthClient.isFlatWorldLike() ? 1.0F : 0.0F);
        sh.safeGetUniform("MoonAng").set(moonAng);
        sh.safeGetUniform("MerAng").set(merAng);
        sh.safeGetUniform("VenAng").set(venAng);
        sh.safeGetUniform("MarAng").set(marAng);
        sh.safeGetUniform("CerAng").set(cerAng);
        sh.safeGetUniform("Time").set((Util.getMillis() % 600000L) / 1000.0F);
        // 实时动态只跟真实任务时间/真实星历走（不加墙钟、不假自转）：停在发射台不会乱滚，与星图/实机位置一致
        sh.safeGetUniform("MissionTime").set((float) s.missionTime());
        sh.safeGetUniform("Throttle").set(VoidClient.throttle() / 100.0F);
        sh.safeGetUniform("Burning").set(VoidClient.burning() ? 1.0F : 0.0F);
        sh.safeGetUniform("PitchDeg").set((float) LunarFlight.statePitchDeg(s));
        sh.safeGetUniform("Kind").set("proton".equalsIgnoreCase(VoidClient.kind()) ? 1.0F : 0.0F);
        // 实机实时三渲二软光栅模型可用时关闭着色器手绘火箭（默认）；资源缺失才回退为 1。
        // 舱内第一人称永远关闭兜底火箭（由舱内模型接管，避免镜头里出现整箭手绘火箭）。
        boolean modelOk = bridgeMode
                ? VoidRocketView.modelAvailableIgnoringDimension() : VoidRocketView.modelAvailable();
        sh.safeGetUniform("ShowRocket").set(
                (!VoidRocketView.isFirstPerson() && !modelOk) ? 1.0F : 0.0F);
        sh.safeGetUniform("Plasma").set((float) VoidClient.reentryPlasma());
        sh.safeGetUniform("PixelSize").set(pixelSize);
        sh.safeGetUniform("ScreenSize").set(screenW, screenH);

        // 真实种子/真实群系行星贴图：地球/月球/水星/金星/火星/谷神星（缺失时着色器自动退回程序化）
        bindPlanetMap(sh, "TexEarth", "earth", "HasEarth");
        bindPlanetMap(sh, "TexMoon", "moon", "HasMoon");
        bindPlanetMap(sh, "TexMer", "mercury", "HasMer");
        bindPlanetMap(sh, "TexVen", "venus", "HasVen");
        bindPlanetMap(sh, "TexMar", "mars", "HasMar");
        bindPlanetMap(sh, "TexCer", "ceres", "HasCer");
        // 群系基色表（小色表，非地图成品）+ 各天体真实高度坡度系数：着色器每帧现算群系色×高度明暗×云层
        net.minecraft.resources.ResourceLocation pal = PlanetMapClient.paletteTexture();
        net.minecraft.client.renderer.texture.AbstractTexture palAt = null;
        if (pal != null) {
            try {
                palAt = Minecraft.getInstance().getTextureManager().getTexture(pal);
            } catch (Throwable ignored) {
            }
        }
        sh.setSampler("PalAll", palAt);
        sh.safeGetUniform("GainEarth").set(PlanetMapClient.reliefGain("earth"));
        sh.safeGetUniform("GainMoon").set(PlanetMapClient.reliefGain("moon"));
        sh.safeGetUniform("GainMer").set(PlanetMapClient.reliefGain("mercury"));
        sh.safeGetUniform("GainVen").set(PlanetMapClient.reliefGain("venus"));
        sh.safeGetUniform("GainMar").set(PlanetMapClient.reliefGain("mars"));
        sh.safeGetUniform("GainCer").set(PlanetMapClient.reliefGain("ceres"));

        sh.safeGetUniform("NsFade").set(alpha);
        drawFullscreen(sh, alpha);
        return true;
    }

    /**
     * 行星按星图同一套星历求「相对地球的地心方向」，再映射到虚空本地轨道系 (E, R, N)。
     *
     * <p>与 StarMapScreen 同一套圆轨道星历（半径/周期/初始相位），取行星日心黄经 − 地球日心黄经 = Δlon，
     * 在虚空本地黄道系里沿「过太阳方向 SunDir 的黄道大圆」按 Δlon 展开：
     * b1 = SunDir，b2 = 天顶在垂直 SunDir 平面上的投影，b3 = b1×b2；方向 = b1·cosΔ + b3·sinΔ。
     * 这样行星绕太阳的相位/次序与星图顶视完全一致（内行星在东侧/西侧大距附近），且相位角合适，
     * 不会像真实地心位置那样在发射当期全挤在太阳背面只剩黑面；受光仍由 SunDir 统一决定。</p>
     */
    private static float[] planetDirL(int idx, double t, double earthLon, double[] b1, double[] b2, double[] b3) {
        // 与星图一致的轨道相位：行星日心黄经 − 地球日心黄经 = Δlon
        double lon = 2.0 * Math.PI * t / PLANET_T[idx] + PLANET_PHASE0[idx];
        double dlon = lon - earthLon;
        double c1 = Math.cos(dlon); // 沿太阳方向分量
        double c3 = Math.sin(dlon); // 黄道切向分量
        double x = b1[0] * c1 + b3[0] * c3;
        double y = b1[1] * c1 + b3[1] * c3;
        double z = b1[2] * c1 + b3[2] * c3;
        double l = Math.sqrt(x * x + y * y + z * z);
        return new float[]{(float) (x / l), (float) (y / l), (float) (z / l)};
    }

    private static void bindPlanetMap(ShaderInstance sh, String sampler, String bodyId, String hasUniform) {
        net.minecraft.resources.ResourceLocation tex = PlanetMapClient.textureId(bodyId);
        net.minecraft.client.renderer.texture.AbstractTexture at = null;
        if (tex != null) {
            try {
                at = Minecraft.getInstance().getTextureManager().getTexture(tex);
            } catch (Throwable ignored) {
            }
        }
        // 必须通过 ShaderInstance.setSampler 绑定：ShaderInstance.apply() 才会把 sampler uniform 指向
        // 对应的纹理单元并绑定该 AbstractTexture；只调 RenderSystem.setShaderTexture 时所有 sampler
        // 都落到 0 号单元（/上一张图集）→ 全屏彩色噪点。
        sh.setSampler(sampler, at);
        sh.safeGetUniform(hasUniform).set(at != null ? 1.0F : 0.0F);
    }

    private static void drawFullscreen(ShaderInstance shader, float alpha) {
        boolean translucent = alpha < 0.999F;
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        if (translucent) {
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
        } else {
            RenderSystem.disableBlend();
        }
        RenderSystem.setShader(() -> shader);
        Matrix4f identity = new Matrix4f();
        BufferBuilder buf = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        buf.addVertex(identity, -1.0F, -1.0F, 0.0F).setUv(0.0F, 0.0F);
        buf.addVertex(identity, 1.0F, -1.0F, 0.0F).setUv(1.0F, 0.0F);
        buf.addVertex(identity, 1.0F, 1.0F, 0.0F).setUv(1.0F, 1.0F);
        buf.addVertex(identity, -1.0F, 1.0F, 0.0F).setUv(0.0F, 1.0F);
        BufferUploader.drawWithShader(buf.buildOrThrow());
        RenderSystem.enableBlend();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
    }
}
