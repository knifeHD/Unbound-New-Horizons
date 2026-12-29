package me.moltea.newhorizon.rocket;

/**
 * 火箭刚体姿态动力学（6-DOF 中的转动自由度；纯 Java、无 Minecraft 依赖，可离线自检）。
 *
 * <p>坐标系约定（与 {@link LunarFlight} 同一地心惯性系）：X=东、Y=北、Z=天顶；体坐标系：+Z=箭体纵轴（箭尖方向）、
 * +X=滚转参考方向（零滚转时 = 俯仰/航向参考系的 X 轴）、+Y=Y×Z 构成右手系。姿态用四元数 q（体→惯性）
 * + 体坐标角速度 ω 表示。</p>
 *
 * <p>转动动力学（体坐标欧拉方程 I·ω̇ + ω×(I·ω) = τ，半隐式积分 + 四元数归一化，每步 4 子步）：</p>
 * <ul>
 *   <li><b>质量特性</b>：按分级位掩码 + 各级剩余推进剂，把每个在位级当均质圆柱段（几何见 {@link RocketSpec} 的
 *       stageLenM/stageRadM），实时算总质量 m、质心 z_cm（沿原箭体纵轴）、横向惯量 I_t、轴向惯量 I_a
 *       （平行轴定理），推进剂消耗/抛级后自动更新；</li>
 *   <li><b>发动机万向节推力矢量（TVC）</b>：底部摆动喷管偏转 (gx,gy)（限幅 {@link #GIMBAL_MAX_RAD}，摆率
 *       {@link #GIMBAL_SLEW_RAD_S}），推力作用在发动机点（z_eng）产生力矩 τ_tvc = r_eng × F·n_b，
 *       并且推力方向本身随偏转改变（返回给平动积分用）；</li>
 *   <li><b>RCS 姿控</b>：按「角加速度上限」分配（{@link #RCS_ALPHA_PY} / {@link #RCS_ALPHA_ROLL}），
 *       补足 TVC 剩余力矩并负责滚转（TVC 单轴不产生滚转力矩）；</li>
 *   <li><b>气动</b>：压心在箭底以上 {@link #CP_FRAC}×当前在位箭长（比质心低 → 风向标稳定），压心处法向力
 *       （系数 {@link #CN_NORMAL}，相对气流含转动线速度 ω×r_cp → 自带角速率阻尼）+ 阻力（沿用 {@link RocketSpec#cdA}）
 *       对质心取矩 + 滚转气动阻尼；大气密度由调用方给出（真空 ρ=0 自动无气动力矩）；</li>
 *   <li><b>重力梯度</b>：τ = 3μ/r³ · r̂ × (I·r̂)（体坐标），量级很小但很便宜，顺手加上；</li>
 *   <li><b>姿态控制律</b>：对目标四元数 q_target 做 PD（自然频率/阻尼比见 {@link #ATT_WN_PY} 等），
 *       α_des = ωn²·e − 2ζωn·ω，力矩需求 = I·α_des → 先给 TVC（受摆角/摆率限制），剩余给 RCS；</li>
 *   <li><b>发射台</b>：{@code onPad=true} 时姿态锁竖直（q=q_target、ω=0、喷管回中），不积分转动；离地才开始自由转动。</li>
 * </ul>
 *
 * <p>调参（2026-12-22）：数值为「游戏性标定」——量级取自土星五号/质子-M（惯量、推力、力臂），
 * 但 RCS/TVC 权限调得比现实宽，以便手动操控与自动驾驶在 20 TPS 下手感跟手；离线仿真（tmp_attitude/SimMain）
 * 验证登月/质子号各油量上升段仍能闭环入轨。</p>
 */
public final class RocketAttitude {

    // ── 可调参数（离线仿真标定）────────────────────────────────────────────
    /** 发动机万向节最大偏角（rad）：单轴 ±10°。 */
    public static double GIMBAL_MAX_RAD = Math.toRadians(10.0);
    /** 万向节摆角速率上限（rad/s）。 */
    public static double GIMBAL_SLEW_RAD_S = Math.toRadians(40.0);
    /** RCS 俯仰/偏航角加速度上限（rad/s²，按当前惯量等比给力矩）。 */
    public static double RCS_ALPHA_PY = 0.28;
    /** RCS 滚转角加速度上限（rad/s²）。 */
    public static double RCS_ALPHA_ROLL = 0.65;
    /** 姿态跟踪 PD：俯仰/偏航自然频率（rad/s）与阻尼比。 */
    public static double ATT_WN_PY = 1.6;
    public static double ATT_ZETA_PY = 0.9;
    /** 姿态跟踪 PD：滚转自然频率（rad/s）与阻尼比。 */
    public static double ATT_WN_ROLL = 1.2;
    public static double ATT_ZETA_ROLL = 0.9;
    /**
     * 压心法向力系数（相对参考面积 π·refRadius²）的旧全局默认值（保留作离线参考）；
     * 实际每型火箭取 {@link RocketSpec#cnNormal}（登月 1.65 / 质子 1.25）。
     * 2026-12-22 重做：之前 0.05 把气动力矩压到几乎为 0，导致大气层内乱转向也稳如跟踪；
     * 现在按真实量级计算 —— 大气内气流会与 TVC 抢控制权、乱转向会被打乱/自转，真空（ρ=0）则完全无气动。
     */
    public static double CN_NORMAL = 1.6;
    /** 压心位置默认值（距当前最低在位级底部 = CP_FRAC × 当前在位总长）；实际取 {@link RocketSpec#cpFrac}。 */
    public static double CP_FRAC = 0.16;
    /** 去掉一级（带尾翼段）后，上面级无尾翼 → 压心后移比例（占剩余箭长）。 */
    public static double UNFINNED_CP_ADD = 0.20;
    /** 只剩载人/返回舱（三级）时：钝头返回舱压心比例（相对舱段长度）。 */
    public static double CAPSULE_CP_FRAC = 0.30;
    /** 返回舱仅 RCS 姿控：俯仰/偏航角加速度上限（rad/s²）与滚转上限；明显慢于火箭 TVC/RCS。 */
    public static double CAPSULE_RCS_ALPHA_PY = 0.24; // 2026-12-23 深空返回器姿态机动提速（自动修正/着陆对准不再耗时数十秒）
    public static double CAPSULE_RCS_ALPHA_ROLL = 0.36;
    /** 返回舱（仅 RCS）跟踪 PD 自然频率（rad/s）：低权限用小增益，避免饱和振荡。 */
    public static double CAPSULE_ATT_WN = 0.85;
    /** 滚转气动阻尼系数的旧默认值（实际按 spec.refRadius 缩放）。 */
    public static double ROLL_DAMP = 0.18;
    /** 重力梯度力矩开关（1=开，0=关）。 */
    public static double GRAV_GRADIENT = 1.0;
    /** 角速率硬限幅（rad/s），防数值爆炸。 */
    public static double OMEGA_MAX = 6.0;

    // ── 状态：姿态四元数（体→惯性）与体坐标角速度 ─────────────────────────────
    private double qw = 1.0, qx = 0.0, qy = 0.0, qz = 0.0;
    private double wx = 0.0, wy = 0.0, wz = 0.0;
    /** 发动机万向节偏转（体坐标推力横向分量，推力方向 ∝ (gimX, gimY, 1)）。 */
    private double gimX = 0.0, gimY = 0.0;

    // ── 目标姿态的前馈（对旋转中的目标做速率/角加速度前馈，消除纯 PD 的斜坡跟踪滞后）──
    private double pqw = 1.0, pqx = 0.0, pqy = 0.0, pqz = 0.0;
    private boolean hasPrevQ = false;
    private double wcmdX = 0.0, wcmdY = 0.0, wcmdZ = 0.0;
    private double wcmdPrevX = 0.0, wcmdPrevY = 0.0, wcmdPrevZ = 0.0;
    private double acmdX = 0.0, acmdY = 0.0, acmdZ = 0.0;
    /** 前馈角加速度低通时间常数（s）与限幅（rad/s²）。 */
    public static double ATT_FF_TAU = 0.10;
    public static double ATT_WCMD_MAX = 3.0;
    public static double ATT_ACMD_MAX = 2.0;

    // ── 最近一次质量特性（每步更新，供诊断/测试读取）───────────────────────────
    private double mass = 1.0;
    private double comZ = 0.0;
    private double iTrans = 1.0E6;
    private double iAxial = 1.0E6;
    private double zEngRel = -1.0;
    private double zCpRel = -1.0;
    /**
     * 2026-12-27 气动稳定化（质点朝前「火箭姿态」飞行时的压心位置，相对质心）：
     * 质子号没有尾翼，旧模型在「只剩三级/着陆器」时压心（0.54L）还落在质心（0.5L）前面，
     * 属于静不稳定 —— 大气内任何攻角都会被气动力矩继续放大，全靠 TVC/PD 硬拽，
     * 手操或扰流时观感就是一直晃。现在按气流方向区分：
     *   箭尖朝前（vbz ≥ 0，上升/平飞）→ 压心取质心下方 0.08×箭长（风向标稳定，自动回正 + 气动阻尼）；
     *   箭底朝前（vbz &lt; 0，返回舱/着陆器大底朝前再入）→ 仍用原压心（钝头舱稳定）。
     */
    private double zCpFwdRel = -1.0;
    private double totalLen = 1.0;
    private double lastThrustN = 0.0;

    // ── 按当前在位构型（分级后）实时更新的气动/控制权限（2026-12-22）──────────
    /** 当前在位分级掩码（updateProps 每步写入）。 */
    private int propsMask = 0;
    /** 当前气动法向力系数（按型号外观 + 当前在位构型）。 */
    private double cnCur = CN_NORMAL;
    /** 当前是否有带万向节的主动力（只剩返回舱时停用）。 */
    private boolean tvcAvailable = true;
    /** 当前构型控制权限（返回舱仅 RCS 时显著降低）。 */
    private double rcsAlphaPY = RCS_ALPHA_PY;
    private double rcsAlphaRoll = RCS_ALPHA_ROLL;
    private double wnPY = ATT_WN_PY;
    private double wnRoll = ATT_WN_ROLL;
    /** 当前是否「只剩返回舱/载人段」（仅 RCS）。 */
    private boolean capsuleOnly = false;

    // ────────────────────────────────────────────────────────────────────────
    // 静态四元数工具
    // ────────────────────────────────────────────────────────────────────────

    public static double[] qmul(double aw, double ax, double ay, double az,
                                double bw, double bx, double by, double bz) {
        return new double[]{
                aw * bw - ax * bx - ay * by - az * bz,
                aw * bx + ax * bw + ay * bz - az * by,
                aw * by - ax * bz + ay * bw + az * bx,
                aw * bz + ax * by - ay * bx + az * bw};
    }

    public static double[] qnorm(double w, double x, double y, double z) {
        double n = Math.sqrt(w * w + x * x + y * y + z * z);
        if (n < 1.0E-12) {
            return new double[]{1.0, 0.0, 0.0, 0.0};
        }
        return new double[]{w / n, x / n, y / n, z / n};
    }

    /** 四元数（体→惯性）旋转向量：v_i = q · v_b · q⁻¹。 */
    public static double[] qrot(double w, double x, double y, double z, double vx, double vy, double vz) {
        // t = 2 * (q_v × v)
        double tx = 2.0 * (y * vz - z * vy);
        double ty = 2.0 * (z * vx - x * vz);
        double tz = 2.0 * (x * vy - y * vx);
        // v' = v + w*t + q_v × t
        return new double[]{vx + w * tx + (y * tz - z * ty),
                vy + w * ty + (z * tx - x * tz),
                vz + w * tz + (x * ty - y * tx)};
    }

    /** 体→惯性 旋转矩阵（行主序 3×3）：惯性 = M · 体。 */
    public static double[] rotMatrix(double w, double x, double y, double z) {
        return new double[]{
                1.0 - 2.0 * (y * y + z * z), 2.0 * (x * y - w * z), 2.0 * (x * z + w * y),
                2.0 * (x * y + w * z), 1.0 - 2.0 * (x * x + z * z), 2.0 * (y * z - w * x),
                2.0 * (x * z - w * y), 2.0 * (y * z + w * x), 1.0 - 2.0 * (x * x + y * y)};
    }

    /** 由体轴（列向量 X,Y,Z，惯性系）构造四元数（体→惯性）。 */
    public static double[] quatFromBasis(double[] X, double[] Y, double[] Z) {
        // 旋转矩阵 m[row][col]：列为体轴
        double m00 = X[0], m01 = Y[0], m02 = Z[0];
        double m10 = X[1], m11 = Y[1], m12 = Z[1];
        double m20 = X[2], m21 = Y[2], m22 = Z[2];
        double tr = m00 + m11 + m22;
        double w, x, y, z;
        if (tr > 0.0) {
            double s = Math.sqrt(tr + 1.0) * 2.0;
            w = 0.25 * s;
            x = (m21 - m12) / s;
            y = (m02 - m20) / s;
            z = (m10 - m01) / s;
        } else if (m00 > m11 && m00 > m22) {
            double s = Math.sqrt(1.0 + m00 - m11 - m22) * 2.0;
            w = (m21 - m12) / s;
            x = 0.25 * s;
            y = (m01 + m10) / s;
            z = (m02 + m20) / s;
        } else if (m11 > m22) {
            double s = Math.sqrt(1.0 + m11 - m00 - m22) * 2.0;
            w = (m02 - m20) / s;
            x = (m01 + m10) / s;
            y = 0.25 * s;
            z = (m12 + m21) / s;
        } else {
            double s = Math.sqrt(1.0 + m22 - m00 - m11) * 2.0;
            w = (m10 - m01) / s;
            x = (m02 + m20) / s;
            y = (m12 + m21) / s;
            z = 0.25 * s;
        }
        return qnorm(w, x, y, z);
    }

    /** 当地基：up（径向天顶）、east、north（各 3 分量，惯性系）。 */
    public static double[][] localBasis(double px, double py, double pz) {
        double rr = Math.max(1.0E-9, Math.sqrt(px * px + py * py + pz * pz));
        double ux = px / rr, uy = py / rr, uz = pz / rr;
        // east = normalize(up × north(0,1,0)) → (uz, 0, -ux)
        double ex = uz, ey = 0.0, ez = -ux;
        double el = Math.sqrt(ex * ex + ez * ez);
        if (el < 1.0E-6) {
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
        return new double[][]{{ux, uy, uz}, {ex, ey, ez}, {nx, ny, nz}};
    }

    /**
     * 俯仰/航向 → 参考姿态四元数（零滚转）：箭尖 Z = sinP·up + cosP·(sinH·east + cosH·north)，
     * 与 {@link LunarFlight#thrustDirection} 完全同一口径（支持 pitch ∈ [-90,180]，>90 表示略向后）。
     */
    public static double[] quatFromPitchHeading(double px, double py, double pz, double pitchDeg, double headingDeg) {
        double[][] lb = localBasis(px, py, pz);
        double[] up = lb[0], east = lb[1], north = lb[2];
        double p = Math.toRadians(pitchDeg), h = Math.toRadians(headingDeg);
        double sp = Math.sin(p), cp = Math.cos(p), sh = Math.sin(h), ch = Math.cos(h);
        double hx = sh * east[0] + ch * north[0], hy = sh * east[1] + ch * north[1], hz = sh * east[2] + ch * north[2];
        double[] Z = {sp * up[0] + cp * hx, sp * up[1] + cp * hy, sp * up[2] + cp * hz};
        double[] Y = {cp * up[0] - sp * hx, cp * up[1] - sp * hy, cp * up[2] - sp * hz};
        double[] X = {Y[1] * Z[2] - Y[2] * Z[1], Y[2] * Z[0] - Y[0] * Z[2], Y[0] * Z[1] - Y[1] * Z[0]};
        return quatFromBasis(X, Y, Z);
    }

    /** 任意惯性方向 → 目标四元数（箭尖对准 d，零滚转）。 */
    public static double[] quatFromDirection(double px, double py, double pz, double dx, double dy, double dz) {
        double dl = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dl < 1.0E-9) {
            return quatFromPitchHeading(px, py, pz, 90.0, 0.0);
        }
        dx /= dl;
        dy /= dl;
        dz /= dl;
        double[][] lb = localBasis(px, py, pz);
        double[] up = lb[0], east = lb[1], north = lb[2];
        double s = dx * up[0] + dy * up[1] + dz * up[2];
        double he = dx * east[0] + dy * east[1] + dz * east[2];
        double hn = dx * north[0] + dy * north[1] + dz * north[2];
        double pitch = Math.toDegrees(Math.asin(clamp(s, -1.0, 1.0)));
        double heading = Math.sqrt(he * he + hn * hn) > 1.0E-7 ? Math.toDegrees(Math.atan2(he, hn)) : 0.0;
        return quatFromPitchHeading(px, py, pz, pitch, heading);
    }

    /** 由四元数读「实际俯仰角」（箭尖相对当地水平面，度，[-90,90]）。 */
    public static double pitchDegOf(double w, double x, double y, double z, double px, double py, double pz) {
        double[] n = qrot(w, x, y, z, 0.0, 0.0, 1.0);
        double[][] lb = localBasis(px, py, pz);
        double[] up = lb[0];
        double s = n[0] * up[0] + n[1] * up[1] + n[2] * up[2];
        return Math.toDegrees(Math.asin(clamp(s, -1.0, 1.0)));
    }

    /** 由四元数读「实际航向角」（KSP 口径 0=北 90=东；近竖直时用 fallback）。 */
    public static double headingDegOf(double w, double x, double y, double z, double px, double py, double pz,
                                      double fallbackHeading) {
        double[] n = qrot(w, x, y, z, 0.0, 0.0, 1.0);
        double[][] lb = localBasis(px, py, pz);
        double[] east = lb[1], north = lb[2];
        double he = n[0] * east[0] + n[1] * east[1] + n[2] * east[2];
        double hn = n[0] * north[0] + n[1] * north[1] + n[2] * north[2];
        if (Math.sqrt(he * he + hn * hn) < 0.035) {
            return LunarFlight.norm360(fallbackHeading);
        }
        return LunarFlight.norm360(Math.toDegrees(Math.atan2(he, hn)));
    }

    /** 由四元数读「实际滚转角」（相对「同俯仰/航向的零滚转参考系」，度，(-180,180]；+ = 绕箭尖右手滚转）。 */
    public static double rollDegOf(double w, double x, double y, double z, double px, double py, double pz,
                                   double fallbackHeading) {
        double[] M = rotMatrix(w, x, y, z);
        // 体 X 轴在惯性系 = 旋转矩阵第 0 列
        double bx = M[0], by = M[3], bz = M[6];
        double p = pitchDegOf(w, x, y, z, px, py, pz);
        double h = headingDegOf(w, x, y, z, px, py, pz, fallbackHeading);
        double[] ref = quatFromPitchHeading(px, py, pz, p, h);
        double[] Mr = rotMatrix(ref[0], ref[1], ref[2], ref[3]);
        // 参考 X 轴 = Mr 第 0 列；参考 Y 轴 = Mr 第 1 列
        double rx = Mr[0], ry = Mr[3], rz = Mr[6];
        double ux = Mr[1], uy = Mr[4], uz = Mr[7];
        double c = bx * rx + by * ry + bz * rz;
        double s = bx * ux + by * uy + bz * uz;
        return Math.toDegrees(Math.atan2(s, c));
    }

    public static double clamp(double v, double lo, double hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    // ────────────────────────────────────────────────────────────────────────
    // 实例状态存取
    // ────────────────────────────────────────────────────────────────────────

    public double qw() { return qw; }
    public double qx() { return qx; }
    public double qy() { return qy; }
    public double qz() { return qz; }
    public double wx() { return wx; }
    public double wy() { return wy; }
    public double wz() { return wz; }
    public double gimX() { return gimX; }
    public double gimY() { return gimY; }
    public double mass() { return mass; }
    public double comZ() { return comZ; }
    public double inertiaTrans() { return iTrans; }
    public double inertiaAxial() { return iAxial; }
    public double engineLever() { return -zEngRel; }
    public double cpLever() { return -zCpRel; }

    /** 直接恢复姿态（四元数 + 体坐标角速度）；q 全零/非法时按俯仰/航向竖直重建由调用方处理。 */
    public void setState(double qw, double qx, double qy, double qz, double wx, double wy, double wz) {
        double[] q = qnorm(qw, qx, qy, qz);
        this.qw = q[0];
        this.qx = q[1];
        this.qy = q[2];
        this.qz = q[3];
        this.wx = clamp(wx, -OMEGA_MAX, OMEGA_MAX);
        this.wy = clamp(wy, -OMEGA_MAX, OMEGA_MAX);
        this.wz = clamp(wz, -OMEGA_MAX, OMEGA_MAX);
        this.gimX = 0.0;
        this.gimY = 0.0;
        this.hasPrevQ = false; // 姿态被外部改写：下一帧不做目标速率前馈，避免瞬态踢偏
        this.wcmdX = wcmdY = wcmdZ = 0.0;
        this.acmdX = acmdY = acmdZ = 0.0;
    }

    /** 把姿态直接吸到「俯仰/航向参考姿态」（零滚转、角速度 0、喷管回中）：发射台/复位/旧存档迁移用。 */
    public void snap(double px, double py, double pz, double pitchDeg, double headingDeg) {
        double[] q = quatFromPitchHeading(px, py, pz, pitchDeg, headingDeg);
        this.qw = q[0];
        this.qx = q[1];
        this.qy = q[2];
        this.qz = q[3];
        this.wx = 0.0;
        this.wy = 0.0;
        this.wz = 0.0;
        this.gimX = 0.0;
        this.gimY = 0.0;
        this.hasPrevQ = false;
        this.wcmdX = wcmdY = wcmdZ = 0.0;
        this.acmdX = acmdY = acmdZ = 0.0;
    }

    /** 当前箭尖（体 +Z）在惯性系中的单位方向（不含喷管偏转）。 */
    public double[] noseInertial() {
        return qrot(qw, qx, qy, qz, 0.0, 0.0, 1.0);
    }

    public double pitchDeg(double px, double py, double pz) {
        return pitchDegOf(qw, qx, qy, qz, px, py, pz);
    }

    public double headingDeg(double px, double py, double pz, double fallbackHeading) {
        return headingDegOf(qw, qx, qy, qz, px, py, pz, fallbackHeading);
    }

    public double rollDeg(double px, double py, double pz, double fallbackHeading) {
        return rollDegOf(qw, qx, qy, qz, px, py, pz, fallbackHeading);
    }

    /** 欧拉方程用的体坐标角加速度（rad/s²）诊断量（上一子步）。 */
    private double lastAlphaX, lastAlphaY, lastAlphaZ;

    public double alphaX() { return lastAlphaX; }
    public double alphaY() { return lastAlphaY; }
    public double alphaZ() { return lastAlphaZ; }

    // ────────────────────────────────────────────────────────────────────────
    // 质量特性（圆柱分段模型）
    // ────────────────────────────────────────────────────────────────────────

    /**
     * 按在位分级与各级剩余推进剂重算：总质量、质心、惯量张量（对角：横向 I_t / 轴向 I_a）、
     * 发动机点/压心相对质心的纵向位置（体坐标 z，向上为正）。
     */
    public void updateProps(RocketSpec spec, int stageMask, double[] prop) {
        if (spec == null) {
            spec = RocketSpec.LUNAR;
        }
        double acc = 0.0;
        double zBottom = -1.0;
        double mSum = 0.0, mzSum = 0.0;
        double[] mi = new double[3];
        double[] zi = new double[3];
        for (int i = 0; i < 3; i++) {
            if ((stageMask & (1 << i)) == 0) {
                continue;
            }
            double L = Math.max(0.5, spec.stageLenM[i]);
            if (zBottom < 0.0) {
                zBottom = acc;
            }
            zi[i] = acc + L * 0.5;
            mi[i] = Math.max(0.0, spec.stages[i].dryKg()) + (prop != null ? Math.max(0.0, prop[i]) : 0.0);
            mSum += mi[i];
            mzSum += mi[i] * zi[i];
            acc += L;
        }
        if (mSum <= 1.0E-6 || zBottom < 0.0) {
            // 没有在位的推进级（理论上不会用到）：给一个保守默认，避免除零
            mass = 1.0;
            comZ = 0.0;
            iTrans = 1.0E6;
            iAxial = 1.0E6;
            zEngRel = -1.0;
            zCpRel = -1.0;
            zCpFwdRel = -1.0;
            totalLen = 1.0;
            return;
        }
        mass = mSum;
        comZ = mzSum / mSum;
        totalLen = Math.max(1.0, acc - zBottom);
        double it = 0.0, ia = 0.0;
        for (int i = 0; i < 3; i++) {
            if ((stageMask & (1 << i)) == 0) {
                continue;
            }
            double L = Math.max(0.5, spec.stageLenM[i]);
            double r = Math.max(0.2, spec.stageRadM[i]);
            double m = mi[i];
            if (m <= 0.0) {
                continue;
            }
            double dz = zi[i] - comZ;
            it += m * (3.0 * r * r + L * L) / 12.0 + m * dz * dz;
            ia += 0.5 * m * r * r;
        }
        iTrans = Math.max(1.0, it);
        iAxial = Math.max(1.0, ia);
        zEngRel = zBottom - comZ; // 发动机（当前最低级底部）在质心下方 → 负

        // ── 按外观/在位构型定制平衡与控制权限（2026-12-22）────────────────
        this.propsMask = stageMask;
        // 质子号的第三级是「返回器/着陆器」本体：带 613.8 kN 主发动机 + 万向节，不能当无 TVC 的钝头返回舱；
        // 只有登月火箭抛掉二级后的返回舱（再入段）才是仅 RCS 钝头舱。若误判为 capsuleOnly，质子号
        // 单三级着陆时 TVC 被关、RCS 角加速度被压到 0.24 → 火星/金星/月球动力下降姿态失控砸地。
        boolean proton = "proton".equals(spec.id);
        boolean onlyCapsule = !proton && (stageMask & 0x3) == 0 && (stageMask & 0x4) != 0;
        this.capsuleOnly = onlyCapsule;
        double cn = Math.max(0.05, spec.cnNormal);
        double cp;
        if (onlyCapsule) {
            // 只剩返回舱：只有 RCS（慢转），钝头返回舱压心在舱段下部（相对舱段自身长度）
            cn *= 1.15;
            cp = zBottom + CAPSULE_CP_FRAC * totalLen;
            tvcAvailable = false;
            rcsAlphaPY = CAPSULE_RCS_ALPHA_PY;
            rcsAlphaRoll = CAPSULE_RCS_ALPHA_ROLL;
            wnPY = CAPSULE_ATT_WN;
            wnRoll = CAPSULE_ATT_WN;
        } else {
            tvcAvailable = (stageMask & 0x7) != 0;
            rcsAlphaPY = RCS_ALPHA_PY;
            rcsAlphaRoll = RCS_ALPHA_ROLL;
            wnPY = ATT_WN_PY;
            wnRoll = ATT_WN_ROLL;
            boolean finStage = (stageMask & 0x1) != 0; // 登月一级带尾翼（质子号一级无尾翼）
            if (finStage && "lunar".equals(spec.id)) {
                // 有尾翼：压心按型号值（靠下）→ 风向标稳定
                cp = zBottom + spec.cpFrac * totalLen;
            } else if (finStage) {
                // 无尾翼一级（质子号）：按型号值（压心更靠近质心）
                cp = zBottom + spec.cpFrac * totalLen;
            } else {
                // 上面级（无尾翼/无一级箭体）：压心后移，稳定性变差；按剩余箭长计
                cn *= 0.90;
                cp = zBottom + Math.min(0.70, spec.cpFrac + UNFINNED_CP_ADD) * totalLen;
            }
        }
        this.cnCur = cn;
        zCpRel = cp - comZ;
        // 气动稳定化（质子号，见 zCpFwdRel 注释）：箭尖朝前飞行时压心放在质心后方 8% 箭长处。
        // 返回舱（仅 RCS 钝头舱）与带尾翼的登月火箭保持原静态压心。
        if (proton && !onlyCapsule) {
            zCpFwdRel = (comZ - 0.08 * totalLen) - comZ; // = -0.08*totalLen
        } else {
            zCpFwdRel = zCpRel;
        }
    }

    public double cnCur() { return cnCur; }
    public double cpRel() { return zCpRel; }
    public boolean capsuleOnly() { return capsuleOnly; }
    public boolean tvcAvailable() { return tvcAvailable; }

    // ────────────────────────────────────────────────────────────────────────
    // 主积分步
    // ────────────────────────────────────────────────────────────────────────

    /**
     * 推进姿态 dt 秒并返回「实际推力方向单位向量（惯性系，含万向节偏转）」。
     *
     * @param dt         积分步长（s）
     * @param px,py,pz   箭体位置（地心惯性系，m；用于当地天顶/水平基与重力梯度）
     * @param stageMask  在位分级位掩码（bit 0/1/2 = 一/二/三级）
     * @param prop       各级剩余推进剂（kg，只读）
     * @param spec       火箭规格（几何/干重/推进）
     * @param F          当前推力大小（N，0=关机）
     * @param qTarget    目标姿态四元数 {w,x,y,z}（由命令俯仰/航向或节点方向生成）
     * @param vrx,vry,vrz 相对大气速度（惯性系，m/s；= 惯性速度 − ω_earth×r）
     * @param rho        当地大气密度（kg/m³；真空传 0）
     * @param onPad      true = 还没离地（发射台锁竖直：q=qTarget、ω=0、喷管回中）
     * @return {tx,ty,tz} 推力方向单位向量（惯性系）
     */
    public double[] step(double dt, double px, double py, double pz, int stageMask, double[] prop, RocketSpec spec,
                         double F, double[] qTarget, double vrx, double vry, double vrz, double rho, boolean onPad) {
        updateProps(spec, stageMask, prop);
        double[] qt = qnorm(qTarget[0], qTarget[1], qTarget[2], qTarget[3]);

        // 目标旋转速率/角加速度前馈：q_prev⁻¹⊗q_target 的小角度近似（体坐标）
        if (hasPrevQ && dt > 1.0E-6) {
            double[] dq = qmul(pqw, -pqx, -pqy, -pqz, qt[0], qt[1], qt[2], qt[3]);
            if (dq[0] < 0.0) {
                dq[0] = -dq[0];
                dq[1] = -dq[1];
                dq[2] = -dq[2];
                dq[3] = -dq[3];
            }
            double k = 2.0 / dt;
            double nwx = clamp(dq[1] * k, -ATT_WCMD_MAX, ATT_WCMD_MAX);
            double nwy = clamp(dq[2] * k, -ATT_WCMD_MAX, ATT_WCMD_MAX);
            double nwz = clamp(dq[3] * k, -ATT_WCMD_MAX, ATT_WCMD_MAX);
            double k2 = 1.0 / dt;
            double ff = clamp(ATT_FF_TAU > 1.0E-6 ? dt / (ATT_FF_TAU + dt) : 1.0, 0.0, 1.0);
            acmdX += (clamp((nwx - wcmdX) * k2, -ATT_ACMD_MAX, ATT_ACMD_MAX) - acmdX) * ff;
            acmdY += (clamp((nwy - wcmdY) * k2, -ATT_ACMD_MAX, ATT_ACMD_MAX) - acmdY) * ff;
            acmdZ += (clamp((nwz - wcmdZ) * k2, -ATT_ACMD_MAX, ATT_ACMD_MAX) - acmdZ) * ff;
            wcmdX = nwx;
            wcmdY = nwy;
            wcmdZ = nwz;
        } else {
            wcmdX = wcmdY = wcmdZ = 0.0;
            acmdX = acmdY = acmdZ = 0.0;
        }
        pqw = qt[0];
        pqx = qt[1];
        pqy = qt[2];
        pqz = qt[3];
        hasPrevQ = true;

        if (onPad) {
            qw = qt[0];
            qx = qt[1];
            qy = qt[2];
            qz = qt[3];
            wx = wy = wz = 0.0;
            gimX = gimY = 0.0;
            lastThrustN = 0.0;
            lastAlphaX = lastAlphaY = lastAlphaZ = 0.0;
            wcmdX = wcmdY = wcmdZ = 0.0;
            acmdX = acmdY = acmdZ = 0.0;
            // 台上推力竖直（锁定姿态，无万向节偏转）
            double[] n = qrot(qw, qx, qy, qz, 0.0, 0.0, 1.0);
            return new double[]{n[0], n[1], n[2]};
        }

        double rNorm = Math.max(1.0, Math.sqrt(px * px + py * py + pz * pz));
        double rhx = px / rNorm, rhy = py / rNorm, rhz = pz / rNorm;
        double mu3 = 3.0 * LunarFlight.MU_EARTH / (rNorm * rNorm * rNorm);
        double aRef = Math.PI * spec.refRadiusM * spec.refRadiusM;
        double L = Math.max(0.5, -zEngRel);
        double gmaxTan = Math.tan(GIMBAL_MAX_RAD);

        int n = 4;
        double h = dt / n;
        if (h <= 0.0) {
            double[] nrm = qrot(qw, qx, qy, qz, 0.0, 0.0, 1.0);
            return new double[]{nrm[0], nrm[1], nrm[2]};
        }
        lastThrustN = F;

        for (int sub = 0; sub < n; sub++) {
            double[] M = rotMatrix(qw, qx, qy, qz);

            // 1) 姿态误差（体坐标旋转向量：当前 → 目标）
            double[] qe = qmul(qw, -qx, -qy, -qz, qt[0], qt[1], qt[2], qt[3]);
            if (qe[0] < 0.0) {
                qe[0] = -qe[0];
                qe[1] = -qe[1];
                qe[2] = -qe[2];
                qe[3] = -qe[3];
            }
            double ex = 2.0 * qe[1], ey = 2.0 * qe[2], ez = 2.0 * qe[3];
            double eMag = Math.sqrt(ex * ex + ey * ey + ez * ez);
            if (eMag > 0.8) { // 大角度误差：按 0.8 rad 截断，避免 PD 给出离谱力矩
                double k = 0.8 / eMag;
                ex *= k;
                ey *= k;
                ez *= k;
            }

            // 2) PD + 目标速率/角加速度前馈 → 期望力矩（跟踪匀速转动的目标无稳态滞后）
            double axd = acmdX + wnPY * wnPY * ex - 2.0 * ATT_ZETA_PY * wnPY * (wx - wcmdX);
            double ayd = acmdY + wnPY * wnPY * ey - 2.0 * ATT_ZETA_PY * wnPY * (wy - wcmdY);
            double azd = acmdZ + wnRoll * wnRoll * ez - 2.0 * ATT_ZETA_ROLL * wnRoll * (wz - wcmdZ);
            double tdx = iTrans * axd, tdy = iTrans * ayd, tdz = iAxial * azd;

            // 3) TVC（发动机万向节，作用于底部发动机点；只剩返回舱时没有主动力万向节）
            double tvx = 0.0, tvy = 0.0;
            if (F > 1.0 && tvcAvailable) {
                double gxCmd = -tdy / (L * F);
                double gyCmd = tdx / (L * F);
                double gm = Math.sqrt(gxCmd * gxCmd + gyCmd * gyCmd);
                if (gm > gmaxTan) {
                    gxCmd *= gmaxTan / gm;
                    gyCmd *= gmaxTan / gm;
                }
                double dgx = gxCmd - gimX, dgy = gyCmd - gimY;
                double dgm = Math.sqrt(dgx * dgx + dgy * dgy);
                double stepMax = GIMBAL_SLEW_RAD_S * h;
                if (dgm > stepMax) {
                    dgx *= stepMax / dgm;
                    dgy *= stepMax / dgm;
                }
                gimX += dgx;
                gimY += dgy;
                // r_eng=(0,0,zEngRel)，F_b = F*(gimX,gimY,1)：τ = r × F = (+L·F·gimY, −L·F·gimX, 0)（L = −zEngRel）
                tvx = L * F * gimY;
                tvy = -L * F * gimX;
            } else {
                gimX = 0.0;
                gimY = 0.0;
            }

            // 4) RCS：补足 P/Y 剩余需求 + 全部滚转需求（按角加速度上限等比给力矩；返回舱仅 RCS 时上限更低）
            double pyCap = iTrans * rcsAlphaPY;
            double rollCap = iAxial * rcsAlphaRoll;
            double tx = tvx + clamp(tdx - tvx, -pyCap, pyCap);
            double ty = tvy + clamp(tdy - tvy, -pyCap, pyCap);
            double tz = clamp(tdz, -rollCap, rollCap);

            // 5) 气动：压心处法向力（含转动线速度 → 自带阻尼）+ 阻力 + 滚转阻尼
            if (rho > 1.0E-9) {
                double v2 = vrx * vrx + vry * vry + vrz * vrz;
                if (v2 > 1.0E-6) {
                    // 体坐标气流速度：v_b = Mᵀ · v_i
                    double vbx = M[0] * vrx + M[3] * vry + M[6] * vrz;
                    double vby = M[1] * vrx + M[4] * vry + M[7] * vrz;
                    double vbz = M[2] * vrx + M[5] * vry + M[8] * vrz;
                    double vmag = Math.sqrt(v2);
                    double qdyn = 0.5 * rho * v2;
                    // 质子号：箭尖朝前（上升/平飞）用风向标稳定压心；底部朝前（再入）用钝头舱压心
                    double zc = (vbz >= 0.0) ? zCpFwdRel : zCpRel;
                    // 压心相对气流速度（体坐标）：v_b + ω × r_cp = (vbx + wy·zc, vby − wx·zc, vbz)
                    double vcpx = vbx + wy * zc;
                    double vcpy = vby - wx * zc;
                    double invV = 1.0 / Math.max(vmag, 1.0);
                    double kn = qdyn * cnCur * aRef * invV;
                    // 压心法向力（阻力本体由 LunarFlight.deriv6 作用在质心，此处不再重复加入，避免二重计力矩）
                    double fbx = -kn * vcpx;
                    double fby = -kn * vcpy;
                    // τ_aero = r_cp × F_b，r_cp=(0,0,zc)：τx = −zc·fby，τy = zc·fbx
                    tx += -zc * fby;
                    ty += zc * fbx;
                    // 滚转气动阻尼：∝ q·A·R²·(ωR/V)
                    double kroll = qdyn * aRef * spec.refRadiusM * spec.refRadiusM * invV * ROLL_DAMP;
                    tz -= kroll * wz;
                }
            }

            // 6) 重力梯度：τ = 3μ/r³ · r̂_b × (I·r̂_b)
            if (GRAV_GRADIENT > 0.0) {
                double rbx = M[0] * rhx + M[3] * rhy + M[6] * rhz;
                double rby = M[1] * rhx + M[4] * rhy + M[7] * rhz;
                double rbz = M[2] * rhx + M[5] * rhy + M[8] * rhz;
                double ix = iTrans * rbx, iy = iTrans * rby, iz = iAxial * rbz;
                double ggx = rby * iz - rbz * iy;
                double ggy = rbz * ix - rbx * iz;
                double ggz = rbx * iy - rby * ix;
                tx += GRAV_GRADIENT * mu3 * ggx;
                ty += GRAV_GRADIENT * mu3 * ggy;
                tz += GRAV_GRADIENT * mu3 * ggz;
            }

            // 7) 欧拉方程（体坐标）：ω̇ = I⁻¹(τ − ω × Iω)
            double hx = iTrans * wx, hy = iTrans * wy, hz = iAxial * wz;
            double cxx = wy * hz - wz * hy;
            double cyy = wz * hx - wx * hz;
            double czz = wx * hy - wy * hx;
            lastAlphaX = (tx - cxx) / iTrans;
            lastAlphaY = (ty - cyy) / iTrans;
            lastAlphaZ = (tz - czz) / iAxial;
            wx = clamp(wx + h * lastAlphaX, -OMEGA_MAX, OMEGA_MAX);
            wy = clamp(wy + h * lastAlphaY, -OMEGA_MAX, OMEGA_MAX);
            wz = clamp(wz + h * lastAlphaZ, -OMEGA_MAX, OMEGA_MAX);

            // 8) 四元数积分 q ← q ⊗ Δq(ω h) 并归一化
            double wn = Math.sqrt(wx * wx + wy * wy + wz * wz);
            double th = wn * h;
            if (th > 1.0E-12) {
                double half = th * 0.5;
                double s = Math.sin(half) / wn; // Δq 向量部分 = ω̂·sin(th/2)
                double[] q2 = qmul(qw, qx, qy, qz, Math.cos(half), wx * s, wy * s, wz * s);
                double[] qn = qnorm(q2[0], q2[1], q2[2], q2[3]);
                qw = qn[0];
                qx = qn[1];
                qy = qn[2];
                qz = qn[3];
            }
        }

        // 返回实际推力方向（含万向节偏转）：体坐标 (gimX,gimY,1) 归一化 → 惯性系
        double[] dirB = qnorm(0.0, gimX, gimY, 1.0);
        double bx = dirB[1], by = dirB[2], bz = dirB[3];
        double[] d = qrot(qw, qx, qy, qz, bx, by, bz);
        double dl = Math.sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2]);
        if (dl < 1.0E-9) {
            double[] nrm = qrot(qw, qx, qy, qz, 0.0, 0.0, 1.0);
            return new double[]{nrm[0], nrm[1], nrm[2]};
        }
        return new double[]{d[0] / dl, d[1] / dl, d[2] / dl};
    }
}
