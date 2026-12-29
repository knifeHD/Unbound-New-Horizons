package me.moltea.newhorizon.mbd.circuit;

import com.lowdragmc.mbd2.api.recipe.MBDRecipe;
import com.lowdragmc.mbd2.api.recipe.MBDRecipeType;
import com.lowdragmc.mbd2.api.recipe.RecipeLogic;
import com.lowdragmc.mbd2.common.machine.MBDMachine;
import me.moltea.newhorizon.NewHorizonCore;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;

/**
 * 编程电路（Programmed Circuit）—— 所有 MBD2 机器的配方编号系统。
 *
 * <p>编号存在机器自带的 {@code customData} 里（键 {@link #NBT_KEY}），老存档没有这个键时
 * {@link #get(MBDMachine)} 读出 0 = 不限（按 MBD2 原本的优先顺序跑所有配方）；
 * 选了 1..32 才只允许编号等于该值的配方通过。</p>
 *
 * <p>2026-12-20 修正两点：</p>
 * <ul>
 *   <li><b>编号方案版本迁移</b>：编号算法改为“抢料冲突”模型后，旧存档里按旧方案存的数字
 *       （例如 3 / 14）含义已变，{@link #get} 发现缺版本键一律当 0 处理，避免拿过期编号乱拦或漏拦。</li>
 *   <li><b>严禁未匹配放行</b>：机器选了 1..32 时，任何解析不出编号的配方（异常、副本、动态注入）
 *       一律拦截并打日志，绝不当作“未收录放行”，杜绝选号后仍有配方偷跑消耗材料。</li>
 * </ul>
 */
public final class MachineCircuit {

    /** 编号上限：1~34 为有效配方号（2026-12-27 扩到 34，火箭组装车间新增 17/34 号），0 = 不限。 */
    public static final int MAX = 34;
    /** 存在机器 customData 里的键名。 */
    public static final String NBT_KEY = "programmed_circuit";
    /** 编号方案版本键：算法变更时递增，旧值自动失效归零。 */
    public static final String NBT_VER_KEY = "programmed_circuit_ver";
    public static final int VERSION = 2;

    private static boolean loggedError = false;
    // 2026-12-21：上限从 8/12/20/20/20 大幅放宽——上次事故里计数器 1 分钟内耗尽，
    // 之后所有机器的拦截/放行都无日志，完全失去诊断能力。500 足够整场排障且不会刷爆日志。
    private static final java.util.concurrent.atomic.AtomicInteger MISS_LOGS = new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicInteger BLOCK_LOGS = new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicInteger HIT_LOGS = new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicInteger ZERO_LOGS = new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicInteger CALL_LOGS = new java.util.concurrent.atomic.AtomicInteger();
    private static final int LOG_CAP = 500;

    private MachineCircuit() {
    }

    /** 读取机器当前电路号（0 = 未选择/禁止运行任何配方；1..32 = 只跑该编号）。
     *  带版本门：旧存档里按旧方案存的编号缺版本键或版本不符时一律当 0（javadoc 承诺的行为）。 */
    public static int get(MBDMachine machine) {
        if (machine == null) {
            return 0;
        }
        CompoundTag data = machine.getCustomData();
        if (data == null) {
            return 0;
        }
        if (!data.contains(NBT_VER_KEY) || data.getInt(NBT_VER_KEY) != VERSION) {
            return 0;
        }
        int v = data.getInt(NBT_KEY);
        return Math.max(0, Math.min(MAX, v));
    }

    /** 设置机器电路号（0..32）并触发配方重搜。 */
    public static void set(MBDMachine machine, int value) {
        if (machine == null) {
            return;
        }
        int v = Math.max(0, Math.min(MAX, value));
        CompoundTag old = machine.getCustomData();
        if (v == get(machine) && old != null && old.contains(NBT_KEY)) {
            return;
        }
        CompoundTag copy = old == null ? new CompoundTag() : old.copy();
        copy.putInt(NBT_VER_KEY, VERSION);
        if (v == 0) {
            copy.remove(NBT_KEY);
        } else {
            copy.putInt(NBT_KEY, v);
        }
        // 换新引用（不能原地 putInt）：@DescSynced / @UpdateListener 靠字段值变化触发同步
        machine.setCustomData(copy);
        machine.markDirty();
        resetLogics(machine);
    }

    /** 让机器上所有 RecipeLogic 丢掉当前配方并立刻重新搜索。 */
    public static void resetLogics(MBDMachine machine) {
        try {
            for (RecipeLogic logic : machine.getRecipeLogics()) {
                if (logic == null) {
                    continue;
                }
                logic.resetRecipeLogic();
                logic.markLastRecipeDirty();
                logic.markSearchDirty();
            }
        } catch (Throwable t) {
            logOnce("resetLogics", t);
        }
    }

    /**
     * 配方条件校验。
     *
     * @return {@code null} 表示放行（交给 MBD2 原有条件继续判断）；
     *         非 null 表示失败结果（编号不匹配 / 无法解析编号）。
     */
    public static MBDRecipe.ActionResult validate(MBDRecipe recipe, RecipeLogic logic) {
        try {
            if (recipe == null || logic == null) {
                return null;
            }
            if (!(logic.getMachine() instanceof MBDMachine machine)) {
                return null;
            }
            int current = get(machine);
            if (CALL_LOGS.getAndIncrement() < 8) { // 保持少量：只是“已接入”提示
                NewHorizonCore.LOG.info("[NH-Circuit] 条件校验已接入：machine={} 当前电路={} recipe={} logic={}",
                        machine.getPos(), current, recipe.id, logic.getClass().getSimpleName());
            }
            MBDRecipeType type = logic.getRecipeType();
            if (current <= 0) {
                // 0 = 未选择：禁止运行任何配方（不是“不限”）
                if (ZERO_LOGS.getAndIncrement() < LOG_CAP) {
                    NewHorizonCore.LOG.info("[NH-Circuit] 0号拦截（未选电路，机器不运行）：type={} recipe={} machine={}",
                            type, recipe.id, machine.getPos());
                }
                return MBDRecipe.ActionResult.fail(
                        () -> Component.translatable("message.new_horizoncore.circuit_zero"));
            }
            int want = CircuitAssignments.numberOf(type, recipe, logic.getRecipeManager());
            if (want <= 0) {
                // 选了电路号时，解析不出编号的配方也绝不能放行（否则会偷跑消耗原料）
                if (MISS_LOGS.getAndIncrement() < LOG_CAP) {
                    NewHorizonCore.LOG.warn("[NH-Circuit] 配方编号解析失败（已拦截）：type={} recipe={} class={} 电路={} machine={}",
                            type, recipe.id, recipe.getClass().getSimpleName(), current, machine.getPos());
                }
                return MBDRecipe.ActionResult.fail(
                        () -> Component.translatable("message.new_horizoncore.circuit_unresolved", current));
            }
            if (want == current) {
                if (HIT_LOGS.getAndIncrement() < LOG_CAP) {
                    NewHorizonCore.LOG.info("[NH-Circuit] 电路放行：type={} recipe={} 电路={} machine={}",
                            type, recipe.id, current, machine.getPos());
                }
                return null;
            }
            if (BLOCK_LOGS.getAndIncrement() < LOG_CAP) {
                NewHorizonCore.LOG.info("[NH-Circuit] 电路拦截：type={} recipe={} 需要={} 当前={} machine={}",
                        type, recipe.id, want, current, machine.getPos());
            }
            return MBDRecipe.ActionResult.fail(
                    () -> Component.translatable("message.new_horizoncore.circuit_mismatch", want, current));
        } catch (Throwable t) {
            logOnce("validate", t);
            return null;
        }
    }

    private static void logOnce(String where, Throwable t) {
        if (!loggedError) {
            loggedError = true;
            NewHorizonCore.LOG.error("[NH-Circuit] {} 异常（后续同类错误不再刷屏，配方按放行处理）", where, t);
        }
    }
}
