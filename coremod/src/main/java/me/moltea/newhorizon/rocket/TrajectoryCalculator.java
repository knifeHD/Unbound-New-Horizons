package me.moltea.newhorizon.rocket;

/**
 * 飞行轨迹计算（纯 Java，无 Minecraft 依赖；服务端发射时一次算完写进 {@link FlightPlan}）。
 *
 * <p>严格按 KSP Wiki《Tutorial: Advanced Rocket Design》与现实天体参数（{@link CelestialBodies}）：
 * <ul>
 *   <li>齐奥尔科夫斯基公式 Δv = Isp·g0·ln(m1/m2)、质量流率 ṁ = F/(Isp·g0)、推重比 TWR = F/(m·g)；</li>
 *   <li>圆轨道速度 v = √(μ/r)、活力公式 v² = μ(2/r − 1/a)；</li>
 *   <li>霍曼转移 a=(r1+r2)/2、Δv1=v_p1−v_c1、Δv2=v_a2−v_c2、t_H=π√(a³/μ)；</li>
 *   <li>出发窗口相位角 θ = 180° − 360°·t_H/T_target（目标在前的角度）；会合周期 T_syn=1/|1/T1−1/T2|；</li>
 *   <li>行星际转移按拼接圆锥近似：v∞=|日心霍曼 Δv|，出发 Δv=√(v_esc²+v∞²)−v_c、被捕获 Δv=√(v_esc'²+v∞'²)−v_c'。</li>
 * </ul>
 *
 * <p>所有长度/速度为米与 m/s，时间为秒（展示换算为天）；调用 {@link #selfTest()} 可打印校验表。</p>
 */
public final class TrajectoryCalculator {

    private TrajectoryCalculator() {
    }

    /** 默认停泊轨道高度（米）：地球 200 km；其余天体 100 km。 */
    public static final double EARTH_PARKING_ALT = 200_000.0;
    public static final double DEFAULT_PARKING_ALT = 100_000.0;

    /** 地面→近地轨道的经验损失（重力+气动阻力，m/s）：地球类有大气取 1500；真空天体取 80。 */
    public static final double ASCENT_LOSS_ATMO = 1500.0;
    public static final double ASCENT_LOSS_VACUUM = 80.0;

    /** 一天秒数。 */
    public static final double DAY = 86_400.0;

    // ───────────────────────── 基础公式 ─────────────────────────

    /** 推重比 TWR = F / (m · g)。TWR ≤ 1 飞不起来（KSP Wiki）。 */
    public static double twr(double thrustN, double totalMassKg, double surfaceGravity) {
        if (totalMassKg <= 0 || surfaceGravity <= 0) {
            return 0;
        }
        return thrustN / (totalMassKg * surfaceGravity);
    }

    /** 圆轨道速度 v = √(μ/r)。 */
    public static double circularSpeed(double mu, double r) {
        return Math.sqrt(mu / r);
    }

    /** 活力公式 v = √(μ(2/r − 1/a))。 */
    public static double visViva(double mu, double r, double a) {
        return Math.sqrt(Math.max(0, mu * (2.0 / r - 1.0 / a)));
    }

    /** 逃逸速度 v_esc = √(2μ/r)。 */
    public static double escapeSpeed(double mu, double r) {
        return Math.sqrt(2.0 * mu / r);
    }

    /** 某天体默认停泊轨道高度（m）。 */
    public static double defaultParkingAlt(CelestialBodies.Body body) {
        return body == CelestialBodies.EARTH ? EARTH_PARKING_ALT : DEFAULT_PARKING_ALT;
    }

    // ───────────────────────── 霍曼转移 ─────────────────────────

    /**
     * 共面圆轨道霍曼转移结果。
     *
     * @param dv1Signed  第一次点火 Δv（m/s，沿速度方向为正；向内转移为负 = 减速）
     * @param dv2Signed  第二次点火 Δv（m/s，沿速度方向为正；向外转移为负 = 减速圆化）
     * @param transferSeconds 转移时间 t_H（s）
     * @param aTransfer  转移椭圆半长轴（m）
     * @param phaseAngleDeg 出发时目标领先相位角（度；负 = 目标落后）
     * @param synodicDays 会合周期（天）；r1==r2 时为 0
     */
    public record Hohmann(double dv1Signed, double dv2Signed, double transferSeconds, double aTransfer,
                          double phaseAngleDeg, double synodicDays) {
        public double dv1Magnitude() {
            return Math.abs(dv1Signed);
        }

        public double dv2Magnitude() {
            return Math.abs(dv2Signed);
        }

        public double transferDays() {
            return transferSeconds / DAY;
        }
    }

    /** 霍曼转移（中心天体 μ、起点圆轨道 r1、目标圆轨道 r2；T1/T2 为两圆轨道周期，用于相位角）。 */
    public static Hohmann hohmann(double mu, double r1, double r2, double t1Days, double t2Days) {
        double a = (r1 + r2) / 2.0;
        double vc1 = circularSpeed(mu, r1);
        double vc2 = circularSpeed(mu, r2);
        double vp = visViva(mu, r1, a);
        double va = visViva(mu, r2, a);
        double dv1 = vp - vc1;
        double dv2 = va - vc2;
        double tH = Math.PI * Math.sqrt(Math.pow(a, 3) / mu);
        double phase = 180.0 - 360.0 * (tH / DAY) / t2Days;
        phase = normalizeDeg(phase);
        double syn = (t1Days > 0 && t2Days > 0 && Math.abs(t1Days - t2Days) > 1e-9)
                ? 1.0 / Math.abs(1.0 / t1Days - 1.0 / t2Days) : 0.0;
        return new Hohmann(dv1, dv2, tH, a, phase, syn);
    }

    /** 圆轨道周期（天）T = 2π√(r³/μ)。 */
    public static double orbitPeriodDays(double mu, double r) {
        return 2.0 * Math.PI * Math.sqrt(Math.pow(r, 3) / mu) / DAY;
    }

    private static double normalizeDeg(double deg) {
        double d = deg % 360.0;
        if (d > 180.0) {
            d -= 360.0;
        } else if (d < -180.0) {
            d += 360.0;
        }
        return d;
    }

    // ───────────────────────── 任务级转移 ─────────────────────────

    /** 任务级转移结果（已含停泊轨道进出与拼接圆锥近似）。 */
    public record TransferPlan(
            String kind,                 // "MOON" 或 "INTERPLANETARY"
            double departureDv,          // 从出发停泊轨道点火进入转移轨道的 Δv（m/s）
            double captureDv,            // 到目标后制动进入目标低轨道的 Δv（m/s）
            double heliocentricDv1,      // 日心/地心霍曼第一次点火（带符号，m/s）
            double heliocentricDv2,      // 日心/地心霍曼远/近点点火（带符号，m/s）
            double transferSeconds,      // 转移滑行时间（s）
            double phaseAngleDeg,        // 发射时目标领先角（度，负 = 落后）
            double synodicDays,          // 会合周期（天）
            double arrivalVinf,          // 到达目标时的双曲剩余速度 v∞（m/s）
            double departureOrbitSpeed,  // 出发停泊轨道圆速度（m/s）
            double targetOrbitSpeed      // 目标低轨道圆速度（m/s）
    ) {
        public double transferDays() {
            return transferSeconds / DAY;
        }
    }

    /**
     * 计算从 {@code origin} 低轨道出发、前往 {@code target} 低轨道的转移段。
     *
     * @param originParkingAlt 出发停泊轨道高度（m，距地表）
     * @param targetParkingAlt 目标停泊轨道高度（m，距地表）
     */
    public static TransferPlan transfer(CelestialBodies.Body origin, CelestialBodies.Body target,
                                        double originParkingAlt, double targetParkingAlt) {
        if (origin == target) {
            throw new IllegalArgumentException("origin == target");
        }
        // 地月转移：目标绕出发行星公转
        if (target.parent() == origin) {
            double r1 = origin.radius() + originParkingAlt;
            double r2 = target.orbitRadius(); // 地心距
            double tOrbit1 = orbitPeriodDays(origin.mu(), r1);
            double tMoon = target.orbitalPeriodDays();
            Hohmann h = hohmann(origin.mu(), r1, r2, tOrbit1, tMoon);
            double vc1 = circularSpeed(origin.mu(), r1);
            double vMoon = circularSpeed(origin.mu(), r2);
            double va = visViva(origin.mu(), r2, h.aTransfer());
            double vInf = Math.abs(vMoon - va);
            double rLo = target.radius() + targetParkingAlt;
            double vcLo = circularSpeed(target.mu(), rLo);
            double vEsc = escapeSpeed(target.mu(), rLo);
            double capture = Math.sqrt(vEsc * vEsc + vInf * vInf) - vcLo;
            return new TransferPlan("MOON", h.dv1Magnitude(), capture, h.dv1Signed(), h.dv2Signed(),
                    h.transferSeconds(), h.phaseAngleDeg(), h.synodicDays(), vInf, vc1, vcLo);
        }
        // 行星际：两者都绕太阳（parent==null 视作绕日；卫星作为出发地暂不支持）
        if (origin.parent() != null) {
            throw new IllegalArgumentException("暂不支持从卫星出发的行星际转移（origin=" + origin.id() + "）");
        }
        if (target.parent() != null) {
            throw new IllegalArgumentException("目标不是行星（target=" + target.id() + "）");
        }
        Hohmann h = hohmann(CelestialBodies.SUN_MU, origin.orbitRadius(), target.orbitRadius(),
                origin.orbitalPeriodDays(), target.orbitalPeriodDays());
        double rPark1 = origin.radius() + originParkingAlt;
        double vcPark1 = circularSpeed(origin.mu(), rPark1);
        double vEscPark1 = escapeSpeed(origin.mu(), rPark1);
        double vInfDep = Math.abs(h.dv1Signed());
        double depDv = Math.sqrt(vEscPark1 * vEscPark1 + vInfDep * vInfDep) - vcPark1;

        double rPark2 = target.radius() + targetParkingAlt;
        double vcPark2 = circularSpeed(target.mu(), rPark2);
        double vEscPark2 = escapeSpeed(target.mu(), rPark2);
        double vInfArr = Math.abs(h.dv2Signed());
        double capDv = Math.sqrt(vEscPark2 * vEscPark2 + vInfArr * vInfArr) - vcPark2;

        return new TransferPlan("INTERPLANETARY", depDv, capDv, h.dv1Signed(), h.dv2Signed(),
                h.transferSeconds(), h.phaseAngleDeg(), h.synodicDays(), vInfArr, vcPark1, vcPark2);
    }

    // ───────────────────────── 地面起降段 ─────────────────────────

    /** 地面段：起飞入轨 Δv 与从低轨降落地面的 Δv（工程估算，依据见方法注释）。 */
    public record SurfaceLeg(double launchDv, double landingDv, double orbitSpeed, double parkingAlt) {
    }

    /**
     * 从天体表面静止加速到圆轨道（高度 {@code parkingAlt}）的理想 Δv：
     * 取近地点在地表（r=R）、远地点在轨道半径（r=R+h）的椭圆近地点速度
     * v_p = √(μ(2/R − 1/a))，再加经验损失（地球类大气 1500 m/s；真空 80 m/s）。
     */
    public static SurfaceLeg surfaceLeg(CelestialBodies.Body body, double parkingAlt) {
        double r = body.radius() + parkingAlt;
        double a = (body.radius() + r) / 2.0;
        double vp = visViva(body.mu(), body.radius(), a);
        double losses = body.hasAtmosphere() ? ASCENT_LOSS_ATMO : ASCENT_LOSS_VACUUM;
        double launch = vp + losses;
        double vc = circularSpeed(body.mu(), r);
        // 下降：无大气 → 离轨 30 m/s + 动力制动（v_c）+ 约 22% 重力损失（阿波罗登月动力下降 ~2.0 km/s 校核）；
        // 有大气 → 以气动减速为主，仅留 15% v_c + 50 m/s 末段动力余量（粗略模型）。
        double landing = body.hasAtmosphere() ? (0.15 * vc + 50.0) : (1.22 * vc + 30.0);
        return new SurfaceLeg(launch, landing, vc, parkingAlt);
    }

    // ───────────────────────── 任务总估 ─────────────────────────

    /** 发射评估：起飞推重比、Δv 够不够。 */
    public record MissionEstimate(
            CelestialBodies.Body origin, CelestialBodies.Body target,
            TransferPlan transfer, SurfaceLeg departureSite, SurfaceLeg arrivalSite,
            double totalRequiredDv, double availableDv,
            double liftoffTwr, boolean canLiftOff, boolean enoughDeltaV,
            double totalBurnSeconds
    ) {
    }

    /**
     * 任务总估：地面起飞→停泊轨道→转移→目标停泊轨道→降落目标表面。
     *
     * @param stages 从下到上的各级（第 0 级为起飞级）
     */
    public static MissionEstimate estimateMission(CelestialBodies.Body origin, CelestialBodies.Body target,
                                                  double originParkingAlt, double targetParkingAlt,
                                                  java.util.List<RocketStage> stages) {
        SurfaceLeg depSite = surfaceLeg(origin, originParkingAlt);
        SurfaceLeg arrSite = surfaceLeg(target, targetParkingAlt);
        TransferPlan tr = transfer(origin, target, originParkingAlt, targetParkingAlt);
        double required = depSite.launchDv() + tr.departureDv() + tr.captureDv() + arrSite.landingDv();
        double available = 0;
        double burn = 0;
        for (RocketStage s : stages) {
            available += s.deltaV();
            burn += s.burnSeconds();
        }
        double twr = 0;
        if (!stages.isEmpty()) {
            double mass0 = 0;
            for (RocketStage s : stages) {
                mass0 += (s == stages.get(0)) ? s.wetMassKg() : s.propellantKg() + s.dryMassKg();
            }
            // 注意：RocketStage 的 dryMassKg 约定已含上面级湿重，因此全箭起飞质量 = 第 0 级湿重
            mass0 = stages.get(0).wetMassKg();
            twr = twr(stages.get(0).thrustN(), mass0, origin.surfaceGravity());
        }
        return new MissionEstimate(origin, target, tr, depSite, arrSite, required, available,
                twr, twr > 1.0, available >= required, burn);
    }

    // ───────────────────────── 自检 ─────────────────────────

    /** 离线校验：对照公开参考值打印关键数字。 */
    public static void main(String[] args) {
        System.out.println("=== 霍曼转移对照（太阳 μ）===");
        CelestialBodies.Body[] planets = {CelestialBodies.MERCURY, CelestialBodies.VENUS, CelestialBodies.EARTH,
                CelestialBodies.MARS, CelestialBodies.CERES};
        CelestialBodies.Body earth = CelestialBodies.EARTH;
        for (CelestialBodies.Body p : planets) {
            if (p == earth) {
                continue;
            }
            TransferPlan t = transfer(earth, p, EARTH_PARKING_ALT, DEFAULT_PARKING_ALT);
            System.out.printf("Earth->%-8s dv1=%+.3f km/s dv2=%+.3f km/s tH=%.2f d phase=%+.2f deg syn=%.1f d dep=%.0f m/s cap=%.0f m/s%n",
                    p.id(), t.heliocentricDv1() / 1000, t.heliocentricDv2() / 1000, t.transferDays(),
                    t.phaseAngleDeg(), t.synodicDays(), t.departureDv(), t.captureDv());
        }
        System.out.println("=== 地月转移 ===");
        TransferPlan moon = transfer(earth, CelestialBodies.MOON, EARTH_PARKING_ALT, DEFAULT_PARKING_ALT);
        System.out.printf("Earth->Moon TLI=%.0f m/s LOI=%.0f m/s tH=%.2f d phase=%+.1f deg vInf=%.0f m/s%n",
                moon.departureDv(), moon.captureDv(), moon.transferDays(), moon.phaseAngleDeg(), moon.arrivalVinf());
        System.out.println("=== 地面起降段 ===");
        for (CelestialBodies.Body b : new CelestialBodies.Body[]{earth, CelestialBodies.MOON, CelestialBodies.MARS,
                CelestialBodies.VENUS, CelestialBodies.MERCURY, CelestialBodies.CERES}) {
            SurfaceLeg s = surfaceLeg(b, defaultParkingAlt(b));
            System.out.printf("%-8s launch=%.0f m/s landing=%.0f m/s vOrbit=%.0f m/s g=%.2f%n",
                    b.id(), s.launchDv(), s.landingDv(), s.orbitSpeed(), b.surfaceGravity());
        }
    }
}
