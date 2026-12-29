package me.moltea.newhorizon.worldgen;

import com.mojang.serialization.MapCodec;

import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;

/** 麦克斯韦山脉 + 拉克希米高原绝对地表高度场，在 venus/surface 最外层取 max。 */
public final class MaxwellTerrain implements DensityFunction.SimpleFunction {

    public static final MapCodec<MaxwellTerrain> DATA_CODEC = MapCodec.unit(MaxwellTerrain::new);
    private static final KeyDispatchDataCodec<MaxwellTerrain> KEY_CODEC = KeyDispatchDataCodec.of(DATA_CODEC);

    public MaxwellTerrain() {
    }

    @Override
    public double compute(FunctionContext ctx) {
        return MaxwellField.surfaceY(ctx.blockX(), ctx.blockZ());
    }

    @Override
    public double minValue() {
        return 0.0;
    }

    @Override
    public double maxValue() {
        return MaxwellField.SUMMIT_Y;
    }

    @Override
    public KeyDispatchDataCodec<? extends DensityFunction> codec() {
        return KEY_CODEC;
    }
}
