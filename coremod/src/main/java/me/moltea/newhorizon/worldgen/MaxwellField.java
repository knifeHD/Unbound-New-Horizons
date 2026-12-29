package me.moltea.newhorizon.worldgen;

/**
 * 金星标志性单体：麦克斯韦山脉（Maxwell Montes，金星最高点 11 km）＋
 * 拉克希米高原（Lakshmi Planum），按真实经纬度定位，全维度仅此一处。
 *
 * <pre>
 *   Maxwell Montes : 65.2°N, 3.2°E  -> (3556, -72444)
 *   Lakshmi Planum : 70.0°N, 340.0°E -> (-22222, -77778)
 *   1° = 100000/90 = 1111.11 格（与火星极冠/奥林匹斯山同一映射比例）
 * </pre>
 *
 * <p>麦克斯韦山脉沿南北向延伸、强烈平行褶皱脊（dorsa），东南坡带 Cleopatra
 * 撞击坑；西侧与平坦的拉克希米高原连续相接，外缘平滑归零，与原生金星地形无缝衔接。
 */
public final class MaxwellField {

    public static final double CENTER_X = 3556.0;
    public static final double CENTER_Z = -72444.0;
    public static final double LAKSHMI_X = -22222.0;
    public static final double LAKSHMI_Z = -77778.0;
    public static final double SUMMIT_Y = 315.0;
    private static final double PLATEAU_Y = 124.0;

    private MaxwellField() {
    }

    /** 山体覆盖权重 0~1（供压平基底与群系源共享）。 */
    public static double capWeight(int bx, int bz) {
        double wM = maxwellBody(bx, bz);
        double wL = lakshmiBody(bx, bz);
        return Math.max(wM, wL);
    }

    public static boolean isBiome(int bx, int bz) {
        return capWeight(bx, bz) > 0.32;
    }

    /** 绝对目标地表高度（山体外平滑归零，在 surface.json 最外层取 max，由原生地表接管）。 */
    public static double surfaceY(int bx, int bz) {
        double x = bx, z = bz;
        double wL = lakshmiBody(bx, bz);
        double wM = maxwellBody(bx, bz);
        double w = Math.max(wL, wM);
        if (w <= 1.0e-4) {
            return 0.0;
        }

        // 拉克希米高原：平坦宽阔、微弱起伏
        double hPlateau = wL * (PLATEAU_Y - 90.0 + 2.5 * VenusGeoField.vnoise(x / 3200.0, z / 3200.0, 2101));

        // 麦克斯韦山脉：不对称陡峭山体 + 南北向平行褶皱脊（dorsa）
        double dx = (x - CENTER_X) / 4600.0;
        double dz = (z - CENTER_Z) / 7200.0;
        double r = Math.hypot(dx, dz);
        double dome = 1.0 - VenusGeoField.ramp(0.06, 0.96, r);
        double ridge = Math.sin((x - CENTER_X) / 520.0 + 1.5 * VenusGeoField.vnoise(x / 2600.0, z / 2600.0, 2103));
        double fold = (7.0 * ridge + 3.0 * VenusGeoField.vnoise(x / 1100.0, z / 1100.0, 2105))
                * dome * (1.0 - VenusGeoField.ramp(0.80, 1.0, r));
        double hMountain = Math.pow(dome, 1.35) * (SUMMIT_Y - PLATEAU_Y) + fold;

        // 基底随权重平滑出现，w→0 时整体归零，与原生地表无缝衔接
        double h = 90.0 * VenusGeoField.smooth(w / 0.25) + hPlateau + hMountain;

        // Cleopatra 撞击坑（Maxwell 东南坡，约 105 km 直径）
        double cx = CENTER_X + 5200.0, cz = CENTER_Z + 4600.0;
        double cr = Math.hypot((x - cx) / 1650.0, (z - cz) / 1650.0);
        if (cr < 1.35) {
            double bowl = 1.0 - VenusGeoField.ramp(0.35, 1.02, cr);
            double rim = Math.exp(-Math.pow((cr - 1.02) / 0.12, 2.0));
            double peak = Math.exp(-Math.pow(cr / 0.16, 2.0));
            h += (-15.0 * bowl + 7.0 * rim + 5.0 * peak) * VenusGeoField.smooth(w / 0.25);
        }
        return Math.max(0.0, Math.min(SUMMIT_Y, h));
    }

    private static double maxwellBody(int bx, int bz) {
        double dx = (bx - CENTER_X) / 4600.0;
        double dz = (bz - CENTER_Z) / 7200.0;
        double r = Math.hypot(dx, dz);
        return 1.0 - VenusGeoField.ramp(0.72, 1.18, r);
    }

    private static double lakshmiBody(int bx, int bz) {
        double dx = (bx - LAKSHMI_X) / 9000.0;
        double dz = (bz - LAKSHMI_Z) / 9000.0;
        double r = Math.hypot(dx, dz);
        return 1.0 - VenusGeoField.ramp(0.80, 1.18, r);
    }
}
