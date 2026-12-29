package me.moltea.newhorizon.rocket;

/**
 * 火箭实体飞行物理规格（纯数据，无 MC 依赖）：登月火箭（土星五号级）与质子号（质子-M）。
 *
 * <p>飞行模型 {@link LunarFlight} 通过本规格取「各级干重 / 满装推进剂 / 推力 / 比冲 / 阻力面积 Cd·A」，
 * 让同一套 3D 动力学 + 自动驾驶 + 星图 + 机动节点同时服务两种运载火箭。</p>
 *
 * <p>三级顺序固定：索引 0 = 一级（起飞级），1 = 二级，2 = 三级（含全部载荷的干重）。
 * 各 Stage 的 dryKg 只含本级结构（上面级的干重/推进剂另计）。</p>
 */
public final class RocketSpec {

    /** 登月火箭（土星五号级）风阻面积 Cd·A（m²）：箭体直径 10 m 量级等效值。 */
    public static final double LUNAR_CD_A = 14.0;
    /** 质子号风阻面积 Cd·A（m²）：芯级 4.1 m + 6 助推环包络 ≈ 7.4 m 量级等效值。 */
    public static final double PROTON_CD_A = 8.0;

    public final String id;
    public final String zhName;
    /** 阻力面积 Cd·A（m²）。 */
    public final double cdA;
    /** 三级推进参数（索引 0=一级、1=二级、2=三级）。 */
    public final LunarRocketSpec.Stage[] stages;
    /**
     * 刚体姿态动力学（{@link RocketAttitude}）用的几何（SI 米，真实量级）：
     * 各级圆柱段长度（自箭底向上堆叠）、半径；参考半径（气动参考面积 π·refRadiusM²）。
     * 与体素世界比例（1 格 = 1000 m）无关 —— 飞行物理一律用真实米制尺寸。
     */
    public final double[] stageLenM;
    public final double[] stageRadM;
    public final double refRadiusM;

    // ── 气动/平衡（2026-12-22 按外观定制：登月火箭一级带尾翼、质子号无尾翼）──────────
    /**
     * 箭体法向力系数（相对 π·refRadiusM² 参考面积）：决定大气内「气流把箭体摆回速度方向」的刚度。
     * 之前长期用 0.05（几乎无气动力矩）导致大气内随便转向也能稳定跟踪指令；现在按真实量级给 1~2。
     */
    public final double cnNormal;
    /**
     * 压心位置：距当前在地位推进级底部的比例 × 当前在位总长（1.0 = 箭尖）。
     * 有尾翼（登月火箭一级）压心更低 → 风向标稳定；无尾翼（质子号/上面级）压心更接近质心 → 容易被气流打偏。
     */
    public final double cpFrac;

    // ── 自动驾驶（AP）上升参数：不同推重比的火箭用各自标定的重力转弯剖面与真空段上升率 ──
    /** 大气重力转弯终点高度（m）：低于该高度按固定俯仰剖面转弯，高于则进入真空段引导。 */
    public final double apTurnEndM;
    /** 大气段最大转弯角度（度）：targetPitch = 90 − apTurnDeg · k^0.55（k 为 400 m → apTurnEndM 的归一化高度）。 */
    public final double apTurnDeg;
    /** 真空段目标上升速度（m/s，保持此垂速的同时把余量推力全部给水平加速）。 */
    public final double apVrWanted;
    /** 真空段上升速度修正时间常数（s）。 */
    public final double apVrTau;
    /**
     * AP 上升段最大动压节流阈值（Pa）：&gt; 0 时动压超过该值就自动收油门（真实运载火箭的 Max-Q throttle bucket），
     * 0 = 不节流（全油门上升）。2026-12-21 游戏性推力档两型火箭均设为 0：推力放大后节流桶会把起飞加速度压掉、
     * 拖慢穿越云层/入轨节奏（HUD 仍有 MAX-Q 提示，但不再因动压解体 —— LIMITS.maxQPa=1e12）。
     */
    public final double apMaxQPa;

    private RocketSpec(String id, String zhName, double cdA, LunarRocketSpec.Stage[] stages,
                       double[] stageLenM, double[] stageRadM, double refRadiusM,
                       double cnNormal, double cpFrac,
                       double apTurnEndM, double apTurnDeg, double apVrWanted, double apVrTau, double apMaxQPa) {
        this.id = id;
        this.zhName = zhName;
        this.cdA = cdA;
        this.stages = stages;
        this.stageLenM = stageLenM;
        this.stageRadM = stageRadM;
        this.refRadiusM = refRadiusM;
        this.cnNormal = cnNormal;
        this.cpFrac = cpFrac;
        this.apTurnEndM = apTurnEndM;
        this.apTurnDeg = apTurnDeg;
        this.apVrWanted = apVrWanted;
        this.apVrTau = apVrTau;
        this.apMaxQPa = apMaxQPa;
    }

    /** 登月火箭（土星五号级，{@link LunarRocketSpec}）：AP 剖面沿用原标定（52 km 重力转弯、真空段 150 m/s 上升率）。 */
    // 几何（土星五号量级）：一级 S-IC 42 m（Ø10.1 m）/ 二级 S-II 24.8 m / 三级+飞船+逃逸塔 43.8 m，全高 110.6 m
    public static final double[] LUNAR_LEN_M = {42.0, 24.8, 43.8};
    public static final double[] LUNAR_RAD_M = {5.05, 5.05, 3.3};
    public static final double LUNAR_REF_R_M = 5.05;
    // 几何（质子-M 量级）：一级助推束+芯级 21 m（Ø7.4 m）/ 二级芯级 14 m / 三级+整流罩 23.2 m，全高 58.2 m
    public static final double[] PROTON_LEN_M = {21.0, 14.0, 23.2};
    public static final double[] PROTON_RAD_M = {3.7, 2.05, 2.05};
    public static final double PROTON_REF_R_M = 3.7;

    public static final RocketSpec LUNAR = new RocketSpec("lunar", "登月火箭", LUNAR_CD_A, LunarRocketSpec.STAGES,
            LUNAR_LEN_M, LUNAR_RAD_M, LUNAR_REF_R_M,
            1.65, 0.16,
            52_000.0, 84.0, 150.0, 8.0, 0.0);

    /** 质子号（质子-M 三级参数，见 {@link ProtonRocketSpec#FLIGHT_STAGES}）：无尾翼、压心更靠近质心，AP 剖面独立标定。 */
    public static final RocketSpec PROTON = new RocketSpec("proton", "质子号", PROTON_CD_A, ProtonRocketSpec.FLIGHT_STAGES,
            PROTON_LEN_M, PROTON_RAD_M, PROTON_REF_R_M,
            1.25, 0.34,
            52_000.0, 84.0, 150.0, 8.0, 0.0);

    /** 派生一份只改 AP 上升参数的规格副本（离线标定/调试用）。 */
    public RocketSpec withAscent(double turnEndM, double turnDeg, double vrWanted, double vrTau) {
        return new RocketSpec(id, zhName, cdA, stages, stageLenM, stageRadM, refRadiusM,
                cnNormal, cpFrac, turnEndM, turnDeg, vrWanted, vrTau, apMaxQPa);
    }

    /** 派生一份只改 Max-Q 节流阈值的规格副本（离线标定/调试用）。 */
    public RocketSpec withMaxQ(double maxQPa) {
        return new RocketSpec(id, zhName, cdA, stages, stageLenM, stageRadM, refRadiusM,
                cnNormal, cpFrac, apTurnEndM, apTurnDeg, apVrWanted, apVrTau, maxQPa);
    }

    /** 派生一份只改气动系数的规格副本（离线标定/调试用）。 */
    public RocketSpec withAero(double cnNormal, double cpFrac) {
        return new RocketSpec(id, zhName, cdA, stages, stageLenM, stageRadM, refRadiusM,
                cnNormal, cpFrac, apTurnEndM, apTurnDeg, apVrWanted, apVrTau, apMaxQPa);
    }

    /** 按实体 KIND 编号取规格：0=登月、1=质子号（{@code RocketKind.PROTON.id}）；未知回退登月。 */
    public static RocketSpec byKind(int kind) {
        return kind == 1 ? PROTON : LUNAR;
    }

    public LunarRocketSpec.Stage stage(int index) {
        return stages[Math.max(0, Math.min(stages.length - 1, index))];
    }

    /** 满装推进剂总质量（kg）。 */
    public double fullPropKg() {
        double s = 0.0;
        for (LunarRocketSpec.Stage st : stages) {
            s += st.propKg();
        }
        return s;
    }

    /** 全部结构干重（含三级载荷，kg）。 */
    public double fullDryKg() {
        double s = 0.0;
        for (LunarRocketSpec.Stage st : stages) {
            s += st.dryKg();
        }
        return s;
    }

    /** 满装起飞质量（kg）。 */
    public double fullLiftoffKg() {
        return fullDryKg() + fullPropKg();
    }
}
