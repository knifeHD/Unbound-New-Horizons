package me.moltea.newhorizon.rocket;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;

/**
 * 全局大气/重力物理参数（2026-12-24 用户定稿）：
 * <ul>
 *   <li>任何有大气层的星球内，所有飞行活动（玩家、鞘翅、烟花火箭、投掷物、火箭……）都受气动阻力；
 *       大气越稠密阻力越强：金星 &gt; 地球 &gt; 火星（稀薄）。</li>
 *   <li>无大气星球/虚空：无气动；重力按天体真实表面重力折算（月球约 0.166g 等低重力），
 *       虚空维度按零重力处理；实体碰撞仍走原版刚体碰撞。</li>
 *   <li>火箭实体（{@link LunarRocketEntity}）已有自己基于 {@link LunarFlight} 的气动/重力积分，
 *       全局层必须跳过它，避免叠加上双份气动。</li>
 * </ul>
 */
public final class AtmosphericPhysics {

    /** 地球海平面参考密度（kg/m³）。 */
    public static final double EARTH_RHO0 = 1.225;
    /** 地球表面参考重力（m/s²）。 */
    public static final double EARTH_G = 9.80665;
    /** 地表基准 y（主世界海平面附近；其它星球地表也按该基准近似）。 */
    public static final double SURFACE_Y = 64.0;

    private AtmosphericPhysics() {
    }

    /** 当前维度大气剖面；虚空/未知无大气按真空处理。 */
    public static PlanetAtmosphere atmosphere(Level level) {
        if (level == null) {
            return PlanetAtmosphere.DEFAULT;
        }
        if (VoidDimension.isVoid(level)) {
            return PlanetAtmosphere.SPACE;
        }
        CelestialBodies.Body body = CelestialBodies.byPlanetId(level.dimension().location().getPath());
        if (body != null && !body.hasAtmosphere()) {
            return PlanetAtmosphere.SPACE;
        }
        return PlanetAtmosphere.byDimensionId(level.dimension().location().toString());
    }

    /** 实体离地高度（m，1 格按 1m 计）。 */
    public static double altitudeM(Entity e) {
        return Math.max(0.0, e.getY() - SURFACE_Y);
    }

    /** 当前高度大气密度 kg/m³；无大气/太空返回 0。 */
    public static double density(Entity e) {
        if (e == null || e.level() == null) {
            return 0.0;
        }
        return atmosphere(e.level()).density(altitudeM(e));
    }

    /** 当前维度重力倍率（相对地球海平面）：虚空 0；其余按真实表面重力；未知维度 1。 */
    public static double gravityFactor(Level level) {
        if (level == null) {
            return 1.0;
        }
        if (VoidDimension.isVoid(level)) {
            return 0.0;
        }
        CelestialBodies.Body body = CelestialBodies.byPlanetId(level.dimension().location().getPath());
        if (body == null) {
            return 1.0;
        }
        double f = body.surfaceGravity() / EARTH_G;
        if (!Double.isFinite(f) || f < 0.0) {
            return 1.0;
        }
        return f;
    }

    /** 每 tick 速度保留系数：1 = 无阻力；金星最稠密衰减最强；火星几乎无感；真空 = 1。 */
    public static double dragFactor(Entity e, double earthSeaLevelK) {
        double rho = density(e);
        if (rho <= 1.0E-9) {
            return 1.0;
        }
        double ratio = rho / EARTH_RHO0;
        double f = Math.exp(-earthSeaLevelK * ratio);
        return Math.max(0.12, Math.min(1.0, f));
    }
}
