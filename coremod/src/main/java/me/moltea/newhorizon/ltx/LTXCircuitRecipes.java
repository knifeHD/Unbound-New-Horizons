package me.moltea.newhorizon.ltx;

import liedge.limacore.recipe.LimaRecipeCheck;
import me.moltea.newhorizon.NewHorizonCore;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * LTX 机器侧的电路号过滤/查找助手。
 *
 * <p><b>2026-12-20 修正</b>：选了 1..32 号后，任何解析不出编号（{@code want <= 0}）的配方也必须拦截，
 * 绝不按“未收录放行”处理；并在日志里打印放行/拦截/解析失败，便于在实机日志核对。</p>
 */
public final class LTXCircuitRecipes {

    private static final AtomicInteger HIT_LOGS = new AtomicInteger();
    private static final AtomicInteger BLOCK_LOGS = new AtomicInteger();
    private static final AtomicInteger MISS_LOGS = new AtomicInteger();
    private static final AtomicInteger ZERO_LOGS = new AtomicInteger();

    private LTXCircuitRecipes() {
    }

    /** 当前电路号是否放行该配方（0 = 不限；>0 时仅编号完全相等且解析成功的配方放行）。 */
    public static boolean allowed(RecipeHolder<?> holder, RecipeType<?> type, RecipeManager manager, int circuit) {
        if (circuit <= 0) {
            if (ZERO_LOGS.getAndIncrement() < 20) {
                NewHorizonCore.LOG.info("[NH-Circuit] LTX 0号拦截（未选电路，机器不运行）：type={} recipe={}",
                        type, holder == null ? "null" : holder.id());
            }
            return false;
        }
        if (holder == null) {
            if (MISS_LOGS.getAndIncrement() < 20) {
                NewHorizonCore.LOG.warn("[NH-Circuit] LTX 电路拦截：type={} 配方为空（已拦截） 电路={}", type, circuit);
            }
            return false;
        }
        int want = LTXCircuitAssignments.numberOf(type, holder, manager);
        if (want <= 0) {
            if (MISS_LOGS.getAndIncrement() < 20) {
                NewHorizonCore.LOG.warn("[NH-Circuit] LTX 配方编号解析失败（已拦截）：type={} recipe={} 电路={}",
                        type, holder.id(), circuit);
            }
            return false;
        }
        if (want == circuit) {
            if (HIT_LOGS.getAndIncrement() < 8) {
                NewHorizonCore.LOG.info("[NH-Circuit] LTX 电路放行：type={} recipe={} 电路={}",
                        type, holder.id(), circuit);
            }
            return true;
        }
        if (BLOCK_LOGS.getAndIncrement() < 20) {
            NewHorizonCore.LOG.info("[NH-Circuit] LTX 电路拦截：type={} recipe={} 需要={} 当前={}",
                    type, holder.id(), want, circuit);
        }
        return false;
    }

    /**
     * 电路芯片装配机（AssemblerBlockEntity）的选配方：在 vanilla 匹配基础上加了电路号过滤。
     * 优先沿用上次使用的配方，其次按配方 id 字典序，保证确定性。
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static Optional<RecipeHolder<?>> findFor(LimaRecipeCheck check, RecipeInput input, Level level, int circuit) {
        if (check == null || input == null || level == null) {
            return Optional.empty();
        }
        if (circuit <= 0) {
            if (ZERO_LOGS.getAndIncrement() < 20) {
                NewHorizonCore.LOG.info("[NH-Circuit] LTX 0号拦截（装配机未选电路）：type={}", check.getRecipeType());
            }
            return Optional.empty();
        }
        RecipeManager manager = level.getRecipeManager();
        RecipeType type = check.getRecipeType();
        ResourceLocation lastId = check.getLastUsedRecipeId();
        if (lastId != null) {
            Optional<RecipeHolder<?>> last = manager.byKey(lastId)
                    .filter(h -> h.value().getType() == type)
                    .map(h -> (RecipeHolder<?>) h);
            if (last.isPresent()
                    && allowed(last.get(), type, manager, circuit)
                    && ((Recipe) last.get().value()).matches(input, level)) {
                return last;
            }
        }
        List<RecipeHolder<?>> all = new ArrayList<>((List<RecipeHolder<?>>) (List) manager.getAllRecipesFor(type));
        all.sort(Comparator.comparing(h -> h.id() == null ? "" : h.id().toString()));
        for (RecipeHolder<?> h : all) {
            if (!allowed(h, type, manager, circuit)) {
                continue;
            }
            if (((Recipe) h.value()).matches(input, level)) {
                check.setLastUsedRecipeId(h.id());
                return Optional.of(h);
            }
        }
        return Optional.empty();
    }
}
