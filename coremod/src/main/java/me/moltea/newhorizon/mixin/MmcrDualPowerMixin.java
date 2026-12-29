package me.moltea.newhorizon.mixin;

import cn.howxu.mmcr.api.machine.modifier.MachineModifier;
import cn.howxu.mmcr.api.recipe.modifier.SingleBlockModifierReplacement;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * MMCR 多方块「双电源口超频」修正（2026-12-25）：
 *
 * <p>MMCR 0.1.8 的 {@code collectFoundModifiers} 把结构里命中的 modifier 按 <b>modifier id 去重</b>
 *（{@code putIfAbsent(modifierName, modifiers)}）：无论结构里放 1 个还是 4 个能量输入口，
 * 同一个 {@code unboundmm:overclock} 只会被收集一次，所以玩家加第二个电源口毫无变化
 *（旧注释以为「逐匹配方块触发」，实测字节码并非如此）。</p>
 *
 * <p>本注入在收集结果返回后，按结构内实际匹配的能量输入口数量重算超频效果：</p>
 * <ul>
 *   <li>1 个电源输入口：沿用原单口档位（时长 ×0.5、功耗 ×2，配方数值已按此预补偿）；</li>
 *   <li><b>2 个及以上电源输入口</b>：相对单口，<b>加工时间再缩短 30%（×0.7）</b>、
 *       <b>总能效 +30%（同一配方总耗电 ×0.7，即每 tick 功率不变）</b>——
 *       相对未修正的配方基准即 duration ×0.35、energy ×2.0。</li>
 * </ul>
 *
 * <p>只作用于 {@code unboundmm:overclock}（加工机器）；发电机用的
 * {@code unboundmm:overclock_gen} 不受影响，仍走 MMCR 原逻辑。</p>
 */
@Mixin(targets = "cn.howxu.mmcr.internal.tile.MachineControllerBlockEntity", remap = false)
public abstract class MmcrDualPowerMixin {

    private static final ResourceLocation NH_OVERCLOCK =
            ResourceLocation.fromNamespaceAndPath("unboundmm", "overclock");

    /** 单口基准（= KubeJS 原定义）。 */
    private static final double SINGLE_TIME = 0.5;
    private static final double SINGLE_ENERGY = 2.0;
    /**
     * 双口起：相对单口，时间 ×0.7（-30%）、总耗电 ×0.7（能效 +30%）；
     * 因为 duration 也 ×0.7，而 recipe JSON 的 energy 是「每 tick」功率，故 energy 倍率保持
     * 单口值 2.0 不变 → 每 tick 功率不变、单件总耗电随加工时间同步 -30%。
     */
    private static final double DUAL_TIME = SINGLE_TIME * 0.7;
    private static final double DUAL_ENERGY = SINGLE_ENERGY;

    // 2026-12-27 适配 MMCR 0.2.9：collectFoundModifiers 新增第二参 Set<ResourceLocation> allowedModifierIds
    // （0.1.8 为 (Map) 单参）。签名必须与目标方法擦除后完全一致，否则 InvalidInjectionException 导致整模组注入失败。
    @Inject(method = "collectFoundModifiers", at = @At("RETURN"), remap = false)
    private void nh$dualPowerOverclock(Map<BlockPos, List<SingleBlockModifierReplacement>> replacements,
                                      Set<ResourceLocation> allowedModifierIds,
                                      CallbackInfoReturnable<Map<String, List<MachineModifier>>> cir) {
        try {
            BlockEntity self = (BlockEntity) (Object) this;
            Level level = self.getLevel();
            Map<String, List<MachineModifier>> out = cir.getReturnValue();
            if (level == null || replacements == null || out == null) {
                return;
            }
            String key = NH_OVERCLOCK.toString();
            if (!out.containsKey(key)) {
                return;
            }
            BlockPos origin = self.getBlockPos();
            int ports = 0;
            for (Map.Entry<BlockPos, List<SingleBlockModifierReplacement>> e : replacements.entrySet()) {
                BlockState state = level.getBlockState(origin.offset(e.getKey()));
                for (SingleBlockModifierReplacement r : e.getValue()) {
                    if (NH_OVERCLOCK.equals(r.getModifierId()) && r.getReplacement().matches(state)) {
                        ports++;
                    }
                }
            }
            double time = ports >= 2 ? DUAL_TIME : SINGLE_TIME;
            double energy = ports >= 2 ? DUAL_ENERGY : SINGLE_ENERGY;
            Map<String, List<MachineModifier>> copy = new LinkedHashMap<>(out);
            copy.put(key, List.of(
                    MachineModifier.numeric("duration", "input", time, "multiply", false),
                    MachineModifier.numeric("energy", "input", energy, "multiply", false)
            ));
            cir.setReturnValue(copy);
        } catch (Throwable ignored) {
            // fail-open：保持 MMCR 原结果，不让注入破坏机器成型/配方匹配
        }
    }
}
