package me.moltea.newhorizon.rocket;

/**
 * 登月火箭（LUNAR）实体飞行规格 —— 按用户定稿的 2026-12-22 游戏版分级分工：
 *
 * <ul>
 *   <li><b>一级</b>（原 S-IC 参数）：干重 137 t、推进剂 2,150 t；负责「地球起飞 → 200 km 入轨 → 地月转移注入」
 *       ≈12.0 km/s（比冲按游戏性放大 2.10 倍：海平面 537 s / 真空 620 s，推力沿用 2.8 倍游戏推力）；</li>
 *   <li><b>二级</b>（原 S-II 参数）：干重 40 t、推进剂 170 t、真空比冲 421 s；负责「环月捕获 0.82 + 动力下降 2.02
 *       + 月面起飞 1.78 + 返回地球 1.03 ≈ 5.66 km/s」；</li>
 *   <li><b>返回舱（三级）</b>：轻质 16 t、推进剂 0.4 t、比冲 620 s（高效小推力）；只做近地末段修正
 *       （≈0.15 km/s），最终开伞着陆；整趟任务飞得省刚好把 Δv 用完（全箭满装 ≈17.95 km/s，任务需求 ≈17.69 km/s）。</li>
 * </ul>
 *
 * <p>起飞质量 ≈ 2,514 t，起飞推重比 ≈ 3.9（游戏推力）；离线 AP 自动上升满油/70%/60% 装载都能入 200 km 圆轨道。</p>
 *
 * <p>与 unbound 燃料单位的关系：实体 {@code fuel} 字段（0..{@code tank()}，LUNAR 基础 10）作为整箭
 * 推进剂装载比例 —— 每级推进剂 = 规格满装 × (fuel / tank)。</p>
 */
public final class LunarRocketSpec {

    private LunarRocketSpec() {
    }

    /**
     * 一级推进级参数（纯数据，无 MC 依赖）。
     *
     * @param zhName      中文名
     * @param dryKg       该级干重（不含上面级；三级干重已含全部载荷）
     * @param propKg      满装推进剂质量（kg）
     * @param thrustSlN   海平面推力（N）
     * @param thrustVacN  真空推力（N）
     * @param ispSlS      海平面比冲（s）
     * @param ispVacS     真空比冲（s）
     */
    public record Stage(String zhName, double dryKg, double propKg, double thrustSlN, double thrustVacN,
                        double ispSlS, double ispVacS) {
    }

    /**
     * 游戏性推力倍率（2026-12-21 用户定稿「按实际游戏性调，不能为了写实真做写实，火箭飞不了/出不去大气」）：
     * 质量/推进剂/比冲保持土星五号量级，只把推力整体放大 —— 一级 58.5 s 烧完（45 km）、305 s 入 200 km 轨，
     * 满油/80%/60% 燃料都能在离线仿真里闭环入轨（见 12-21 笔记）。
     */
    public static final double GAME_THRUST_K1 = 2.8;
    public static final double GAME_THRUST_K2 = 3.8;
    public static final double GAME_THRUST_K3 = 4.8;

    /**
     * 游戏性比冲倍率（2026-12-22 用户定稿：一级到达月球、二级登月并带返回舱回地球、返回舱近地着陆后 Δv 刚好用完）：
     * 土星五号原始比冲下，一级只有 3.9 km/s，连入轨都不够；因此保持质量/推进剂/推力不变，只把一级比冲放大
     * 2.04 倍（真空比冲 304→620 s），用来兑换「地球起飞 → 200 km 入轨 → 地月转移注入」约 12.0 km/s。
     * 二级保持 421 s，推进剂 170 t 匹配「环月捕获 → 动力下降 → 月面起飞 → 返回地球」约 5.7 km/s。
     * 三级（返回舱）轻量化：干重 16 t（含载荷）、推进剂 0.4 t、比冲 620 s（高效小推力，约 12 s 烧完），
     * 只负责近地前的末段修正与姿态控制，最终靠开伞着陆。
     * 全箭满装 Δv ≈ 11.78 + 5.70 + 0.37 ≈ 17.85 km/s；对照任务需求：
     * 入轨 8.90 + 地月转移 3.13 = 12.03（一级，余约 0）；环月捕获 0.82 + 下降 2.02 + 上升 1.78 + 返回 1.03 = 5.66（二级，余约 0）；
     * 返回舱仅开伞着陆（≈0 Δv），末段可用 0.3 km/s 修正。整体余量约 0.1 km/s——飞得省刚好用完，乱飞就回不来。
     */
    public static final double GAME_ISP_K1 = 2.10;

    public static final Stage STAGE1 = new Stage("一级", 137_000.0, 2_150_000.0,
            34_500_000.0 * GAME_THRUST_K1, 38_700_000.0 * GAME_THRUST_K1,
            263.0 * GAME_ISP_K1, 304.0 * GAME_ISP_K1);
    public static final Stage STAGE2 = new Stage("二级", 40_000.0, 170_000.0,
            5_141_000.0 * GAME_THRUST_K2, 5_141_000.0 * GAME_THRUST_K2, 200.0, 500.0); // 2026-12-23 二级真空比冲 465→500：登月往返留出可靠余量（返回注入/再入修正不再见底）
    /** 返回舱：轻质（干重 16 t）+ 高比冲（620 s）+ 小推力（0.5×），推进剂 0.9 t（≈0.33 km/s 再入走廊修正 + RCS 余量）。 */
    public static final Stage STAGE3 = new Stage("返回舱", 16_000.0, 900.0,
            1_033_100.0 * 0.5, 1_033_100.0 * 0.5, 470.0, 620.0);

    /** 索引 0=一级、1=二级、2=三级（与 {@link LunarStageSpec} 的 STAGE1/STAGE2/STAGE3 对应）。 */
    public static final Stage[] STAGES = {STAGE1, STAGE2, STAGE3};

    /** 与 {@link LunarStageSpec#bit} 对应的推进级位掩码（索引同 {@link #STAGES}）。 */
    public static final int[] STAGE_BITS = {
            LunarStageSpec.STAGE1.bit, LunarStageSpec.STAGE2.bit, LunarStageSpec.STAGE3.bit};

    public static double fullPropKg() {
        double s = 0.0;
        for (Stage st : STAGES) {
            s += st.propKg();
        }
        return s;
    }

    public static double fullDryKg() {
        double s = 0.0;
        for (Stage st : STAGES) {
            s += st.dryKg();
        }
        return s;
    }

    /** 满装起飞质量（kg）。 */
    public static double fullLiftoffKg() {
        return fullDryKg() + fullPropKg();
    }
}
