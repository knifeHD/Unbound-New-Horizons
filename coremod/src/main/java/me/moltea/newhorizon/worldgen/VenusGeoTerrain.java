package me.moltea.newhorizon.worldgen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;

/**
 * 金星真实地貌地形抬升项（单位：格），写进 {@code unbound:venus/surface}。
 * 与 {@link VenusGeoBiomeSource} 共用 {@link VenusGeoField}，逐格连续混合。
 */
public final class VenusGeoTerrain implements DensityFunction.SimpleFunction {

    public static final MapCodec<VenusGeoTerrain> DATA_CODEC = RecordCodecBuilder.mapCodec(inst -> inst.group(
            Codec.DOUBLE.fieldOf("amplitude").orElse(1.0).forGetter(VenusGeoTerrain::amplitude)
    ).apply(inst, VenusGeoTerrain::new));

    private static final KeyDispatchDataCodec<VenusGeoTerrain> KEY_CODEC = KeyDispatchDataCodec.of(DATA_CODEC);
    private final double amplitude;

    public VenusGeoTerrain(double amplitude) {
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
        return amplitude * VenusGeoField.deltaAt(ctx.blockX(), ctx.blockZ());
    }

    @Override
    public double minValue() {
        return -48.0 * amplitude;
    }

    @Override
    public double maxValue() {
        return 56.0 * amplitude;
    }

    @Override
    public KeyDispatchDataCodec<? extends DensityFunction> codec() {
        return KEY_CODEC;
    }
}
