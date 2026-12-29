package me.moltea.newhorizon.client;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.mojang.blaze3d.platform.NativeImage;
import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.network.PlanetMapPayload;
import me.moltea.newhorizon.rocket.PlanetBiomes;
import me.moltea.newhorizon.rocket.SolarEphemeris;
import me.moltea.newhorizon.worldgen.EarthMapService;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

/**
 * 客户端行星「真实种子数据图」缓存 + 每帧实时现算渲染（2026-12-23 重做，不再使用烘焙好的固定彩色贴图）。
 *
 * <p>服务端只同步数据层：每像素群系索引 + 真实高度（0..255）+ 群系基色表 + 坡度系数。
 * 星图（本类 color）与虚空着色器各自每帧按当前任务时间/玩家视角现算：</p>
 * <ol>
 *   <li>方向 → 天体固连经纬：绕 +Y 轴按真实物理自转 −Ω·t（地球 24h、月球潮汐锁定 27.3d、金星逆行…），
 *       与 {@code LunarFlight.lonDeg} 落点经度同一公式 → 玩家/火箭下方始终对应实机世界真实位置与群系；</li>
 *   <li>读取该点真实群系索引 → 真实群系基色；</li>
 *   <li>用真实高度数据现算坡向明暗（每帧从邻域高度差算，不是预烘焙阴影）；</li>
 *   <li>叠加实时漂移云层/尘暴（任务时间驱动，与虚空着色器同公式同色值）；</li>
 *   <li>3 档赛璐璐明暗（与虚空着色器同阈值同色调）。</li>
 * </ol>
 *
 * <p>多人联机：数据图/基色表由服务端按世界种子生成一次并广播给全部在线玩家（新上线自动补发，所有人一致），
 * 自转与云层用各自飞行器的任务时间/状态实时计算（每个玩家看自己的火箭/所选远端飞行器），不依赖墙钟或静态缓存。</p>
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, value = Dist.CLIENT)
public final class PlanetMapClient {

    /** 调色板行数 = 太阳系天体数（行号 = SolarEphemeris.BODIES 索引）；每行 256 个群系基色。 */
    private static final int PAL_ROWS = SolarEphemeris.BODIES.length;
    private static final int[] DEFAULT_ROW = new int[256];
    static {
        java.util.Arrays.fill(DEFAULT_ROW, 0xFF808080);
    }

    private static final int[][] PALETTE = new int[PAL_ROWS][256];
    private static ResourceLocation paletteTex;
    private static DynamicTexture paletteDynamic;

    private static final class Entry {
        int w, h;
        byte[] bio;
        byte[] relief;
        String[] names;
        float gain;
        ResourceLocation tex;
    }

    private static final Map<String, Entry> MAPS = new ConcurrentHashMap<>();

    private PlanetMapClient() {
    }

    public static boolean has(String bodyId) {
        return bodyId != null && MAPS.containsKey(bodyId);
    }

    /** 数据层贴图（R=群系索引 G=真实高度；最近邻采样给着色器 telFetch 现算，不是成品彩色图）。 */
    public static ResourceLocation textureId(String bodyId) {
        Entry e = bodyId == null ? null : MAPS.get(bodyId);
        return e == null ? null : e.tex;
    }

    /** 全体天体共用的群系基色表（256×N 小色表，不是地图贴图）。 */
    public static ResourceLocation paletteTexture() {
        return paletteTex;
    }

    public static float reliefGain(String bodyId) {
        Entry e = bodyId == null ? null : MAPS.get(bodyId);
        return e == null ? 0.0f : e.gain;
    }

    public static void accept(PlanetMapPayload p) {
        if (p == null || p.width() <= 0 || p.height() <= 0 || p.width() > 2048 || p.height() > 1024) {
            return;
        }
        int w = p.width(), h = p.height(), n = w * h;
        byte[] raw = EarthMapService.inflate(p.dataPacked(), n * 4);
        if (raw.length != n * 4) {
            NewHorizonCore.LOG.warn("[PlanetMap] {} 数据层解压失败：{}/{}", p.bodyId(), raw.length, n * 4);
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.getTextureManager() == null) {
            return;
        }
        byte[] bio = new byte[n];
        byte[] relief = new byte[n];
        NativeImage img = new NativeImage(NativeImage.Format.RGBA, w, h, false);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int k = y * w + x;
                int r = raw[k * 4] & 0xFF;       // 群系索引（真实 BiomeSource）
                int g = raw[k * 4 + 1] & 0xFF;   // 真实高度归一
                bio[k] = (byte) r;
                relief[k] = (byte) g;
                // NativeImage(RGBA) 小端：内存 R,G,B,A = 群系索引, 高度, 0, 255
                img.setPixelRGBA(x, y, (255 << 24) | (0 << 16) | (g << 8) | r);
            }
        }
        DynamicTexture tex = new DynamicTexture(img);
        tex.setFilter(false, false); // 最近邻：数据索引不能线性混合
        Entry e = new Entry();
        e.w = w;
        e.h = h;
        e.bio = bio;
        e.relief = relief;
        e.names = p.biomeNames().toArray(new String[0]);
        e.gain = p.reliefGain();
        e.tex = mc.getTextureManager().register("nh_pdata_" + p.bodyId().replace(':', '_'), tex);
        Entry old = MAPS.put(p.bodyId(), e);
        if (old != null && old.tex != null) {
            mc.getTextureManager().release(old.tex);
        }
        int row = bodyIndex(p.bodyId());
        if (row >= 0 && row < PAL_ROWS) {
            int[] pc = p.paletteColors() == null ? new int[0] : p.paletteColors();
            synchronized (PALETTE) {
                for (int i = 0; i < 256; i++) {
                    int c = i < pc.length && (pc[i] >>> 24) != 0 ? pc[i] : 0xFF808080;
                    PALETTE[row][i] = c;
                }
            }
            rebuildPalette(mc);
        }
        NewHorizonCore.LOG.info("[PlanetMap] 收到真实种子数据层：{} {}×{}，群系基色 {} 个，坡度系数 {}（客户端每帧实时现算）",
                p.bodyId(), w, h, p.biomeNames().size(), p.reliefGain());
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        clear();
    }

    public static void clear() {
        Minecraft mc = Minecraft.getInstance();
        for (Entry e : MAPS.values()) {
            if (e.tex != null && mc != null && mc.getTextureManager() != null) {
                mc.getTextureManager().release(e.tex);
            }
        }
        MAPS.clear();
        if (paletteTex != null && mc != null && mc.getTextureManager() != null) {
            mc.getTextureManager().release(paletteTex);
        }
        paletteTex = null;
        paletteDynamic = null;
        synchronized (PALETTE) {
            for (int r = 0; r < PAL_ROWS; r++) {
                PALETTE[r] = DEFAULT_ROW.clone();
            }
        }
    }

    /** 重建 256×N 群系真实基色表纹理（每个星球每次收到数据时更新；所有玩家相同）。 */
    private static void rebuildPalette(Minecraft mc) {
        NativeImage img = new NativeImage(NativeImage.Format.RGBA, 256, PAL_ROWS, false);
        int[] rowArr = new int[256];
        synchronized (PALETTE) {
            for (int r = 0; r < PAL_ROWS; r++) {
                int[] src = PALETTE[r];
                for (int x = 0; x < 256; x++) {
                    int argb = src[x];
                    if ((argb >>> 24) == 0) {
                        rowArr[x] = 0x808080;
                    } else {
                        rowArr[x] = argb & 0xFFFFFF;
                    }
                }
                for (int x = 0; x < 256; x++) {
                    int c = rowArr[x];
                    int rr = (c >> 16) & 255, gg = (c >> 8) & 255, bb = c & 255;
                    img.setPixelRGBA(x, r, (255 << 24) | (bb << 16) | (gg << 8) | rr);
                }
            }
        }
        if (paletteTex == null || paletteDynamic == null) {
            DynamicTexture t = new DynamicTexture(img);
            t.setFilter(false, false);
            paletteDynamic = t;
            paletteTex = mc.getTextureManager().register("nh_ppal", t);
        } else {
            paletteDynamic.setPixels(img);
            paletteDynamic.upload();
        }
    }

    private static int paletteColor(int bodyIdx, int bi) {
        if (bodyIdx < 0 || bodyIdx >= PAL_ROWS) {
            return 0xFF808080;
        }
        int c = PALETTE[bodyIdx][bi & 255];
        return (c >>> 24) == 0 ? 0xFF808080 : c;
    }

    private static int clamp255(double v) {
        int n = (int) Math.round(v);
        return n < 0 ? 0 : Math.min(255, n);
    }

    private static int texelX(double lonRad, int w) {
        double u = lonRad / (2.0 * Math.PI) + 0.5;
        u = u - Math.floor(u);
        return Math.min(w - 1, Math.max(0, (int) Math.floor(u * w)));
    }

    private static int texelY(double latRad, int h) {
        double v = (Math.PI * 0.5 - latRad) / Math.PI;
        if (v < 0.0) v = 0.0;
        if (v > 0.999999) v = 0.999999;
        return Math.min(h - 1, Math.max(0, (int) Math.floor(v * h)));
    }

    /** 用真实高度数据每帧现算坡向明暗（与虚空着色器 mapAlbedo 同公式：邻域高度差 × gain）。 */
    private static double reliefShade(Entry e, int x, int y) {
        if (e.gain <= 1.0E-6f) {
            return 1.0;
        }
        int xm = (x - 1 + e.w) % e.w;
        int xp = (x + 1) % e.w;
        int ym = Math.max(0, y - 1);
        int yp = Math.min(e.h - 1, y + 1);
        double hl = e.relief[y * e.w + xm] & 255;
        double hr = e.relief[y * e.w + xp] & 255;
        double hu = e.relief[ym * e.w + x] & 255;
        double hd = e.relief[yp * e.w + x] & 255;
        double slope = ((hr - hl) + (hd - hu)) * 0.5 / 255.0;
        return Math.max(0.68, Math.min(1.28, 1.0 + slope * e.gain));
    }

    /**
     * 星图球体每帧实时现算：真实群系索引 → 真实群系基色 → 真实高度坡向明暗 → 实时漂移云层/尘暴 → 3 档明暗。
     * 返回 0 = 无该天体数据（调用方回退）。多人联机下 t 为当前焦点飞行器自己的任务时间。
     */
    public static int color(int bodyIdx, double wx, double wy, double wz, double t, int band) {
        String id = SolarEphemeris.BODIES[bodyIdx].id();
        Entry e = MAPS.get(id);
        if (e == null) {
            return 0;
        }
        // 真实物理自转（绕 +Y，与 LunarFlight.lonDeg / 落点映射同公式）
        double[] bp = PlanetBiomes.fixedDir(bodyIdx, wx, wy, wz, t);
        double lat = Math.asin(Math.max(-1.0, Math.min(1.0, bp[1])));
        double lon = Math.atan2(bp[0], bp[2]);
        int x = texelX(lon, e.w);
        int y = texelY(lat, e.h);
        int bi = e.bio[y * e.w + x] & 255;
        int pc = paletteColor(bodyIdx, bi);
        double r = (pc >> 16) & 255, g = (pc >> 8) & 255, b = pc & 255;
        double relief = reliefShade(e, x, y);
        r *= relief;
        g *= relief;
        b *= relief;
        // 实时漂移云层/尘暴（任务时间驱动；与着色器 weatherLayer 同公式同色）
        double cd = PlanetBiomes.cloudDensity(bodyIdx, bp[0], bp[1], bp[2], t);
        if (cd > 0.0) {
            double[] cc = PlanetBiomes.cloudColor(bodyIdx);
            if (cc != null) {
                r = r * (1.0 - cd) + cc[0] * 255.0 * cd;
                g = g * (1.0 - cd) + cc[1] * 255.0 * cd;
                b = b * (1.0 - cd) + cc[2] * 255.0 * cd;
            }
        }
        return PlanetBiomes.shade(bodyIdx, clamp255(r), clamp255(g), clamp255(b), band);
    }

    /** 按地面经纬（度）实时现算颜色（无光照分档/无云，HUD/图标用）。 */
    public static int colorAtLatLon(String bodyId, double latDeg, double lonDeg, int band) {
        Entry e = bodyId == null ? null : MAPS.get(bodyId);
        if (e == null) {
            return 0;
        }
        int idx = bodyIndex(bodyId);
        double lat = Math.toRadians(Math.max(-90.0, Math.min(90.0, latDeg)));
        double lon = Math.toRadians(lonDeg);
        int x = texelX(lon, e.w);
        int y = texelY(lat, e.h);
        int bi = e.bio[y * e.w + x] & 255;
        int pc = paletteColor(idx < 0 ? PlanetBiomes.EARTH : idx, bi);
        double relief = reliefShade(e, x, y);
        return PlanetBiomes.shade(idx < 0 ? PlanetBiomes.EARTH : idx,
                clamp255(((pc >> 16) & 255) * relief), clamp255(((pc >> 8) & 255) * relief),
                clamp255((pc & 255) * relief), band);
    }

    /** 按地面经纬（度）查该点真实群系名（来自该星球维度真实 BiomeSource 采样数据层）。 */
    public static String biomeAtLatLon(String bodyId, double latDeg, double lonDeg) {
        Entry e = bodyId == null ? null : MAPS.get(bodyId);
        if (e == null) {
            return null;
        }
        int x = texelX(Math.toRadians(lonDeg), e.w);
        int y = texelY(Math.toRadians(Math.max(-90.0, Math.min(90.0, latDeg))), e.h);
        int bi = e.bio[y * e.w + x] & 255;
        return e.names != null && bi < e.names.length ? e.names[bi] : null;
    }

    /** 天体 id → 星图/调色板索引（SolarEphemeris.BODIES 顺序）；未知返回 -1。 */
    public static int bodyIndex(String bodyId) {
        for (int i = 0; i < SolarEphemeris.BODIES.length; i++) {
            if (SolarEphemeris.BODIES[i].id().equalsIgnoreCase(bodyId)) {
                return i;
            }
        }
        return -1;
    }
}
