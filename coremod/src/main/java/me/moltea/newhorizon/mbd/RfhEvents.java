package me.moltea.newhorizon.mbd;

import com.lowdragmc.mbd2.api.machine.IMultiPart;
import com.lowdragmc.mbd2.api.recipe.MBDRecipe;
import com.lowdragmc.mbd2.api.recipe.RecipeLogic;
import com.lowdragmc.mbd2.common.machine.MBDMachine;
import com.lowdragmc.mbd2.common.machine.MBDMultiblockMachine;
import com.lowdragmc.mbd2.common.machine.definition.config.event.MachineRecipeModifyEvent;
import com.lowdragmc.mbd2.common.machine.definition.config.event.MachineRecipeStatusChangedEvent;
import com.lowdragmc.mbd2.common.machine.definition.config.event.MachineStructureInvalidEvent;
import com.lowdragmc.mbd2.common.machine.definition.config.event.MachineTickEvent;
import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.block.HeatCollectorCoilBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

/**
 * 转底炉运行规则（2026-12-29）：
 *
 * <ul>
 *   <li><b>配方</b>：独立配方类型 {@code new_horizoncore:rfh}，由 KubeJS startup 桥
 *       {@code global.UB_RFH} 将 HTR 全部配方逐条落盘为<b>每 tick FE ×3、配方时间 ×0.5</b>；
 *       JEI 与主控配方页直接显示实值，不再于运行期改动数值；</li>
 *   <li><b>线圈</b>：仅 MK4+——结构内最低线圈档（5N 超强集热线圈 = 4 档 / MK5 深渊钽线圈 = 5 档），
 *       低于配方档则取消；5 档烫深渊之锭需全 32 枚 MK5；</li>
 *   <li><b>判档</b>：读配方 data.htr_tier，线圈档位取 {@link HtrMachine#coilTierOf}；
 *       只做档位门槛，不叠加 HTR 超档曲线；</li>
 *   <li><b>能量接口</b>：沿用 HTR 超频门槛——档位 ≥3 的配方需 ≥2 个 HV 能量输入口；</li>
 *   <li><b>线圈炽热</b>：WORKING 时结构内 5N 超强集热线圈切 LIT（亮度 13），停机/缺料/结构失效回冷；</li>
 *   <li><b>轰鸣</b>：工作中每 40t 播 unboundmm:htr_furnace（与 HTR 一致）。</li>
 * </ul>
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID)
public final class RfhEvents {

    private static final ResourceLocation FURNACE_SOUND =
            ResourceLocation.fromNamespaceAndPath("unboundmm", "htr_furnace");

    private RfhEvents() {
    }

    private static boolean isRfh(MBDMachine machine) {
        return machine != null && machine.getDefinition().id().equals(RfhMachine.ID);
    }

    /** 转底炉结构最大包围盒（相对主控；覆盖各朝向的 7×7×13 下大上小三级阶梯塔）。 */
    private static BlockPos scanMin(BlockPos base) {
        return base.offset(-4, -1, -4);
    }

    private static BlockPos scanMax(BlockPos base) {
        return base.offset(4, 12, 4);
    }

    // ---------------- 判档 + 超档 + 功率/时间强化 ----------------

    @SubscribeEvent
    public static void onRecipeModify(MachineRecipeModifyEvent.Before event) {
        if (!(event.getMachine() instanceof MBDMultiblockMachine mm) || !isRfh(mm)) {
            return;
        }
        MBDRecipe recipe = event.getRecipe();
        if (recipe == null || !mm.isFormedValid()) {
            return;
        }

        // 扫 MBD2 部件：MK5 深渊钽线圈 + HV 能量输入口数
        int minTier = Integer.MAX_VALUE;
        int energyPorts = 0;
        for (IMultiPart part : mm.getParts()) {
            if (!(part instanceof MBDMachine pm)) {
                continue;
            }
            ResourceLocation pid = pm.getDefinition().id();
            int t = HtrMachine.coilTierOf(pid);
            if (t > 0 && t < minTier) {
                minTier = t;
            }
            if (pid.equals(NHHvPorts.ENERGY_IN)) {
                energyPorts++;
            }
        }

        // 5N 超强集热线圈是普通方块（不在 getParts()），按等效 4 档计入最低档
        if (mm.getLevel() != null) {
            Block mk6 = BuiltInRegistries.BLOCK.get(HtrMachine.COIL_MK6);
            BlockPos base = mm.getPos();
            if (mk6 != null && !mk6.defaultBlockState().isAir()) {
                for (BlockPos p : BlockPos.betweenClosed(scanMin(base), scanMax(base))) {
                    if (mm.getLevel().getBlockState(p).is(mk6)) {
                        minTier = Math.min(minTier, HtrMachine.COIL_MK6_TIER);
                        break;
                    }
                }
            }
        }

        int tier = recipe.data != null && recipe.data.contains("htr_tier")
                ? Math.max(1, recipe.data.getInt("htr_tier")) : 1;
        if (minTier != Integer.MAX_VALUE && minTier < tier) {
            event.setCanceled(true); // 线圈档位不足
            return;
        }
        if (tier >= 3 && energyPorts < 2) {
            event.setCanceled(true); // 沿用 HTR 超频配方需 ≥2 能量口
            return;
        }

        // 配方数值已由 KubeJS 桥在注册时按 ×3 功率 / ×0.5 时间落盘，此处只做门槛校验。
    }

    // ---------------- 5N 线圈炽热态同步 ----------------

    private static void updateMk6CoilGlow(MBDMultiblockMachine mm, boolean lit) {
        if (mm.getLevel() == null || mm.getLevel().isClientSide) {
            return;
        }
        Block coil = BuiltInRegistries.BLOCK.get(HtrMachine.COIL_MK6);
        if (!(coil instanceof HeatCollectorCoilBlock)) {
            return;
        }
        BlockPos base = mm.getPos();
        for (BlockPos p : BlockPos.betweenClosed(scanMin(base), scanMax(base))) {
            BlockPos pos = p.immutable();
            BlockState state = mm.getLevel().getBlockState(pos);
            if (state.is(coil) && state.getValue(HeatCollectorCoilBlock.LIT) != lit) {
                mm.getLevel().setBlock(pos, state.setValue(HeatCollectorCoilBlock.LIT, lit), 3);
            }
        }
    }

    @SubscribeEvent
    public static void onStructureInvalid(MachineStructureInvalidEvent event) {
        if (event.machine instanceof MBDMultiblockMachine mm && isRfh(mm)) {
            updateMk6CoilGlow(mm, false);
        }
    }

    @SubscribeEvent
    public static void onRecipeStatusChanged(MachineRecipeStatusChangedEvent event) {
        if (event.machine instanceof MBDMultiblockMachine mm && isRfh(mm)) {
            updateMk6CoilGlow(mm, event.getNewStatus() == RecipeLogic.Status.WORKING);
        }
    }

    // ---------------- 运行轰鸣（每 40t） ----------------

    @SubscribeEvent
    public static void onMachineTick(MachineTickEvent event) {
        if (!(event.machine instanceof MBDMultiblockMachine mm) || !isRfh(mm)) {
            return;
        }
        if (!mm.isFormedValid() || mm.getLevel() == null || mm.getLevel().isClientSide) {
            return;
        }
        if (mm.getLevel().getGameTime() % 40 != 0 || !mm.getRecipeLogic().isActive()) {
            return;
        }
        SoundEvent se = BuiltInRegistries.SOUND_EVENT.get(FURNACE_SOUND);
        if (se == null) {
            return;
        }
        var pos = mm.getPos();
        mm.getLevel().playSound(null, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
                se, SoundSource.BLOCKS, 0.9F, 1.0F);
    }
}
