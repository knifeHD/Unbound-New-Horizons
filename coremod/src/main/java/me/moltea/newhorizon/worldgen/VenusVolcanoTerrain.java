package me.moltea.newhorizon.worldgen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;

/**
 * 金星活/死火山连续地形抬升项（单位：格），写进 {@code unbound:venus/surface}。
 * 与 {@link VenusVolcanoField} 共享确定性格点，外缘平滑归零。
 */
public final class VenusVolcanoTerrain implements DensityFunction.SimpleFunction {

    public static final MapCodec<VenusVolcanoTerrain> DATA_CODEC = RecordCodecBuilder.mapCodec(inst -> inst.group(
            Codec.DOUBLE.fieldOf("amplitude").orElse(1.0).forGetter(VenusVolcanoTerrain::amplitude)
    ).apply(inst, VenusVolcanoTerrain::new));

    private static final KeyDispatchDataCodec<VenusVolcanoTerrain> KEY_CODEC = KeyDispatchDataCodec.of(DATA_CODEC);
    private final double amplitude;

    public VenusVolcanoTerrain(double amplitude) {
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
        return amplitude * VenusVolcanoField.terrainDelta(ctx.blockX(), ctx.blockZ());
    }

    @Override
    public double minValue() {
        return -30.0 * amplitude;
    }

    @Override
    public double maxValue() {
        return 42.0 * amplitude;
    }

    @Override
    public KeyDispatchDataCodec<? extends DensityFunction> codec() {
        return KEY_CODEC;
    }
}
