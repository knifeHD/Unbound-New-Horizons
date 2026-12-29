package me.moltea.newhorizon.worldgen;

import com.abyssia.worldgen.LayeredBiomeSource;
import com.abyssia.worldgen.OceanChunkGenerator;
import com.terraformersmc.biolith.impl.biome.InterfaceBiomeSource;

import me.moltea.newhorizon.NewHorizonCore;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.dimension.LevelStem;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;

/**
 * 让 Biolith（No Man's Land 等模组的群系注入框架）的 overworld 群系能在
 * Abyssia 的 {@code abyssia:layered} 群系源下生成，同时保证老存档绝对兼容。
 *
 * <p>根因（与原先 TerraBlender 的问题同源）：
 * <ol>
 *   <li>Biolith 的 {@code MixinMultiNoiseBiomeSource} 只拦截 4 参版
 *       {@code getNoiseBiome(int,int,int,Climate.Sampler)}；而
 *       {@link LayeredBiomeSource#getNoiseBiome(int,int,int,Climate.Sampler)}
 *       对 {@code upper} 调用的是 1 参版 {@code getNoiseBiome(Climate.TargetPoint)}，
 *       绕过 Biolith 的注入。=> 由 {@code LayeredBiomeSourceBiolithMixin} 重定向到 4 参版。</li>
 *   <li>Biolith 的 {@code MixinDimensionOptions} 只把 DimensionType 写到
 *       {@code generator.getBiomeSource()}，即 {@link LayeredBiomeSource} 本身；
 *       内层的 {@code upper} 仍标记为 {@code DIMENSION_TYPE_UNDEFINED}，
 *       于是 {@code biolith$getBiome} 走不到 {@code BiomeCoordinator.OVERWORLD.getReplacement(...)}，
 *       {@code biolith$injectEntries} 也不会写入 overworld 替换群系条目。
 *       => 本桥接把 {@code upper} 的维度类型同步为 overworld 并刷新条目。</li>
 * </ol>
 *
 * <p>老存档兼容性保证（硬约束）：
 * <ul>
 *   <li>不改任何 codec、注册表名、维度 JSON、noise_settings、level.dat 或区块 NBT 结构；</li>
 *   <li>lower（Abyssia 深渊层）、裂隙群系判定、Tectonic 地表规则全部保持原样；</li>
 *   <li>全程 try/catch Throwable，任何意外只打日志，绝不阻断服务器启动或老存档载入。</li>
 * </ul>
 */
public final class BiolithOverworldBridge {

    private static final ResourceKey<LevelStem> OVERWORLD_STEM =
            ResourceKey.create(Registries.LEVEL_STEM, ResourceLocation.withDefaultNamespace("overworld"));

    private BiolithOverworldBridge() {
    }

    public static void onServerAboutToStart(ServerAboutToStartEvent event) {
        try {
            apply(event.getServer());
        } catch (Throwable t) {
            // 老存档安全第一：桥接失败也必须能正常进世界
            NewHorizonCore.LOG.warn("[NH-Biolith-Bridge] Biolith overworld 桥接跳过（保持原群系源）：{}", t.toString());
            NewHorizonCore.LOG.debug("[NH-Biolith-Bridge] 详细堆栈", t);
        }
    }

    private static void apply(MinecraftServer server) {
        RegistryAccess.Frozen access = server.registryAccess();
        Registry<LevelStem> stems = access.registryOrThrow(Registries.LEVEL_STEM);
        LevelStem stem = stems.get(OVERWORLD_STEM);
        if (stem == null) {
            return;
        }
        ChunkGenerator generator = stem.generator();
        if (!(generator instanceof OceanChunkGenerator)) {
            return;
        }
        if (!(generator.getBiomeSource() instanceof LayeredBiomeSource layered)) {
            return;
        }
        MultiNoiseBiomeSource upper = layered.upper();
        if (upper == null || !(upper instanceof InterfaceBiomeSource extUpper)) {
            return;
        }

        ResourceKey<DimensionType> dimType = layered instanceof InterfaceBiomeSource extLayered
                ? extLayered.biolith$getDimensionType()
                : InterfaceBiomeSource.DIMENSION_TYPE_UNDEFINED;
        if (dimType == null || InterfaceBiomeSource.DIMENSION_TYPE_UNDEFINED.equals(dimType)) {
            dimType = BuiltinDimensionTypes.OVERWORLD;
        }
        if (dimType.equals(extUpper.biolith$getDimensionType())) {
            return;
        }

        // 1. 同步维度类型，使 Biolith 走 OVERWORLD 替换规则与 overworld 条目注入
        extUpper.biolith$setDimensionType(dimType);
        // 2. 置空已缓存的条目，下次参数求值时按 overworld 规则重新写入 NML 群系
        extUpper.biolith$refreshBiomeEntries();

        NewHorizonCore.LOG.info("[NH-Biolith-Bridge] 已把 Biolith overworld 群系接入 abyssia:layered.upper"
                + "（dimension={}）；lower 与 Tectonic 地表规则未改动", dimType.location());
    }
}
