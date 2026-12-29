package me.moltea.newhorizon.worldgen;

import com.mojang.serialization.MapCodec;

import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;

/**
 * 奥林匹斯山绝对地表高度场（单位：格），在 {@code unbound:mars/surface} 最外层取 max：
 * <pre>
 *   surface'' = max(surface + polar_cap_terrain + mars_geo_terrain, new_horizoncore:olympus_terrain)
 * </pre>
 *
 * <p>山体外返回 0，不影响任何原生地表；山体内给出绝对目标高度，
 * 山顶最高点恰为 y=319（MC 方块上限），外缘平滑归零，与原生地形连续衔接。
 */
public final class OlympusTerrain implements DensityFunction.SimpleFunction {

    public static final MapCodec<OlympusTerrain> DATA_CODEC = MapCodec.unit(OlympusTerrain::new);

    private static final KeyDispatchDataCodec<OlympusTerrain> KEY_CODEC = KeyDispatchDataCodec.of(DATA_CODEC);

    public OlympusTerrain() {
    }

    @Override
    public double compute(FunctionContext ctx) {
        return OlympusField.surfaceY(ctx.blockX(), ctx.blockZ());
    }

    @Override
    public double minValue() {
        return 0.0;
    }

    @Override
    public double maxValue() {
        return OlympusField.SUMMIT_Y;
    }

    @Override
    public KeyDispatchDataCodec<? extends DensityFunction> codec() {
        return KEY_CODEC;
    }
}
