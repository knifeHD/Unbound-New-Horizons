package me.moltea.newhorizon.worldgen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;

/**
 * 火星南北极冠的地形抬升项（单位：格），写进 {@code unbound:mars/surface}：
 * <pre>
 *   surface' = surface + new_horizoncore:polar_cap_terrain
 * </pre>
 *
 * <p>与 {@link PolarCapBiomeSource} 共用 {@link PolarCapField} 的连续势函数：
 * 4 类子群系按权重连续混合高度，再乘圆盘边界权重，任意两群系交界处
 * 高度逐格平滑过渡，不出现断崖或硬拼。
 *
 * <ul>
 *   <li>冻土冰川：核心冰穹抬升 ~198 格，势窗约 2100 格陡升，超高落差</li>
 *   <li>极地层状沉积／螺旋凹谷：4 级阶地 + 3 臂螺旋深槽，落差 60~70 格</li>
 *   <li>中纬度冰川／冰舌：10 条舌状冰体，末端 1600 格陡坎</li>
 *   <li>永久冻土／巨型多边形：2400 格级 Voronoi 裂缝下切 16 格</li>
 * </ul>
 *
 * <p>总抬升由 {@code max_lift} 软膝饱和（默认 215 格），防止顶穿 y=320。
 */
public final class PolarCapTerrain implements DensityFunction.SimpleFunction {

    public static final MapCodec<PolarCapTerrain> DATA_CODEC = RecordCodecBuilder.mapCodec(inst -> inst.group(
            Codec.DOUBLE.fieldOf("max_lift").orElse(215.0).forGetter(PolarCapTerrain::maxLift)
    ).apply(inst, PolarCapTerrain::new));

    private static final KeyDispatchDataCodec<PolarCapTerrain> KEY_CODEC = KeyDispatchDataCodec.of(DATA_CODEC);

    private final double maxLift;

    public PolarCapTerrain(double maxLift) {
        if (maxLift < 40.0 || maxLift > 260.0) {
            throw new IllegalArgumentException("max_lift 必须在 40~260 之间");
        }
        this.maxLift = maxLift;
    }

    public double maxLift() {
        return maxLift;
    }

    @Override
    public double compute(FunctionContext ctx) {
        int bx = ctx.blockX();
        int bz = ctx.blockZ();
        double w = PolarCapField.capWeight(bx, bz);
        if (w <= 1.0e-4) {
            return 0.0;
        }
        return softSat(w * PolarCapField.terrainDelta(bx, bz), maxLift);
    }

    /** 软膝饱和：maxLift * 0.8 以内线性，超出指数逼近上限。 */
    private static double softSat(double v, double cap) {
        double knee = cap * 0.8;
        if (v <= knee) {
            return v;
        }
        double room = cap - knee;
        return knee + room * (1.0 - Math.exp(-(v - knee) / room));
    }

    @Override
    public double minValue() {
        return 0.0;
    }

    @Override
    public double maxValue() {
        return maxLift;
    }

    @Override
    public KeyDispatchDataCodec<? extends DensityFunction> codec() {
        return KEY_CODEC;
    }
}
