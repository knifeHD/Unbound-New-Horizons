package me.moltea.newhorizon.client;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.network.EarthMapRequestPayload;
import me.moltea.newhorizon.rocket.LunarRocketEntity;
import me.moltea.newhorizon.worldgen.EarthMapService;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import com.mojang.blaze3d.platform.NativeImage;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * 高空地球贴图客户端：接收服务端压缩的群系 RGBA 贴图 → 动态贴图上传；按高度自动请求。
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, value = Dist.CLIENT)
public final class EarthClient {

    private static ResourceLocation textureId;
    private static boolean ready;
    private static double centerX;
    private static double centerZ;
    /** 贴图中心处地表世界 Y（SkyRenderer 用作视觉星球顶端/地面基准）。 */
    private static float groundY = 63.0F;
    private static float radiusBlocks = (float) EarthMapService.RADIUS_BLOCKS;
    private static int size = EarthMapService.SIZE;
    private static int cooldown;
    private static int waitTicks;
    /** 地图原始 RGBA 字节（SIZE×SIZE，A=陆地度 255/0），供星图真种子表面对照与群系读数采样。 */
    private static volatile byte[] rawPixels;
    /** 当前世界是否为平坦世界（服务端贴图生成时判定并随包下发）：平坦世界没有海洋/陆地之分，星球整面为平原。 */
    private static volatile boolean flatWorld;

    private EarthClient() {
    }

    public static boolean ready() {
        return ready && textureId != null;
    }

    public static ResourceLocation textureId() {
        return textureId;
    }

    public static double centerX() {
        return centerX;
    }

    public static double centerZ() {
        return centerZ;
    }

    public static float radiusBlocks() {
        return radiusBlocks;
    }

    public static float groundY() {
        return groundY;
    }

    /** 客户端收到地图包（主线程调用）：解压 → NativeImage → DynamicTexture。 */
    public static void acceptMap(double cx, double cz, float groundYIn, float radius, int sz,
                                 boolean flatWorldIn, byte[] packed) {
        if (sz <= 0 || sz > 1024) {
            return;
        }
        byte[] raw = EarthMapService.inflate(packed, sz * sz * 4);
        if (raw.length != sz * sz * 4) {
            NewHorizonCore.LOG.warn("[Earth] 地图包解压失败：{} / {} 字节", raw.length, sz * sz * 4);
            return;
        }
        rawPixels = raw;
        flatWorld = flatWorldIn;
        NativeImage img = new NativeImage(NativeImage.Format.RGBA, sz, sz, false);
        for (int y = 0; y < sz; y++) {
            for (int x = 0; x < sz; x++) {
                int i = (y * sz + x) * 4;
                int r = raw[i] & 0xFF;
                int g = raw[i + 1] & 0xFF;
                int b = raw[i + 2] & 0xFF;
                int a = raw[i + 3] & 0xFF;
                // NativeImage(RGBA) 内存按 R,G,B,A 字节排列，setPixelRGBA 写入小端 int → 打包 AABBGGRR
                img.setPixelRGBA(x, y, (a << 24) | (b << 16) | (g << 8) | r);
            }
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.getTextureManager() == null) {
            img.close();
            return;
        }
        DynamicTexture tex = new DynamicTexture(img);
        tex.setFilter(true, false); // 线性过滤：高空远看时群系色块平滑过渡
        ResourceLocation id = mc.getTextureManager().register("nh_earth_map", tex);
        if (textureId != null) {
            mc.getTextureManager().release(textureId);
        }
        textureId = id;
        ready = true;
        centerX = cx;
        centerZ = cz;
        groundY = groundYIn;
        radiusBlocks = radius;
        size = sz;
        waitTicks = 0;
        AtmosphereState.setMapCenter(cx, cz);
        NewHorizonCore.LOG.info("[Earth] 已接收地表贴图：{}×{}，中心 ({}, {})，半径 {} 格{}",
                sz, sz, cx, cz, radius, flatWorld ? "（平坦世界：整面平原，无海洋/陆地）" : "");
    }

    /**
     * 按世界坐标采样真实种子地形贴图（直线映射：贴图覆盖 [center±radiusBlocks]，x→u、z→v）。
     * @param out 输出 {r,g,b,a}（0..255；a≥128 为陆地）
     * @return false = 贴图未就绪或落在覆盖范围外
     */
    public static boolean sampleWorld(double worldX, double worldZ, int[] out) {
        byte[] raw = rawPixels;
        int sz = size;
        if (!ready || raw == null || sz <= 0 || raw.length < sz * sz * 4) {
            return false;
        }
        double r = radiusBlocks;
        double u = (worldX - (centerX - r)) / (2.0 * r);
        double v = (worldZ - (centerZ - r)) / (2.0 * r);
        if (u < 0.0 || u >= 1.0 || v < 0.0 || v >= 1.0) {
            return false;
        }
        int px = Math.min(sz - 1, (int) (u * sz));
        int py = Math.min(sz - 1, (int) (v * sz));
        int i = (py * sz + px) * 4;
        out[0] = raw[i] & 0xFF;
        out[1] = raw[i + 1] & 0xFF;
        out[2] = raw[i + 2] & 0xFF;
        out[3] = raw[i + 3] & 0xFF;
        return true;
    }

    /** 贴图覆盖半径（格）与中心（世界坐标）：星图把经纬换算成米后判断是否在真实种子地图内。 */
    public static double mapRadiusBlocks() {
        return radiusBlocks;
    }

    /** 每客户端 tick 调用：高空中且本地无图/离图心过远时向服务端请求（带重试冷却）。 */
    public static void tick(Minecraft mc) {
        if (cooldown > 0) {
            cooldown--;
        }
        if (waitTicks > 0) {
            waitTicks--;
        }
        if (mc == null || mc.level == null || mc.player == null
                || !Level.OVERWORLD.equals(mc.level.dimension())) {
            return;
        }
        // 提前预取：只要坐上火箭（哪怕还停在发射台）就请求，保证升空穿过云层前贴图已就绪，
        // 不会出现「飞到高空地球还是空白、等几秒才慢慢显出来」的空窗。
        LunarRocketEntity riding = mc.player.getVehicle() instanceof LunarRocketEntity r ? r : null;
        boolean want = riding != null
                || AtmosphereState.earthFactor() > 0.01F
                || AtmosphereState.camY() > AtmosphereState.CLOUD_Y - 24.0F;
        if (!want) {
            return;
        }
        if (waitTicks > 0) {
            return;
        }
        double px = mc.player.getX();
        double pz = mc.player.getZ();
        // 注意：客户端火箭实体的 launchPadX 字段未必同步到客户端（实测为 0），
        // 这里一律用玩家自身坐标判定距离：坐火箭时玩家被座椅固定在火箭位置（始终在发射台 160 格环内），
        // 服务端会以发射台为贴图中心，环半径 160 < 350，不会重复请求；步行时同样 350 格内不重算。
        double cx = px;
        double cz = pz;
        if (ready) {
            double dx = cx - centerX;
            double dz = cz - centerZ;
            double keep = 350.0;
            if (dx * dx + dz * dz < keep * keep) {
                return; // 当前地图覆盖，无需重复请求
            }
        }
        if (cooldown > 0) {
            return;
        }
        cooldown = 160;
        waitTicks = 40;
        PacketDistributor.sendToServer(new EarthMapRequestPayload(px, pz));
    }

    public static void onLogout() {
        ready = false;
        textureId = null;
        cooldown = 0;
        waitTicks = 0;
        centerX = 0;
        centerZ = 0;
        groundY = 63.0F;
        rawPixels = null;
        flatWorld = false;
    }

    /** 服务端判定当前世界为平坦世界（超平坦/平台）：星图与虚空地球都不应再画海洋/陆地。 */
    public static boolean isFlatWorldLike() {
        return flatWorld;
    }

    /** 平坦世界统一平原色（ARGB，按 0 受光 / 1 中间 / 2 背光三档着色，与星图三渲二色阶一致）。 */
    public static int flatLandColor(int band) {
        return switch (band) {
            case 0 -> 0xFF79A85A;
            case 1 -> 0xFF4C6A46;
            default -> 0xFF16241E;
        };
    }

    @SubscribeEvent
    public static void onLogoutEvent(ClientPlayerNetworkEvent.LoggingOut event) {
        onLogout();
    }
}
