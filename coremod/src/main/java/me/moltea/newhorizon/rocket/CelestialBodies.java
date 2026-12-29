package me.moltea.newhorizon.rocket;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 太阳系天体真实参数表（纯数据，不依赖 Minecraft，可离线自检）。
 *
 * <p>数据来源：NASA 行星情况说明书（Planetary Fact Sheet, nssdc.gsfc.nasa.gov）与国际天文学联合会
 * 公开值；长度单位统一为米（m）、质量参数 μ 单位 m³/s²、时间单位秒或天。
 * 多体星历与引力计算见 {@link SolarEphemeris}。</p>
 */
public final class CelestialBodies {

    private CelestialBodies() {
    }

    /** 一个天体的真实参数。{@code orbitRadius}：行星绕太阳 / 卫星绕母行星的轨道半径（m）。 */
    public record Body(String id, String zhName, double mu, double radius,
                       double orbitRadius, double orbitalPeriodDays,
                       boolean hasAtmosphere, Body parent) {
        /** 表面重力加速度（m/s²）。 */
        public double surfaceGravity() {
            return mu / (radius * radius);
        }

        /** 圆轨道速度（m/s），r 为距天体中心的半径。 */
        public double circularSpeed(double r) {
            return Math.sqrt(mu / r);
        }

        public boolean isPlanet() {
            return parent == null && this != SUN;
        }
    }

    /** 太阳引力参数：1.32712440018×10²⁰ m³/s²；半径 696,340 km。 */
    public static final double SUN_MU = 1.32712440018e20;
    public static final double SUN_RADIUS = 6.9634e8;

    /** 太阳（作为引力源/星图原点；不是可着陆目标）。 */
    public static final Body SUN = new Body("sun", "太阳", SUN_MU, SUN_RADIUS, 0.0, 0.0, false, null);

    /** 地球 / 母星 hub：μ=3.986004418×10¹⁴，赤道半径 6371 km，日地距离 1 AU。 */
    public static final Body EARTH = new Body("earth", "地球", 3.986004418e14, 6.371e6,
            1.495978707e11, 365.256363, true, null);

    /** 月球：μ=4.9028×10¹²，半径 1737.4 km，地月平均距离 384,400 km，恒星月 27.3217 天。 */
    public static final Body MOON = new Body("moon", "月球", 4.9028e12, 1.7374e6,
            3.844e8, 27.321661, false, EARTH);

    /** 水星：μ=2.2032×10¹³，半径 2439.7 km，半长轴 0.387098 AU，公转 87.969 天。 */
    public static final Body MERCURY = new Body("mercury", "水星", 2.2032e13, 2.4397e6,
            5.7909e10, 87.9691, false, null);

    /** 金星：μ=3.24859×10¹⁴，半径 6051.8 km，半长轴 0.723332 AU，公转 224.701 天。 */
    public static final Body VENUS = new Body("venus", "金星", 3.24859e14, 6.0518e6,
            1.08209e11, 224.701, true, null);

    /** 火星：μ=4.282837×10¹³，半径 3389.5 km，半长轴 1.523679 AU，公转 686.980 天。 */
    public static final Body MARS = new Body("mars", "火星", 4.282837e13, 3.3895e6,
            2.27939e11, 686.980, true, null);

    /** 谷神星：μ=6.263×10¹⁰，平均半径 469.7 km，半长轴 2.7675 AU，公转 1681.6 天。 */
    public static final Body CERES = new Body("ceres", "谷神星", 6.263e10, 4.697e5,
            4.1401e11, 1681.63, false, null);

    /** 木星：μ=1.26686534×10¹⁷，半径 69,911 km，半长轴 5.2044 AU，公转 4332.59 天。 */
    public static final Body JUPITER = new Body("jupiter", "木星", 1.26686534e17, 6.9911e7,
            7.7857e11, 4332.59, true, null);

    /** 木卫一 Io：μ=5.9599×10¹²，半径 1821.6 km，轨道半径 421,700 km，周期 1.769 天。 */
    public static final Body IO = new Body("io", "木卫一", 5.9599e12, 1.8216e6,
            4.217e8, 1.769138, false, JUPITER);

    /** 木卫二 Europa：μ=3.2027×10¹²，半径 1560.8 km，轨道半径 671,034 km，周期 3.551 天。 */
    public static final Body EUROPA = new Body("europa", "木卫二", 3.2027e12, 1.5608e6,
            6.71034e8, 3.551181, false, JUPITER);

    /** 土星：μ=3.7931187×10¹⁶，半径 58,232 km，半长轴 9.5826 AU，公转 10,759.22 天。 */
    public static final Body SATURN = new Body("saturn", "土星", 3.7931187e16, 5.8232e7,
            1.43353e12, 10759.22, true, null);

    /** 土卫二 Enceladus：μ=7.2027×10⁹，半径 252.1 km，轨道半径 237,948 km，周期 1.370 天。 */
    public static final Body ENCELADUS = new Body("enceladus", "土卫二", 7.2027e9, 2.521e5,
            2.37948e8, 1.370218, false, SATURN);

    /** 土卫六 Titan：μ=8.9781×10¹²，半径 2574.7 km，轨道半径 1,221,870 km，周期 15.945 天。 */
    public static final Body TITAN = new Body("titan", "土卫六", 8.9781e12, 2.5747e6,
            1.22187e9, 15.945, true, SATURN);

    /** 天王星：μ=5.793939×10¹⁵，半径 25,362 km，半长轴 19.2184 AU，公转 30,688.5 天。 */
    public static final Body URANUS = new Body("uranus", "天王星", 5.793939e15, 2.5362e7,
            2.87499e12, 30688.5, true, null);

    /** 天卫五 Miranda：μ=4.4×10⁹，半径 235.8 km，轨道半径 129,900 km，周期 1.413 天。 */
    public static final Body MIRANDA = new Body("miranda", "天卫五", 4.4e9, 2.358e5,
            1.299e8, 1.413479, false, URANUS);

    /** 海王星：μ=6.836529×10¹⁵，半径 24,622 km，半长轴 30.11 AU，公转 60,195 天。 */
    public static final Body NEPTUNE = new Body("neptune", "海王星", 6.836529e15, 2.4622e7,
            4.5043e12, 60195.0, true, null);

    /** 海卫一 Triton（逆行）：μ=1.4276×10¹²，半径 1353.4 km，轨道半径 354,759 km，周期 5.877 天。 */
    public static final Body TRITON = new Body("triton", "海卫一", 1.4276e12, 1.3534e6,
            3.54759e8, 5.876854, false, NEPTUNE);

    /** 冥王星：μ=8.71×10¹¹，半径 1188.3 km，半长轴 39.482 AU，公转 90,560 天。 */
    public static final Body PLUTO = new Body("pluto", "冥王星", 8.71e11, 1.1883e6,
            5.9064e12, 90560.0, true, null);

    /** 冥卫一 Charon：μ=1.058×10¹¹，半径 606 km，轨道半径 19,596 km，周期 6.387 天。 */
    public static final Body CHARON = new Body("charon", "冥卫一", 1.058e11, 6.06e5,
            1.9596e7, 6.3872, false, PLUTO);

    // 行星的母天体统一为太阳（用 null parent 表示绕日；卫星 parent 指向母行星）。
    static {
        // records 不可变；parent=null 的天体在 SolarEphemeris 里按绕日处理。
    }

    private static final Map<String, Body> BY_ID = new LinkedHashMap<>();

    static {
        for (Body b : SolarEphemeris.BODIES) {
            BY_ID.put(b.id(), b);
        }
    }

    /** 按 Unbound 维度 id（moon/mars/venus/mercury/ceres/...）+ 地球别名取天体。 */
    public static Body byPlanetId(String planetId) {
        if (planetId == null) {
            return null;
        }
        String id = planetId.toLowerCase(Locale.ROOT);
        int colon = id.indexOf(':');
        if (colon >= 0) {
            id = id.substring(colon + 1);
        }
        if ("hub".equals(id) || "earth".equals(id) || "overworld".equals(id)) {
            return EARTH;
        }
        return BY_ID.get(id);
    }

    /** 所有有名字的天体（太阳 + 行星 + 卫星）。 */
    public static Body[] all() {
        return SolarEphemeris.BODIES.clone();
    }
}
