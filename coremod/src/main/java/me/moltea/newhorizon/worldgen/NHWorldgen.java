package me.moltea.newhorizon.worldgen;

import com.mojang.serialization.MapCodec;

import me.moltea.newhorizon.NewHorizonCore;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 世界生成扩展点注册。
 *
 * <p>两个自定义 codec：
 * <ul>
 *   <li>{@code new_horizoncore:radial_rings} —— {@link RingedBiomeSource}，月球环形群系源</li>
 *   <li>{@code new_horizoncore:polar_cap_biome_source} —— {@link PolarCapBiomeSource}，火星南北极冠巨型群系源</li>
 *   <li>{@code new_horizoncore:ring_terrain} —— {@link RingTerrain}，冰陷带大落差 + 巨坑带挖坑</li>
 *   <li>{@code new_horizoncore:basin_cap} —— {@link BasinCap}，巨坑带底面绝对高度（min 上限）</li>
 *   <li>{@code new_horizoncore:polar_cap_terrain} —— {@link PolarCapTerrain}，极冠冰川/螺旋凹谷/冰舌/多边形地形</li>
 *   <li>{@code new_horizoncore:mars_geo_biome_source} —— {@link MarsGeoBiomeSource}，火星 13 类真实地貌群系源</li>
 *   <li>{@code new_horizoncore:mars_geo_terrain} —— {@link MarsGeoTerrain}，撞击盆地/熔岩平原/河道/三角洲/雅丹等连续地形</li>
 *   <li>{@code new_horizoncore:olympus_terrain} —— {@link OlympusTerrain}，奥林匹斯山绝对地表高度（山顶 y=319）</li>
 *   <li>{@code new_horizoncore:mars_base_shaper} —— {@link MarsBaseShaper}，极冠与地貌域压平原版高频锯齿基底</li>
 *   <li>{@code new_horizoncore:venus_geo_biome_source} —— {@link VenusGeoBiomeSource}，金星 10 类 Magellan 地貌群系源</li>
 *   <li>{@code new_horizoncore:venus_geo_terrain} —— {@link VenusGeoTerrain}，冕/裂谷/穹丘/撞击坑连续地形</li>
 *   <li>{@code new_horizoncore:venus_base_shaper} —— {@link VenusBaseShaper}，金星地貌域压平基底</li>
 *   <li>{@code new_horizoncore:maxwell_terrain} —— {@link MaxwellTerrain}，麦克斯韦山脉与拉克希米高原绝对高度</li>
 *   <li>{@code new_horizoncore:venus_volcano_terrain} —— {@link VenusVolcanoTerrain}，活/死火山盾坡与火山口连续地形</li>
 * </ul>
 *
 * <p>注册失败（codec 写错 / id 冲突）会让对应的 datapack json 解析报错，
 * 严重时直接导致月球/火星维度加载失败、世界进不去。改这里之前务必备份
 * {@code kubejs/data/unbound/dimension/moon.json} 与 {@code mars.json}。
 */
public final class NHWorldgen {

    public static final DeferredRegister<MapCodec<? extends BiomeSource>> BIOME_SOURCES =
            DeferredRegister.create(Registries.BIOME_SOURCE, NewHorizonCore.MODID);

    public static final DeferredRegister<MapCodec<? extends DensityFunction>> DENSITY_FUNCTION_TYPES =
            DeferredRegister.create(Registries.DENSITY_FUNCTION_TYPE, NewHorizonCore.MODID);

    private NHWorldgen() {
    }

    public static void register(IEventBus modBus) {
        BIOME_SOURCES.register("radial_rings", () -> RingedBiomeSource.DATA_CODEC);
        BIOME_SOURCES.register("polar_cap_biome_source", () -> PolarCapBiomeSource.DATA_CODEC);
        BIOME_SOURCES.register("mars_geo_biome_source", () -> MarsGeoBiomeSource.DATA_CODEC);
        BIOME_SOURCES.register("venus_geo_biome_source", () -> VenusGeoBiomeSource.DATA_CODEC);
        DENSITY_FUNCTION_TYPES.register("ring_terrain", () -> RingTerrain.DATA_CODEC);
        DENSITY_FUNCTION_TYPES.register("ice_mask", () -> IceMask.DATA_CODEC);
        DENSITY_FUNCTION_TYPES.register("basin_cap", () -> BasinCap.DATA_CODEC);
        DENSITY_FUNCTION_TYPES.register("polar_cap_terrain", () -> PolarCapTerrain.DATA_CODEC);
        DENSITY_FUNCTION_TYPES.register("mars_geo_terrain", () -> MarsGeoTerrain.DATA_CODEC);
        DENSITY_FUNCTION_TYPES.register("olympus_terrain", () -> OlympusTerrain.DATA_CODEC);
        DENSITY_FUNCTION_TYPES.register("mars_base_shaper", () -> MarsBaseShaper.DATA_CODEC);
        DENSITY_FUNCTION_TYPES.register("venus_geo_terrain", () -> VenusGeoTerrain.DATA_CODEC);
        DENSITY_FUNCTION_TYPES.register("venus_base_shaper", () -> VenusBaseShaper.DATA_CODEC);
        DENSITY_FUNCTION_TYPES.register("maxwell_terrain", () -> MaxwellTerrain.DATA_CODEC);
        DENSITY_FUNCTION_TYPES.register("venus_volcano_terrain", () -> VenusVolcanoTerrain.DATA_CODEC);
        BIOME_SOURCES.register(modBus);
        DENSITY_FUNCTION_TYPES.register(modBus);
        NewHorizonCore.LOG.info("[worldgen] 已注册 radial_rings / polar_cap_biome_source / mars_geo_biome_source / venus_geo_biome_source / ring_terrain / basin_cap / ice_mask / polar_cap_terrain / mars_geo_terrain / olympus_terrain / mars_base_shaper / venus_geo_terrain / venus_base_shaper / maxwell_terrain");
    }
}
