package me.moltea.newhorizon.worldgen;

/**
 * 金星真实地貌「共享场」：群系源与地形密度函数共用同一套连续势函数，逐格对齐。
 *
 * <p>依据 NASA Magellan 雷达测绘：冕 / 蛛网 / 新星 / 煎饼穹丘 / 扇贝缘穹丘 /
 * 裂谷带 / 长熔岩河道 / 盾状火山田 / 撞击坑 / 高地山脉，原版 3 群系作基底缓冲。
 *
 * <p>任意两个新群系之间必须回落到原版基底，保证零硬拼；圆形地貌用 3×3 邻域
 * 连续叠加，线性地貌用宽势窗 + 大尺度起伏，高度用同一组势连续混合。
 */
public final class VenusGeoField {

    public static final int N = 11;
    public static final int BASE = 0;
    public static final int CORONA = 1;
    public static final int ARACHNOID = 2;
    public static final int NOVA = 3;
    public static final int PANCAKE = 4;
    public static final int SCALLOPED = 5;
    public static final int CHASMA = 6;
    public static final int CANALI = 7;
    public static final int SHIELD = 8;
    public static final int CRATER = 9;
    public static final int HIGHLANDS = 10;

    private static final double P0 = 0.36;
    private static final double THRESH = 0.605;
    private static final double MARGIN = 0.36;
    private static final ThreadLocal<double[]> POT = ThreadLocal.withInitial(() -> new double[N]);
    private static final ThreadLocal<double[]> DHT = ThreadLocal.withInitial(() -> new double[N]);

    private VenusGeoField() {
    }

    public static double smooth(double t) {
        double c = Math.min(1.0, Math.max(0.0, t));
        return c * c * (3.0 - 2.0 * c);
    }

    public static double ramp(double a, double b, double x) {
        return smooth((x - a) / (b - a));
    }

    private static double gauss(double x) {
        return Math.exp(-x * x);
    }

    public static double hash01(long ix, long iz, int salt) {
        long v = ix * 0x9E3779B97F4A7C15L ^ iz * 0xC2B2AE3D27D4EB4FL ^ (long) salt * 0x165667B19E3779F9L;
        v ^= v >>> 33; v *= 0xFF51AFD7ED558CCDL;
        v ^= v >>> 33; v *= 0xC4CEB9FE1A85EC53L;
        v ^= v >>> 33;
        return (v >>> 11) / 9007199254740992.0;
    }

    public static double vnoise(double x, double z, int salt) {
        int x0 = (int) Math.floor(x);
        int z0 = (int) Math.floor(z);
        double fx = x - x0, fz = z - z0;
        double u = fx * fx * (3.0 - 2.0 * fx);
        double v = fz * fz * (3.0 - 2.0 * fz);
        double a = hash01(x0, z0, salt), b = hash01(x0 + 1, z0, salt);
        double c = hash01(x0, z0 + 1, salt), d = hash01(x0 + 1, z0 + 1, salt);
        return ((a + (b - a) * u) * (1.0 - v) + (c + (d - c) * u) * v) * 2.0 - 1.0;
    }

    private static double fbm(double x, double z, int s1, int s2) {
        return vnoise(x, z, s1) * 0.65 + vnoise(x, z, s2) * 0.35;
    }

    /** 3×3 邻域连续圆形地貌叠加，避免单格 Voronoi 硬边。 */
    private static void roundCells(double x, double z, double cell, double rBase, double rSpan,
                                   int salt, double[] out, CellFn fn) {
        long ix0 = (long) Math.floor(x / cell);
        long iz0 = (long) Math.floor(z / cell);
        double wsum = 0.0, hsum = 0.0;
        for (long ix = ix0 - 1; ix <= ix0 + 1; ix++) {
            for (long iz = iz0 - 1; iz <= iz0 + 1; iz++) {
                // 2026-12-25：地貌散布密度降低（0.38→0.52 跳过），让 80%+ 表面回到平缓火山平原
                if (hash01(ix, iz, salt) < 0.52) {
                    continue;
                }
                double cx = ix * cell + (0.15 + 0.70 * hash01(ix, iz, salt + 1)) * cell;
                double cz = iz * cell + (0.15 + 0.70 * hash01(ix, iz, salt + 2)) * cell;
                double r0 = rBase + rSpan * hash01(ix, iz, salt + 3);
                double dx = x - cx, dz = z - cz;
                double rr = Math.hypot(dx, dz);
                if (rr > r0 * 1.65) {
                    continue;
                }
                double th = Math.atan2(dz, dx);
                fn.apply(dx, dz, rr, th, r0, out);
                wsum += out[0];
                hsum += out[0] * out[1];
            }
        }
        out[1] = wsum > 1.0e-4 ? hsum / wsum : 0.0;
        out[0] = wsum;
    }

    @FunctionalInterface
    private interface CellFn {
        void apply(double dx, double dz, double rr, double th, double r0, double[] wh);
    }

    public static double geoMask(double x, double z) {
        double mx = ramp(-28000.0, -20000.0, x) * (1.0 - ramp(20000.0, 28000.0, x));
        double mz = ramp(-22000.0, -15000.0, z) * (1.0 - ramp(15000.0, 22000.0, z));
        return mx * mz;
    }

    /** 计算 11 类势与高度贡献，返回 geoMask。 */
    public static double potentials(int bx, int bz, double[] p, double[] dh) {
        double x = bx, z = bz;
        double wx = x + 1100.0 * fbm(x / 8500.0, z / 8500.0, 11, 13);
        double wz = z + 1100.0 * fbm(x / 8500.0, z / 8500.0, 17, 19);
        double[] wh = new double[2];
        java.util.Arrays.fill(p, P0);
        java.util.Arrays.fill(dh, 0.0);

        // 1 冕 Coronae
        roundCells(wx, wz, 9000.0, 1500.0, 1900.0, 101, wh, (dx, dz, rr, th, r0, o) -> {
            double u = rr / r0;
            double ring = gauss((u - 0.82) / 0.18);
            double core = 1.0 - ramp(0.20, 0.85, u);
            o[0] = (ring * 0.85 + core * 0.45) * (1.0 - ramp(1.15, 1.55, u));
            o[1] = 20.0 * core + 11.0 * ring - 9.0 * gauss((u - 1.08) / 0.10);
        });
        p[CORONA] = Math.min(1.34, wh[0] * 0.99); dh[CORONA] = wh[1];

        // 2 蛛网 Arachnoids
        roundCells(wx, wz, 6200.0, 900.0, 1300.0, 201, wh, (dx, dz, rr, th, r0, o) -> {
            double u = rr / r0;
            double rings = 0.5 + 0.5 * Math.cos(11.0 * u + 0.0012 * rr);
            double spokes = 0.5 + 0.5 * Math.cos(9.0 * th + 0.9 * fbm(dx / 900.0, dz / 900.0, 211, 213));
            double base = 1.0 - ramp(0.75, 1.20, u);
            o[0] = base * (0.42 + 0.35 * rings + 0.25 * spokes);
            o[1] = 7.0 * rings * base - 5.0 * (1.0 - spokes) * base + 4.0 * base;
        });
        p[ARACHNOID] = Math.min(1.30, wh[0] * 0.95); dh[ARACHNOID] = wh[1];

        // 3 新星 Novae
        roundCells(wx, wz, 7600.0, 700.0, 1100.0, 301, wh, (dx, dz, rr, th, r0, o) -> {
            double u = rr / r0;
            double spokes = 0.5 + 0.5 * Math.cos(13.0 * th + 0.6 * fbm(dx / 800.0, dz / 800.0, 311, 313));
            double base = 1.0 - ramp(0.68, 1.18, u);
            double pit = gauss(u / 0.30);
            o[0] = base * (0.35 + 0.55 * spokes);
            o[1] = 10.0 * spokes * base - 12.0 * pit;
        });
        p[NOVA] = Math.min(1.30, wh[0] * 0.95); dh[NOVA] = wh[1];

        // 4 煎饼穹丘 Pancake domes
        roundCells(wx, wz, 4900.0, 450.0, 800.0, 401, wh, (dx, dz, rr, th, r0, o) -> {
            double u = rr / r0;
            double top = 1.0 - ramp(0.76, 1.02, u);
            double rim = gauss((u - 0.92) / 0.08);
            o[0] = top * 0.85 + rim * 0.25;
            o[1] = 7.5 * top + 1.5 * rim;
        });
        p[PANCAKE] = Math.min(1.32, wh[0] * 0.99); dh[PANCAKE] = wh[1];

        // 5 扇贝缘穹丘 Scalloped margin domes
        roundCells(wx, wz, 5600.0, 750.0, 1000.0, 501, wh, (dx, dz, rr, th, r0, o) -> {
            double u = rr / r0;
            double dome = 1.0 - ramp(0.62, 0.98, u);
            double legs = 0.5 + 0.5 * Math.cos(11.0 * th + 0.4 * Math.sin(3.0 * th));
            double legBand = ramp(0.48, 0.78, u) * (1.0 - ramp(0.95, 1.35, u));
            o[0] = dome * 0.80 + legs * legBand * 0.40;
            o[1] = 13.0 * dome + 3.0 * legs * legBand - 3.0 * (1.0 - legs) * legBand;
        });
        p[SCALLOPED] = Math.min(1.30, wh[0] * 0.95); dh[SCALLOPED] = wh[1];

        // 6 裂谷带 Chasmata
        double uCh = (wx * 0.88 + wz * 0.47) / 5200.0 + 1.4 * fbm(wx / 9000.0, wz / 9000.0, 601, 603);
        double dCh = Math.abs(Math.sin(uCh * Math.PI));
        p[CHASMA] = (1.0 - ramp(0.0, 0.36, dCh)) * 1.02
                * (0.86 + 0.14 * fbm(wx / 12000.0, wz / 12000.0, 611, 613));
        // 2026-12-25：裂谷改为平底+陡壁深槽（底宽约 100 格、壁宽约 200 格、深 44 格；Devana 型）
        dh[CHASMA] = -44.0 * (1.0 - ramp(0.022, 0.060, dCh)) + 9.0 * gauss((dCh - 0.075) / 0.022);

        // 7 长熔岩河道 Canali
        double uCa = (wx * 0.35 - wz * 0.94) / 6800.0 + 1.8 * fbm(wx / 11000.0, wz / 11000.0, 701, 703);
        double dCa = Math.abs(Math.sin(uCa * Math.PI));
        p[CANALI] = (1.0 - ramp(0.0, 0.30, dCa)) * 0.98
                * (0.86 + 0.14 * fbm(wx / 13000.0, wz / 13000.0, 711, 713));
        // 2026-12-25：长熔岩河道（Baltis 型）窄而浅、平底陡岸：宽约 140 格、深 11 格，堤略高 3.5 格
        dh[CANALI] = -11.0 * (1.0 - ramp(0.010, 0.034, dCa)) + 3.5 * gauss((dCa - 0.048) / 0.016);

        // 8 盾状火山田 Shield fields
        roundCells(wx, wz, 11000.0, 2200.0, 2000.0, 801, wh, (dx, dz, rr, th, r0, o) -> {
            double u = rr / r0;
            double dome = 1.0 - ramp(0.28, 1.05, u);
            double flow = 0.5 + 0.5 * Math.sin(22.0 * th + 0.5 * fbm(dx / 1400.0, dz / 1400.0, 801, 803) + 0.001 * rr);
            o[0] = dome * (0.70 + 0.30 * flow);
            o[1] = 24.0 * dome + 3.5 * flow * dome;
        });
        p[SHIELD] = Math.min(1.34, wh[0] * 0.99); dh[SHIELD] = wh[1];

        // 9 撞击坑（无 <30 km 小坑；碗状 + 抬升环 + 中央峰）
        roundCells(wx, wz, 8500.0, 1100.0, 1500.0, 901, wh, (dx, dz, rr, th, r0, o) -> {
            double u = rr / r0;
            double bowl = 1.0 - ramp(0.35, 1.02, u);
            double rim = gauss((u - 1.02) / 0.12);
            double peak = gauss(u / 0.16);
            o[0] = bowl * 0.70 + rim * 0.75;
            o[1] = -19.0 * bowl + 11.0 * rim + 8.0 * peak;
        });
        p[CRATER] = Math.min(1.34, wh[0] * 0.99); dh[CRATER] = wh[1];

        // 10 高地山脉 Highlands
        double hn = fbm(x / 14000.0, z / 14000.0, 1001, 1003);
        double fold = Math.abs(Math.sin((x * 0.6 + z * 0.8) / 2600.0
                + 1.4 * fbm(x / 6000.0, z / 6000.0, 1007, 1009)));
        p[HIGHLANDS] = ramp(0.38, 0.82, hn) * 1.10;
        dh[HIGHLANDS] = ramp(0.38, 0.82, hn) * (28.0 + 8.0 * fold);

        double mask = geoMask(x, z);
        for (int i = 1; i < N; i++) {
            p[i] *= mask;
            dh[i] *= mask;
        }
        return mask;
    }

    public static int biomeIndex(double[] p) {
        int best = BASE;
        double first = p[BASE], second = -1.0e9;
        for (int i = 1; i < N; i++) {
            if (p[i] > first) {
                second = first; first = p[i]; best = i;
            } else if (p[i] > second) {
                second = p[i];
            }
        }
        return (best > 0 && first > THRESH && first - second >= MARGIN) ? best : BASE;
    }

    public static double terrainDelta(double[] p, double[] dh) {
        if (biomeIndex(p) == BASE) {
            return 0.0;
        }
        double s = 0.0, hs = 0.0;
        for (int i = 1; i < N; i++) {
            double w = smooth((p[i] - 0.35) / 0.45);
            s += w; hs += w * dh[i];
        }
        return s > 1.0e-4 ? hs / s : 0.0;
    }

    /** 新群系实际强度（0=原版基底，不压平）。 */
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

    public static int biomeAt(int bx, int bz) {
        double[] p = POT.get(), dh = DHT.get();
        potentials(bx, bz, p, dh);
        return biomeIndex(p);
    }

    public static double deltaAt(int bx, int bz) {
        double[] p = POT.get(), dh = DHT.get();
        potentials(bx, bz, p, dh);
        return terrainDelta(p, dh);
    }
}
