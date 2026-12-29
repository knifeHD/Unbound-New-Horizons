package me.moltea.newhorizon.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.rocket.RocketExplosionEntity;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.joml.Matrix4f;

/**
 * 火箭爆炸特效渲染器：像素风分段贴图（火球 / 浓烟 / 冲击波 / 蒙皮碎片 / 火星），全部公告板朝向相机。
 *
 * <p>时间轴（t = 帧龄 tick）：</p>
 * <ul>
 *   <li>0~6：白闪 + 白热火球快速膨胀；</li>
 *   <li>0~18：两道像素冲击波环向外扩张淡出；</li>
 *   <li>0~40：32 帧火球生长→破裂→熄灭（背层橙色辉光 + 主层）；</li>
 *   <li>1~95：十余团浓烟从爆心翻滚上升、膨胀消散（前期受火光染橙，后期冷灰）；</li>
 *   <li>1~75：蒙皮/钢板碎片按弹道抛飞、旋转、受重力下坠，灼热断口先橙后冷却发灰；</li>
 *   <li>0~32：火星/余烬高速飞溅并拖尾。</li>
 * </ul>
 * 所有随机参数由实体 seed 哈希生成，逐帧连续（不闪烁）；各层不写深度、全亮自发光。
 */
public final class RocketExplosionRenderer extends EntityRenderer<RocketExplosionEntity> {

    private static final ResourceLocation FIRE_TEX = rl("textures/fx/explosion_fireball.png");
    private static final ResourceLocation SMOKE_TEX = rl("textures/fx/explosion_smoke.png");
    private static final ResourceLocation RING_TEX = rl("textures/fx/explosion_ring.png");
    private static final ResourceLocation CHUNK_TEX = rl("textures/fx/explosion_chunks.png");
    private static final ResourceLocation SPARK_TEX = rl("textures/fx/explosion_spark.png");

    private static final int FIRE_COLS = 8;
    private static final int FIRE_ROWS = 4;
    private static final int FIRE_FRAMES = 32;
    private static final int SMOKE_COLS = 4;
    private static final int SMOKE_FRAMES = 16;
    private static final int CHUNK_COLS = 4;
    private static final int CHUNK_FRAMES = 8;

    public RocketExplosionRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 0.0F;
    }

    private static ResourceLocation rl(String path) {
        return ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, path);
    }

    @Override
    public ResourceLocation getTextureLocation(RocketExplosionEntity entity) {
        return FIRE_TEX;
    }

    @Override
    public boolean shouldRender(RocketExplosionEntity entity, Frustum frustum, double camX, double camY, double camZ) {
        // 火球远大于实体包围盒：不做视锥剔除，只受 shouldRenderAtSqrDistance 限制距离
        return true;
    }

    @Override
    public void render(RocketExplosionEntity entity, float entityYaw, float partialTick, PoseStack poseStack,
                       MultiBufferSource buffer, int packedLight) {
        float t = entity.ageForRender(partialTick) - entity.delay();
        if (t < 0.0F) {
            return;
        }
        float size = entity.size();
        int seed = entity.seed();
        float life = entity.lifetimeTicks();
        if (t > life + 4.0F) {
            return;
        }

        poseStack.pushPose();
        // 公告板：整个特效平面朝向相机（保持世界位置在实体处、大小按格缩放）
        poseStack.mulPose(this.entityRenderDispatcher.cameraOrientation());

        VertexConsumer smokeVc = buffer.getBuffer(RenderType.entityTranslucentEmissive(SMOKE_TEX));
        VertexConsumer ringVc = buffer.getBuffer(RenderType.entityTranslucentEmissive(RING_TEX));
        VertexConsumer fireVc = buffer.getBuffer(RenderType.entityTranslucentEmissive(FIRE_TEX));
        VertexConsumer chunkVc = buffer.getBuffer(RenderType.entityTranslucentEmissive(CHUNK_TEX));
        VertexConsumer sparkVc = buffer.getBuffer(RenderType.entityTranslucentEmissive(SPARK_TEX));

        renderSmoke(poseStack, smokeVc, t, size, seed);
        renderRings(poseStack, ringVc, t, size, seed);
        renderFireball(poseStack, fireVc, t, size, seed);
        renderChunks(poseStack, chunkVc, t, size, seed);
        renderSparks(poseStack, sparkVc, t, size, seed);

        poseStack.popPose();
    }

    // ── 浓烟 ─────────────────────────────────────────────────────────────

    private static void renderSmoke(PoseStack pose, VertexConsumer vc, float t, float size, int seed) {
        if (t < 1.0F) {
            return;
        }
        int count = Mth.clamp(Math.round(3.0F + size * 1.55F), 4, 18);
        for (int i = 0; i < count; i++) {
            int base = seed * 131 + i * 977;
            float a1 = RocketExplosionEntity.hash01(base, 1);
            float a2 = RocketExplosionEntity.hash01(base, 2);
            float a3 = RocketExplosionEntity.hash01(base, 3);
            float a4 = RocketExplosionEntity.hash01(base, 4);
            float a5 = RocketExplosionEntity.hash01(base, 5);
            float delay = 0.8F + a1 * 5.5F;
            float pt = t - delay;
            float puffLife = 48.0F + a2 * 42.0F;
            if (pt < 0.0F || pt > puffLife) {
                continue;
            }
            float f = pt / puffLife;
            float grow = 1.0F - (1.0F - f) * (1.0F - f);
            double ang = a3 * Math.PI * 2.0;
            float rad = size * (0.16F + 0.62F * grow) * (0.30F + 0.85F * a4);
            float sx = (float) Math.cos(ang) * rad;
            float sy = (float) Math.sin(ang) * rad * 0.72F
                    + size * (0.10F + 0.95F * grow) * (0.35F + 0.65F * a5);
            float w = size * (0.52F + 0.70F * a4) * (0.62F + 0.95F * grow);
            int frame = Mth.clamp((int) (f * (SMOKE_FRAMES - 1) + 0.5F), 0, SMOKE_FRAMES - 1);
            float alpha = (1.0F - smoothstep(0.62F, 1.0F, f)) * smoothstep(0.0F, 0.06F, f) * 0.96F;
            float warm = 1.0F - smoothstep(0.0F, 0.32F, f);
            float cr = 0.66F + 0.34F * warm;
            float cg = 0.66F + 0.03F * warm;
            float cb = 0.74F - 0.28F * warm;
            float rot = (a2 - 0.5F) * 50.0F + (a3 < 0.5F ? -1.0F : 1.0F) * pt * 0.35F;
            sprite(pose, vc, sx, sy, -0.55F - 0.25F * a5, rot, w, w, SMOKE_COLS, 4, frame, cr, cg, cb, alpha);
        }
    }

    // ── 冲击波环 ─────────────────────────────────────────────────────────

    private static void renderRings(PoseStack pose, VertexConsumer vc, float t, float size, int seed) {
        int rings = size >= 5.0F ? 2 : 1;
        for (int r = 0; r < rings; r++) {
            float rt = t - r * 2.5F;
            float ringLife = 18.0F;
            if (rt < 0.0F || rt > ringLife) {
                continue;
            }
            float f = rt / ringLife;
            float ease = 1.0F - (1.0F - f) * (1.0F - f);
            float w = size * (1.5F + 3.3F * ease) * (r == 0 ? 1.0F : 0.68F);
            float alpha = (1.0F - f) * (1.0F - f) * 0.88F;
            float rot = seed * 17.0F + r * 43.0F + rt * 1.6F;
            sprite(pose, vc, 0.0F, 0.0F, -0.5F - r * 0.1F, rot, w, w, 1, 1, 0, 1.0F, 0.95F, 0.82F, alpha);
        }
    }

    // ── 火球 ─────────────────────────────────────────────────────────────

    private static void renderFireball(PoseStack pose, VertexConsumer vc, float t, float size, int seed) {
        float fireLife = 34.0F + Math.min(12.0F, size * 0.8F);
        if (t > fireLife + 4.0F) {
            return;
        }
        float f = Mth.clamp(t / fireLife, 0.0F, 1.0F);
        int frame = Mth.clamp((int) (f * FIRE_FRAMES), 0, FIRE_FRAMES - 1);
        float grow = 1.0F - (float) Math.pow(1.0F - Mth.clamp(t / 12.0F, 0.0F, 1.0F), 2.2F);
        float w = size * (0.95F + 1.85F * grow);
        float fade = 1.0F - smoothstep(0.74F, 1.0F, f);
        float rot = seed * 13.0F + t * 1.4F;
        // 背层橙色辉光（外扩 45%）
        sprite(pose, vc, 0.0F, 0.0F, -0.35F, rot, w * 1.46F, w * 1.46F, FIRE_COLS, FIRE_ROWS, frame,
                1.0F, 0.52F, 0.20F, fade * 0.32F);
        // 主火球
        sprite(pose, vc, 0.0F, 0.0F, 0.0F, rot, w, w, FIRE_COLS, FIRE_ROWS, frame, 1.0F, 1.0F, 1.0F, fade);
        // 初爆白闪（前 6 tick 的巨幅白热光团）
        if (t < 6.0F) {
            float ff = 1.0F - t / 6.0F;
            float fw = w * (1.55F + 0.28F * t);
            sprite(pose, vc, 0.0F, 0.0F, 0.05F, -rot, fw, fw, FIRE_COLS, FIRE_ROWS, 0,
                    1.0F, 0.96F, 0.84F, ff * ff * 0.58F);
        }
    }

    // ── 蒙皮/钢板碎片 ─────────────────────────────────────────────────────

    private static void renderChunks(PoseStack pose, VertexConsumer vc, float t, float size, int seed) {
        int count = Mth.clamp(Math.round(4.0F + size * 2.2F), 6, 26);
        float k = 0.015F; // 空气阻力
        for (int i = 0; i < count; i++) {
            int base = seed * 197 + i * 613;
            float a1 = RocketExplosionEntity.hash01(base, 11);
            float a2 = RocketExplosionEntity.hash01(base, 12);
            float a3 = RocketExplosionEntity.hash01(base, 13);
            float a4 = RocketExplosionEntity.hash01(base, 14);
            float a5 = RocketExplosionEntity.hash01(base, 15);
            float delay = 0.4F + a1 * 3.6F;
            float pt = t - delay;
            float chunkLife = 42.0F + a2 * 38.0F;
            if (pt < 0.0F || pt > chunkLife) {
                continue;
            }
            float f = pt / chunkLife;
            double ang = a3 * Math.PI * 2.0;
            float speed = (0.30F + 0.48F * a4) * (0.58F + size * 0.090F);
            float vx = (float) Math.cos(ang) * speed;
            float vy = (float) Math.sin(ang) * speed * 0.78F + (0.18F + 0.38F * a5) * speed;
            float prog = (1.0F - (float) Math.exp(-k * pt)) / k;
            float g = 0.026F * (0.65F + size * 0.060F);
            float x = vx * prog;
            float y = vy * prog - 0.5F * g * pt * pt;
            // 少许横向偏置让碎片有纵深层次
            float z = (a5 - 0.5F) * 1.2F;
            float w = (0.30F + 0.34F * a2) * (0.62F + 0.145F * size);
            float rot = a5 * 360.0F + (a1 < 0.5F ? -1.0F : 1.0F) * (90.0F + 380.0F * a4) * pt * 0.11F;
            int frame = Mth.clamp((int) (a4 * CHUNK_FRAMES), 0, CHUNK_FRAMES - 1);
            float alpha = 1.0F - smoothstep(0.70F, 1.0F, f);
            float hot = 1.0F - smoothstep(0.0F, 0.22F, f);
            float cr = 0.72F + 0.28F * hot;
            float cg = 0.72F + 0.10F * hot;
            float cb = 0.78F - 0.34F * hot;
            sprite(pose, vc, x, y, z, rot, w, w, CHUNK_COLS, 2, frame, cr, cg, cb, alpha);
        }
    }

    // ── 火星 / 余烬 ──────────────────────────────────────────────────────

    private static void renderSparks(PoseStack pose, VertexConsumer vc, float t, float size, int seed) {
        int count = Mth.clamp(Math.round(8.0F + size * 3.2F), 10, 44);
        float k = 0.030F;
        for (int i = 0; i < count; i++) {
            int base = seed * 241 + i * 787;
            float a1 = RocketExplosionEntity.hash01(base, 21);
            float a2 = RocketExplosionEntity.hash01(base, 22);
            float a3 = RocketExplosionEntity.hash01(base, 23);
            float a4 = RocketExplosionEntity.hash01(base, 24);
            float a5 = RocketExplosionEntity.hash01(base, 25);
            float delay = a1 * 2.6F;
            float pt = t - delay;
            float sparkLife = 10.0F + a2 * 22.0F;
            if (pt < 0.0F || pt > sparkLife) {
                continue;
            }
            float f = pt / sparkLife;
            double ang = a3 * Math.PI * 2.0;
            float speed = (0.35F + 0.55F * a4) * (0.55F + size * 0.090F);
            float vx = (float) Math.cos(ang) * speed;
            float vy = (float) Math.sin(ang) * speed * 0.80F + 0.14F * speed;
            float prog = (1.0F - (float) Math.exp(-k * pt)) / k;
            float x = vx * prog;
            float y = vy * prog - 0.5F * 0.02F * pt * pt;
            float z = 0.12F + 0.2F * a5;
            float w = (0.20F + 0.22F * a5) * (0.68F + size * 0.048F) * (1.0F - 0.45F * f);
            float rot = a5 * 360.0F + pt * 38.0F;
            float alpha = 1.0F - f;
            float cr = 1.0F;
            float cg = 0.92F - 0.46F * f;
            float cb = 0.62F - 0.48F * f;
            // 拖尾：沿速度反方向错开一小段
            float tx = x - vx * 0.9F;
            float ty = y - vy * 0.9F + 0.03F * pt;
            sprite(pose, vc, tx, ty, z - 0.01F, rot, w * 0.62F, w * 0.62F, 1, 1, 0, cr, cg * 0.9F, cb * 0.8F, alpha * 0.42F);
            sprite(pose, vc, x, y, z, rot, w, w, 1, 1, 0, cr, cg, cb, alpha);
        }
    }

    // ── 公告板四边形 ─────────────────────────────────────────────────────

    private static void sprite(PoseStack pose, VertexConsumer vc, float x, float y, float z, float rotDeg,
                               float w, float h, int cols, int rows, int frame,
                               float r, float g, float b, float a) {
        if (w <= 0.001F || a <= 0.003F) {
            return;
        }
        pose.pushPose();
        pose.translate(x, y, z);
        if (rotDeg != 0.0F) {
            pose.mulPose(Axis.ZP.rotationDegrees(rotDeg));
        }
        Matrix4f mat = pose.last().pose();
        int col = frame % cols;
        int row = frame / cols;
        float u0 = col / (float) cols;
        float u1 = (col + 1) / (float) cols;
        float v0 = row / (float) rows;
        float v1 = (row + 1) / (float) rows;
        float x0 = -w * 0.5F;
        float x1 = w * 0.5F;
        float y0 = -h * 0.5F;
        float y1 = h * 0.5F;
        vertex(vc, mat, x0, y0, u0, v1, r, g, b, a);
        vertex(vc, mat, x1, y0, u1, v1, r, g, b, a);
        vertex(vc, mat, x1, y1, u1, v0, r, g, b, a);
        vertex(vc, mat, x0, y1, u0, v0, r, g, b, a);
        pose.popPose();
    }

    private static void vertex(VertexConsumer vc, Matrix4f mat, float x, float y, float u, float v,
                               float r, float g, float b, float a) {
        vc.addVertex(mat, x, y, 0.0F)
                .setColor(r, g, b, a)
                .setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT)
                .setNormal(0.0F, 0.0F, 1.0F);
    }

    private static float smoothstep(float a, float b, float x) {
        float t = Mth.clamp((x - a) / (b - a), 0.0F, 1.0F);
        return t * t * (3.0F - 2.0F * t);
    }
}
