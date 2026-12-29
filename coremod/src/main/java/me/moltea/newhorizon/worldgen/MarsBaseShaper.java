package me.moltea.newhorizon.worldgen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;

/**
 * 压平火星原版高频锯齿基底，让极冠雪地/冰川与 13 类地貌真正显现。
 *
 * <p>只在极冠圆盘与地貌域内把原版高度向缓慢起伏的基准插值，
 * 其余原版火星区域原样返回，老存档已生成区块完全不受影响。
 */
public final class MarsBaseShaper implements DensityFunction.SimpleFunction {

    public static final MapCodec<MarsBaseShaper> DATA_CODEC = RecordCodecBuilder.mapCodec(inst -> inst.group(
            DensityFunction.HOLDER_HELPER_CODEC.fieldOf("argument").forGetter(s -> s.argument),
            Codec.DOUBLE.fieldOf("flatten").orElse(0.92).forGetter(s -> s.flatten)
    ).apply(inst, MarsBaseShaper::new));

    private static final KeyDispatchDataCodec<MarsBaseShaper> KEY_CODEC = KeyDispatchDataCodec.of(DATA_CODEC);

    private final DensityFunction argument;
    private final double flatten;

    public MarsBaseShaper(DensityFunction argument, double flatten) {
        this.argument = argument;
        this.flatten = flatten;
    }

    @Override
    public double compute(FunctionContext ctx) {
        double base = argument.compute(ctx);
        int bx = ctx.blockX();
        int bz = ctx.blockZ();
        double wCap = PolarCapField.capWeight(bx, bz);
        double wGeo = MarsGeoField.geoStrength(bx, bz);
        double w = Math.max(wCap, wGeo);
        if (w <= 1.0e-4) {
            return base;
        }
        // 缓慢起伏的平滑基准，绝不产生原版 abs(dunes) 那种 V 形尖刺
        double ref = 96.0 + 11.0 * PolarCapField.vnoise(bx / 6000.0, bz / 6000.0, 777)
                + 4.0 * PolarCapField.vnoise(bx / 2200.0, bz / 2200.0, 778);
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
