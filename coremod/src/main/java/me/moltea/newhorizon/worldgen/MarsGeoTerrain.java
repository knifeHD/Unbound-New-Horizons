package me.moltea.newhorizon.worldgen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;

/**
 * 火星真实地貌地形抬升项（单位：格），写进 {@code unbound:mars/surface}：
 * <pre>
 *   surface' = surface + new_horizoncore:polar_cap_terrain + new_horizoncore:mars_geo_terrain
 * </pre>
 *
 * <p>与 {@link MarsGeoBiomeSource} 共用 {@link MarsGeoField}：13 类地貌按连续势
 * 加权混合高度，边界处高度已渐变到位（无断崖），总幅值软限幅在 ±58 格，
 * 保证地表高于地下矿洞顶（y≤26），不破坏地形。
 */
public final class MarsGeoTerrain implements DensityFunction.SimpleFunction {

    public static final MapCodec<MarsGeoTerrain> DATA_CODEC = RecordCodecBuilder.mapCodec(inst -> inst.group(
            Codec.DOUBLE.fieldOf("amplitude").orElse(1.0).forGetter(MarsGeoTerrain::amplitude)
    ).apply(inst, MarsGeoTerrain::new));

    private static final KeyDispatchDataCodec<MarsGeoTerrain> KEY_CODEC = KeyDispatchDataCodec.of(DATA_CODEC);

    private final double amplitude;

    public MarsGeoTerrain(double amplitude) {
        if (amplitude < 0.0 || amplitude > 2.0) {
            throw new IllegalArgumentException("amplitude 必须在 0~2 之间");
        }
        this.amplitude = amplitude;
    }

    public double amplitude() {
        return amplitude;
    }

    @Override
    public double compute(FunctionContext ctx) {
        return amplitude * MarsGeoField.deltaAt(ctx.blockX(), ctx.blockZ());
    }

    @Override
    public double minValue() {
        return -58.0 * amplitude;
    }

    @Override
    public double maxValue() {
        return 58.0 * amplitude;
    }

    @Override
    public KeyDispatchDataCodec<? extends DensityFunction> codec() {
        return KEY_CODEC;
    }
}
