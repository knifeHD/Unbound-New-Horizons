package me.moltea.newhorizon.client;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * 高空天空/星球渲染（主世界，AFTER_SKY 阶段：天空之后、地形之前）：
 *
 * <ol>
 *   <li><b>nh_earth</b>（普通 alpha 混合）：从相机反投影每个屏幕像素的视线，与下方视觉星球
 *       （半径 420 格、顶点贴发射台地面）求交；命中像素按地图种子采样的群系贴图着色，
 *       叠加流动海波/镜面日光、实时旋转云层、昼夜线、夜面城市灯光与大气临边蓝色辉光。
 *       因为画在地形之前且不写深度，近处真实地形区块会盖住它；地形区块消失后它自然补上
 *       「下方是一颗动态地球」。</li>
 *   <li><b>nh_sky_glow</b>（加法混合）：高空太阳光晕、月亮冷白光晕（随月相/月球高度）、
 *       过渡高度的地平线大气辉光带。</li>
 * </ol>
 * 两个 pass 都随真实高度平滑渐入（{@link AtmosphereState}），不改变任何原版天体运动与尺寸。
 */
@EventBusSubscriber(modid = me.moltea.newhorizon.NewHorizonCore.MODID, value = Dist.CLIENT)
public final class SkyRenderer {

    private static final float PLANET_R = 420.0F;

    private SkyRenderer() {
    }

    @SubscribeEvent
    public static void onStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_SKY) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !Level.OVERWORLD.equals(mc.level.dimension())) {
            return;
        }
        float space = AtmosphereState.spaceFactor();
        if (space <= 0.001F) {
            return;
        }
        Camera cam = event.getCamera();
        if (cam == null || cam.getPosition() == null) {
            return;
        }
        Matrix4f invProj;
        try {
            invProj = new Matrix4f(event.getProjectionMatrix()).invert();
        } catch (Exception e) {
            return;
        }
        Vector3f right = new Vector3f(cam.getLeftVector()).negate().normalize();
        Vector3f up = new Vector3f(cam.getUpVector()).normalize();
        Vector3f fwd = new Vector3f(cam.getLookVector()).normalize();
        Vec3 cp = cam.getPosition();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(false);
        double theta = mc.level.getTimeOfDay(partial) * Math.PI * 2.0;
        float sx = (float) (-Math.sin(theta));
        float sy = (float) Math.cos(theta);
        Vector3f sunDir = new Vector3f(sx, sy, 0.0F).normalize();
        Vector3f moonDir = new Vector3f(-sx, -sy, 0.0F).normalize();

        // 统一像素风的逻辑像素块大小（物理像素）：与 HUD 480×270 的 2 逻辑像素块同口径
        float guiScale = (float) Math.max(1.0, mc.getWindow().getGuiScale());
        float pixelSize = Math.max(2.0F, 2.0F * guiScale);
        float screenW = (float) mc.getWindow().getWidth();
        float screenH = (float) mc.getWindow().getHeight();

        // ── 高空阳光/月光/大气辉光（主世界不再绘制“下方动态地球贴图”，起飞穿过云层时不再出现地球贴图）──
        if (space > 0.001F) {
            ShaderInstance sh = SkyShaders.glow();
            if (sh != null) {
                float rain = Mth.clamp(mc.level.getRainLevel(partial), 0.0F, 1.0F);
                float moonVisible = Mth.clamp((moonDir.y + 0.06F) / 0.18F, 0.0F, 1.0F);
                sh.safeGetUniform("InvProj").set(invProj);
                sh.safeGetUniform("CameraRight").set(right);
                sh.safeGetUniform("CameraUp").set(up);
                sh.safeGetUniform("CameraForward").set(fwd);
                sh.safeGetUniform("SunDir").set(sunDir);
                sh.safeGetUniform("MoonDir").set(moonDir);
                sh.safeGetUniform("Factor").set(space);
                sh.safeGetUniform("MoonVisible").set(moonVisible);
                sh.safeGetUniform("Rain").set(rain);
                sh.safeGetUniform("PixelSize").set(pixelSize);
                sh.safeGetUniform("ScreenSize").set(screenW, screenH);
                drawFullscreen(sh, true);
            }
        }
    }

    private static void drawFullscreen(ShaderInstance shader, boolean additive) {
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableBlend();
        if (additive) {
            RenderSystem.blendFunc(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE);
        } else {
            RenderSystem.defaultBlendFunc();
        }
        RenderSystem.setShader(() -> shader);
        Matrix4f identity = new Matrix4f();
        BufferBuilder buf = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_TEX);
        buf.addVertex(identity, -1.0F, -1.0F, 0.0F).setUv(0.0F, 0.0F);
        buf.addVertex(identity, 1.0F, -1.0F, 0.0F).setUv(1.0F, 0.0F);
        buf.addVertex(identity, 1.0F, 1.0F, 0.0F).setUv(1.0F, 1.0F);
        buf.addVertex(identity, -1.0F, 1.0F, 0.0F).setUv(0.0F, 1.0F);
        BufferUploader.drawWithShader(buf.buildOrThrow());
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
        RenderSystem.depthMask(true);
        RenderSystem.enableDepthTest();
    }
}
