package me.moltea.newhorizon.rocket;

/**
 * 虚空渲染 / EVA / 碰撞共用的姿态与坐标架数学（纯 Java，无 Minecraft 依赖）。
 *
 * <ul>
 *   <li>轨道局部系 L = (E 顺行, R 径向向外, N 轨道法向)，N = R × E；</li>
 *   <li>相机环绕空间 B = (E, R, -N)（右手系，+Y=径向）；</li>
 *   <li>虚空维度世界坐标 D：着色器把 D 映射为 L=(D.z, D.y, D.x)，即 D=(x=N, y=R, z=E)；</li>
 *   <li>火箭姿态来自 {@link LunarFlight.State} 的四元数（体→惯性，箭尖 = 体 +Z；模型 +Y=箭尖）。</li>
 * </ul>
 */
public final class VoidFlightFrame {

    private VoidFlightFrame() {
    }

    /** 轨道局部系三行（行主序 3×3）：第 0 行 E、第 1 行 R、第 2 行 N（惯性系分量）。 */
    public static double[] orbitalFrame(LunarFlight.State s) {
        double px = s.px(), py = s.py(), pz = s.pz();
        double vx = s.vx(), vy = s.vy(), vz = s.vz();
        double r = Math.sqrt(px * px + py * py + pz * pz);
        if (r < 1.0) {
            return new double[]{1, 0, 0, 0, 1, 0, 0, 0, 1};
        }
        double rx = px / r, ry = py / r, rz = pz / r;
        double vr = vx * rx + vy * ry + vz * rz;
        double ex = vx - vr * rx, ey = vy - vr * ry, ez = vz - vr * rz;
        double el = Math.sqrt(ex * ex + ey * ey + ez * ez);
        if (el < 1.0E-6) {
            double ax = Math.abs(ry) < 0.9 ? 0.0 : 1.0;
            double ay = Math.abs(ry) < 0.9 ? 1.0 : 0.0;
            double d = ax * rx + ay * ry;
            ex = ax - d * rx;
            ey = ay - d * ry;
            ez = -d * rz;
            el = Math.sqrt(ex * ex + ey * ey + ez * ez);
            if (el < 1.0E-9) {
                return new double[]{1, 0, 0, 0, 1, 0, 0, 0, 1};
            }
        }
        ex /= el;
        ey /= el;
        ez /= el;
        double nx = ry * ez - rz * ey;
        double ny = rz * ex - rx * ez;
        double nz = rx * ey - ry * ex;
        return new double[]{ex, ey, ez, rx, ry, rz, nx, ny, nz};
    }

    /** 当前实际姿态四元数（状态里退化为 0 时按指令 pitch/heading 补算）；返回 {w,x,y,z}。 */
    public static double[] attitudeQuat(LunarFlight.State s) {
        double qw = s.qw(), qx = s.qx(), qy = s.qy(), qz = s.qz();
        double n = qw * qw + qx * qx + qy * qy + qz * qz;
        if (n < 0.25) {
            return RocketAttitude.quatFromPitchHeading(s.px(), s.py(), s.pz(),
                    LunarFlight.statePitchDeg(s), LunarFlight.stateHeadingDeg(s));
        }
        double inv = 1.0 / Math.sqrt(n);
        return new double[]{qw * inv, qx * inv, qy * inv, qz * inv};
    }

    /** 模型→轨道局部 L(E,R,N) 旋转矩阵（行主序 3×3）。模型 +Y=箭尖→四元数 Z 轴，mX=Xb，mZ=-Yb。 */
    public static double[] modelToLocalL(LunarFlight.State s) {
        double[] f = orbitalFrame(s);
        double[] q = attitudeQuat(s);
        double[] R = RocketAttitude.rotMatrix(q[0], q[1], q[2], q[3]); // 体→惯性（行主序）
        double[] mX = {R[0], R[3], R[6]};
        double[] mY = {R[2], R[5], R[8]};
        double[] mZ = {-R[1], -R[4], -R[7]};
        double[][] col = {mX, mY, mZ};
        double[] out = new double[9];
        for (int row = 0; row < 3; row++) {
            double ax = f[row * 3], ay = f[row * 3 + 1], az = f[row * 3 + 2];
            for (int c = 0; c < 3; c++) {
                out[row * 3 + c] = col[c][0] * ax + col[c][1] * ay + col[c][2] * az;
            }
        }
        return out;
    }

    /** 模型→相机环绕空间 B=(E,R,-N)（行主序 3×3）：软光栅渲染使用。 */
    public static double[] modelToB(LunarFlight.State s) {
        double[] L = modelToLocalL(s);
        double[] out = L.clone();
        out[6] = -L[6];
        out[7] = -L[7];
        out[8] = -L[8];
        return out;
    }

    /** 模型→虚空维度世界坐标 D=(N,R,E)（行主序 3×3）：EVA 实体的 GeckoLib 渲染与碰撞体积使用。 */
    public static double[] modelToWorld(LunarFlight.State s) {
        double[] L = modelToLocalL(s);
        double[] out = new double[9];
        out[0] = L[6]; out[1] = L[7]; out[2] = L[8];
        out[3] = L[3]; out[4] = L[4]; out[5] = L[5];
        out[6] = L[0]; out[7] = L[1]; out[8] = L[2];
        return out;
    }

    /** 行主序 3×3 旋转矩阵 → 四元数 {w,x,y,z}（正交矩阵）。 */
    public static double[] quatFromRowMajor(double[] m) {
        double m00 = m[0], m01 = m[1], m02 = m[2];
        double m10 = m[3], m11 = m[4], m12 = m[5];
        double m20 = m[6], m21 = m[7], m22 = m[8];
        double tr = m00 + m11 + m22;
        double w, x, y, z;
        if (tr > 0.0) {
            double S = Math.sqrt(tr + 1.0) * 2.0;
            w = 0.25 * S;
            x = (m21 - m12) / S;
            y = (m02 - m20) / S;
            z = (m10 - m01) / S;
        } else if (m00 > m11 && m00 > m22) {
            double S = Math.sqrt(Math.max(1.0E-12, 1.0 + m00 - m11 - m22)) * 2.0;
            w = (m21 - m12) / S;
            x = 0.25 * S;
            y = (m01 + m10) / S;
            z = (m02 + m20) / S;
        } else if (m11 > m22) {
            double S = Math.sqrt(Math.max(1.0E-12, 1.0 + m11 - m00 - m22)) * 2.0;
            w = (m02 - m20) / S;
            x = (m01 + m10) / S;
            y = 0.25 * S;
            z = (m12 + m21) / S;
        } else {
            double S = Math.sqrt(Math.max(1.0E-12, 1.0 + m22 - m00 - m11)) * 2.0;
            w = (m10 - m01) / S;
            x = (m02 + m20) / S;
            y = (m12 + m21) / S;
            z = 0.25 * S;
        }
        double n = Math.sqrt(w * w + x * x + y * y + z * z);
        if (n < 1.0E-9) {
            return new double[]{1, 0, 0, 0};
        }
        return new double[]{w / n, x / n, y / n, z / n};
    }
}
