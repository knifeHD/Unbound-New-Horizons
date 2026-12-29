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
 * 金星真实地貌群系源：在 base（原版 multi_noise 的 3 群系）之上叠加
 * 10 类 Magellan 地貌、活/死火山与 {@link MaxwellField} 标志性单体，逐格对齐。
 *
 * <p>势不占优时回落到原版基底，保证任意两个新群系之间有宽阔过渡带。
 */
public class VenusGeoBiomeSource extends BiomeSource {

    public static final MapCodec<VenusGeoBiomeSource> DATA_CODEC = RecordCodecBuilder.mapCodec(inst -> inst.group(
            BiomeSource.CODEC.fieldOf("base").forGetter(VenusGeoBiomeSource::base),
            Biome.CODEC.fieldOf("corona_biome").forGetter(s -> s.biomes[1]),
            Biome.CODEC.fieldOf("arachnoid_biome").forGetter(s -> s.biomes[2]),
            Biome.CODEC.fieldOf("nova_biome").forGetter(s -> s.biomes[3]),
            Biome.CODEC.fieldOf("pancake_biome").forGetter(s -> s.biomes[4]),
            Biome.CODEC.fieldOf("scalloped_biome").forGetter(s -> s.biomes[5]),
            Biome.CODEC.fieldOf("chasma_biome").forGetter(s -> s.biomes[6]),
            Biome.CODEC.fieldOf("canali_biome").forGetter(s -> s.biomes[7]),
            Biome.CODEC.fieldOf("shield_field_biome").forGetter(s -> s.biomes[8]),
            Biome.CODEC.fieldOf("crater_biome").forGetter(s -> s.biomes[9]),
            Biome.CODEC.fieldOf("highlands_biome").forGetter(s -> s.biomes[10]),
            Biome.CODEC.lenientOptionalFieldOf("maxwell_biome").forGetter(s -> Optional.ofNullable(s.maxwellBiome)),
            Biome.CODEC.lenientOptionalFieldOf("active_volcano_biome").forGetter(s -> Optional.ofNullable(s.activeVolcanoBiome)),
            Biome.CODEC.lenientOptionalFieldOf("extinct_volcano_biome").forGetter(s -> Optional.ofNullable(s.extinctVolcanoBiome))
    ).apply(inst, (base, b1, b2, b3, b4, b5, b6, b7, b8, b9, b10, maxwell, activeVolc, extinctVolc) ->
            new VenusGeoBiomeSource(base, b1, b2, b3, b4, b5, b6, b7, b8, b9, b10,
                    maxwell.orElse(null), activeVolc.orElse(null), extinctVolc.orElse(null))));

    private final BiomeSource base;
    private final Holder<Biome>[] biomes;
    private final Holder<Biome> maxwellBiome;
    private final Holder<Biome> activeVolcanoBiome;
    private final Holder<Biome> extinctVolcanoBiome;

    @SuppressWarnings("unchecked")
    public VenusGeoBiomeSource(BiomeSource base,
                               Holder<Biome> b1, Holder<Biome> b2, Holder<Biome> b3, Holder<Biome> b4,
                               Holder<Biome> b5, Holder<Biome> b6, Holder<Biome> b7, Holder<Biome> b8,
                               Holder<Biome> b9, Holder<Biome> b10, Holder<Biome> maxwellBiome,
                               Holder<Biome> activeVolcanoBiome, Holder<Biome> extinctVolcanoBiome) {
        this.base = base;
        this.biomes = new Holder[VenusGeoField.N];
        this.biomes[1] = b1; this.biomes[2] = b2; this.biomes[3] = b3; this.biomes[4] = b4;
        this.biomes[5] = b5; this.biomes[6] = b6; this.biomes[7] = b7; this.biomes[8] = b8;
        this.biomes[9] = b9; this.biomes[10] = b10;
        this.maxwellBiome = maxwellBiome;
        this.activeVolcanoBiome = activeVolcanoBiome;
        this.extinctVolcanoBiome = extinctVolcanoBiome;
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
                Arrays.stream(biomes, 1, VenusGeoField.N));
        if (maxwellBiome != null) {
            s = Stream.concat(s, Stream.of(maxwellBiome));
        }
        if (activeVolcanoBiome != null) {
            s = Stream.concat(s, Stream.of(activeVolcanoBiome));
        }
        if (extinctVolcanoBiome != null) {
            s = Stream.concat(s, Stream.of(extinctVolcanoBiome));
        }
        return s;
    }

    @Override
    public Holder<Biome> getNoiseBiome(int quartX, int quartY, int quartZ, Climate.Sampler sampler) {
        int bx = quartX << 2;
        int bz = quartZ << 2;
        if (maxwellBiome != null && MaxwellField.isBiome(bx, bz)) {
            return maxwellBiome;
        }
        int volc = VenusVolcanoField.biomeAt(bx, bz);
        if (volc == 12 && activeVolcanoBiome != null) {
            return activeVolcanoBiome;
        }
        if (volc == 13 && extinctVolcanoBiome != null) {
            return extinctVolcanoBiome;
        }
        int idx = VenusGeoField.biomeAt(bx, bz);
        if (idx > 0) {
            return biomes[idx];
        }
        return base.getNoiseBiome(quartX, quartY, quartZ, sampler);
    }
}
