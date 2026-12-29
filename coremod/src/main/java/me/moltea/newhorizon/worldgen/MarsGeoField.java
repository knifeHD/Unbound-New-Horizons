package me.moltea.newhorizon.worldgen;

/**
 * 火星非极冠区地貌连续势场（与 {@code tmp_pack032/mars_geo_proto2.py} 逐行对应）。
 *
 * <p>硬规则：
 * <ol>
 *   <li>13 类新群系全部由连续势函数判定，基底势 {@code P0 = 0.42}；
 *       仅当最强势 &gt; 0.58 且领先次强 ≥ 0.35 才切换群系，任意两类新群系之间
 *       必然回落到原版基底（平原/沙丘/峡谷）缓冲带，杜绝群系硬拼。</li>
 *   <li>撞击盆地、破火山口、三角洲均用 3×3 邻域连续叠加，
 *       绝不使用单格 Voronoi / 硬开关，保证群系与高度逐格连续。</li>
 *   <li>地形高度由同一组势以 smoothstep 权重连续混合，边界处高度已渐变到位；
 *       极冠与出生点周围平滑淡出，delta 软限幅 ±58，洞顶 y≤26 安全。</li>
 * </ol>
 */
public final class MarsGeoField {

    public static final int N = 14;
    public static final int BASE = 0;
    public static final int IMPACT_BASIN = 1;
    public static final int LAVA_PLAIN = 2;
    public static final int CALDERA = 3;
    public static final int DRY_VALLEY = 4;
    public static final int OUTFLOW = 5;
    public static final int DELTA = 6;
    public static final int PALEO_SHORE = 7;
    public static final int LAKEBED = 8;
    public static final int YARDANG = 9;
    public static final int GRAVEL_DESERT = 10;
    public static final int CHAOS = 11;
    public static final int LANDSLIDE = 12;
    public static final int MESA = 13;

    private static final double P0 = 0.42;
    private static final double THRESH = 0.58;
    private static final double MARGIN = 0.35;

    private static final double[] BASE_P = new double[N];
    static {
        java.util.Arrays.fill(BASE_P, P0);
    }

    private static final ThreadLocal<double[]> P_SCRATCH = ThreadLocal.withInitial(() -> new double[N]);
    private static final ThreadLocal<double[]> D_SCRATCH = ThreadLocal.withInitial(() -> new double[N]);

    private MarsGeoField() {
    }

    /** 群系与地形共用的势/高度计算；返回 geoMask（0 表示不影响）。 */
    public static double potentials(int bx, int bz, double[] p, double[] dh) {
        System.arraycopy(BASE_P, 0, p, 0, N);
        java.util.Arrays.fill(dh, 0.0);
        double m = geoMask(bx, bz);
        if (m <= 1.0e-4) {
            return 0.0;
        }
        double x = bx, z = bz;
        // 2026-12-25：域扭曲缩小（1350→600），避免河道被揉成乱团/小丘感
        double wx = x + 600.0 * fbm(x / 9000.0, z / 9000.0, 11, 13);
        double wz = z + 600.0 * fbm(x / 9000.0, z / 9000.0, 17, 19);
        double datum = shoreDatum(x);
        double dShore = z - datum;

        // 1 巨型撞击盆地（3x3 连续叠加）
        double[] b = new double[4];
        roundCells(x, z, 16000.0, 0.34, 101, 1400.0, 3400.0, true, b);
        double bBowl = b[0], bRim = b[1], bEjecta = b[2], bPeak = b[3];
        p[IMPACT_BASIN] = Math.min(1.45, bBowl * 1.20 + bRim * 0.50);
        dh[IMPACT_BASIN] = -40.0 * bBowl * (0.85 + 0.30 * vnoise(x / 1400, z / 1400, 107))
                + 13.0 * bRim * (0.8 + 0.4 * vnoise(x / 900, z / 900, 109))
                + 5.0 * bEjecta * (1.0 - Math.min(1.0, bBowl)) + 12.0 * bPeak
                + 4.0 * bBowl * Math.abs(vnoise(x / 900, z / 900, 111));

        // 2 熔岩平原（过度平滑 + 绳状/皱脊）
        double prov = fbm(x / 9000.0, z / 9000.0, 201, 203);
        p[LAVA_PLAIN] = ramp(0.02, 0.40, prov) * 1.02;
        // 2026-12-25：绳状熔岩脊波长放大（62→180 格）、起伏减半，避免"满地小丘陵"
        double ropy = Math.sin((x * 0.92 + z * 0.39) / 180.0 + 2.4 * vnoise(x / 900, z / 900, 205));
        double wrinkle = Math.max(0.0, vnoise(x / 2600, z / 2600, 207));
        dh[LAVA_PLAIN] = -0.55 * (vnoise(x / 1900, z / 1900, 901) * 8.0
                + vnoise(x / 950, z / 950, 903) * 2.4)
                + 1.4 * ropy + 8.0 * wrinkle * wrinkle * wrinkle;

        // 3 破火山口（3x3 连续叠加，盾状隆起 + 嵌套塌陷）
        double[] c = new double[4];
        roundCells(x, z, 6800.0, 0.32, 211, 600.0, 2100.0, false, c);
        double cBowl = c[0], cRim = c[1];
        p[CALDERA] = Math.min(1.45, cBowl * 1.24 + cRim * 0.42);
        dh[CALDERA] = 20.0 * Math.min(1.0, cBowl + cRim) - 28.0 * cBowl + 6.0 * cRim;

        // 4 干涸河道（树枝状河谷网络；Nirgal 型：蜿蜒主谷+支谷，平底+陡壁）
        //   2026-12-25 重构：旧版 ramp(0,0.24) 把谷做成上千格宽的缓坡，看不出"河谷"；
        //   现改为清晰分级：主谷平底约 45 格、全宽约 300 格、深 42 格（壁宽约 130 格，陡岸）；
        //   支谷平底约 14 格、全宽约 72 格、深 20 格，直接并入主谷形成树枝状水网。
        double main = Math.abs(vnoise(wx / 5200.0, wz / 4200.0, 301));
        double trib = Math.abs(vnoise(wx / 1900.0, wz / 1700.0, 303));
        double vm = 1.0 - ramp(0.005, 0.032, main);
        double vt = 1.0 - ramp(0.004, 0.020, trib);
        double v = Math.max(vm, 0.72 * vt);
        p[DRY_VALLEY] = v * 1.26;
        dh[DRY_VALLEY] = -(42.0 * vm + 20.0 * vt * (1.0 - vm));

        // 5 溢出河道（Kasei 型宽阔平底洪水道：陡岸 + 流线型泪滴岛）
        //   2026-12-25 重构：旧版 ramp(0.02,0.20) 使河道成宽缓浅沟（-22 格）且岛随机；
        //   现 P 形：槽底宽约 1050 格（平底）、岸壁仅 250 格（陡壁）、深 44 格；
        //   泪滴岛沿流向拉长（沿流向 1250 格、横向约 240 格），岛顶仅比平原低约 6 格。
        double u = (wx * 0.92 + wz * 0.39) / 6200.0 + 1.25 * fbm(wx / 8500.0, wz / 8500.0, 401, 409);
        double d = Math.abs(u - Math.round(u));
        double chan = 1.0 - ramp(0.085, 0.125, d);
        double along = -wx * 0.39 + wz * 0.92;
        double islN = vnoise(along / 1250.0 + 0.31 * vnoise(wx / 2600.0, wz / 2600.0, 407),
                d * 26.0, 403);
        double island = ramp(0.25, 0.55, islN) * chan;
        p[OUTFLOW] = chan * 1.16;
        dh[OUTFLOW] = -44.0 * chan * (1.0 - 0.86 * island)
                + 2.0 * chan * (1.0 - island) * vnoise(wx / 300, wz / 300, 405);

        // 6 三角洲（海岸线河口扇，3 邻域连续叠加）
        double cell = 3400.0;
        int ix0 = (int) Math.floor(x / cell);
        double fan = 0.0, distribSum = 0.0;
        for (int ix = ix0 - 1; ix <= ix0 + 1; ix++) {
            double mx = ix * cell + 900.0 * hash01(ix, 0, 501);
            double mz = shoreDatum(mx) - 1200.0;
            double dx = x - mx, dz = z - mz;
            double rr = Math.hypot(dx, dz);
            double th = Math.atan2(dz, dx);
            double fanAng = Math.abs(th + Math.PI / 2.0);
            double f = (1.0 - ramp(400.0, 3800.0, rr))
                    * (1.0 - ramp(0.25, 1.15, fanAng)) * ramp(-450.0, 650.0, -dz);
            fan += f;
            distribSum += f * (0.5 + 0.5 * Math.cos(9.0 * th + 3.0 * vnoise(x / 600, z / 600, 503)));
        }
        p[DELTA] = Math.min(1.55, fan * 1.52);
        dh[DELTA] = fan * 16.0 - 6.0 * distribSum
                + 0.8 * Math.min(1.0, fan) * vnoise(x / 900, z / 900, 505);

        // 7 古海岸线（波切崖 + 海滩阶地）
        double band = 1.0 - ramp(250.0, 3200.0, Math.abs(dShore));
        double terrace = Math.sin(dShore * 0.008 + 2.0 * vnoise(x / 3000, z / 3000, 601));
        p[PALEO_SHORE] = band * 1.18;
        dh[PALEO_SHORE] = -12.0 * ramp(-700.0, 700.0, dShore)
                + band * (4.0 * terrace + 3.0 * Math.max(0.0, vnoise(x / 1200, z / 1200, 603)));

        // 8 湖相沉积（北方低地细密层状盐沼）
        double north = ramp(400.0, 2200.0, -dShore);
        double ln = fbm(x / 6500.0, z / 6500.0, 701, 703);
        p[LAKEBED] = north * ramp(0.08, 0.46, ln) * 1.15;
        dh[LAKEBED] = -11.0 * p[LAKEBED]
                + 2.0 * ramp(0.35, 0.65, ln) * (1.0 - ramp(0.65, 0.90, ln));

        // 9 风蚀脊 / 雅丹（各向异性平行风蚀脊）
        double uRot = x * 0.95 + z * 0.31;
        double vRot = -x * 0.31 + z * 0.95;
        double aniso = vnoise(uRot / 4600.0, vRot / 1100.0, 801) * 0.7
                + vnoise(uRot / 2300.0, vRot / 550.0, 803) * 0.3;
        double ridge = ramp(-0.22, 0.48, aniso);
        double dry = 1.0 - ramp(250.0, 9000.0, Math.abs(dShore));
        p[YARDANG] = ridge * dry * 1.45;
        dh[YARDANG] = 8.0 * ridge * dry - 1.5 * (1.0 - ridge) * dry;

        // 10 砾漠（风蚀砾石荒漠）
        double gn = fbm(x / 6500.0, z / 6500.0, 901, 903);
        p[GRAVEL_DESERT] = ramp(0.08, 0.48, gn) * 1.08;
        dh[GRAVEL_DESERT] = -4.0 * gn + 0.8 * vnoise(x / 1200, z / 1200, 905);

        // 11 混沌地形（势为连续 fbm，坍塌块体仅用于 delta）
        double cn = fbm(x / 7000.0, z / 7000.0, 1001, 1003);
        p[CHAOS] = ramp(0.24, 0.56, cn) * 1.18;
        double[] vor = voronoiCell(x, z, 1100.0, 0.38, 1011);
        double blockH = (hash01((long) vor[2], (long) vor[3], 1013) * 2.0 - 1.0) * 12.0;
        double crack = 1.0 - ramp(0.0, 90.0, vor[1] - vor[0]);
        dh[CHAOS] = -14.0 * p[CHAOS] + p[CHAOS] * (blockH - 8.0 * crack);

        // 12 斜坡滑移 / 崩塌
        double can = Math.abs(vnoise(x / 5000.0, z / 5000.0, 1111));
        double rimNear = Math.max(Math.min(1.0, bRim), 1.0 - ramp(0.06, 0.24, can));
        double lobe = fbm(x / 1200.0, z / 1200.0, 1101, 1103);
        p[LANDSLIDE] = rimNear * ramp(0.02, 0.38, lobe) * 1.10;
        dh[LANDSLIDE] = p[LANDSLIDE] * (8.0 * lobe - 3.0);

        // 13 桌山 / 层状沉积地层
        double mn = fbm(x / 4800.0, z / 4800.0, 1201, 1203);
        p[MESA] = ramp(0.28, 0.58, mn) * 1.08;
        double plateau = ramp(0.35, 0.51, mn);
        dh[MESA] = 16.0 * plateau + 1.2 * Math.sin((x * 0.2 + z * 0.1) / 26.0);

        return m;
    }

    /** 由势数组求胜出群系 index（0 表示原版基底）。 */
    public static int biomeIndex(double[] p) {
        int best = 0, second = 0;
        for (int i = 1; i < N; i++) {
            if (p[i] > p[best]) {
                second = best;
                best = i;
            } else if (p[i] > p[second]) {
                second = i;
            }
        }
        return (best > 0 && p[best] > THRESH && p[best] - p[second] >= MARGIN) ? best : BASE;
    }

    /** 由势/高度数组求连续混合后的地形抬升（格）。 */
    public static double terrainDelta(double[] p, double[] dh, double m) {
        double total = 0.0;
        for (int i = 1; i < N; i++) {
            total += ramp(P0, 0.95, p[i]) * dh[i];
        }
        total *= m;
        if (total > 48.0) {
            total = 48.0 + 10.0 * (1.0 - Math.exp(-(total - 48.0) / 10.0));
        } else if (total < -48.0) {
            total = -48.0 - 10.0 * (1.0 - Math.exp((total + 48.0) / 10.0));
        }
        return total;
    }

    /** 便捷入口：直接取群系 index。 */
    public static int biomeAt(int bx, int bz) {
        double[] p = P_SCRATCH.get(), dh = D_SCRATCH.get();
        potentials(bx, bz, p, dh);
        return biomeIndex(p);
    }

    /** 新群系实际强度（0=原版基底，不压平；1=新群系完全胜出）。 */
    public static double geoStrength(int bx, int bz) {
        double[] p = new double[N], dh = new double[N];
        potentials(bx, bz, p, dh);
        double mx = P0;
        for (int i = 1; i < N; i++) {
            if (p[i] > mx) {
                mx = p[i];
            }
        }
        return Math.max(0.0, Math.min(1.0, (mx - THRESH) / 0.25));
    }

    /** 便捷入口：直接取地形抬升。 */
    public static double deltaAt(int bx, int bz) {
        double[] p = P_SCRATCH.get(), dh = D_SCRATCH.get();
        double m = potentials(bx, bz, p, dh);
        return terrainDelta(p, dh, m);
    }

    // ------------------------------------------------------------------
    // 共享确定性数学工具
    // ------------------------------------------------------------------

    static double geoMask(double x, double z) {
        double mz = 1.0 - ramp(29000.0, 33000.0, Math.abs(z));
        // 2026-12-25：出生/着陆区淡出半径 1.2~3 km 太大，玩家在着陆点周边根本看不到新地貌群系；
        // 缩到 0.3~0.9 km（300 格内保持纯原版着陆区，900 格外完整地貌场）。
        double mo = ramp(300.0, 900.0, Math.hypot(x, z));
        return mz * mo;
    }

    static double shoreDatum(double x) {
        return -13000.0 + 4200.0 * Math.sin(x * 0.000045) + 2600.0 * fbm(x / 6500.0, 0.0, 501, 507);
    }

    static double smooth(double t) {
        double c = Math.min(1.0, Math.max(0.0, t));
        return c * c * (3.0 - 2.0 * c);
    }

    static double ramp(double a, double b, double x) {
        return smooth((x - a) / (b - a));
    }

    static double gauss(double v, double width) {
        double q = v / width;
        return Math.exp(-q * q);
    }

    static long hash2(long x, long z, long salt) {
        long v = (x * 0x9E3779B97F4A7C15L) ^ (z * 0xC2B2AE3D27D4EB4FL) ^ (salt * 0x165667B19E3779F9L);
        v ^= v >>> 33; v *= 0xFF51AFD7ED558CCDL;
        v ^= v >>> 33; v *= 0xC4CEB9FE1A85EC53L;
        v ^= v >>> 33;
        return v;
    }

    static double hash01(long x, long z, long salt) {
        return (hash2(x, z, salt) >>> 11) / 9007199254740992.0;
    }

    static double vnoise(double x, double z, long salt) {
        long x0 = (long) Math.floor(x), z0 = (long) Math.floor(z);
        double fx = x - x0, fz = z - z0;
        double u = fx * fx * (3.0 - 2.0 * fx), v = fz * fz * (3.0 - 2.0 * fz);
        double a = hash01(x0, z0, salt), b = hash01(x0 + 1, z0, salt);
        double c = hash01(x0, z0 + 1, salt), d = hash01(x0 + 1, z0 + 1, salt);
        double ab = a + (b - a) * u, cd = c + (d - c) * u;
        return (ab + (cd - ab) * v) * 2.0 - 1.0;
    }

    static double fbm(double x, double z, long s1, long s2) {
        return vnoise(x, z, s1) * 0.65 + vnoise(x, z, s2) * 0.35;
    }

    /** 3x3 连续叠加的圆形地貌；out = [bowl, rim, ejecta, peak]。 */
    private static void roundCells(double x, double z, double cell, double jitter, long salt,
                                   double radiusBase, double radiusSpan, boolean centralPeak, double[] out) {
        out[0] = out[1] = out[2] = out[3] = 0.0;
        long gx = (long) Math.floor(x / cell), gz = (long) Math.floor(z / cell);
        for (long dx = -1; dx <= 1; dx++) {
            for (long dz = -1; dz <= 1; dz++) {
                long ix = gx + dx, iz = gz + dz;
                double cx = (ix + 0.5 + (hash01(ix, iz, salt) * 2.0 - 1.0) * jitter) * cell;
                double cz = (iz + 0.5 + (hash01(ix, iz, salt + 1) * 2.0 - 1.0) * jitter) * cell;
                double sizeH = hash01(ix, iz, salt + 2);
                double radius = radiusBase + radiusSpan * Math.pow(sizeH, 2.2);
                double r = Math.hypot(x - cx, z - cz) / radius;
                if (r > 2.0) {
                    continue;
                }
                out[0] += 1.0 - ramp(0.66, 1.06, r);
                out[1] += gauss(r - 1.04, 0.18);
                out[2] += 1.0 - ramp(1.0, 1.85, r);
                if (centralPeak && radius > 3300.0) {
                    out[3] += gauss(r, 0.18);
                }
            }
        }
    }

    /** 最近/次近 Voronoi 距离与最近格坐标：out = [d1, d2, ix, iz]。 */
    private static double[] voronoiCell(double x, double z, double cell, double jitter, long salt) {
        long gx = (long) Math.floor(x / cell), gz = (long) Math.floor(z / cell);
        double d1 = 1.0e30, d2 = 1.0e30;
        long bx = gx, bz = gz;
        for (long dx = -1; dx <= 1; dx++) {
            for (long dz = -1; dz <= 1; dz++) {
                long ix = gx + dx, iz = gz + dz;
                double cx = (ix + 0.5 + (hash01(ix, iz, salt) * 2.0 - 1.0) * jitter) * cell;
                double cz = (iz + 0.5 + (hash01(ix, iz, salt + 1) * 2.0 - 1.0) * jitter) * cell;
                double d = Math.hypot(x - cx, z - cz);
                if (d < d1) {
                    d2 = d1; d1 = d; bx = ix; bz = iz;
                } else if (d < d2) {
                    d2 = d;
                }
            }
        }
        return new double[] {d1, d2, bx, bz};
    }
}
