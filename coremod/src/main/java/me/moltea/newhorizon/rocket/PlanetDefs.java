package me.moltea.newhorizon.rocket;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 星球表 + 落点数学（航线 B：脚本化飞行计划用）。
 *
 * <p>MC 的星球地表是平面 x/z，本类把「球面经纬度」线性映射到一块有限的可落区圆盘/方带：
 * <ul>
 *   <li>经度 lon ∈ [-180, 180] → x = lon / 180 * bandHalf</li>
 *   <li>纬度 lat ∈ [-90, 90] → z = lat / 90 * bandHalf</li>
 * </ul>
 * 可落区限制在 bandHalf（默认 ±4000 格）内，避免全图尺度地形生成不可承受。
 * 落点高度由目标维度的真实地表决定：{@link #safeSurface} 取 MOTION_BLOCKING_NO_LEAVES 高度图，
 * 跳过流体列（半径 24 格内找第一块干燥实心地面），再抬 {@link #LANDING_MARGIN} 格余量。</p>
 */
public final class PlanetDefs {

    private PlanetDefs() {
    }

    /** 一颗可飞往的星球：注册名 + 目标维度 + 经纬映射半宽（格）。 */
    public record Planet(String id, ResourceKey<Level> dim, int bandHalf) {
    }

    /** 默认可落区半宽（格）：lon 180° → x=+4000，lat 90° → z=+4000。 */
    public static final int DEFAULT_BAND = 4000;

    /** 落点离地余量（格）：保证火箭/玩家不卡进地面，后续按火箭实体高度可调。 */
    public static final int LANDING_MARGIN = 3;

    private static final Map<String, Planet> PLANETS = new LinkedHashMap<>();

    static {
        register("moon", "unbound:moon", DEFAULT_BAND);
        register("mars", "unbound:mars", DEFAULT_BAND);
        register("venus", "unbound:venus", DEFAULT_BAND);
        register("mercury", "unbound:mercury", DEFAULT_BAND);
        register("ceres", "unbound:ceres", DEFAULT_BAND);
        register("jupiter", "unbound:jupiter", DEFAULT_BAND);
        register("io", "unbound:io", DEFAULT_BAND);
        register("europa", "unbound:europa", DEFAULT_BAND);
        register("saturn", "unbound:saturn", DEFAULT_BAND);
        register("enceladus", "unbound:enceladus", DEFAULT_BAND);
        register("titan", "unbound:titan", DEFAULT_BAND);
        register("uranus", "unbound:uranus", DEFAULT_BAND);
        register("miranda", "unbound:miranda", DEFAULT_BAND);
        register("neptune", "unbound:neptune", DEFAULT_BAND);
        register("triton", "unbound:triton", DEFAULT_BAND);
        register("pluto", "unbound:pluto", DEFAULT_BAND);
        register("charon", "unbound:charon", DEFAULT_BAND);
        register("hub", "minecraft:overworld", DEFAULT_BAND);
    }

    private static void register(String id, String dim, int bandHalf) {
        PLANETS.put(id, new Planet(id, ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(dim)), bandHalf));
    }

    /** 按注册名取星球；不存在返回 null。 */
    public static Planet get(String id) {
        return id == null ? null : PLANETS.get(id);
    }

    public static List<String> ids() {
        return new ArrayList<>(PLANETS.keySet());
    }

    /** 球面经纬度 → 目标维度平面坐标（x, z）。 */
    public static int[] landingXZ(double lonDeg, double latDeg, int bandHalf) {
        int half = bandHalf <= 0 ? DEFAULT_BAND : bandHalf;
        int x = Mth.floor(Mth.clamp(lonDeg / 180.0, -1.0, 1.0) * half);
        int z = Mth.floor(Mth.clamp(latDeg / 90.0, -1.0, 1.0) * half);
        return new int[]{x, z};
    }

    /**
     * 在目标维度求一个安全落点（会同步加载/生成落点所在区块）。
     *
     * <p>先在 (x, z) 找，若该列是流体/空气（海面、虚空）则按 8 格环向外扩到 24 格找第一块
     * 干燥实心地面；都不行就退回原点列的高度图顶部 + 余量。</p>
     */
    public static BlockPos safeSurface(ServerLevel level, int x, int z) {
        for (int r = 0; r <= 24; r += 8) {
            int step = r == 0 ? 8 : r;
            for (int dx = -r; dx <= r; dx += step) {
                for (int dz = -r; dz <= r; dz += step) {
                    int px = x + dx;
                    int pz = z + dz;
                    ensureLoaded(level, px, pz);
                    int h = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, px, pz);
                    BlockPos ground = new BlockPos(px, h - 1, pz);
                    BlockState state = level.getBlockState(ground);
                    if (!state.isAir() && state.getFluidState().isEmpty()) {
                        return new BlockPos(px, h + LANDING_MARGIN, pz);
                    }
                }
            }
        }
        ensureLoaded(level, x, z);
        int h = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        return new BlockPos(x, h + LANDING_MARGIN, z);
    }

    /** 同步确保 (x, z) 所在区块生成到 FULL（黑屏遮罩期间做，玩家看不到卡顿）。 */
    public static void ensureLoaded(ServerLevel level, int x, int z) {
        level.getChunk(x >> 4, z >> 4, ChunkStatus.FULL, true);
    }
}
