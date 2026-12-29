package me.moltea.newhorizon.rocket;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.registry.NHEntities;
import me.moltea.unbound.block.rocket.RocketBlock;
import me.moltea.unbound.block.rocket.RocketBlockEntity;
import me.moltea.unbound.rocket.RocketStructure;
import me.moltea.unbound.rocket.RocketTier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 火箭「方块 → 实体」转换器（玩家在面板点「登乘」成功入座后由 mixin 调用）。
 * 支持登月火箭（LUNAR）与质子号（INTERPLANETARY，火星/金星变体），型号由核心方块档位决定。
 *
 * <p>流程（顺序很关键）：</p>
 * <ol>
 *   <li>校验：档位属于工作流（LUNAR/INTERPLANETARY）且已装配（{@code assembled=true}）且所有部件都挂在本核心上（{@code lost()==null}）；</li>
 *   <li>先把燃料/电量/挂点/货舱/座位人名单抄进 {@link LunarRocketEntity}；</li>
 *   <li>{@code vacateSeats()} + {@code clearContent()} —— 否则拆核心方块时 unbound 的
 *       {@code preRemoveSideEffects} 会把货物掉出来、还会把部件方块复原；</li>
 *   <li>{@code RocketStructure.remove(level, core)} 先清掉全部部件（只清 {@code RocketPartBlockEntity}
 *       认这个核心的），再把核心方块设成空气；发射台（pad）保留在原地；</li>
 *   <li>把实体加进世界，再把原座位上的玩家 {@code startRiding} 到实体上（乘客顺序 = 座位顺序）。</li>
 * </ol>
 *
 * <p>不可逆：全程没有任何「实体变回方块」的路径；之后落地/下船，火箭仍保持实体存在。</p>
 */
public final class LunarRocketMaterializer {

    private LunarRocketMaterializer() {
    }

    public static boolean materialize(ServerLevel level, RocketBlockEntity be) {
        try {
            BlockPos corePos = be.getBlockPos();
            BlockState state = level.getBlockState(corePos);
            if (!(state.getBlock() instanceof RocketBlock block)) {
                return false;
            }
            RocketKind kind;
            if (block.tier() == RocketTier.LUNAR) {
                kind = RocketKind.LUNAR;
            } else if (block.tier() == RocketTier.INTERPLANETARY) {
                kind = RocketKind.PROTON;
            } else {
                return false; // 其它档位不在本工作流内
            }
            if (!be.assembled()) {
                return false; // 没装完的火箭不转换，保留 unbound 原有方块/座位流程
            }
            RocketStructure baseStructure = RocketStructure.of(kind.tier, be.variant());
            if (baseStructure == null) {
                return false;
            }
            BlockPos shift = be.coreShift();
            boolean shifted = shift.getX() != 0 || shift.getY() != 0 || shift.getZ() != 0;
            RocketStructure structure = shifted ? baseStructure.reanchored(shift) : baseStructure;
            if (structure == null || structure.lost(level, corePos) != null) {
                return false;
            }
            if (!state.hasProperty(RocketBlock.FACING)) {
                return false;
            }
            Direction facing = state.getValue(RocketBlock.FACING);
            if (kind == RocketKind.PROTON) {
                facing = Direction.NORTH; // 质子号固定朝北（与 4 个脐带块中心对齐）
            }
            BlockPos base = corePos.below(structure.cabin())
                    .offset(shift.getX(), shift.getY(), shift.getZ());
            float yaw = facing.toYRot();

            LunarRocketEntity rocket = NHEntities.LUNAR_ROCKET.get().create(level);
            if (rocket == null) {
                return false;
            }

            // 入座顺序 = 驾驶位在前，其余座位按布局 allowed 顺序（登月/金星 = LEFT, RIGHT；
            // 火星 OREL = MIDDLE(驾驶), LEFT, RIGHT），对应实体乘客列表顺序
            List<ServerPlayer> crew = new ArrayList<>();
            for (int seat : seatOrder(kind, be.variant())) {
                UUID uuid = be.seatUser(seat);
                if (uuid == null) {
                    continue;
                }
                ServerPlayer p = level.getServer() == null ? null
                        : level.getServer().getPlayerList().getPlayer(uuid);
                if (p != null && p.level() == level) {
                    crew.add(p);
                }
            }

            rocket.moveTo(base.getX() + 0.5, base.getY(), base.getZ() + 0.5, yaw, 0.0F);
            rocket.setYHeadRot(yaw);
            rocket.initFrom(be, kind);

            // 拆方块前清干净 BE：避免货物掉落、避免 disassemble 把部件复原
            be.vacateSeats();
            be.clearContent();
            structure.remove(level, corePos);
            level.setBlock(corePos, Blocks.AIR.defaultBlockState(), 259);

            level.addFreshEntity(rocket);
            for (ServerPlayer p : crew) {
                p.startRiding(rocket, true);
            }
            level.playSound(null, base.getX() + 0.5, base.getY(), base.getZ() + 0.5,
                    SoundEvents.IRON_DOOR_CLOSE, SoundSource.NEUTRAL, 1.0F, 0.6F);
            NewHorizonCore.LOG.info("[LunarRocket] {} 实体化：core={} base={} yaw={} variant={} crew={} fuel={} charge={}",
                    kind.zhName, corePos.toShortString(), base.toShortString(), fmt(yaw), be.variant(),
                    crew.size(), rocket.fuel(), rocket.charge());
            return true;
        } catch (Throwable t) {
            NewHorizonCore.LOG.error("[LunarRocket] 实体化过程出错", t);
            return false;
        }
    }

    /**
     * 入座顺序：驾驶位（{@code layout.driver}）在前，其余 allowed 座位按原顺序跟在后面。
     * 与 {@link LunarRocketEntity#seatIdOf(int)} 互逆：乘客索引 0 = 驾驶位。
     */
    private static int[] seatOrder(RocketKind kind, int variant) {
        me.moltea.unbound.rocket.RocketSeats.Layout layout =
                me.moltea.unbound.rocket.RocketSeats.of(kind.tier, variant);
        if (layout == null || layout.allowed.length == 0) {
            return new int[]{0, 1, 2};
        }
        int[] order = new int[layout.allowed.length];
        int n = 0;
        order[n++] = layout.driver;
        for (int seat : layout.allowed) {
            if (seat != layout.driver && n < order.length) {
                order[n++] = seat;
            }
        }
        return order;
    }

    private static String fmt(float v) {
        return String.format("%.1f", v);
    }
}
