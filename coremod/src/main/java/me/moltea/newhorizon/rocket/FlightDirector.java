package me.moltea.newhorizon.rocket;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.network.DissolvePayload;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 服务端飞行调度（航线 B：飞行计划 → 3D 过场/倒计时 → 溶解遮罩 → 黑屏里切维度 → 融出）。
 *
 * <p>状态机（每名驾驶员一条 {@link Active}）：
 * <ol>
 *   <li>{@code CUTSCENE}：等 {@code cutsceneTicks} 归零（客户端此时在播 3D 过场；0 = 直接进下一步）；</li>
 *   <li>预载目标维度落点区块 + 求安全落点，向客户端发 {@link DissolvePayload#OUT}；</li>
 *   <li>{@code FADE_OUT}：等客户端回执 {@code DissolveAckPayload}（= 它的屏幕已被黑色噪声完全盖住）；</li>
 *   <li>收到回执：把驾驶员（连同所乘载具/整箭）传送到目标维度落点，回 {@link DissolvePayload#RELEASE} 让客户端融出新画面；</li>
 *   <li>回执超时（{@link FlightPlan#ACK_TIMEOUT}）：兜底强传并放行，避免玩家卡在黑屏里。</li>
 * </ol>
 *
 * <p>不做逐帧物理：轨迹/落点在计划里一次算好，这里只按 tick 推进阶段。</p>
 */
public final class FlightDirector {

    private FlightDirector() {
    }

    private enum State {
        CUTSCENE, FADE_OUT
    }

    private static final class Active {
        final UUID pilot;
        final FlightPlan plan;
        State state;
        int timer;
        BlockPos landing;

        Active(UUID pilot, FlightPlan plan) {
            this.pilot = pilot;
            this.plan = plan;
            this.state = State.CUTSCENE;
            this.timer = plan.cutsceneTicks();
        }
    }

    private static final Map<UUID, Active> ACTIVE = new HashMap<>();

    /** 提交一条飞行计划（服务端主线程调用）。 */
    public static void start(ServerPlayer pilot, FlightPlan plan) {
        ACTIVE.put(pilot.getUUID(), new Active(pilot.getUUID(), plan));
        NewHorizonCore.LOG.info("[NH-Flight] 计划开始：{} → {} 经纬 {}/{} 过场 {}t 溶解 {}t/{}t seed={}",
                pilot.getScoreboardName(), plan.planetId(), plan.lonDeg(), plan.latDeg(),
                plan.cutsceneTicks(), plan.fadeOutTicks(), plan.fadeInTicks(), plan.seed());
    }

    public static boolean isFlying(UUID player) {
        return ACTIVE.containsKey(player);
    }

    /** 取消某玩家的飞行（断线/死亡时清状态）。 */
    public static void cancel(UUID player) {
        ACTIVE.remove(player);
    }

    /** 服务端 tick（在 NewHorizonCore 构造器里挂到 NeoForge.EVENT_BUS）。 */
    public static void onServerTick(ServerTickEvent.Post event) {
        if (ACTIVE.isEmpty()) {
            return;
        }
        MinecraftServer server = event.getServer();
        List<UUID> done = new ArrayList<>();
        for (Active a : new ArrayList<>(ACTIVE.values())) {
            ServerPlayer pilot = server.getPlayerList().getPlayer(a.pilot);
            if (pilot == null) {
                continue; // 玩家不在线：保留状态，等他回来再续
            }
            a.timer--;
            if (a.state == State.CUTSCENE) {
                if (a.timer <= 0) {
                    ServerLevel target = server.getLevel(a.plan.targetDim());
                    if (target == null) {
                        fail(pilot, a, done, "目标维度不存在：" + a.plan.targetDim().location());
                        continue;
                    }
                    a.landing = preloadAndResolve(target, a.plan);
                    PacketDistributor.sendToPlayer(pilot, new DissolvePayload(DissolvePayload.OUT, a.plan.fadeOutTicks()));
                    a.state = State.FADE_OUT;
                    a.timer = FlightPlan.ACK_TIMEOUT;
                    NewHorizonCore.LOG.info("[NH-Flight] 开始无缝太空桥转场：{} → {}，落点 {}",
                            pilot.getScoreboardName(), a.plan.planetId(), a.landing);
                }
            } else if (a.state == State.FADE_OUT && a.timer <= 0) {
                // 客户端没回执（卡死/丢包/版本不一致）：兜底强传 + 放行
                NewHorizonCore.LOG.warn("[NH-Flight] 等待黑屏回执超时，兜底强传：{}", pilot.getScoreboardName());
                arrive(pilot, a);
                done.add(a.pilot);
            }
        }
        for (UUID id : done) {
            ACTIVE.remove(id);
        }
    }

    /** 客户端回执：屏幕已被黑色噪声完全盖住。 */
    public static void onClientCovered(ServerPlayer player) {
        Active a = ACTIVE.get(player.getUUID());
        if (a == null || a.state != State.FADE_OUT) {
            return;
        }
        arrive(player, a);
        ACTIVE.remove(player.getUUID());
    }

    private static void arrive(ServerPlayer pilot, Active a) {
        boolean ok = teleportCrew(pilot, a.plan, a.landing);
        PacketDistributor.sendToPlayer(pilot, new DissolvePayload(DissolvePayload.RELEASE, a.plan.fadeInTicks()));
        NewHorizonCore.LOG.info("[NH-Flight] 抵达 {}：落点 {}（{}）", a.plan.planetId(), a.landing, ok ? "成功" : "失败");
    }

    private static void fail(ServerPlayer pilot, Active a, List<UUID> done, String why) {
        pilot.sendSystemMessage(net.minecraft.network.chat.Component.literal("飞行中止：" + why));
        PacketDistributor.sendToPlayer(pilot, new DissolvePayload(DissolvePayload.RELEASE, 1));
        NewHorizonCore.LOG.error("[NH-Flight] 飞行中止：{} {}", pilot.getScoreboardName(), why);
        done.add(a.pilot);
    }

    /** 同步加载落点周围 3×3 区块并求落点（在黑屏开始前做，生成卡顿被遮罩盖住）。 */
    private static BlockPos preloadAndResolve(ServerLevel target, FlightPlan plan) {
        BlockPos landing = plan.resolveLanding(target);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                PlanetDefs.ensureLoaded(target, landing.getX() + dx * 16, landing.getZ() + dz * 16);
            }
        }
        return landing;
    }

    /**
     * 把驾驶员（以及他所乘的载具 / 整箭实体，含其他乘客）整体送到目标维度落点。
     * 先拆乘客关系再跨维度传送再重新挂载，避免乘客留在旧维度或位置错乱。
     */
    private static boolean teleportCrew(ServerPlayer pilot, FlightPlan plan, BlockPos landing) {
        ServerLevel target = pilot.getServer().getLevel(plan.targetDim());
        if (target == null) {
            pilot.sendSystemMessage(net.minecraft.network.chat.Component.literal("飞行中止：目标维度不存在 " + plan.targetDim().location()));
            return false;
        }
        if (landing == null) {
            landing = plan.resolveLanding(target);
        }
        double x = landing.getX() + 0.5;
        double y = landing.getY();
        double z = landing.getZ() + 0.5;

        Entity vehicle = pilot.getVehicle();
        if (vehicle == null) {
            pilot.teleportTo(target, x, y, z, Set.of(), pilot.getYRot(), pilot.getXRot());
            return true;
        }

        List<Entity> passengers = new ArrayList<>(vehicle.getPassengers());
        for (Entity p : passengers) {
            p.stopRiding();
        }
        vehicle.stopRiding();

        Entity moved = vehicle;
        if (vehicle.level() != target) {
            Entity after = vehicle.changeDimension(new DimensionTransition(target,
                    new Vec3(x, y, z), Vec3.ZERO, vehicle.getYRot(), vehicle.getXRot(), DimensionTransition.DO_NOTHING));
            if (after != null) {
                moved = after;
            }
        } else {
            vehicle.teleportTo(x, y, z);
        }

        pilot.teleportTo(target, x, y, z, Set.of(), pilot.getYRot(), pilot.getXRot());

        for (Entity p : passengers) {
            if (p == pilot) {
                continue;
            }
            if (p.level() != target) {
                p.changeDimension(new DimensionTransition(target, new Vec3(x, y, z), Vec3.ZERO,
                        p.getYRot(), p.getXRot(), DimensionTransition.DO_NOTHING));
            }
            p.startRiding(moved, true);
        }
        pilot.startRiding(moved, true);
        return true;
    }
}
