package me.moltea.newhorizon.rocket;

/**
 * 一级火箭的物理参数（齐奥尔科夫斯基公式与 KSP 教程口径）。
 *
 * @param id          级名（仅用于显示）
 * @param dryMassKg   该级燃尽质量（含上面级，kg）
 * @param propellantKg 该级推进剂质量（kg）
 * @param thrustN     真空/额定推力（N）
 * @param ispSeconds  比冲（s）
 */
public record RocketStage(String id, double dryMassKg, double propellantKg, double thrustN, double ispSeconds) {

    /** 标准重力加速度（m/s²）；KSP 与教科书统一用 9.81（精确 9.80665）。 */
    public static final double G0 = 9.80665;

    public double wetMassKg() {
        return dryMassKg + propellantKg;
    }

    /** 齐奥尔科夫斯基公式：Δv = Isp · g0 · ln(m1/m2)。 */
    public double deltaV() {
        if (wetMassKg() <= 0 || dryMassKg() <= 0) {
            return 0;
        }
        return ispSeconds * G0 * Math.log(wetMassKg() / dryMassKg());
    }

    /** 推进剂质量流率：ṁ = F / (Isp · g0)（kg/s）。 */
    public double massFlowKgPerSec() {
        return ispSeconds <= 0 ? 0 : thrustN / (ispSeconds * G0);
    }

    /** 该级满推力点火时长（s）：t = 推进剂质量 / 质量流率。 */
    public double burnSeconds() {
        double flow = massFlowKgPerSec();
        return flow <= 0 ? 0 : propellantKg / flow;
    }
}
