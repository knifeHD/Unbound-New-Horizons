package me.moltea.newhorizon.rocket;

/**
 * 火箭损毁 / 爆炸判定（按 KSP 原版机制调研结果，2026-12-21）。
 *
 * <p>KSP 原版部件有三条主要毁伤途径（见 KSP Wiki Part 表 / CFG 文档 / 过热页）：
 * <ol>
 *   <li><b>撞击</b>：部件 cfg 的 {@code crashTolerance} 是「能承受的最大撞击速度（m/s）」，
 *       超过就被摧毁。典型值：指令舱 8~20（Mk1 着陆舱 8、Mk1-3 20），隔热盾 9，
 *       结构桁架 70~80，小八角支柱 7，轮子 20~150；</li>
 *   <li><b>过热</b>：每个部件有最高承受温度 {@code maxTemp}（K，指令舱约 2000~2700 K，
 *       隔热盾约 3300~3500 K 并靠烧蚀剂带走热量）；热量在相邻部件间传导，
 *       过热条到 100%（温度超上限）部件爆炸；发动机发热随油门增大；</li>
 *   <li><b>气动 / 结构过载</b>：动态压 q = ½ρv²，Max-Q 出现在约 11~14 km、约 30 kPa（航天飞机/Apollo/F9）；
 *       原版 KSP 火箭部件「异常结实」，基本不会因 q 解体（FAR/RP-1 等模组才做严格结构失效），
 *       我们可按设计值作为可选判定（默认宽容）。</li>
 * </ol>
 *
 * <p>另：原版无「落地变回方块」的逆过程 —— 一旦发射、火箭实体化即不可逆，落地/坠毁都保持实体状态。
 * 本类只做纯数学判定，供火箭实体每 tick 调用。</p>
 */
public final class RocketDamage {

    private RocketDamage() {
    }

    public static final double G0 = 9.80665;

    /** 部件毁伤阈值。默认值取 KSP 指令舱/储箱级别的典型值。 */
    public record Limits(double crashToleranceMps, double maxTempK, double maxQPa, double maxG) {
        public static final Limits DEFAULT = new Limits(12.0, 2200.0, 40_000.0, 50.0);
        /** 质子-M 箭体：结构件按 20 m/s 冲击容限、金属箱体 2500 K、与航天飞机同级 Max-Q 约 35 kPa。 */
        public static final Limits PROTON = new Limits(20.0, 2500.0, 35_000.0, 50.0);
    }

    public enum Cause {
        NONE, CRASH, OVERHEAT, AERO_STRESS, OVER_G
    }

    public record Result(Cause cause, double value, double limit) {
        public boolean destroyed() {
            return cause != Cause.NONE;
        }
    }

    /** 动态压 q = ½ρv²（Pa）。 */
    public static double dynamicPressure(double densityKgM3, double speedMps) {
        return 0.5 * densityKgM3 * speedMps * speedMps;
    }

    /** 撞击判定：撞击速度 > crashTolerance（m/s）→ 摧毁。 */
    public static Result impact(double impactSpeedMps, Limits limits) {
        if (impactSpeedMps > limits.crashToleranceMps()) {
            return new Result(Cause.CRASH, impactSpeedMps, limits.crashToleranceMps());
        }
        return new Result(Cause.NONE, impactSpeedMps, limits.crashToleranceMps());
    }

    /** 过热判定：温度 > maxTemp（K）→ 爆炸（对应 KSP 过热条 100%）。 */
    public static Result heat(double temperatureK, Limits limits) {
        if (temperatureK > limits.maxTempK()) {
            return new Result(Cause.OVERHEAT, temperatureK, limits.maxTempK());
        }
        return new Result(Cause.NONE, temperatureK, limits.maxTempK());
    }

    /** 气动过载判定：q > 设计上限 → 结构失效（原版默认不严格，这里按设计值启用）。 */
    public static Result aeroStress(double qPa, Limits limits) {
        if (qPa > limits.maxQPa()) {
            return new Result(Cause.AERO_STRESS, qPa, limits.maxQPa());
        }
        return new Result(Cause.NONE, qPa, limits.maxQPa());
    }

    /** 过载判定：加速度 / g0 > maxG（部件 Wiki 表列的 Tolerance(g) 口径）。 */
    public static Result gForce(double accelerationMps2, Limits limits) {
        double g = Math.abs(accelerationMps2) / G0;
        if (g > limits.maxG()) {
            return new Result(Cause.OVER_G, g, limits.maxG());
        }
        return new Result(Cause.NONE, g, limits.maxG());
    }

    /** 综合检查：任一条件超限即摧毁（优先返回第一个命中的原因）。 */
    public static Result checkAll(double impactSpeedMps, double temperatureK, double qPa,
                                  double accelerationMps2, Limits limits) {
        Result r = impact(impactSpeedMps, limits);
        if (r.destroyed()) {
            return r;
        }
        r = heat(temperatureK, limits);
        if (r.destroyed()) {
            return r;
        }
        r = aeroStress(qPa, limits);
        if (r.destroyed()) {
            return r;
        }
        return gForce(accelerationMps2, limits);
    }
}
