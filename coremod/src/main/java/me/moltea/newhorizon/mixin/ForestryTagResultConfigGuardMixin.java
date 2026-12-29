package me.moltea.newhorizon.mixin;

import net.neoforged.neoforge.common.ModConfigSpec;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Forestry 3.0.0-alpha10 配方解析保护（2026-12-27）：
 *
 * <p>症状：进入世界时 KubeJS 抛出 61 条
 * {@code IllegalStateException: Cannot get config value before config is loaded}，
 * 堆栈为 {@code TagResult.pick → ModConfigSpec$ConfigValue.get → ForestryConfig.SERVER.preferredResultNamespaces}。</p>
 *
 * <p>原因：alpha10 新增了以 {@code TagResult} 为产物的配方（如 {@code forestry:smelter}），
 * 其 {@code getResultItem()} 会立刻通过 {@code Lazy} 调 {@code TagResult.pick()} 读取 SERVER 配置；
 * 而进入世界时配方同步（以及 KubeJS 的 {@code event.remove({output:...})} 遍历所有配方的输出判定）
 * 发生在 Forestry SERVER 配置加载之前 → {@code ConfigValue.get()} 直接抛异常。
 * 每一条 {@code event.remove({output:...})} 遇到一条 forestry smelter 配方就报一次错。</p>
 *
 * <p>修复：把该配置读取包一层保护；配置尚未加载时退化为空列表（只影响“优先命名空间”排序权重，
 * 仍按命名空间/ID 排序取标签内第一个物品，返回结果正确）。配置加载完成后行为与原版完全一致。</p>
 */
@Pseudo
@Mixin(targets = "forestry.core.content.machines.recipes.TagResult", remap = false)
public abstract class ForestryTagResultConfigGuardMixin {

    @Redirect(method = "pick",
            at = @At(value = "INVOKE",
                    target = "Lnet/neoforged/neoforge/common/ModConfigSpec$ConfigValue;get()Ljava/lang/Object;"))
    private static Object nh$safePreferredNamespaces(ModConfigSpec.ConfigValue<?> value) {
        try {
            return value.get();
        } catch (IllegalStateException e) {
            return java.util.List.of();
        }
    }
}
