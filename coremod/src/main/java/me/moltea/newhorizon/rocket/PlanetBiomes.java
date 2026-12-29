package me.moltea.newhorizon.rocket;

/**
 * 天体表面「种子 + 球面坐标」程序化群系 / 地貌（纯 Java，不依赖 Minecraft）。
 *
 * <p>与虚空场景着色器 {@code nh_void_scene.fsh} 的 {@code earthColor / planetColor} 同一套
 * 3D 值噪声（{@code hash31 / vnoise3 / fbm3 / craters}）：按天体固定种子偏移 + 球面坐标推演
 * 海拔/湿度/温度（地球 12 种群系；火星峡谷极冠；月球/水星/谷神星环形山；金星云带），
 * 星图行星、星下点 / 落点群系读数共用这一份结果，与虚空实时画面同一颗星球。</p>
 *
 * <p>每颗天体首次使用时烘焙 72×144 经纬表（一次，约 1ms 级），之后按
 * {@code rotAxis(spin·MissionTime)} 旋转采样球面固定坐标 → O(1) 查表，星图放大到
 * 满屏也不会因逐像素 fBm 卡顿。地球物理约定：自转轴 +Y、发射台为经度 0，
 * 地面固连坐标 = 惯性方向绕 Y 轴转 {@code -Ω·t}（与 {@link LunarFlight#lonDeg()} 一致）。</p>
 */
public final class PlanetBiomes {

    public static final int SUN = 0, MERCURY = 1, VENUS = 2, EARTH = 3, MOON = 4, MARS = 5, CERES = 6;

    private PlanetBiomes() {
    }

    // ── 群系 id（按天体分表；名称数组见 name 查询）──────────────────────────
    // 地球
    public static final int E_DEEP = 0, E_SHALLOW = 1, E_SEAICE = 2, E_DESERT = 3, E_DRY_STEPPE = 4,
            E_GRASS = 5, E_FOREST = 6, E_JUNGLE = 7, E_TUNDRA = 8, E_SNOW = 9, E_ALPINE_ROCK = 10,
            E_SNOW_PEAK = 11;
    private static final String[] EARTH_NAMES = {
            "深海", "浅海", "海冰", "沙漠", "干草原", "草原", "森林", "雨林", "苔原", "雪原", "高山岩地", "雪峰"};
    /** 客户端真实种子地形贴图（EarthClient）分类出的群系名，额外放在 12..。 */
    public static final int E_MAP_DEEP = 12, E_MAP_SHALLOW = 13, E_MAP_DESERT = 14, E_MAP_BEACH = 15,
            E_MAP_BADLANDS = 16, E_MAP_SNOW = 17, E_MAP_STONE = 18, E_MAP_SWAMP = 19, E_MAP_FOREST = 20,
            E_MAP_PLAINS = 21, E_MAP_LAND = 22;
    private static final String[] EARTH_ALL_NAMES = {
            "深海", "浅海", "海冰", "沙漠", "干草原", "草原", "森林", "雨林", "苔原", "雪原", "高山岩地", "雪峰",
            "深海", "浅海", "沙漠", "沙滩", "恶地", "雪原", "石山", "沼泽", "森林", "平原", "陆地"};

    // 水星
    private static final String[] MERCURY_NAMES = {"灰褐平原", "亮灰高地", "环形山坑底", "环形山亮缘"};
    // 金星
    private static final String[] VENUS_NAMES = {"橙褐云带", "金黄云带", "亮云顶"};
    // 月球
    private static final String[] MOON_NAMES = {"暗月海", "亮高地", "环形山坑底", "环形山亮缘"};
    // 火星
    private static final String[] MARS_NAMES = {"锈红沙原", "锈红高地", "暗玄武岩", "水手峡谷", "极缘霜盖", "极冠冰盖"};
    // 谷神星
    private static final String[] CERES_NAMES = {"碳质平原", "亮灰高地", "环形山坑底", "环形山亮缘", "亮盐斑"};

    private static final String[][] BODY_NAMES = {
            {"光球米粒", "亮米粒", "黑子"}, MERCURY_NAMES, VENUS_NAMES, EARTH_NAMES,
            MOON_NAMES, MARS_NAMES, CERES_NAMES};

    // ── 自转轴 / 自转速率（与着色器 planetColor 同量级；地球为物理自转 -Ω）────
    private static final double[][] AXIS = new double[7][];
    private static final double[] SPIN = new double[7];
    private static final double[][] BE1 = new double[7][];
    private static final double[][] BE2 = new double[7][];

    static {
        AXIS[EARTH] = new double[]{0.0, 1.0, 0.0};
        // 2026-12-23 定稿：实时动态必须与真实世界/玩家位置一致——地球用真实物理自转 −Ω（与 LunarFlight.lonDeg
        // 和主世界维度落点映射一致，停在发射台不滚动）；其余星球在飞行/落点坐标系里本身就是固连坐标
        // （lonDeg=atan2(px,pz)），不能再叠视觉假自转，否则地图会与实机所在群系对不上。
        SPIN[EARTH] = -LunarFlight.OMEGA_EARTH;
        BE1[EARTH] = new double[]{0.0, 0.0, 1.0}; // z → 经度 0 指向 +Z（发射台天顶）
        BE2[EARTH] = new double[]{1.0, 0.0, 0.0}; // x → 东

        // 真实物理自转：渲染绕轴滚动的角速度 = −Ω天体（地面经度 = 惯性经度 − Ω·t）。
        // 月球潮汐锁定（Ω=轨道平均角速度 2π/27.321661 d），金星逆行（Ω<0），其余按真实自转周期。
        setAxis(MERCURY, 0.05, 0.10, -spinRadS(CelestialBodies.MERCURY));
        setAxis(VENUS, 3.05, 0.15, -spinRadS(CelestialBodies.VENUS));
        setAxis(MOON, 0.10, -0.08, -spinRadS(CelestialBodies.MOON));
        setAxis(MARS, 0.44, 0.12, -spinRadS(CelestialBodies.MARS));
        setAxis(CERES, 0.20, -0.10, -spinRadS(CelestialBodies.CERES));
    }

    /**
     * 天体物理自转角速度 Ω（rad/s，绕 +Y；正 = 顺行/与公转同向，负 = 逆行）。
     * 与真实自转周期一致：地球 86164.1 s、月球 27.321661 d（潮汐锁定）、水星 58.646 d、
     * 金星 −243.025 d、火星 88642.7 s、谷神星 9.074 h，外行星/卫星按各自自转周期近似。
     * <b>同一个 Ω 同时用于：星图/虚空贴图采样自转、LunarFlight.lonDeg 落点经度换算</b> →
     * 玩家/火箭下方永远就是该天体此刻的真实地面，多人联机里每个玩家读自己的任务时间即一致。
     */
    public static double spinRadS(CelestialBodies.Body b) {
        if (b == null) {
            return 0.0;
        }
        return switch (b.id()) {
            case "earth" -> LunarFlight.OMEGA_EARTH;
            case "moon" -> 2.0 * Math.PI / (27.321661 * 86_400.0);
            case "mercury" -> 2.0 * Math.PI / (58.646 * 86_400.0);
            case "venus" -> -2.0 * Math.PI / (243.025 * 86_400.0);
            case "mars" -> 2.0 * Math.PI / 88_642.7;
            case "ceres" -> 2.0 * Math.PI / 32_666.0;
            case "jupiter" -> 2.0 * Math.PI / (9.925 * 3_600.0);
            case "io" -> 2.0 * Math.PI / (1.769138 * 86_400.0);
            case "europa" -> 2.0 * Math.PI / (3.551181 * 86_400.0);
            case "saturn" -> 2.0 * Math.PI / (10.7 * 3_600.0);
            case "enceladus" -> 2.0 * Math.PI / (1.370218 * 86_400.0);
            case "titan" -> 2.0 * Math.PI / (15.945 * 86_400.0);
            case "uranus" -> 2.0 * Math.PI / (17.24 * 3_600.0);
            case "miranda" -> 2.0 * Math.PI / (1.413479 * 86_400.0);
            case "neptune" -> 2.0 * Math.PI / (16.11 * 3_600.0);
            case "triton" -> -2.0 * Math.PI / (5.876854 * 86_400.0);
            case "pluto" -> 2.0 * Math.PI / (6.38723 * 86_400.0);
            case "charon" -> 2.0 * Math.PI / (6.38723 * 86_400.0);
            default -> 0.0;
        };
    }

    private static void setAxis(int idx, double tilt, double zTilt, double rate) {
        double sx = Math.sin(tilt), cy = Math.cos(tilt);
        double[] a = norm(sx, cy, zTilt);
        AXIS[idx] = a;
        SPIN[idx] = rate;
        double[] tang = Math.abs(a[1]) < 0.9 ? new double[]{0.0, 1.0, 0.0} : new double[]{1.0, 0.0, 0.0};
        double[] cr = cross(a, tang);
        double[] e1 = norm(cr[0], cr[1], cr[2]);
        BE1[idx] = e1;
        BE2[idx] = cross(a, e1);
    }

    // ── 噪声（逐式镜像着色器）──────────────────────────────────────────────

    private static double fract(double x) {
        return x - Math.floor(x);
    }

    private static double hash31(double x, double y, double z) {
        double px = fract(x * 0.1031), py = fract(y * 0.1031), pz = fract(z * 0.1031);
        double d = px * (py + 33.33) + py * (pz + 33.33) + pz * (px + 33.33);
        px += d;
        py += d;
        pz += d;
        return fract((px + py) * pz);
    }

    private static double vnoise3(double x, double y, double z) {
        double ix = Math.floor(x), iy = Math.floor(y), iz = Math.floor(z);
        double fx = x - ix, fy = y - iy, fz = z - iz;
        fx = fx * fx * (3.0 - 2.0 * fx);
        fy = fy * fy * (3.0 - 2.0 * fy);
        fz = fz * fz * (3.0 - 2.0 * fz);
        double n000 = hash31(ix, iy, iz);
        double n100 = hash31(ix + 1, iy, iz);
        double n010 = hash31(ix, iy + 1, iz);
        double n110 = hash31(ix + 1, iy + 1, iz);
        double n001 = hash31(ix, iy, iz + 1);
        double n101 = hash31(ix + 1, iy, iz + 1);
        double n011 = hash31(ix, iy + 1, iz + 1);
        double n111 = hash31(ix + 1, iy + 1, iz + 1);
        double a = lerp(lerp(n000, n100, fx), lerp(n010, n110, fx), fy);
        double b = lerp(lerp(n001, n101, fx), lerp(n011, n111, fx), fy);
        return lerp(a, b, fz);
    }

    private static double fbm3(double x, double y, double z, int oct) {
        double s = 0.0, a = 0.5, sum = 0.0;
        for (int i = 0; i < oct; i++) {
            s += a * vnoise3(x, y, z);
            sum += a;
            x = x * 2.07 + 13.7;
            y = y * 2.07 + 7.1;
            z = z * 2.07 + 5.3;
            a *= 0.5;
        }
        return s / sum;
    }

    /** 环形山：返回 {坑底暗化, 坑缘亮化}（各 0/1，硬边）。 */
    private static double[] craters(double px, double py, double pz, double seed) {
        double gx = px * 6.0, gy = py * 6.0, gz = pz * 6.0;
        double cx = Math.floor(gx), cy = Math.floor(gy), cz = Math.floor(gz);
        double fx = gx - cx, fy = gy - cy, fz = gz - cz;
        double r1 = hash31(cx + seed, cy + seed, cz + seed);
        if (r1 > 0.42) {
            double ox = 0.30 + 0.40 * hash31(cx + seed + 1.7, cy + seed + 1.7, cz + seed + 1.7);
            double oy = 0.30 + 0.40 * hash31(cx + seed + 4.3, cy + seed + 4.3, cz + seed + 4.3);
            double oz = 0.30 + 0.40 * hash31(cx + seed + 9.1, cy + seed + 9.1, cz + seed + 9.1);
            double rad = 0.14 + 0.16 * hash31(cx + seed + 2.9, cy + seed + 2.9, cz + seed + 2.9);
            double dx = fx - ox, dy = fy - oy, dz = fz - oz;
            double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (d < rad) {
                return d < rad * 0.62 ? new double[]{1.0, 0.0} : new double[]{0.0, 1.0};
            }
        }
        return new double[]{0.0, 0.0};
    }

    // ── 向量工具 ────────────────────────────────────────────────────────────

    private static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }

    private static double clamp(double v, double a, double b) {
        return v < a ? a : Math.min(v, b);
    }

    private static double[] norm(double x, double y, double z) {
        double l = Math.sqrt(x * x + y * y + z * z);
        return new double[]{x / l, y / l, z / l};
    }

    private static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    private static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    /** 绕单位轴 k 旋转角 a（与着色器 rotAxis 相同：右手系）。 */
    private static double[] rotAxis(double x, double y, double z, double[] k, double a) {
        double c = Math.cos(a), s = Math.sin(a);
        double kv = k[0] * x + k[1] * y + k[2] * z;
        double cx = k[1] * z - k[2] * y;
        double cy = k[2] * x - k[0] * z;
        double cz = k[0] * y - k[1] * x;
        double omc = 1.0 - c;
        return new double[]{
                x * c + cx * s + k[0] * kv * omc,
                y * c + cy * s + k[1] * kv * omc,
                z * c + cz * s + k[2] * kv * omc};
    }

    private static double[] dirFromLatLon(int idx, double lat, double lon) {
        double[] ax = AXIS[idx], e1 = BE1[idx], e2 = BE2[idx];
        double cl = Math.cos(lat), sl = Math.sin(lat);
        double c = Math.cos(lon), s = Math.sin(lon);
        return new double[]{
                ax[0] * sl + (e1[0] * c + e2[0] * s) * cl,
                ax[1] * sl + (e1[1] * c + e2[1] * s) * cl,
                ax[2] * sl + (e1[2] * c + e2[2] * s) * cl};
    }

    // ── 表面烘焙表（72×144 经纬格：反照率 + 群系 id）────────────────────────

    private static final int LATN = 72, LONN = 144;
    private static final float[][] TAB_R = new float[7][];
    private static final float[][] TAB_G = new float[7][];
    private static final float[][] TAB_B = new float[7][];
    private static final byte[][] TAB_BIO = new byte[7][];

    /** 一行：alb（0..1）+ 群系 id。 */
    private static final class Ev {
        double r, g, b;
        int bio;
    }

    private static final ThreadLocal<Ev> EV = ThreadLocal.withInitial(Ev::new);

    private static synchronized void ensure(int idx) {
        if (idx <= 0 || idx >= 7 || TAB_R[idx] != null) {
            return;
        }
        float[] tr = new float[LATN * LONN], tg = new float[LATN * LONN], tb = new float[LATN * LONN];
        byte[] bi = new byte[LATN * LONN];
        Ev e = new Ev();
        for (int i = 0; i < LATN; i++) {
            double lat = -Math.PI * 0.5 + (i + 0.5) * Math.PI / LATN;
            for (int j = 0; j < LONN; j++) {
                double lon = -Math.PI + (j + 0.5) * (2.0 * Math.PI) / LONN;
                double[] v = dirFromLatLon(idx, lat, lon);
                eval(idx, v, lat, 0.0, e);
                int k = i * LONN + j;
                tr[k] = (float) e.r;
                tg[k] = (float) e.g;
                tb[k] = (float) e.b;
                bi[k] = (byte) e.bio;
            }
        }
        TAB_BIO[idx] = bi;
        TAB_B[idx] = tb;
        TAB_G[idx] = tg;
        TAB_R[idx] = tr;
    }

    /** 把世界方向转到天体固定坐标并取格索引。 */
    private static int cellOf(int idx, double wx, double wy, double wz, double t) {
        double[] g = rotAxis(wx, wy, wz, AXIS[idx], SPIN[idx] * t);
        double lat = Math.asin(clamp(dot(g, AXIS[idx]), -1.0, 1.0));
        double lon = Math.atan2(dot(g, BE2[idx]), dot(g, BE1[idx]));
        int i = (int) Math.floor((lat + Math.PI * 0.5) / Math.PI * LATN);
        if (i < 0) i = 0;
        if (i >= LATN) i = LATN - 1;
        int j = (int) Math.floor((lon + Math.PI) / (2.0 * Math.PI) * LONN);
        j = ((j % LONN) + LONN) % LONN;
        return i * LONN + j;
    }

    // 三档赛璐璐明暗的附加色（与着色器 celLight / earthColor 保持一致）
    private static final double[][] MID_TINT = {
            {0, 0, 0},
            {0.020, 0.018, 0.018}, // 水星
            {0.040, 0.028, 0.012}, // 金星
            {0.020, 0.040, 0.090}, // 地球
            {0.020, 0.030, 0.050}, // 月球
            {0.030, 0.018, 0.014}, // 火星
            {0.020, 0.020, 0.022}}; // 谷神星
    private static final double[][] NIGHT_TINT = {
            {0, 0, 0},
            {0.022, 0.020, 0.022},
            {0.030, 0.020, 0.010},
            {0.008, 0.016, 0.040},
            {0.045, 0.060, 0.105},
            {0.035, 0.020, 0.016},
            {0.024, 0.024, 0.028}};
    private static final double[] DARK_FACTOR = {0.0, 0.20, 0.20, 0.12, 0.20, 0.20, 0.20};

    /**
     * 天体表面某方向的赛璐璐着色（ARGB）。band：0 受光 / 1 中间 / 2 背光（星图按光照方向分档）。
     * 注意：地球的「真实种子地图覆盖区」由客户端 EarthClient 另行优先采样，本函数只做程序化种子群系。
     */
    public static int color(int idx, double wx, double wy, double wz, double t, int band) {
        if (idx <= 0 || idx >= 7) {
            return 0xFF302820;
        }
        ensure(idx);
        int k = cellOf(idx, wx, wy, wz, t);
        double r = TAB_R[idx][k], g = TAB_G[idx][k], b = TAB_B[idx][k];
        if (band == 1) {
            r = r * 0.56 + MID_TINT[idx][0];
            g = g * 0.56 + MID_TINT[idx][1];
            b = b * 0.56 + MID_TINT[idx][2];
        } else if (band >= 2) {
            r = r * DARK_FACTOR[idx] + NIGHT_TINT[idx][0];
            g = g * DARK_FACTOR[idx] + NIGHT_TINT[idx][1];
            b = b * DARK_FACTOR[idx] + NIGHT_TINT[idx][2];
        }
        return 0xFF000000 | (c255(r) << 16) | (c255(g) << 8) | c255(b);
    }

    private static int c255(double v) {
        int n = (int) Math.round(v * 255.0);
        return n < 0 ? 0 : Math.min(255, n);
    }

    /** 世界惯性方向 → 天体固连单位向量（绕 +Y 轴按该天体真实物理自转 −Ω 实时旋转；星图/虚空/落点同公式）。 */
    public static double[] fixedDir(int idx, double wx, double wy, double wz, double t) {
        double rate;
        if (idx >= 0 && idx < 7) {
            rate = SPIN[idx];
        } else if (idx < SolarEphemeris.BODIES.length) {
            rate = -spinRadS(SolarEphemeris.BODIES[idx]);
        } else {
            rate = 0.0;
        }
        return rotAxis(wx, wy, wz, new double[]{0.0, 1.0, 0.0}, rate * t);
    }

    /** 世界惯性方向 → 天体固连经纬（弧度 {lat, lon}）；与 PlanetDefs 落点映射同口径（纬度 asin(Y)、经度 atan2(X,Z)）。 */
    public static double[] fixedLatLon(int idx, double wx, double wy, double wz, double t) {
        double[] g = fixedDir(idx, wx, wy, wz, t);
        return new double[]{Math.asin(clamp(g[1], -1.0, 1.0)), Math.atan2(g[0], g[2])};
    }

    /**
     * 实时动态云层/尘暴密度（0..1，每帧由天体固连坐标 + 任务时间实时计算；与着色器 weatherLayer 逐式一致）：
     * 地球白云、金星硫酸云、火星尘暴；水星/月球/谷神星无大气返回 0。
     */
    public static double cloudDensity(int idx, double bx, double by, double bz, double t) {
        if (idx == EARTH) {
            double n = fbm3(bx * 3.0 + t * 0.050, by * 3.0, bz * 3.0 + t * 0.025, 4);
            return clamp((n - 0.53) / 0.08, 0.0, 1.0) * 0.80;
        }
        if (idx == VENUS) {
            double n = fbm3(bx * 2.6 + t * 0.035, by * 2.6 + t * 0.010, bz * 2.6, 4);
            return clamp((n - 0.45) / 0.12, 0.0, 1.0) * 0.62;
        }
        if (idx == MARS) {
            double n = fbm3(bx * 2.8 + t * 0.040, by * 2.8, bz * 2.8 + t * 0.018, 4);
            return clamp((n - 0.58) / 0.12, 0.0, 1.0) * 0.55;
        }
        return 0.0;
    }

    /** 云层/尘暴颜色（与着色器 weatherLayer 同色值）。 */
    public static double[] cloudColor(int idx) {
        if (idx == EARTH) {
            return new double[]{0.94, 0.96, 0.99};
        }
        if (idx == VENUS) {
            return new double[]{0.96, 0.88, 0.66};
        }
        if (idx == MARS) {
            return new double[]{0.86, 0.63, 0.43};
        }
        return null;
    }

    /** 三渲二 3 档明暗着色（真实群系贴图/程序化群系共用同一口径）。 */
    public static int shade(int idx, int r, int g, int b, int band) {
        double rr = r / 255.0, gg = g / 255.0, bb = b / 255.0;
        if (idx > 0 && idx < 7) {
            if (band == 1) {
                rr = rr * 0.56 + MID_TINT[idx][0];
                gg = gg * 0.56 + MID_TINT[idx][1];
                bb = bb * 0.56 + MID_TINT[idx][2];
            } else if (band >= 2) {
                rr = rr * DARK_FACTOR[idx] + NIGHT_TINT[idx][0];
                gg = gg * DARK_FACTOR[idx] + NIGHT_TINT[idx][1];
                bb = bb * DARK_FACTOR[idx] + NIGHT_TINT[idx][2];
            }
        } else {
            if (band == 1) {
                rr = rr * 0.56 + 0.02;
                gg = gg * 0.56 + 0.02;
                bb = bb * 0.56 + 0.025;
            } else if (band >= 2) {
                rr = rr * 0.20 + 0.02;
                gg = gg * 0.20 + 0.022;
                bb = bb * 0.20 + 0.028;
            }
        }
        return 0xFF000000 | (c255(rr) << 16) | (c255(gg) << 8) | c255(bb);
    }

    /** 天体表面某方向的群系名（星图画面上任意点）。 */
    public static String biomeName(int idx, double wx, double wy, double wz, double t) {
        if (idx <= 0 || idx >= 7) {
            return "";
        }
        ensure(idx);
        return nameOf(idx, TAB_BIO[idx][cellOf(idx, wx, wy, wz, t)] & 0xFF);
    }

    /** 地球星下点/落点（地面固连经纬，度）对应的程序化种子群系名（不在真实地图覆盖区时用）。 */
    public static String earthBiomeAtLatLon(double latDeg, double lonDeg) {
        double lat = Math.toRadians(latDeg), lon = Math.toRadians(lonDeg);
        // 地面固连方向：x=coslat·sinlon（东）, y=sinlat（北）, z=coslat·coslon（天顶）→ bp 直接用于采样
        double[] bp = {Math.cos(lat) * Math.sin(lon), Math.sin(lat), Math.cos(lat) * Math.cos(lon)};
        Ev e = EV.get();
        evalEarth(bp, e);
        return nameOf(EARTH, e.bio);
    }

    public static String nameOf(int idx, int bio) {
        if (idx == EARTH) {
            return bio >= 0 && bio < EARTH_ALL_NAMES.length ? EARTH_ALL_NAMES[bio] : "陆地";
        }
        String[] names = BODY_NAMES[idx];
        return bio >= 0 && bio < names.length ? names[bio] : "";
    }

    // ── 各天体反照率 / 群系（镜像着色器）────────────────────────────────────

    private static void eval(int idx, double[] v, double lat, double t, Ev e) {
        switch (idx) {
            case EARTH -> evalEarth(v, e);
            case MERCURY -> evalMercury(v, e);
            case VENUS -> evalVenus(v, e, t);
            case MOON -> evalMoon(v, e);
            case MARS -> evalMars(v, lat, e);
            case CERES -> evalCeres(v, e);
            default -> {
                e.r = e.g = e.b = 0.5;
                e.bio = 0;
            }
        }
    }

    /** 地球：海拔/湿度/温度 → 12 种群系（同 earthColor，不含云与夜灯）。 */
    private static void evalEarth(double[] bp, Ev e) {
        double x = bp[0], y = bp[1], z = bp[2];
        double lat = Math.asin(clamp(y, -1.0, 1.0));
        double elev = fbm3(x * 1.85 + 11.3, y * 1.85 + 4.7, z * 1.85 + 7.9, 4);
        double moist = fbm3(x * 3.1 + 31.0, y * 3.1 + 8.0, z * 3.1 + 17.0, 3);
        double tmpN = vnoise3(x * 2.2 + 5.0, y * 2.2 + 2.0, z * 2.2 + 9.0);
        double temp = 1.0 - Math.abs(lat) / 1.5708 + (tmpN - 0.5) * 0.22;
        double sea = 0.515;
        if (elev <= sea) {
            double deep = clamp((sea - elev) / 0.22, 0.0, 1.0);
            if (temp < 0.16) {
                e.r = 0.70; e.g = 0.80; e.b = 0.88;
                e.bio = E_SEAICE;
            } else if (deep > 0.42) {
                e.r = 0.035; e.g = 0.155; e.b = 0.42;
                e.bio = E_DEEP;
            } else {
                e.r = 0.11; e.g = 0.36; e.b = 0.62;
                e.bio = E_SHALLOW;
            }
        } else {
            double h = clamp((elev - sea) / 0.32, 0.0, 1.0);
            temp -= h * 0.32;
            if (temp < 0.14) {
                e.r = 0.87; e.g = 0.91; e.b = 0.94;
                e.bio = E_SNOW;
            } else if (temp < 0.30) {
                e.r = 0.40; e.g = 0.44; e.b = 0.42;
                e.bio = E_TUNDRA;
            } else if (moist < 0.32) {
                if (temp > 0.52) {
                    e.r = 0.78; e.g = 0.63; e.b = 0.35;
                    e.bio = E_DESERT;
                } else {
                    e.r = 0.58; e.g = 0.52; e.b = 0.32;
                    e.bio = E_DRY_STEPPE;
                }
            } else if (moist < 0.45) {
                e.r = 0.40; e.g = 0.56; e.b = 0.25;
                e.bio = E_GRASS;
            } else if (moist < 0.60) {
                e.r = 0.17; e.g = 0.42; e.b = 0.19;
                e.bio = E_FOREST;
            } else {
                e.r = 0.075; e.g = 0.30; e.b = 0.16;
                e.bio = E_JUNGLE;
            }
            if (h > 0.62) {
                e.r = lerp(e.r, 0.45, 0.80);
                e.g = lerp(e.g, 0.42, 0.80);
                e.b = lerp(e.b, 0.39, 0.80);
                e.bio = E_ALPINE_ROCK;
            }
            if (h > 0.86) {
                e.r = 0.88; e.g = 0.92; e.b = 0.95;
                e.bio = E_SNOW_PEAK;
            }
        }
    }

    private static void evalMercury(double[] v, Ev e) {
        double x = v[0], y = v[1], z = v[2];
        double h = fbm3(x * 1.9 + 2.3, y * 1.9 + 8.1, z * 1.9 + 4.2, 4);
        double tone = fbm3(x * 3.4 + 14.0, y * 3.4 + 2.0, z * 3.4 + 6.0, 3);
        if (h > 0.47) {
            e.r = 0.62; e.g = 0.56; e.b = 0.49;
            e.bio = 1;
        } else {
            e.r = 0.36; e.g = 0.32; e.b = 0.29;
            e.bio = 0;
        }
        if (tone > 0.56) {
            e.r = lerp(e.r, 0.46, 0.55);
            e.g = lerp(e.g, 0.40, 0.55);
            e.b = lerp(e.b, 0.35, 0.55);
        }
        double[] cr = craters(x + 0.37, y + 0.37, z + 0.37, 3.0);
        if (cr[0] > 0.5) {
            e.r *= 0.58; e.g *= 0.58; e.b *= 0.58;
            e.bio = 2;
        }
        if (cr[1] > 0.5) {
            e.r = lerp(e.r, 0.80, 0.85);
            e.g = lerp(e.g, 0.75, 0.85);
            e.b = lerp(e.b, 0.68, 0.85);
            e.bio = 3;
        }
    }

    private static void evalVenus(double[] v, Ev e, double t) {
        double x = (v[0] * 2.2 + 6.0) + t * 0.012, y = v[1] * 7.48 + 2.0, z = v[2] * 2.2 + 11.0;
        double sw = fbm3(x, y, z, 4);
        double band = sw + 0.12 * Math.sin(v[1] * 11.0 + sw * 2.0);
        if (band > 0.60) {
            e.r = 0.98; e.g = 0.88; e.b = 0.62;
            e.bio = 2;
        } else if (band > 0.42) {
            e.r = 0.88; e.g = 0.70; e.b = 0.38;
            e.bio = 1;
        } else {
            e.r = 0.60; e.g = 0.42; e.b = 0.20;
            e.bio = 0;
        }
    }

    private static void evalMoon(double[] v, Ev e) {
        double x = v[0], y = v[1], z = v[2];
        double m = fbm3(x * 1.55 + 3.1, y * 1.55 + 9.2, z * 1.55 + 4.4, 3);
        if (m > 0.47) {
            e.r = 0.76; e.g = 0.78; e.b = 0.82;
            e.bio = 1;
        } else {
            e.r = 0.30; e.g = 0.33; e.b = 0.40;
            e.bio = 0;
        }
        double[] cr = craters(x + 0.71, y + 0.71, z + 0.71, 5.0);
        if (cr[0] > 0.5) {
            e.r *= 0.60; e.g *= 0.60; e.b *= 0.60;
            e.bio = 2;
        }
        if (cr[1] > 0.5) {
            e.r = lerp(e.r, 0.94, 0.90);
            e.g = lerp(e.g, 0.95, 0.90);
            e.b = lerp(e.b, 0.97, 0.90);
            e.bio = 3;
        }
    }

    private static void evalMars(double[] v, double lat, Ev e) {
        double x = v[0], y = v[1], z = v[2];
        double h = fbm3(x * 1.7 + 4.4, y * 1.7 + 7.7, z * 1.7 + 1.2, 4);
        double dk = fbm3(x * 3.6 + 15.0, y * 3.6 + 3.0, z * 3.6 + 8.0, 3);
        if (h > 0.50) {
            e.r = 0.80; e.g = 0.45; e.b = 0.25;
            e.bio = 1;
        } else {
            e.r = 0.64; e.g = 0.30; e.b = 0.16;
            e.bio = 0;
        }
        if (dk > 0.60) {
            e.r = 0.36; e.g = 0.20; e.b = 0.14;
            e.bio = 2;
        }
        double latw = lat - 0.06 * Math.sin(x * 5.0 + z * 3.5);
        if (Math.abs(latw) < 0.065 && vnoise3(x * 2.2 + 1.0, y * 2.2, z * 2.2 + 4.0) > 0.52) {
            e.r = 0.30; e.g = 0.16; e.b = 0.11;
            e.bio = 3;
        }
        if (Math.abs(lat) > 1.16) {
            e.r = 0.88; e.g = 0.86; e.b = 0.84;
            e.bio = 5;
        } else if (Math.abs(lat) > 1.05) {
            e.r = lerp(e.r, 0.84, 0.60);
            e.g = lerp(e.g, 0.78, 0.60);
            e.b = lerp(e.b, 0.74, 0.60);
            e.bio = 4;
        }
    }

    private static void evalCeres(double[] v, Ev e) {
        double x = v[0], y = v[1], z = v[2];
        double h = fbm3(x * 2.1 + 8.8, y * 2.1 + 2.4, z * 2.1 + 6.1, 4);
        if (h > 0.47) {
            e.r = 0.50; e.g = 0.49; e.b = 0.47;
            e.bio = 1;
        } else {
            e.r = 0.28; e.g = 0.28; e.b = 0.30;
            e.bio = 0;
        }
        double[] cr = craters(x + 0.53, y + 0.53, z + 0.53, 7.0);
        if (cr[0] > 0.5) {
            e.r *= 0.60; e.g *= 0.60; e.b *= 0.60;
            e.bio = 2;
        }
        if (cr[1] > 0.5) {
            e.r = lerp(e.r, 0.88, 0.80);
            e.g = lerp(e.g, 0.88, 0.80);
            e.b = lerp(e.b, 0.86, 0.80);
            e.bio = 3;
        }
        if (hash31(Math.floor(x * 9.0) + 2.0, Math.floor(y * 9.0) + 2.0, Math.floor(z * 9.0) + 2.0) > 0.90) {
            e.r = 0.94; e.g = 0.94; e.b = 0.92;
            e.bio = 4;
        }
    }

    /**
     * 客户端真实种子地形贴图（EarthClient）的单像素 → 群系 id 分类。
     * @param r/g/b 贴图颜色 0..255；land = A≥128
     */
    public static int classifyMapBiome(int r, int g, int b, boolean land) {
        if (!land) {
            return (r + g + b) / 3 > 105 ? E_MAP_SHALLOW : E_MAP_DEEP;
        }
        if (r > 212 && g > 222 && b > 228) {
            return E_MAP_SNOW;
        }
        if (r > 195 && g > 175 && b > 130 && r - b > 38) {
            return E_MAP_BEACH;
        }
        if (r > 145 && g < 130 && b < 105 && r - g > 40) {
            return E_MAP_BADLANDS;
        }
        if (Math.abs(r - g) < 14 && Math.abs(g - b) < 16 && r >= 100 && r <= 152) {
            return E_MAP_STONE;
        }
        if (g >= r && g >= b && g - r > 6) {
            if (r < 96 && g < 118) {
                return E_MAP_SWAMP;
            }
            return g >= 118 ? E_MAP_FOREST : E_MAP_PLAINS;
        }
        if (Math.abs(r - g) < 20 && b < g) {
            return E_MAP_PLAINS;
        }
        return E_MAP_LAND;
    }
}
