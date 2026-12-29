package me.moltea.newhorizon.rocket;

import java.util.ArrayList;
import java.util.List;

/**
 * 轨道/轨迹采样（纯数据，不依赖 Minecraft）：给星图绘制、节点放置拾取、预报轨迹用。
 *
 * <p><b>2026-12-22 统一星图轨迹</b>：本类输出统一为「地心惯性系显示坐标」（地球在原点，与旧星图一致），
 * 但由真实状态换算：</p>
 * <ul>
 *   <li>状态在任意中心天体参考系（地球/月球/火星/金星/…）都先用 {@link SolarEphemeris} 还原到日心惯性系；</li>
 *   <li>近中心天体的闭合轨道（停泊/环月/环火轨道等）用该中心 μ 的解析 Kepler 采样逐点换算显示坐标；</li>
 *   <li>地球中心系下的逃逸/行星际轨道用与实机 {@link LunarFlight#step} 相同的 N 体引力
 *       （{@link SolarEphemeris#accelHelio}）数值采样，直到真实进入某天体 SOI——星图上的转移弧与实机飞行完全同源；</li>
 *   <li>到达段目标中心系的双曲接近用目标中心 μ 的二体采样逐点换算（SOI 内潮汐极小）。</li>
 * </ul>
 */
public final class OrbitPath {

    private OrbitPath() {
    }

    /** 采样点：地心惯性显示系位置（m）+ 相对当前时刻的时间偏移（s，向前为正）。 */
    public record Pt(double x, double y, double z, double tSec) {
    }

    private record SampleKey(LunarFlight.State state, int count) {
    }

    private static SampleKey cacheKey;
    private static List<Pt> cacheVal;

    /** 采样当前轨迹（统一地心显示系）。带最近一次结果缓存，星图每帧重绘不重复积分。 */
    public static synchronized List<Pt> sampleOrbit(LunarFlight.State s, int count) {
        SampleKey k = new SampleKey(s, count);
        if (k.equals(cacheKey) && cacheVal != null) {
            return cacheVal;
        }
        List<Pt> out = sampleOrbitRaw(s, count);
        cacheKey = k;
        cacheVal = out;
        return out;
    }

    private static List<Pt> sampleOrbitRaw(LunarFlight.State s, int count) {
        List<Pt> out = new ArrayList<>(count + 2);
        if (s == null) {
            return out;
        }
        CelestialBodies.Body center = SolarEphemeris.bodyFromId(s.centerId());
        double t0 = s.missionTime();
        double mu = center.mu();
        double R = center.radius();
        LunarFlight.Orbit o = LunarFlight.computeOrbitFor(mu, R, s.px(), s.py(), s.pz(), s.vx(), s.vy(), s.vz());

        // 非闭合轨道（逃逸/行星际双曲/离开目标 SOI 的返航段）→ 用真实 N 体日心积分采样，星图弧线与实机同源
        if (!o.bound) {
            return sampleNBodyHelio(s, count);
        }

        if (o.bound && o.ecc < 0.9999 && o.periAlt > 0.0 && o.semiMajor > 0.0) {
            // 闭合轨道：当前中心 μ 的解析 Kepler 椭圆，逐点换算到地心显示系
            double a = o.semiMajor;
            double e = o.ecc;
            double r0 = Math.sqrt(s.px() * s.px() + s.py() * s.py() + s.pz() * s.pz());
            double[] basis = orbitBasis(s.px(), s.py(), s.pz(), s.vx(), s.vy(), s.vz(), mu);
            double nx = basis[0], ny = basis[1], nz = basis[2];
            double qx = basis[3], qy = basis[4], qz = basis[5];
            double sr = Math.sqrt(Math.max(0.0, 1.0 - e * e));
            double E0;
            if (e < 1.0E-5) {
                E0 = 0.0;
            } else {
                double cosE = LunarFlight.clamp((1.0 - r0 / a) / e, -1.0, 1.0);
                E0 = Math.acos(cosE);
                double rdot = (s.px() * s.vx() + s.py() * s.vy() + s.pz() * s.vz()) / Math.max(r0, 1.0);
                if (rdot < 0.0) {
                    E0 = 2.0 * Math.PI - E0;
                }
            }
            double n = Math.sqrt(mu / (a * a * a));
            double M0 = E0 - e * Math.sin(E0);
            // 星图画的是「以当前时刻中心天体位置为锚点的轨道圆锥」：整条椭圆必须用同一时刻 t0 的天体位置换算，
            // 不能把将来时刻的天体位移加到局部轨道点上（否则月球轨道会被月球公转搬移几千公里、脱离月球）
            double[] off = centerDisplayOffset(center, t0);
            for (int k = 0; k <= count; k++) {
                double E = E0 + 2.0 * Math.PI * k / count;
                double cx = Math.cos(E) - e;
                double sx = sr * Math.sin(E);
                double lx = a * (cx * nx + sx * qx);
                double ly = a * (cx * ny + sx * qy);
                double lz = a * (cx * nz + sx * qz);
                double Mrel = Mrel(E, e, M0);
                double dt = Mrel / Math.max(n, 1.0E-12);
                out.add(new Pt(off[0] + lx, off[1] + ly, off[2] + lz, dt));
            }
            return out;
        }

        // 近中心双曲/亚轨道：当前中心 μ 的数值二体传播（到达段 SOI 内足够精确，逐点换算显示系）
        double horizon;
        if (o.bound && o.semiMajor > 0.0 && o.ecc > 1.0E-6) {
            double a = o.semiMajor;
            double e = o.ecc;
            double r0 = Math.sqrt(s.px() * s.px() + s.py() * s.py() + s.pz() * s.pz());
            double cosE0 = LunarFlight.clamp((1.0 - r0 / a) / e, -1.0, 1.0);
            double E0 = Math.acos(cosE0);
            double rdot = (s.px() * s.vx() + s.py() * s.vy() + s.pz() * s.vz()) / Math.max(r0, 1.0);
            if (rdot < 0.0) {
                E0 = 2.0 * Math.PI - E0;
            }
            double n = Math.sqrt(mu / (a * a * a));
            double M0 = E0 - e * Math.sin(E0);
            double cosEi = LunarFlight.clamp((1.0 - R / a) / e, -1.0, 1.0);
            double Ei = 2.0 * Math.PI - Math.acos(cosEi);
            double Mi = Ei - e * Math.sin(Ei);
            double dM = Mi - M0;
            if (dM <= 0.0) {
                dM += 2.0 * Math.PI;
            }
            horizon = Math.max(20.0, Math.min(dM / Math.max(n, 1.0E-12), 2.0E6));
        } else {
            horizon = 7200.0;
        }
        int nSteps = Math.max(64, count * 2);
        double step = horizon / nSteps;
        double[] st = {s.px(), s.py(), s.pz(), s.vx(), s.vy(), s.vz()};
        double t = 0.0;
        double[] off = centerDisplayOffset(center, t0);
        out.add(new Pt(off[0] + st[0], off[1] + st[1], off[2] + st[2], 0.0));
        for (int k = 1; k <= nSteps; k++) {
            double[] k1 = gravLocal(st, mu);
            double[] k2 = gravLocal(add(st, k1, step * 0.5), mu);
            double[] k3 = gravLocal(add(st, k2, step * 0.5), mu);
            double[] k4 = gravLocal(add(st, k3, step), mu);
            for (int j = 0; j < 6; j++) {
                st[j] += step / 6.0 * (k1[j] + 2.0 * k2[j] + 2.0 * k3[j] + k4[j]);
            }
            t += step;
            double r = Math.sqrt(st[0] * st[0] + st[1] * st[1] + st[2] * st[2]);
            out.add(new Pt(off[0] + st[0], off[1] + st[1], off[2] + st[2], t));
            if (r <= R || t >= horizon) {
                break;
            }
        }
        return out;
    }

    private static double Mrel(double E, double e, double M0) {
        double m = (E - e * Math.sin(E)) - M0;
        if (m < 0.0) {
            m += 2.0 * Math.PI;
        }
        return m;
    }

    /** 时刻 t 中心天体在「地心显示系」中的位置（= 中心日心位置 − 地球日心位置）。 */
    private static double[] centerDisplayOffset(CelestialBodies.Body center, double t) {
        double[] cp = SolarEphemeris.helioPos(center, t);
        double[] ep = SolarEphemeris.helioPos(CelestialBodies.EARTH, t);
        return new double[]{cp[0] - ep[0], cp[1] - ep[1], cp[2] - ep[2]};
    }

    /** 当前中心系局部位置 → 地心显示系（= 中心天体日心位置 + 局部位置 − 地球日心位置）。 */
    private static double[] toGeoDisplay(CelestialBodies.Body center, double lx, double ly, double lz, double t) {
        double[] cp = SolarEphemeris.helioPos(center, t);
        double[] ep = SolarEphemeris.helioPos(CelestialBodies.EARTH, t);
        return new double[]{cp[0] + lx - ep[0], cp[1] + ly - ep[1], cp[2] + lz - ep[2]};
    }

    /**
     * 地球中心系下的逃逸/行星际轨道：日心 N 体积分（太阳+行星+卫星），逐点换算到地心显示系，
     * 直到真实进入任一其他天体 SOI（或撞天体/超时）。与实机轨迹同源。
     */
    private static List<Pt> sampleNBodyHelio(LunarFlight.State s, int count) {
        List<Pt> out = new ArrayList<>(512);
        double t0 = s.missionTime();
        CelestialBodies.Body startBody = SolarEphemeris.bodyFromId(s.centerId());
        double[] h = SolarEphemeris.toHelio(startBody, s.px(), s.py(), s.pz(),
                s.vx(), s.vy(), s.vz(), t0);
        double[] st = h.clone();
        double tRel = 0.0;
        double maxT = 60.0 * 365.25 * 86_400.0;
        double[] e0 = SolarEphemeris.helioPos(CelestialBodies.EARTH, t0);
        out.add(new Pt(st[0] - e0[0], st[1] - e0[1], st[2] - e0[2], 0.0));
        int guard = 0;
        while (tRel < maxT && guard++ < 90_000) {
            double tAbs = t0 + tRel;
            double r = Math.sqrt(st[0] * st[0] + st[1] * st[1] + st[2] * st[2]);
            double v = Math.sqrt(st[3] * st[3] + st[4] * st[4] + st[5] * st[5]);
            double dmin = 1.0E18;
            for (CelestialBodies.Body j : SolarEphemeris.BODIES) {
                if (j == CelestialBodies.SUN) {
                    continue;
                }
                double[] p = SolarEphemeris.helioPos(j, tAbs);
                double dx = st[0] - p[0], dy = st[1] - p[1], dz = st[2] - p[2];
                double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (d < dmin) {
                    dmin = d;
                }
            }
            double dt = Math.min(3.0 * 86_400.0, Math.max(10.0, 0.02 * dmin / Math.max(1.0, v)));
            dt = Math.min(dt, Math.max(60.0, 0.02 * r / Math.max(1.0, v)));
            double[][] k = new double[4][];
            k[0] = derivHelio(st, tAbs);
            k[1] = derivHelio(add(st, k[0], dt * 0.5), tAbs + dt * 0.5);
            k[2] = derivHelio(add(st, k[1], dt * 0.5), tAbs + dt * 0.5);
            k[3] = derivHelio(add(st, k[2], dt), tAbs + dt);
            for (int j = 0; j < 6; j++) {
                st[j] += dt / 6.0 * (k[0][j] + 2.0 * k[1][j] + 2.0 * k[2][j] + k[3][j]);
            }
            tRel += dt;
            double tNow = t0 + tRel;
            double[] ep = SolarEphemeris.helioPos(CelestialBodies.EARTH, tNow);
            out.add(new Pt(st[0] - ep[0], st[1] - ep[1], st[2] - ep[2], tRel));
            // 星图弧线一直画到「进入其他天体 SOI / 撞上任何天体」为止（行星际转移必须画完整，
            // 之前误写成离开出发天体 SOI 就无条件截断，导致地火转移只显示地球旁一小截）。
            boolean hit = false;
            for (CelestialBodies.Body j : SolarEphemeris.BODIES) {
                if (j == CelestialBodies.SUN) {
                    continue;
                }
                double[] p = SolarEphemeris.helioPos(j, tNow);
                double dxj = st[0] - p[0], dyj = st[1] - p[1], dzj = st[2] - p[2];
                double d = Math.sqrt(dxj * dxj + dyj * dyj + dzj * dzj);
                if (j == startBody) {
                    if (d <= j.radius() * 1.001) {
                        hit = true; // 撞回出发天体（如地球再入落点）：弧线到此结束，不穿地继续画
                        break;
                    }
                } else if (d <= SolarEphemeris.soiRadius(j) || d <= j.radius()) {
                    hit = true; // 进入目标/其他天体 SOI：抵达点结束
                    break;
                }
            }
            if (hit || out.size() >= 4000) {
                break;
            }
        }
        // 下采样到合适数量（保留起点与末点/抵达点）
        int cap = Math.max(count * 3, 256);
        if (out.size() > cap) {
            List<Pt> slim = new ArrayList<>(cap + 1);
            double stepI = (out.size() - 1) / (double) cap;
            for (int i = 0; i <= cap; i++) {
                slim.add(out.get((int) Math.round(i * stepI)));
            }
            if (!slim.get(slim.size() - 1).equals(out.get(out.size() - 1))) {
                slim.add(out.get(out.size() - 1));
            }
            return slim;
        }
        return out;
    }

    private static double[] derivHelio(double[] s, double t) {
        double[] a = SolarEphemeris.accelHelio(s[0], s[1], s[2], t);
        return new double[]{s[3], s[4], s[5], a[0], a[1], a[2]};
    }

    private static double[] gravLocal(double[] st, double mu) {
        double r2 = st[0] * st[0] + st[1] * st[1] + st[2] * st[2];
        double r = Math.sqrt(r2);
        double g = -mu / Math.max(r2 * r, 1.0);
        return new double[]{st[3], st[4], st[5], g * st[0], g * st[1], g * st[2]};
    }

    /** 当前中心 μ 下的轨道面内基：[0..2]=p_hat（近地点方向），[3..5]=q_hat = h_hat × p_hat。 */
    public static double[] orbitBasis(LunarFlight.State s) {
        CelestialBodies.Body center = SolarEphemeris.bodyFromId(s.centerId());
        return orbitBasis(s.px(), s.py(), s.pz(), s.vx(), s.vy(), s.vz(), center.mu());
    }

    public static double[] orbitBasis(double x, double y, double z, double vx, double vy, double vz, double mu) {
        double r0 = Math.max(1.0E-9, Math.sqrt(x * x + y * y + z * z));
        double Hx = y * vz - z * vy;
        double Hy = z * vx - x * vz;
        double Hz = x * vy - y * vx;
        double hl = Math.sqrt(Hx * Hx + Hy * Hy + Hz * Hz);
        if (hl < 1.0E-9) {
            hl = 1.0;
        }
        double hx = Hx / hl, hy = Hy / hl, hz = Hz / hl;
        double cx = vy * Hz - vz * Hy;
        double cy = vz * Hx - vx * Hz;
        double cz = vx * Hy - vy * Hx;
        double ex = cx / mu - x / r0;
        double ey = cy / mu - y / r0;
        double ez = cz / mu - z / r0;
        double emag = Math.sqrt(ex * ex + ey * ey + ez * ez);
        double nx, ny, nz;
        if (emag < 1.0E-5) {
            nx = x / r0;
            ny = y / r0;
            nz = z / r0;
        } else {
            nx = ex / emag;
            ny = ey / emag;
            nz = ez / emag;
        }
        double qx = hy * nz - hz * ny;
        double qy = hz * nx - hx * nz;
        double qz = hx * ny - hy * nx;
        return new double[]{nx, ny, nz, qx, qy, qz};
    }

    /**
     * 远/近地点位置（地心显示系，3D）：按当前中心 μ 的局部轨道根数 + 天体星历换算。
     *
     * @param apo true=远地点；false=近地点
     * @return {x,y,z}；不可用返回 null
     */
    public static double[] apsis(LunarFlight.State s, LunarFlight.Orbit o, boolean apo) {
        if (o == null || s == null) {
            return null;
        }
        double r;
        double sign;
        if (apo) {
            if (!o.bound || o.semiMajor <= 0.0) {
                return null;
            }
            r = o.semiMajor * (1.0 + o.ecc);
            sign = -1.0;
        } else {
            r = o.semiMajor * (1.0 - o.ecc);
            sign = 1.0;
        }
        if (!(r > 0.0) || Double.isInfinite(r)) {
            return null;
        }
        double[] basis = orbitBasis(s);
        double lx = basis[0] * r * sign;
        double ly = basis[1] * r * sign;
        double lz = basis[2] * r * sign;
        CelestialBodies.Body center = SolarEphemeris.bodyFromId(s.centerId());
        return toGeoDisplay(center, lx, ly, lz, s.missionTime());
    }

    private static double[] add(double[] y, double[] k, double h) {
        return new double[]{y[0] + k[0] * h, y[1] + k[1] * h, y[2] + k[2] * h,
                y[3] + k[3] * h, y[4] + k[4] * h, y[5] + k[5] * h};
    }
}
