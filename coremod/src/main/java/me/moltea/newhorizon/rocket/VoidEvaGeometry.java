package me.moltea.newhorizon.rocket;

/**
 * 虚空 EVA 太空行走的火箭碰撞体积（真实圆柱/胶囊体，按当前分级与真实飞行姿态）。
 * 火箭固定显示/碰撞在虚空锚点（与玩家同一惯性速度一起滑行，相对位置不变）。
 */
public final class VoidEvaGeometry {

    private VoidEvaGeometry() {
    }

    /** 虚空世界里的火箭视觉中心（箭体视觉重心，单位方块）。 */
    public static final double CENTER_X = VoidDimension.ANCHOR_X;
    public static final double CENTER_Y = VoidDimension.ANCHOR_Y;
    public static final double CENTER_Z = VoidDimension.ANCHOR_Z;
    /** 玩家碰撞半径（方块）。 */
    public static final double PLAYER_RADIUS = 0.38;

    /** 箭体半径（方块）：登月 2.05、质子 1.75（模型宽度量级）。 */
    public static double rocketRadius(RocketKind kind) {
        return kind == RocketKind.PROTON ? 1.75 : 2.05;
    }

    /** 剩余箭体沿模型 +Y（箭尖方向）相对视觉重心的起止（方块，模型 16px = 1 方块）。 */
    public static double[] extentY(RocketKind kind, int stageMask) {
        int mask = stageMask == 0 ? kind.allMask() : stageMask;
        double bottom = (kind.bottomPx(mask) - kind.centerPx(mask)) / 16.0;
        double top = (kind.topPx(mask) - kind.centerPx(mask)) / 16.0;
        if (top < bottom + 0.5) {
            top = bottom + 0.5;
        }
        return new double[]{bottom, top};
    }

    /**
     * 把点 (x,y,z) 推出火箭碰撞胶囊（圆柱轴=箭体纵轴，两端半球帽）。
     *
     * @return 修正后的世界坐标 {x,y,z}；未碰撞返回 null
     */
    public static double[] pushOut(double x, double y, double z, LunarFlight.State s,
                                   RocketKind kind, int stageMask) {
        if (s == null) {
            return null;
        }
        double[] M = VoidFlightFrame.modelToWorld(s); // model→world，行主序；world→model = M^T
        double wx = x - CENTER_X, wy = y - CENTER_Y, wz = z - CENTER_Z;
        double lx = M[0] * wx + M[3] * wy + M[6] * wz;
        double ly = M[1] * wx + M[4] * wy + M[7] * wz;
        double lz = M[2] * wx + M[5] * wy + M[8] * wz;
        double[] ext = extentY(kind, stageMask);
        double y0 = ext[0], y1 = ext[1];
        double rad = rocketRadius(kind) + PLAYER_RADIUS;
        // 轴上最近点
        double cy = Math.max(y0, Math.min(y1, ly));
        double dx = lx;
        double dy = ly - cy;
        double dz = lz;
        double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (d >= rad) {
            return null;
        }
        if (d < 1.0E-5) {
            dx = 1.0;
            dy = 0.0;
            dz = 0.0;
            d = 1.0;
        }
        double k = rad / d;
        double nx = dx * k;
        double ny = cy + dy * k;
        double nz = dz * k;
        return new double[]{
                CENTER_X + M[0] * nx + M[1] * ny + M[2] * nz,
                CENTER_Y + M[3] * nx + M[4] * ny + M[5] * nz,
                CENTER_Z + M[6] * nx + M[7] * ny + M[8] * nz};
    }

    /**
     * 玩家视线（世界坐标眼位 + 单位前向）是否对准火箭本体（EVA 右键加注判定）：
     * 沿视线以 0.05 格步长在 {@code reach} 格内采样，任一点落入火箭圆柱（按当前姿态/剩余分级）
     * 半径 + 0.45 格余量、Y 范围 [y0-0.35, y1+0.35] 即判定「面向火箭」。
     */
    public static boolean rayAimsAtRocket(double ex, double ey, double ez, double fx, double fy, double fz,
                                          LunarFlight.State s, RocketKind kind, int stageMask, double reach) {
        if (s == null) {
            return false;
        }
        double l = Math.sqrt(fx * fx + fy * fy + fz * fz);
        if (l < 1.0E-9) {
            return false;
        }
        fx /= l;
        fy /= l;
        fz /= l;
        double[] M = VoidFlightFrame.modelToWorld(s);
        double[] ext = extentY(kind, stageMask);
        double y0 = ext[0] - 0.35, y1 = ext[1] + 0.35;
        double rad = rocketRadius(kind) + 0.45;
        double step = 0.05;
        for (double t = 0.0; t <= reach + 1.0E-9; t += step) {
            double wx = ex + fx * t - CENTER_X;
            double wy = ey + fy * t - CENTER_Y;
            double wz = ez + fz * t - CENTER_Z;
            // world → model = M^T（modelToWorld 的转置）
            double lx = M[0] * wx + M[3] * wy + M[6] * wz;
            double ly = M[1] * wx + M[4] * wy + M[7] * wz;
            double lz = M[2] * wx + M[5] * wy + M[8] * wz;
            if (ly >= y0 && ly <= y1) {
                double rr = Math.sqrt(lx * lx + lz * lz);
                if (rr <= rad) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 2026-12-25：EVA 回舱判定「靠近火箭」：玩家位置到火箭碰撞圆柱面的距离 <= margin 格。
     */
    public static boolean nearRocket(double x, double y, double z, LunarFlight.State s,
                                     RocketKind kind, int stageMask, double margin) {
        if (s == null) {
            return false;
        }
        double[] M = VoidFlightFrame.modelToWorld(s); // model→world，world→model = M^T
        double wx = x - CENTER_X, wy = y - CENTER_Y, wz = z - CENTER_Z;
        double lx = M[0] * wx + M[3] * wy + M[6] * wz;
        double ly = M[1] * wx + M[4] * wy + M[7] * wz;
        double lz = M[2] * wx + M[5] * wy + M[8] * wz;
        double[] ext = extentY(kind, stageMask);
        double cy = Math.max(ext[0], Math.min(ext[1], ly));
        double dx = lx, dy = ly - cy, dz = lz;
        double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
        return d <= rocketRadius(kind) + PLAYER_RADIUS + Math.max(0.0, margin);
    }

    /** 火箭表面外侧一个安全出舱点（朝世界 +X 方向，半径再留 0.7 格）。 */
    public static double[] hatchSpawn() {
        double r = 2.05 + PLAYER_RADIUS + 0.7;
        return new double[]{CENTER_X + r, CENTER_Y + 2.0, CENTER_Z};
    }
}
