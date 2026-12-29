package me.moltea.newhorizon.worldgen;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Locale;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.IntStream;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.network.PlanetMapPayload;
import me.moltea.newhorizon.rocket.PlanetDefs;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 全部星球维度「真实种子 → 真实群系 → 等经纬动态贴图」生成服务（2026-12-23 重做，17:3x 加大分辨率与真实群系配色）。
 *
 * <p>地球（512×256）与月球（256×128）优先生成，其余星球 128×64；每颗星球按行并行采样（后台线程池），
 * 完成后在主线程广播 {@link PlanetMapPayload}；星图球体、星图群系读数、虚空场景背景星球共用同一张图。</p>
 *
 * <ul>
 *   <li><b>地球</b>：真实 {@code BiomeSource.getNoiseBiome} 按世界种子采样（不再用昂贵的 getBaseColumn：
 *       实测主世界 getBaseColumn 约 7ms/列，128×64 要 60 秒），按真实群系类别着色 ——
 *       海洋/河流用真实海洋群系（深海/冷水/温水/冰海）配色，陆地用该群系真实
 *       {@code getGrassColor/getFoliageColor} + 温度/特殊群系（沙漠/恶地/海滩/沼泽/雪原/石山）配色，
 *       和实机世界/本地高精度贴图（EarthMapService）同一套草地色，不再把陆地当石头灰色；</li>
 *   <li><b>月球/火星/金星/水星/谷神星等</b>：真实种子 {@code getBaseColumn} 取地形高度 + 真实群系；
 *       按该维度真实群系名（moon_maria / moon_highlands / moon_crater …）配色 + 真实高度坡向明暗；</li>
 *   <li>经纬度与游戏落点映射完全一致：PlanetDefs.landingXZ()；贴图行 0 = 北极（lat +90）。</li>
 * </ul>
 */
public final class PlanetMapService {

    private static final int W_EARTH = 512, H_EARTH = 256;
    private static final int W_MOON = 512, H_MOON = 256;
    private static final int W_BODY = 128, H_BODY = 64;

    private record Ready(int version, PlanetMapPayload payload) {
    }

    private static final Map<String, Ready> READY = new ConcurrentHashMap<>();
    private static final Map<UUID, Map<String, Integer>> SENT = new ConcurrentHashMap<>();
    private static final java.util.Set<UUID> ONLINE = ConcurrentHashMap.newKeySet();

    private static final AtomicBoolean STARTED = new AtomicBoolean(false);
    private static volatile MinecraftServer lastServer;
    private static ExecutorService pool;
    private static int versionCounter = 0;
    private static int pushCooldown = 0;

    private PlanetMapService() {
    }

    /** 每服务器 tick 调用（挂在 VoidService.onServerTick 开头）：启动后台生成并给在线玩家补发已完成贴图。 */
    public static void tick(MinecraftServer server) {
        if (server == null) {
            return;
        }
        if (server != lastServer) {
            synchronized (PlanetMapService.class) {
                if (server != lastServer) {
                    lastServer = server;
                    READY.clear();
                    SENT.clear();
                    ONLINE.clear();
                    STARTED.set(false);
                    if (pool != null) {
                        pool.shutdownNow();
                        pool = null;
                    }
                    versionCounter = 0;
                }
            }
        }
        if (!STARTED.get() && server.getTickCount() > 20) {
            if (STARTED.compareAndSet(false, true)) {
                startGeneration(server);
            }
        }
        if (READY.isEmpty()) {
            return;
        }
        if (--pushCooldown > 0) {
            return;
        }
        pushCooldown = 10;
        List<ServerPlayer> players = server.getPlayerList().getPlayers();
        java.util.Set<UUID> nowOnline = new java.util.HashSet<>();
        for (ServerPlayer p : players) {
            UUID id = p.getUUID();
            nowOnline.add(id);
            if (ONLINE.add(id)) {
                SENT.remove(id); // 新上线/重连：重发全部已就绪贴图
            }
            Map<String, Integer> sent = SENT.computeIfAbsent(id, k -> new ConcurrentHashMap<>());
            for (Map.Entry<String, Ready> e : READY.entrySet()) {
                Ready r = e.getValue();
                Integer old = sent.get(e.getKey());
                if (old == null || old != r.version) {
                    PacketDistributor.sendToPlayer(p, r.payload);
                    sent.put(e.getKey(), r.version);
                }
            }
        }
        ONLINE.retainAll(nowOnline);
        if (nowOnline.isEmpty()) {
            SENT.clear();
        }
    }

    private record Task(String bodyId, String planetId, ServerLevel level) {
    }

    private static void startGeneration(MinecraftServer server) {
        List<Task> tasks = new ArrayList<>();
        List<Task> priority = new ArrayList<>();
        for (String pid : PlanetDefs.ids()) {
            PlanetDefs.Planet def = PlanetDefs.get(pid);
            if (def == null) {
                continue;
            }
            ServerLevel lv;
            try {
                lv = server.getLevel(def.dim());
            } catch (Throwable t) {
                continue;
            }
            if (lv == null) {
                continue;
            }
            String bodyId = "hub".equals(pid) ? "earth" : pid;
            Task task = new Task(bodyId, pid, lv);
            if ("earth".equals(bodyId) || "moon".equals(bodyId)) {
                priority.add(task);
            } else {
                tasks.add(task);
            }
        }
        List<Task> ordered = new ArrayList<>(priority);
        ordered.addAll(tasks);
        int threads = Math.max(2, Math.min(4, Runtime.getRuntime().availableProcessors() - 1));
        pool = Executors.newFixedThreadPool(threads, r -> {
            Thread t = new Thread(r, "NH-PlanetMap");
            t.setDaemon(true);
            return t;
        });
        final long seed = server.getWorldData().worldGenOptions().seed();
        NewHorizonCore.LOG.info("[PlanetMap] 开始按真实种子采样 {} 个星球维度（worldSeed={}，线程 {}，地月优先）",
                ordered.size(), seed, threads);
        for (Task task : ordered) {
            final int w;
            final int h;
            if ("earth".equals(task.bodyId)) {
                w = W_EARTH;
                h = H_EARTH;
            } else if ("moon".equals(task.bodyId)) {
                w = W_MOON;
                h = H_MOON;
            } else {
                w = W_BODY;
                h = H_BODY;
            }
            pool.submit(() -> {
                try {
                    long t0 = System.nanoTime();
                    PlanetMapPayload payload = buildTask(server, task, w, h);
                    if (payload == null) {
                        return;
                    }
                    int ver = ++versionCounter;
                    server.execute(() -> {
                        READY.put(task.bodyId, new Ready(ver, payload));
                        long ms = (System.nanoTime() - t0) / 1_000_000L;
                        NewHorizonCore.LOG.info("[PlanetMap] {}（{}）真实群系贴图完成：{}×{}，群系 {} 种，耗时 {} ms",
                                task.bodyId, task.level.dimension().location(), w, h,
                                payload.biomeNames().size(), ms);
                    });
                } catch (Throwable t) {
                    NewHorizonCore.LOG.warn("[PlanetMap] {} 采样失败：" + t, task.bodyId);
                }
            });
        }
    }

    private static PlanetMapPayload buildTask(MinecraftServer server, Task task, int w, int h) {
        ServerLevel level = task.level;
        ChunkGenerator gen = level.getChunkSource().getGenerator();
        RandomState rs = level.getChunkSource().randomState();
        PlanetDefs.Planet def = PlanetDefs.get(task.planetId);
        int band = def == null ? PlanetDefs.DEFAULT_BAND : def.bandHalf();
        final int n = w * h;
        final int[] rgb = new int[n];
        final int[] height = new int[n];
        final byte[] bioIdx = new byte[n];
        final Map<String, Integer> paletteMap = new LinkedHashMap<>();
        final List<String> palette = new ArrayList<>();
        final boolean earthDim = "earth".equals(task.bodyId);
        final boolean moonDim = "moon".equals(task.bodyId);
        final int biomeOnlyY = Mth.clamp(64, level.getMinBuildHeight(), level.getMaxBuildHeight() - 1);
        final int minY = level.getMinBuildHeight();
        final int topY = level.getMaxBuildHeight() - 1;

        // 1) 按真实世界种子并行采样该维度：真实群系索引 + 群系地表基色 + 真实地形高度（数据层，不烘焙最终画面）
        IntStream.range(0, h).parallel().forEach(j -> {
            double latDeg = 90.0 - (j + 0.5) * 180.0 / h;
            int wz = Mth.floor(Mth.clamp(latDeg / 90.0, -1.0, 1.0) * band);
            for (int i = 0; i < w; i++) {
                double lonDeg = -180.0 + (i + 0.5) * 360.0 / w;
                int wx = Mth.floor(Mth.clamp(lonDeg / 180.0, -1.0, 1.0) * band);
                int idx = j * w + i;
                try {
                    int surf;
                    int color;
                    Holder<Biome> holder;
                    String bpath;
                    if (earthDim || moonDim) {
                        // 地球/月球：真实 BiomeSource（世界种子决定陆地/海洋/群系分布），不调昂贵 getBaseColumn
                        holder = gen.getBiomeSource().getNoiseBiome(
                                wx >> 2, biomeOnlyY >> 2, wz >> 2, rs.sampler());
                        bpath = holder.unwrapKey().map(k -> k.location().getPath()).orElse("unknown");
                        if (earthDim) {
                            color = earthBiomeColor(holder.value(), bpath, wx, wz);
                        } else {
                            int pal = bodyBiomeColor(task.bodyId, bpath);
                            color = pal != 0 ? pal : surfaceColor(level, task.bodyId, wx, wz, 64,
                                    Blocks.AIR.defaultBlockState(), false, holder.value(), bpath);
                        }
                        surf = 64;
                    } else {
                        NoiseColumn col = gen.getBaseColumn(wx, wz, level, rs);
                        int s = minY;
                        BlockState top = Blocks.AIR.defaultBlockState();
                        boolean fluid = false;
                        for (int y = topY; y >= minY; y--) {
                            BlockState st = col.getBlock(y);
                            if (st.isAir()) {
                                continue;
                            }
                            s = y;
                            top = st;
                            fluid = !st.getFluidState().isEmpty();
                            break;
                        }
                        surf = s;
                        holder = gen.getBiomeSource().getNoiseBiome(
                                wx >> 2, Mth.clamp(s, minY, topY) >> 2, wz >> 2, rs.sampler());
                        bpath = holder.unwrapKey().map(k -> k.location().getPath()).orElse("unknown");
                        int pal = bodyBiomeColor(task.bodyId, bpath);
                        color = pal != 0 ? pal
                                : surfaceColor(level, task.bodyId, wx, wz, s, top, fluid, holder.value(), bpath);
                    }
                    height[idx] = surf;
                    rgb[idx] = color;
                    Integer bi;
                    synchronized (palette) {
                        bi = paletteMap.get(bpath);
                        if (bi == null) {
                            if (palette.size() < 255) {
                                bi = palette.size();
                                paletteMap.put(bpath, bi);
                                palette.add(bpath);
                            } else {
                                bi = 0;
                            }
                        }
                    }
                    bioIdx[idx] = (byte) (bi & 0xFF);
                } catch (Throwable t) {
                    height[idx] = 0;
                    rgb[idx] = 0x202428;
                    bioIdx[idx] = 0;
                }
            }
        });

        // 2) 每群系真实基色表（真实草/叶/沙/水/岩推算，只保存 1 个基色/群系，画面每帧再实时加减）
        int[] palColors = new int[Math.max(1, palette.size())];
        for (int k = 0; k < n; k++) {
            int bi = bioIdx[k] & 255;
            if (bi < palColors.length && palColors[bi] == 0) {
                palColors[bi] = 0xFF000000 | (rgb[k] & 0xFFFFFF);
            }
        }
        for (int i = 0; i < palColors.length; i++) {
            if (palColors[i] == 0) {
                palColors[i] = 0xFF808080;
            }
        }

        // 3) 真实高度数据层（归一化 0..255 + 坡度明暗换算系数；明暗由客户端每帧现算）
        final byte[] relief = new byte[n];
        float gain = 0.0f;
        if (earthDim) {
            java.util.Arrays.fill(relief, (byte) 128);
        } else if (moonDim) {
            final int hw = 128, hh = 64;
            final int[] coarseH = new int[hw * hh];
            final int hMinY = minY, hTopY = topY;
            IntStream.range(0, hh).parallel().forEach(cj -> {
                double latDeg = 90.0 - (cj + 0.5) * 180.0 / hh;
                int wz = Mth.floor(Mth.clamp(latDeg / 90.0, -1.0, 1.0) * band);
                for (int ci = 0; ci < hw; ci++) {
                    double lonDeg = -180.0 + (ci + 0.5) * 360.0 / hw;
                    int wx = Mth.floor(Mth.clamp(lonDeg / 180.0, -1.0, 1.0) * band);
                    int surf = hMinY;
                    try {
                        NoiseColumn col = gen.getBaseColumn(wx, wz, level, rs);
                        for (int y = hTopY; y >= hMinY; y--) {
                            if (!col.getBlock(y).isAir()) {
                                surf = y;
                                break;
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                    coarseH[cj * hw + ci] = surf;
                }
            });
            int hMin = Integer.MAX_VALUE, hMax = Integer.MIN_VALUE;
            for (int v : coarseH) {
                hMin = Math.min(hMin, v);
                hMax = Math.max(hMax, v);
            }
            int range = hMax - hMin;
            if (range <= 0) {
                java.util.Arrays.fill(relief, (byte) 128);
            } else {
                final int hmn = hMin;
                final double rng = range;
                IntStream.range(0, h).parallel().forEach(j -> {
                    double gy = (j + 0.5) * hh / (double) h - 0.5;
                    int j0 = Math.max(0, Math.min(hh - 1, (int) Math.floor(gy)));
                    int j1 = Math.min(hh - 1, j0 + 1);
                    double fy = Math.max(0.0, Math.min(1.0, gy - j0));
                    for (int i = 0; i < w; i++) {
                        double gx = (i + 0.5) * hw / (double) w - 0.5;
                        int i0 = Math.max(0, Math.min(hw - 1, (int) Math.floor(gx)));
                        int i1 = Math.min(hw - 1, i0 + 1);
                        double fx = Math.max(0.0, Math.min(1.0, gx - i0));
                        double hv = coarseH[j0 * hw + i0] * (1 - fx) * (1 - fy)
                                + coarseH[j0 * hw + i1] * fx * (1 - fy)
                                + coarseH[j1 * hw + i0] * (1 - fx) * fy
                                + coarseH[j1 * hw + i1] * fx * fy;
                        int b = (int) Math.round((hv - hmn) / rng * 255.0);
                        relief[j * w + i] = (byte) Math.max(0, Math.min(255, b));
                    }
                });
                // 旧粗网格坡向系数 0.022、4 格间距：bilinear 上采样后每像素坡度 = 粗坡度/4 → gain = range×0.022×4
                gain = (float) (range * 0.088);
            }
        } else {
            int hMin = Integer.MAX_VALUE, hMax = Integer.MIN_VALUE;
            for (int v : height) {
                hMin = Math.min(hMin, v);
                hMax = Math.max(hMax, v);
            }
            int range = hMax - hMin;
            if (range <= 0) {
                java.util.Arrays.fill(relief, (byte) 128);
            } else {
                double rng = range;
                for (int k = 0; k < n; k++) {
                    int b = (int) Math.round((height[k] - hMin) / rng * 255.0);
                    relief[k] = (byte) Math.max(0, Math.min(255, b));
                }
                gain = (float) (range * 0.055);
            }
        }

        // 4) 数据层打包 RGBA：R=群系索引 G=真实高度(归一) B=保留 A=255（实时配色在客户端星图/着色器逐帧计算）
        byte[] data = new byte[n * 4];
        for (int k = 0; k < n; k++) {
            data[k * 4] = bioIdx[k];
            data[k * 4 + 1] = relief[k];
            data[k * 4 + 2] = 0;
            data[k * 4 + 3] = (byte) 255;
        }
        byte[] packedData = EarthMapService.deflate(data);
        return new PlanetMapPayload(task.bodyId, w, h, packedData, palette, palColors, gain);
    }

    /**
     * 2026-12-24 自动着陆选点：从该天体「真实种子数据层」中实时筛出非水域 / 平坦群系候选落点，
     * 打分（局部高差 + 距当前下点角距）排序后返回最多 max 个 {latDeg, lonDeg}。
     * 不是写死的固定坐标；地图数据未就绪时返回空表，调用方退回局部扫描。
     */
    public static List<double[]> findFlatLandingSites(String bodyId, double hintLat, double hintLon, int max) {
        List<double[]> out = new ArrayList<>();
        Ready ready = READY.get(bodyId);
        if (ready == null || max <= 0) {
            return out;
        }
        PlanetMapPayload p = ready.payload();
        int w = p.width(), h = p.height();
        if (w <= 2 || h <= 2) {
            return out;
        }
        int n = w * h;
        byte[] raw;
        try {
            raw = EarthMapService.inflate(p.dataPacked(), n * 4);
        } catch (Throwable t) {
            return out;
        }
        if (raw == null || raw.length < n * 4) {
            return out;
        }
        List<String> names = p.biomeNames();
        boolean earth = "earth".equals(bodyId);
        double[][] best = new double[max][];
        int bestN = 0;
        for (int j = 1; j < h - 1; j++) {
            double lat = 90.0 - (j + 0.5) * 180.0 / h;
            for (int i = 1; i < w - 1; i++) {
                int k = j * w + i;
                int bi = raw[k * 4] & 255;
                String bn = names != null && bi < names.size() && names.get(bi) != null ? names.get(bi) : "";
                String lp = bn.toLowerCase(Locale.ROOT);
                if (isWaterBiome(lp) || lp.contains("ocean") || lp.contains("deep_ocean")
                        || lp.contains("river") || lp.contains("fissure") || lp.contains("acid")) {
                    continue;
                }
                if (!earth && lp.contains("sea") && !lp.contains("season")) {
                    continue;
                }
                if (lp.contains("mountain") || lp.contains("peak") || lp.contains("cliff")
                        || lp.contains("canyon") || lp.contains("ridge")) {
                    continue;
                }
                int r0 = raw[k * 4 + 1] & 255;
                int rough = 0;
                rough = Math.max(rough, Math.abs(r0 - (raw[(k - 1) * 4 + 1] & 255)));
                rough = Math.max(rough, Math.abs(r0 - (raw[(k + 1) * 4 + 1] & 255)));
                rough = Math.max(rough, Math.abs(r0 - (raw[(k - w) * 4 + 1] & 255)));
                rough = Math.max(rough, Math.abs(r0 - (raw[(k + w) * 4 + 1] & 255)));
                double lon = -180.0 + (i + 0.5) * 360.0 / w;
                double dLat = lat - hintLat;
                double dLon = wrap180Deg(lon - hintLon);
                double distDeg = Math.sqrt(dLat * dLat + dLon * dLon
                        * Math.max(0.05, Math.cos(Math.toRadians(hintLat))));
                // 地球主要避开海洋（距离优先，高差略作权重）；无大气/无水天体以平坦（局部高差小）为主
                double score = earth ? (rough * 0.8 + distDeg) : (rough * 6.0 + distDeg * 0.35);
                double[] cand = new double[]{score, lat, lon};
                if (bestN < max) {
                    best[bestN++] = cand;
                } else {
                    int worst = 0;
                    for (int q = 1; q < max; q++) {
                        if (best[q][0] > best[worst][0]) {
                            worst = q;
                        }
                    }
                    if (score < best[worst][0]) {
                        best[worst] = cand;
                    }
                }
            }
        }
        if (bestN <= 0) {
            return out;
        }
        double[][] arr = Arrays.copyOf(best, bestN);
        Arrays.sort(arr, Comparator.comparingDouble(a -> a[0]));
        for (double[] a : arr) {
            out.add(new double[]{a[1], a[2]});
        }
        return out;
    }

    private static double wrap180Deg(double d) {
        while (d > 180.0) {
            d -= 360.0;
        }
        while (d < -180.0) {
            d += 360.0;
        }
        return d;
    }

    // ── 地球：真实群系 → 真实地表色（与 EarthMapService 同一套草地/叶色混合口径）──────────
    private static boolean isWaterBiome(String p) {
        return p.contains("ocean") || p.contains("river") || p.contains("fissure");
    }

    private static int earthBiomeColor(Biome biome, String path, int wx, int wz) {
        if (isWaterBiome(path)) {
            boolean deep = path.contains("deep");
            boolean frozen = path.contains("frozen");
            boolean cold = path.contains("cold");
            boolean warm = path.contains("warm") && !path.contains("lukewarm");
            if (frozen) {
                return 0xB9D6E4; // 冰封海面
            }
            if (path.contains("river")) {
                return 0x3B7CB4;
            }
            if (warm) {
                return deep ? 0x14688E : 0x1F87B0;
            }
            if (cold) {
                return deep ? 0x1C3F69 : 0x2A5C88;
            }
            if (deep) {
                return 0x123A66;
            }
            return 0x1C5E93;
        }
        float temp = 0.5F;
        try {
            temp = biome.getBaseTemperature();
        } catch (Throwable ignored) {
        }
        int grass = 0x79C05A, foliage = 0x6BA83F;
        try {
            grass = biome.getGrassColor(wx, wz);
            foliage = biome.getFoliageColor();
        } catch (Throwable ignored) {
        }
        int r = (int) (0.62 * ((grass >> 16) & 255) + 0.38 * ((foliage >> 16) & 255));
        int g = (int) (0.62 * ((grass >> 8) & 255) + 0.38 * ((foliage >> 8) & 255));
        int b = (int) (0.62 * (grass & 255) + 0.38 * (foliage & 255));
        // 特殊群系覆盖（与 EarthMapService.surfaceColor 同规则；陆地不再是石头灰）
        if (path.contains("desert")) {
            r = 214; g = 196; b = 138;
        } else if (path.contains("badlands") || path.contains("mesa")) {
            r = 174; g = 98; b = 62;
        } else if (path.contains("beach") || path.contains("shore")) {
            if (path.contains("stony")) {
                r = 150; g = 146; b = 140;
            } else {
                r = 224; g = 212; b = 164;
            }
        } else if (path.contains("stony") || path.contains("windswept") || path.contains("mountain")
                || path.contains("peaks") || path.equals("grove") || path.contains("snowy_slopes")
                || path.contains("jagged")) {
            r = 128; g = 124; b = 118;
        } else if (path.contains("swamp") || path.contains("mangrove")) {
            r = 78; g = 102; b = 60;
        } else if (path.contains("snowy") || path.contains("frozen") || path.contains("ice")
                || path.contains("snow") || path.contains("cold")) {
            r = 228; g = 236; b = 242;
        } else if (path.contains("mushroom")) {
            r = 150; g = 128; b = 140;
        } else if (path.contains("lush_caves")) {
            r = 84; g = 140; b = 62;
        } else if (path.contains("dripstone_caves")) {
            r = 154; g = 126; b = 96;
        }
        if (temp < 0.12F && !path.contains("snow") && !path.contains("frozen") && !path.contains("ice")) {
            r = (int) (r * 0.65 + 232 * 0.35);
            g = (int) (g * 0.65 + 240 * 0.35);
            b = (int) (b * 0.65 + 246 * 0.35);
        }
        return (Mth.clamp(r, 0, 255) << 16) | (Mth.clamp(g, 0, 255) << 8) | Mth.clamp(b, 0, 255);
    }

    // ── 其它星球：按该维度真实群系名配色（真实 BiomeSource 决定的分布）────────────────────
    private static int bodyBiomeColor(String bodyId, String p) {
        if (p == null || p.isEmpty()) {
            return 0;
        }
        if (p.startsWith("moon_")) {
            // 2026-12-23 用户实机对照：冷阱 = 偏蓝色的大高差地形；撞击坑 = 巨大黑色深坑；
            // 月海暗灰蓝、高地浅灰、辐射纹亮白、漩涡纹暖灰，六种群系色差要分明
            if (p.contains("cold") || p.contains("trap")) return 0x6E9CCB;
            if (p.contains("crater")) return 0x151517;
            if (p.contains("maria") || p.contains("mare")) return 0x3E4654;
            if (p.contains("highland")) return 0xAAA69C;
            if (p.contains("ray")) return 0xDCD9D0;
            if (p.contains("swirl")) return 0x8E8678;
            return 0x8D8983;
        }
        if (p.startsWith("mercury_")) {
            if (p.contains("scorched")) return 0x9C8873;
            if (p.contains("hollow")) return 0x69655F;
            if (p.contains("plain")) return 0x897E70;
            return 0x8A7F72;
        }
        if (p.startsWith("venus_")) {
            if (p.contains("band")) return 0xC79A4B;
            if (p.contains("bright") || p.contains("cloud")) return 0xE3BC6A;
            if (p.contains("plain") || p.contains("scorch")) return 0xD0A858;
            return 0xC4964A;
        }
        if (p.startsWith("mars_")) {
            if (p.contains("canyon")) return 0x8F4A2E;
            if (p.contains("dune")) return 0xCB8D57;
            if (p.contains("polar") || p.contains("cap")) return 0xE9E6DE;
            if (p.contains("plain") || p.contains("highland")) return 0xB5623C;
            if (p.contains("basalt") || p.contains("volcan")) return 0x6E5148;
            return 0xB5623C;
        }
        if (p.startsWith("ceres_")) {
            if (p.contains("crater")) return 0x8B857C;
            if (p.contains("plain")) return 0x6F6A63;
            return 0x7A756D;
        }
        return 0;
    }

    /**
     * 非地球天体兜底：真实顶层方块 MapColor + 流体/冰雪 + 群系草/叶色（未知群系名时使用）。
     */
    private static int surfaceColor(ServerLevel level, String bodyId, int wx, int wz, int surf,
                                    BlockState top, boolean fluid, Biome biome, String bpath) {
        String blk = BuiltInRegistries.BLOCK.getKey(top.getBlock()).getPath();
        int mapCol = 0x808080;
        try {
            mapCol = top.getMapColor(level, new net.minecraft.core.BlockPos(wx, surf, wz)).col;
        } catch (Throwable ignored) {
        }
        int r = (mapCol >> 16) & 255, g = (mapCol >> 8) & 255, b = mapCol & 255;
        float temp = 0.5f;
        try {
            temp = biome.getBaseTemperature();
        } catch (Throwable ignored) {
        }
        boolean coldPath = bpath.contains("snow") || bpath.contains("frozen") || bpath.contains("ice")
                || bpath.contains("cold") || bpath.contains("tundra") || bpath.contains("glacier");
        if (fluid) {
            if (blk.contains("lava") || blk.contains("magma")) {
                return 0xD45A1A;
            }
            if (coldPath || temp < 0.15f) {
                return 0xC9E0EC;
            }
            r = (int) (r * 0.45 + 0x1C * 0.55);
            g = (int) (g * 0.45 + 0x4E * 0.55);
            b = (int) (b * 0.45 + 0x84 * 0.55);
            return (r << 16) | (g << 8) | b;
        }
        if (blk.contains("ice")) {
            return coldPath && temp < 0.05f ? 0xBFD7E6 : 0xCFE4EE;
        }
        if (blk.contains("snow")) {
            return 0xEAF1F6;
        }
        boolean veg = blk.contains("grass") || blk.contains("leaves") || blk.contains("moss")
                || blk.contains("vine") || blk.contains("fern") || blk.contains("bush")
                || blk.contains("sapling") || blk.contains("flower") || blk.contains("crop")
                || blk.contains("kelp") || blk.contains("lily") || blk.contains("bamboo")
                || blk.contains("cactus") || blk.contains("leaf");
        if (veg) {
            try {
                int grass = biome.getGrassColor(wx, wz);
                int foliage = biome.getFoliageColor();
                int gr = ((grass >> 16) & 255), gg = ((grass >> 8) & 255), gb = grass & 255;
                int fr = ((foliage >> 16) & 255), fg = ((foliage >> 8) & 255), fb = foliage & 255;
                r = (int) (0.35 * gr + 0.35 * fr + 0.30 * r);
                g = (int) (0.35 * gg + 0.35 * fg + 0.30 * g);
                b = (int) (0.35 * gb + 0.35 * fb + 0.30 * b);
            } catch (Throwable ignored) {
            }
        }
        if (bpath.contains("desert") || bpath.contains("dune")) {
            r = 214; g = 196; b = 138;
        } else if (bpath.contains("badlands") || bpath.contains("mesa")) {
            r = 174; g = 98; b = 62;
        } else if (bpath.contains("beach") || bpath.contains("shore")) {
            r = 224; g = 212; b = 164;
        } else if (bpath.contains("stony") || bpath.contains("windswept") || bpath.contains("mountain")
                || bpath.contains("peaks") || bpath.equals("grove")) {
            r = 128; g = 124; b = 118;
        } else if (bpath.contains("swamp") || bpath.contains("mangrove")) {
            r = 78; g = 102; b = 60;
        } else if (coldPath) {
            r = 228; g = 236; b = 242;
        }
        double snowLine = 104.0 + temp * 46.0;
        if (coldPath && surf > 120) {
            double t = Math.min(1.0, Math.max(0.0, (surf - snowLine) / 22.0));
            t = Math.max(t, 0.55);
            r = (int) (r + (232 - r) * t);
            g = (int) (g + (240 - g) * t);
            b = (int) (b + (246 - b) * t);
        }
        return (Mth.clamp(r, 0, 255) << 16) | (Mth.clamp(g, 0, 255) << 8) | Mth.clamp(b, 0, 255);
    }
}
