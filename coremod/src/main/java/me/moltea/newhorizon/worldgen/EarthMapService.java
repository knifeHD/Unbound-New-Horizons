package me.moltea.newhorizon.worldgen;

import java.io.ByteArrayOutputStream;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.network.EarthMapPayload;
import me.moltea.newhorizon.rocket.LunarRocketEntity;
import net.minecraft.core.Holder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 地球贴图生成服务（服务端，2026-12-21 重写 —— 用户定稿「根据种子计算实时地形：按世界种子真实地形采样，
 * 平坦世界就必须是平的」）：
 *
 * <p><b>真实地形</b>：对每个采样列直接调 {@code ChunkGenerator.getBaseColumn(x, z, level, randomState)}
 * 取整列方块状态（不加载区块、纯噪声列），自上而下找到地表最高非空气方块 —— 方块是流体（水/冰水）即记为水面并量水深，
 * 否则为陆地；群系用 {@code BiomeSource.getNoiseBiome} 按种子采样，颜色取群系真实草色/叶色（雪原/沙漠/恶地/海滩按
 * 群系表），并按世界高度叠加雪线与山体明暗（西北光源山体阴影，纯由高度场梯度计算）。</p>
 *
 * <p><b>平坦世界</b>：原版超平坦生成器 {@code FlatLevelSource} 的 {@code getBaseColumn} 返回各层固定方块，采样到的
 * 地表高度处处相等、无水处全为陆地 → 贴图就是一块平坦陆面，真实反映「平坦世界就是平的」。</p>
 *
 * <p>采样网格 {@link #GRID}×{@link #GRID}（当前 72×72），双线性上采样到 {@link #SIZE}×{@link #SIZE} RGBA 圆盘；
 * 计算放在独立后台线程（不阻塞服务端 tick），完成后回主线程下发 {@link EarthMapPayload}。</p>
 */
public final class EarthMapService {

    public static final int SIZE = 192;
    /** 贴图圆盘半径（格）：覆盖发射台周边 ±700 格（火箭环绕半径 160 格完全在内）。 */
    public static final double RADIUS_BLOCKS = 700.0;
    /** 地形采样网格（GRID=72 → 每采样点覆盖约 19.4 格；192px 输出每像素约 7.3 格，双线性上采样足够细腻，
     *  且单次 5184 列噪声采样显著快于 96×96，保证坐上火箭预取后升空前就能算完）。 */
    public static final int GRID = 72;

    private static final Map<UUID, Long> LAST_REQUEST = new ConcurrentHashMap<>();
    /** 同一玩家的请求正在后台计算时，重复请求直接丢弃（防止 1.5 s 冷却内堆出多个重复任务）。 */
    private static final java.util.Set<UUID> IN_FLIGHT = ConcurrentHashMap.newKeySet();
    /** 最近一次计算结果缓存：同一中心（≤8 格）再次请求直接重发，不重算 5184 列。 */
    private record Cached(double cx, double cz, float groundY, byte[] packed, long atMs) {
    }

    private static final Map<UUID, Cached> CACHE = new ConcurrentHashMap<>();
    /** 单线程后台计算（一遍 72×72 噪声列采样约 1~3 s，不占主线程）。 */
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "NH-EarthMap");
        t.setDaemon(true);
        return t;
    });

    private EarthMapService() {
    }

    public static void handleRequest(ServerPlayer player, double reqX, double reqZ) {
        long now = System.currentTimeMillis();
        Long prev = LAST_REQUEST.get(player.getUUID());
        if (prev != null && now - prev < 1500L) {
            return;
        }
        LAST_REQUEST.put(player.getUUID(), now);
        if (LAST_REQUEST.size() > 128) {
            LAST_REQUEST.entrySet().removeIf(e -> now - e.getValue() > 600_000L);
        }

        ServerLevel level = player.server.overworld();
        ChunkGenerator gen = level.getChunkSource().getGenerator();
        RandomState randomState = level.getChunkSource().randomState();
        // 坐在火箭上时以发射台为中心（环绕运动的圆盘中心固定 = 发射台，下方地球始终完整覆盖火箭）
        double cx;
        double cz;
        double groundHint = Double.NaN;
        if (player.getVehicle() instanceof LunarRocketEntity rocket) {
            cx = Math.floor(rocket.launchPadX()) + 0.5;
            cz = Math.floor(rocket.launchPadZ()) + 0.5;
            groundHint = rocket.launchPadY();
        } else {
            cx = Math.floor(reqX) + 0.5;
            cz = Math.floor(reqZ) + 0.5;
        }
        final UUID pid = player.getUUID();
        final double fcx = cx;
        final double fcz = cz;
        final double fGround = groundHint;
        final MinecraftServer server = player.server;
        final String who = player.getScoreboardName();

        // 1) 结果缓存命中（同一中心 ≤8 格且 10 分钟内）：直接重发，零计算
        Cached cached = CACHE.get(pid);
        if (cached != null && Math.abs(cached.cx - fcx) < 8.0 && Math.abs(cached.cz - fcz) < 8.0
                && now - cached.atMs < 600_000L) {
            PacketDistributor.sendToPlayer(player, new EarthMapPayload(fcx, fcz, cached.groundY,
                    (float) RADIUS_BLOCKS, SIZE, level.getServer().getWorldData().isFlatWorld(), cached.packed));
            return;
        }
        // 2) 同一玩家已有任务在算：丢弃本次请求，算完会直接推送
        if (!IN_FLIGHT.add(pid)) {
            return;
        }
        WORKER.submit(() -> {
            boolean handedOff = false;
            try {
                long t0 = System.nanoTime();
                double[] groundOut = new double[]{fGround};
                byte[] raw = computeTerrain(level, gen, randomState, fcx, fcz, groundOut);
                float gy = (float) groundOut[0];
                byte[] packed = deflate(raw);
                long ms = (System.nanoTime() - t0) / 1_000_000L;
                handedOff = true;
                server.execute(() -> {
                    try {
                        ServerPlayer p = server.getPlayerList().getPlayer(pid);
                        if (p != null) {
                            CACHE.put(pid, new Cached(fcx, fcz, gy, packed, System.currentTimeMillis()));
                            if (CACHE.size() > 64) {
                                long cut = System.currentTimeMillis() - 600_000L;
                                CACHE.entrySet().removeIf(e -> e.getValue().atMs < cut);
                            }
                            PacketDistributor.sendToPlayer(p, new EarthMapPayload(fcx, fcz, gy, (float) RADIUS_BLOCKS, SIZE,
                                    level.getServer().getWorldData().isFlatWorld(), packed));
                        }
                        NewHorizonCore.LOG.info("[Earth] 种子地形贴图生成：玩家 {} 中心 ({}, {}) 耗时 {} ms，{} 字节 → 压缩 {} 字节{}",
                                who, fcx, fcz, ms, raw.length, packed.length,
                                gen.getClass().getSimpleName().contains("Flat") ? "（平坦世界生成器：地表恒定）" : "");
                    } finally {
                        IN_FLIGHT.remove(pid);
                    }
                });
            } catch (Throwable t) {
                NewHorizonCore.LOG.error("[Earth] 地形贴图生成失败", t);
            } finally {
                if (!handedOff) {
                    IN_FLIGHT.remove(pid);
                }
            }
        });
    }

    /** 采样生成 SIZE×SIZE RGBA（A=255 陆地 / 0 水面）。 */
    private static byte[] computeTerrain(ServerLevel level, ChunkGenerator gen, RandomState rs,
                                         double cx, double cz, double[] groundOut) {
        final int n = GRID;
        final int size = SIZE;
        int[] height = new int[n * n];        // 地表最高非空气方块 Y（含水）
        int[] waterDepth = new int[n * n];    // 水柱厚度（0=陆地）
        int[] rgb = new int[n * n];           // 0xRRGGBB 基础色
        boolean[] land = new boolean[n * n];

        final int minY = level.getMinBuildHeight();
        final int topY = level.getMaxBuildHeight() - 1;
        final double step = 2.0 * RADIUS_BLOCKS / n;

        // 1) 逐列真实采样：噪声列方块状态 + 群系（纯种子函数，不加载区块）
        for (int j = 0; j < n; j++) {
            double dz = -RADIUS_BLOCKS + (j + 0.5) * step;
            int wz = Mth.floor(cz + dz);
            for (int i = 0; i < n; i++) {
                double dx = -RADIUS_BLOCKS + (i + 0.5) * step;
                int wx = Mth.floor(cx + dx);
                int idx = j * n + i;
                NoiseColumn col = gen.getBaseColumn(wx, wz, level, rs);
                int surf = minY;
                int depth = 0;
                boolean isWater = false;
                for (int y = topY; y >= minY; y--) {
                    BlockState st = col.getBlock(y);
                    if (st.isAir()) {
                        continue;
                    }
                    surf = y;
                    if (!st.getFluidState().isEmpty() && st.getFluidState().isSource()) {
                        isWater = true;
                        // 往下数水柱厚度（上限 96：再深一律按深海算）
                        for (int k = y - 1; k >= minY && k > y - 96; k--) {
                            BlockState below = col.getBlock(k);
                            if (below.isAir() || below.getFluidState().isEmpty()) {
                                break;
                            }
                            depth++;
                        }
                    }
                    break;
                }
                height[idx] = surf;
                waterDepth[idx] = isWater ? depth + 1 : 0;
                land[idx] = !isWater;
                Holder<Biome> holder = gen.getBiomeSource().getNoiseBiome(
                        wx >> 2, Mth.clamp(surf, minY, topY) >> 2, wz >> 2, rs.sampler());
                Biome biome = holder.value();
                String path = holder.unwrapKey().map(k -> k.location().getPath()).orElse("");
                rgb[idx] = surfaceColor(biome, path, wx, wz, surf, isWater);
            }
        }

        // 地表基准高度（世界 Y）：火箭乘坐时用发射台 padY；否则取贴图中心采样列的地表高度
        if (Double.isNaN(groundOut[0])) {
            groundOut[0] = height[(n / 2) * n + (n / 2)];
        }

        // 2) 平坦判定：所有采样陆地高度相同 → 不做山体阴影（超平坦世界就是一块平色）
        int hMin = Integer.MAX_VALUE;
        int hMax = Integer.MIN_VALUE;
        for (int k = 0; k < n * n; k++) {
            if (land[k]) {
                hMin = Math.min(hMin, height[k]);
                hMax = Math.max(hMax, height[k]);
            }
        }
        boolean flatWorld = (hMax - hMin) <= 1;

        // 3) 上采样到 SIZE×SIZE：高度/水深/颜色做双线性插值，叠加山体阴影与水面深浅
        byte[] out = new byte[size * size * 4];
        for (int py = 0; py < size; py++) {
            double gy = (py + 0.5) / size * n - 0.5;
            int j0 = Mth.clamp((int) Math.floor(gy), 0, n - 1);
            int j1 = Math.min(n - 1, j0 + 1);
            double fy = Mth.clamp(gy - j0, 0.0, 1.0);
            for (int px = 0; px < size; px++) {
                double gx = (px + 0.5) / size * n - 0.5;
                int i0 = Mth.clamp((int) Math.floor(gx), 0, n - 1);
                int i1 = Math.min(n - 1, i0 + 1);
                double fx = Mth.clamp(gx - i0, 0.0, 1.0);
                int a00 = j0 * n + i0, a10 = j0 * n + i1, a01 = j1 * n + i0, a11 = j1 * n + i1;
                double w00 = (1 - fx) * (1 - fy), w10 = fx * (1 - fy), w01 = (1 - fx) * fy, w11 = fx * fy;

                // 陆地度：按采样点水体权重插值（边缘自然海岸线过渡）
                double landW = (land[a00] ? w00 : 0) + (land[a10] ? w10 : 0) + (land[a01] ? w01 : 0) + (land[a11] ? w11 : 0);
                double landAmt = landW;
                // 基础色（只混合同类型：全陆或全水；混合点用按陆地度的颜色插值）
                int base = blendColor(rgb, land, a00, a10, a01, a11, w00, w10, w01, w11, landAmt >= 0.5);
                double r = ((base >> 16) & 0xFF);
                double g = ((base >> 8) & 0xFF);
                double b = (base & 0xFF);

                // 高度场（按列插值，水面高度用海面 surf；陆地用真实地表）
                double hC = height[a00] * w00 + height[a10] * w10 + height[a01] * w01 + height[a11] * w11;
                double depthC = waterDepth[a00] * w00 + waterDepth[a10] * w10 + waterDepth[a01] * w01 + waterDepth[a11] * w11;

                if (landAmt < 0.5) {
                    // 海洋：深度分档（浅海偏青绿 → 深海藏蓝），水下地形按深度场轻微明暗
                    double d = Math.max(0.0, depthC - 0.5);
                    float t1 = (float) Math.min(1.0, d / 18.0);
                    float t2 = (float) Math.min(1.0, d / 48.0);
                    double wr = lerp(lerp(56, 26, t1), 9, t2);
                    double wg = lerp(lerp(124, 78, t1), 34, t2);
                    double wb = lerp(lerp(160, 134, t1), 86, t2);
                    int o = (py * size + px) * 4;
                    out[o] = (byte) clamp255(wr);
                    out[o + 1] = (byte) clamp255(wg);
                    out[o + 2] = (byte) clamp255(wb);
                    out[o + 3] = 0;
                } else {
                    // 山体阴影：西北光源，由高度场梯度（格/列）给明暗（平坦世界 hMax-hMin≤1 → 恒 1.0）
                    double shade = 1.0;
                    if (!flatWorld) {
                        int jm = Math.max(0, j0 - 1), jp = Math.min(n - 1, j0 + 1);
                        int im = Math.max(0, i0 - 1), ip = Math.min(n - 1, i0 + 1);
                        double dhx = height[j0 * n + ip] - height[j0 * n + im];
                        double dhz = height[jp * n + i0] - height[jm * n + i0];
                        // 西北向光：西(-x)与北(-z)抬高更亮、东南更低
                        shade = 1.0 + 0.055 * (dhx + dhz);
                        shade = Math.max(0.62, Math.min(1.24, shade));
                    }
                    // 陆地 alpha：边缘按陆/水权重保留海陆硬边感（>=0.5 全陆），颜色乘阴影
                    r *= shade;
                    g *= shade;
                    b *= shade;
                    int o = (py * size + px) * 4;
                    out[o] = (byte) clamp255(r);
                    out[o + 1] = (byte) clamp255(g);
                    out[o + 2] = (byte) clamp255(b);
                    out[o + 3] = (byte) 255;
                }
            }
        }
        return out;
    }

    private static int blendColor(int[] rgb, boolean[] land, int a00, int a10, int a01, int a11,
                                  double w00, double w10, double w01, double w11, boolean wantLand) {
        double r = 0, g = 0, b = 0, ws = 0;
        int[] ids = {a00, a10, a01, a11};
        double[] ws4 = {w00, w10, w01, w11};
        for (int k = 0; k < 4; k++) {
            if (land[ids[k]] == wantLand) {
                int c = rgb[ids[k]];
                r += ((c >> 16) & 0xFF) * ws4[k];
                g += ((c >> 8) & 0xFF) * ws4[k];
                b += (c & 0xFF) * ws4[k];
                ws += ws4[k];
            }
        }
        if (ws < 1.0E-6) {
            return rgb[a00];
        }
        int ir = clamp255(r / ws), ig = clamp255(g / ws), ib = clamp255(b / ws);
        return (ir << 16) | (ig << 8) | ib;
    }

    /**
     * 群系真实地表色（水另算）：默认用群系自带草色与叶色按 62/38 混出植被底色；
     * 沙漠/恶地/海滩/雪原/石山/雪线等按群系名与温度/高度特例修正 —— 颜色随种子群系真实变化。
     */
    private static int surfaceColor(Biome biome, String path, int wx, int wz, int height, boolean water) {
        if (water) {
            return 0x1C4E84;
        }
        float temp = biome.getBaseTemperature();
        int grass = biome.getGrassColor(wx, wz);
        int foliage = biome.getFoliageColor();
        int r = (int) (0.62 * ((grass >> 16) & 0xFF) + 0.38 * ((foliage >> 16) & 0xFF));
        int g = (int) (0.62 * ((grass >> 8) & 0xFF) + 0.38 * ((foliage >> 8) & 0xFF));
        int b = (int) (0.62 * (grass & 0xFF) + 0.38 * (foliage & 0xFF));

        // 沙漠 / 恶地 / 海滩：沙与陶土色（草色在这些群系不代表地表）
        if (path.contains("desert")) {
            r = 214; g = 196; b = 138;
        } else if (path.contains("badlands") || path.contains("mesa")) {
            r = 174; g = 98; b = 62;
        } else if (path.contains("beach") || path.contains("shore")) {
            r = 224; g = 212; b = 164;
        } else if (path.contains("stony") || path.contains("windswept") || path.contains("mountain")
                || path.contains("peaks") || path.contains("grove")) {
            r = 128; g = 124; b = 118;
        } else if (path.contains("swamp") || path.contains("mangrove")) {
            r = 78; g = 102; b = 60;
        } else if (path.contains("snowy") || path.contains("frozen") || path.contains("ice")
                || path.contains("snow") || path.contains("cold")) {
            r = 228; g = 236; b = 242;
        }
        // 高山雪线（不论群系，够高就盖雪；越冷雪线越低）
        double snowLine = 104.0 + temp * 46.0;
        if (height > snowLine) {
            double t = Math.min(1.0, (height - snowLine) / 22.0);
            r = (int) lerp(r, 232, t);
            g = (int) lerp(g, 240, t);
            b = (int) lerp(b, 246, t);
        }
        return (clamp255(r) << 16) | (clamp255(g) << 8) | clamp255(b);
    }

    private static double lerp(double a, double b, double t) {
        return a + (b - a) * t;
    }

    private static int clamp255(double v) {
        return (int) Math.max(0.0, Math.min(255.0, v + 0.5));
    }

    public static byte[] deflate(byte[] raw) {
        Deflater def = new Deflater(Deflater.BEST_SPEED);
        def.setInput(raw);
        def.finish();
        ByteArrayOutputStream bos = new ByteArrayOutputStream(raw.length / 4);
        byte[] buf = new byte[8192];
        while (!def.finished()) {
            int n = def.deflate(buf);
            if (n > 0) {
                bos.write(buf, 0, n);
            }
        }
        def.end();
        return bos.toByteArray();
    }

    /** 客户端解压（EarthClient 调用）。 */
    public static byte[] inflate(byte[] packed, int expected) {
        Inflater inf = new Inflater();
        inf.setInput(packed);
        ByteArrayOutputStream bos = new ByteArrayOutputStream(expected);
        byte[] buf = new byte[8192];
        try {
            while (!inf.finished()) {
                int n = inf.inflate(buf);
                if (n > 0) {
                    bos.write(buf, 0, n);
                    if (bos.size() > expected) {
                        break;
                    }
                } else if (inf.needsInput() || inf.needsDictionary()) {
                    break;
                }
            }
        } catch (Exception e) {
            return new byte[0];
        } finally {
            inf.end();
        }
        return bos.toByteArray();
    }
}
