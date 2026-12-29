package me.moltea.newhorizon.mbd;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import com.lowdragmc.mbd2.api.pattern.BlockPattern;
import com.lowdragmc.mbd2.api.pattern.MultiblockState;
import com.lowdragmc.mbd2.common.machine.MBDMultiblockMachine;

import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import me.moltea.newhorizon.block.WorkshopGearBlock;
import me.moltea.newhorizon.block.WorkshopGearBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 火箭组装车间：主控 → 内部设备（机械臂 A / 传送带 V / 焊枪 W）的驱动。
 *
 * <p>同 {@link CspRotorDrive} 的思路：不扫大方盒，而是用 MBD2 pattern 的
 * {@code collectTrackedPositions(controllerPos, facing)} 按结构校验同一套坐标映射
 * 找到结构里所有设备方块；每 100t 重扫一次（结构不会天天变），其余 tick 只刷心跳与工作状态。
 *
 * <p>朝向由设备之间的相对位置决定，与机器整体朝向无关：
 * <ul>
 *   <li>传送带：沿带线方向的水平世界轴（线沿 X → facing=EAST，线沿 Z → facing=NORTH）；</li>
 *   <li>机械臂 / 焊枪：朝相邻传送带的那一面（模型正面 = 局部 +Z）。</li>
 * </ul>
 */
final class WorkshopGearDrive {

    /** 重扫间隔（tick）。 */
    private static final int RESCAN = 100;

    private record Gear(BlockPos pos, Direction facing) {
    }

    private static final class Cache {
        boolean formedLast;
        int rescan;
        final List<Gear> gears = new ArrayList<>();
    }

    private static final Map<Level, Map<BlockPos, Cache>> BY_LEVEL = new WeakHashMap<>();

    private WorkshopGearDrive() {
    }

    /** 每 tick 由主控调用（服务端）：成型认领 / 驱动，散架释放。 */
    static void tick(MBDMultiblockMachine machine) {
        final Level level = machine.getLevel();
        if (level == null || level.isClientSide) {
            return;
        }
        final Map<BlockPos, Cache> byPos = BY_LEVEL.computeIfAbsent(level, k -> new HashMap<>());
        final BlockPos key = machine.getPos().immutable();
        final Cache cache = byPos.computeIfAbsent(key, k -> new Cache());
        final boolean formed = machine.isFormedValid();
        if (!formed) {
            if (cache.formedLast) {
                release(level, cache.gears);
                cache.gears.clear();
                cache.rescan = 0;
            }
            cache.formedLast = false;
            return;
        }
        if (!cache.formedLast) {
            cache.rescan = 0;
        }
        cache.formedLast = true;
        if (--cache.rescan <= 0) {
            cache.rescan = RESCAN;
            scan(machine, cache);
        }
        final boolean working = machine.getRecipeLogic() != null && machine.getRecipeLogic().isWorking();
        for (Gear gear : cache.gears) {
            if (level.getBlockEntity(gear.pos) instanceof WorkshopGearBlockEntity be) {
                be.assemble(gear.facing);
                be.serve(working);
            }
        }
    }

    private static void release(Level level, List<Gear> gears) {
        for (Gear gear : gears) {
            if (level.getBlockEntity(gear.pos) instanceof WorkshopGearBlockEntity be) {
                be.disassemble();
            }
        }
    }

    private static void scan(MBDMultiblockMachine machine, Cache cache) {
        cache.gears.clear();
        final Level level = machine.getLevel();
        final BlockPattern pattern = machine.getPattern();
        if (level == null || pattern == null) {
            return;
        }
        for (Direction facing : candidates(machine)) {
            if (facing == null) {
                continue;
            }
            final LongOpenHashSet tracked;
            try {
                tracked = pattern.collectTrackedPositions(machine.getPos(), facing);
            } catch (Throwable ignored) {
                continue;
            }
            final List<BlockPos> found = new ArrayList<>();
            final LongIterator it = tracked.longIterator();
            while (it.hasNext()) {
                final BlockPos pos = BlockPos.of(it.nextLong());
                if (level.getBlockState(pos).getBlock() instanceof WorkshopGearBlock) {
                    found.add(pos);
                }
            }
            if (!found.isEmpty()) {
                final Direction fallback = machine.getFrontFacing().orElse(Direction.NORTH);
                for (BlockPos pos : found) {
                    final BlockState state = level.getBlockState(pos);
                    if (state.getBlock() instanceof WorkshopGearBlock gear) {
                        cache.gears.add(new Gear(pos.immutable(), facingFor(level, pos, gear.kind(), fallback)));
                    }
                }
                break;
            }
        }
    }

    private static Direction facingFor(Level level, BlockPos pos, WorkshopGearBlock.Kind kind, Direction fallback) {
        if (kind == WorkshopGearBlock.Kind.CONVEYOR) {
            for (Direction d : Direction.Plane.HORIZONTAL) {
                if (isGear(level, pos.relative(d), WorkshopGearBlock.Kind.CONVEYOR)) {
                    return d.getAxis() == Direction.Axis.X ? Direction.EAST : Direction.NORTH;
                }
            }
            return fallback.getClockWise();
        }
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (isGear(level, pos.relative(d), WorkshopGearBlock.Kind.CONVEYOR)) {
                return d;
            }
        }
        return fallback.getOpposite();
    }

    private static boolean isGear(Level level, BlockPos pos, WorkshopGearBlock.Kind kind) {
        return level.getBlockState(pos).getBlock() instanceof WorkshopGearBlock gear && gear.kind() == kind;
    }

    private static Direction[] candidates(MBDMultiblockMachine machine) {
        final MultiblockState state = machine.getMultiblockState();
        final Direction checking = state == null ? null : state.getCheckingFacing();
        final Direction front = machine.getFrontFacing().orElse(null);
        if (front == null) {
            return new Direction[]{checking};
        }
        return new Direction[]{checking, front, front.getOpposite()};
    }
}
