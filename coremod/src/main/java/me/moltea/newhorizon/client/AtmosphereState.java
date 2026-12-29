package me.moltea.newhorizon.client;

import me.moltea.newhorizon.rocket.LunarRocketEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * 玩家「视觉环境高度」状态（客户端每 tick 采样一次）：天空/大气/地球/云层全部以<b>主世界真实高度 Y</b>为标准。
 *
 * <p>用户 2026-12-21 定稿「以主世界高度为标准，到了更高的地方原版的云层就应该不继续渲染、天空不能还是蓝的，
 * 主世界云层渲染要和飞到高处的地面效果统一」：</p>
 * <ul>
 *   <li>原版主世界云层高度 {@link #CLOUD_Y} = 192（世界 Y，与维度无关的固定值）；</li>
 *   <li>云层：相机 Y 越过云层即停止渲染（{@link #aboveClouds()}），此前在云层附近先由云色渐隐过渡；</li>
 *   <li>天空变暗/星空渐显：{@link #SPACE_START_Y} → {@link #SPACE_FULL_Y}（云层上方 30 → 185 格）；</li>
 *   <li>动态地球显现：{@link #EARTH_START_Y} → {@link #EARTH_FULL_Y}（云层上方 16 → 170 格）；</li>
 *   <li>雨雪：相机高于云层即停止绘制。</li>
 * </ul>
 *
 * <p>真实高度 {@link #altitudeM()}（与飞行模型同口径，米）仅保留给地球着色器的大气临边/云影等细节与调试，
 * 不再作为天空/云层/地球显隐的阈值。</p>
 */
public final class AtmosphereState {

    /** 原版主世界云层高度（世界 Y）。 */
    public static final float CLOUD_Y = 192.0F;
    /** 天空开始变暗 / 完全入太空的世界 Y。 */
    public static final float SPACE_START_Y = CLOUD_Y + 30.0F;
    public static final float SPACE_FULL_Y = CLOUD_Y + 185.0F;
    /** 动态地球开始显现 / 完全显现的世界 Y（2026-12-21 23:2x 用户：出现太早 —— 必须在原版/体素云层淡出（Y=198 取消）之后再出现）。 */
    public static final float EARTH_START_Y = CLOUD_Y + 48.0F;
    public static final float EARTH_FULL_Y = CLOUD_Y + 190.0F;

    private static float altitudeM = 0.0F;
    private static float camY = 0.0F;
    private static float heightBlocks = 0.0F;
    private static boolean inOverworld = false;
    private static double padY = Double.NaN;
    private static double mapCenterX = Double.NaN;
    private static double mapCenterZ = Double.NaN;

    private AtmosphereState() {
    }

    public static void reset() {
        altitudeM = 0.0F;
        camY = 0.0F;
        heightBlocks = 0.0F;
        inOverworld = false;
        padY = Double.NaN;
        mapCenterX = Double.NaN;
        mapCenterZ = Double.NaN;
    }

    /** 每客户端 tick 调用（AtmosphereClient）。 */
    public static void tick(Minecraft mc) {
        if (mc == null || mc.level == null || mc.player == null
                || !Level.OVERWORLD.equals(mc.level.dimension())) {
            altitudeM = 0.0F;
            camY = 0.0F;
            heightBlocks = 0.0F;
            inOverworld = false;
            return;
        }
        inOverworld = true;
        Vec3 eye = mc.player.getEyePosition();
        camY = (float) eye.y;
        double alt;
        if (mc.player.getVehicle() instanceof LunarRocketEntity rocket) {
            alt = Math.max(0.0, rocket.altM());
            // 视觉映射：世界 Y = padY + F(alt) → 反推发射台地面高度 padY
            padY = rocket.getY() - LunarRocketEntity.altitudeToBlocks(alt);
        } else {
            double ground = Double.isNaN(padY) ? mc.level.getSeaLevel() : padY;
            alt = blocksToAltitude(eye.y - ground);
        }
        if (alt < 0.0 || Double.isNaN(alt)) {
            alt = 0.0;
        }
        double ground = Double.isNaN(padY) ? mc.level.getSeaLevel() : padY;
        heightBlocks = (float) (eye.y - ground);
        // 极轻微平滑，避免火箭被传送/落地时数值跳变
        altitudeM = (float) (altitudeM + (alt - altitudeM) * 0.35);
        if (Math.abs(alt - altitudeM) < 0.01) {
            altitudeM = (float) alt;
        }
    }

    public static float altitudeM() {
        return altitudeM;
    }

    /** 相机世界 Y（当前帧采样）。 */
    public static float camY() {
        return camY;
    }

    /** 相机离参考地面的视觉高度（格）。 */
    public static float heightBlocks() {
        return heightBlocks;
    }

    /** 是否在主世界（环境效果只在主世界生效）。 */
    public static boolean inOverworld() {
        return inOverworld;
    }

    /** 发射台/地面参考 Y（未坐过火箭时为海平面）。 */
    public static double groundY(Minecraft mc) {
        if (!Double.isNaN(padY)) {
            return padY;
        }
        return mc != null && mc.level != null ? mc.level.getSeaLevel() : 63.0;
    }

    public static double padY() {
        return padY;
    }

    public static void setMapCenter(double x, double z) {
        mapCenterX = x;
        mapCenterZ = z;
    }

    public static double mapCenterX() {
        return mapCenterX;
    }

    public static double mapCenterZ() {
        return mapCenterZ;
    }

    /** 大气稀薄/天空变暗进度（按世界 Y）：云层上方 30 格起、185 格全黑。 */
    public static float spaceFactor() {
        return inOverworld ? smoothstep(SPACE_START_Y, SPACE_FULL_Y, camY) : 0.0F;
    }

    /** 地球显隐进度（按世界 Y）：云层上方 16 格起、170 格完全显现。 */
    public static float earthFactor() {
        return inOverworld ? smoothstep(EARTH_START_Y, EARTH_FULL_Y, camY) : 0.0F;
    }

    /** 云层渐隐进度（0=正常云层，1=已穿过云层；用于云色向深空色平滑过渡）。 */
    public static float cloudFade() {
        return inOverworld ? smoothstep(CLOUD_Y - 18.0F, CLOUD_Y + 8.0F, camY) : 0.0F;
    }

    /** 相机是否已高于原版云层（高于后原版云层/雨雪一律不再渲染）。 */
    public static boolean aboveClouds() {
        return inOverworld && camY > CLOUD_Y + 6.0F;
    }

    /** 高度映射反函数（格 → 米）：直接委托 {@link LunarRocketEntity#blocksToAltitude}，保证与正映射同一曲线。 */
    public static double blocksToAltitude(double blocks) {
        return LunarRocketEntity.blocksToAltitude(blocks);
    }

    public static float smoothstep(double a, double b, double x) {
        float t = (float) Math.max(0.0, Math.min(1.0, (x - a) / (b - a)));
        return t * t * (3.0F - 2.0F * t);
    }
}
