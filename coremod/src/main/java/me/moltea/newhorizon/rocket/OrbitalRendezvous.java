package me.moltea.newhorizon.rocket;

import java.util.ArrayList;
import java.util.List;

/**
 * 轨道交会规划与制导（2026-12-26 新增，纯 Java，无 Minecraft 依赖）：
 * 对两架已入轨飞行器求解「若干整圈 + 末端转移」的多圈 Lambert 交会轨道，
 * 供对接程序在 200 km 以上远距离（同轨道不同相位 / 不同高度等）自动交会使用。
 *
 * <p>核心约束：转移轨道本身必须是一条不与中心天体相撞的真实椭圆轨道
 * （近地点 ≥ 安全高度、远地点 ≤ 上限），据此算出的 Δv 才是实际可执行的，
 * 而不是把相对速度直接抵消的“蛮力”估算。</p>
 */
public final class OrbitalRendezvous {

    private OrbitalRendezvous() {
    }

    /** 允许中途整圈数上限（地球 200 km 约 88 min/圈 → 12 圈约 17.6 h）。 */
    public static final int MAX_REVS = 12;
    /** 规划代价中的时间权重（m/s per s）：Δv 优先，只对同 Δv 数量级内过长等待略作惩罚。 */
    public static final double TIME_WEIGHT = 0.02;
    /** 允许转移轨道远地点上限（相对地表高度，m）。 */
    public static final double MAX_APO_ALT_M = 20_000_000.0;
    /** 有大气天体：近地点至少高出地表 80 km（地球大气层顶 70 km，避免再入烧毁）。 */
    public static final double MIN_PERI_ALT_ATMO = 80_000.0;
    /** 无大气天体：近地点至少高出地表 10 km（避开地形）。 */
    public static final double MIN_PERI_ALT_AIRLESS = 10_000.0;

    private static final double Z_MAX = 4.0 * Math.PI * Math.PI * 0.9995;
    private static final double GOLD = (Math.sqrt(5.0) - 1.0) / 2.0;

    /** 一条可行的交会转移轨道（从当前位置出发，经 revs 整圈后到达 r2）。 */
    public static final class Solution {
        public final double[] v1;
        public final double[] v2;
        public final int revs;
        public final double dv1;
        public final double dv2;
        public final double totalDv;
        public final double tof;
        public final double periAlt;
        public final double apoAlt;

        Solution(double[] v1, double[] v2, int revs, double dv1, double dv2, double tof,
                 double periAlt, double apoAlt) {
            this.v1 = v1;
            this.v2 = v2;
            this.revs = revs;
            this.dv1 = dv1;
            this.dv2 = dv2;
            this.totalDv = dv1 + dv2;
            this.tof = tof;
            this.periAlt = periAlt;
            this.apoAlt = apoAlt;
        }
    }

    /** 规划结果（不可行时 feasible=false，minNeedDv 给出所有几何可行方案里最小的 Δv 需求）。 */
    public static final class Plan {
        public boolean feasible = false;
        public Solution sol;
        public double tof = 0.0;
        /** 以发起规划时的 missionTime 为基准的到达时刻（missionTime 秒）。 */
        public double arrivalTime = -1.0;
        /** 目标到达时刻的预测状态 {px,py,pz,vx,vy,vz}。 */
        public double[] targetArrival;
        /** 实际需要的总 Δv 估计（含到达时速度匹配与终端停靠余量：totalDv + 3.5*dv2 + 80）；无候选时 +Inf。 */
        public double minNeedDv = Double.POSITIVE_INFINITY;
        /** 选中方案的上述总 Δv 估计（HUD/状态文案展示口径）。 */
        public double needDv = 0.0;
        /** 不可行原因（用于 HUD/聊天提示）。 */
        public String reason = "";
    }

    // ── 向量工具 ────────────────────────────────────────────────────────

    private static double[] cross(double[] a, double[] b) {
        return new double[]{a[1] * b[2] - a[2] * b[1],
                a[2] * b[0] - a[0] * b[2],
                a[0] * b[1] - a[1] * b[0]};
    }

    private static double dot(double[] a, double[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    private static double norm(double[] a) {
        return Math.sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2]);
    }

    // ── Stumpff 函数 ────────────────────────────────────────────────────

    private static double stumpffC(double z) {
        if (z > 1.0e-6) {
            double s = Math.sqrt(z);
            return (1.0 - Math.cos(s)) / z;
        }
        if (z < -1.0e-6) {
            double s = Math.sqrt(-z);
            return (Math.cosh(s) - 1.0) / (-z);
        }
        // 泰勒展开（含 z² 项，小 z 时精度足够）
        return 0.5 - z / 24.0 + z * z / 720.0 - z * z * z / 40320.0;
    }

    private static double stumpffS(double z) {
        if (z > 1.0e-6) {
            double s = Math.sqrt(z);
            return (s - Math.sin(s)) / (z * s);
        }
        if (z < -1.0e-6) {
            double s = Math.sqrt(-z);
            return (Math.sinh(s) - s) / ((-z) * s);
        }
        return 1.0 / 6.0 - z / 120.0 + z * z / 5040.0 - z * z * z / 362880.0;
    }

    // ── 多圈 Lambert 求解 ───────────────────────────────────────────────

    /** 几何参数（r1/r2 标量半径、A 系数）；无效返回 null。 */
    private static final class Geom {
        final double r1;
        final double r2;
        final double A;

        Geom(double r1, double r2, double A) {
            this.r1 = r1;
            this.r2 = r2;
            this.A = A;
        }
    }

    private static Geom geometry(double[] r1v, double[] r2v, double[] hNormal, double ropeLenEps) {
        double r1 = norm(r1v);
        double r2 = norm(r2v);
        if (!(r1 > 1.0) || !(r2 > 1.0)) {
            return null;
        }
        double cosd = dot(r1v, r2v) / (r1 * r2);
        cosd = Math.max(-1.0, Math.min(1.0, cosd));
        double ang = Math.acos(cosd);
        double[] cr = cross(r1v, r2v);
        double hn = hNormal == null ? 0.0 : dot(cr, hNormal);
        double dnu = hn >= 0.0 ? ang : (2.0 * Math.PI - ang);
        if (dnu < ropeLenEps || dnu > 2.0 * Math.PI - ropeLenEps) {
            return null;
        }
        double denom = 1.0 - Math.cos(dnu);
        if (denom < 1.0e-12) {
            return null;
        }
        double A = Math.sin(dnu) * Math.sqrt(r1 * r2 / denom);
        if (!Double.isFinite(A) || Math.abs(A) < 1.0e-6) {
            return null;
        }
        return new Geom(r1, r2, A);
    }

    /**
     * 计算给定 z、整圈数 revs 的飞行时间；无效返回 NaN。
     * outY[0] 返回 y 值（用于后续求 v1/v2）。
     */
    private static double lamTime(double z, Geom g, int revs, double tof, double mu, double[] outY) {
        double C = stumpffC(z);
        double S = stumpffS(z);
        if (!(C > 1.0e-14)) {
            return Double.NaN;
        }
        double sqrtC = Math.sqrt(C);
        double y = g.r1 + g.r2 + g.A * (z * S - 1.0) / sqrtC;
        if (!(y > 0.0) || !Double.isFinite(y)) {
            return Double.NaN;
        }
        if (outY != null) {
            outY[0] = y;
        }
        double chi = Math.sqrt(y / C);
        double t = (chi * chi * chi * S + g.A * Math.sqrt(y)) / Math.sqrt(mu);
        if (revs > 0) {
            double alpha = z * C / y;
            if (!(alpha > 1.0e-16)) {
                return Double.NaN;
            }
            t += revs * 2.0 * Math.PI / (Math.sqrt(mu) * Math.pow(alpha, 1.5));
        }
        return t;
    }

    /** 最大化 alpha(z)=zC/y（用于找到多圈时间函数的极小值点）。 */
    private static double findZPeak(Geom g) {
        double a = 1.0e-11;
        double b = Z_MAX;
        for (int i = 0; i < 46; i++) {
            double c1 = b - GOLD * (b - a);
            double c2 = a + GOLD * (b - a);
            if (alphaOf(c1, g) < alphaOf(c2, g)) {
                a = c1;
            } else {
                b = c2;
            }
        }
        return 0.5 * (a + b);
    }

    private static double alphaOf(double z, Geom g) {
        double C = stumpffC(z);
        double S = stumpffS(z);
        if (!(C > 1.0e-14)) {
            return -1.0e300;
        }
        double y = g.r1 + g.r2 + g.A * (z * S - 1.0) / Math.sqrt(C);
        if (!(y > 0.0) || !Double.isFinite(y)) {
            return -1.0e300;
        }
        return z * C / y;
    }

    /** 在 [zA,zB] 内二分求 T(z)=tof；T(zA) 与 T(zB) 异号（无效值按 +∞ 处理）。 */
    private static double bisectZ(Geom g, int revs, double tof, double mu, double zA, double zB, boolean aAbove) {
        double lo = zA;
        double hi = zB;
        for (int i = 0; i < 52; i++) {
            double mid = 0.5 * (lo + hi);
            double t = lamTime(mid, g, revs, tof, mu, null);
            // 判定 mid 在“T > tof”一侧还是“T < tof”一侧
            boolean above = !(t <= tof); // NaN 视为 above
            if (aAbove) {
                if (above) {
                    lo = mid;
                } else {
                    hi = mid;
                }
            } else {
                if (above) {
                    hi = mid;
                } else {
                    lo = mid;
                }
            }
        }
        return 0.5 * (lo + hi);
    }

    /**
     * 求给定到达点/时间的所有可行多圈 Lambert 解（0 圈也会尝试；仅返回不撞中心天体的椭圆转移轨道）。
     */
    public static List<Solution> solveAll(double[] r1v, double[] v1c, double[] r2v, double[] v2c,
                                          double tof, double mu, double[] hNormal, int maxRevs,
                                          double minPeriR, double maxApoR, double bodyRadius) {
        List<Solution> out = new ArrayList<>();
        if (!(tof > 1.0e-3) || !(mu > 0.0)) {
            return out;
        }
        Geom g = geometry(r1v, r2v, hNormal, 1.0e-4);
        if (g == null) {
            return out;
        }
        double zPeak = findZPeak(g);
        double tPeak0 = lamTime(zPeak, g, 0, tof, mu, null);
        double minOrbitT = 2.0 * Math.PI * Math.sqrt(minPeriR * minPeriR * minPeriR / mu);
        double[] yTmp = new double[1];

        for (int revs = 0; revs <= maxRevs; revs++) {
            if (revs > 0 && tof < revs * minOrbitT * 0.999) {
                continue;
            }
            double[] zRoots = new double[2];
            int nRoots = 0;
            if (revs == 0) {
                // T0(z) 在 (0, Z_MAX] 单调递增：若 zPeak 处 T 仍大于 tof，则解在 (0,zPeak) 内；
                // 一般 zPeak 只是多圈最小周期点，对 0 圈取整段 [zLo, Z_MAX] 二分即可。
                double lo = 1.0e-10;
                double tLo = lamTime(lo, g, 0, tof, mu, null);
                // 若极小 z 处因数值无效（y<=0），逐步放大下界直到有效；数值无效视为 T=+∞
                int guard = 0;
                while (Double.isNaN(tLo) && guard++ < 60) {
                    lo *= 4.0;
                    if (lo >= Z_MAX) {
                        break;
                    }
                    tLo = lamTime(lo, g, 0, tof, mu, null);
                }
                if (Double.isNaN(tLo)) {
                    continue;
                }
                double hi = Z_MAX;
                double tHi = lamTime(hi, g, 0, tof, mu, null);
                if (Double.isNaN(tHi) || tHi < tof) {
                    continue;
                }
                if (tLo > tof) {
                    continue; // 所需时间比抛物线极限还短（双曲转移，不支持）
                }
                // T 递增：Toast(lo) < tof < T(hi)
                double z = bisectZ(g, 0, tof, mu, lo, hi, false);
                zRoots[nRoots++] = z;
            } else {
                double tPeak = lamTime(zPeak, g, revs, tof, mu, null);
                if (Double.isNaN(tPeak) || tPeak > tof) {
                    continue; // 低于最小飞行时间：无解
                }
                // 左根：T 从无穷降到 tPeak（递减段）
                double lo = 1.0e-11;
                double tLo = lamTime(lo, g, revs, tof, mu, null);
                int guard = 0;
                while ((Double.isNaN(tLo) || tLo <= tof) && guard++ < 80) {
                    lo *= 3.0;
                    if (lo >= zPeak) {
                        break;
                    }
                    tLo = lamTime(lo, g, revs, tof, mu, null);
                }
                if (!Double.isNaN(tLo) && tLo > tof && lo < zPeak) {
                    zRoots[nRoots++] = bisectZ(g, revs, tof, mu, lo, zPeak, true);
                }
                // 右根：T 从 tPeak 升到无穷（递增段）
                double z = bisectZ(g, revs, tof, mu, zPeak, Z_MAX, false);
                if (nRoots == 0 || Math.abs(z - zRoots[0]) > 1.0e-7) {
                    zRoots[nRoots++] = z;
                }
            }

            for (int k = 0; k < nRoots; k++) {
                double z = zRoots[k];
                double t = lamTime(z, g, revs, tof, mu, yTmp);
                if (Double.isNaN(t)) {
                    continue;
                }
                double y = yTmp[0];
                double C = stumpffC(z);
                double chi = Math.sqrt(y / C);
                double f = 1.0 - y / g.r1;
                double gcoef = g.A * Math.sqrt(y / mu);
                double gdot = 1.0 - y / g.r2;
                if (!(Math.abs(gcoef) > 1.0e-9)) {
                    continue;
                }
                double[] v1 = new double[3];
                double[] v2 = new double[3];
                for (int i = 0; i < 3; i++) {
                    v1[i] = (r2v[i] - f * r1v[i]) / gcoef;
                    v2[i] = (gdot * r2v[i] - r1v[i]) / gcoef;
                }
                if (!finite3(v1) || !finite3(v2)) {
                    continue;
                }
                // 转移轨道轨道根数：必须是椭圆且不撞中心天体
                double r1m = g.r1;
                double v1sq = v1[0] * v1[0] + v1[1] * v1[1] + v1[2] * v1[2];
                double energy = 0.5 * v1sq - mu / r1m;
                if (!(energy < -1.0e-3)) {
                    continue; // 非束缚轨道不用于对接转移
                }
                double aOrb = -mu / (2.0 * energy);
                double[] h = cross(r1v, v1);
                double h2 = dot(h, h);
                double e2 = 1.0 + 2.0 * energy * h2 / (mu * mu);
                double ecc = Math.sqrt(Math.max(0.0, e2));
                double rp = aOrb * (1.0 - ecc);
                double ra = aOrb * (1.0 + ecc);
                if (!(rp >= minPeriR) || !(ra <= maxApoR) || !(ra > rp)) {
                    continue;
                }
                double dv1 = dist3(v1, v1c);
                double dv2 = dist3(v2, v2c);
                if (!Double.isFinite(dv1) || !Double.isFinite(dv2)) {
                    continue;
                }
                out.add(new Solution(v1, v2, revs, dv1, dv2, tof, rp - bodyRadius, ra - bodyRadius));
            }
        }
        return out;
    }

    private static boolean finite3(double[] a) {
        return Double.isFinite(a[0]) && Double.isFinite(a[1]) && Double.isFinite(a[2]);
    }

    private static double dist3(double[] a, double[] b) {
        double dx = a[0] - b[0], dy = a[1] - b[1], dz = a[2] - b[2];
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /**
     * 由给定状态 (r0,v0) 沿二体椭圆轨道精确滑行 dt 秒后的状态（6 元：px,py,pz,vx,vy,vz）。
     * 用于远程交会制导：按“规划转移椭圆”外推当前应有的速度作为多圈 Lambert 解的分支参考，
     * 避免每次重解时挑到别的圈数/双根分支导致越修越偏。
     */
    public static double[] keplerState(double[] r0v, double[] v0, double dt, double mu) {
        if (r0v == null || v0 == null) {
            return null;
        }
        double r0 = norm(r0v);
        double v2 = dot(v0, v0);
        double energy = 0.5 * v2 - mu / r0;
        if (!(energy < -1.0e-6)) {
            return null;
        }
        double a = -mu / (2.0 * energy);
        double[] h = cross(r0v, v0);
        double hm = norm(h);
        if (!(hm > 1.0e-6) || !Double.isFinite(a)) {
            return null;
        }
        double[] hhat = {h[0] / hm, h[1] / hm, h[2] / hm};
        double rv = dot(r0v, v0);
        double[] evec = {
                ((v2 - mu / r0) * r0v[0] - rv * v0[0]) / mu,
                ((v2 - mu / r0) * r0v[1] - rv * v0[1]) / mu,
                ((v2 - mu / r0) * r0v[2] - rv * v0[2]) / mu};
        double e = norm(evec);
        if (e >= 0.9999) {
            return null;
        }
        double[] pHat;
        if (e > 1.0e-8) {
            pHat = new double[]{evec[0] / e, evec[1] / e, evec[2] / e};
        } else {
            pHat = new double[]{r0v[0] / r0, r0v[1] / r0, r0v[2] / r0};
        }
        double[] qHat = cross(hhat, pHat);
        double cosNu = dot(r0v, pHat) / r0;
        double sinNu = dot(r0v, qHat) / r0;
        double nu = Math.atan2(sinNu, cosNu);
        double denom = 1.0 + e * Math.cos(nu);
        if (Math.abs(denom) < 1.0e-9) {
            return null;
        }
        double cosE = (e + Math.cos(nu)) / denom;
        double sinE = Math.sqrt(Math.max(0.0, 1.0 - e * e)) * Math.sin(nu) / denom;
        double E0 = Math.atan2(sinE, cosE);
        double M0 = E0 - e * Math.sin(E0);
        double n = Math.sqrt(mu / (a * a * a));
        double M = M0 + n * dt;
        // 归约到 [-pi, pi] 以免多圈后初值过大
        M = Math.IEEEremainder(M, 2.0 * Math.PI);
        double E = M;
        for (int i = 0; i < 40; i++) {
            double f = E - e * Math.sin(E) - M;
            double fp = 1.0 - e * Math.cos(E);
            if (Math.abs(fp) < 1.0e-12) {
                break;
            }
            double d = f / fp;
            E -= d;
            if (Math.abs(d) < 1.0e-12) {
                break;
            }
        }
        double cosEe = Math.cos(E);
        double sinEe = Math.sin(E);
        double xp = a * (cosEe - e);
        double yp = a * Math.sqrt(Math.max(0.0, 1.0 - e * e)) * sinEe;
        double rp = a * (1.0 - e * cosEe);
        double nOver = n / Math.max(1.0e-12, (1.0 - e * cosEe));
        double vxp = -a * sinEe * nOver;
        double vyp = a * Math.sqrt(Math.max(0.0, 1.0 - e * e)) * cosEe * nOver;
        double[] out = new double[6];
        for (int i = 0; i < 3; i++) {
            out[i] = xp * pHat[i] + yp * qHat[i];
            out[3 + i] = vxp * pHat[i] + vyp * qHat[i];
        }
        if (!Double.isFinite(out[0]) || !Double.isFinite(out[3])) {
            return null;
        }
        return out;
    }

    /** 真近点角 → 偏近点角（椭圆）。 */
    private static double eccentricAnomalyFromTrue(double nu, double e) {
        return Math.atan2(Math.sqrt(Math.max(0.0, 1.0 - e * e)) * Math.sin(nu), e + Math.cos(nu));
    }

    /**
     * 2026-12-26 远距交会闭环跟踪律（跟踪已规划好的转移椭圆 + 到达时刻修正）：
     * 输入规划初始状态 (r0,v0)（位于转移椭圆上）、当前实际位置 ract、自规划起经过的 dt、计划到达点 rArr
     * 与剩余时间 rem，输出当前「期望速度」vReq（3 元）。
     *
     * <p>与逐拍重解固定到达时刻 Lambert 不同：这里直接维护一条固定的转移椭圆（半长轴/偏心率/拱线方向不变），
     * 用当前实际位置在椭圆上的投影点给出期望速度（含径向/法向位置误差的温和回拉），再用沿迹切向小修正
     * 消除到达时刻误差 ΔT：把周期略改 ΔT = (a? ) 使到达点恰好在 rem 后到达（经典调相微调，对近拱点不敏感）。
     * 该律在近地点弧段也数值稳定（误差随重力同步演化，不会像重解 Lambert 那样被到达时刻约束放大）。</p>
     */
    public static double[] trackVelocity(double[] r0v, double[] v0, double[] ract, double dt,
                                         double[] rArr, double rem, double mu) {
        if (r0v == null || v0 == null || ract == null || rArr == null || !(rem > 0.0)) {
            return null;
        }
        double r0 = norm(r0v);
        double v2 = dot(v0, v0);
        double energy = 0.5 * v2 - mu / r0;
        if (!(energy < -1.0e-6)) {
            return null;
        }
        double a = -mu / (2.0 * energy);
        double[] h = cross(r0v, v0);
        double hm = norm(h);
        if (!(hm > 1.0e-6)) {
            return null;
        }
        double[] hHat = {h[0] / hm, h[1] / hm, h[2] / hm};
        double rv = dot(r0v, v0);
        double[] evec = {
                ((v2 - mu / r0) * r0v[0] - rv * v0[0]) / mu,
                ((v2 - mu / r0) * r0v[1] - rv * v0[1]) / mu,
                ((v2 - mu / r0) * r0v[2] - rv * v0[2]) / mu};
        double e = norm(evec);
        if (!(e < 0.995)) {
            return null;
        }
        double[] pHat;
        if (e > 1.0e-9) {
            pHat = new double[]{evec[0] / e, evec[1] / e, evec[2] / e};
        } else {
            pHat = new double[]{r0v[0] / r0, r0v[1] / r0, r0v[2] / r0};
        }
        double[] qHat = cross(hHat, pHat);
        double p = a * (1.0 - e * e);
        if (!(p > 1.0)) {
            return null;
        }
        double x = dot(ract, pHat);
        double y = dot(ract, qHat);
        double rIn = Math.sqrt(x * x + y * y);
        if (!(rIn > 1.0)) {
            return null;
        }
        double phi = Math.atan2(y, x);
        double cosPhi = Math.cos(phi);
        double sinPhi = Math.sin(phi);
        double rE = p / (1.0 + e * cosPhi);
        double ux = x / rIn, uy = y / rIn;
        double sq = Math.sqrt(mu / p);
        double vrE = sq * e * sinPhi;
        double vtE = sq * (1.0 + e * cosPhi);
        // 到达点在椭圆上的真近点角
        double xr = dot(rArr, pHat);
        double yr = dot(rArr, qHat);
        double phiR = Math.atan2(yr, xr);
        double ER = eccentricAnomalyFromTrue(phiR, e);
        double MR = ER - e * Math.sin(ER);
        double E = eccentricAnomalyFromTrue(phi, e);
        double M = E - e * Math.sin(E);
        double dM = (MR - M) % (2.0 * Math.PI);
        if (dM < 0.0) {
            dM += 2.0 * Math.PI;
        }
        double n = Math.sqrt(mu / (a * a * a));
        long k = Math.round((rem * n - dM) / (2.0 * Math.PI));
        if (k < 0L) {
            k = 0L;
        }
        double tArr = (dM + 2.0 * Math.PI * k) / n;
        double dT = tArr - rem; // >0：按当前椭圆相位会晚到 dT 秒
        double vHere = Math.sqrt(mu * Math.max(1.0e-9, 2.0 / rE - 1.0 / a));
        double vtTrim = -dT * vHere / (3.0 * Math.max(rem, 1.0));
        vtTrim = Math.max(-15.0, Math.min(15.0, vtTrim));
        // 位置误差温和回拉（时间常数 ~150 s，限幅 8 m/s）：径向（椭圆内外）+ 法向（轨道面外）
        double dr = rIn - rE;
        double vrCmd = vrE - Math.max(-8.0, Math.min(8.0, dr / 150.0));
        double dn = dot(ract, hHat);
        double vnCmd = -Math.max(-8.0, Math.min(8.0, dn / 150.0));
        double vtCmd = vtE + vtTrim;
        double[] out = new double[3];
        for (int i = 0; i < 3; i++) {
            double rhat = ux * pHat[i] + uy * qHat[i];
            double that = -uy * pHat[i] + ux * qHat[i];
            out[i] = vrCmd * rhat + vtCmd * that + vnCmd * hHat[i];
        }
        if (!finite3(out)) {
            return null;
        }
        return out;
    }

    /**
     * 远距离对接规划：扫描若干飞行时间 × 0..MAX_REVS 圈，选出一条几何安全且 Δv 足够的交会轨道。
     * 代价 = 总 Δv + TIME_WEIGHT × 飞行时间；可行要求总 Δv ≤ availDv − reserveDv。
     */
    public static Plan plan(LunarFlight own, LunarFlight.State target, double availDv, double reserveDv) {
        Plan plan = new Plan();
        if (own == null || target == null) {
            plan.reason = "缺少飞行状态";
            return plan;
        }
        if (!target.centerId().equals(own.centerBody().id())) {
            plan.reason = "双方不在同一中心天体（需在同一星球附近）";
            return plan;
        }
        if (!own.launched() || !target.launched()) {
            plan.reason = "双方都必须已升空入轨";
            return plan;
        }
        double mu = own.mu();
        double rBody = own.bodyRadius();
        boolean hasAtmo = own.atmosphere() != null && own.atmosphere().hasAtmosphere();
        double minPeriAlt = hasAtmo ? MIN_PERI_ALT_ATMO : MIN_PERI_ALT_AIRLESS;
        double minPeriR = rBody + minPeriAlt;
        double maxApoR = rBody + MAX_APO_ALT_M;

        double[] r1 = {own.px(), own.py(), own.pz()};
        double[] v1 = {own.vx(), own.vy(), own.vz()};
        double[] hNormal = cross(r1, v1);
        double r1m = Math.sqrt(r1[0] * r1[0] + r1[1] * r1[1] + r1[2] * r1[2]);
        double tCirc = 2.0 * Math.PI * Math.sqrt(r1m * r1m * r1m / mu);
        double tofMin = 60.0;
        double tofMax = Math.max(1200.0, Math.min(110_000.0, (MAX_REVS + 0.85) * tCirc));
        int steps = 110;
        RocketSpec spec = own.spec();
        double budget = availDv - reserveDv;
        double bestCost = Double.POSITIVE_INFINITY;
        Solution bestSol = null;
        double bestTof = 0.0;
        double[] bestArrival = null;
        double bestNeed = 0.0;
        double minNeed = Double.POSITIVE_INFINITY;
        boolean sawAny = false;

        for (int i = 0; i < steps; i++) {
            double frac = i / (double) (steps - 1);
            double tof = tofMin * Math.pow(tofMax / tofMin, frac);
            LunarFlight tf = LunarFlight.fromState(target, spec);
            if (tf.coastUniversal(tof)) {
                // 到达点必须仍在安全范围内（不能在地表/异常）
                double rr = Math.sqrt(tf.px() * tf.px() + tf.py() * tf.py() + tf.pz() * tf.pz());
                if (!(rr > rBody * 1.001) || !Double.isFinite(rr)) {
                    continue;
                }
            } else {
                continue;
            }
            double[] r2 = {tf.px(), tf.py(), tf.pz()};
            double[] v2 = {tf.vx(), tf.vy(), tf.vz()};
            List<Solution> sols = solveAll(r1, v1, r2, v2, tof, mu, hNormal, MAX_REVS,
                    minPeriR, maxApoR, rBody);
            for (Solution s : sols) {
                sawAny = true;
                // 实际 Δv 口径：转移两冲之和 + 终端速度匹配/停靠余量（离线全流程标定 ≈ 3.5×到达速度差 + 80 m/s）
                double estNeed = s.totalDv + 3.5 * s.dv2 + 80.0;
                if (estNeed < minNeed) {
                    minNeed = estNeed;
                }
                if (s.totalDv <= budget && estNeed <= budget) {
                    double cost = s.totalDv + TIME_WEIGHT * tof;
                    if (cost < bestCost) {
                        bestCost = cost;
                        bestSol = s;
                        bestTof = tof;
                        bestNeed = estNeed;
                        bestArrival = new double[]{tf.px(), tf.py(), tf.pz(), tf.vx(), tf.vy(), tf.vz()};
                    }
                }
            }
        }
        if (bestSol != null) {
            plan.feasible = true;
            plan.sol = bestSol;
            plan.tof = bestTof;
            plan.targetArrival = bestArrival;
            plan.needDv = bestNeed;
            plan.minNeedDv = minNeed;
            return plan;
        }
        if (Double.isFinite(minNeed)) {
            plan.minNeedDv = minNeed;
            plan.reason = "轨道交会 Δv 不足";
        } else {
            plan.reason = sawAny ? "找不到不撞天体的交会轨道" : "当前轨道无法在可行时间/高度内交会";
        }
        return plan;
    }
}
