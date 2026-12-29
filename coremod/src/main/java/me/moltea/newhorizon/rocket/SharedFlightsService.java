package me.moltea.newhorizon.rocket;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.network.SharedFlightsPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 多人联机飞行共享 + 主世界火箭高速碰撞（2026-12-22）。
 *
 * <ul>
 *   <li><b>共享</b>：每 2 tick 汇总所有在线玩家正在飞行的火箭（主世界实体 + 虚空航程记录）的完整状态，
 *       通过 {@link SharedFlightsPayload} 广播给全部玩家；客户端星图显示其他玩家位置 / 按 V 看轨道，
 *       虚空表现层在接近时渲染另一枚飞行器，HUD 用它计算对接提示与距离。</li>
 *   <li><b>高速碰撞</b>：每 tick 检查主世界同维度所有在飞火箭（含对接组合体），真实间距 ≤ 半径和且
 *       相对速度 ≥ {@value Docking#COLLISION_SPEED_MPS} m/s 时双方爆炸，驾驶员与全部乘客死亡。
 *       虚空内碰撞由 {@link VoidService} 在推进航程后调用同一判定。</li>
 * </ul>
 */
public final class SharedFlightsService {

    private SharedFlightsService() {
    }

    private static int shareTick;

    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server == null) {
            return;
        }
        checkMainWorldCollisions(server);
        broadcast(server); // 每 tick 广播（20 Hz）：虚空近距渲染/星图位置与对接提示保持平滑实时
    }

    private static void broadcast(MinecraftServer server) {
        List<SharedFlightsPayload.SharedFlight> list = collectFlights(server);
        SharedFlightsPayload payload = new SharedFlightsPayload(list);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            PacketDistributor.sendToPlayer(p, payload);
        }
    }

    /** 汇总当前所有在线玩家正在飞行的火箭（虚空 follower 由 leader 条目代表，避免重复）。 */
    public static List<SharedFlightsPayload.SharedFlight> collectFlights(MinecraftServer server) {
        List<SharedFlightsPayload.SharedFlight> list = new ArrayList<>();
        // 1) 虚空航程记录
        VoidVoyageData data = VoidVoyageData.get(server);
        for (VoidVoyageData.Voyage v : data.all()) {
            if (v.state == null || v.dockLeaderId != null) {
                continue; // follower 由 leader 代表
            }
            ServerPlayer pilot = server.getPlayerList().getPlayer(v.pilot);
            if (pilot == null || !VoidDimension.isVoid(pilot.level())) {
                continue;
            }
            list.add(new SharedFlightsPayload.SharedFlight(
                    entityIdOfVoyage(server, v), v.rocketId, v.pilot,
                    pilot.getScoreboardName(),
                    v.kind == null ? "lunar" : v.kind,
                    v.variant, v.outfitCode, v.stageMask, true,
                    v.originDim == null ? "minecraft:overworld" : v.originDim,
                    v.dockFollowerId != null, v.dockPartnerVariant, v.dockPartnerMask,
                    v.state));
        }
        // 2) 主世界（各维度）在飞实体
        for (ServerLevel level : server.getAllLevels()) {
            String dimId = level.dimension().location().toString();
            for (Entity e : level.getAllEntities()) {
                if (!(e instanceof LunarRocketEntity r)) {
                    continue;
                }
                if (!r.sharingCandidate() || r.isDockedFollower()) {
                    continue;
                }
                ServerPlayer pilot = null;
                for (Entity p : r.getPassengers()) {
                    if (p instanceof ServerPlayer sp) {
                        pilot = sp;
                        if (r.isDriver(sp)) {
                            break;
                        }
                    }
                }
                if (pilot == null) {
                    continue;
                }
                LunarFlight.State st = r.exportFlightState();
                if (st == null) {
                    continue;
                }
                boolean docked = r.isDockedLeader();
                list.add(new SharedFlightsPayload.SharedFlight(
                        r.getId(), r.getUUID(), pilot.getUUID(), pilot.getScoreboardName(),
                        r.kind().idName, r.variant(), r.outfitCode(), r.stageMask(), false, dimId,
                        docked, docked ? r.dockPartnerVariant() : 0, docked ? r.dockPartnerMask() : 0,
                        st));
            }
        }
        return list;
    }

    private static int entityIdOfVoyage(MinecraftServer server, VoidVoyageData.Voyage v) {
        // 优先用运行时记录的真实实体 id（主世界冻结实体）；离线重建时退回 -1
        return VoidService.entityIdForVoyage(server, v.rocketId);
    }

    // ── 主世界高速碰撞 ─────────────────────────────────────────────────────

    private static void checkMainWorldCollisions(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            List<LunarRocketEntity> active = new ArrayList<>();
            for (Entity e : level.getAllEntities()) {
                if (e instanceof LunarRocketEntity r && r.collisionCandidate() && !r.isDockedFollower()) {
                    active.add(r);
                }
            }
            if (active.size() < 2) {
                continue;
            }
            Set<Integer> destroyed = new HashSet<>();
            for (int i = 0; i < active.size(); i++) {
                LunarRocketEntity a = active.get(i);
                if (destroyed.contains(a.getId()) || a.isRemoved()) {
                    continue;
                }
                LunarFlight.State sa = a.exportFlightState();
                if (sa == null) {
                    continue;
                }
                for (int j = i + 1; j < active.size(); j++) {
                    LunarRocketEntity b = active.get(j);
                    if (destroyed.contains(b.getId()) || b.isRemoved()) {
                        continue;
                    }
                    if (a.isDockedWith(b)) {
                        continue; // 已对接的同一组合体内部不判碰撞
                    }
                    LunarFlight.State sb = b.exportFlightState();
                    if (sb == null) {
                        continue;
                    }
                    if (!Docking.isHighSpeedCollision(sa, a.kind(), sb, b.kind())) {
                        continue;
                    }
                    double rel = Docking.relativeSpeed(sa, sb);
                    double dist = Docking.distance(sa, sb);
                    List<LunarRocketEntity> stackA = stackOf(a);
                    List<LunarRocketEntity> stackB = stackOf(b);
                    destroyed.add(a.getId());
                    destroyed.add(b.getId());
                    for (LunarRocketEntity x : stackA) {
                        destroyed.add(x.getId());
                    }
                    for (LunarRocketEntity x : stackB) {
                        destroyed.add(x.getId());
                    }
                    NewHorizonCore.LOG.info("[Collision] 火箭高速相撞：{} (id={}) × {} (id={}) 间距 {} m，相对速度 {} m/s → 双方爆炸",
                            a.kind().zhName, a.getId(), b.kind().zhName, b.getId(),
                            String.format("%.1f", dist), String.format("%.1f", rel));
                    for (LunarRocketEntity x : stackA) {
                        if (!x.isRemoved()) {
                            x.destroyByCollision("与" + b.kind().zhName + "高速相撞（相对速度 "
                                    + String.format("%.1f", rel) + " m/s）");
                        }
                    }
                    for (LunarRocketEntity x : stackB) {
                        if (!x.isRemoved()) {
                            x.destroyByCollision("与" + a.kind().zhName + "高速相撞（相对速度 "
                                    + String.format("%.1f", rel) + " m/s）");
                        }
                    }
                    break;
                }
            }
        }
    }

    /** 对接组合体成员列表（leader+follower；未对接返回仅自己）。 */
    public static List<LunarRocketEntity> stackOf(LunarRocketEntity r) {
        List<LunarRocketEntity> out = new ArrayList<>(2);
        out.add(r);
        LunarRocketEntity partner = r.dockPartnerEntity();
        if (partner != null && partner != r && !partner.isRemoved()) {
            out.add(partner);
        }
        return out;
    }

    /** 给 HUD/其他系统：玩家名（按 UUID）；服务端用。 */
    public static String nameOf(MinecraftServer server, UUID uuid) {
        if (server == null || uuid == null) {
            return "?";
        }
        ServerPlayer p = server.getPlayerList().getPlayer(uuid);
        return p == null ? uuid.toString().substring(0, 8) : p.getScoreboardName();
    }
}
