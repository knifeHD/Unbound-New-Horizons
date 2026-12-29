package me.moltea.newhorizon.rocket;

import java.util.Locale;

/**
 * 火箭与火箭之间的对接 / 高速碰撞判定（纯 Java，无 Minecraft 依赖；主世界实体与虚空运行时共用）。
 *
 * <p><b>对接条件（2026-12-22 用户要求：两枚飞行器保持接近平行速度、平稳对接，不做成容易爆炸的对接）</b>：</p>
 * <ul>
 *   <li>双方都必须是质子号（火星/金星两款载荷都有对接口）；登月火箭没有对接口，永远不能对接；</li>
 *   <li>两箭都已在飞行中（{@code launched}），且都未与其他火箭对接；</li>
 *   <li>距离 ≤ {@link #DOCK_RANGE_M}（80 m）；</li>
 *   <li>相对速度 ≤ {@link #DOCK_MAX_REL_SPEED}（3 m/s）——速度大小接近、方向接近平行；</li>
 *   <li>双方速度 > 5 m/s 时，速度矢量夹角 ≤ {@link #DOCK_MAX_VEL_ANGLE_DEG}（10°）；</li>
 *   <li>姿态接近平行：实际俯仰差 ≤ 12°、航向差 ≤ 12°。</li>
 * </ul>
 *
 * <p><b>高速碰撞</b>：两箭真实间距 ≤ 两者碰撞半径之和，且相对速度 ≥ {@link #COLLISION_SPEED_MPS}（25 m/s）
 * 时判定为高速碰撞（双方爆炸、乘员死亡）。对接窗口相对速度只有 ≤3 m/s，因此不会误判成碰撞。</p>
 */
public final class Docking {

    private Docking() {
    }

    public static final double DOCK_RANGE_M = 80.0;
    public static final double DOCK_MAX_REL_SPEED = 3.0;
    public static final double DOCK_MAX_VEL_ANGLE_DEG = 10.0;
    public static final double DOCK_MAX_PITCH_DIFF_DEG = 12.0;
    public static final double DOCK_MAX_HEAD_DIFF_DEG = 12.0;
    /** 速度低于该值（近似悬停/慢速）时不做速度矢量夹角判定，只看相对速度。 */
    public static final double DOCK_MIN_SPEED_FOR_PARALLEL = 5.0;

    /** 高速碰撞相对速度阈值（m/s）；低于该值即使贴近也不爆炸（避免慢速接近/对接误爆）。 */
    public static final double COLLISION_SPEED_MPS = 25.0;
    /** 碰撞半径下限（m）与按箭体参考半径的加值（贴身才判碰撞；对接窗口 ≤3 m/s 永不触发）。 */
    public static final double COLLISION_MIN_RADIUS_M = 5.0;
    public static final double COLLISION_RADIUS_EXTRA_M = 2.0;

    /** 对接判定结果（含 HUD/提示所需的全部遥测）。 */
    public record Check(boolean ok, String reason, boolean portOk, boolean launchedOk,
                        double distanceM, double relSpeedMps, double velAngleDeg,
                        double pitchDiffDeg, double headDiffDeg) {

        public static Check fail(String reason, boolean portOk, boolean launchedOk,
                                 double dist, double relSpeed, double velAngle, double pitchDiff, double headDiff) {
            return new Check(false, reason, portOk, launchedOk, dist, relSpeed, velAngle, pitchDiff, headDiff);
        }
    }

    /** 火箭是否有对接口（只有质子号火星/金星两款载荷有；登月火箭没有）。 */
    public static boolean hasDockingPort(RocketKind kind) {
        return kind == RocketKind.PROTON;
    }

    /**
     * 质子号是否还带着一级发射段（bit 1）。2026-12-24 用户定稿：一级未分离时太重不能对接；
     * 二级（bit 2）+三级（bit 4）+飞船可以对接（对接形态 = 飞船+二级+三级），三级/纯飞船也可。
     */
    public static boolean hasHeavyLaunchStages(int stageMask) {
        return (stageMask & 0b1) != 0;
    }

    /** 真实空间距离（m）。 */
    public static double distance(LunarFlight.State a, LunarFlight.State b) {
        double dx = a.px() - b.px(), dy = a.py() - b.py(), dz = a.pz() - b.pz();
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** 两箭相对速度（m/s，惯性速度差）。 */
    public static double relativeSpeed(LunarFlight.State a, LunarFlight.State b) {
        double dx = a.vx() - b.vx(), dy = a.vy() - b.vy(), dz = a.vz() - b.vz();
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    /** 两速度矢量夹角（度）；任一速度 < {@link #DOCK_MIN_SPEED_FOR_PARALLEL} 时返回 0。 */
    public static double velocityAngleDeg(LunarFlight.State a, LunarFlight.State b) {
        double sa = Math.sqrt(a.vx() * a.vx() + a.vy() * a.vy() + a.vz() * a.vz());
        double sb = Math.sqrt(b.vx() * b.vx() + b.vy() * b.vy() + b.vz() * b.vz());
        if (sa < DOCK_MIN_SPEED_FOR_PARALLEL || sb < DOCK_MIN_SPEED_FOR_PARALLEL) {
            return 0.0;
        }
        double dot = a.vx() * b.vx() + a.vy() * b.vy() + a.vz() * b.vz();
        double c = clamp(dot / (sa * sb), -1.0, 1.0);
        return Math.toDegrees(Math.acos(c));
    }

    /** 实际俯仰/航向差（度）：俯仰差取绝对值，航向差绕 360 取最小夹角。 */
    public static double[] attitudeDiffDeg(LunarFlight.State a, LunarFlight.State b) {
        double pa = LunarFlight.statePitchDeg(a), pb = LunarFlight.statePitchDeg(b);
        double ha = LunarFlight.stateHeadingDeg(a), hb = LunarFlight.stateHeadingDeg(b);
        double dp = Math.abs(pa - pb);
        double dh = Math.abs(wrap180(ha - hb));
        return new double[]{dp, dh};
    }

    /**
     * 能否平稳对接：返回逐项遥测与第一项不满足的原因（HUD 实时显示，玩家据此精确调整）。
     * 对接本身不会造成爆炸或损毁。
     */
    public static Check check(LunarFlight.State a, RocketKind kindA, int maskA,
                              LunarFlight.State b, RocketKind kindB, int maskB) {
        double dist = distance(a, b);
        double rel = relativeSpeed(a, b);
        double velAng = velocityAngleDeg(a, b);
        double[] att = attitudeDiffDeg(a, b);
        double dp = att[0], dh = att[1];
        boolean portA = hasDockingPort(kindA), portB = hasDockingPort(kindB);
        boolean portOk = portA && portB;
        boolean launchedOk = a.launched() && b.launched();
        if (!portA && !portB) {
            return Check.fail("双方都没有对接口（登月火箭无对接口）", false, launchedOk, dist, rel, velAng, dp, dh);
        }
        if (!portA) {
            return Check.fail("本方是" + kindA.zhName + "：没有对接口，不能对接", false, launchedOk, dist, rel, velAng, dp, dh);
        }
        if (!portB) {
            return Check.fail("对方是" + kindB.zhName + "：没有对接口，不能对接", false, launchedOk, dist, rel, velAng, dp, dh);
        }
        if (!launchedOk) {
            return Check.fail("双方都必须已升空才能对接", true, false, dist, rel, velAng, dp, dh);
        }
        // 2026-12-24 用户定稿：只禁止「一级未分离」；带二级也可以对接（飞船+二级+三级）
        if (hasHeavyLaunchStages(maskA) || hasHeavyLaunchStages(maskB)) {
            return Check.fail("飞船太重，无法对接（需先抛离一级火箭；带二级可对接）", true, true, dist, rel, velAng, dp, dh);
        }
        if (dist > DOCK_RANGE_M) {
            return Check.fail(String.format(Locale.ROOT, "距离过远 %.1f m（需 ≤%.0f m）", dist, DOCK_RANGE_M),
                    true, true, dist, rel, velAng, dp, dh);
        }
        if (rel > DOCK_MAX_REL_SPEED) {
            return Check.fail(String.format(Locale.ROOT, "相对速度 %.2f m/s 过快（需 ≤%.1f m/s 平行伴飞）",
                    rel, DOCK_MAX_REL_SPEED), true, true, dist, rel, velAng, dp, dh);
        }
        if (velAng > DOCK_MAX_VEL_ANGLE_DEG) {
            return Check.fail(String.format(Locale.ROOT, "速度方向不平行（夹角 %.1f°，需 ≤%.0f°）",
                    velAng, DOCK_MAX_VEL_ANGLE_DEG), true, true, dist, rel, velAng, dp, dh);
        }
        if (dp > DOCK_MAX_PITCH_DIFF_DEG) {
            return Check.fail(String.format(Locale.ROOT, "俯仰未对齐（差 %.1f°，需 ≤%.0f°）",
                    dp, DOCK_MAX_PITCH_DIFF_DEG), true, true, dist, rel, velAng, dp, dh);
        }
        if (dh > DOCK_MAX_HEAD_DIFF_DEG) {
            return Check.fail(String.format(Locale.ROOT, "航向未对齐（差 %.1f°，需 ≤%.0f°）",
                    dh, DOCK_MAX_HEAD_DIFF_DEG), true, true, dist, rel, velAng, dp, dh);
        }
        return new Check(true, "可平稳对接：距离 %.1f m · 相对速度 %.2f m/s · 速度夹角 %.1f° · 姿态差 %.1f°/%.1f°"
                .formatted(dist, rel, velAng, dp, dh), true, true, dist, rel, velAng, dp, dh);
    }

    /** 单枚火箭碰撞球半径（m）：按型号参考半径 + 余量。 */
    public static double collisionRadiusM(RocketKind kind) {
        double ref = kind == null ? 4.0 : kind.spec.refRadiusM;
        return Math.max(COLLISION_MIN_RADIUS_M, ref + COLLISION_RADIUS_EXTRA_M);
    }

    /** 两箭是否发生高速碰撞（真实间距 ≤ 半径和 且 相对速度 ≥ 25 m/s）。 */
    public static boolean isHighSpeedCollision(LunarFlight.State a, RocketKind kindA,
                                               LunarFlight.State b, RocketKind kindB) {
        if (a == null || b == null) {
            return false;
        }
        double dist = distance(a, b);
        double sum = collisionRadiusM(kindA) + collisionRadiusM(kindB);
        if (dist > sum) {
            return false;
        }
        return relativeSpeed(a, b) >= COLLISION_SPEED_MPS;
    }

    /**
     * 对接后燃料再平衡：把两箭「仍在位分级」中的推进剂按总质量守恒重新分配为使两边
     * 装载比例相同（只动在位分级的推进剂，不改已抛离级）。返回 {A前, B前, A后, B后} 或 null（无容量）。
     * 仅修改传入的两个 LunarFlight 的 prop；调用方负责更新质量与同步。
     */
    public static double[] balanceFuel(LunarFlight a, int maskA, LunarFlight b, int maskB) {
        double capA = fuelCapacity(a, maskA), capB = fuelCapacity(b, maskB);
        double curA = fuelAmount(a, maskA), curB = fuelAmount(b, maskB);
        double totalCap = capA + capB;
        if (totalCap <= 1.0E-6 || curA + curB <= 1.0E-9) {
            return null;
        }
        double frac = Math.max(0.0, Math.min(1.0, (curA + curB) / totalCap));
        setFuelFraction(a, maskA, frac);
        setFuelFraction(b, maskB, frac);
        return new double[]{curA, curB, fuelAmount(a, maskA), fuelAmount(b, maskB)};
    }

    private static double fuelCapacity(LunarFlight f, int mask) {
        RocketSpec spec = f.spec();
        double cap = 0.0;
        for (int i = 0; i < 3; i++) {
            if ((mask & (1 << i)) != 0) {
                cap += spec.stages[i].propKg();
            }
        }
        return cap;
    }

    private static double fuelAmount(LunarFlight f, int mask) {
        double sum = 0.0;
        for (int i = 0; i < 3; i++) {
            if ((mask & (1 << i)) != 0) {
                sum += f.prop(i);
            }
        }
        return sum;
    }

    private static void setFuelFraction(LunarFlight f, int mask, double frac) {
        RocketSpec spec = f.spec();
        for (int i = 0; i < 3; i++) {
            if ((mask & (1 << i)) != 0) {
                f.setProp(i, spec.stages[i].propKg() * frac);
            }
        }
    }

    public static double clamp(double v, double a, double b) {
        return v < a ? a : (v > b ? b : v);
    }

    public static double wrap180(double deg) {
        return ((deg + 180.0) % 360.0 + 360.0) % 360.0 - 180.0;
    }
}
