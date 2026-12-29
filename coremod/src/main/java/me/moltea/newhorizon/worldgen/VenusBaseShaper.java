package me.moltea.newhorizon.worldgen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;

/**
 * 压平金星原版高频锯齿基底（abs(ridges)*30 等），让冕、裂谷、煎饼穹丘、
 * 撞击坑等真实地貌显现；原版区域与老存档已生成区块完全不受影响。
 */
public final class VenusBaseShaper implements DensityFunction.SimpleFunction {

    public static final MapCodec<VenusBaseShaper> DATA_CODEC = RecordCodecBuilder.mapCodec(inst -> inst.group(
            DensityFunction.HOLDER_HELPER_CODEC.fieldOf("argument").forGetter(s -> s.argument),
            Codec.DOUBLE.fieldOf("flatten").orElse(0.92).forGetter(s -> s.flatten)
    ).apply(inst, VenusBaseShaper::new));

    private static final KeyDispatchDataCodec<VenusBaseShaper> KEY_CODEC = KeyDispatchDataCodec.of(DATA_CODEC);
    private final DensityFunction argument;
    private final double flatten;

    public VenusBaseShaper(DensityFunction argument, double flatten) {
        this.argument = argument;
        this.flatten = flatten;
    }

    @Override
    public double compute(FunctionContext ctx) {
        double base = argument.compute(ctx);
        int bx = ctx.blockX(), bz = ctx.blockZ();
        double w = Math.max(VenusGeoField.geoStrength(bx, bz), MaxwellField.capWeight(bx, bz));
        if (w <= 1.0e-4) {
            return base;
        }
        double ref = 90.0 + 12.0 * VenusGeoField.vnoise(bx / 6000.0, bz / 6000.0, 777)
                + 5.0 * VenusGeoField.vnoise(bx / 2200.0, bz / 2200.0, 778);
        return base + (ref - base) * (flatten * 0.8 * w);
    }

    @Override
    public double minValue() {
        return argument.minValue();
    }

    @Override
    public double maxValue() {
        return argument.maxValue();
    }

    @Override
    public KeyDispatchDataCodec<? extends DensityFunction> codec() {
        return KEY_CODEC;
    }
}
