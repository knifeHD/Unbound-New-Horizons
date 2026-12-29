package me.moltea.newhorizon.rocket;

import java.util.ArrayList;
import java.util.List;

/**
 * 太阳系统一星历与多体引力（纯 Java，无 Minecraft 依赖）。
 *
 * <p><b>2026-12-22 统一物理层</b>：以前星图用一套「地球中心 + 行星圆轨道」、实机飞行又只受当前中心天体二体引力，
 * 行星际阶段靠 {@code enterStandardEntry} 把火箭直接塞进目标 SOI（等于传送）。本类把星历和引力合成唯一事实源：</p>
 * <ul>
 *   <li><b>历元</b>：t=0 时地球位于日心 +Z 方向（{@code (0,0,1 AU)}），公转/自转自西向东；黄道面 = XZ 平面，+Y 为北。
 *       与旧星图 {@code StarMapScreen.bodyPos} 完全一致（水星/金星/火星/谷神星初始相位沿用 0.8/2.3/4.1/5.4 rad），
 *       所以旧存档时间轴不变；</li>
 *   <li><b>多体引力</b>：任何参考系下的相对加速度 = 中心天体二体引力 + 其他所有天体（太阳、行星、卫星）的潮汐项。
 *       这与「日心惯性系下对所有天体求和」在数学上完全等价，因此地球中心系里逃逸后的轨迹、目标中心系里的轨道、
 *       星图上的预测轨迹都是同一条真实 N 体轨道，不存在切换参考系时的状态跳变；</li>
 *   <li><b>SOI</b>：按真实引力影响球半径判定跨天体切系（只换坐标原点和速度基准，位置/速度连续）。</li>
 * </ul>
 */
public final class SolarEphemeris {

    private SolarEphemeris() {
    }

    /** 参与引力计算的全部天体（太阳 + 行星/矮行星 + 主要卫星），按初始化顺序。 */
    public static final CelestialBodies.Body[] BODIES = {
            CelestialBodies.SUN, CelestialBodies.MERCURY, CelestialBodies.VENUS, CelestialBodies.EARTH,
            CelestialBodies.MOON, CelestialBodies.MARS, CelestialBodies.CERES,
            CelestialBodies.JUPITER, CelestialBodies.IO, CelestialBodies.EUROPA,
            CelestialBodies.SATURN, CelestialBodies.ENCELADUS, CelestialBodies.TITAN,
            CelestialBodies.URANUS, CelestialBodies.MIRANDA,
            CelestialBodies.NEPTUNE, CelestialBodies.TRITON,
            CelestialBodies.PLUTO, CelestialBodies.CHARON
    };

    private static final double DAY = 86_400.0;

    /** 各天体初始相位（rad）；前四个与原星图一致，外行星取 J2000 平均黄经的近似值。 */
    public static double phaseOf(CelestialBodies.Body b) {
        if (b == CelestialBodies.MERCURY) return 0.8;
        if (b == CelestialBodies.VENUS) return 2.3;
        if (b == CelestialBodies.EARTH) return 0.0;
        if (b == CelestialBodies.MOON) return 0.0;
        if (b == CelestialBodies.MARS) return 4.1;
        if (b == CelestialBodies.CERES) return 5.4;
        if (b == CelestialBodies.JUPITER) return 0.62;
        if (b == CelestialBodies.SATURN) return 2.05;
        if (b == CelestialBodies.URANUS) return 3.42;
        if (b == CelestialBodies.NEPTUNE) return 4.85;
        if (b == CelestialBodies.PLUTO) return 1.15;
        if (b == CelestialBodies.IO) return 0.3;
        if (b == CelestialBodies.EUROPA) return 2.1;
        if (b == CelestialBodies.ENCELADUS) return 1.2;
        if (b == CelestialBodies.TITAN) return 3.9;
        if (b == CelestialBodies.MIRANDA) return 4.4;
        if (b == CelestialBodies.TRITON) return 0.9;
        if (b == CelestialBodies.CHARON) return 1.7;
        return 0.0;
    }

    /** 天体绕母体的角速度（rad/s；逆行卫星用负值）。 */
    private static double angularVel(CelestialBodies.Body b) {
        if (b == CelestialBodies.SUN || b.orbitRadius() <= 0.0 || b.orbitalPeriodDays() <= 0.0) {
            return 0.0;
        }
        double w = 2.0 * Math.PI / (b.orbitalPeriodDays() * DAY);
        return b == CelestialBodies.TRITON ? -w : w;
    }

    /** 日心惯性位置（m）。 */
    public static double[] helioPos(CelestialBodies.Body b, double t) {
        if (b == null || b == CelestialBodies.SUN) {
            return new double[]{0.0, 0.0, 0.0};
        }
        if (b.parent() != null) {
            double[] p = helioPos(b.parent(), t);
            double th = angularVel(b) * t + phaseOf(b);
            double r = b.orbitRadius();
            p[0] += r * Math.sin(th);
            p[2] += r * Math.cos(th);
            return p;
        }
        double th = angularVel(b) * t + phaseOf(b);
        double r = b.orbitRadius();
        return new double[]{r * Math.sin(th), 0.0, r * Math.cos(th)};
    }

    /** 日心惯性速度（m/s）。 */
    public static double[] helioVel(CelestialBodies.Body b, double t) {
        if (b == null || b == CelestialBodies.SUN) {
            return new double[]{0.0, 0.0, 0.0};
        }
        if (b.parent() != null) {
            double[] v = helioVel(b.parent(), t);
            double w = angularVel(b);
            double th = w * t + phaseOf(b);
            double r = b.orbitRadius();
            v[0] += w * r * Math.cos(th);
            v[2] += -w * r * Math.sin(th);
            return v;
        }
        double w = angularVel(b);
        double th = w * t + phaseOf(b);
        double r = b.orbitRadius();
        return new double[]{w * r * Math.cos(th), 0.0, -w * r * Math.sin(th)};
    }

    /** 相对地球的位置（星图/地心惯性系展示用，m）。 */
    public static double[] geoPos(CelestialBodies.Body b, double t) {
        if (b == CelestialBodies.EARTH) {
            return new double[]{0.0, 0.0, 0.0};
        }
        double[] p = helioPos(b, t);
        double[] e = helioPos(CelestialBodies.EARTH, t);
        return new double[]{p[0] - e[0], p[1] - e[1], p[2] - e[2]};
    }

    public static double[] geoVel(CelestialBodies.Body b, double t) {
        if (b == CelestialBodies.EARTH) {
            return new double[]{0.0, 0.0, 0.0};
        }
        double[] v = helioVel(b, t);
        double[] e = helioVel(CelestialBodies.EARTH, t);
        return new double[]{v[0] - e[0], v[1] - e[1], v[2] - e[2]};
    }

    /** b 相对 center 的位置（center → b，m）。 */
    public static double[] relPos(CelestialBodies.Body b, CelestialBodies.Body center, double t) {
        if (b == center) {
            return new double[]{0.0, 0.0, 0.0};
        }
        if (center == CelestialBodies.EARTH) {
            return geoPos(b, t);
        }
        double[] p = helioPos(b, t);
        double[] c = helioPos(center, t);
        return new double[]{p[0] - c[0], p[1] - c[1], p[2] - c[2]};
    }

    public static double[] relVel(CelestialBodies.Body b, CelestialBodies.Body center, double t) {
        if (b == center) {
            return new double[]{0.0, 0.0, 0.0};
        }
        if (center == CelestialBodies.EARTH) {
            return geoVel(b, t);
        }
        double[] p = helioVel(b, t);
        double[] c = helioVel(center, t);
        return new double[]{p[0] - c[0], p[1] - c[1], p[2] - c[2]};
    }

    /** 某中心系下的局部状态 → 日心惯性状态。 */
    public static double[] toHelio(CelestialBodies.Body center, double px, double py, double pz,
                                   double vx, double vy, double vz, double t) {
        double[] cp = helioPos(center == null ? CelestialBodies.EARTH : center, t);
        double[] cv = helioVel(center == null ? CelestialBodies.EARTH : center, t);
        return new double[]{cp[0] + px, cp[1] + py, cp[2] + pz, cv[0] + vx, cv[1] + vy, cv[2] + vz};
    }

    /** 日心惯性状态 → 某中心系局部状态（用于真实切入目标 SOI，不做任何状态重置）。 */
    public static double[] localOfHelio(CelestialBodies.Body center, double hx, double hy, double hz,
                                        double hvx, double hvy, double hvz, double t) {
        double[] cp = helioPos(center == null ? CelestialBodies.EARTH : center, t);
        double[] cv = helioVel(center == null ? CelestialBodies.EARTH : center, t);
        return new double[]{hx - cp[0], hy - cp[1], hz - cp[2], hvx - cv[0], hvy - cv[1], hvz - cv[2]};
    }

    /** 当前中心天体参考系下的开普勒轨道根数（中心 μ/半径按 centerBody，不是固定地球）。 */
    public static LunarFlight.Orbit orbitOf(LunarFlight.State s) {
        CelestialBodies.Body c = bodyFromId(s == null ? null : s.centerId());
        if (s == null) {
            return new LunarFlight.Orbit();
        }
        return LunarFlight.computeOrbitFor(c.mu(), c.radius(), s.px(), s.py(), s.pz(), s.vx(), s.vy(), s.vz());
    }

    /**
     * 星图/面板显示用状态（2026-12-27）：行星际转移途中（距当前中心天体超过其引力影响球 1.05 倍）
     * 把状态换算成「日心惯性系」（centerId="sun"），让星图轨道椭圆 / 远近日点 / 偏心率显示为真实的
     * 日心转移轨道；否则星图会把日心转移弹道按火星/地心二体算成一条「远地点∞、近地点为负、倾角 180°」
     * 的畸形双曲线（例如火星返航出发 20 天后仍显示火星中心系：高度 4.48M km、e=1.216、peri -1941 km）。
     * 位置与地心显示坐标完全等价（toHelio 后再减地球日心位置），不影响任何物理/节点/落点判定。
     */
    public static LunarFlight.State cruiseDisplayState(LunarFlight.State s) {
        if (s == null) {
            return null;
        }
        CelestialBodies.Body c = bodyFromId(s.centerId());
        if (c == CelestialBodies.SUN) {
            return s;
        }
        double r = Math.sqrt(s.px() * s.px() + s.py() * s.py() + s.pz() * s.pz());
        if (r <= soiRadius(c) * 1.05) {
            return s;
        }
        double t = s.missionTime();
        double[] h = toHelio(c, s.px(), s.py(), s.pz(), s.vx(), s.vy(), s.vz(), t);
        return new LunarFlight.State(h[0], h[1], h[2], h[3], h[4], h[5],
                s.prop0(), s.prop1(), s.prop2(), t, s.launched(), s.apDone(),
                s.pitchDeg(), s.headingDeg(), s.qw(), s.qx(), s.qy(), s.qz(),
                s.wx(), s.wy(), s.wz(), s.chuteDeployed(), s.chuteFill(), s.shieldDamage(),
                "sun", s.gearDeployed());
    }

    /** 任意中心系飞行状态 → 地心显示系位置（星图用；地球在原点，与 bodyPos 同一坐标）。 */
    public static double[] displayPos(LunarFlight.State s) {
        CelestialBodies.Body c = bodyFromId(s == null ? null : s.centerId());
        double t = s == null ? 0.0 : s.missionTime();
        return displayPos(c.id(), s == null ? 0.0 : s.px(), s == null ? 0.0 : s.py(),
                s == null ? 0.0 : s.pz(), t);
    }

    /** 中心天体局部位置（px,py,pz）+ 任务时刻 → 地心显示系位置（星图/轨迹统一坐标）。 */
    public static double[] displayPos(String centerId, double px, double py, double pz, double t) {
        CelestialBodies.Body c = bodyFromId(centerId);
        double[] cp = helioPos(c, t);
        double[] ep = helioPos(CelestialBodies.EARTH, t);
        return new double[]{cp[0] + px - ep[0], cp[1] + py - ep[1], cp[2] + pz - ep[2]};
    }

    /** 由天体 id 解析（供 State.centerId）。 */
    public static CelestialBodies.Body bodyFromId(String id) {
        return LunarFlight.centerFromId(id);
    }

    /** 引力影响球半径（m）。 */
    public static double soiRadius(CelestialBodies.Body b) {
        if (b == null) {
            return 1.0;
        }
        if (b == CelestialBodies.MERCURY) return 1.12E8;
        if (b == CelestialBodies.VENUS) return 6.16E8;
        if (b == CelestialBodies.EARTH) return 9.24E8;
        if (b == CelestialBodies.MOON) return 6.61E7;
        if (b == CelestialBodies.MARS) return 5.77E8;
        if (b == CelestialBodies.CERES) return 2.2E6;
        if (b == CelestialBodies.JUPITER) return 4.82E10;
        if (b == CelestialBodies.IO) return 7.4E6;
        if (b == CelestialBodies.EUROPA) return 9.7E6;
        if (b == CelestialBodies.SATURN) return 5.45E10;
        if (b == CelestialBodies.ENCELADUS) return 1.1E6;
        if (b == CelestialBodies.TITAN) return 7.6E7;
        if (b == CelestialBodies.URANUS) return 5.18E10;
        if (b == CelestialBodies.MIRANDA) return 1.5E6;
        if (b == CelestialBodies.NEPTUNE) return 8.68E10;
        if (b == CelestialBodies.TRITON) return 1.4E7;
        if (b == CelestialBodies.PLUTO) return 3.0E6;
        if (b == CelestialBodies.CHARON) return 1.6E6;
        return Math.max(b.radius() * 6.0, 1.0E6);
    }

    /** 以 center 为中心系时，火箭受到的全部「其他天体潮汐 + 间接项」加速度（相对 center 的非惯性系修正）。 */
    public static double[] tidalAccel(CelestialBodies.Body center, double x, double y, double z, double t) {
        double ax = 0.0, ay = 0.0, az = 0.0;
        CelestialBodies.Body c = center == null ? CelestialBodies.EARTH : center;
        for (CelestialBodies.Body j : BODIES) {
            if (j == c || j.mu() <= 0.0) {
                continue;
            }
            double[] rj = relPos(j, c, t);
            double rx = x - rj[0], ry = y - rj[1], rz = z - rj[2];
            double d2 = rx * rx + ry * ry + rz * rz;
            double R2 = rj[0] * rj[0] + rj[1] * rj[1] + rj[2] * rj[2];
            if (d2 < 1.0) {
                continue;
            }
            double d3 = d2 * Math.sqrt(d2);
            double R3 = R2 > 0.0 ? R2 * Math.sqrt(R2) : 1.0;
            // -μ (r - R)/|r-R|³ - μ R/|R|³
            ax += -j.mu() * rx / d3 - j.mu() * rj[0] / R3;
            ay += -j.mu() * ry / d3 - j.mu() * rj[1] / R3;
            az += -j.mu() * rz / d3 - j.mu() * rj[2] / R3;
        }
        return new double[]{ax, ay, az};
    }

    /** 全局日心惯性系下的 N 体加速度（太阳 + 所有行星/卫星）。 */
    public static double[] accelHelio(double x, double y, double z, double t) {
        return accelHelioExcept(x, y, z, t, null);
    }

    /** 同 {@link #accelHelio}，但忽略一个天体（中途修正射击时忽略目标行星自身引力，按拼接圆锥做日心瞄准）。 */
    public static double[] accelHelioExcept(double x, double y, double z, double t, CelestialBodies.Body exclude) {
        double ax = 0.0, ay = 0.0, az = 0.0;
        for (CelestialBodies.Body j : BODIES) {
            if (j == exclude) {
                continue;
            }
            double[] p = helioPos(j, t);
            double rx = x - p[0], ry = y - p[1], rz = z - p[2];
            double r2 = rx * rx + ry * ry + rz * rz;
            if (r2 < 1.0) {
                continue;
            }
            double r3 = r2 * Math.sqrt(r2);
            double g = -j.mu() / r3;
            ax += g * rx;
            ay += g * ry;
            az += g * rz;
        }
        return new double[]{ax, ay, az};
    }

    /**
     * 日心 N 体数值传播（RK4，自适应步长）——用于自动驾驶行星际中途修正的射击法，
     * 与实机 {@link LunarFlight#step} 使用完全相同的引力模型。
     *
     * @param rv      {x,y,z,vx,vy,vz} 日心状态（m, m/s）
     * @param tof     传播秒数
     * @param maxStep 最大步长（s）
     * @return 末状态 {x,y,z,vx,vy,vz}；若中途撞入某天体则返回 null
     */
    public static double[] propagateHelio(double[] rv, double tStart, double tof, double maxStep) {
        return propagateHelio(rv, tStart, tof, maxStep, null);
    }

    /** 同 {@link #propagateHelio}，忽略一个天体（目标行星）的引力与碰撞判定。 */
    public static double[] propagateHelio(double[] rv, double tStart, double tof, double maxStep, CelestialBodies.Body exclude) {
        if (rv == null || !(tof > 0.0)) {
            return rv == null ? null : rv.clone();
        }
        double[] s = rv.clone();
        double t = 0.0;
        int guard = 0;
        while (t < tof - 1.0E-6 && guard++ < 2_000_000) {
            double tAbs = tStart + t;
            double r = Math.sqrt(s[0] * s[0] + s[1] * s[1] + s[2] * s[2]);
            double v = Math.sqrt(s[3] * s[3] + s[4] * s[4] + s[5] * s[5]);
            // 距最近天体距离决定步长：贴近行星时用小步，深空用大步
            double dmin = 1.0E18;
            for (CelestialBodies.Body j : BODIES) {
                if (j == CelestialBodies.SUN) {
                    continue;
                }
                double[] p = helioPos(j, tAbs);
                double dx = s[0] - p[0], dy = s[1] - p[1], dz = s[2] - p[2];
                double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (d < dmin) {
                    dmin = d;
                }
            }
            // 远日点深空用大步长（按日心轨道周期自适应），贴近行星时用小步保证精度
            double dt = Math.min(maxStep, Math.max(60.0, 0.02 * r / Math.max(1.0, v)));
            if (dmin < 5.0E9) {
                dt = Math.min(dt, Math.max(2.0, 0.015 * dmin / Math.max(1.0, v)));
            }
            if (t + dt > tof) {
                dt = tof - t;
            }
            double[][] k = new double[4][];
            k[0] = derivHelioExcept(s, tAbs, exclude);
            k[1] = derivHelioExcept(addState(s, k[0], dt * 0.5), tAbs + dt * 0.5, exclude);
            k[2] = derivHelioExcept(addState(s, k[1], dt * 0.5), tAbs + dt * 0.5, exclude);
            k[3] = derivHelioExcept(addState(s, k[2], dt), tAbs + dt, exclude);
            for (int i = 0; i < 6; i++) {
                s[i] += dt / 6.0 * (k[0][i] + 2.0 * k[1][i] + 2.0 * k[2][i] + k[3][i]);
            }
            t += dt;
            // 撞天体保护
            for (CelestialBodies.Body j : BODIES) {
                if (j == exclude) {
                    continue;
                }
                double[] p = helioPos(j, tAbs + dt);
                double dx = s[0] - p[0], dy = s[1] - p[1], dz = s[2] - p[2];
                if (dx * dx + dy * dy + dz * dz < j.radius() * j.radius()) {
                    return null;
                }
            }
            if (!Double.isFinite(s[0]) || Math.abs(s[0]) > 1.0E14) {
                return null;
            }
        }
        return s;
    }

    private static double[] derivHelioExcept(double[] s, double t, CelestialBodies.Body exclude) {
        double[] a = accelHelioExcept(s[0], s[1], s[2], t, exclude);
        double r = Math.sqrt(s[0] * s[0] + s[1] * s[1] + s[2] * s[2]);
        if (r < CelestialBodies.SUN_RADIUS) {
            double rt = Math.max(r, CelestialBodies.SUN_RADIUS * 1.02);
            a = new double[]{-CelestialBodies.SUN_MU * s[0] / (rt * rt * rt), 0.0, -CelestialBodies.SUN_MU * s[2] / (rt * rt * rt)};
        }
        return new double[]{s[3], s[4], s[5], a[0], a[1], a[2]};
    }

    private static double[] derivHelio(double[] s, double t) {
        double[] a = accelHelio(s[0], s[1], s[2], t);
        double r = Math.sqrt(s[0] * s[0] + s[1] * s[1] + s[2] * s[2]);
        double rt = Math.max(r, CelestialBodies.SUN_RADIUS * 1.02);
        // 太阳半径内视为不可穿越（accel 已包含太阳，但避免奇点）
        if (r < CelestialBodies.SUN_RADIUS) {
            a = new double[]{-CelestialBodies.SUN_MU * s[0] / (rt * rt * rt), 0.0, -CelestialBodies.SUN_MU * s[2] / (rt * rt * rt)};
        }
        return new double[]{s[3], s[4], s[5], a[0], a[1], a[2]};
    }

    private static double[] addState(double[] s, double[] k, double h) {
        return new double[]{s[0] + k[0] * h, s[1] + k[1] * h, s[2] + k[2] * h,
                s[3] + k[3] * h, s[4] + k[4] * h, s[5] + k[5] * h};
    }

    /** 某天体的全部直接子卫星。 */
    public static List<CelestialBodies.Body> childrenOf(CelestialBodies.Body parent) {
        List<CelestialBodies.Body> out = new ArrayList<>();
        if (parent == null) {
            return out;
        }
        for (CelestialBodies.Body b : BODIES) {
            if (b.parent() == parent) {
                out.add(b);
            }
        }
        return out;
    }

    /** 全部可着陆/可进入 SOI 的天体（除太阳、地球母星）。 */
    public static List<CelestialBodies.Body> destinations() {
        List<CelestialBodies.Body> out = new ArrayList<>();
        for (CelestialBodies.Body b : BODIES) {
            if (b != CelestialBodies.SUN && b != CelestialBodies.EARTH) {
                out.add(b);
            }
        }
        return out;
    }
}
