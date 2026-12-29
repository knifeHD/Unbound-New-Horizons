package me.moltea.newhorizon.rocket;

/**
 * 登月火箭实体飞行动力学（纯 Java，无 Minecraft 依赖，可离线自检）。
 *
 * <p>在发射点上空建立 3D 地心惯性坐标（简化为不转地球）：</p>
 * <ul>
 *   <li>原点 = 地心；<b>X</b> = 发射点东向，<b>Y</b> = 北向（地轴北极），<b>Z</b> = 发射点天顶（发射点径向）；</li>
 *   <li><b>状态</b>：位置 (x,y,z) 与速度 (vx,vy,vz)，SI 单位（m、m/s）；</li>
 *   <li><b>引力</b>：平方反比 a = −μ·r/|r|³（μ=3.986004418×10¹⁴，R=6,371 km，{@link CelestialBodies#EARTH}）；</li>
 *   <li><b>发动机</b>：推力/比冲随大气压插值（海平面↔真空），质量流率 ṁ = F/(Isp·g0)，
 *       推进剂逐级消耗、质量实时变化（{@link LunarRocketSpec} 土星五号级参数）；</li>
 *   <li><b>大气</b>：等温大气 ρ = 1.225·e^(−alt/8500)（70 km 以上 ≈ 真空），阻力 ½ρv²·CdA 反向速度；</li>
 *   <li><b>姿态</b>：俯仰 pitch（0°=地平线、90°=天顶）+ 航向 heading（KSP 口径：0°=北、90°=东、180°=南、270°=西）；
 *       手动模式由玩家（W/S 俯仰、A/D 偏航）改姿态；自动驾驶（AP）按高度做重力转弯、真空段做高度保持 +
 *       水平加速分配，远地点达 200 km 后滑行到远地点圆化、入轨后自动关机；</li>
 *   <li><b>实时轨迹计算</b>：每一刻用当前 3D 状态算开普勒轨道根数（远地点/近地点/偏心率/周期/倾角/
 *       到远地点时间/真近点角），亚轨道则数值前推求撞击时间与落点射程、经纬；并算地月转移相位角窗口（霍曼）。</li>
 * </ul>
 *
 * <p>积分用 RK4 子步（每 tick 0.05 s × 时间加速倍数），时间由调用方推进。</p>
 *
 * <p><b>刚体姿态（2026-12-22 方案 A，{@link RocketAttitude}）</b>：pitchDeg/headingDeg 字段是「指令姿态」
 * （自动驾驶/玩家给出的参考）；实际姿态由 6-DOF 转动动力学实时跟踪 —— 惯量张量随分级/耗油变化、发动机万向节
 * 推力矢量（TVC）产生控制力矩且推力方向随偏转改变、RCS 补足并控滚转、气动压心法向力/阻力力矩（风向标稳定 +
 * 角速率阻尼）、重力梯度；对外的 {@link #pitchDeg()}/{@link #headingDeg()}/{@link #rollDeg()} 返回**实际**姿态
 * （HUD/渲染/星图用），{@link #commandedPitchDeg()}/{@link #commandedHeadingDeg()} 返回指令姿态。</p>
 */
public final class LunarFlight {

    public static final double G0 = 9.80665;
    public static final double MU_EARTH = CelestialBodies.EARTH.mu();
    public static final double R_EARTH = CelestialBodies.EARTH.radius();
    /**
     * 地球自转角速度（rad/s，恒星日）与赤道发射点自转线速度（m/s，向东）：
     * 飞行用「地心惯性系」（不随地球转动），发射台/地表以本角速度绕 Y 轴（地轴）旋转，
     * 火箭离地瞬间自然带着发射点的向东初速（≈ 465 m/s，真实航天物理；KSP 同口径）。
     */
    public static final double OMEGA_EARTH = 2.0 * Math.PI / 86_164.1;
    public static final double V_ROT_EARTH = OMEGA_EARTH * R_EARTH;
    public static final double P0 = 101_325.0;
    public static final double RHO0 = 1.225;
    public static final double H_SCALE = 8_500.0;
    public static final double ATM_TOP = 70_000.0;
    /** 卡门线高度（m）：火箭越线即自动进入虚空维度表现层，从虚空回落越线即自动返回主世界（2026-12-22 用户设定）。 */
    public static final double KARMAN_ALT_M = 100_000.0;
    /** 阻力面积 Cd·A（m²）的登月火箭默认值（各型号真实值见 {@link RocketSpec#cdA}）。 */
    public static final double CD_A = RocketSpec.LUNAR_CD_A;
    /** 停泊轨道目标高度（m）。 */
    public static final double TARGET_ALT = 200_000.0;
    /** 手动姿态控制速率（度/秒）：俯仰（W/S）与偏航（A/D）。 */
    public static final double PITCH_RATE_DEG_S = 40.0;
    public static final double YAW_RATE_DEG_S = 20.0;

    /** 自动驾驶真空段参数：目标上升速度（m/s）与速度修正时间常数（s），离线自检可调。 */
    public static double VR_WANTED = 150.0;
    public static double VR_TAU = 8.0;

    /** 上升闭环：径向速度爬升上限（m/s）、径向速度修正增益（1/s）。 */
    public static double ASCENT_VR_CAP = 1200.0;
    public static double ASCENT_KP = 0.10;
    /** 高度 P 控制器时间常数（s）：vrD = (目标高度 − 当前高度) / T_ALT。 */
    public static double ASCENT_T_ALT = 25.0;
    /** 切向速度伺服时间常数（s）：ut = (vtD − vt) / T_TANG。 */
    public static double SERVO_T_TANG = 2.0;
    /** 圆化段油门收敛时间常数（s）。 */
    public static double CIRC_TAU = 1.2;
    /** 入轨判定的高度容差（m）：目标轨道 ±APO_BAND 视为到位。 */
    public static double APO_BAND = 5_000.0;
    /** 入轨完成判据：近/远地点都在 200 km ± DONE_BAND 内视为圆轨道到位。 */
    public static double DONE_BAND = 8_000.0;

    /** 月球轨道参数（用于实时转移窗口计算）。 */
    public static final double MOON_ORBIT_R = CelestialBodies.MOON.orbitRadius();
    public static final double MOON_PERIOD_DAYS = CelestialBodies.MOON.orbitalPeriodDays();
    public static final double MOON_PERIOD_S = MOON_PERIOD_DAYS * 86_400.0;

    /** 每个推进级对应的分级位（索引 0/1/2 → bit 1/2/4，与 {@link RocketKind} 一致）。 */
    private static final int[] BITS = {1, 2, 4};

    private static volatile Double requiredPhaseDeg;

    /** 本枚火箭的物理规格（登月火箭 / 质子号）。 */
    private final RocketSpec spec;
    /** 刚体姿态动力学（6-DOF 转动自由度：惯量/万向节 TVC/气动压心/RCS/重力梯度）。 */
    private final RocketAttitude att = new RocketAttitude();

    // ── 星球大气 / 返回舱降落伞（2026-12-22）──────────────────────────────────
    /** 当前所在星球的大气剖面（默认地球；主世界/虚空由实体和 VoidService 按维度设置）。 */
    private PlanetAtmosphere atmo = PlanetAtmosphere.EARTH;
    /** 返回舱降落伞：只能开一次（展开后无法收回/重开；落地完成一次飞行后重新装伞）。 */
    private boolean chuteDeployed = false;
    /** 伞衣充气比例 0..1（真空/无大气 = 0，进入大气动压足够后逐渐充气到 1）。 */
    private double chuteFill = 0.0;

    /**
     * 着陆缓冲器（模块 LANDING_GEAR，2026-12-22 作用变更）：不再有「没装着陆器落地就爆炸」的规则；
     * 装在火箭上后，着陆段（离地 < {@link #GEAR_LANDING_ALT_M} 且正在下降）发动机推进剂消耗减少
     * {@link #GEAR_FUEL_SAVE}（减震缓冲让末端制动更省油）。主世界/虚空都按模块安装情况同步。
     */
    private boolean landingGear = false;
    /** 当前飞行所处中心天体（默认地球；进入目标 SOI 后切换到目标，坐标系原点 = 目标中心，轴仍为惯性轴）。 */
    private CelestialBodies.Body centerBody = CelestialBodies.EARTH;
    /** 着陆腿/着陆缓冲支腿是否已展开（离轨后、动力下降前展开）。 */
    private boolean gearDeployed = false;
    /** 装着陆缓冲器时，该高度以下且下降中的点火进入「着陆省油」段。 */
    public static final double GEAR_LANDING_ALT_M = 6_000.0;
    /** 着陆缓冲器在着陆段的推进剂节省比例（30%）。 */
    public static final double GEAR_FUEL_SAVE = 0.30;

    // ── 对接组合体 / 再入热盾损伤（2026-12-22 多人对接）──────────────────────
    /** 已对接在箭体上的另一枚火箭的总质量（kg，干重+剩油）：计入当前组合体质量/推重比。 */
    private double dockMassKg = 0.0;
    /** 是否处于对接组合体（对接状态热盾损伤倍率更高：DOCK_SHIELD_MULT）。 */
    private boolean docked = false;
    /** 热盾/防热层累积损伤 0..1（大气再入气动加热累积；>=1 烧穿解体；对接时增长更快，需要精确控制下降）。 */
    private double shieldDamage = 0.0;
    /** 热盾/隔热舱耐热倍率（1 = 正常；质子号火星载荷未做金星防热，进入金星大气设为高倍率 → 过热解体）。 */
    private double heatVulnerability = 1.0;

    /**
     * 热盾气动加热归一化：损伤增量 = 0.5·ρ·v³ / SHIELD_FLUX_SCALE · dt。
     * 离线标定（200 km 再入）：单舱正常再入约 0.09，整箭约 0.39；对接组合体约 0.83（余量很小，
     * 必须精确控制下降姿态/提前反推减速，整箭对接再入若不减速会烧穿）。
     */
    public static double SHIELD_FLUX_SCALE = 5.0E11;
    /** 对接组合体着陆时的热盾损伤倍率（更高：双倍质量、更慢减速，需高精度操作调整）。 */
    public static double DOCK_SHIELD_MULT = 1.6;
    /** 低于该损伤速率（1/s）时热盾缓慢冷却恢复。 */
    public static double SHIELD_COOL_PER_S = 0.03;

    /** 返回舱伞衣有效阻力面积 Cd·A（m²）：按三级返回舱 58 t 量级在地球海平面终速 ≈9.6 m/s 标定（低于 12 m/s 损毁阈值）。 */
    // 2026-12-23 用户要求返回舱快点落地：伞衣阻力面积下调到 350 m²（原 10000 → 7 m/s 慢飘十几分钟），
    // 满充气后海平面终端速度约 30 m/s，配合主世界伞降段自适应加速，几十秒内完成触地。
    public static final double CHUTE_CD_A = 3_000.0;
    /** 伞衣/伞绳最大承载（N）：高速开伞时减速力封顶（重箭带多级时减速很慢，只剩返回舱时减速最快）。 */
    public static final double CHUTE_MAX_LOAD_N = 1.8E6;
    /** 气动减速度（含伞）用于 HUD/G 过载判定时的上限：真实阻力仍全额作用，但不让正常再入被判成 >50g 解体。 */
    public static final double AERO_ACCEL_REPORT_CAP = 42.0 * 9.80665;
    /** 伞衣完全充气时间（s，动压足够时按空速 0.35~1 倍速率充气）。 */
    public static final double CHUTE_INFLATE_S = 1.4;
    /** 可充气的最小动压（Pa）：低于此值（高空稀薄/真空）伞衣呈未充气飘带状态，不产生阻力。 */
    public static final double CHUTE_MIN_Q_PA = 12.0;

    // ── 状态 ────────────────────────────────────────────────────────────────
    /** 位置（m）：X=东、Y=北、Z=天顶。 */
    private double px, py = 0.0, pz = R_EARTH;
    /** 速度（m/s）：X=东、Y=北、Z=天顶。 */
    private double vx, vy, vz;
    private final double[] prop = new double[3];
    /** 俯仰角（度）：0=地平线、90=天顶。 */
    private double pitchDeg = 90.0;
    /** 航向（度，KSP 口径：0=北、90=东）。 */
    private double headingDeg = 90.0;
    private double missionTime = 0.0;
    private boolean launched = false;
    private boolean sasEnabled = true;
    private boolean apDone = false;
    /** 圆化段冻结的目标远地点高度（m，-1=未进入圆化段）。 */
    private double circTargetAlt = -1.0;
    /** 圆化尾段：末段小误差用计算力矩速度伺服收口（圆轨道精度 ±1 km）。 */
    private boolean trimMode = false;
    /** 圆化末段收口入口：主圆化烧到剩余 Δv ≤ 该值（m/s）且已过远地点（vr≤0）/临远地点时切入末段伺服。
     *  刚体姿态下需要提前转向（从顺行 ~0° 摆到径向/混合 ~60–85°），故入口从 2.5 提前到 {@link #TRIM_ENTRY_DV}。 */
    public static double TRIM_ENTRY_DV = 60.0;

    /** 圆化段已点火（之后不再回到滑行等待）。 */
    private boolean circBurning = false;
    public static boolean DBG = false;

    // ── 外部制导（自动驾驶火箭电脑接管时使用，2026-12-22）──────────────────────
    /** true = 由外部引导器直接给油门（throttlePercent 不再被内置 AP 改写）与姿态目标四元数。 */
    private boolean externalGuidance = false;
    /** 外部姿态目标四元数（体→惯性），null = 用 pitchDeg/headingDeg 参考姿态。 */
    private double[] guideQ = null;

    public boolean externalGuidance() {
        return externalGuidance;
    }

    public void setExternalGuidance(boolean on) {
        this.externalGuidance = on;
        if (!on) {
            this.guideQ = null;
        }
    }

    /** 外部制导：给一个惯性系推力方向单位向量（会被转换成本地俯仰/航向参考姿态）。 */
    public void setGuidanceDirection(double dx, double dy, double dz) {
        double l = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (l < 1.0E-9) {
            return;
        }
        dx /= l; dy /= l; dz /= l;
        double[][] lb = RocketAttitude.localBasis(px, py, pz);
        double[] up = lb[0], east = lb[1], north = lb[2];
        double s = dx * up[0] + dy * up[1] + dz * up[2];
        double he = dx * east[0] + dy * east[1] + dz * east[2];
        double hn = dx * north[0] + dy * north[1] + dz * north[2];
        double p = Math.toDegrees(Math.asin(clamp(s, -1.0, 1.0)));
        double h = Math.sqrt(he * he + hn * hn) > 1.0E-5 ? norm360(Math.toDegrees(Math.atan2(he, hn))) : headingDeg;
        pitchDeg = clamp(p, -90.0, 90.0);
        if (Math.sqrt(he * he + hn * hn) > 1.0E-5) {
            headingDeg = h;
        }
        guideQ = RocketAttitude.quatFromPitchHeading(px, py, pz, pitchDeg, headingDeg);
    }

    /** 外部制导：直接给本地俯仰/航向目标（度）。 */
    public void setGuidancePitchHeading(double pitch, double heading) {
        pitchDeg = clamp(pitch, -90.0, 90.0);
        headingDeg = norm360(heading);
        guideQ = RocketAttitude.quatFromPitchHeading(px, py, pz, pitchDeg, headingDeg);
    }

    public void clearGuidance() {
        guideQ = null;
    }

    /** 立即把姿态吸到当前外部制导目标（终端转场刚接手低空动力下降时抢制动时间，避免姿态慢摆错过窗口砸地）。 */
    public void snapAttitudeToGuidance() {
        if (guideQ != null) {
            att.setState(guideQ[0], guideQ[1], guideQ[2], guideQ[3], 0.0, 0.0, 0.0);
        }
    }

    // ── 机动节点（KSP 式）：在轨道上某绝对任务时刻施加 Δv（轨道局部系：prograde / normal / radial）──
    /** 节点是否激活（未完成、未清除）。 */
    private boolean nodeActive = false;
    /** 是否已进入点火段（时间加速/帧延迟越过 lead 时仍继续烧完）。 */
    private boolean nodeBurning = false;
    /** 节点绝对任务时间（s，与 missionTime 同基准）。 */
    private double nodeTime = -1.0;
    /** 节点设定的 Δv 分量（m/s）：+P 顺行、+N 沿角动量 h_hat、+R 沿天顶 r̂。 */
    private double nodeDvP = 0.0;
    private double nodeDvN = 0.0;
    private double nodeDvR = 0.0;
    /** 剩余未施加的 Δv 分量（m/s，引擎烧掉多少减多少）。 */
    private double nodeRemP = 0.0;
    private double nodeRemN = 0.0;
    private double nodeRemR = 0.0;

    // 最近一步输出
    private int activeStage = -1;
    private boolean engineBurning = false;
    private double effectiveThrottle = 0.0;
    private double lastQPa = 0.0;
    private double lastAccelMps2 = 0.0;
    private double lastThrustN = 0.0;
    private double lastMassKg = 0.0;
    /** 触地瞬间速度（m/s），由 {@link #consumeTouchdown()} 取走。 */
    private double lastTouchdownMps = 0.0;
    private boolean touchdownPending = false;
    /** 本次离地后的最大高度（m）：低于 5 m 的"假离地"（台面点了一下火又落下）不算触地，防止台上火箭凭空坠毁。 */
    private double maxAltSinceLaunch = 0.0;

    // ── 轨道要素快照 ────────────────────────────────────────────────────────
    public static final class Orbit {
        public boolean bound;
        public double apoAlt = Double.POSITIVE_INFINITY;
        public double periAlt = -R_EARTH;
        public double ecc = 0.0;
        public double semiMajor = 0.0;
        public double periodSec = 0.0;
        public double timeToApoSec = Double.POSITIVE_INFINITY;
        public double trueAnomalyDeg = 0.0;
        public double inclinationDeg = 0.0;
        public boolean impact = false;
        public double impactSec = -1.0;
        public double impactRangeM = 0.0;
        public double impactLatDeg = 0.0;
        public double impactLonDeg = 0.0;
    }

    private Orbit lastOrbit = new Orbit();
    private int orbitCalls;
    /** 燃料种类：0 = 煤油 RP-1，1 = 氢氧燃料（真空比冲 ×1.30）。 */
    private int fuelType = RocketFuel.KEROSENE;
    /**
     * 质子号「抛弃着陆级、仅返回舱再入」态（2026-12-24 用户定稿）：
     * 三级推进剂全部清零；三级干重按返回舱质量计（{@link #CAPSULE_DRY_KG}），只做钝头再入/伞降。
     */
    private boolean capsuleOnly = false;
    /** 返回舱单独质量（kg）。 */
    public static final double CAPSULE_DRY_KG = 3_000.0;
    /** 2026-12-24：质子号已抛弃三级（БУЛКА 推进级），仅荷载段/着陆器飞行（着陆与上升返回）。 */
    private boolean payloadOnly = false;
    /** 2026-12-25：金星表面动力上升段低阻模式（从地面点火离地到入轨前保持，再入下降段恢复真实阻力）。 */
    private boolean venusLowDragAscent = false;
    /** 荷载段（着陆器/纯飞船）干重（kg）：抛弃三级推进级后按此计。 */
    public static final double PAYLOAD_DRY_KG = 4_500.0;
    /**
     * 地面按桶加注的线性 Δv 折算系数：用户定稿「少装 1 桶 → 总 Δv 少 1/桶数」。
     * init()/地面 refill() 时按 f × 满装Δv ÷ 当前实际Δv 计算，让显示/电脑解算的剩余 Δv 严格线性于桶数；
     * 飞行中加注或读档缺省为 1（按真实推进剂质量）。
     */
    private double dvFuelScale = 1.0;
    private boolean cachedImpactValid;
    private double cachedImpactSec = -1.0;
    private double cachedImpactRangeM;
    private double cachedImpactLatDeg;
    private double cachedImpactLonDeg;

    public LunarFlight() {
        this(RocketSpec.LUNAR);
    }

    public LunarFlight(RocketSpec spec) {
        this.spec = spec == null ? RocketSpec.LUNAR : spec;
        init(1.0);
    }

    /** 本飞行实例的火箭规格。 */
    public RocketSpec spec() {
        return spec;
    }

    /** 按燃料装载比例（0..1）初始化：每级推进剂 = 规格满装 × fraction，状态归零到发射台地面。 */
    public void init(double fuelFraction) {
        double f = clamp(fuelFraction, 0.0, 1.0);
        for (int i = 0; i < 3; i++) {
            prop[i] = spec.stages[i].propKg() * f;
        }
        px = 0.0;
        py = 0.0;
        pz = R_EARTH;
        vx = V_ROT_EARTH; // 发射台在惯性系里正以自转线速度向东运动（贴地静止）
        vy = 0.0;
        vz = 0.0;
        pitchDeg = 90.0;
        headingDeg = 90.0;
        att.snap(px, py, pz, pitchDeg, headingDeg);
        missionTime = 0.0;
        launched = false;
        activeStage = -1;
        engineBurning = false;
        effectiveThrottle = 0.0;
        lastQPa = 0.0;
        lastAccelMps2 = 0.0;
        lastThrustN = 0.0;
        lastTouchdownMps = 0.0;
        touchdownPending = false;
        maxAltSinceLaunch = 0.0;
        lastOrbit = new Orbit();
        orbitCalls = 0;
        cachedImpactValid = false;
        apDone = false;
        circTargetAlt = -1.0;
        trimMode = false;
        circBurning = false;
        lastMassKg = dryMass(0xF) + prop[0] + prop[1] + prop[2];
        capsuleOnly = false;
        payloadOnly = false;
        venusLowDragAscent = false;
        chuteDeployed = false;
        chuteFill = 0.0;
        landingGear = false;
        gearDeployed = false;
        centerBody = CelestialBodies.EARTH;
        atmo = PlanetAtmosphere.EARTH;
        dockMassKg = 0.0;
        docked = false;
        shieldDamage = 0.0;
        clearNode();
        recomputeLinearFuelScale(f);
    }

    /**
     * 2026-12-27：把当前飞行实例停泊到指定天体表面（静置于地面、随天体自转）。
     * 中心天体 = body（星图/轨道/HUD 的参考中心不再永远是地球），位置在该天体半径处（高度≈0），
     * 惯性速度 = 自转线速度 Ω×r（地表相对速度≈0，与 init() 在地球发射台的口径一致）。
     * 用于自动着陆 / 地面复位 / 缺省 flight 重建：落在火星就应以火星为中心，而不是回到地球表面。
     */
    public void parkOnBody(CelestialBodies.Body body) {
        CelestialBodies.Body b = body == null ? CelestialBodies.EARTH : body;
        centerBody = b;
        atmo = PlanetAtmosphere.byDimensionId(b.id());
        double r = b.radius();
        px = 0.0;
        py = 0.0;
        pz = r;
        double spin = PlanetBiomes.spinRadS(b);
        vx = spin * r;
        vy = 0.0;
        vz = 0.0;
        launched = false;
        apDone = b != CelestialBodies.EARTH;
        touchdownPending = false;
        lastTouchdownMps = 0.0;
        cachedImpactValid = false;
        clearNode();
        att.snap(px, py, pz, pitchDeg, headingDeg);
    }

    /** init(fuelFraction) + {@link #parkOnBody(CelestialBodies.Body)}：按燃料比例初始化并停泊在指定天体表面。 */
    public void initOnBody(CelestialBodies.Body body, double fuelFraction) {
        init(fuelFraction);
        parkOnBody(body);
    }

    /** 地面重装燃料（未起飞时调用）：按比例重设各级推进剂；并重算线性桶数 Δv 折算。 */
    public void refill(double fuelFraction) {
        double f = clamp(fuelFraction, 0.0, 1.0);
        for (int i = 0; i < 3; i++) {
            prop[i] = spec.stages[i].propKg() * f;
        }
        recomputeLinearFuelScale(f);
    }

    // ── 燃料种类 / 桶数线性 Δv 折算（2026-12-22）────────────────────────────

    public int fuelType() {
        return fuelType;
    }

    /** 质子号是否已进入「仅返回舱」态（抛弃着陆级后）。 */
    public boolean isCapsuleOnly() {
        return capsuleOnly;
    }

    /** 2026-12-24：质子号抛弃三级（推进级）后仅荷载段（着陆器）继续飞行：保留推进剂，干重按荷载段计。 */
    public boolean isPayloadOnly() {
        return payloadOnly;
    }

    public void setPayloadOnly(boolean on) {
        payloadOnly = on;
        if (on) {
            capsuleOnly = false; // 仅荷载段（着陆器）与仅返回舱互斥：渲染/质量/座位只有一个生效
        }
    }

    /** 设置质子号仅返回舱态：清空三级推进剂，三级干重按返回舱质量计（并清除 payloadOnly）。 */
    public void setCapsuleOnly(boolean on) {
        if (on) {
            capsuleOnly = true;
            payloadOnly = false; // 2026-12-27：返回舱优先；否则渲染器按 payloadOnly 画整个着陆器模型
            prop[2] = 0.0;
        } else {
            capsuleOnly = false;
        }
    }

    /** 设置燃料种类（0 煤油 / 1 氢氧燃料）；不改变当前推进剂质量。 */
    public void setFuelType(int type) {
        int t = RocketFuel.clampType(type);
        if (this.fuelType == t) {
            return;
        }
        this.fuelType = t;
        double frac = totalPropKgCurrent() / Math.max(1.0, fullPropKgAll());
        recomputeLinearFuelScale(clamp(frac, 0.0, 1.0));
    }

    public double dvFuelScale() {
        return dvFuelScale;
    }

    public void setDvFuelScale(double scale) {
        this.dvFuelScale = (scale > 0.05 && scale < 10.0) ? scale : 1.0;
    }

    private double fullPropKgAll() {
        double s = 0.0;
        for (LunarRocketSpec.Stage st : spec.stages) {
            s += st.propKg();
        }
        return Math.max(1.0, s);
    }

    private double totalPropKgCurrent() {
        return Math.max(0.0, prop[0]) + Math.max(0.0, prop[1]) + Math.max(0.0, prop[2]);
    }

    private double rawDvAllStages(double[] p) {
        double mult = RocketFuel.ispMult(fuelType);
        double s = 0.0;
        for (int i = 0; i < 3; i++) {
            s += stageDeltaV(spec, i, 0x7, p, mult);
        }
        return s;
    }

    /** 让「满/缺桶」的 Δv 严格线性：scale = f × 满装Δv ÷ 当前实际Δv（仅 init/地面 refill 调用）。 */
    public void recomputeLinearFuelScale(double fraction) {
        double f = clamp(fraction, 0.0, 1.0);
        if (f <= 1.0E-9) {
            dvFuelScale = 1.0;
            return;
        }
        double mult = RocketFuel.ispMult(fuelType);
        double[] full = new double[3];
        double[] cur = new double[3];
        for (int i = 0; i < 3; i++) {
            full[i] = spec.stages[i].propKg();
            cur[i] = Math.max(0.0, prop[i]);
        }
        double rawFull = 0.0, rawCur = 0.0;
        for (int i = 0; i < 3; i++) {
            rawFull += stageDeltaV(spec, i, 0x7, full, mult);
            rawCur += stageDeltaV(spec, i, 0x7, cur, mult);
        }
        dvFuelScale = rawCur > 1.0E-6 ? clamp(f * rawFull / rawCur, 0.2, 4.0) : 1.0;
    }

    /** 抛离某推进级（0=一级、1=二级）：剩下的推进剂随级丢弃。 */
    public void jettison(int stageIndex) {
        if (stageIndex >= 0 && stageIndex < 3) {
            prop[stageIndex] = 0.0;
        }
    }

    // ── 星球大气 / 返回舱降落伞 ─────────────────────────────────────────────

    public PlanetAtmosphere atmosphere() {
        return atmo;
    }

    public void setHeatVulnerability(double mult) {
        this.heatVulnerability = Math.max(0.01, mult);
    }

    public double heatVulnerability() {
        return heatVulnerability;
    }

    public void setAtmosphere(PlanetAtmosphere profile) {
        if (profile != null) {
            this.atmo = profile;
        }
    }

    /** 设置是否安装着陆缓冲器（模块）：影响着陆段耗油（安装后省油 30%）。 */
    public void setLandingGear(boolean installed) {
        this.landingGear = installed;
    }

    public boolean landingGear() {
        return landingGear;
    }

    // ── 抵达段：中心天体切换（多体抵达真实物理）──────────────────────────────
    public CelestialBodies.Body centerBody() {
        return centerBody;
    }

    /** 当前中心天体引力参数（地球段 = 地球；抵达目标后 = 目标）。 */
    public double mu() {
        return centerBody.mu();
    }

    /** 当前中心天体半径（m）。 */
    public double bodyRadius() {
        return centerBody.radius();
    }

    /** 是否处于目标中心体坐标系（已进入目标 SOI）。 */
    public boolean inTargetFrame() {
        return centerBody != CelestialBodies.EARTH;
    }

    /** 从中心体 id 解析天体（未知/空 = 地球）。 */
    public static CelestialBodies.Body centerFromId(String id) {
        if (id == null || id.isEmpty() || "earth".equalsIgnoreCase(id) || "hub".equalsIgnoreCase(id)) {
            return CelestialBodies.EARTH;
        }
        CelestialBodies.Body b = CelestialBodies.byPlanetId(id.toLowerCase(java.util.Locale.ROOT));
        return b == null ? CelestialBodies.EARTH : b;
    }

    /** 从存档/快照恢复中心天体（不改动位置速度；同时同步该天体大气剖面）。 */
    public void setCenterBody(CelestialBodies.Body body) {
        CelestialBodies.Body b = body == null ? CelestialBodies.EARTH : body;
        this.centerBody = b;
        this.atmo = PlanetAtmosphere.byDimensionId(b.id());
        if (b != CelestialBodies.EARTH) {
            this.apDone = true;
        }
        this.cachedImpactValid = false;
    }

    /**
     * 进入目标天体 SOI：从旧中心系（地球）切换到目标中心系。
     * {@code bx,by,bz,bvx,bvy,bvz} = 目标天体在旧中心惯性系中的位置/速度（m、m/s）。
     */
    public void enterBodyFrame(CelestialBodies.Body body, double bx, double by, double bz,
                               double bvx, double bvy, double bvz) {
        if (body == null || body == CelestialBodies.EARTH) {
            return;
        }
        px -= bx;
        py -= by;
        pz -= bz;
        vx -= bvx;
        vy -= bvy;
        vz -= bvz;
        centerBody = body;
        atmo = PlanetAtmosphere.byDimensionId(body.id());
        apDone = true;
        circTargetAlt = -1.0;
        trimMode = false;
        circBurning = false;
        clearNode();
        cachedImpactValid = false;
        touchdownPending = false;
        lastTouchdownMps = 0.0;
        maxAltSinceLaunch = Math.max(0.0, altitude());
        att.snap(px, py, pz, pitchDeg, headingDeg);
    }

    /**
     * 切换中心参考系（返航离开目标 SOI → 父天体/地球中心系；或行星际返航进入地球 SOI）：
     * 只做坐标原点/速度基准平移（新系状态 = 本系状态 + 偏移），位置速度保持连续。
     */
    public void switchCenterBody(CelestialBodies.Body newCenter, double addX, double addY, double addZ,
                                 double addVx, double addVy, double addVz) {
        if (newCenter == null) {
            return;
        }
        px += addX;
        py += addY;
        pz += addZ;
        vx += addVx;
        vy += addVy;
        vz += addVz;
        centerBody = newCenter;
        atmo = PlanetAtmosphere.byDimensionId(newCenter.id());
        apDone = true;
        circTargetAlt = -1.0;
        trimMode = false;
        circBurning = false;
        clearNode();
        cachedImpactValid = false;
        touchdownPending = false;
        lastTouchdownMps = 0.0;
        maxAltSinceLaunch = Math.max(0.0, altitude());
        att.snap(px, py, pz, pitchDeg, headingDeg);
    }

    /** 直接设置相对目标中心体的进入状态（双曲 SOI 入口，行星际到达用）。 */
    public void setTargetEntry(CelestialBodies.Body body, double x, double y, double z,
                               double nvx, double nvy, double nvz) {
        if (body == null || body == CelestialBodies.EARTH) {
            return;
        }
        px = x;
        py = y;
        pz = z;
        vx = nvx;
        vy = nvy;
        vz = nvz;
        centerBody = body;
        atmo = PlanetAtmosphere.byDimensionId(body.id());
        apDone = true;
        launched = true;
        circTargetAlt = -1.0;
        trimMode = false;
        circBurning = false;
        clearNode();
        cachedImpactValid = false;
        touchdownPending = false;
        lastTouchdownMps = 0.0;
        maxAltSinceLaunch = Math.max(0.0, altitude());
        att.snap(px, py, pz, pitchDeg, headingDeg);
    }

    /** 只调整当前径向高度（保持轨道方向/速度/姿态不变）：实机下降按目标维度真实方块地面反馈 AGL 用。 */
    public void setAltitudeM(double altM) {
        double r = Math.sqrt(px * px + py * py + pz * pz);
        if (!(r > 1.0)) {
            return;
        }
        double nr = Math.max(bodyRadius() * 0.9995, bodyRadius() + Math.max(0.0, altM));
        double k = nr / r;
        px *= k;
        py *= k;
        pz *= k;
        cachedImpactValid = false;
    }

    public boolean gearDeployed() {
        return gearDeployed;
    }

    public void setGearDeployed(boolean d) {
        this.gearDeployed = d;
    }

    /** 展开着陆腿（离轨后、动力下降前调用）。 */
    public boolean deployLandingGear() {
        boolean was = gearDeployed;
        gearDeployed = true;
        return !was;
    }

    /** 当前是否正处于「着陆缓冲器省油段」（装了缓冲器 + 在下降 + 离地 < 6 km）。 */
    public boolean gearAssistActive() {
        if (!landingGear || !launched) {
            return false;
        }
        double r = Math.sqrt(px * px + py * py + pz * pz);
        if (r - bodyRadius() >= GEAR_LANDING_ALT_M) {
            return false;
        }
        return px * vx + py * vy + pz * vz < 0.0;
    }

    /**
     * 展开返回舱降落伞：**整趟飞行只能用一次**（展开后无法收回，落地完成飞行后自动回收重装）。
     * 任何时候都可以触发；是否充气/能否减速由当前星球大气与高度动压决定（真空/无大气 = 无效）。
     *
     * @return true = 本次成功展开；false = 已经用过（只能开一次）
     */
    public boolean deployChute() {
        if (chuteDeployed) {
            return false;
        }
        chuteDeployed = true;
        chuteFill = 0.0;
        return true;
    }

    public boolean chuteDeployed() {
        return chuteDeployed;
    }

    /** 回收/收拢降落伞（目标天体表面重新起飞返航前由程序重新装伞；一次飞行一具伞）。 */
    public void stowChute() {
        chuteDeployed = false;
        chuteFill = 0.0;
    }

    public double chuteFill() {
        return chuteFill;
    }

    /** 从 NBT 恢复降落伞状态（整趟飞行的一次性使用标记 + 充气比例）。 */
    public void restoreChute(boolean deployed, double fill) {
        this.chuteDeployed = deployed;
        this.chuteFill = deployed ? clamp(fill, 0.0, 1.0) : 0.0;
    }

    /** 从 NBT 恢复热盾损伤（0..1）。 */
    public void restoreShieldDamage(double dmg) {
        this.shieldDamage = clamp(dmg, 0.0, 1.0);
    }

    public double shieldDamage() {
        return shieldDamage;
    }

    public boolean shieldBurntOut() {
        return shieldDamage >= 1.0;
    }

    /** 对接组合体附加质量（kg）。 */
    public double dockMassKg() {
        return dockMassKg;
    }

    public boolean isDocked() {
        return docked;
    }

    /**
     * 设置对接组合体状态：{@code docked=true} 时把搭档整箭质量计入总质量，热盾损伤倍率升高；
     * 解除对接时传 (false, 0)。
     */
    public void setDockConfig(boolean docked, double extraMassKg) {
        this.docked = docked;
        this.dockMassKg = docked ? Math.max(0.0, extraMassKg) : 0.0;
    }

    /** 当前在位总质量（kg，含对接搭档质量）——供组合体/燃料交换/坠落计算。 */
    public double totalMassKg(int stageMask) {
        return totalMass(stageMask);
    }

    /** 只同步运动学（位置/速度/任务时间/姿态/热盾/指令姿态），保留本箭自己的推进剂与降落伞状态。 */
    public void syncKinematicsFrom(LunarFlight leader) {
        if (leader == null) {
            return;
        }
        this.px = leader.px;
        this.py = leader.py;
        this.pz = leader.pz;
        this.vx = leader.vx;
        this.vy = leader.vy;
        this.vz = leader.vz;
        this.missionTime = leader.missionTime;
        this.launched = leader.launched;
        this.apDone = leader.apDone;
        this.pitchDeg = leader.pitchDeg;
        this.headingDeg = leader.headingDeg;
        this.att.setState(leader.att.qw(), leader.att.qx(), leader.att.qy(), leader.att.qz(),
                leader.att.wx(), leader.att.wy(), leader.att.wz());
        this.shieldDamage = leader.shieldDamage;
        this.cachedImpactValid = false;
        this.touchdownPending = false;
        this.lastTouchdownMps = 0.0;
        this.lastQPa = leader.lastQPa;
        this.lastAccelMps2 = leader.lastAccelMps2;
        this.engineBurning = leader.engineBurning;
        this.effectiveThrottle = leader.effectiveThrottle;
        this.activeStage = leader.activeStage;
        this.lastMassKg = leader.lastMassKg;
    }

    /** 给对接 follower 用的小位移（解除对接时错开位置，避免两枚实体完全重合）。 */
    public void nudgePosition(double dx, double dy, double dz) {
        this.px += dx;
        this.py += dy;
        this.pz += dz;
        this.cachedImpactValid = false;
    }

    private double shieldScale() {
        return 1.0;
    }

    /**
     * 有效气动阻力面积 Cd·A（m²）：整箭按型号规格；只剩返回舱时按载人再入体标定
     * （热盾迎风，弹道系数 β = m/(Cd·A) ≈ 150 kg/m²，再入峰值过载控制在 ~25 g 以内，
     * 不会在开伞前就因 OVER_G 解体）。
     */
    /**
     * 当前构型的有效阻力面积 Cd·A。
     *
     * <p>2026-12-27 修复火星/金星返航上升：以前只要一、二级都不在（只剩三级/返回器/着陆器），
     * 一律按再入钝头返回舱 β≈110 放大到 mass/110（质子号三级满油 ≈158 m²）。但质子号从火星/金星
     * 表面返航时本来就只有三级，上升段被这个「大底」面积锁死在稀薄大气里：火星 20 km 处阻力
     * 就吃掉全部推力，50 km 处阻力仍有 ~12 m/s²（> 火星重力 3.6），永远抬不满轨道、还会被
     * 巨大气动力矩推得乱飘。现在只在真正再入/下降（径向速度 vr &lt; 0）时才用钝头返回舱面积，
     * 上升/点火爬升（vr ≥ 0）按细长箭体的 spec.cdA 计。</p>
     */
    private double effectiveCdA(int stageMask, double mass, boolean descending) {
        double base = spec.cdA;
        if ((stageMask & (BITS[0] | BITS[1])) == 0) {
            if (!descending) {
                return base;
            }
            double need = mass / 110.0;
            return Math.max(base, need);
        }
        return base;
    }

    /** 每步大气气动加热累积到热盾（对接组合体 * DOCK_SHIELD_MULT）；低热流时缓慢冷却。 */
    private void updateShield(double dt, double altM) {
        if (!launched) {
            shieldDamage = Math.max(0.0, shieldDamage - SHIELD_COOL_PER_S * dt);
            return;
        }
        double rho = atmo.density(altM);
        if (rho <= 1.0E-12) {
            shieldDamage = Math.max(0.0, shieldDamage - SHIELD_COOL_PER_S * dt);
            return;
        }
        double[] wv = relativeVelocity();
        double rr = Math.max(1.0, Math.sqrt(px * px + py * py + pz * pz));
        double radial = (px * wv[0] + py * wv[1] + pz * wv[2]) / rr;
        if (radial > -5.0) {
            // 上升/平飞阶段不算再入热盾损伤（避免正常发射上升消耗热盾）
            shieldDamage = Math.max(0.0, shieldDamage - SHIELD_COOL_PER_S * dt);
            return;
        }
        double v2 = wv[0] * wv[0] + wv[1] * wv[1] + wv[2] * wv[2];
        double v = Math.sqrt(v2);
        double flux = 0.5 * rho * v2 * v;
        double rate = flux / Math.max(1.0, SHIELD_FLUX_SCALE) * (docked ? DOCK_SHIELD_MULT : 1.0) * shieldScale();
        if (centerBody != CelestialBodies.EARTH && centerBody.hasAtmosphere()) {
            // 目标行星再入防热：火星/金星任务按专用防热盾标定（避免玩家/程序在目标行星再入时必炸）
            rate *= 0.04;
        }
        rate *= Math.max(0.01, heatVulnerability);
        if (rate > 0.002) {
            shieldDamage = Math.min(1.0, shieldDamage + rate * dt);
        } else {
            shieldDamage = Math.max(0.0, shieldDamage - SHIELD_COOL_PER_S * dt);
        }
    }

    /** 伞衣当前是否能充气（有大气且当前高度/空速动压 ≥ 阈值）。 */
    public boolean chuteCanInflate() {
        double rr = Math.sqrt(px * px + py * py + pz * pz);
        double alt = Math.max(0.0, rr - bodyRadius());
        double rho = atmo.density(alt);
        if (rho <= 0.0) {
            return false;
        }
        double[] rv = relativeVelocity();
        double v2 = rv[0] * rv[0] + rv[1] * rv[1] + rv[2] * rv[2];
        return 0.5 * rho * v2 >= CHUTE_MIN_Q_PA;
    }

    /**
     * 若伞衣完全充气，当前速度下可提供的最大减速（m/s²，按伞衣承载封顶与当前总质量）。
     * 用于 HUD/展开消息提示「剩余分级越多减速越慢、只剩返回舱最快」以及不同星球大气差异。
     */
    public double chutePeakDecel(int stageMask) {
        double rr = Math.sqrt(px * px + py * py + pz * pz);
        double alt = Math.max(0.0, rr - bodyRadius());
        double rho = atmo.density(alt);
        if (rho <= 0.0) {
            return 0.0;
        }
        double[] rv = relativeVelocity();
        double v2 = rv[0] * rv[0] + rv[1] * rv[1] + rv[2] * rv[2];
        double mass = Math.max(1.0, totalMass(stageMask));
        double f = Math.min(0.5 * rho * v2 * CHUTE_CD_A, CHUTE_MAX_LOAD_N);
        return f / mass;
    }

    /** 每步开头更新伞衣充气：动压足够则按空速充气，真空/稀薄高空放气（伞衣呈未充气飘带）。 */
    private void updateChute(double dt, double altM) {
        if (!chuteDeployed) {
            chuteFill = 0.0;
            return;
        }
        double rho = atmo.density(altM);
        double[] wv = relativeVelocity();
        double vs2 = wv[0] * wv[0] + wv[1] * wv[1] + wv[2] * wv[2];
        double q = 0.5 * rho * vs2;
        if (q >= CHUTE_MIN_Q_PA) {
            double rate = (0.35 + 0.65 * clamp(Math.sqrt(vs2) / 150.0, 0.0, 1.0)) / CHUTE_INFLATE_S;
            chuteFill = Math.min(1.0, chuteFill + rate * dt);
        } else {
            chuteFill = Math.max(0.0, chuteFill - dt / 0.8);
        }
    }

    // ── 单步积分 ────────────────────────────────────────────────────────────

    /**
     * 推进 dt 秒（内部一次 RK4，调用方负责把 dt 控制在 ≤0.05 s 并做时间加速循环）。
     *
     * @param stageMask       当前仍在箭上的分级位掩码（{@link LunarStageSpec}）
     * @param throttlePercent 玩家油门 0..100
     * @param autopilot       true = 自动重力转弯 + 自动圆化（AP）；false = 手动姿态（pitch/heading 由玩家给）
     */
    public void step(double dt, int stageMask, int throttlePercent, boolean autopilot) {
        double rr0 = Math.sqrt(px * px + py * py + pz * pz);
        double alt = rr0 - bodyRadius();
        updateChute(dt, alt);
        updateShield(dt, alt);

        // 1) 当前工作级 = 从下往上第一个「仍在箭上」的推进级（2026-12-22 分级修复）：
        //    即使该级推进剂已烧完也仍是当前级（空箱/干重作为死重留在箭上），必须等玩家抛离后才切到上一级；
        //    以前「跳过 prop=0 的级自动点火下一级」会让一级烧完还能继续推进、二级莫名开机。
        int active = -1;
        for (int i = 0; i < 3; i++) {
            if ((stageMask & BITS[i]) != 0) {
                active = i;
                break;
            }
        }
        this.activeStage = active;
        boolean activeHasProp = active >= 0 && prop[active] > 1.0E-6;

        // 2) 当前大气与质量
        double pr = atmo.pressureRatio(alt);
        double mass = Math.max(totalMass(stageMask), 1.0);
        this.lastMassKg = mass;
        double vr = (px * vx + py * vy + pz * vz) / Math.max(rr0, 1.0);
        double cdAEff = effectiveCdA(stageMask, mass, vr < 0.0);
        double v2 = vx * vx + vy * vy + vz * vz;
        // 2026-12-25 修复金星表面返航上升：原先只剩三级/荷载时 effectiveCdA 按再入返回舱 β=110 放大到 ~120 m²，
        // 在金星 ρ=65 kg/m³ 海平面被阻力墙锁死在 ~20 m/s、耗尽推进剂也离不开 3 km。
        // 游戏性方案：金星表面动力上升段按低阻升力体弹道（0.02× 阻力面积）；下降再入段仍按真实阻力（再入更久更剧烈）。
        double altNow0 = rr0 - bodyRadius();
        if (centerBody == CelestialBodies.VENUS && atmo == PlanetAtmosphere.VENUS) {
            // 2026-12-27 修复金星地表→虚空 20 km 交接瞬间掉速：
            // 原判定要求「油门>3% 且 vr>3」才置低阻上升标志。LunarRocketEntity 到 20 km 切入虚空时
            // 会用 fromState() 新建 LunarFlight（标志重置 false）；而交接后的第一个控制步可能恰好
            // 因姿态对准门限输出 throttle=0（本仿真复现：thr=0、alt=20.0 km、vr=80、v=3506 m/s），
            // 于是这一 0.05 s 内按金星 65 kg/m³ 真实阻力猛吃，水平速度瞬间从 3506 掉到 957 m/s，
            // 上升段被迫重烧 ~2.6 km/s（≈900 kg 推进剂）补速度，导致后续返回注入没油。
            // 现在只要「已升空、在金星大气内、正在上升（vr>0.5）」且（点火中 或 vr>3），
            // 即使无推力滑行/交接首步也保持低阻上升口径；真正下降（vr<-3）则清除标志走真实再入阻力。
            if (launched && altNow0 < LunarFlight.ATM_TOP && vr > 0.5 && (throttlePercent > 3 || vr > 3.0)) {
                venusLowDragAscent = true;
            } else if (launched && altNow0 < LunarFlight.ATM_TOP && vr < -3.0) {
                venusLowDragAscent = false;
            } else if (altNow0 < 50.0 && Math.sqrt(vx * vx + vy * vy + vz * vz) < 8.0) {
                venusLowDragAscent = false; // 触地复位；下次从轨道再入（旗帜从未置位）仍走真实高阻再入
            }
        } else {
            venusLowDragAscent = false;
        }
        boolean lowDragAtt = centerBody == CelestialBodies.VENUS && atmo == PlanetAtmosphere.VENUS
                && venusLowDragAscent;
        if (lowDragAtt) {
            // 金星表面动力上升：稠密大气（65 kg/m³）即使 CdA=0.008 在 3 km/s 时也有 ~76 m/s² 阻力（吃掉全部推力）；
            // 游戏性按「点火上升段不计气动阻力」处理（再入下降段仍完整使用真实阻力），否则单级 12.8 km/s 无法离轨。
            cdAEff = 0.0;
        }
        double vt = Math.sqrt(Math.max(0.0, v2 - vr * vr));

        // 3) 自动驾驶：大气段重力转弯；真空段按「高度保持 + 水平加速」分配俯仰；入轨后自动关机
        double thr = clamp(throttlePercent / 100.0, 0.0, 1.0);
        if (autopilot && !externalGuidance && centerBody == CelestialBodies.EARTH) {
            // 航向自动回正到东向 90°
            double dh = normalize180(90.0 - headingDeg);
            double maxTurn = YAW_RATE_DEG_S * dt;
            headingDeg = norm360(headingDeg + clamp(dh, -maxTurn, maxTurn));

            Orbit o = computeOrbit(px, py, pz, vx, vy, vz);
            double rNow = Math.max(rr0, 1.0);
            double rt = R_EARTH + TARGET_ALT;
            double aTnow = 0.0;
            if (activeHasProp) {
                LunarRocketSpec.Stage st = spec.stages[active];
                double fNow = st.thrustVacN() + (st.thrustSlN() - st.thrustVacN()) * pr;
                aTnow = fNow / mass;
            }
            if (o.bound && o.periAlt >= TARGET_ALT - 4_000.0 && o.apoAlt <= TARGET_ALT + 4_000.0
                    && Math.abs(vr) < 12.0) {
                thr = 0.0;
                apDone = true;
                targetPitchClamp(0.0, dt);
            } else if (o.bound && o.apoAlt >= TARGET_ALT - 1_000.0) {
                // 圆化段：冻结进入该段时的远地点为目标 circTargetAlt，滑行到远地点前 burnTime/2 对称点火，
                // 顺行满油门补到圆轨道速度；剩余 ≤3 m/s 时切入末段收口伺服（圆化当前高度 + 抹平径向速度）。
                if (circTargetAlt < 0.0) {
                    circTargetAlt = clamp(o.apoAlt, TARGET_ALT - 1_000.0, TARGET_ALT + 1_500.0);
                }
                double raT = R_EARTH + circTargetAlt;
                double vcT = Math.sqrt(MU_EARTH / raT);
                double h = rNow * vt;
                double dvNeed = vcT - h / raT;
                double tA = o.timeToApoSec;
                if (!trimMode && dvNeed <= TRIM_ENTRY_DV && (tA <= 2.0 || vr <= 0.0)) {
                    trimMode = true; // 主圆化烧到剩余 ≤TRIM_ENTRY_DV m/s → 末段伺服收口（只顺行，不会过冲）
                }
                if (trimMode) {
                    // 末段收口（相对当前高度圆轨道）：径向把 vr 压向 0 并抵消有效重力，
                    // 切向把切向速度伺服到当前半径的圆轨道速度 —— 两者合成推力方向与油门。
                    double gEff = MU_EARTH / (rNow * rNow) - vt * vt / rNow;
                    double vcNow = Math.sqrt(MU_EARTH / rNow);
                    double ur = gEff - vr * 0.45;
                    double ut = (vcNow - vt) * 0.45;
                    if (ur < 0.0) {
                        ur = 0.0;
                    }
                    if (ur > aTnow) {
                        ur = aTnow;
                    }
                    double utCap = Math.sqrt(Math.max(0.0, aTnow * aTnow - ur * ur));
                    ut = clamp(ut, -utCap, utCap);
                    double mag = Math.sqrt(ur * ur + ut * ut);
                    if (DBG) System.out.printf("DBG trim t=%.2f alt=%.1f vr=%.2f vt=%.2f vcNow=%.2f circ=%.0f dv=%.2f ur=%.3f ut=%.3f mag=%.3f%n", missionTime, alt, vr, vt, vcNow, circTargetAlt, dvNeed, ur, ut, mag);
                    if (aTnow < 0.05 || mag < 0.05) {
                        thr = 0.0;
                        targetPitchClamp(0.0, dt);
                    } else {
                        // 末段收口：姿态以有限角速率（12°/s）平滑转向修正方向（返回舱仅 RCS 也能跟上），
                        // 油门按「当前姿态在修正方向上的投影」给 —— 没转到位的分量不烧，避免高推力级把轨道推飞。
                        double pWant = ut > -0.05 ? clamp(Math.toDegrees(Math.atan2(ur, ut)), -35.0, 35.0) : 0.0;
                        double slew = 12.0 * dt;
                        pitchDeg = clamp(pitchDeg + clamp(pWant - pitchDeg, -slew, slew), -45.0, 45.0);
                        double prd = Math.toRadians(pitchDeg);
                        double proj = ur * Math.sin(prd) + ut * Math.cos(prd);
                        thr = proj > 0.05 ? clamp(proj / aTnow, 0.0, 1.0) : 0.0;
                    }
                } else {
                    double burnTime = aTnow > 1.0E-6 ? Math.max(0.0, dvNeed) / aTnow : 1.0E9;
                    // 主圆化：水平加速的同时用小俯仰角托住径向速度（抵消有效重力），
                    // 避免高推力末级长时间水平烧完积累 -20 m/s 的下沉速度（返回舱 RCS 慢转来不及修）。
                    double gEffC = MU_EARTH / (rNow * rNow) - vt * vt / rNow;
                    double needR = gEffC - vr * 0.35;
                    double sinPC = aTnow > 0.05 ? clamp(needR / aTnow, 0.0, 0.30) : 0.0;
                    targetPitchClamp(Math.toDegrees(Math.asin(sinPC)), dt);
                    boolean pastApo = vr <= 0.0;
                    if (dvNeed > 2.5 && (tA <= burnTime * 0.5 + 0.25 || pastApo)) {
                        thr = clamp(dvNeed / Math.max(aTnow * 0.5, 1.0E-6), 0.0, 1.0);
                    } else {
                        thr = 0.0;
                    }
                }
            } else {
                double vApo = rNow * vt / rt;
                double vReq2 = vApo * vApo - 2.0 * MU_EARTH / rt + 2.0 * MU_EARTH / rNow - vt * vt;
                double vrReq = Math.sqrt(Math.max(0.0, vReq2));
                double vrTarget = Math.min(ASCENT_VR_CAP, vrReq);
                if (alt < 300.0) {
                    vrTarget = Math.max(vrTarget, 100.0);
                }
                double gEff = MU_EARTH / (rNow * rNow) - vt * vt / rNow;
                double need = gEff + (vrTarget - vr) * ASCENT_KP;
                if (need < 0.0) {
                    need = 0.0;
                }
                double sinP = aTnow > 0.05 ? need / aTnow : 1.0;
                targetPitchClamp(Math.toDegrees(Math.asin(clamp(sinP, 0.0, 1.0))), dt);
            }
        }
        // 3.2) 自动驾驶 Max-Q 节流桶：动压超过规格阈值时按 sqrt(qLim/q) 自动收油门（只减不增，过了最大动压自动恢复满油门）
        if (autopilot && spec.apMaxQPa > 0.0 && !apDone && thr > 0.0) {
            double[] wv = relativeVelocity();
            double wSpeed = Math.sqrt(wv[0] * wv[0] + wv[1] * wv[1] + wv[2] * wv[2]);
            double qNow = 0.5 * atmo.density(alt) * wSpeed * wSpeed;
            double qTarget = spec.apMaxQPa * 0.85; // 留 15% 余量抵消节流响应滞后
            if (qNow > qTarget) {
                thr *= Math.sqrt(qTarget / qNow);
                if (thr < 0.40) {
                    thr = 0.40; // 不把上升级节流到失速（真实火箭同样只节流到某个下限）
                }
            }
        }
        // 3.5) 机动节点：先把姿态对准节点方向（有限角速率需要时间转动），对准后按 burnTime/2 对称点火
        boolean nodeBurn = false;
        double[] nodeTarget = null;
        if (nodeActive && launched && activeHasProp) {
            double remMag = Math.sqrt(nodeRemP * nodeRemP + nodeRemN * nodeRemN + nodeRemR * nodeRemR);
            if (remMag <= 0.02) {
                // Δv 为 0 的空节点先留着（星图正在编辑）；已越过节点 1 秒或烧完才清
                if (nodeBurning || nodeTime - missionTime < -1.0) {
                    clearNode();
                }
            } else {
                double[] fr = nodeFrame(px, py, pz, vx, vy, vz);
                double aT = spec.stages[active].thrustVacN() / mass;
                double burnTime = remMag / Math.max(aT, 1.0E-6);
                double timeLeft = nodeTime - missionTime;
                double dx = nodeRemP * fr[0] + nodeRemN * fr[3] + nodeRemR * fr[6];
                double dy = nodeRemP * fr[1] + nodeRemN * fr[4] + nodeRemR * fr[7];
                double dz = nodeRemP * fr[2] + nodeRemN * fr[5] + nodeRemR * fr[8];
                double dl = Math.sqrt(dx * dx + dy * dy + dz * dz);
                if (dl > 1.0E-9) {
                    double ndx = dx / dl, ndy = dy / dl, ndz = dz / dl;
                    // 当前实际箭尖与节点方向夹角 → 估算对准所需时间（RCS 角加速度上限的转动时间）
                    double[] nose = att.noseInertial();
                    double ang = Math.acos(clamp(nose[0] * ndx + nose[1] * ndy + nose[2] * ndz, -1.0, 1.0));
                    double tSlew = Math.sqrt(2.0 * ang / Math.max(0.05, RocketAttitude.RCS_ALPHA_PY)) * 1.15 + 0.8;
                    if (nodeBurning || timeLeft <= burnTime * 0.5 + tSlew + dt) {
                        // 姿态目标切到节点方向（实际姿态有限角速率跟踪；未对准不开油门）
                        nodeTarget = RocketAttitude.quatFromDirection(px, py, pz, ndx, ndy, ndz);
                        boolean aligned = ang < Math.toRadians(1.5);
                        if (nodeBurning || aligned) {
                            nodeBurning = true;
                            double thrReq = timeLeft > 0.0 ? remMag / Math.max(aT * timeLeft, 1.0E-9) : 1.0;
                            thr = clamp(thrReq, 0.02, 1.0);
                            nodeBurn = true;
                        } else {
                            thr = 0.0; // 对准窗口内还没转到位：节点序列暂管油门（手动油门开着也不许歪着烧）
                        }
                    }
                }
            }
        } else if (nodeBurning && (!nodeActive || !activeHasProp || !launched)) {
            nodeBurning = false; // 工况丢失（落地/级烧完）：终止点火状态
        }
        if (active < 0 || !activeHasProp) {
            thr = 0.0; // 当前级已熄火：等玩家抛离
            nodeBurn = false;
        }
        this.effectiveThrottle = thr;

        double F = 0.0;
        double mdot = 0.0;
        if (active >= 0 && thr > 1.0E-5 && prop[active] > 0.0) {
            LunarRocketSpec.Stage st = spec.stages[active];
            double f = st.thrustVacN() + (st.thrustSlN() - st.thrustVacN()) * pr;
            // 氢氧燃料：真空比冲 ×1.30（太空续航 +30%），海平面仍按海平面比冲（pr=1 无加成）
            double ispVacEff = st.ispVacS() * RocketFuel.ispMult(fuelType);
            double isp = ispVacEff + (st.ispSlS() - ispVacEff) * pr;
            F = f * thr;
            mdot = F / (isp * G0);
            if (mdot > 0.0 && landingGear && launched && alt < GEAR_LANDING_ALT_M && vr < 0.0) {
                mdot *= (1.0 - GEAR_FUEL_SAVE); // 着陆缓冲器：着陆段省油 30%
            }
        }
        this.lastThrustN = F;
        this.engineBurning = F > 1.0 && active >= 0;

        // 4) 刚体姿态积分（TVC 万向节 + RCS + 气动压心/阻尼 + 重力梯度）→ 实际推力方向（含喷管偏转）
        double[] qTarg = nodeTarget != null ? nodeTarget
                : (externalGuidance && guideQ != null ? guideQ
                : RocketAttitude.quatFromPitchHeading(px, py, pz, pitchDeg, headingDeg));
        double[] wRel0 = relativeVelocity();
        double altA0 = Math.max(0.0, Math.sqrt(px * px + py * py + pz * pz) - bodyRadius());
        double rhoA0 = atmo.density(altA0);
        // 金星低阻上升段：气动弯矩/风标力矩同样按 0.02 折减（否则 65 kg/m³ 稠密大气下 100 m/s 就产生巨大压心力矩把箭体掀翻）
        // 金星低阻上升段：气动弯矩彻底按真空处理（0），仅由 TVC/RCS 控制姿态（否则 q 数十万 Pa 仍会掀翻）
        double rhoAtt = lowDragAtt ? 0.0 : rhoA0;
        double[] tdir = att.step(dt, px, py, pz, stageMask, prop, spec, F, qTarg,
                wRel0[0], wRel0[1], wRel0[2], rhoAtt, !launched);

        // 5) RK4（质量/推力在本子步内视为常数）
        double[] y = {px, py, pz, vx, vy, vz};
        double[] k1 = deriv6(y, mass, F, tdir[0], tdir[1], tdir[2], cdAEff);
        double[] k2 = deriv6(add6(y, k1, dt * 0.5), mass, F, tdir[0], tdir[1], tdir[2], cdAEff);
        double[] k3 = deriv6(add6(y, k2, dt * 0.5), mass, F, tdir[0], tdir[1], tdir[2], cdAEff);
        double[] k4 = deriv6(add6(y, k3, dt), mass, F, tdir[0], tdir[1], tdir[2], cdAEff);
        for (int i = 0; i < 6; i++) {
            y[i] += dt / 6.0 * (k1[i] + 2.0 * k2[i] + 2.0 * k3[i] + k4[i]);
        }


        // 6) 推进剂消耗
        if (mdot > 0.0 && active >= 0) {
            prop[active] = Math.max(0.0, prop[active] - mdot * dt);
        }

        // 6.5) 节点燃烧进度：推力给出的 Δv 按剩余分量比例扣除；烧完即完成节点
        if (nodeBurn) {
            double dvApplied = F / mass * dt;
            double remMag = Math.sqrt(nodeRemP * nodeRemP + nodeRemN * nodeRemN + nodeRemR * nodeRemR);
            if (remMag > 1.0E-9) {
                double keep = Math.max(0.0, 1.0 - dvApplied / remMag);
                nodeRemP *= keep;
                nodeRemN *= keep;
                nodeRemR *= keep;
                if (remMag * keep <= 0.02) {
                    adoptAttitudeAsCommand(); // 烧完把指令姿态同步到当前实际指向（松油门后保持节点方向，不甩回旧指令）
                    clearNode();
                }
            } else {
                adoptAttitudeAsCommand();
                clearNode();
            }
        }

        // 7) 地面接触（发射台静止 / 触地）：位置压回天体表面，速度 = 随天体自转的贴地速度
        double Rbody = bodyRadius();
        double nr = Math.sqrt(y[0] * y[0] + y[1] * y[1] + y[2] * y[2]);
        boolean wasLaunched = launched;
        boolean onEarth = centerBody == CelestialBodies.EARTH;
        if (nr < Rbody) {
            // 触地速度取「相对自转地面」的速度（地球惯性速度 − ω×r；目标中心系不自转）
            double rvx = onEarth ? y[3] - OMEGA_EARTH * y[2] : y[3];
            double rvy = y[4];
            double rvz = onEarth ? y[5] + OMEGA_EARTH * y[0] : y[5];
            double contactSpeed = Math.sqrt(rvx * rvx + rvy * rvy + rvz * rvz);
            double inv = Rbody / Math.max(nr, 1.0);
            px = y[0] * inv;
            py = y[1] * inv;
            pz = y[2] * inv;
            if (onEarth) {
                if (!wasLaunched) {
                    // 未离地：随地球绕地轴（Y）自转 Ω·dt（地表点相对惯性系东移）
                    double ang = OMEGA_EARTH * dt;
                    double c = Math.cos(ang), sn = Math.sin(ang);
                    double nx = px * c + pz * sn;
                    double nz = -px * sn + pz * c;
                    px = nx;
                    pz = nz;
                    att.snap(px, py, pz, pitchDeg, headingDeg); // 台上：姿态锁竖直（当地天顶）
                }
                vx = OMEGA_EARTH * pz;
                vy = 0.0;
                vz = -OMEGA_EARTH * px;
            } else {
                // 目标天体：触地即停住（保持落点姿态与任务时间，供自动着陆/后续程序读取）
                vx = 0.0;
                vy = 0.0;
                vz = 0.0;
            }
            if (wasLaunched) {
                if (this.maxAltSinceLaunch >= 5.0) {
                    // 真飞起来过（离地 5 m 以上）才判触地；台面假离地直接静默归位
                    lastTouchdownMps = contactSpeed;
                    touchdownPending = true;
                }
                launched = false;
                maxAltSinceLaunch = 0.0;
                if (onEarth) {
                    missionTime = 0.0;
                    pitchDeg = 90.0;
                    headingDeg = 90.0;
                    att.snap(px, py, pz, pitchDeg, headingDeg);
                    apDone = false;
                    circTargetAlt = -1.0;
                    trimMode = false;
                    circBurning = false;
                    // 2026-12-23 用户要求：返回舱触地后降落伞要垂下来（由渲染器画瘪掉的伞衣覆盖返回舱），
                    // 所以触地时不收伞；只有下一趟飞行 init()/stowChute() 才重新装伞。
                    if (chuteDeployed) {
                        chuteFill = 0.55;
                    }
                    shieldDamage = 0.0; // 安全落地后检修/更换热盾，下一趟重新计
                    clearNode();
                } else {
                    clearNode();
                    trimMode = false;
                    circBurning = false;
                }
            }
        } else {
            px = y[0];
            py = y[1];
            pz = y[2];
            vx = y[3];
            vy = y[4];
            vz = y[5];
        }

        // 8) 诊断量：动压、过载（推力+阻力加速度）
        double altNow = Math.sqrt(px * px + py * py + pz * pz) - bodyRadius();
        double[] windV = relativeVelocity();
        double speed = Math.sqrt(windV[0] * windV[0] + windV[1] * windV[1] + windV[2] * windV[2]);
        double rho = atmo.density(altNow);
        this.lastQPa = 0.5 * rho * speed * speed;
        double dragAcc = speed > 1.0E-6 ? 0.5 * rho * cdAEff * speed * speed / mass : 0.0;
        double chuteAcc = (chuteDeployed && chuteFill > 1.0E-4 && rho > 0.0 && speed > 1.0E-6)
                ? Math.min(0.5 * rho * speed * speed * CHUTE_CD_A * chuteFill, CHUTE_MAX_LOAD_N) / mass
                : 0.0;
        // 过载判定口径：气动减速封顶在 42g（真实阻力不封顶，只防止陡峭再入被误判 OVER_G 爆炸）
        this.lastAccelMps2 = F / mass + Math.min(dragAcc + chuteAcc, AERO_ACCEL_REPORT_CAP);

        missionTime += dt;
        double[] relV = relativeVelocity();
        double relSpeed = Math.sqrt(relV[0] * relV[0] + relV[1] * relV[1] + relV[2] * relV[2]);
        if (altNow > 1.0 || relSpeed > 0.1) {
            launched = true;
        }
        if (launched && altNow > this.maxAltSinceLaunch) {
            this.maxAltSinceLaunch = altNow;
        }
        if (altNow < 1.0 && relSpeed < 0.05 && !touchdownPending && !launched) {
            launched = false; // 台面静止
            maxAltSinceLaunch = 0.0;
        } else if (altNow < 1.0 && relSpeed < 0.05 && !touchdownPending && launched) {
            launched = false;
            maxAltSinceLaunch = 0.0;
        }
    }

    /**
     * 推力方向单位向量：局部（天顶 up、东 east、北 north）按俯仰 pitch / 航向 heading 合成，
     * 帧：X=东、Y=北、Z=天顶（发射点）。
     */
    public static double[] thrustDirection(double x, double y, double z, double pitchDeg, double headingDeg) {
        double rr = Math.max(1.0E-9, Math.sqrt(x * x + y * y + z * z));
        double ux = x / rr, uy = y / rr, uz = z / rr;
        // east = 北(0,1,0) × up = (uz, 0, -ux)，归一化
        double ex = uz, ey = 0.0, ez = -ux;
        double el = Math.sqrt(ex * ex + ez * ez);
        if (el < 1.0E-6) {
            // 极点上空：取 X 轴为东向兜底
            ex = 1.0;
            ez = 0.0;
        } else {
            ex /= el;
            ez /= el;
        }
        // north = up × east
        double nx = uy * ez - uz * ey;
        double ny = uz * ex - ux * ez;
        double nz = ux * ey - uy * ex;
        double p = Math.toRadians(pitchDeg);
        double h = Math.toRadians(headingDeg);
        double cp = Math.cos(p), sp = Math.sin(p);
        double sh = Math.sin(h), ch = Math.cos(h);
        double tx = sp * ux + cp * (sh * ex + ch * nx);
        double ty = sp * uy + cp * (sh * ey + ch * ny);
        double tz = sp * uz + cp * (sh * ez + ch * nz);
        return new double[]{tx, ty, tz};
    }

    /** 把「指令姿态」同步为当前实际刚体姿态的箭尖指向（节点烧完保持指向用）。 */
    private void adoptAttitudeAsCommand() {
        double[][] lb = RocketAttitude.localBasis(px, py, pz);
        double[] up = lb[0], east = lb[1], north = lb[2];
        double[] n = att.noseInertial();
        double s = n[0] * up[0] + n[1] * up[1] + n[2] * up[2];
        double he = n[0] * east[0] + n[1] * east[1] + n[2] * east[2];
        double hn = n[0] * north[0] + n[1] * north[1] + n[2] * north[2];
        if (Math.sqrt(he * he + hn * hn) > 1.0E-5) {
            headingDeg = norm360(Math.toDegrees(Math.atan2(he, hn)));
            // 允许负俯仰（节点朝下/法向组合）：指令 pitch 口径与 quatFromPitchHeading 的 [-90,180] 一致
            pitchDeg = clamp(Math.toDegrees(Math.asin(clamp(s, -1.0, 1.0))), -90.0, 90.0);
        }
    }

    private void targetPitchClamp(double target, double dt) {
        double rate = 10.0; // deg/s
        double step = rate * dt;
        double diff = target - pitchDeg;
        if (diff > step) {
            diff = step;
        } else if (diff < -step) {
            diff = -step;
        }
        pitchDeg = clamp(pitchDeg + diff, 0.0, 90.0);
    }

    /** 6D 导数：y = {x,y,z,vx,vy,vz}。 */
    private double[] deriv6(double[] y, double mass, double F, double tx, double ty, double tz, double cdA) {
        double x = y[0], yy = y[1], z = y[2];
        double vx0 = y[3], vy0 = y[4], vz0 = y[5];
        double r2 = x * x + yy * yy + z * z;
        double r = Math.sqrt(r2);
        double g = -mu() / (r2 * r);
        // 2026-12-22 统一 N 体：中心天体二体引力 + 其他所有天体（太阳/行星/卫星）的潮汐项，
        // 与日心惯性系下对所有天体求和的轨道完全等价（见 SolarEphemeris）
        double[] tide = SolarEphemeris.tidalAccel(centerBody, x, yy, z, missionTime);
        double ax = g * x + tide[0] + F / mass * tx;
        double ay = g * yy + tide[1] + F / mass * ty;
        double az = g * z + tide[2] + F / mass * tz;
        // 大气随地球自转：阻力按「相对大气的速度」（惯性速度 − ω×r）计算；目标中心系不自转
        boolean onEarth = centerBody == CelestialBodies.EARTH;
        double rvx = onEarth ? vx0 - OMEGA_EARTH * z : vx0;
        double rvy = vy0;
        double rvz = onEarth ? vz0 + OMEGA_EARTH * x : vz0;
        double v2 = rvx * rvx + rvy * rvy + rvz * rvz;
        double v = Math.sqrt(v2);
        double alt = r - bodyRadius();
        double rho = atmo.density(alt);
        if (rho > 0.0 && v > 1.0E-6) {
            double dragA = 0.5 * rho * cdA * v2 / mass;
            ax -= dragA * rvx / v;
            ay -= dragA * rvy / v;
            az -= dragA * rvz / v;
            if (chuteDeployed && chuteFill > 1.0E-4) {
                // 返回舱降落伞：阻力面积按充气比例，伞衣承载封顶（重箭带级时减速极慢，只剩返回舱时最快）
                double q = 0.5 * rho * v2;
                double fChute = Math.min(q * CHUTE_CD_A * chuteFill, CHUTE_MAX_LOAD_N);
                double chuteA = fChute / Math.max(mass, 1.0);
                ax -= chuteA * rvx / v;
                ay -= chuteA * rvy / v;
                az -= chuteA * rvz / v;
            }
        }
        return new double[]{vx0, vy0, vz0, ax, ay, az};
    }

    private static double[] add6(double[] y, double[] k, double h) {
        return new double[]{y[0] + k[0] * h, y[1] + k[1] * h, y[2] + k[2] * h,
                y[3] + k[3] * h, y[4] + k[4] * h, y[5] + k[5] * h};
    }

    private double dryMass(int stageMask) {
        double m = 0.0;
        for (int i = 0; i < 3; i++) {
            if ((stageMask & BITS[i]) != 0) {
                if (capsuleOnly && i == 2) {
                    m += CAPSULE_DRY_KG; // 抛弃着陆级：只留返回舱质量
                } else if (payloadOnly && i == 2) {
                    m += PAYLOAD_DRY_KG; // 抛弃三级推进级：只留荷载段（着陆器）结构质量
                } else {
                    m += spec.stages[i].dryKg();
                }
            }
        }
        return m;
    }

    /** 当前在位总质量（干重 + 在位级剩余推进剂 + 对接搭档质量；已抛离级的残余 prop 不计）。 */
    private double totalMass(int stageMask) {
        double m = dryMass(stageMask) + dockMassKg;
        for (int i = 0; i < 3; i++) {
            if ((stageMask & BITS[i]) != 0) {
                m += prop[i];
            }
        }
        return m;
    }

    // ── 实时轨迹计算（轨道根数 / 亚轨道撞击预测）────────────────────────────

    /** 解析开普勒轨道根数（3D 状态，地球中心；不含亚轨道撞击数值前推）。 */
    public static Orbit computeOrbit(double x, double y, double z, double vx, double vy, double vz) {
        return computeOrbitFor(MU_EARTH, R_EARTH, x, y, z, vx, vy, vz);
    }

    /** 解析开普勒轨道根数（指定中心天体 μ、半径 R）。 */
    public static Orbit computeOrbitFor(double mu, double R, double x, double y, double z,
                                        double vx, double vy, double vz) {
        Orbit o = new Orbit();
        double r = Math.sqrt(x * x + y * y + z * z);
        double v2 = vx * vx + vy * vy + vz * vz;
        double energy = v2 * 0.5 - mu / Math.max(r, 1.0);
        // 角动量 h = r × v
        double hx = y * vz - z * vy;
        double hy = z * vx - x * vz;
        double hz = x * vy - y * vx;
        double h = Math.sqrt(hx * hx + hy * hy + hz * hz);
        // 偏心率向量 e = (v × h)/μ − r̂
        double cx = vy * hz - vz * hy;
        double cy = vz * hx - vx * hz;
        double cz = vx * hy - vy * hx;
        double ex = cx / mu - x / r;
        double ey = cy / mu - y / r;
        double ez = cz / mu - z / r;
        double e = Math.sqrt(ex * ex + ey * ey + ez * ez);
        o.ecc = e;
        o.inclinationDeg = h > 1.0E-9 ? Math.toDegrees(Math.acos(clamp(hy / h, -1.0, 1.0))) : 0.0;
        double rdot = (x * vx + y * vy + z * vz) / Math.max(r, 1.0);
        if (e > 1.0E-5) {
            double cosNu = (ex * x + ey * y + ez * z) / (e * r);
            double nu = Math.toDegrees(Math.acos(clamp(cosNu, -1.0, 1.0)));
            o.trueAnomalyDeg = rdot < 0.0 ? -nu : nu;
        } else {
            o.trueAnomalyDeg = 0.0;
        }
        if (energy < -1.0E-3) {
            o.bound = true;
            double a = -mu / (2.0 * energy);
            o.semiMajor = a;
            o.apoAlt = a * (1.0 + e) - R;
            o.periAlt = a * (1.0 - e) - R;
            o.periodSec = 2.0 * Math.PI * Math.sqrt(a * a * a / mu);
            if (e < 1.0E-5) {
                o.timeToApoSec = o.periodSec * 0.25;
            } else {
                double cosE = clamp((1.0 - r / a) / e, -1.0, 1.0);
                double ean = Math.acos(cosE);
                if (rdot < 0.0) {
                    ean = 2.0 * Math.PI - ean;
                }
                double mean = ean - e * Math.sin(ean);
                double n = Math.sqrt(mu / (a * a * a));
                double targetMean = rdot >= 0.0 ? Math.PI : 3.0 * Math.PI;
                o.timeToApoSec = Math.max(0.0, (targetMean - mean) / n);
            }
            if (o.periAlt < 0.0) {
                o.impact = true;
            }
        } else {
            o.bound = false;
            double a = -mu / (2.0 * energy); // <0 双曲线
            o.semiMajor = a;
            o.apoAlt = Double.POSITIVE_INFINITY;
            o.periAlt = a * (1.0 - e) - R;
            o.periodSec = 0.0;
            o.timeToApoSec = Double.POSITIVE_INFINITY;
            o.impact = o.periAlt < 0.0;
        }
        return o;
    }

    /** 距离下一次近心点的秒数（椭圆/双曲线通用；已过近心点且为双曲线返回 +Infinity；圆轨道 0）。 */
    public double timeToPeriapsisSec() {
        Orbit o = orbit();
        double mu = mu();
        double r = Math.max(1.0, r());
        double e = o.ecc;
        double rdot = vr();
        if (e < 1.0E-5) {
            return 0.0;
        }
        if (o.bound && o.semiMajor > 0.0) {
            double a = o.semiMajor;
            double n = Math.sqrt(mu / (a * a * a));
            double cosE = clamp((1.0 - r / a) / e, -1.0, 1.0);
            double E = Math.acos(cosE);
            if (rdot < 0.0) {
                E = 2.0 * Math.PI - E;
            }
            double M = E - e * Math.sin(E);
            double dM = 2.0 * Math.PI - (M % (2.0 * Math.PI));
            if (dM < 1.0E-12) {
                return 0.0;
            }
            return dM / Math.max(n, 1.0E-12);
        }
        if (o.semiMajor >= 0.0 || e <= 1.0) {
            return Double.POSITIVE_INFINITY;
        }
        if (rdot >= 0.0) {
            return Double.POSITIVE_INFINITY;
        }
        double aAbs = Math.abs(o.semiMajor);
        double coshH = clamp((r / aAbs + 1.0) / e, 1.0, 1.0E12);
        double H = Math.log(coshH + Math.sqrt(Math.max(0.0, coshH * coshH - 1.0)));
        double n = Math.sqrt(mu / (aAbs * aAbs * aAbs));
        double M = e * Math.sinh(H) - H;
        return M / Math.max(n, 1.0E-12);
    }

    /** 最近一次触地速度（m/s，非破坏性读取）。 */
    public double lastTouchdownMps() {
        return lastTouchdownMps;
    }

    /** 当前状态的开普勒轨道根数（不做撞击前推）。 */
    public Orbit orbit() {
        return computeOrbitFor(mu(), bodyRadius(), px, py, pz, vx, vy, vz);
    }

    /** 亚轨道撞击预测：无力（不再点火）数值前推直到 r ≤ R_EARTH，返回撞击时间、射程与落点经纬。 */
    public void predictImpact(Orbit o, double x, double y, double z, double vx, double vy, double vz) {
        final double mu = mu();
        final double R = bodyRadius();
        final boolean onEarth = centerBody == CelestialBodies.EARTH;
        double[] s = {x, y, z, vx, vy, vz};
        double t = 0.0;
        double dt = 0.5;
        double mass = Math.max(20_000.0, this.lastMassKg); // 阻力减速量级（按当前在位质量，含开伞后的真实减速）
        while (t < 7_200.0) {
            double r = Math.sqrt(s[0] * s[0] + s[1] * s[1] + s[2] * s[2]);
            double alt = r - R;
            if (alt <= 0.0) {
                o.impact = true;
                o.impactSec = t;
                double ux = s[0] / r, uy = s[1] / r, uz = s[2] / r;
                o.impactLatDeg = Math.toDegrees(Math.asin(clamp(uy, -1.0, 1.0)));
                // 地球固连经度（惯性经度 − Ω·(任务时间+飞行时间)）与相对发射点的大圆射程
                double lonFixed = onEarth ? normalize180(Math.toDegrees(Math.atan2(ux, uz) - OMEGA_EARTH * (missionTime + t))) : normalize180(Math.toDegrees(Math.atan2(ux, uz)));
                o.impactLonDeg = lonFixed;
                double cosArc = Math.cos(Math.toRadians(o.impactLatDeg)) * Math.cos(Math.toRadians(lonFixed));
                o.impactRangeM = R * Math.acos(clamp(cosArc, -1.0, 1.0));
                return;
            }
            if (t > 30.0 && alt > ATM_TOP) {
                double rv = (s[0] * s[3] + s[1] * s[4] + s[2] * s[5]) / r;
                // 只有「近地点仍在地面以上」的闭合轨道才永不撞地；亚轨道（近地点 &lt; 0）即使 bound 也必须继续前推到再入
                if (rv > 0.0 && computeOrbitFor(mu, R, s[0], s[1], s[2], s[3], s[4], s[5]).periAlt > 0.0) {
                    break; // 已经进入稳定轨道，不会撞地
                }
            }
            double predCdA = Math.max(spec.cdA, mass / 150.0);
            double[] k1 = deriv6(s, mass, 0.0, 0.0, 0.0, 0.0, predCdA);
            double[] k2 = deriv6(add6(s, k1, dt * 0.5), mass, 0.0, 0.0, 0.0, 0.0, predCdA);
            double[] k3 = deriv6(add6(s, k2, dt * 0.5), mass, 0.0, 0.0, 0.0, 0.0, predCdA);
            double[] k4 = deriv6(add6(s, k3, dt), mass, 0.0, 0.0, 0.0, 0.0, predCdA);
            for (int i = 0; i < 6; i++) {
                s[i] += dt / 6.0 * (k1[i] + 2.0 * k2[i] + 2.0 * k3[i] + k4[i]);
            }
            t += dt;
        }
        o.impact = false;
        o.impactSec = -1.0;
    }

    /** 刷新并返回轨道要素（亚轨道时每 10 次调用做一次撞击数值前推，其余复用缓存，避免每 tick 重算）。 */
    public Orbit updateOrbit() {
        Orbit o = computeOrbitFor(mu(), bodyRadius(), px, py, pz, vx, vy, vz);
        orbitCalls++;
        if (o.impact && launched) {
            if (orbitCalls % 10 == 0) {
                predictImpact(o, px, py, pz, vx, vy, vz);
                cachedImpactValid = o.impact;
                cachedImpactSec = o.impactSec;
                cachedImpactRangeM = o.impactRangeM;
                cachedImpactLatDeg = o.impactLatDeg;
                cachedImpactLonDeg = o.impactLonDeg;
            } else if (cachedImpactValid) {
                o.impact = true;
                o.impactSec = cachedImpactSec;
                o.impactRangeM = cachedImpactRangeM;
                o.impactLatDeg = cachedImpactLatDeg;
                o.impactLonDeg = cachedImpactLonDeg;
            } else {
                o.impactSec = -1.0;
                o.impactRangeM = 0.0;
            }
        } else {
            cachedImpactValid = false;
            o.impactSec = -1.0;
            o.impactRangeM = 0.0;
            if (!o.impact) {
                o.impact = false;
            }
        }
        lastOrbit = o;
        return o;
    }

    public Orbit lastOrbit() {
        return lastOrbit;
    }

    // ── 地月转移窗口（实时相位角）────────────────────────────────────────────

    /** 霍曼地月转移需要的出发相位角（目标领先角度，度）——与 {@link TrajectoryCalculator} 同一来源。 */
    public static double requiredPhaseDeg() {
        Double req = requiredPhaseDeg;
        if (req == null) {
            double t1Days = TrajectoryCalculator.orbitPeriodDays(MU_EARTH, R_EARTH + TARGET_ALT);
            TrajectoryCalculator.Hohmann h = TrajectoryCalculator.hohmann(
                    MU_EARTH, R_EARTH + TARGET_ALT, MOON_ORBIT_R, t1Days, MOON_PERIOD_DAYS);
            req = h.phaseAngleDeg();
            requiredPhaseDeg = req;
        }
        return req;
    }

    /** 当前地月相位角：月球轨道角 − 飞船赤道经度角（度，[-180,180]）。 */
    public double moonPhaseNowDeg() {
        double moonAngle = 2.0 * Math.PI * missionTime / MOON_PERIOD_S;
        double deg = Math.toDegrees(moonAngle - Math.atan2(px, pz));
        return normalize180(deg);
    }

    /** 距离下一次转移窗口的秒数；不在稳定轨道上返回 -1。 */
    public double secondsToWindow(Orbit o) {
        if (o == null || !o.bound || o.periodSec <= 0.0) {
            return -1.0;
        }
        double synodic = 2.0 * Math.PI / Math.abs(2.0 * Math.PI / MOON_PERIOD_S - 2.0 * Math.PI / o.periodSec);
        double delta = Math.toRadians(normalize180(requiredPhaseDeg() - moonPhaseNowDeg()));
        double rate = 2.0 * Math.PI / MOON_PERIOD_S - 2.0 * Math.PI / o.periodSec;
        if (Math.abs(rate) < 1.0E-12) {
            return -1.0;
        }
        double t = delta / rate;
        t = ((t % synodic) + synodic) % synodic;
        return t;
    }

    public static double normalize180(double deg) {
        double d = deg % 360.0;
        if (d > 180.0) {
            d -= 360.0;
        } else if (d < -180.0) {
            d += 360.0;
        }
        return d;
    }

    public static double norm360(double deg) {
        double d = deg % 360.0;
        if (d < 0.0) {
            d += 360.0;
        }
        return d;
    }

    // ── 状态交接接口（给后续「虚空 + 三渲二过场动画」飞行系统用）──────────────────

    /**
     * 完整飞行状态快照（纯数据，无 MC 依赖）：过场动画系统可在任意时刻
     * {@link #captureState()} 取走、用 {@link #coastKepler(double)} 或自己的轨道传播推进，
     * 再 {@link #applyState(State)} 写回实体继续飞。
     */
    public record State(double px, double py, double pz, double vx, double vy, double vz,
                        double prop0, double prop1, double prop2, double missionTime,
                        boolean launched, boolean apDone, double pitchDeg, double headingDeg,
                        double qw, double qx, double qy, double qz,
                        double wx, double wy, double wz,
                        boolean chuteDeployed, double chuteFill, double shieldDamage,
                        String centerId, boolean gearDeployed) {
        /**
         * 兼容旧 24 参构造（无中心天体/着陆腿字段）：centerId="earth"、gearDeployed=false。
         */
        public State(double px, double py, double pz, double vx, double vy, double vz,
                     double prop0, double prop1, double prop2, double missionTime,
                     boolean launched, boolean apDone, double pitchDeg, double headingDeg,
                     double qw, double qx, double qy, double qz,
                     double wx, double wy, double wz,
                     boolean chuteDeployed, double chuteFill, double shieldDamage) {
            this(px, py, pz, vx, vy, vz, prop0, prop1, prop2, missionTime, launched, apDone,
                    pitchDeg, headingDeg, qw, qx, qy, qz, wx, wy, wz,
                    chuteDeployed, chuteFill, shieldDamage, "earth", false);
        }

        /**
         * 兼容旧 23 参构造（无热盾损伤字段）：shieldDamage=0。
         */
        public State(double px, double py, double pz, double vx, double vy, double vz,
                     double prop0, double prop1, double prop2, double missionTime,
                     boolean launched, boolean apDone, double pitchDeg, double headingDeg,
                     double qw, double qx, double qy, double qz,
                     double wx, double wy, double wz,
                     boolean chuteDeployed, double chuteFill) {
            this(px, py, pz, vx, vy, vz, prop0, prop1, prop2, missionTime, launched, apDone,
                    pitchDeg, headingDeg, qw, qx, qy, qz, wx, wy, wz,
                    chuteDeployed, chuteFill, 0.0);
        }

        /**
         * 兼容旧 21 参构造（无降落伞/热盾字段）：chuteDeployed=false、chuteFill=0、shieldDamage=0。
         */
        public State(double px, double py, double pz, double vx, double vy, double vz,
                     double prop0, double prop1, double prop2, double missionTime,
                     boolean launched, boolean apDone, double pitchDeg, double headingDeg,
                     double qw, double qx, double qy, double qz,
                     double wx, double wy, double wz) {
            this(px, py, pz, vx, vy, vz, prop0, prop1, prop2, missionTime, launched, apDone,
                    pitchDeg, headingDeg, qw, qx, qy, qz, wx, wy, wz, false, 0.0, 0.0);
        }

        /** 中心天体 id（"earth"=地心系；其他=抵达段目标中心系）与着陆腿展开状态。 */
        public State withCenter(String centerId, boolean gearDeployed) {
            return new State(px, py, pz, vx, vy, vz, prop0, prop1, prop2, missionTime, launched, apDone,
                    pitchDeg, headingDeg, qw, qx, qy, qz, wx, wy, wz,
                    chuteDeployed, chuteFill, shieldDamage, centerId, gearDeployed);
        }

        /**
         * 兼容旧 14 参构造：刚体姿态四元数置 0 哨兵 → {@link #applyState} 按 pitchDeg/headingDeg 重建
         * （水平零滚转、角速率 0）。pitchDeg/headingDeg 语义 = **指令**姿态（参考姿态）。
         */
        public State(double px, double py, double pz, double vx, double vy, double vz,
                     double prop0, double prop1, double prop2, double missionTime,
                     boolean launched, boolean apDone, double pitchDeg, double headingDeg) {
            this(px, py, pz, vx, vy, vz, prop0, prop1, prop2, missionTime, launched, apDone,
                    pitchDeg, headingDeg, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, false, 0.0, 0.0);
        }

        /** 是否携带有效刚体姿态四元数（旧快照/占位构造为 false）。 */
        public boolean hasAttitude() {
            double n = qw * qw + qx * qx + qy * qy + qz * qz;
            return n > 0.25 && n < 4.0;
        }
    }

    /** 从快照构造一个独立的飞行模拟实例（供虚空三渲二动画层每帧推进用；默认登月火箭规格）。 */
    public static LunarFlight fromState(State s) {
        return fromState(s, RocketSpec.LUNAR);
    }

    /** 按指定火箭规格从快照构造独立飞行模拟实例（质子号等非登月型号用）。 */
    public static LunarFlight fromState(State s, RocketSpec spec) {
        LunarFlight f = new LunarFlight(spec);
        f.applyState(s);
        return f;
    }

    public State captureState() {
        return new State(px, py, pz, vx, vy, vz, prop[0], prop[1], prop[2],
                missionTime, launched, apDone, pitchDeg, headingDeg,
                att.qw(), att.qx(), att.qy(), att.qz(), att.wx(), att.wy(), att.wz(),
                chuteDeployed, chuteFill, shieldDamage, centerBody.id(), gearDeployed);
    }

    /** 状态快照里的实际俯仰角：带刚体姿态用四元数算，旧快照退回 pitchDeg 字段。 */
    public static double statePitchDeg(State s) {
        if (s == null) {
            return 90.0;
        }
        if (s.hasAttitude()) {
            return RocketAttitude.pitchDegOf(s.qw(), s.qx(), s.qy(), s.qz(), s.px(), s.py(), s.pz());
        }
        return s.pitchDeg();
    }

    /** 状态快照里的实际航向角：带刚体姿态用四元数算，旧快照退回 headingDeg 字段。 */
    public static double stateHeadingDeg(State s) {
        if (s == null) {
            return 90.0;
        }
        if (s.hasAttitude()) {
            return RocketAttitude.headingDegOf(s.qw(), s.qx(), s.qy(), s.qz(), s.px(), s.py(), s.pz(), s.headingDeg());
        }
        return s.headingDeg();
    }

    public void applyState(State s) {
        if (s == null) {
            return;
        }
        px = s.px();
        py = s.py();
        pz = s.pz();
        vx = s.vx();
        vy = s.vy();
        vz = s.vz();
        prop[0] = Math.max(0.0, s.prop0());
        prop[1] = Math.max(0.0, s.prop1());
        prop[2] = Math.max(0.0, s.prop2());
        missionTime = s.missionTime();
        launched = s.launched();
        apDone = s.apDone();
        pitchDeg = clamp(s.pitchDeg(), -90.0, 180.0);
        headingDeg = norm360(s.headingDeg());
        if (s.hasAttitude()) {
            att.setState(s.qw(), s.qx(), s.qy(), s.qz(), s.wx(), s.wy(), s.wz());
        } else {
            att.snap(px, py, pz, pitchDeg, headingDeg);
        }
        touchdownPending = false;
        lastTouchdownMps = 0.0;
        cachedImpactValid = false;
        this.chuteDeployed = s.chuteDeployed();
        this.chuteFill = s.chuteDeployed() ? clamp(s.chuteFill(), 0.0, 1.0) : 0.0;
        this.shieldDamage = clamp(s.shieldDamage(), 0.0, 1.0);
        this.centerBody = centerFromId(s.centerId());
        this.atmo = PlanetAtmosphere.byDimensionId(this.centerBody.id());
        this.gearDeployed = s.gearDeployed();
        if (!launched && speed() < 1.0 && this.centerBody == CelestialBodies.EARTH) {
            vx = OMEGA_EARTH * pz;
            vy = 0.0;
            vz = -OMEGA_EARTH * px;
            att.snap(px, py, pz, pitchDeg, headingDeg);
        }
    }

    /**
     * 通用二体轨道解析滑行（椭圆 / 抛物线 / 双曲线都可用；2026-12-22 加速星球转移）：
     * 用普适变量 Kepler 方程 + Stumpff 函数把状态直接推进 {@code seconds} 秒，
     * 不耗油、不做数值积分。遇到静止/已落地返回 false。
     */
    /** 当前中心系局部加速度（中心二体 + 全部其他天体潮汐；无推力/无大气）。 */
    public double[] localAccel(double x, double y, double z, double t) {
        double r2 = x * x + y * y + z * z;
        double r = Math.sqrt(Math.max(r2, 1.0));
        double g = -mu() / (r2 * r);
        double[] tide = SolarEphemeris.tidalAccel(centerBody, x, y, z, t);
        return new double[]{g * x + tide[0], g * y + tide[1], g * z + tide[2]};
    }

    private double[] deriveNBody(double[] st, double t) {
        double[] a = localAccel(st[0], st[1], st[2], t);
        return new double[]{st[3], st[4], st[5], a[0], a[1], a[2]};
    }

    private double nearestBodyDist(double x, double y, double z, double t) {
        double dmin = 1.0E18;
        for (CelestialBodies.Body b : SolarEphemeris.BODIES) {
            if (b == centerBody) {
                continue;
            }
            double[] rj = SolarEphemeris.relPos(b, centerBody, t);
            double dx = x - rj[0], dy = y - rj[1], dz = z - rj[2];
            double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (d < dmin) {
                dmin = d;
            }
        }
        return dmin;
    }

    /**
     * 无动力 N 体数值滑行（中心二体 + 全部潮汐），把当前状态在本地参考系推进 {@code seconds} 秒。
     * 用于行星际/地月转移的解析快进；与 {@link #step} 使用同一引力模型。
     */
    public boolean coastNBody(double seconds, double maxStep) {
        if (!Double.isFinite(seconds) || seconds <= 0.0) {
            return true;
        }
        if (!launched) {
            return false;
        }
        double[] s = {px, py, pz, vx, vy, vz};
        double t = 0.0;
        double tAbs = missionTime;
        int guard = 0;
        while (t < seconds - 1.0E-6 && guard++ < 2_000_000) {
            double r = Math.sqrt(s[0] * s[0] + s[1] * s[1] + s[2] * s[2]);
            double v = Math.sqrt(s[3] * s[3] + s[4] * s[4] + s[5] * s[5]);
            double dt = Math.min(maxStep, Math.max(0.05, 0.02 * Math.min(r, nearestBodyDist(s[0], s[1], s[2], tAbs)) / Math.max(1.0, v)));
            if (t + dt > seconds) {
                dt = seconds - t;
            }
            double[][] k = new double[4][];
            k[0] = deriveNBody(s, tAbs);
            k[1] = deriveNBody(add6(s, k[0], dt * 0.5), tAbs + dt * 0.5);
            k[2] = deriveNBody(add6(s, k[1], dt * 0.5), tAbs + dt * 0.5);
            k[3] = deriveNBody(add6(s, k[2], dt), tAbs + dt);
            for (int i = 0; i < 6; i++) {
                s[i] += dt / 6.0 * (k[0][i] + 2.0 * k[1][i] + 2.0 * k[2][i] + k[3][i]);
            }
            t += dt;
            tAbs += dt;
            double rn = Math.sqrt(s[0] * s[0] + s[1] * s[1] + s[2] * s[2]);
            if (rn <= bodyRadius() * 0.5) {
                return false;
            }
        }
        px = s[0]; py = s[1]; pz = s[2];
        vx = s[3]; vy = s[4]; vz = s[5];
        missionTime += t;
        cachedImpactValid = false;
        if (nodeActive && nodeTime < missionTime + 1.0E-6) {
            clearNode();
        }
        return true;
    }

    /**
     * 在本地参考系中做 N 体滑行，直到进入目标天体 SOI（或达到 maxSeconds）。返回实际推进秒数。
     * 用于自动驾驶行星际巡航的解析快进：不再按固定转移时间瞬移进目标 SOI。
     */
    public double coastNBodyUntilSoi(CelestialBodies.Body target, double maxSeconds, double maxStep) {
        if (!launched || target == null || target == centerBody) {
            return 0.0;
        }
        double soi = SolarEphemeris.soiRadius(target);
        double[] rj0 = SolarEphemeris.relPos(target, centerBody, missionTime);
        double d0 = Math.sqrt((px - rj0[0]) * (px - rj0[0]) + (py - rj0[1]) * (py - rj0[1]) + (pz - rj0[2]) * (pz - rj0[2]));
        if (d0 <= soi) {
            return 0.0;
        }
        double[] s = {px, py, pz, vx, vy, vz};
        double t = 0.0;
        double tAbs = missionTime;
        int guard = 0;
        while (t < maxSeconds - 1.0E-6 && guard++ < 2_000_000) {
            double[] rj = SolarEphemeris.relPos(target, centerBody, tAbs);
            double[] vj = SolarEphemeris.relVel(target, centerBody, tAbs);
            double dx = s[0] - rj[0], dy = s[1] - rj[1], dz = s[2] - rj[2];
            double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (d <= soi * 0.995) {
                break;
            }
            double r = Math.sqrt(s[0] * s[0] + s[1] * s[1] + s[2] * s[2]);
            double relv = Math.sqrt((s[3] - vj[0]) * (s[3] - vj[0]) + (s[4] - vj[1]) * (s[4] - vj[1]) + (s[5] - vj[2]) * (s[5] - vj[2]));
            double dt = maxStep;
            // 接近目标 SOI 时按距离/相对速度限制步长，避免一步跨过整个 SOI
            dt = Math.min(dt, Math.max(0.2, 0.02 * Math.max(0.0, d - soi * 0.995) / Math.max(1.0, relv) + 0.2));
            dt = Math.min(dt, Math.max(0.05, 0.02 * r / Math.max(1.0, Math.sqrt(s[3]*s[3]+s[4]*s[4]+s[5]*s[5]))));
            if (t + dt > maxSeconds) {
                dt = maxSeconds - t;
            }
            double[][] k = new double[4][];
            k[0] = deriveNBody(s, tAbs);
            k[1] = deriveNBody(add6(s, k[0], dt * 0.5), tAbs + dt * 0.5);
            k[2] = deriveNBody(add6(s, k[1], dt * 0.5), tAbs + dt * 0.5);
            k[3] = deriveNBody(add6(s, k[2], dt), tAbs + dt);
            for (int i = 0; i < 6; i++) {
                s[i] += dt / 6.0 * (k[0][i] + 2.0 * k[1][i] + 2.0 * k[2][i] + k[3][i]);
            }
            t += dt;
            tAbs += dt;
            double rn = Math.sqrt(s[0] * s[0] + s[1] * s[1] + s[2] * s[2]);
            if (rn <= bodyRadius() * 0.5) {
                break;
            }
        }
        px = s[0]; py = s[1]; pz = s[2];
        vx = s[3]; vy = s[4]; vz = s[5];
        missionTime += t;
        cachedImpactValid = false;
        if (nodeActive && nodeTime < missionTime + 1.0E-6) {
            clearNode();
        }
        return t;
    }

    public boolean coastUniversal(double seconds) {
        if (!Double.isFinite(seconds) || Math.abs(seconds) < 1.0E-9) {
            return true;
        }
        if (!launched) {
            return false;
        }
        final double x0 = px, y0 = py, z0 = pz;
        final double vx0 = vx, vy0 = vy, vz0 = vz;
        final double r0 = Math.sqrt(x0 * x0 + y0 * y0 + z0 * z0);
        if (r0 < 1.0) {
            return false;
        }
        final double v2 = vx0 * vx0 + vy0 * vy0 + vz0 * vz0;
        final double rv = x0 * vx0 + y0 * vy0 + z0 * vz0;
        final double curMu = mu();
        final double alpha = 2.0 / r0 - v2 / curMu; // 1/a（>0 椭圆，=0 抛物，<0 双曲线）
        final double sqrtMu = Math.sqrt(curMu);
        if (alpha <= 1.0E-11) {
            // 2026-12-24 修复：抛物线/双曲线时通用变量牛顿法初值在「高速径向接近」条件下会收敛到错误根，
            // 一步就把状态甩到 10^12 m 量级（火星/金星抵达被弹出太阳系的真正根因）。
            // 非椭圆轨道改用与实机完全同源的 N 体 RK4 数值滑行（步长上限 60 s，精度与实时步进一致）。
            double step = Math.max(0.5, Math.min(60.0, Math.abs(seconds) / 8.0));
            return coastNBody(seconds, step);
        }
        double chi;
        if (Math.abs(alpha) < 1.0E-12) {
            chi = sqrtMu * seconds / r0;
        } else if (alpha > 0.0) {
            // 椭圆：用平均运动给初值，并把大跨度时间折算到一个周期内不溢出（牛顿仍对任意 chi 收敛）
            chi = sqrtMu * alpha * seconds;
        } else {
            double a = 1.0 / alpha; // 负
            double sgn = Math.signum(seconds);
            double num = -2.0 * curMu * alpha * seconds;
            double den = rv + sgn * Math.sqrt(-curMu * a) * (1.0 - r0 * alpha);
            double arg = den != 0.0 ? num / den : 1.0;
            chi = sgn * Math.sqrt(-a) * Math.log(Math.max(1.0001, Math.abs(arg)));
        }
        for (int it = 0; it < 60; it++) {
            double z = alpha * chi * chi;
            double C = stumpffC(z), S = stumpffS(z);
            double chi2 = chi * chi, chi3 = chi2 * chi;
            double F = rv / sqrtMu * chi2 * C + (1.0 - alpha * r0) * chi3 * S + r0 * chi - sqrtMu * seconds;
            double dF = rv / sqrtMu * chi * (1.0 - alpha * chi2 * S)
                    + (1.0 - alpha * r0) * chi2 * C + r0;
            if (Math.abs(dF) < 1.0E-16) {
                break;
            }
            double d = F / dF;
            chi -= d;
            if (Math.abs(d) <= 1.0E-9 * (1.0 + Math.abs(chi))) {
                break;
            }
            if (!Double.isFinite(chi)) {
                return false;
            }
        }
        double z = alpha * chi * chi;
        double C = stumpffC(z), S = stumpffS(z);
        double chi2 = chi * chi, chi3 = chi2 * chi;
        double f = 1.0 - chi2 / r0 * C;
        double g = seconds - chi3 / sqrtMu * S;
        double nx = f * x0 + g * vx0;
        double ny = f * y0 + g * vy0;
        double nz = f * z0 + g * vz0;
        double nr = Math.sqrt(nx * nx + ny * ny + nz * nz);
        if (!(nr > 1.0) || !Double.isFinite(nr)) {
            return false;
        }
        double fdot = sqrtMu / (nr * r0) * (alpha * chi3 * S - chi);
        double gdot = 1.0 - chi2 / nr * C;
        double nvx = fdot * x0 + gdot * vx0;
        double nvy = fdot * y0 + gdot * vy0;
        double nvz = fdot * z0 + gdot * vz0;
        if (!Double.isFinite(nvx) || !Double.isFinite(nvy) || !Double.isFinite(nvz)) {
            return false;
        }
        px = nx; py = ny; pz = nz;
        vx = nvx; vy = nvy; vz = nvz;
        missionTime += seconds;
        cachedImpactValid = false;
        if (nodeActive && nodeTime < missionTime + 1.0E-6) {
            clearNode();
        }
        return true;
    }

    private static double stumpffC(double z) {
        if (z > 1.0E-8) {
            double s = Math.sqrt(z);
            return (1.0 - Math.cos(s)) / z;
        }
        if (z < -1.0E-8) {
            double s = Math.sqrt(-z);
            return (Math.cosh(s) - 1.0) / (-z);
        }
        return 0.5 - z / 24.0 + z * z / 720.0 - z * z * z / 40320.0;
    }

    private static double stumpffS(double z) {
        if (z > 1.0E-8) {
            double s = Math.sqrt(z);
            return (s - Math.sin(s)) / (s * s * s);
        }
        if (z < -1.0E-8) {
            double s = Math.sqrt(-z);
            return (Math.sinh(s) - s) / (s * s * s);
        }
        return 1.0 / 6.0 - z / 120.0 + z * z / 5040.0 - z * z * z / 362880.0;
    }

    /**
     * 通用二体轨道解析滑行（椭圆 / 抛物线 / 双曲线都可用；2026-12-22 加速星球转移）：
     * 用普适变量 Kepler 方程 + Stumpff 函数把状态直接推进 {@code seconds} 秒，
     * 不耗油、不做数值积分。遇到静止/已落地返回 false。
     */
    /**
     * 解析二体轨道滑行（Kepler 传播）：把当前闭合轨道状态向前推进 {@code seconds} 秒（可负 = 回溯），
     * 不耗油、不做数值积分。给「玩家进入虚空播三渲二动画期间，真实任务时间照样流逝」的交接用。
     *
     * @return 成功推进返回 true；当前不是近地点在 0 以上的闭合轨道（亚轨道/双曲线/已落地）返回 false，
     *         调用方应改用数值积分（{@link #step}）
     */
    public boolean coastKepler(double seconds) {
        Orbit o = computeOrbitFor(mu(), bodyRadius(), px, py, pz, vx, vy, vz);
        if (!o.bound || o.periAlt < 0.0 || o.ecc >= 0.9999) {
            return false;
        }
        double a = o.semiMajor;
        double e = o.ecc;
        double r0 = r();
        double n = Math.sqrt(mu() / (a * a * a));
        // 角动量向量 h 与单位向量 h_hat（e_vec 必须用完整 h，不能用单位化的）
        double Hx = py * vz - pz * vy;
        double Hy = pz * vx - px * vz;
        double Hz = px * vy - py * vx;
        double hl = Math.sqrt(Hx * Hx + Hy * Hy + Hz * Hz);
        if (hl <= 0.0) {
            return false;
        }
        double hx = Hx / hl;
        double hy = Hy / hl;
        double hz = Hz / hl;

        double nx, ny, nz, qx, qy, qz; // 轨道面内基：p_hat（近地点向）、q_hat = h_hat × p_hat
        double E2;
        if (e < 1.0E-7) {
            // 近圆轨道：近地点方向未定义，以当前径向为 p_hat
            nx = px / r0;
            ny = py / r0;
            nz = pz / r0;
            qx = hy * nz - hz * ny;
            qy = hz * nx - hx * nz;
            qz = hx * ny - hy * nx;
            E2 = n * seconds;
        } else {
            // e_vec = (v × h)/μ − r̂（h 为完整角动量向量）
            double cx = vy * Hz - vz * Hy;
            double cy = vz * Hx - vx * Hz;
            double cz = vx * Hy - vy * Hx;
            double ex = cx / mu() - px / r0;
            double ey = cy / mu() - py / r0;
            double ez = cz / mu() - pz / r0;
            double emag = Math.sqrt(ex * ex + ey * ey + ez * ez);
            if (emag <= 0.0) {
                return false;
            }
            nx = ex / emag;
            ny = ey / emag;
            nz = ez / emag;
            qx = hy * nz - hz * ny;
            qy = hz * nx - hx * nz;
            qz = hx * ny - hy * nx;
            // 当前偏近点角 E：r = a(1 − e cos E)
            double cosE = clamp((1.0 - r0 / a) / e, -1.0, 1.0);
            double E = Math.acos(cosE);
            double rdot = (px * vx + py * vy + pz * vz) / r0;
            if (rdot < 0.0) {
                E = 2.0 * Math.PI - E;
            }
            double M = E - e * Math.sin(E);
            double M2 = M + n * seconds;
            // 归一到 [0, 2π)
            M2 = M2 % (2.0 * Math.PI);
            if (M2 < 0.0) {
                M2 += 2.0 * Math.PI;
            }
            // Newton 解开普勒方程 E − e sinE = M
            E2 = M2;
            for (int i = 0; i < 12; i++) {
                double f = E2 - e * Math.sin(E2) - M2;
                double fp = 1.0 - e * Math.cos(E2);
                double d = f / fp;
                E2 -= d;
                if (Math.abs(d) < 1.0E-12) {
                    break;
                }
            }
        }
        double cosE2 = Math.cos(E2);
        double sinE2 = Math.sin(E2);
        double sr = Math.sqrt(Math.max(0.0, 1.0 - e * e));
        double r2 = a * (1.0 - e * cosE2);
        if (r2 <= 0.0) {
            return false;
        }
        px = a * (cosE2 - e) * nx + a * sr * sinE2 * qx;
        py = a * (cosE2 - e) * ny + a * sr * sinE2 * qy;
        pz = a * (cosE2 - e) * nz + a * sr * sinE2 * qz;
        double vf = Math.sqrt(mu() * a) / r2;
        vx = vf * (-sinE2 * nx + sr * cosE2 * qx);
        vy = vf * (-sinE2 * ny + sr * cosE2 * qy);
        vz = vf * (-sinE2 * nz + sr * cosE2 * qz);
        missionTime += seconds;
        cachedImpactValid = false;
        if (nodeActive && nodeTime < missionTime + 1.0E-6) {
            // 解析传播跨过了节点（没经过 step 点火）：节点失效
            clearNode();
        }
        return true;
    }

    // ── 机动节点 API（纯数据，服务端执行、客户端星图预览共用）────────────────────

    /**
     * 轨道局部系单位基（3×3 行向量）：[0..2]=prograde（速度方向），[3..5]=normal（轨道法向 h_hat），
     * [6..8]=radial（天顶 r̂）。与星图手柄方向一致。
     */
    public static double[] nodeFrame(double x, double y, double z, double vx, double vy, double vz) {
        double r = Math.max(1.0E-9, Math.sqrt(x * x + y * y + z * z));
        double v = Math.max(1.0E-9, Math.sqrt(vx * vx + vy * vy + vz * vz));
        double rx = x / r, ry = y / r, rz = z / r;
        double px = vx / v, py = vy / v, pz = vz / v;
        double hx = y * vz - z * vy;
        double hy = z * vx - x * vz;
        double hz = x * vy - y * vx;
        double hl = Math.sqrt(hx * hx + hy * hy + hz * hz);
        if (hl > 1.0E-9) {
            hx /= hl;
            hy /= hl;
            hz /= hl;
        } else {
            hx = 0.0;
            hy = 1.0;
            hz = 0.0;
        }
        return new double[]{px, py, pz, hx, hy, hz, rx, ry, rz};
    }

    /** 设置机动节点：绝对任务时刻 + 轨道局部系 Δv 分量（m/s）。 */
    public void setNode(double timeAbs, double dvP, double dvN, double dvR) {
        this.nodeActive = true;
        this.nodeBurning = false;
        this.nodeTime = timeAbs;
        this.nodeDvP = clamp(dvP, -20_000.0, 20_000.0);
        this.nodeDvN = clamp(dvN, -20_000.0, 20_000.0);
        this.nodeDvR = clamp(dvR, -20_000.0, 20_000.0);
        this.nodeRemP = this.nodeDvP;
        this.nodeRemN = this.nodeDvN;
        this.nodeRemR = this.nodeDvR;
    }

    /** 从存档恢复节点（含剩余量）。 */
    public void restoreNode(boolean active, double timeAbs, double dvP, double dvN, double dvR,
                            double remP, double remN, double remR) {
        this.nodeActive = active;
        this.nodeBurning = false;
        this.nodeTime = timeAbs;
        this.nodeDvP = dvP;
        this.nodeDvN = dvN;
        this.nodeDvR = dvR;
        this.nodeRemP = remP;
        this.nodeRemN = remN;
        this.nodeRemR = remR;
    }

    /** 清除机动节点。 */
    public void clearNode() {
        this.nodeActive = false;
        this.nodeBurning = false;
        this.nodeTime = -1.0;
        this.nodeDvP = 0.0;
        this.nodeDvN = 0.0;
        this.nodeDvR = 0.0;
        this.nodeRemP = 0.0;
        this.nodeRemN = 0.0;
        this.nodeRemR = 0.0;
    }

    public boolean nodeActive() {
        return nodeActive;
    }

    public double nodeTime() {
        return nodeTime;
    }

    public double nodeDvP() {
        return nodeDvP;
    }

    public double nodeDvN() {
        return nodeDvN;
    }

    public double nodeDvR() {
        return nodeDvR;
    }

    public double nodeRemP() {
        return nodeRemP;
    }

    public double nodeRemN() {
        return nodeRemN;
    }

    public double nodeRemR() {
        return nodeRemR;
    }

    /** 节点剩余 Δv 总大小（m/s）；未激活返回 0。 */
    public double nodeRemaining() {
        if (!nodeActive) {
            return 0.0;
        }
        return Math.sqrt(nodeRemP * nodeRemP + nodeRemN * nodeRemN + nodeRemR * nodeRemR);
    }

    /**
     * 机动节点点火提前量（s，2026-12-25）：半个点火时长 + 转向对准余量。
     * 加速/自动快进必须停在 nodeTime - lead 之前，把最后这点时间交给实时闭环：
     * 先 RCS 对准节点方向，再提前点火（见 step() 的节点段）。
     */
    public double nodeLeadSec(int stageMask) {
        if (!nodeActive) {
            return 0.0;
        }
        double rem = nodeRemaining();
        if (rem <= 0.02) {
            return 0.0;
        }
        int st = (activeStage >= 0 && activeStage < spec.stages.length) ? activeStage : 0;
        double aT = spec.stages[st].thrustVacN() / Math.max(1.0, totalMassKg(stageMask));
        double burn = rem / Math.max(1.0E-6, aT);
        return burn * 0.5 + 6.5;
    }

    /**
     * 预测「沿当前轨迹滑行到节点时刻 → 在节点处施加节点 Δv」之后的状态（星图黄色预报轨迹用）。
     * 闭合轨道走解析 Kepler；亚轨道/双曲线走无力数值传播。
     *
     * @return 施加 Δv 之后的完整状态快照；到不了节点（会先撞地/时间已过）返回 null
     */
    public static State applyNodeAtArrival(State s, double nodeTimeAbs, double dvP, double dvN, double dvR) {
        State pre = arriveAtNode(s, nodeTimeAbs);
        if (pre == null) {
            return null;
        }
        double[] fr = nodeFrame(pre.px(), pre.py(), pre.pz(), pre.vx(), pre.vy(), pre.vz());
        double nvx = pre.vx() + dvP * fr[0] + dvN * fr[3] + dvR * fr[6];
        double nvy = pre.vy() + dvP * fr[1] + dvN * fr[4] + dvR * fr[7];
        double nvz = pre.vz() + dvP * fr[2] + dvN * fr[5] + dvR * fr[8];
        return new State(pre.px(), pre.py(), pre.pz(), nvx, nvy, nvz, s.prop0(), s.prop1(), s.prop2(),
                nodeTimeAbs, s.launched(), s.apDone(), s.pitchDeg(), s.headingDeg(),
                s.qw(), s.qx(), s.qy(), s.qz(), s.wx(), s.wy(), s.wz(),
                s.chuteDeployed(), s.chuteFill(), s.shieldDamage(), s.centerId(), s.gearDeployed());
    }

    /**
     * 沿当前轨迹滑行到节点时刻的「到达状态」（未施加 Δv；节点手柄方向用此状态的轨道局部系）。
     *
     * @return 到不了节点（会先撞地/时间已过）返回 null
     */
    public static State arriveAtNode(State s, double nodeTimeAbs) {
        if (s == null) {
            return null;
        }
        double wait = nodeTimeAbs - s.missionTime();
        double x = s.px(), y = s.py(), z = s.pz(), vx = s.vx(), vy = s.vy(), vz = s.vz();
        if (wait < -0.5) {
            return null;
        }
        if (wait > 0.5) {
            LunarFlight probe = fromState(s);
            boolean ok = probe.coastKepler(wait);
            if (ok) {
                x = probe.px();
                y = probe.py();
                z = probe.pz();
                vx = probe.vx();
                vy = probe.vy();
                vz = probe.vz();
            } else {
                // 亚轨道/双曲线：无力数值传播（只受地球引力，不点火）
                double[] st = {x, y, z, vx, vy, vz};
                int steps = (int) Math.ceil(wait / 0.2);
                if (steps > 60_000) {
                    return null;
                }
                double dt = wait / Math.max(1, steps);
                for (int i = 0; i < steps; i++) {
                    double[] k1 = grav6(st);
                    double[] k2 = grav6(add6(st, k1, dt * 0.5));
                    double[] k3 = grav6(add6(st, k2, dt * 0.5));
                    double[] k4 = grav6(add6(st, k3, dt));
                    for (int j = 0; j < 6; j++) {
                        st[j] += dt / 6.0 * (k1[j] + 2.0 * k2[j] + 2.0 * k3[j] + k4[j]);
                    }
                    if (Math.sqrt(st[0] * st[0] + st[1] * st[1] + st[2] * st[2]) < R_EARTH) {
                        return null;
                    }
                }
                x = st[0];
                y = st[1];
                z = st[2];
                vx = st[3];
                vy = st[4];
                vz = st[5];
            }
        }
        return new State(x, y, z, vx, vy, vz, s.prop0(), s.prop1(), s.prop2(),
                nodeTimeAbs, s.launched(), s.apDone(), s.pitchDeg(), s.headingDeg(),
                s.qw(), s.qx(), s.qy(), s.qz(), s.wx(), s.wy(), s.wz(),
                s.chuteDeployed(), s.chuteFill(), s.shieldDamage(), s.centerId(), s.gearDeployed());
    }

    /** 无力二体导数（仅地球引力，供星图/节点预报用）。 */
    static double[] grav6(double[] y) {
        double x = y[0], yy = y[1], z = y[2];
        double r2 = x * x + yy * yy + z * z;
        double r = Math.sqrt(r2);
        double g = -MU_EARTH / Math.max(r2 * r, 1.0);
        return new double[]{y[3], y[4], y[5], g * x, g * yy, g * z};
    }

    // ── 供实体读取/恢复状态 ──────────────────────────────────────────────────

    public double px() {
        return px;
    }

    public double py() {
        return py;
    }

    public double pz() {
        return pz;
    }

    public double vx() {
        return vx;
    }

    public double vy() {
        return vy;
    }

    public double vz() {
        return vz;
    }

    /** 地心距（m）。 */
    public double r() {
        return Math.sqrt(px * px + py * py + pz * pz);
    }

    /** 径向速度（m/s，正=上升）。 */
    public double vr() {
        double rr = Math.max(1.0, r());
        return (px * vx + py * vy + pz * vz) / rr;
    }

    /** 切向（水平）速度大小（m/s）。 */
    public double vt() {
        double v2 = vx * vx + vy * vy + vz * vz;
        double rr = vr();
        return Math.sqrt(Math.max(0.0, v2 - rr * rr));
    }

    /** 赤道经度角（弧度，从发射点向东）。 */
    public double theta() {
        return Math.atan2(px, pz);
    }

    /** 对地航迹水平速度（m/s）。 */
    public double horizontalSpeed() {
        return Math.sqrt(vx * vx + vy * vy);
    }

    /** 星下点纬度（度，发射点在赤道 lat=0；北正南负）。 */
    public double latDeg() {
        double rr = Math.max(1.0, r());
        return Math.toDegrees(Math.asin(clamp(py / rr, -1.0, 1.0)));
    }

    /** 相对自转地球的速度向量（惯性速度 − ω×r，m/s；ω 沿 +Y 地轴）。 */
    public double[] relativeVelocity() {
        if (centerBody != CelestialBodies.EARTH) {
            return new double[]{vx, vy, vz};
        }
        return new double[]{vx - OMEGA_EARTH * pz, vy, vz + OMEGA_EARTH * px};
    }

    /**
     * 再入大气等离子体强度 0..1（热障 / 等离子鞘动画驱动，纯状态函数，客户端与离线自检共用）。
     *
     * <p>取相对自转大气的速度 v 与指数大气密度 ρ = RHO0·exp(-alt/H_SCALE)：加热通量量级
     * ρ·v³（70 km×7.8 km/s ≈ 1.2e8，60 km ≈ 4.9e8，40 km ≈ 1e9），门限 0.9e8→2.8e8 平滑；
     * 同时要求相对大气速度 v ≥ 1600 m/s（1600→3200 渐入）：上升段穿大气层时一般 ≤ 2 km/s，
     * 不会在正常发射时误亮热障，只有再入/高速下降时才显现。</p>
     */
    public static double reentryPlasma(State s) {
        if (s == null) {
            return 0.0;
        }
        CelestialBodies.Body body = centerFromId(s.centerId());
        double r = Math.sqrt(s.px() * s.px() + s.py() * s.py() + s.pz() * s.pz());
        if (r <= 1.0) {
            return 0.0;
        }
        double alt = r - body.radius();
        if (alt < 0.0 || alt > 160_000.0) {
            return 0.0;
        }
        boolean onEarth = body == CelestialBodies.EARTH;
        double rvx = onEarth ? s.vx() - OMEGA_EARTH * s.pz() : s.vx();
        double rvy = s.vy();
        double rvz = onEarth ? s.vz() + OMEGA_EARTH * s.px() : s.vz();
        double v = Math.sqrt(rvx * rvx + rvy * rvy + rvz * rvz);
        if (v < 800.0) {
            return 0.0;
        }
        PlanetAtmosphere pa = PlanetAtmosphere.byDimensionId(body.id());
        double rho = pa.density(alt);
        // 2026-12-24 修复：原用绝对密度 ρ·v³ + 地球标定门限，火星 ρ0=0.020 只有地球 1.6%（40km 仅 2e7）→ 火星全程不亮热障；
        // 改为相对该天体海平面密度的归一化加热通量 (ρ/ρ0)·v³：火星 60km↑全亮、70km 渐亮，金星 90km 已全亮（更厚更久）。
        double rho0 = Math.max(1.0E-6, pa.rho0());
        double flux = (rho / rho0) * v * v * v;
        double k = smoothstep(0.9E8, 2.8E8, flux) * smoothstep(1400.0, 2800.0, v);
        return clamp(k, 0.0, 1.0);
    }

    private static double smoothstep(double a, double b, double x) {
        double t = clamp((x - a) / (b - a), 0.0, 1.0);
        return t * t * (3.0 - 2.0 * t);
    }

    /** 相对自转地面的速度大小（m/s）：HUD 速度读数/触地速度用此值（惯性系速度减去地球自转）。 */
    public double surfaceSpeedMps() {
        double[] rel = relativeVelocity();
        return Math.sqrt(rel[0] * rel[0] + rel[1] * rel[1] + rel[2] * rel[2]);
    }

    /** 星下点经度（度，相对发射点，东正西负；地球固连系：惯性经度 − Ω·t）。 */
    public double lonDeg() {
        // 地面经度 = 中心坐标系惯性经度 − 天体物理自转 Ω·t（地球 −Ω_E、月球潮汐锁定 −n_moon、金星逆行…），
        // 与 PlanetBiomes.fixedDir 渲染采样同一 Ω：星图/虚空贴图里的火箭下方 = 实机落点所用的
        // PlanetDefs.landingXZ(lon,lat) 真实世界位置，地形/群系一一对应；多人联机各玩家按各自任务时间计算。
        double lon = Math.toDegrees(Math.atan2(px, pz));
        double spin = PlanetBiomes.spinRadS(centerBody);
        if (spin != 0.0) {
            lon -= Math.toDegrees(spin * missionTime);
        }
        return normalize180(lon);
    }

    /** 地球固连系（相对自转地面）向东速度（m/s，发射点局部系：X=东、Y=北、Z=天顶）。 */
    public double groundEastSpeedMps() {
        double[] rel = relativeVelocity();
        double ang = OMEGA_EARTH * missionTime;
        double c = Math.cos(ang), s = Math.sin(ang);
        return rel[0] * c - rel[2] * s;
    }

    /** 地球固连系向北速度（m/s）。 */
    public double groundNorthSpeedMps() {
        return relativeVelocity()[1];
    }

    /** 地球固连系位置偏移（m）：X=东（相对发射点，已扣地球自转）。 */
    public double groundEastM() {
        double ang = OMEGA_EARTH * missionTime;
        double c = Math.cos(ang), s = Math.sin(ang);
        return px * c - pz * s;
    }

    /** 地球固连系位置偏移（m）：Y=北（相对发射点，地轴方向分量）。 */
    public double groundNorthM() {
        return py;
    }

    /** 星下点对地速度（m/s）：相对自转地球的切向速度 × R/r。 */
    public double groundSpeedMps() {
        double rr = Math.max(1.0, r());
        double[] rel = relativeVelocity();
        double rv = (px * rel[0] + py * rel[1] + pz * rel[2]) / rr;
        double v2 = rel[0] * rel[0] + rel[1] * rel[1] + rel[2] * rel[2];
        double tRel = Math.sqrt(Math.max(0.0, v2 - rv * rv));
        return tRel * bodyRadius() / rr;
    }

    public double altitude() {
        return r() - bodyRadius();
    }

    public double speed() {
        return Math.sqrt(vx * vx + vy * vy + vz * vz);
    }

    public double verticalSpeed() {
        return vr();
    }

    public double prop(int stageIndex) {
        return stageIndex >= 0 && stageIndex < 3 ? prop[stageIndex] : 0.0;
    }

    public void setProp(int stageIndex, double kg) {
        if (stageIndex >= 0 && stageIndex < 3) {
            prop[stageIndex] = Math.max(0.0, kg);
        }
    }

    /** 从 NBT 恢复完整状态（实体 readAdditionalSaveData 用）。 */
    public void restoreState(double px, double py, double pz, double vx, double vy, double vz,
                             double[] propKg, double missionTime, boolean launched,
                             double pitchDeg, double headingDeg, boolean apDone) {
        this.px = px;
        this.py = py;
        this.pz = pz;
        this.vx = vx;
        this.vy = vy;
        this.vz = vz;
        if (propKg != null) {
            for (int i = 0; i < Math.min(3, propKg.length); i++) {
                prop[i] = Math.max(0.0, propKg[i]);
            }
        }
        this.missionTime = missionTime;
        this.launched = launched;
        this.pitchDeg = clamp(pitchDeg, 0.0, 90.0);
        this.headingDeg = norm360(headingDeg);
        this.apDone = apDone;
        this.touchdownPending = false;
        this.lastTouchdownMps = 0.0;
        if (!launched && speed() < 1.0) {
            // 旧存档/手动还原：贴地静止时补上地球自转速度
            this.vx = OMEGA_EARTH * pz;
            this.vy = 0.0;
            this.vz = -OMEGA_EARTH * px;
        }
        att.snap(px, py, pz, pitchDeg, headingDeg); // 旧存档无刚体姿态：按参考姿态（零速率）重建
    }

    /** 从 NBT 恢复刚体姿态（旧存档无此参数时不调用，保持 {@link #restoreState} 的参考姿态）。 */
    public void restoreAttitude(double qw, double qx, double qy, double qz, double wx, double wy, double wz) {
        att.setState(qw, qx, qy, qz, wx, wy, wz);
    }

    /** 触地事件：返回触地瞬间速度（m/s）并清除标记；没有触地返回 0。 */
    public double consumeTouchdown() {
        if (!touchdownPending) {
            return 0.0;
        }
        touchdownPending = false;
        double v = lastTouchdownMps;
        lastTouchdownMps = 0.0;
        return v;
    }

    /** 当前总推进剂占「满装比例燃料」的比例（用于反推实体 fuel 单位）。 */
    public double fuelFraction(int stageMask) {
        double total = 0.0;
        double rem = 0.0;
        for (int i = 0; i < 3; i++) {
            total += spec.stages[i].propKg();
            if ((stageMask & BITS[i]) != 0) {
                rem += prop[i];
            }
        }
        return total <= 0.0 ? 0.0 : clamp(rem / total, 0.0, 1.0);
    }

    /** 清掉已不在箭上的级的推进剂（分级分离后调用，防残油计入 Δv/质量）。 */
    public void dropAbsentStages(int stageMask) {
        for (int i = 0; i < 3; i++) {
            if ((stageMask & BITS[i]) == 0) {
                prop[i] = 0.0;
            }
        }
    }

    public int activeStage() {
        return activeStage;
    }

    public boolean isEngineBurning() {
        return engineBurning;
    }

    /** 当前工作级推进剂是否已耗尽（耗尽后自动熄火，需抛离该级才能点燃上一级）。 */
    public boolean activeBurntOut() {
        return activeStage >= 0 && launched && prop[activeStage] <= 1.0E-6;
    }

    /** 当前工作级剩余推进剂质量（kg）；无工作级返回 0。 */
    public double activePropKg() {
        return activeStage >= 0 ? prop[activeStage] : 0.0;
    }

    public double effectiveThrottle() {
        return effectiveThrottle;
    }

    public double lastQPa() {
        return lastQPa;
    }

    public double lastAccelMps2() {
        return lastAccelMps2;
    }

    public double lastThrustN() {
        return lastThrustN;
    }

    public double lastMassKg() {
        return lastMassKg;
    }

    /** 实际（刚体姿态）俯仰角（度，箭尖相对当地水平面；HUD/渲染/星图显示用）。 */
    public double pitchDeg() {
        return att.pitchDeg(px, py, pz);
    }

    /** 指令俯仰角（自动驾驶/玩家输入给的参考姿态；实际姿态由刚体动力学跟踪）。 */
    public double commandedPitchDeg() {
        return pitchDeg;
    }

    public void setPitchDeg(double deg) {
        this.pitchDeg = clamp(deg, 0.0, 90.0);
        att.snap(px, py, pz, pitchDeg, headingDeg);
    }

    /** 实际（刚体姿态）航向角（度，KSP 口径 0=北 90=东；箭体近竖直时退回指令航向）。 */
    public double headingDeg() {
        return att.headingDeg(px, py, pz, headingDeg);
    }

    /** 指令航向角。 */
    public double commandedHeadingDeg() {
        return headingDeg;
    }

    public void setHeadingDeg(double deg) {
        this.headingDeg = norm360(deg);
        att.snap(px, py, pz, pitchDeg, headingDeg);
    }

    /** 实际（刚体姿态）滚转角（度，(−180,180]；绕箭体纵轴右手为正）。 */
    public double rollDeg() {
        return att.rollDeg(px, py, pz, headingDeg);
    }

    /** 当前横向角速率大小（度/秒，俯仰/偏航合成）。 */
    public double pitchRateDegS() {
        return Math.toDegrees(Math.sqrt(att.wx() * att.wx() + att.wy() * att.wy()));
    }

    /** 当前滚转角速率（度/秒）。 */
    public double rollRateDegS() {
        return Math.toDegrees(att.wz());
    }

    /** 刚体姿态对象（存档/快照/离线测试读写用）。 */
    public RocketAttitude attitude() {
        return att;
    }

    public void nudgePitch(double delta) {
        pitchDeg = clamp(pitchDeg + delta, 0.0, 90.0);
    }

    public void nudgeHeading(double delta) {
        headingDeg = norm360(headingDeg + delta);
    }

    public double missionTime() {
        return missionTime;
    }

    public boolean launched() {
        return launched;
    }

    public void setMissionTime(double t) {
        this.missionTime = t;
    }

    public void setLaunched(boolean b) {
        this.launched = b;
    }

    /** 自动驾驶是否已完成入轨（圆化结束自动关机）。 */
    public boolean isApDone() {
        return apDone;
    }

    public boolean sasEnabled() {
        return sasEnabled;
    }

    public void setSasEnabled(boolean sas) {
        this.sasEnabled = sas;
    }

    // ── Δv 实时估算（按当前质量/推进剂）──────────────────────────────────────

    /** 剩余分级在轨 Δv（m/s，登月火箭规格）：按当前干重 + 剩余推进剂（含上面级湿重），用真空比冲。 */
    public static double stageDeltaV(int stageIndex, int stageMask, double[] prop) {
        return stageDeltaV(RocketSpec.LUNAR, stageIndex, stageMask, prop);
    }

    /** 剩余分级在轨 Δv（m/s，按给定火箭规格）。 */
    public static double stageDeltaV(RocketSpec spec, int stageIndex, int stageMask, double[] prop) {
        return stageDeltaV(spec, stageIndex, stageMask, prop, 1.0);
    }

    /** 剩余分级在轨 Δv（m/s），ispMult 为真空比冲倍率（氢氧燃料 = 1.30）。 */
    public static double stageDeltaV(RocketSpec spec, int stageIndex, int stageMask, double[] prop, double ispMult) {
        return stageDeltaVCore(spec, stageIndex, stageMask, prop, ispMult, -1.0);
    }

    /**
     * 分级 Δv 核心公式；dryOverrideKg > 0 时用其替代该级规格干重
     * （质子号抛掉三级推进级后只剩荷载段/返回舱，实际干重分别是 {@link #PAYLOAD_DRY_KG}/{@link #CAPSULE_DRY_KG}，
     * 与 {@link #dryMass(int)} 的质量口径保持一致，否则 Δv 显示/可行性判定会比实际物理低一截）。
     */
    private static double stageDeltaVCore(RocketSpec spec, int stageIndex, int stageMask, double[] prop,
                                          double ispMult, double dryOverrideKg) {
        if (spec == null) {
            spec = RocketSpec.LUNAR;
        }
        if (stageIndex < 0 || stageIndex > 2 || (stageMask & BITS[stageIndex]) == 0) {
            return 0.0;
        }
        LunarRocketSpec.Stage st = spec.stages[stageIndex];
        double upper = 0.0;
        for (int i = stageIndex + 1; i < 3; i++) {
            upper += spec.stages[i].dryKg() + prop[i];
        }
        double baseDry = dryOverrideKg > 0.0 ? dryOverrideKg : st.dryKg();
        double wet = baseDry + prop[stageIndex] + upper;
        double dry = baseDry + upper;
        if (prop[stageIndex] <= 1.0E-6 || dry <= 0.0) {
            return 0.0;
        }
        return st.ispVacS() * Math.max(0.1, ispMult) * G0 * Math.log(wet / dry);
    }

    /** 当前构型下某级有效干重：质子号 payloadOnly/capsuleOnly 时顶级换为荷载段/返回舱干重（与质量积分一致）。 */
    private double stageDryOverrideKg(int stageIndex) {
        if (spec == RocketSpec.PROTON && stageIndex == 2) {
            if (capsuleOnly) {
                return CAPSULE_DRY_KG;
            }
            if (payloadOnly) {
                return PAYLOAD_DRY_KG;
            }
        }
        return -1.0;
    }

    public double[] propSnapshot() {
        return new double[]{prop[0], prop[1], prop[2]};
    }

    public double dvStage(int stageIndex, int stageMask) {
        return stageDeltaVCore(spec, stageIndex, stageMask, prop, RocketFuel.ispMult(fuelType),
                stageDryOverrideKg(stageIndex)) * dvFuelScale;
    }

    public double dvTotal(int stageMask) {
        double s = 0.0;
        for (int i = 0; i < 3; i++) {
            s += stageDeltaVCore(spec, i, stageMask, prop, RocketFuel.ispMult(fuelType), stageDryOverrideKg(i));
        }
        return s * dvFuelScale;
    }

    /** 不考虑线性桶数折算的真实剩余 Δv（内部诊断用）。 */
    public double rawDvTotal(int stageMask) {
        double s = 0.0;
        for (int i = 0; i < 3; i++) {
            s += stageDeltaVCore(spec, i, stageMask, prop, RocketFuel.ispMult(fuelType), stageDryOverrideKg(i));
        }
        return s;
    }

    public double currentTwr(int stageMask, int throttlePercent) {
        double m = totalMass(stageMask);
        if (m <= 0.0 || activeStage < 0 || prop[activeStage] <= 1.0E-6) {
            return 0.0;
        }
        LunarRocketSpec.Stage st = spec.stages[activeStage];
        double pr = altitude() < ATM_TOP ? Math.exp(-Math.max(0.0, altitude()) / H_SCALE) : 0.0;
        double f = (st.thrustVacN() + (st.thrustSlN() - st.thrustVacN()) * pr) * clamp(throttlePercent / 100.0, 0.0, 1.0);
        double g = mu() / (Math.max(r(), 1.0) * Math.max(r(), 1.0));
        return f / (m * g);
    }

    public static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
