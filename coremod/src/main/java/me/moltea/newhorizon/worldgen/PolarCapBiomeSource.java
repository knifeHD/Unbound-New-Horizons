package me.moltea.newhorizon.worldgen;

import java.util.stream.Stream;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;

/**
 * 火星极冠巨型群系源：非周期、南北各一个，内部嵌 4 类子群系。
 *
 * <pre>
 *   北冠 (0, +100000) / 南冠 (0, -100000)，半径 50000（直径 10W）
 *   内边界距原点 4W ~ 6W 格（PolarCapField.wobble ±1W），穿过 10W 直径才回到正常火星
 *   群系判定与 {@link PolarCapTerrain} 共用 {@link PolarCapField}，逐格对齐
 *
 *   极冠本体 snow_biome：平坦宽阔、带山坡起伏的雪地
 *   内部子群系：glacier 冻土冰川（超高落差）/ spiral 极地层状沉积・螺旋凹谷
 *              / tongue 中纬度冰川・冰舌 / polygon 永久冻土・热收缩巨型多边形
 * </pre>
 *
 * <p>外圈原版 {@code multi_noise} 整个作为 {@code base} 套进来，
 * 所以正常火星区域的群系分布与原版逐格一致，不改动任何原有群系。
 */
public class PolarCapBiomeSource extends BiomeSource {

    public static final MapCodec<PolarCapBiomeSource> DATA_CODEC = RecordCodecBuilder.mapCodec(inst -> inst.group(
            BiomeSource.CODEC.fieldOf("base").forGetter(PolarCapBiomeSource::base),
            Biome.CODEC.fieldOf("snow_biome").forGetter(PolarCapBiomeSource::snowBiome),
            Biome.CODEC.fieldOf("glacier_biome").forGetter(PolarCapBiomeSource::glacierBiome),
            Biome.CODEC.fieldOf("spiral_biome").forGetter(PolarCapBiomeSource::spiralBiome),
            Biome.CODEC.fieldOf("tongue_biome").forGetter(PolarCapBiomeSource::tongueBiome),
            Biome.CODEC.fieldOf("polygon_biome").forGetter(PolarCapBiomeSource::polygonBiome)
    ).apply(inst, PolarCapBiomeSource::new));

    private final BiomeSource base;
    private final Holder<Biome> snowBiome;
    private final Holder<Biome> glacierBiome;
    private final Holder<Biome> spiralBiome;
    private final Holder<Biome> tongueBiome;
    private final Holder<Biome> polygonBiome;

    public PolarCapBiomeSource(BiomeSource base, Holder<Biome> snowBiome, Holder<Biome> glacierBiome,
                               Holder<Biome> spiralBiome, Holder<Biome> tongueBiome, Holder<Biome> polygonBiome) {
        this.base = base;
        this.snowBiome = snowBiome;
        this.glacierBiome = glacierBiome;
        this.spiralBiome = spiralBiome;
        this.tongueBiome = tongueBiome;
        this.polygonBiome = polygonBiome;
    }

    public BiomeSource base() {
        return base;
    }

    public Holder<Biome> snowBiome() {
        return snowBiome;
    }

    public Holder<Biome> glacierBiome() {
        return glacierBiome;
    }

    public Holder<Biome> spiralBiome() {
        return spiralBiome;
    }

    public Holder<Biome> tongueBiome() {
        return tongueBiome;
    }

    public Holder<Biome> polygonBiome() {
        return polygonBiome;
    }

    @Override
    protected MapCodec<? extends BiomeSource> codec() {
        return DATA_CODEC;
    }

    @Override
    protected Stream<Holder<Biome>> collectPossibleBiomes() {
        return Stream.concat(base.possibleBiomes().stream(),
                Stream.of(snowBiome, glacierBiome, spiralBiome, tongueBiome, polygonBiome));
    }

    @Override
    public Holder<Biome> getNoiseBiome(int quartX, int quartY, int quartZ, Climate.Sampler sampler) {
        switch (PolarCapField.subBiome(quartX << 2, quartZ << 2)) {
            case PolarCapField.CAP_SNOW:
                return snowBiome;
            case PolarCapField.CAP_GLACIER:
                return glacierBiome;
            case PolarCapField.CAP_SPIRAL:
                return spiralBiome;
            case PolarCapField.CAP_TONGUE:
                return tongueBiome;
            case PolarCapField.CAP_POLYGON:
                return polygonBiome;
            default:
                return base.getNoiseBiome(quartX, quartY, quartZ, sampler);
        }
    }
}
