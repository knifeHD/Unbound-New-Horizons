package me.moltea.newhorizon.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import me.moltea.newhorizon.NewHorizonCore;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * 火星维度（{@code unbound:mars}）3D 天空盒（2026-12-24）——与月球/地球天空盒同一套全屏远场着色体系。
 *
 * <p>天体物理运动（逐帧实算，不写死动画）：</p>
 * <ul>
 *   <li><b>太阳</b>：火星赤道观测者（纬度 0°），火星日 24h（游戏 24000 tick 映射 1 个火星日）；</li>
 *   <li><b>季节/太阳赤纬</b>：火星自转轴倾角 25.19°，按火星年 668.6 sol 推进太阳黄经 Ls（近日点 Ls=251°）；
 *       太阳升落方位与正午高度随季节变化，正午太阳偏向北/南、不会永远直射天顶；</li>
 *   <li><b>天球旋转</b>：星空/银河/地球/火卫全部随火星自转绕天极（赤道观测者天极在地平线正北）旋转；</li>
 *   <li><b>Phobos / Deimos</b>：真实周期（7h39m / 30h18m，换算成火星日比例 0.31034 / 1.22864 sol），
 *       近赤道顺行轨道 → Phobos 西升东落且一天可绕两圈，Deimos 东升西落、越过天空约 2.7 天；
 *       角半径按观测者到轨道实时距离（地平线比天顶远约 1/3）计算，Phobos 天顶约 0.2°、Deimos 约 0.03°
 *       （为屏幕可读性设最小像素下限）；</li>
 *   <li><b>地球</b>：内行星，日心圆轨道（rE=1.0 AU / rM=1.524 AU，周期 365.256 / 686.98 天）实时求地火会合，
 *       得到 ≲41° 的确定性最大离角与正弦式晨昏星交替，并按几何求真实受光相位余弦；
 *       视角大小约 1/d 放大到可辨认的“很小蓝点”，有相位盈亏与蓝白大气边缘；</li>
 *   <li><b>银河/繁星</b>：惯性天球固定银道面，随火星自转升落；火星夜空气稀薄、星点清晰不闪，
 *       可见密集繁星与银河（尘埃消光使近地平线星空逐渐被尘霭压暗）。</li>
 * </ul>
 *
 * <p>大气颜色变化参考 NASA/JPL 火星日落/日出与 Curiosity、Spirit、InSight 校准影像：
 * 白天奶油糖/黄褐色；日出日落太阳周围约 5°~12° 蓝色前向散射辉光、远处暗橙粉；
 * 日落后尘散射造成可延续到太阳落至约 -30° 的漫长暮光；夜间深黑星空。</p>
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, value = Dist.CLIENT)
public final class MarsSkyRenderer {

    private static final ResourceLocation MARS_DIM = ResourceLocation.fromNamespaceAndPath("unbound", "mars");
    private static final ResourceLocation TEX_EARTH_DAY =
            ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "textures/environment/mars_earth_day.png");
    private static final ResourceLocation TEX_EARTH_LIGHTS =
            ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "textures/environment/mars_earth_lights.png");
    private static final ResourceLocation TEX_EARTH_CLOUDS =
            ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "textures/environment/mars_earth_clouds.png");

    // ── 火星/天体物理常数 ────────────────────────────────────────────────
    private static final double MARS_AXIAL_TILT_RAD = Math.toRadians(25.19);
    private static final double MARS_YEAR_SOLS = 668.6;
    private static final double MARS_PERIHELION_LS_RAD = Math.toRadians(251.0);
    /** 火卫轨道周期（以火星日 sol 为单位，物理值 = 小时周期 / 24.6597 h）。 */
    private static final double PHOBOS_PERIOD_SOL = 7.653 / 24.6597;
    private static final double DEIMOS_PERIOD_SOL = 30.298 / 24.6597;
    private static final double MARS_RADIUS_KM = 3389.5;
    private static final double PHOBOS_ORBIT_KM = 9376.0;
    private static final double DEIMOS_ORBIT_KM = 23463.0;
    private static final double PHOBOS_RADIUS_KM = 11.27;
    private static final double DEIMOS_RADIUS_KM = 6.2;
    /** α0：两颗火卫在惯性系中的初始相位（只决定开局位置，不影响动力学）。 */
    private static final double PHOBOS_PHASE0 = 0.65;
    private static final double DEIMOS_PHASE0 = 2.45;

    // ── 地火日心圆轨道模型（只用于地球视方向/相位/距离，偏差 < 数度）──────────
    private static final double AU_R_EARTH = 1.0;
    private static final double AU_R_MARS = 1.524;
    private static final double EARTH_YEAR_DAYS = 365.256;
    private static final double MARS_YEAR_DAYS = 686.98;

    private MarsSkyRenderer() {
    }

    public static boolean isMarsDimension(Minecraft mc) {
        return mc != null && mc.level != null && MARS_DIM.equals(mc.level.dimension().location());
    }

    @SubscribeEvent
    public static void onStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_SKY) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !isMarsDimension(mc)) {
            return;
        }
        ShaderInstance sh = SkyShaders.marsSky();
        if (sh == null) {
            return;
        }
        Camera cam = event.getCamera();
        if (cam == null || cam.getPosition() == null) {
            return;
        }
        Vector3f right = new Vector3f(cam.getLeftVector()).negate().normalize();
        Vector3f up = new Vector3f(cam.getUpVector()).normalize();
        Vector3f fwd = new Vector3f(cam.getLookVector()).normalize();

        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        long dayTime = mc.level.getDayTime();
        double totalTicks = dayTime + partial;
        double days = totalTicks / 24000.0;
        double dayFrac = days - Math.floor(days);

        SkyState st = computeSky(days, dayFrac);

        bindTexture(sh, "EarthDay", TEX_EARTH_DAY);
        bindTexture(sh, "EarthLights", TEX_EARTH_LIGHTS);
        bindTexture(sh, "EarthClouds", TEX_EARTH_CLOUDS);

        float tanHalfFov = (float) Math.tan(Math.toRadians(mc.options.fov().get() * 0.5));
        float aspect = (float) mc.getWindow().getWidth() / Math.max(1.0F, (float) mc.getWindow().getHeight());
        sh.safeGetUniform("TanHalfFov").set(tanHalfFov);
        sh.safeGetUniform("Aspect").set(aspect);
        sh.safeGetUniform("CameraRight").set(right);
        sh.safeGetUniform("CameraUp").set(up);
        sh.safeGetUniform("CameraForward").set(fwd);
        sh.safeGetUniform("SunDir").set((float) st.sunDir[0], (float) st.sunDir[1], (float) st.sunDir[2]);
        sh.safeGetUniform("EarthDir").set((float) st.earthDir[0], (float) st.earthDir[1], (float) st.earthDir[2]);
        sh.safeGetUniform("EarthPhaseCos").set((float) st.earthPhaseCos);
        sh.safeGetUniform("EarthRadius").set((float) st.earthAngRadius);
        sh.safeGetUniform("EarthBright").set(1.0F);
        sh.safeGetUniform("PhobosDir").set((float) st.phobosDir[0], (float) st.phobosDir[1], (float) st.phobosDir[2]);
        sh.safeGetUniform("PhobosRadius").set((float) st.phobosAngRadius);
        sh.safeGetUniform("DeimosDir").set((float) st.deimosDir[0], (float) st.deimosDir[1], (float) st.deimosDir[2]);
        sh.safeGetUniform("DeimosRadius").set((float) st.deimosAngRadius);
        sh.safeGetUniform("PoleAxis").set(0.0F, 0.0F, -1.0F);
        sh.safeGetUniform("StarTheta").set((float) (st.siderealAngle % (Math.PI * 2.0)));
        sh.safeGetUniform("SkyTime").set((float) ((mc.level.getGameTime() + partial) / 20.0));

        drawFullscreen(sh);
    }

    private static void bindTexture(ShaderInstance sh, String sampler, ResourceLocation id) {
        AbstractTexture at = null;
        try {
            at = Minecraft.getInstance().getTextureManager().getTexture(id);
        } catch (Throwable ignored) {
        }
        sh.setSampler(sampler, at);
    }

    private static void drawFullscreen(ShaderInstance shader) {
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableBlend();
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

    /** 某时刻火星天空的几何状态（全部单位向量都在 MC 世界系：+X 东、+Y 天顶、+Z 南）。 */
    public static final class SkyState {
        public double[] sunDir = new double[3];
        public double[] earthDir = new double[3];
        public double earthPhaseCos = 1.0;
        public double earthAngRadius = 0.0015;
        public double[] phobosDir = new double[3];
        public double phobosAngRadius = 0.0019;
        public double[] deimosDir = new double[3];
        public double deimosAngRadius = 0.0008;
        public double siderealAngle = 0.0;
        public double sunDeclRad = 0.0;
        public double elongationRad = 0.0;
        public double earthDistanceAu = 1.0;
    }

    /**
     * 计算火星天空几何（公开静态供离线测试/调试）。
     *
     * @param days    自世界创建起的累计天数（可带小数）
     * @param dayFrac 当前一天内进度（0=日出/06:00，0.25=正午，0.5=日落，0.75=午夜）
     */
    public static SkyState computeSky(double days, double dayFrac) {
        SkyState st = new SkyState();
        // ── 太阳：赤道观测者，火星倾角季节 ───────────────────────────────
        double ls = MARS_PERIHELION_LS_RAD + 2.0 * Math.PI * (days / MARS_YEAR_SOLS);
        double dec = Math.asin(Math.sin(MARS_AXIAL_TILT_RAD) * Math.sin(ls));
        st.sunDeclRad = dec;
        double H = 2.0 * Math.PI * (dayFrac - 0.25); // 正午 H=0，日出 -90°，日落 +90°
        st.siderealAngle = H;
        double cd = Math.cos(dec), sd = Math.sin(dec);
        st.sunDir[0] = -cd * Math.sin(H);
        st.sunDir[1] = cd * Math.cos(H);
        st.sunDir[2] = -sd;

        // ── Phobos / Deimos：近赤道顺行圆轨道，相对太阳时角 ψ = θ - α(t) ──
        double phPsi = H - (2.0 * Math.PI * (days / PHOBOS_PERIOD_SOL) + PHOBOS_PHASE0);
        double dePsi = H - (2.0 * Math.PI * (days / DEIMOS_PERIOD_SOL) + DEIMOS_PHASE0);
        st.phobosDir[0] = -Math.sin(phPsi);
        st.phobosDir[1] = Math.cos(phPsi);
        st.phobosDir[2] = 0.0;
        st.deimosDir[0] = -Math.sin(dePsi);
        st.deimosDir[1] = Math.cos(dePsi);
        st.deimosDir[2] = 0.0;
        // 2026-12-24 用户纠偏：天体用真实视大小（不再人为放大）：Phobos 视半径≈0.065~0.11°、Deimos≈0.014~0.02°
        st.phobosAngRadius = moonAngularRadius(PHOBOS_ORBIT_KM, PHOBOS_RADIUS_KM, Math.cos(phPsi), 0.0);
        st.deimosAngRadius = moonAngularRadius(DEIMOS_ORBIT_KM, DEIMOS_RADIUS_KM, Math.cos(dePsi), 0.0);

        // ── 地球：日心圆轨道 → 地火会合（晨昏星 + 相位）───────────────────
        double thM = 2.0 * Math.PI * (days / MARS_YEAR_DAYS) + 0.30;
        // 初始相位取 θE-θM=300°：开局地球位于东大距附近（昏星，离角约 40°，日落后见于西方天空）；
        // 之后按真实会合周期（约 780 天）在昏星↔晨星↔合之间演化。
        double thE = 2.0 * Math.PI * (days / EARTH_YEAR_DAYS) + 0.30 + Math.toRadians(300.0);
        double mx = AU_R_MARS * Math.cos(thM), my = AU_R_MARS * Math.sin(thM);
        double ex = AU_R_EARTH * Math.cos(thE), ey = AU_R_EARTH * Math.sin(thE);
        double rx = ex - mx, ry = ey - my; // 火星 → 地球（黄道面）
        double sx = -mx, sy = -my;         // 火星 → 太阳
        double dist = Math.max(0.25, Math.hypot(rx, ry));
        st.earthDistanceAu = dist;
        double elong = Math.atan2(sx * ry - sy * rx, sx * rx + sy * ry); // 有符号离角：+ = 地球在太阳以东（昏星）
        st.elongationRad = elong;
        // 东向切向：太阳周日运动的反方向（-dSunDir/dH），投影到与 SunDir 垂直
        double[] east = {-cd * Math.cos(H) * -1.0, -cd * Math.sin(H) * -1.0, 0.0};
        // 上面等价于 (cd*cosH, cd*sinH, 0)；修正符号保证 H 增大（向西）时 east 指向东
        double edot = east[0] * st.sunDir[0] + east[1] * st.sunDir[1] + east[2] * st.sunDir[2];
        east[0] -= edot * st.sunDir[0];
        east[1] -= edot * st.sunDir[1];
        east[2] -= edot * st.sunDir[2];
        double el = Math.sqrt(east[0] * east[0] + east[1] * east[1] + east[2] * east[2]);
        if (el < 1.0E-6) {
            east[0] = 1.0; east[1] = 0.0; east[2] = 0.0; el = 1.0;
        }
        east[0] /= el; east[1] /= el; east[2] /= el;
        double ce = Math.cos(elong), se = Math.sin(elong);
        for (int i = 0; i < 3; i++) {
            st.earthDir[i] = st.sunDir[i] * ce + east[i] * se;
        }
        normalize3(st.earthDir);
        // 相位角 α（太阳-地球-火星）：cosα = (rE² + d² - rM²) / (2 rE d)
        double phaseCos = (AU_R_EARTH * AU_R_EARTH + dist * dist - AU_R_MARS * AU_R_MARS)
                / (2.0 * AU_R_EARTH * dist);
        st.earthPhaseCos = Math.max(-1.0, Math.min(1.0, phaseCos));
        // 视角半径：真实值 R_earth / d（约 4.258e-5/d rad ≈ 0.0015~0.0066°，从火星看地球只是极小亮星点）；
        // 不放大圆面，靠 shader 的小光晕保证可辨认（与地球天空盒真实天体尺寸同一口径）。
        st.earthAngRadius = Math.max(2.5E-5, 4.258E-5 / dist);
        return st;
    }

    private static double moonAngularRadius(double orbitKm, double bodyKm, double cosZenith, double minRad) {
        // 观测者在火星表面：r² = R_orb² + R_mars² - 2 R_orb R_mars cos(天顶角)
        double c = Math.max(-1.0, Math.min(1.0, cosZenith));
        double d2 = orbitKm * orbitKm + MARS_RADIUS_KM * MARS_RADIUS_KM
                - 2.0 * orbitKm * MARS_RADIUS_KM * c;
        double d = Math.sqrt(Math.max(1.0, d2));
        double real = Math.asin(Math.min(0.5, bodyKm / d));
        return minRad > 0.0 ? Math.max(real, minRad) : real;
    }

    private static void normalize3(double[] v) {
        double l = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        if (l > 1.0E-9) {
            v[0] /= l; v[1] /= l; v[2] /= l;
        }
    }
}
