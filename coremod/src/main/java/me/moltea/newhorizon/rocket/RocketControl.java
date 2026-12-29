package me.moltea.newhorizon.rocket;

import java.util.List;

/**
 * 火箭节流阀状态（服务端权威；节流阀 GUI 与后续飞行共用）。
 *
 * <p>节流阀 0~100%：推力 = 额定推力 × 节流阀开度。按 KSP 口径，节流阀不改变 Δv 上限，
 * 只改变起飞推重比 TWR、点火时长（反比）与燃料消耗率；TWR ≤ 1 时飞不起来。</p>
 */
public final class RocketControl {

    private RocketControl() {
    }

    /** GUI 可循环选择的目标（都可从地球出发）。 */
    public static final List<String> TARGETS = List.of("moon", "mars", "venus", "mercury", "ceres");

    private static int throttle = 100;
    private static String targetId = "moon";

    public static int throttle() {
        return throttle;
    }

    public static void setThrottle(int percent) {
        throttle = Math.max(0, Math.min(100, percent));
    }

    public static String targetId() {
        return targetId;
    }

    public static void setTarget(String id) {
        if (TARGETS.contains(id)) {
            targetId = id;
        }
    }

    public static String cycleTarget(int dir) {
        int i = TARGETS.indexOf(targetId);
        i = (i + dir) % TARGETS.size();
        if (i < 0) {
            i += TARGETS.size();
        }
        targetId = TARGETS.get(i);
        return targetId;
    }

    /** 给 GUI 的完整快照（整包发给客户端）。 */
    public record Snapshot(
            int throttlePercent,
            String targetId,
            double twrFull,
            double twrActual,
            double dvAvailable,
            double dvRequired,
            double launchDv,
            double departureDv,
            double captureDv,
            double landingDv,
            double phaseAngleDeg,
            double transferDays,
            double synodicDays,
            double burnSecondsAtThrottle,
            boolean canLiftOff,
            boolean enoughDeltaV
    ) {
    }

    public static Snapshot snapshot() {
        TrajectoryCalculator.MissionEstimate est = ProtonRocketSpec.estimate(targetId);
        int t = throttle;
        double frac = t / 100.0;
        if (est == null) {
            return new Snapshot(t, targetId, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, false, false);
        }
        double fullTwr = est.liftoffTwr();
        double actualTwr = fullTwr * frac;
        double burnAtThrottle = frac > 1e-6 ? est.totalBurnSeconds() / frac : Double.POSITIVE_INFINITY;
        return new Snapshot(t, targetId, fullTwr, actualTwr,
                est.availableDv(), est.totalRequiredDv(),
                est.departureSite().launchDv(), est.transfer().departureDv(),
                est.transfer().captureDv(), est.arrivalSite().landingDv(),
                est.transfer().phaseAngleDeg(), est.transfer().transferDays(), est.transfer().synodicDays(),
                burnAtThrottle, actualTwr > 1.0, est.enoughDeltaV());
    }
}
