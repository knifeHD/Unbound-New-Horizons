package me.moltea.newhorizon.mixin;

import java.util.ArrayList;
import java.util.List;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.worldgen.ForcedWorldgenPack;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.MultiPackResourceManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * 把 coremod 内置的强注入包追加到 {@link MultiPackResourceManager} 构造器的 pack 列表末尾。
 *
 * <p>为什么必须改构造参数：原版构造器内部用传入的 {@code List} 直接构建
 * {@code FallbackResourceManager} 的 push 栈，之后只走 {@code namespacedManagers}
 * 查找资源，不再调用 {@code listPacks()}。此前只注入 {@code listPacks()} 对数据包加载完全无效。
 *
 * <p>失败降级：任何异常都保留原列表，保证老存档一定能正常进入。
 */
@Mixin(MultiPackResourceManager.class)
public abstract class ForceWorldgenPackMixin {

    @ModifyVariable(method = "<init>", at = @At("HEAD"), ordinal = 0, argsOnly = true)
    private static List<PackResources> nh$appendForcedWorldgenPack(List<PackResources> orig) {
        try {
            if (orig == null) {
                return orig;
            }
            List<PackResources> copy = new ArrayList<>(orig);
            copy.remove(ForcedWorldgenPack.INSTANCE);
            copy.add(ForcedWorldgenPack.INSTANCE);
            NewHorizonCore.LOG.info("[forced] ForcedWorldgenPack 已注入数据包列表末尾（优先级最高），文件数={}",
                    ForcedWorldgenPack.fileCount());
            return copy;
        } catch (Throwable t) {
            NewHorizonCore.LOG.warn("[forced] 强注入包追加失败，回退原顺序：{}", t.toString());
            return orig;
        }
    }
}
