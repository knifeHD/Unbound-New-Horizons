package me.moltea.newhorizon.rocket;

import java.util.ArrayList;
import java.util.List;

import me.moltea.newhorizon.compat.VenusSuitModuleBridge;
import me.moltea.newhorizon.network.VenusQuakePayload;
import me.moltea.newhorizon.registry.NHParticles;
import me.moltea.newhorizon.worldgen.VenusGeoField;
import me.moltea.newhorizon.worldgen.VenusVolcanoField;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 金星活火山固定喷发调度（服务端，每秒推进一次）。
 *
 * <ul>
 *   <li><b>固定喷发</b>：{@link VenusVolcanoField.Volcano#erupting(double)} 按维度游戏时间
 *       取模判定，周期 240~360 秒、喷发 50 秒，重启后时刻一致；</li>
 *   <li><b>剧烈震动</b>：向附近玩家推 {@link VenusQuakePayload}（相机高频抖动 + 轰鸣）；</li>
 *   <li><b>岩浆粒子</b>：高空抛物线下落，按确定性落点判定火焰伤害与点燃；</li>
 *   <li><b>下沉剧毒烟雾</b>：在火山口上方生成重质毒气云，每秒下降 1.2 格、横向扩散；
 *       玩家在云内且未装宇航服毒气过滤模块时受毒伤＋中毒，装模块则免疫。</li>
 * </ul>
 *
 * <p>零 {@code me.moltea.unbound.*} 编译期依赖：防毒判定走
 * {@link VenusSuitModuleBridge} 反射；未装 unbound 时火山机制照常运行。</p>
 */
public final class VenusVolcanoService {

    private static final ResourceKey<Level> VENUS_KEY = ResourceKey.create(Registries.DIMENSION,
            ResourceLocation.fromNamespaceAndPath("unbound", "venus"));

    private static final double QUAKE_RANGE = 6500.0;
    private static final double BOMB_RANGE = 2600.0;
    private static final double CLOUD_FALL = 1.2;
    private static final int CLOUD_MAX_AGE = 110;

    private record SmokeCloud(double x, double z, double y, double radius, int age, long seed) {
    }

    private static final List<SmokeCloud> CLOUDS = new ArrayList<>();

    private VenusVolcanoService() {
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % 20 != 0) {
            return;
        }
        ServerLevel level = event.getServer().getLevel(VENUS_KEY);
        if (level == null) {
            CLOUDS.clear();
            return;
        }
        if (level.players().isEmpty()) {
            CLOUDS.clear();
            return;
        }
        double seconds = level.getGameTime() / 20.0;
        boolean spawnCloud = ((int) seconds) % 2 == 0;
        int tick = (int) seconds;

        // 1) 已有毒烟云下沉、扩散、渲染与伤害判定
        List<SmokeCloud> nextClouds = new ArrayList<>();
        for (SmokeCloud c : CLOUDS) {
            double y = c.y() - CLOUD_FALL;
            double radius = c.radius() + 0.35;
            int age = c.age() + 1;
            if (age >= CLOUD_MAX_AGE) {
                continue;
            }
            SmokeCloud nc = new SmokeCloud(c.x(), c.z(), y, radius, age, c.seed());
            // 云团视觉：缓慢下沉并扩散
            for (int i = 0; i < 8; i++) {
                double a = (i * 2.39996 + c.seed() * 0.11);
                double rr = radius * Math.sqrt(VenusGeoField.hash01((long) c.seed(), i, 5101));
                level.sendParticles(NHParticles.VENUS_TOXIC_SMOKE.get(),
                        c.x() + Math.cos(a) * rr, y + (i % 3 - 1) * 4.0, c.z() + Math.sin(a) * rr,
                        1, 0.0, -0.12, 0.0, 0.02);
            }
            // 剧毒伤害（过滤模块可免疫）
            for (ServerPlayer player : level.players()) {
                if (player.isSpectator() || VenusSuitModuleBridge.hasFilter(player)) {
                    continue;
                }
                double dx = player.getX() - nc.x(), dz = player.getZ() - nc.z();
                if (dx * dx + dz * dz <= nc.radius() * nc.radius()
                        && player.getY() >= nc.y() - 14.0 && player.getY() <= nc.y() + 14.0) {
                    player.hurt(level.damageSources().magic(), 1.5F);
                    player.addEffect(new MobEffectInstance(MobEffects.POISON, 120, 1));
                }
            }
            nextClouds.add(nc);
        }
        CLOUDS.clear();
        CLOUDS.addAll(nextClouds);

        // 2) 逐玩家检查附近活火山喷发
        for (ServerPlayer player : level.players()) {
            if (player.isSpectator()) {
                continue;
            }
            VenusVolcanoField.forEachNear(player.getX(), player.getZ(), QUAKE_RANGE, v -> {
                if (!v.erupting(seconds)) {
                    return;
                }
                double dist = Math.hypot(player.getX() - v.cx(), player.getZ() - v.cz());
                float intensity = (float) Math.max(0.12, Math.min(1.0, 1.0 - dist / QUAKE_RANGE));
                // 剧烈震动（每 2 秒一发，避免客户端抖动叠加过猛）
                if (tick % 2 == 0) {
                    PacketDistributor.sendToPlayer(player,
                            new VenusQuakePayload(intensity, 24, v.ix() * 131L ^ v.iz() * 977L));
                }
                if (dist > BOMB_RANGE + 1200.0) {
                    return;
                }
                int surfaceY = level.getHeight(Heightmap.Types.WORLD_SURFACE,
                        (int) Math.round(v.cx()), (int) Math.round(v.cz()));
                if (surfaceY <= 0) {
                    surfaceY = 120;
                }
                // 喷口高速喷流
                level.sendParticles(NHParticles.VENUS_VENT_JET.get(),
                        v.cx(), surfaceY + 2.0, v.cz(), 32, 36.0, 7.0, 36.0, 0.04);
                // 高空岩浆弹：确定性落点（每秒 2 颗），从天而降并伤害玩家
                for (int b = 0; b < 2; b++) {
                    long salt = (long) tick * 2 + b + 4001;
                    double ang = VenusGeoField.hash01(v.ix(), v.iz(), (int) salt) * Math.PI * 2.0;
                    double r = 180.0 + 2200.0 * VenusGeoField.hash01(v.ix(), v.iz(), (int) salt + 37);
                    double lx = v.cx() + Math.cos(ang) * r;
                    double lz = v.cz() + Math.sin(ang) * r;
                    double startY = surfaceY + 115.0;
                    level.sendParticles(NHParticles.VENUS_LAVA_BOMB.get(),
                            lx, startY, lz, 6, 1.6, -1.4, 1.6, 0.06);
                    double pdx = player.getX() - lx, pdz = player.getZ() - lz;
                    if (pdx * pdx + pdz * pdz < 25.0 && player.getY() >= surfaceY - 10.0
                            && player.getY() <= startY + 10.0) {
                        player.hurt(level.damageSources().onFire(), 4.0F);
                        player.setRemainingFireTicks(80);
                    }
                }
            });
        }

        // 3) 在喷发火山口上方生成新的下沉毒烟云（每 2 秒 1 朵）
        if (spawnCloud) {
            for (ServerPlayer player : level.players()) {
                VenusVolcanoField.forEachNear(player.getX(), player.getZ(), QUAKE_RANGE, v -> {
                    if (!v.erupting(seconds)) {
                        return;
                    }
                    int surfaceY = level.getHeight(Heightmap.Types.WORLD_SURFACE,
                            (int) Math.round(v.cx()), (int) Math.round(v.cz()));
                    if (surfaceY <= 0) {
                        surfaceY = 120;
                    }
                    CLOUDS.add(new SmokeCloud(v.cx(), v.cz(), surfaceY + 108.0, 120.0, 0,
                            v.ix() * 733L ^ v.iz() * 199L ^ tick));
                });
            }
        }
    }
}
