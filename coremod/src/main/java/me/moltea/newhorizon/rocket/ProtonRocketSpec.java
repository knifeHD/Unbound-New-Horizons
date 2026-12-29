package me.moltea.newhorizon.rocket;

import java.util.List;

/**
 * 质子-M（Proton-M）真实公开参数（用于轨迹估算、节流阀 GUI 与后续火箭实体）。
 *
 * <p>数据来源：Proton-M 公开规格（RocketAtlas / Wikipedia）：
 * <ul>
 *   <li>起飞质量 705 t（本表三级+23 t LEO 载荷约 692 t，未含 Briz-M 上面级）；</li>
 *   <li>一级：6×RD-275M，海平面推力 10,532 kN / 真空 11,600 kN，Isp 285 s（SL）/ 316 s（vac），
 *       空重 30.6 t，推进剂 419 t，工作时间约 108~119 s；</li>
 *   <li>二级：4×RD-0210，真空推力 2,400 kN，Isp 327 s，空重 11.7 t，推进剂 156 t；</li>
 *   <li>三级：1×RD-0212，真空推力 613.8 kN，Isp 325 s，空重 4.185 t，推进剂 46.56 t。</li>
 * </ul>
 * {@link RocketStage} 约定 dryMassKg 已含上面级全部湿重；三级干重里并入 23 t LEO 载荷。
 */
public final class ProtonRocketSpec {

    private ProtonRocketSpec() {
    }

    public static final double PAYLOAD_KG = 23_000.0;

    /**
     * 质子-M 三级飞行规格（与 {@link #stages()} 同一组真实参数，但按 {@link LunarRocketSpec.Stage}
     * 口径拆开：干重只含本级结构、三级干重并入 23 t 载荷），供 {@link LunarFlight} 做 3D 动力学积分。
     *
     * <ul>
     *   <li>一级（6×RD-275M 助推束）：海平面 10,532 kN / 真空 11,600 kN，Isp 285 s / 316 s，
     *       干重 30.6 t，推进剂 419 t；</li>
     *   <li>二级（芯级 4×RD-0210）：真空 2,399 kN（海平面按 2,150 kN 近似），Isp 270 s / 327 s，
     *       干重 11.715 t，推进剂 156.113 t；</li>
     *   <li>三级（1×RD-0212 + 载荷）：真空 613.8 kN（海平面按 550 kN 近似），Isp 270 s / 325 s，
     *       干重 4.185 t + 23 t 载荷，推进剂 46.562 t。</li>
     * </ul>
     * 2026-12-22 用户定稿游戏版分级分工（见下方 FLIGHT_STAGES）：一级入轨 ≈9.04 km/s、二级变轨 ≈3.75 km/s、
     * 三级返回器修正/返回地球 ≈3.71 km/s，全箭 ≈16.49 km/s。
     */
    /** 游戏性推力倍率（2026-12-21 与登月火箭同口径：只放大推力；三级改为返回器后用小推力）。 */
    public static final double GAME_THRUST_K1 = 2.5;
    public static final double GAME_THRUST_K2 = 4.5;
    public static final double GAME_THRUST_K3 = 1.4; // 2026-12-23 返回器推力提高：火星/金星地面起飞与再入减速
    /** 游戏性推进剂余量倍率（一级推进剂仍按 20% 余量保留）。 */
    public static final double GAME_PROP_K = 1.20;
    /**
     * 一级游戏性比冲倍率（2026-12-22 用户定稿「质子号一级完成入轨、二级变轨、三级修正、返回器一次性回地球」）：
     * 真实质子号一级只有约 2.4 km/s，连入轨都不够；保持推进剂 502.8 t 不变，把一级比冲放大 1.68 倍
     * （真空 316→531 s）以兑换「起飞 → 200 km 入轨」约 9.0 km/s。二级推进剂 53 t（327 s，≈3.75 km/s）用于
     * 地火/地金转移注入（火星 3.61 / 金星 3.51 km/s）。三级改为轻质返回器：干重 6.5 t、比冲 600 s、
     * 推进剂 5.7 t（≈3.8 km/s），负责中途修正 + 从目标附近一次性返回地球（金星返回 ≈3.36 / 火星返回 ≈2.12 km/s）。
     * 全箭满装 Δv ≈ 9.04 + 3.75 + 3.82 ≈ 16.6 km/s。
     */
    public static final double GAME_ISP_K1 = 1.68;

    /**
     * 2026-12-22 二次配平（用户要求：质子号荷载必须能出发抵达火星/金星并返航）：
     * 按完整往返剖面（入轨 + 出发转移 + 捕获 + 下降 + 上升 + 返回转移 + 再入）：
     * 火星 ≈23,428 m/s、金星 ≈30,153 m/s（煤油口径；氢氧燃料再 ×1.3）。
     * 分级分工仍保持「一级入轨 / 二级变轨+捕获下降 / 三级返回器上升+返回」：
     *   一级 9,300 m/s（与登月火箭同口径，干重 30.6 t，推进剂 683.4 t）；
     *   二级 8,300 m/s（覆盖变轨 3.5 + 捕获 3.4 + 下降 1.1 km/s 并留余量；干重 11.7 t，推进剂 77.9 t，真空比冲 650 s，
     *        对应氢氧上面级级别的高效燃烧室，同时把起飞总重压在约 821 t、起飞推重比 3.6）；
     *   三级返回器 13,500 m/s（轻质高比冲：干重 6.5 t、推进剂 10.9 t、真空比冲 1400 s，负责目标星上升 +
     *        一次性返回地球 + 再入前修正）。
     * 全箭煤油满装 ≈31,100 m/s（金星往返 30,153 m/s 仍有约 950 m/s 余量）；氢氧燃料 ≈40,430 m/s。
     */
    public static final LunarRocketSpec.Stage[] FLIGHT_STAGES = {
            new LunarRocketSpec.Stage("质子号一级", 30_600.0, 683_387.0,
                    10_532_000.0 * GAME_THRUST_K1, 11_600_000.0 * GAME_THRUST_K1,
                    285.0 * GAME_ISP_K1, 316.0 * GAME_ISP_K1),
            new LunarRocketSpec.Stage("质子号二级", 11_715.0, 77_877.0,
                    2_150_000.0 * GAME_THRUST_K2, 2_399_000.0 * GAME_THRUST_K2, 500.0, 680.0),
            // 2026-12-23 定位：质子号标准配置仅支持月球/金星/火星（全箭煤油满装 ≈31 km/s 级）；
            // 返回器真空比冲 1400→1800 s：金星表面起飞入轨 + 返回注入 + 中途修正 + 再入走廊修正全程留出充足 Δv 余量；
            // 水星/谷神星/外太阳系需要未来新发动机/新燃料/更高 Δv 或手动途中加注，程序电脑不执行。
            new LunarRocketSpec.Stage("质子号返回器", 6_500.0, 10_876.0,
                    550_000.0 * GAME_THRUST_K3, 613_800.0 * GAME_THRUST_K3, 1600.0, 1800.0),
    };

    /** 从下到上的三级（第 0 级起飞级；与 {@link #FLIGHT_STAGES} 同一组参数，供任务估算/节流阀 GUI 用）。 */
    public static List<RocketStage> stages() {
        double st3Wet = 6_500.0 + 10_876.0;
        double st2Dry = 11_715.0 + st3Wet;
        double st2Wet = st2Dry + 77_877.0;
        double st1Dry = 30_600.0 + st2Wet;
        double st1Prop = 683_387.0;
        // 比冲取真空值（一级 316×1.78 s，二级 650 s，返回器 1800 s）
        return List.of(
                new RocketStage("质子号一级", st1Dry, st1Prop, 11_600_000.0 * GAME_THRUST_K1, 316.0 * GAME_ISP_K1),
                new RocketStage("质子号二级", st2Dry, 77_877.0, 2_399_000.0 * GAME_THRUST_K2, 650.0),
                new RocketStage("质子号返回器", 6_500.0, 10_876.0, 613_800.0 * GAME_THRUST_K3, 1400.0)
        );
    }

    /** 以地球为出发地的任务估算（目标为 Unbound 星球 id：moon/mars/venus/mercury/ceres）。 */
    public static TrajectoryCalculator.MissionEstimate estimate(String planetId) {
        CelestialBodies.Body target = CelestialBodies.byPlanetId(planetId);
        if (target == null || target == CelestialBodies.EARTH) {
            return null;
        }
        return TrajectoryCalculator.estimateMission(CelestialBodies.EARTH, target,
                TrajectoryCalculator.EARTH_PARKING_ALT, TrajectoryCalculator.DEFAULT_PARKING_ALT, stages());
    }
}
