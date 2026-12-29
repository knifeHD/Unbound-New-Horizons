package me.moltea.newhorizon.worldgen;

/**
 * 火星南北极冠「共享场」：群系源与地形密度函数共用同一套连续势函数，逐格对齐。
 *
 * <pre>
 *   北冠中心 (0, +100000)，南冠中心 (0, -100000)，半径 50000（单冠直径 10W）
 *   内边界距原点 = 100000 - (50000 ± 10000) = 4W ~ 6W 格（±1W 犬牙摆动）
 *   南北两冠内边相距 10W 格正常火星，一个维度永远只有 2 个极冠，不周期循环
 * </pre>
 *
 * <p><b>连续过渡设计</b>：每类子群系先算连续势 {@link #potentials(int, int, double[])}，
 * 群系判定要求「最强势 > 0.46 且领先次强势 ≥ 0.20」，否则一律归入本体雪地，
 * 因此任意两个子群系之间必然经过宽阔的本体雪地缓冲带，不会无过渡硬拼。
 * 地形侧用同一组势做连续权重混合，高度逐格平滑过渡，绝不出现台阶或断崖。
 *
 * <p>极冠本体是宽阔平缓、带山坡起伏的雪地；其内部嵌 4 类子群系：
 * <ul>
 *   <li>{@link #CAP_GLACIER} 冻土冰川：核心冰穹，最高抬升 ~198 格，超高落差（约 5.5%）</li>
 *   <li>{@link #CAP_SPIRAL} 极地层状沉积／螺旋凹谷：3 臂螺旋阶地 + 深槽，落差 60~70 格（约 9%）</li>
 *   <li>{@link #CAP_TONGUE} 中纬度冰川／冰舌：外缘 10 条舌状冰体，末端陡坎（约 13%）</li>
 *   <li>{@link #CAP_POLYGON} 永久冻土／热收缩巨型多边形：2400 格级 Voronoi 裂缝网（约 12%）</li>
 * </ul>
 */
public final class PolarCapField {

    public static final int CAP_NONE = -1;
    public static final int CAP_SNOW = 0;
    public static final int CAP_GLACIER = 1;
    public static final int CAP_SPIRAL = 2;
    public static final int CAP_TONGUE = 3;
    public static final int CAP_POLYGON = 4;

    /** 两冠中心距原点的 z 距离。 */
    public static final double CENTER_Z = 100000.0;
    /** 单冠半径（直径 10W）。 */
    public static final double RADIUS = 50000.0;
    /** 边界犬牙摆幅（±1W，故内边界 4W~6W）。 */
    public static final double WOBBLE = 10000.0;
    /** 边界平滑过渡宽度。 */
    public static final double FEATHER = 1800.0;

    /** 本体雪地基线势：子群系需显著超过它才独立成群系。 */
    private static final double SNOW_BASE = 0.30;
    /** 子群系至少要比次强势领先这么多，否则归入本体雪地作过渡带。 */
    private static final double TRANSITION_GAP = 0.20;
    /** 子群系成独立群系的最低势。 */
    private static final double MIN_DOMINANCE = 0.46;

    private static final double TAU = Math.PI * 2.0;
    private static final double SPIRAL_K = TAU / 14500.0;
    private static final ThreadLocal<double[]> POTENTIALS = ThreadLocal.withInitial(() -> new double[5]);

    private PolarCapField() {
    }

    /** 当前格点所属极冠中心 z（北 +100000 / 南 -100000）。 */
    public static double centerZ(int bz) {
        return bz >= 0 ? CENTER_Z : -CENTER_Z;
    }

    /** 与群系源一致的边界摆动，返回 -1~1。 */
    public static double wobble(int bx, int bz) {
        double a = Math.sin(bx * 0.000041 + 1.7) * Math.cos(bz * 0.000037 - 0.6);
        double b = Math.sin((bx + bz) * 0.000023 + 2.9);
        return a * 0.6 + b * 0.4;
    }

    /** 该格的有效极冠半径（含犬牙摆动）。 */
    public static double effectiveRadius(int bx, int bz) {
        return RADIUS + wobble(bx, bz) * WOBBLE;
    }

    /** 极冠覆盖权重 0~1，边界内侧 FEATHER 格渐入渐出。 */
    public static double capWeight(int bx, int bz) {
        double cz = centerZ(bz);
        double lx = bx;
        double lz = bz - cz;
        double r = Math.hypot(lx, lz);
        double edge = effectiveRadius(bx, bz);
        if (r >= edge) {
            return 0.0;
        }
        return smooth((edge - r) / FEATHER);
    }

    /**
     * 5 类群系的连续势（out[0..4] 对应 CAP_SNOW..CAP_POLYGON）。
     * 势越大越倾向该群系，组间由 {@code TRANSITION_GAP} 留缓冲带。
     */
    public static void potentials(int bx, int bz, double[] out) {
        double cz = centerZ(bz);
        double lx = bx;
        double lz = bz - cz;
        double r = Math.hypot(lx, lz);
        double theta = Math.atan2(lz, lx);

        double glacierR = 13000.0 + 1800.0 * vnoise(lx * 0.00007, lz * 0.00007, 101);
        out[0] = SNOW_BASE;
        out[1] = (glacierR - r) / 2600.0;
        out[2] = band(r, 10500.0, 29000.0, 3000.0)
                * (Math.cos(3.0 * (theta + r * SPIRAL_K)) + 0.12) * 1.4;
        out[3] = band(r, 22000.0, 54000.0, 3000.0)
                * (tongueField(r, theta) - 0.32) * 1.5;
        out[4] = band(r, 14000.0, 48000.0, 3500.0)
                * (polygonPatch(lx, lz) - 0.20) * 1.3;
    }

    /** 子群系判定；不在任一极冠内返回 {@link #CAP_NONE}。 */
    public static int subBiome(int bx, int bz) {
        double cz = centerZ(bz);
        if (Math.hypot(bx, bz - cz) >= effectiveRadius(bx, bz)) {
            return CAP_NONE;
        }
        double[] p = POTENTIALS.get();
        potentials(bx, bz, p);
        int best = 0;
        double first = p[0];
        double second = -1.0e9;
        for (int i = 1; i < 5; i++) {
            if (p[i] > first) {
                second = first;
                first = p[i];
                best = i;
            } else if (p[i] > second) {
                second = p[i];
            }
        }
        // 两子群系交汇时一律退回本体雪地，保证宽过渡、绝不硬拼
        if (best == 0 || first <= MIN_DOMINANCE || first - second < TRANSITION_GAP) {
            return CAP_SNOW;
        }
        return best;
    }

    /** 连续混合后的极冠地形抬升（单位：格，未乘圆盘权重）。 */
    public static double terrainDelta(int bx, int bz) {
        double cz = centerZ(bz);
        double lx = bx;
        double lz = bz - cz;
        double r = Math.hypot(lx, lz);
        double theta = Math.atan2(lz, lx);

        // 本体：平坦宽阔、带山坡起伏的雪地
        double snow = 12.0
                + 7.0 * vnoise(bx * 0.00020, bz * 0.00020, 401)
                + 3.0 * vnoise(bx * 0.00062, bz * 0.00062, 403);

        double[] p = POTENTIALS.get();
        potentials(bx, bz, p);
        double w1 = smooth(p[1] / 0.80);
        double w2 = smooth(p[2] / 0.80);
        double w3 = smooth(p[3] / 0.80);
        double w4 = smooth(p[4] / 0.80);
        double wn = w1 + w2 + w3 + w4;
        if (wn <= 1.0e-4) {
            return snow;
        }

        double e = 0.0;
        if (w1 > 0.0) {
            e += w1 * (198.0 + 18.0 * vnoise(bx * 0.00022, bz * 0.00022, 409));
        }
        if (w2 > 0.0) {
            e += w2 * (36.0 + 22.0 * spiralTerrace(r) - 62.0 * spiralGroove(r, theta));
        }
        if (w3 > 0.0) {
            double t = Math.max(0.0, Math.min(1.0, (r - 22000.0) / 30000.0));
            double tip = smooth((effectiveRadius(bx, bz) - 1800.0 - r) / 1600.0);
            e += w3 * ((50.0 - 18.0 * t) * tip + 6.0 * vnoise(bx * 0.0003, bz * 0.0003, 419));
        }
        if (w4 > 0.0) {
            e += w4 * (10.0 - 16.0 * polygonCrack(bx, bz, 307));
        }
        // 势弱时连续回归本体雪地，避免边界台阶
        return snow + (e / wn) * smooth(wn);
    }

    /** 径向渐入渐出窗 0~1。 */
    private static double band(double r, double a, double b, double fade) {
        return smooth((r - a) / fade) * (1.0 - smooth((r - (b - fade)) / fade));
    }

    /** 冰舌形态值，越大越靠近舌中心（-1~1）。 */
    public static double tongueField(double r, double theta) {
        double twist = 0.14 * Math.sin(r * 0.00018);
        double taper = 1.0 - 0.25 * Math.max(0.0, Math.min(1.0, (r - 22000.0) / 30000.0));
        return Math.cos(10.0 * (theta + twist)) * taper;
    }

    /** 螺旋槽深 0~1（越大越深），配合阶地做大地形落差。 */
    public static double spiralGroove(double r, double theta) {
        double arm = Math.cos(3.0 * (theta + r * SPIRAL_K));
        return Math.pow(Math.max(0.0, -arm), 3.0);
    }

    /** 层状沉积阶地归一化高度 0~1（2600 格一级，4 级循环）。 */
    public static double spiralTerrace(double r) {
        double u = (r - 9000.0) / 2600.0;
        int k = (int) Math.floor(u);
        double f = u - k;
        double step = ((k % 4) + 4) % 4 / 3.0;
        double next = (((k + 1) % 4 + 4) % 4) / 3.0;
        return step + (next - step) * smooth(f * f * (3.0 - 2.0 * f));
    }

    /** 巨型多边形冻土斑块场 -1~1，用于决定哪些区域表现为多边形。 */
    public static double polygonPatch(double lx, double lz) {
        return vnoise(lx * 0.000045, lz * 0.000045, 307);
    }

    /**
     * 热收缩巨型多边形裂缝 0~1：返回 1 表示正在裂缝线上。
     * 以 2400 格为格点，3×3 邻域抖动点求最近两点距离差。
     */
    public static double polygonCrack(int bx, int bz, int salt) {
        int cell = 2400;
        int gx = Math.floorDiv(bx, cell);
        int gz = Math.floorDiv(bz, cell);
        double d1 = Double.MAX_VALUE;
        double d2 = Double.MAX_VALUE;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                long h = mix(gx + dx, gz + dz, salt);
                double ox = ((h >>> 5) & 0xFF) / 255.0;
                double oz = ((h >>> 13) & 0xFF) / 255.0;
                double px = (gx + dx + 0.15 + 0.70 * ox) * cell;
                double pz = (gz + dz + 0.15 + 0.70 * oz) * cell;
                double d = Math.hypot(bx - px, bz - pz);
                if (d < d1) {
                    d2 = d1;
                    d1 = d;
                } else if (d < d2) {
                    d2 = d;
                }
            }
        }
        return 1.0 - smooth((d2 - d1) / 240.0);
    }

    /** 双线性值噪声，返回 -1~1。 */
    public static double vnoise(double x, double z, int salt) {
        int x0 = (int) Math.floor(x);
        int z0 = (int) Math.floor(z);
        double fx = x - x0;
        double fz = z - z0;
        double u = fx * fx * (3.0 - 2.0 * fx);
        double v = fz * fz * (3.0 - 2.0 * fz);
        double a = hv(x0, z0, salt);
        double b = hv(x0 + 1, z0, salt);
        double c = hv(x0, z0 + 1, salt);
        double d = hv(x0 + 1, z0 + 1, salt);
        double ab = a + (b - a) * u;
        double cd = c + (d - c) * u;
        return (ab + (cd - ab) * v) * 2.0 - 1.0;
    }

    private static double hv(int x, int z, int salt) {
        long v = x * 0x9E3779B97F4A7C15L ^ z * 0xC2B2AE3D27D4EB4FL ^ salt * 0x165667B19E3779F9L;
        v ^= v >>> 33;
        v *= 0xFF51AFD7ED558CCDL;
        v ^= v >>> 33;
        v *= 0xC4CEB9FE1A85EC53L;
        v ^= v >>> 33;
        return (v >>> 11) / 9007199254740992.0;
    }

    private static long mix(int x, int z, int salt) {
        long h = x * 0x9E3779B97F4A7C15L ^ z * 0xC2B2AE3D27D4EB4FL ^ salt * 0x165667B19E3779F9L;
        h ^= h >>> 33;
        h *= 0xFF51AFD7ED558CCDL;
        h ^= h >>> 33;
        h *= 0xC4CEB9FE1A85EC53L;
        h ^= h >>> 33;
        return h;
    }

    public static double smooth(double t) {
        double c = Math.min(1.0, Math.max(0.0, t));
        return c * c * (3.0 - 2.0 * c);
    }
}
