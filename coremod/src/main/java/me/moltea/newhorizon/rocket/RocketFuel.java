package me.moltea.newhorizon.rocket;

/**
 * 火箭燃料种类与加注换算（2026-12-22 用户定稿）：
 * <ul>
 *   <li>煤油 / RP-1：原有燃料 {@code unbound:rocket_fuel}（1 桶 = 1000 mB = 1 个燃料槽单位）；</li>
 *   <li>氢氧燃料（Hydrolox，液氢 + 液氧）：{@code kubejs:hydrolox}，由高级电解分离器 + 化学反应釜制得；
 *       真空比冲 ×{@link #HYDROLOX_ISP_MULT}，即太空段续航/Δv 提升 30%，海平面不享受该加成
 *       （真实氢氧机真空 Isp 440~465 s、海平面约 360~390 s，此处按游戏性统一做真空 +30%）。</li>
 * </ul>
 *
 * <p>地面加注：实体化前火箭核心方块有 {@code tank()} 个固定燃料槽（每槽 = 1 桶 = 1000 mB），
 * 每桶按「满装总 Δv ÷ 所需桶数」计入总 Δv；少装 1 桶 → 总 Δv 少 1/桶数（例如 10 桶火箭少 1 桶少 10%）。
 * 实体化后飞行中也可以用加注器补充，此时按真实剩余推进剂质量比例补入。</p>
 */
public final class RocketFuel {

    public static final int KEROSENE = 0;
    public static final int HYDROLOX = 1;

    /** 加注器容量：30 B = 30,000 mB。 */
    public static final int CANISTER_CAPACITY_MB = 30_000;
    /** 1 个燃料槽单位 = 1 桶 = 1000 mB（与 UNBOUND 加注塔 / 质子号输入口 1000 mB → +1 罐一致）。 */
    public static final int MB_PER_UNIT = 1_000;
    /** 氢氧燃料真空比冲倍率：+30%。 */
    public static final double HYDROLOX_ISP_MULT = 1.30;

    public static final String KEROSENE_FLUID_ID = "unbound:rocket_fuel";
    public static final String HYDROLOX_FLUID_ID = "kubejs:hydrolox";

    private RocketFuel() {
    }

    public static int clampType(int type) {
        return type == HYDROLOX ? HYDROLOX : KEROSENE;
    }

    public static String fluidId(int type) {
        return clampType(type) == HYDROLOX ? HYDROLOX_FLUID_ID : KEROSENE_FLUID_ID;
    }

    /** 由流体注册 id 判定燃料种类；不是可用火箭燃料返回 -1。 */
    public static int typeOfFluidId(String id) {
        if (id == null) {
            return -1;
        }
        if (KEROSENE_FLUID_ID.equals(id)) {
            return KEROSENE;
        }
        if (HYDROLOX_FLUID_ID.equals(id)) {
            return HYDROLOX;
        }
        return -1;
    }

    public static boolean isAllowedFluidId(String id) {
        return typeOfFluidId(id) >= 0;
    }

    public static String nameZh(int type) {
        return clampType(type) == HYDROLOX ? "氢氧燃料" : "煤油(RP-1)";
    }

    public static String nameEn(int type) {
        return clampType(type) == HYDROLOX ? "Hydrolox" : "RP-1 Kerosene";
    }

    public static double ispMult(int type) {
        return clampType(type) == HYDROLOX ? HYDROLOX_ISP_MULT : 1.0;
    }

    public static double fullPropKg(LunarFlight f) {
        double s = 0.0;
        for (LunarRocketSpec.Stage st : f.spec().stages) {
            s += st.propKg();
        }
        return Math.max(1.0, s);
    }

    /** 当前仍在箭上的推进剂总质量（kg）。 */
    public static double currentPropKg(LunarFlight f, int stageMask) {
        double s = 0.0;
        for (int i = 0; i < 3; i++) {
            if ((stageMask & (1 << i)) != 0) {
                s += Math.max(0.0, f.prop(i));
            }
        }
        return s;
    }

    /** 当前在位分级是否还有可用推进剂（>1 kg）。 */
    public static boolean hasPropellant(LunarFlight f, int stageMask) {
        return currentPropKg(f, stageMask) > 1.0;
    }

    /**
     * 向飞行器加注燃料（按「满装总推进剂 / 桶数」折算，只加入仍在位的分级，逐级封顶）。
     *
     * @return 实际接收的 mB 数（0 = 已满 / 无可用级）
     */
    public static double addPropellant(LunarFlight f, int stageMask, int tank, int fuelType, double mb) {
        if (f == null || mb <= 0.0) {
            return 0.0;
        }
        int type = clampType(fuelType);
        int mask = stageMask & 0x7;
        if (mask == 0) {
            return 0.0;
        }
        int tk = Math.max(1, tank);
        double fullAll = fullPropKg(f);
        // 1 mB = (满装总推进剂 / 桶数) / 1000 kg
        double kgPerMb = (fullAll / tk) / MB_PER_UNIT;
        double canTakeMb = 0.0;
        for (int i = 0; i < 3; i++) {
            if ((mask & (1 << i)) == 0) {
                continue;
            }
            double roomKg = Math.max(0.0, f.spec().stages[i].propKg() - f.prop(i));
            canTakeMb += roomKg / kgPerMb;
        }
        double accepted = Math.min(mb, canTakeMb);
        if (accepted <= 1.0E-6) {
            return 0.0;
        }
        if (hasPropellant(f, mask) && f.fuelType() != type) {
            return 0.0; // 不能混加不同种类燃料
        }
        // 把本次加注质量按「仍在位各级的剩余容量」比例分配（全部级在位时等价于按满装比例加注；
        // 抛级后补加也能把上面级真正加满，不会因分母含已抛级而永远加不满）。
        double totalRoom = 0.0;
        for (int i = 0; i < 3; i++) {
            if ((mask & (1 << i)) != 0) {
                totalRoom += Math.max(0.0, f.spec().stages[i].propKg() - f.prop(i));
            }
        }
        double addMass = accepted * kgPerMb;
        double addedKg = 0.0;
        for (int i = 0; i < 3; i++) {
            if ((mask & (1 << i)) == 0 || totalRoom <= 1.0E-9) {
                continue;
            }
            double cap = f.spec().stages[i].propKg();
            double old = f.prop(i);
            double room = Math.max(0.0, cap - old);
            double add = addMass * (room / totalRoom);
            double nw = Math.min(cap, old + add);
            f.setProp(i, nw);
            addedKg += nw - old;
        }
        double actuallyAccepted = addedKg / kgPerMb;
        if (f.fuelType() != type) {
            f.setFuelType(type);
        }
        return actuallyAccepted;
    }
}
