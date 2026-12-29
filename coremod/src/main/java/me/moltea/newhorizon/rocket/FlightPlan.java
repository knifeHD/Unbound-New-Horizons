package me.moltea.newhorizon.rocket;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

import java.util.UUID;

/**
 * 一次飞行的完整计划（航线 B：服务端发射时一次算好，客户端只按时间轴播过场）。
 *
 * <p>字段含义：
 * <ul>
 *   <li>{@code planetId / targetDim}：目标星球与目标维度；{@code originDim / launchPos}：出发地；</li>
 *   <li>{@code lonDeg / latDeg / bandHalf}：落点经纬度与映射半宽，落点平面坐标由
 *       {@link PlanetDefs#landingXZ} 算出，实际高度在目标维度用 {@link PlanetDefs#safeSurface} 落地；</li>
 *   <li>{@code cutsceneTicks}：3D 过场总长（tick，20 = 1 秒）；0 表示无过场直接进溶解过渡；</li>
 *   <li>{@code fadeOutTicks / fadeInTicks}：溶解遮住旧画面、再融出新画面的时长（tick）；</li>
 *   <li>{@code seed}：过场摇镜/粒子抖动等客户端表现的随机种子（双端一致）。</li>
 * </ul>
 *
 * <p>本类只存「计划」，不跑逻辑；执行在 {@link FlightDirector}。</p>
 */
public final class FlightPlan {

    /** 溶解遮罩「吃掉旧画面」默认时长：16 tick = 0.8 秒。 */
    public static final int DEFAULT_FADE_OUT = 16;
    /** 溶解遮罩「融出新画面」默认时长：20 tick = 1.0 秒。 */
    public static final int DEFAULT_FADE_IN = 20;

    /** 客户端黑屏回执的超时（tick）；断了或版本不一致时服务端兜底强传。 */
    public static final int ACK_TIMEOUT = 200;

    private final UUID id;
    private final String planetId;
    private final ResourceKey<Level> originDim;
    private final ResourceKey<Level> targetDim;
    private final BlockPos launchPos;
    private final double lonDeg;
    private final double latDeg;
    private final int bandHalf;
    private final int cutsceneTicks;
    private final int fadeOutTicks;
    private final int fadeInTicks;
    private final long seed;

    private FlightPlan(UUID id, String planetId, ResourceKey<Level> originDim, ResourceKey<Level> targetDim,
                       BlockPos launchPos, double lonDeg, double latDeg, int bandHalf,
                       int cutsceneTicks, int fadeOutTicks, int fadeInTicks, long seed) {
        this.id = id;
        this.planetId = planetId;
        this.originDim = originDim;
        this.targetDim = targetDim;
        this.launchPos = launchPos;
        this.lonDeg = lonDeg;
        this.latDeg = latDeg;
        this.bandHalf = bandHalf;
        this.cutsceneTicks = cutsceneTicks;
        this.fadeOutTicks = fadeOutTicks;
        this.fadeInTicks = fadeInTicks;
        this.seed = seed;
    }

    /** 从驾驶员当前位置与目标经纬度生成计划（服务端调用）。 */
    public static FlightPlan create(ServerPlayer pilot, PlanetDefs.Planet planet, double lonDeg, double latDeg,
                                    int cutsceneTicks) {
        return new FlightPlan(UUID.randomUUID(), planet.id(),
                pilot.serverLevel().dimension(), planet.dim(), pilot.blockPosition(),
                lonDeg, latDeg, planet.bandHalf(),
                Math.max(0, cutsceneTicks), DEFAULT_FADE_OUT, DEFAULT_FADE_IN,
                pilot.getRandom().nextLong());
    }

    /** 按计划在目标维度求实际落点（会同步加载落点区块）。 */
    public BlockPos resolveLanding(ServerLevel target) {
        int[] xz = PlanetDefs.landingXZ(lonDeg, latDeg, bandHalf);
        return PlanetDefs.safeSurface(target, xz[0], xz[1]);
    }

    public UUID id() {
        return id;
    }

    public String planetId() {
        return planetId;
    }

    public ResourceKey<Level> originDim() {
        return originDim;
    }

    public ResourceKey<Level> targetDim() {
        return targetDim;
    }

    public BlockPos launchPos() {
        return launchPos;
    }

    public double lonDeg() {
        return lonDeg;
    }

    public double latDeg() {
        return latDeg;
    }

    public int bandHalf() {
        return bandHalf;
    }

    public int cutsceneTicks() {
        return cutsceneTicks;
    }

    public int fadeOutTicks() {
        return fadeOutTicks;
    }

    public int fadeInTicks() {
        return fadeInTicks;
    }

    public long seed() {
        return seed;
    }
}
