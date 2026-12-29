package me.moltea.newhorizon.rocket;

/**
 * 星球大气剖面（纯数据，无 Minecraft 依赖）：用于火箭气动阻力与返回舱降落伞减速。
 *
 * <p>2026-12-22 用户设定：返回舱可随时开伞（只能用一次），不同大气层的星球效果不同 ——
 * 地球正常、火星稀薄大气几乎拉不住、金星浓密大气减速极强、月球/水星/谷神星真空完全无效。</p>
 *
 * <p>数值取真实量级：地球海平面密度 1.225 kg/m³ / 标高 8.5 km；火星 0.020 / 11.1 km；
 * 金星 65 / 15.9 km；其余无大气星球密度 0。大气顶统一取 70 km（与现有着陆/入轨判定上限一致）。</p>
 */
public record PlanetAtmosphere(String id, String zhName, double rho0, double scaleHeight, double topAlt, String note) {

    public static final PlanetAtmosphere EARTH = new PlanetAtmosphere(
            "earth", "地球", 1.225, 8_500.0, LunarFlight.ATM_TOP, "标准稠密大气：开伞减速正常有效");
    public static final PlanetAtmosphere MARS = new PlanetAtmosphere(
            "mars", "火星", 0.020, 11_100.0, LunarFlight.ATM_TOP, "稀薄大气：开伞减速很弱，几乎拉不住");
    public static final PlanetAtmosphere VENUS = new PlanetAtmosphere(
            "venus", "金星", 65.0, 15_900.0, LunarFlight.ATM_TOP, "浓密大气（太阳系最稠密）：气动阻力/开伞减速最强");
    public static final PlanetAtmosphere MOON = new PlanetAtmosphere(
            "moon", "月球", 0.0, 8_500.0, 0.0, "真空无大气：降落伞无效");
    public static final PlanetAtmosphere MERCURY = new PlanetAtmosphere(
            "mercury", "水星", 0.0, 8_500.0, 0.0, "真空无大气：降落伞无效");
    public static final PlanetAtmosphere CERES = new PlanetAtmosphere(
            "ceres", "谷神星", 0.0, 8_500.0, 0.0, "真空无大气：降落伞无效");
    public static final PlanetAtmosphere JUPITER = new PlanetAtmosphere(
            "jupiter", "木星", 0.16, 27_000.0, 70_000.0, "气态巨行星：氢氦大气，无固体地表");
    public static final PlanetAtmosphere SATURN = new PlanetAtmosphere(
            "saturn", "土星", 0.19, 59_500.0, 70_000.0, "气态巨行星：氢氦大气，无固体地表");
    public static final PlanetAtmosphere URANUS = new PlanetAtmosphere(
            "uranus", "天王星", 0.42, 27_700.0, 70_000.0, "冰巨行星：氢氦甲烷大气");
    public static final PlanetAtmosphere NEPTUNE = new PlanetAtmosphere(
            "neptune", "海王星", 0.45, 19_700.0, 70_000.0, "冰巨行星：氢氦甲烷大气");
    public static final PlanetAtmosphere TITAN = new PlanetAtmosphere(
            "titan", "土卫六", 5.3, 20_000.0, 70_000.0, "浓密氮气大气：开伞减速有效");
    public static final PlanetAtmosphere PLUTO = new PlanetAtmosphere(
            "pluto", "冥王星", 8.0E-4, 50_000.0, 70_000.0, "极稀薄氮气大气：开伞效果微弱");
    public static final PlanetAtmosphere SPACE = new PlanetAtmosphere(
            "space", "太空", 0.0, 8_500.0, 0.0, "真空无大气：无气动；虚空按零重力处理");
    public static final PlanetAtmosphere THIN = new PlanetAtmosphere(
            "thin", "稀薄大气", 1.0E-4, 10_000.0, 70_000.0, "极稀薄大气");

    /** 未知维度/主世界默认按地球大气。 */
    public static final PlanetAtmosphere DEFAULT = EARTH;

    /** 是否拥有可用大气（降落伞能否充气/产生阻力）。 */
    public boolean hasAtmosphere() {
        return rho0 > 1.0E-9 && topAlt > 0.0 && scaleHeight > 1.0;
    }

    /** 当前高度大气密度（kg/m³）；大气顶以上为 0。 */
    public double density(double altM) {
        if (!hasAtmosphere() || altM >= topAlt) {
            return 0.0;
        }
        return rho0 * Math.exp(-Math.max(0.0, altM) / scaleHeight);
    }

    /** 相对海平面密度的比例（用于推力/比冲海平面→真空插值）；无大气返回 0。 */
    public double pressureRatio(double altM) {
        if (!hasAtmosphere() || altM >= topAlt) {
            return 0.0;
        }
        return Math.exp(-Math.max(0.0, altM) / scaleHeight);
    }

    /** 按维度 id（如 {@code minecraft:overworld} / {@code unbound:mars}）取大气剖面。 */
    public static PlanetAtmosphere byDimensionId(String dim) {
        if (dim == null) {
            return DEFAULT;
        }
        String s = dim.toLowerCase(java.util.Locale.ROOT);
        int colon = s.indexOf(':');
        String path = colon >= 0 ? s.substring(colon + 1) : s;
        return switch (path) {
            case "mars" -> MARS;
            case "venus" -> VENUS;
            case "moon" -> MOON;
            case "mercury" -> MERCURY;
            case "ceres" -> CERES;
            case "jupiter" -> JUPITER;
            case "io", "europa" -> SPACE;
            case "saturn" -> SATURN;
            case "enceladus" -> SPACE;
            case "titan" -> TITAN;
            case "uranus" -> URANUS;
            case "miranda" -> SPACE;
            case "neptune" -> NEPTUNE;
            case "triton", "charon" -> SPACE;
            case "pluto" -> PLUTO;
            case "deep_void", "void" -> SPACE;
            case "overworld", "hub", "earth" -> EARTH;
            default -> DEFAULT;
        };
    }
}
