package me.moltea.newhorizon.mixin;

import com.abyssia.worldgen.LayeredBiomeSource;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 让 Abyssia 的 {@code abyssia:layered} 上层群系走 Biolith 的群系替换逻辑
 *（Biolith 的 {@code MixinMultiNoiseBiomeSource} 拦截的是 4 参版
 * {@code MultiNoiseBiomeSource.getNoiseBiome(int,int,int,Climate.Sampler)}）。
 *
 * <p>根因：{@link LayeredBiomeSource#getNoiseBiome(int, int, int, Climate.Sampler)}
 * 对 {@code upper} 调用的是 1 参版 {@code getNoiseBiome(Climate.TargetPoint)}，
 * 绕过了 Biolith（以及原先 TerraBlender）的 HEAD 注入；配合
 * {@code BiolithOverworldBridge} 把 {@code upper} 标记为 overworld 维度，
 * 即可让 No Man's Land 等 Biolith 群系按正常替换规则融入主世界。
 *
 * <p>本 mixin 仅把 {@code upper} 的那一处调用改为 4 参版；
 * {@code lower}（Abyssia 深渊层）、裂隙群系判定、Tectonic 地表规则与所有存档
 * 序列化结构均保持原样。
 */
@Mixin(LayeredBiomeSource.class)
public abstract class LayeredBiomeSourceBiolithMixin {

    @Shadow
    private MultiNoiseBiomeSource upper;

    @Redirect(
            method = "getNoiseBiome(IIILnet/minecraft/world/level/biome/Climate$Sampler;)Lnet/minecraft/core/Holder;",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/world/level/biome/MultiNoiseBiomeSource;"
                            + "getNoiseBiome(Lnet/minecraft/world/level/biome/Climate$TargetPoint;)Lnet/minecraft/core/Holder;"
            )
    )
    private Holder<Biome> nh$routeUpperThroughBiolith(
            MultiNoiseBiomeSource source, Climate.TargetPoint target,
            int x, int y, int z, Climate.Sampler sampler) {
        if (source == this.upper) {
            // 命中 Biolith 的 HEAD 注入 → BiomeCoordinator.OVERWORLD.getReplacement
            return source.getNoiseBiome(x, y, z, sampler);
        }
        // 深渊层保持原本的 vanilla 1 参查找，绝不改动
        return source.getNoiseBiome(target);
    }
}
