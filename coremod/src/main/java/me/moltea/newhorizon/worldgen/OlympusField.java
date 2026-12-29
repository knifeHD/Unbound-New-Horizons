package me.moltea.newhorizon.worldgen;

/**
 * 奥林匹斯山（Olympus Mons）共享场：群系源与地形密度函数逐格对齐。
 *
 * <pre>
 *   现实：北纬 18.65°、东经 226.2°（= 西经 133.8°），直径约 600~648 km，高出基准面 21.9 km
 *   映射：1° = 100000/90 = 1111.111 格；x=0 为 180° 经线（本初子午线 x=+200000）
 *        中心 (x,z) = ((226.2-180)*1111.111, 18.65*1111.111) ≈ (51333, 20722)
 *   尺度：直径 20000 格（半径 10000），仅山顶最高点触及 y=319（min_y=0 / height=320 上限）
 *   唯一：固定单一中心，无周期、无重复，全维度仅此一座
 * </pre>
 *
 * <p><b>真实形态要素</b>（参照 NASA MOLA / THEMIS 地形影像）：
 * <ul>
 *   <li>宽缓盾坡：坡顶 1~2°、外坡约 5°，扇贝状近圆形非完美轮廓</li>
 *   <li>山顶 5 个互相覆盖的塌陷破火山口（总体 ~2800×2300 格，坑壁 ~45 格）</li>
 *   <li> Olympus Rupes 基底不对称陡崖（落差 ~46 格、坡 12~15°，西南较弱）</li>
 *   <li>山脚环状凹沟（"护城河"）+ 西北/西/西南侧光环（aureole）褶皱脊</li>
 *   <li>沿坡辐射、被噪声打断分枝的熔岩流沟槽与低幅熔岩阶地</li>
 * </ul>
 *
 * <p><b>无缝衔接</b>：返回绝对地表高度，在 surface.json 中与原有地表取 max；
 * 山体外缘平滑归零（t=0.99..1.06），max 保证连续、无台阶、无硬拼。
 */
public final class OlympusField {

    public static final double DEG = 100000.0 / 90.0;
    public static final double LON = 226.2;
    public static final double LAT = 18.65;
    public static final double OX = (LON - 180.0) * DEG;
    public static final double OZ = LAT * DEG;
    public static final double RADIUS = 10000.0;
    public static final double SUMMIT_Y = 319.0;
    public static final double BASE_Y = 96.0;
    public static final double BIOME_R = 9150.0;

    private OlympusField() {
    }

    /** 近圆形、局部扇贝状的不规则轮廓半径。 */
    public static double edgeRadius(double theta) {
        return RADIUS * (1.0
                + 0.016 * Math.sin(5.0 * theta + 0.7)
                + 0.012 * Math.cos(9.0 * theta - 1.1)
                + 0.007 * Math.sin(14.0 * theta + 2.3));
    }

    /** 山顶 5 个叠置塌陷破火山口，返回 {depth, rim}。 */
    private static double[] caldera(double x, double z) {
        double cx = x - 190.0;
        double cz = z - 260.0;
        double[] pits = {
                0.0, 0.0, 1220.0, 1100.0, 48.0,
                -1020.0, 440.0, 780.0, 710.0, 38.0,
                1050.0, 320.0, 720.0, 660.0, 35.0,
                -340.0, -820.0, 640.0, 610.0, 32.0,
                500.0, -880.0, 560.0, 520.0, 30.0
        };
        double depth = 0.0;
        double rim = 0.0;
        for (int i = 0; i < pits.length; i += 5) {
            double rr = Math.hypot((cx - pits[i]) / pits[i + 2], (cz - pits[i + 1]) / pits[i + 3]);
            depth = Math.max(depth, pits[i + 4] * (1.0 - ramp(0.68, 1.00, rr)));
            rim = Math.max(rim, 7.0 * gauss(rr - 1.02, 0.09));
        }
        return new double[]{depth, rim};
    }

    /** 是否属于奥林匹斯山群系（边界略内收，外圈留给陡崖/光环与原生地表过渡）。 */
    public static boolean isBiome(int bx, int bz) {
        double dx = bx - OX;
        double dz = bz - OZ;
        double ex = dx / 1.035;
        double ez = dz * 0.985;
        double r = Math.hypot(ex, ez);
        double theta = Math.atan2(ez, ex);
        double br = BIOME_R * (1.0 + 0.016 * Math.sin(5.0 * theta + 0.7)
                + 0.012 * Math.cos(9.0 * theta - 1.1));
        return r < br;
    }

    /** 绝对地表高度；山体外返回 0（由 surface.json 的 max() 接回原生地形）。 */
    public static double surfaceY(int bx, int bz) {
        double dx = bx - OX;
        double dz = bz - OZ;
        double ex = dx / 1.035;
        double ez = dz * 0.985;
        double r = Math.hypot(ex, ez);
        double theta = Math.atan2(ez, ex);
        double t = r / edgeRadius(theta);
        if (t >= 1.06) {
            return 0.0;
        }

        // 1) 宽缓盾坡：顶点近水平、向外渐陡
        double u = Math.min(1.0, t / 0.955);
        double shield = (SUMMIT_Y - BASE_Y - 42.0) * (1.0 - Math.pow(u, 1.72));

        // 2) 放射状熔岩流沟槽（噪声打断分枝）与低幅熔岩阶地
        double warp = 0.13 * fbm(bx / 1700.0, bz / 1700.0, 2101, 2103);
        double flowPhase = 27.0 * (theta + warp) + 0.0009 * r
                + 2.4 * fbm(bx / 3000.0, bz / 3000.0, 2109, 2113);
        double flow = Math.sin(flowPhase) * (0.45 + 0.55 * fbm(bx / 1100.0, bz / 1100.0, 2115, 2117));
        double broadLobe = vnoise(bx / 2200.0, bz / 2200.0, 2119);
        double flankDetail = (1.9 * flow + 3.2 * broadLobe)
                * ramp(0.12, 0.36, t) * (1.0 - ramp(0.88, 0.955, t));
        double bench = 0.55 * Math.sin(r * 0.009 + 2.0 * fbm(bx / 1800.0, bz / 1800.0, 2105, 2107))
                * (1.0 - ramp(0.86, 0.955, t));

        // 3) Olympus Rupes 基底不对称陡崖
        double asym = 0.62 + 0.38 * (0.5 + 0.5 * Math.sin(theta - 0.55));
        double scarp = 46.0 * asym * (1.0 - ramp(0.928, 0.962, t));

        // 4) 环状凹沟 + 西北/西/西南侧光环褶皱
        double moat = -16.0 * gauss(t - 0.995, 0.028);
        double aureoleSide = ramp(-0.35, 0.55, -Math.cos(theta + 0.25));
        double aureole = ramp(0.955, 0.985, t) * (1.0 - ramp(1.00, 1.055, t))
                * (0.25 + 0.75 * aureoleSide)
                * (5.0 * Math.sin(16.0 * theta + 1.8 * fbm(bx / 900.0, bz / 900.0, 2125, 2127))
                   + 4.0 * vnoise(bx / 420.0, bz / 420.0, 2111));

        // 5) 山顶破火山口群
        double[] cd = caldera(bx, bz);

        double h = BASE_Y + shield + flankDetail + bench + scarp + moat + aureole - cd[0] + cd[1];
        h += 4.0 * fbm(bx / 380.0, bz / 380.0, 2121, 2123) * (1.0 - ramp(0.0, 0.25, t));
        h = Math.min(SUMMIT_Y, h);
        return h * (1.0 - ramp(0.99, 1.06, t));
    }

    public static double smooth(double t) {
        double c = Math.min(1.0, Math.max(0.0, t));
        return c * c * (3.0 - 2.0 * c);
    }

    private static double ramp(double a, double b, double x) {
        return smooth((x - a) / (b - a));
    }

    private static double gauss(double v, double w) {
        return Math.exp(-(v / w) * (v / w));
    }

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

    private static double fbm(double x, double z, int s1, int s2) {
        return vnoise(x, z, s1) * 0.65 + vnoise(x, z, s2) * 0.35;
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
}
