package me.moltea.newhorizon.worldgen;

import java.util.Arrays;
import java.util.Optional;
import java.util.stream.Stream;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;

/**
 * 火星地貌群系源：在 {@code base}（极冠群系源 → 原版 multi_noise）之上叠加
 * 13 类真实火星地貌群系，由 {@link MarsGeoField} 的连续势场逐格判定。
 *
 * <p>非胜出区域一律回落到 {@code base}，因此任意两个新群系之间必存在
 * 原版平原/沙丘/峡谷缓冲带，不会出现群系硬拼。
 * 与 {@link MarsGeoTerrain} 共用同一个 {@link MarsGeoField}，群系与地形逐格对齐。
 */
public class MarsGeoBiomeSource extends BiomeSource {

    public static final MapCodec<MarsGeoBiomeSource> DATA_CODEC = RecordCodecBuilder.mapCodec(inst -> inst.group(
            BiomeSource.CODEC.fieldOf("base").forGetter(MarsGeoBiomeSource::base),
            Biome.CODEC.fieldOf("impact_basin_biome").forGetter(s -> s.biomes[1]),
            Biome.CODEC.fieldOf("lava_plain_biome").forGetter(s -> s.biomes[2]),
            Biome.CODEC.fieldOf("caldera_biome").forGetter(s -> s.biomes[3]),
            Biome.CODEC.fieldOf("dry_valley_biome").forGetter(s -> s.biomes[4]),
            Biome.CODEC.fieldOf("outflow_biome").forGetter(s -> s.biomes[5]),
            Biome.CODEC.fieldOf("delta_biome").forGetter(s -> s.biomes[6]),
            Biome.CODEC.fieldOf("paleo_shore_biome").forGetter(s -> s.biomes[7]),
            Biome.CODEC.fieldOf("lakebed_biome").forGetter(s -> s.biomes[8]),
            Biome.CODEC.fieldOf("yardang_biome").forGetter(s -> s.biomes[9]),
            Biome.CODEC.fieldOf("gravel_desert_biome").forGetter(s -> s.biomes[10]),
            Biome.CODEC.fieldOf("chaos_biome").forGetter(s -> s.biomes[11]),
            Biome.CODEC.fieldOf("landslide_biome").forGetter(s -> s.biomes[12]),
            Biome.CODEC.fieldOf("mesa_biome").forGetter(s -> s.biomes[13]),
            Biome.CODEC.lenientOptionalFieldOf("olympus_biome").forGetter(s -> Optional.ofNullable(s.olympusBiome))
    ).apply(inst, (base, b1, b2, b3, b4, b5, b6, b7, b8, b9, b10, b11, b12, b13, olympus) ->
            new MarsGeoBiomeSource(base, b1, b2, b3, b4, b5, b6, b7, b8, b9, b10, b11, b12, b13,
                    olympus.orElse(null))));

    private final BiomeSource base;
    private final Holder<Biome>[] biomes;
    private final Holder<Biome> olympusBiome;

    @SuppressWarnings("unchecked")
    public MarsGeoBiomeSource(BiomeSource base,
                              Holder<Biome> b1, Holder<Biome> b2, Holder<Biome> b3, Holder<Biome> b4,
                              Holder<Biome> b5, Holder<Biome> b6, Holder<Biome> b7, Holder<Biome> b8,
                              Holder<Biome> b9, Holder<Biome> b10, Holder<Biome> b11, Holder<Biome> b12,
                              Holder<Biome> b13, Holder<Biome> olympusBiome) {
        this.base = base;
        this.biomes = new Holder[MarsGeoField.N];
        this.biomes[1] = b1; this.biomes[2] = b2; this.biomes[3] = b3; this.biomes[4] = b4;
        this.biomes[5] = b5; this.biomes[6] = b6; this.biomes[7] = b7; this.biomes[8] = b8;
        this.biomes[9] = b9; this.biomes[10] = b10; this.biomes[11] = b11; this.biomes[12] = b12;
        this.biomes[13] = b13;
        this.olympusBiome = olympusBiome;
    }

    public BiomeSource base() {
        return base;
    }

    @Override
    protected MapCodec<? extends BiomeSource> codec() {
        return DATA_CODEC;
    }

    @Override
    protected Stream<Holder<Biome>> collectPossibleBiomes() {
        Stream<Holder<Biome>> s = Stream.concat(base.possibleBiomes().stream(),
                Arrays.stream(biomes, 1, MarsGeoField.N));
        return olympusBiome == null ? s : Stream.concat(s, Stream.of(olympusBiome));
    }

    @Override
    public Holder<Biome> getNoiseBiome(int quartX, int quartY, int quartZ, Climate.Sampler sampler) {
        int bx = quartX << 2;
        int bz = quartZ << 2;
        if (olympusBiome != null && OlympusField.isBiome(bx, bz)) {
            return olympusBiome;
        }
        int idx = MarsGeoField.biomeAt(bx, bz);
        if (idx > 0) {
            return biomes[idx];
        }
        return base.getNoiseBiome(quartX, quartY, quartZ, sampler);
    }
}
