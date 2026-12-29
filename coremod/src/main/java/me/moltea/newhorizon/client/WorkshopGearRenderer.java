package me.moltea.newhorizon.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import org.joml.Vector3f;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.block.WorkshopGearBlock;
import me.moltea.newhorizon.block.WorkshopGearBlockEntity;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 火箭组装车间内部设备 3D 模型（2026-12-27 第二轮返工：写实工业造型 + UV 材质图集）。
 *
 * <p>材质：{@code textures/block/workshop_gear_atlas.png} 128x128 图集（16 个 32x32 材质块：
 * 橙漆机身 / 白漆机身 / 拉丝钢 / 花纹钢板 / 石墨电机壳 / 黑色编织管 / 黄黑警示条 / 筒段蒙皮 /
 * 辊筒车削钢 / 紫铜 / 深灰结构钢 / 工业蓝漆 / 警示贴纸 / 蓝色铭牌 / 铆接钢板 / 洁净亮钢）。
 * 盒体按面法线做平面 UV（每材质按 {@code tile} 块大小平铺）；圆筒侧面周向平铺、轴向滚动，
 * 端盖径向映射；贴纸/铭牌整面单次映射。固定左上主光按法线烘焙进顶点色（乘色 tint 做明暗层次）。
 */
public class WorkshopGearRenderer implements BlockEntityRenderer<WorkshopGearBlockEntity> {

    private static final ResourceLocation TEX = ResourceLocation.fromNamespaceAndPath(
            NewHorizonCore.MODID, "textures/block/workshop_gear_atlas.png");
    private static final float PX = 128.0F;

    // 固定主光（模型局部，左上主光 + 右前补光）
    private static final float LX = 0.44F, LY = 0.78F, LZ = 0.44F;

    // 明暗 tint（乘色，不改变材质色相）
    private static final float T_LIGHT = 1.12F;
    private static final float T_MID = 1.00F;
    private static final float T_DARK = 0.78F;
    private static final float T_DARKER = 0.62F;

    /** 图集材质块：rect = 像素矩形，tile = 平铺尺寸（方块单位；<=0 表示整面单次映射）。 */
    private enum Mat {
        ORANGE(0, 0, 32, 32, 0.50F),
        WHITE(32, 0, 32, 32, 0.50F),
        STEEL(64, 0, 32, 32, 0.45F),
        TREAD(96, 0, 32, 32, 0.50F),
        GRAPHITE(0, 32, 32, 32, 0.46F),
        RUBBER(32, 32, 32, 32, 0.18F),
        HAZARD(64, 32, 32, 32, 0.28F),
        TUBE(96, 32, 32, 32, 1.15F),
        ROLLER(0, 64, 32, 32, 0.30F),
        COPPER(32, 64, 32, 32, 0.18F),
        FRAME(64, 64, 32, 32, 0.50F),
        BLUE(96, 64, 32, 32, 0.45F),
        LABEL(0, 96, 32, 32, -1.0F),
        PLATE(32, 96, 32, 32, -1.0F),
        RIVET(64, 96, 32, 32, 0.50F),
        STEEL_L(96, 96, 32, 32, 0.35F);

        final float u0, v0, u1, v1;
        final float tile;

        Mat(int x, int y, int w, int h, float tile) {
            this.u0 = x / PX;
            this.v0 = y / PX;
            this.u1 = (x + w) / PX;
            this.v1 = (y + h) / PX;
            this.tile = tile;
        }
    }

    // 传送带筒段几何
    private static final float ROLLER_Y = 0.445F;
    private static final float ROLLER_R = 0.048F;
    private static final float TUBE_R = 0.205F;
    private static final float TUBE_Y = ROLLER_Y + ROLLER_R + TUBE_R; // 0.698
    private static final float BAND_PERIOD = 1.6F;
    // 弧光/火花自发光颜色（自发光通道不走图集材质，UV 落到亮钢白区）
    private static final float[] ARC_CORE = {1.00F, 1.00F, 1.00F};
    private static final float[] ARC_CYAN = {0.52F, 0.90F, 1.00F};
    private static final float[] SPARK = {1.00F, 0.78F, 0.28F};
    private static final float GLOW_U = 0.875F, GLOW_V = 0.875F; // STEEL_L 中心（近白）

    private record Pen(VertexConsumer vc, VertexConsumer glow) {
    }

    public WorkshopGearRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public void render(WorkshopGearBlockEntity be, float partialTick, PoseStack pose,
                       MultiBufferSource buffers, int packedLight, int packedOverlay) {
        final BlockState state = be.getBlockState();
        if (!(state.getBlock() instanceof WorkshopGearBlock gear)
                || !state.getValue(WorkshopGearBlock.ASSEMBLED)) {
            return;
        }
        final Pen pen = new Pen(buffers.getBuffer(RenderType.entityCutoutNoCull(TEX)),
                buffers.getBuffer(RenderType.entityTranslucentEmissive(TEX)));
        final float w = be.motion();
        // 机械臂/焊枪按坐标错相（不同工位动作不同步）；传送带同一相位，相邻格筒段/辊筒才无缝接力
        final float off = (Math.abs(be.getBlockPos().getX() * 7 + be.getBlockPos().getZ() * 13)
                + be.getBlockPos().getY() * 3) % 48;
        final float t = be.renderPhase(partialTick)
                + (gear.kind() == WorkshopGearBlock.Kind.CONVEYOR ? 0.0F : off);

        pose.pushPose();
        pose.translate(0.5D, 0.0D, 0.5D);
        // 模型正面 = 局部 +Z：机械臂/焊枪朝相邻传送带，传送带沿带线方向
        pose.mulPose(Axis.YP.rotationDegrees(-be.facing().toYRot()));
        switch (gear.kind()) {
            case ARM -> robot(pen, pose, w, t, false);
            case WELDER -> robot(pen, pose, w, t, true);
            case CONVEYOR -> conveyor(pen, pose, w, t);
        }
        pose.popPose();
    }

    // =====================================================================
    //  六轴工业机器人（机械臂=橙漆 / 焊接机器人=白漆）
    // =====================================================================

    private static void robot(Pen p, PoseStack pose, float w, float t, boolean welder) {
        final Mat PAINT = welder ? Mat.WHITE : Mat.ORANGE;
        final float tau = (float) (Math.PI * 2.0);
        final float a = tau * (t / (welder ? 96.0F : 84.0F));
        final float yaw = w * (welder ? 15.0F : 24.0F) * Mth.sin(a);

        // 工作姿态：大臂近立（肘抬高），小臂前伸下探到辊道上的筒段近侧
        final float shW, elW, wpW;
        if (welder) {
            shW = 10.0F + 8.0F * Mth.sin(2.0F * a + 0.4F);
            elW = 112.0F + 8.0F * Mth.sin(2.0F * a + 1.1F);
            wpW = 138.0F - (shW + elW) + 11.0F * Mth.sin(3.0F * a);
        } else {
            shW = 6.0F + 10.0F * Mth.sin(2.0F * a + 0.3F);
            elW = 114.0F + 10.0F * Mth.sin(2.0F * a + 1.0F);
            wpW = 140.0F - (shW + elW) + 13.0F * Mth.sin(2.0F * a + 1.8F);
        }
        final float shoulder = Mth.lerp(w, -8.0F, shW);
        final float elbow = Mth.lerp(w, 58.0F, elW);
        final float wristPitch = Mth.lerp(w, -20.0F, wpW);
        final float wristRoll = w * (welder ? 10.0F : 38.0F) * Mth.sin(2.0F * a + 0.7F);

        // ---------- 基础：铆接钢底板 + 锚栓 + 黄黑警示条 + 基座 ----------
        box(p, pose, -0.41F, 0.0F, -0.41F, 0.41F, 0.045F, 0.41F, Mat.RIVET, T_DARK);
        box(p, pose, -0.39F, 0.04F, -0.39F, 0.39F, 0.058F, 0.39F, Mat.FRAME, T_DARK);
        for (int sx = -1; sx <= 1; sx += 2) {
            for (int sz = -1; sz <= 1; sz += 2) {
                box(p, pose, sx * 0.345F - 0.03F, 0.055F, sz * 0.345F - 0.03F,
                        sx * 0.345F + 0.03F, 0.095F, sz * 0.345F + 0.03F, Mat.STEEL_L, T_MID);
            }
        }
        for (int i = 0; i < 5; i++) {
            final float x0 = -0.35F + i * 0.14F;
            if (i % 2 == 0) {
                box(p, pose, x0, 0.008F, 0.40F, x0 + 0.14F, 0.042F, 0.415F, Mat.HAZARD, T_MID);
                box(p, pose, x0, 0.008F, -0.415F, x0 + 0.14F, 0.042F, -0.40F, Mat.HAZARD, T_MID);
            } else {
                box(p, pose, x0, 0.008F, 0.40F, x0 + 0.14F, 0.042F, 0.415F, Mat.GRAPHITE, T_DARK);
                box(p, pose, x0, 0.008F, -0.415F, x0 + 0.14F, 0.042F, -0.40F, Mat.GRAPHITE, T_DARK);
            }
        }
        // 基座立柱（石墨电机座 + 漆色环 + 回转支承）
        cyl(p, pose, 'y', 0.058F, 0.34F, 0.0F, 0.0F, 0.0F, 0.295F, 0.245F, 16, Mat.GRAPHITE, T_MID);
        cyl(p, pose, 'y', 0.225F, 0.305F, 0.0F, 0.0F, 0.0F, 0.258F, 0.252F, 16, PAINT, T_MID);
        cyl(p, pose, 'y', 0.305F, 0.335F, 0.0F, 0.0F, 0.0F, 0.262F, 0.262F, 16, Mat.STEEL, T_DARK);
        cyl(p, pose, 'y', 0.335F, 0.40F, 0.0F, 0.0F, 0.0F, 0.25F, 0.24F, 16, PAINT, T_DARK);
        box(p, pose, -0.13F, 0.10F, -0.315F, 0.13F, 0.21F, -0.24F, Mat.GRAPHITE, T_LIGHT);
        box(p, pose, -0.09F, 0.13F, -0.325F, 0.09F, 0.18F, -0.312F, Mat.FRAME, T_MID);

        // ---------- 回转转台 ----------
        pose.pushPose();
        pose.translate(0.0F, 0.40F, 0.0F);
        pose.mulPose(Axis.YP.rotationDegrees(yaw));
        box(p, pose, -0.25F, 0.0F, -0.18F, 0.25F, 0.20F, 0.21F, PAINT, T_MID);
        box(p, pose, -0.22F, 0.20F, -0.14F, 0.22F, 0.28F, 0.19F, PAINT, T_LIGHT);
        box(p, pose, -0.18F, 0.28F, -0.10F, 0.18F, 0.32F, 0.15F, PAINT, T_LIGHT);
        // 前部蓝色铭牌（整面单次映射）
        box(p, pose, -0.105F, 0.055F, 0.21F, 0.105F, 0.155F, 0.224F, Mat.PLATE, T_MID);
        // 后置配重箱（石墨 + 散热槽）
        box(p, pose, -0.20F, 0.02F, -0.34F, 0.20F, 0.22F, -0.18F, Mat.GRAPHITE, T_MID);
        box(p, pose, -0.16F, 0.22F, -0.31F, 0.16F, 0.26F, -0.19F, Mat.GRAPHITE, T_LIGHT);
        for (int i = 0; i < 3; i++) {
            box(p, pose, -0.14F + i * 0.10F, 0.14F, -0.352F, -0.08F + i * 0.10F, 0.20F, -0.34F,
                    Mat.FRAME, T_DARK);
        }
        // 肩部驱动鼓（沿 X）+ 两侧漆色端盖
        cyl(p, pose, 'x', -0.23F, 0.23F, 0.0F, 0.20F, 0.02F, 0.15F, 0.15F, 14, Mat.GRAPHITE, T_MID);
        cyl(p, pose, 'x', -0.255F, -0.228F, 0.0F, 0.20F, 0.02F, 0.105F, 0.105F, 14, PAINT, T_LIGHT);
        cyl(p, pose, 'x', 0.228F, 0.255F, 0.0F, 0.20F, 0.02F, 0.105F, 0.105F, 14, PAINT, T_LIGHT);
        // 转台顶部状态灯（工作闪烁）
        final float lamp = (0.30F + 0.70F * (0.5F + 0.5F * Mth.sin(t * 0.22F))) * w;
        if (lamp > 0.03F) {
            glowBox(p, pose, -0.035F, 0.32F, 0.04F, 0.035F, 0.365F, 0.10F, 1.00F, 0.62F, 0.16F, lamp);
        } else {
            box(p, pose, -0.035F, 0.32F, 0.04F, 0.035F, 0.36F, 0.10F, Mat.FRAME, T_DARK);
        }

        // ---------- 肩关节 ----------
        pose.pushPose();
        pose.translate(0.0F, 0.20F, 0.02F);
        pose.mulPose(Axis.XP.rotationDegrees(shoulder));
        // 大臂：下粗上细 + 漆色筋板 + 背后线缆
        box(p, pose, -0.095F, 0.00F, -0.10F, 0.095F, 0.30F, 0.10F, PAINT, T_MID);
        box(p, pose, -0.078F, 0.28F, -0.082F, 0.078F, 0.62F, 0.082F, PAINT, T_MID);
        box(p, pose, -0.072F, 0.30F, 0.078F, 0.072F, 0.44F, 0.094F, PAINT, T_LIGHT);
        box(p, pose, 0.095F, 0.05F, -0.06F, 0.105F, 0.24F, 0.06F, PAINT, T_DARK);
        box(p, pose, -0.105F, 0.05F, -0.06F, -0.095F, 0.24F, 0.06F, PAINT, T_DARK);
        // 侧面黄色警示贴纸
        box(p, pose, 0.078F, 0.41F, -0.04F, 0.085F, 0.53F, 0.04F, Mat.LABEL, T_MID);
        // 背部波纹线缆束（贝塞尔软管）
        hose(p, pose, 0.0F, 0.05F, -0.12F, 0.0F, 0.26F, -0.19F, 0.0F, 0.50F, -0.15F, 0.0F, 0.60F, -0.10F,
                0.024F, Mat.RUBBER, T_MID);
        hose(p, pose, 0.05F, 0.04F, -0.11F, 0.06F, 0.28F, -0.16F, 0.05F, 0.48F, -0.135F, 0.04F, 0.59F, -0.09F,
                0.014F, Mat.RUBBER, T_LIGHT);

        // ---------- 肘关节 ----------
        pose.pushPose();
        pose.translate(0.0F, 0.62F, 0.0F);
        pose.mulPose(Axis.XP.rotationDegrees(elbow));
        cyl(p, pose, 'x', -0.17F, 0.17F, 0.0F, 0.0F, 0.0F, 0.13F, 0.13F, 14, Mat.GRAPHITE, T_MID);
        cyl(p, pose, 'x', -0.195F, -0.168F, 0.0F, 0.0F, 0.0F, 0.09F, 0.09F, 14, PAINT, T_LIGHT);
        cyl(p, pose, 'x', 0.168F, 0.195F, 0.0F, 0.0F, 0.0F, 0.09F, 0.09F, 14, PAINT, T_LIGHT);
        box(p, pose, -0.10F, -0.05F, -0.27F, 0.10F, 0.13F, -0.13F, Mat.GRAPHITE, T_MID);
        box(p, pose, -0.08F, 0.13F, -0.25F, 0.08F, 0.16F, -0.15F, PAINT, T_DARK);
        // 小臂
        box(p, pose, -0.068F, 0.06F, -0.07F, 0.068F, 0.30F, 0.07F, PAINT, T_MID);
        box(p, pose, -0.052F, 0.28F, -0.054F, 0.052F, 0.56F, 0.054F, PAINT, T_MID);
        box(p, pose, -0.036F, 0.30F, 0.050F, 0.036F, 0.50F, 0.064F, PAINT, T_LIGHT);
        if (welder) {
            // 蓝色送丝机
            box(p, pose, -0.065F, 0.24F, -0.17F, 0.065F, 0.38F, -0.07F, Mat.BLUE, T_MID);
            box(p, pose, -0.055F, 0.38F, -0.16F, 0.055F, 0.405F, -0.08F, Mat.FRAME, T_LIGHT);
            box(p, pose, -0.03F, 0.27F, -0.178F, 0.03F, 0.34F, -0.17F, Mat.PLATE, T_MID);
        }
        hose(p, pose, 0.0F, 0.0F, -0.17F, 0.0F, 0.14F, -0.15F, 0.0F, 0.38F, -0.10F, 0.0F, 0.53F, -0.08F,
                0.020F, Mat.RUBBER, T_MID);

        // ---------- 腕部 ----------
        pose.pushPose();
        pose.translate(0.0F, 0.56F, 0.0F);
        cyl(p, pose, 'y', 0.0F, 0.075F, 0.0F, 0.0F, 0.0F, 0.066F, 0.066F, 12, Mat.GRAPHITE, T_MID);
        pose.translate(0.0F, 0.075F, 0.0F);
        pose.mulPose(Axis.YP.rotationDegrees(wristRoll));
        pose.mulPose(Axis.XP.rotationDegrees(wristPitch));
        box(p, pose, -0.095F, -0.02F, -0.055F, 0.095F, 0.06F, 0.07F, Mat.GRAPHITE, T_LIGHT);
        cyl(p, pose, 'x', -0.095F, 0.095F, 0.085F, 0.0F, 0.0F, 0.062F, 0.062F, 12, Mat.GRAPHITE, T_LIGHT);
        cyl(p, pose, 'x', -0.11F, -0.094F, 0.085F, 0.0F, 0.0F, 0.048F, 0.048F, 12, PAINT, T_LIGHT);
        cyl(p, pose, 'x', 0.094F, 0.11F, 0.085F, 0.0F, 0.0F, 0.048F, 0.048F, 12, PAINT, T_LIGHT);
        cyl(p, pose, 'y', 0.13F, 0.19F, 0.0F, 0.0F, 0.0F, 0.048F, 0.042F, 12, Mat.STEEL_L, T_MID);

        // ---------- 末端工具 ----------
        pose.pushPose();
        pose.translate(0.0F, 0.19F, 0.0F);
        if (welder) {
            welderTool(p, pose, w, t, a);
        } else {
            gripperTool(p, pose, w, a);
        }
        pose.popPose();

        pose.popPose(); // 腕
        pose.popPose(); // 肘
        pose.popPose(); // 肩
        pose.popPose(); // 转台
    }

    /** 并联夹爪：结构钢基座 + 石墨壳体 + 双钢指（黑色夹垫），工作时张合。 */
    private static void gripperTool(Pen p, PoseStack pose, float w, float a) {
        box(p, pose, -0.095F, 0.0F, -0.06F, 0.095F, 0.045F, 0.06F, Mat.FRAME, T_MID);
        box(p, pose, -0.07F, 0.045F, -0.05F, 0.07F, 0.14F, 0.05F, Mat.GRAPHITE, T_LIGHT);
        box(p, pose, -0.065F, 0.085F, 0.05F, 0.065F, 0.115F, 0.062F, Mat.STEEL_L, T_MID);
        final float grab = 0.5F + 0.5F * Mth.sin(2.0F * a + 0.9F);
        final float open = Mth.lerp(0.60F, 0.10F + 0.90F * grab, w);
        final float d = 0.062F + 0.085F * open;
        for (int s = -1; s <= 1; s += 2) {
            final float sx = s * d;
            box(p, pose, sx - 0.024F, 0.14F, -0.042F, sx + 0.024F, 0.31F, 0.042F, Mat.STEEL, T_LIGHT);
            box(p, pose, sx - 0.012F, 0.16F, 0.042F, sx + 0.012F, 0.29F, 0.050F, Mat.STEEL_L, T_MID);
            final float inner = sx - s * 0.012F;
            box(p, pose, Math.min(inner, inner - s * 0.018F), 0.20F, -0.032F,
                    Math.max(inner, inner - s * 0.018F), 0.30F, 0.032F, Mat.RUBBER, T_MID);
            cyl(p, pose, 'x', sx - 0.03F, sx + 0.03F, 0.155F, 0.0F, 0.0F, 0.022F, 0.022F, 10,
                    Mat.GRAPHITE, T_LIGHT);
        }
    }

    /** 焊接工具：绝缘座 + 浅色枪体 + 紫铜鹅颈 + 导电嘴 + 送丝软管 + 弧光/火花（沿工具轴 +Y）。 */
    private static void welderTool(Pen p, PoseStack pose, float w, float t, float a) {
        cyl(p, pose, 'y', 0.0F, 0.045F, 0.0F, 0.0F, 0.0F, 0.050F, 0.042F, 12, Mat.GRAPHITE, T_LIGHT);
        box(p, pose, -0.042F, 0.045F, -0.040F, 0.042F, 0.145F, 0.042F, Mat.WHITE, T_LIGHT);
        box(p, pose, -0.046F, 0.070F, -0.044F, 0.046F, 0.098F, 0.046F, Mat.GRAPHITE, T_LIGHT);
        box(p, pose, -0.018F, 0.112F, 0.041F, 0.018F, 0.135F, 0.048F, Mat.BLUE, T_MID);
        // 鹅颈：紫铜管 + 钢导电嘴
        beam(p, pose, 0.0F, 0.145F, 0.012F, 0.0F, 0.195F, 0.034F, 0.046F, 0.042F, Mat.COPPER, T_LIGHT);
        beam(p, pose, 0.0F, 0.195F, 0.034F, 0.0F, 0.232F, 0.026F, 0.038F, 0.036F, Mat.COPPER, T_MID);
        beam(p, pose, 0.0F, 0.232F, 0.026F, 0.0F, 0.262F, 0.018F, 0.026F, 0.026F, Mat.STEEL, T_LIGHT);
        // 送丝软管 + 沿枪体的细送丝管
        hose(p, pose, 0.055F, 0.005F, -0.025F, 0.115F, 0.06F, -0.07F, 0.085F, 0.16F, -0.02F, 0.04F, 0.13F, 0.02F,
                0.018F, Mat.RUBBER, T_MID);
        beam(p, pose, 0.028F, 0.12F, 0.045F, 0.016F, 0.235F, 0.035F, 0.014F, 0.014F, Mat.STEEL, T_DARK);

        if (w > 0.04F) {
            final float flick = 0.72F + 0.28F * Mth.sin(t * 2.9F) * Mth.sin(t * 1.7F + 0.8F);
            final float tipX = 0.0F, tipY = 0.270F, tipZ = 0.015F;
            final float g = w * flick;
            glowBox(p, pose, tipX - 0.020F, tipY - 0.010F, tipZ - 0.020F,
                    tipX + 0.020F, tipY + 0.040F, tipZ + 0.024F, ARC_CORE[0], ARC_CORE[1], ARC_CORE[2], 0.95F * g);
            glowBox(p, pose, tipX - 0.050F, tipY - 0.020F, tipZ - 0.050F,
                    tipX + 0.050F, tipY + 0.085F, tipZ + 0.055F, ARC_CYAN[0], ARC_CYAN[1], ARC_CYAN[2], 0.42F * g);
            glowBox(p, pose, tipX - 0.085F, tipY - 0.035F, tipZ - 0.085F,
                    tipX + 0.085F, tipY + 0.130F, tipZ + 0.090F, ARC_CYAN[0], ARC_CYAN[1], ARC_CYAN[2], 0.16F * g);
            for (int i = 0; i < 6; i++) {
                final float u = ((t * 0.062F + i * 0.173F) % 1.0F);
                final float ang = i * 1.9F + 0.4F + a * 0.5F;
                final float rad = 0.045F + 0.045F * (i % 3);
                final float sx = Mth.cos(ang) * rad * u * 2.0F;
                final float sz = Mth.sin(ang) * rad * u * 1.8F;
                final float sy = 0.03F + 0.12F * u - 0.32F * u * u;
                final float s = 0.015F * (1.0F - 0.55F * u);
                glowBox(p, pose, tipX + sx - s, tipY + sy - s, tipZ + sz - s,
                        tipX + sx + s, tipY + sy + s, tipZ + sz + s,
                        SPARK[0], SPARK[1], SPARK[2], (1.0F - u) * w);
            }
        }
    }

    // =====================================================================
    //  组装传送带（重载辊道输送机 + 火箭筒段）
    // =====================================================================

    private static void conveyor(Pen p, PoseStack pose, float w, float t) {
        // ---------- 支腿 + 地脚 + 斜撑 ----------
        for (int sx = -1; sx <= 1; sx += 2) {
            for (int sz = -1; sz <= 1; sz += 2) {
                final float lx = sx * 0.335F;
                final float lz = sz * 0.40F;
                box(p, pose, lx - 0.040F, 0.0F, lz - 0.040F, lx + 0.040F, 0.27F, lz + 0.040F, Mat.FRAME, T_MID);
                box(p, pose, lx - 0.070F, 0.0F, lz - 0.070F, lx + 0.070F, 0.030F, lz + 0.070F, Mat.RIVET, T_MID);
                box(p, pose, lx - 0.030F, 0.030F, lz - 0.030F, lx + 0.030F, 0.055F, lz + 0.030F,
                        Mat.STEEL_L, T_DARK);
                beam(p, pose, lx, 0.14F, lz * 0.35F, sx * 0.37F, 0.29F, lz * 0.48F, 0.030F, 0.030F,
                        Mat.FRAME, T_DARKER);
            }
        }
        // ---------- 纵向侧梁（结构钢）+ 亮钢翼缘 + 黄黑警示条 ----------
        for (int sx = -1; sx <= 1; sx += 2) {
            final float xa = sx * 0.385F, xb = sx * 0.495F;
            final float x0 = Math.min(xa, xb), x1 = Math.max(xa, xb);
            box(p, pose, x0, 0.265F, -0.5F, x1, 0.410F, 0.5F, Mat.FRAME, T_MID);
            final float fx0 = sx > 0 ? 0.365F : -0.505F, fx1 = sx > 0 ? 0.505F : 0.365F;
            box(p, pose, fx0, 0.405F, -0.5F, fx1, 0.432F, 0.5F, Mat.STEEL, T_MID);
            final float ox0 = sx > 0 ? 0.495F : -0.506F, ox1 = sx > 0 ? 0.506F : -0.495F;
            for (int i = 0; i < 8; i++) {
                final float z0 = -0.5F + i * 0.125F;
                if (i % 2 == 0) {
                    box(p, pose, ox0, 0.292F, z0 + 0.004F, ox1, 0.392F, z0 + 0.121F, Mat.HAZARD, T_MID);
                } else {
                    box(p, pose, ox0, 0.292F, z0 + 0.004F, ox1, 0.392F, z0 + 0.121F, Mat.GRAPHITE, T_DARK);
                }
            }
        }
        // ---------- 横撑 ----------
        for (int i = 0; i < 4; i++) {
            final float z = -0.375F + i * 0.25F;
            box(p, pose, -0.385F, 0.30F, z - 0.022F, 0.385F, 0.355F, z + 0.022F, Mat.FRAME, T_DARKER);
        }
        // ---------- 驱动减速电机（左侧梁下）+ 蓝色铭牌 ----------
        box(p, pose, -0.24F, 0.13F, -0.26F, -0.06F, 0.29F, -0.06F, Mat.FRAME, T_DARK);
        box(p, pose, -0.20F, 0.20F, -0.062F, -0.10F, 0.26F, -0.048F, Mat.PLATE, T_MID);
        cyl(p, pose, 'z', -0.30F, -0.06F, -0.15F, 0.21F, 0.0F, 0.070F, 0.070F, 12, Mat.GRAPHITE, T_MID);
        cyl(p, pose, 'z', -0.31F, -0.30F, -0.15F, 0.21F, 0.0F, 0.045F, 0.045F, 12, Mat.BLUE, T_LIGHT);
        // ---------- 两侧导向护轨（亮钢护条 + 深灰支座） ----------
        for (int sx = -1; sx <= 1; sx += 2) {
            final float gx = sx * 0.325F;
            box(p, pose, gx - 0.014F, 0.478F, -0.5F, gx + 0.014F, 0.530F, 0.5F, Mat.STEEL, T_MID);
            box(p, pose, gx - 0.014F, 0.526F, -0.5F, gx + 0.014F, 0.536F, 0.5F, Mat.STEEL_L, T_LIGHT);
            for (int i = 0; i < 4; i++) {
                final float z = -0.42F + i * 0.28F;
                box(p, pose, gx - 0.010F, 0.430F, z - 0.025F, gx + 0.010F, 0.478F, z + 0.025F,
                        Mat.FRAME, T_DARKER);
            }
        }
        // ---------- 辊筒 ×9（车削钢，工作时转动） ----------
        final float spin = t * 0.44F;
        for (int k = 0; k < 9; k++) {
            final float z = -0.48F + k * 0.12F;
            cyl(p, pose, 'x', -0.36F, 0.36F, 0.0F, ROLLER_Y, z, ROLLER_R, ROLLER_R, 12, Mat.ROLLER, T_MID);
            cyl(p, pose, 'x', -0.386F, -0.355F, 0.0F, ROLLER_Y, z, 0.026F, 0.026F, 8, Mat.FRAME, T_DARK);
            cyl(p, pose, 'x', 0.355F, 0.386F, 0.0F, ROLLER_Y, z, 0.026F, 0.026F, 8, Mat.FRAME, T_DARK);
            // 辊面深色标记条（2 条对置，绕 X 轴转动；朝下半圈省掉）
            final float th = spin + k * 0.62F;
            for (int m = 0; m < 2; m++) {
                final float ang = th + m * Mth.PI;
                final float dy = Mth.sin(ang) * (ROLLER_R + 0.004F);
                final float dz = Mth.cos(ang) * (ROLLER_R + 0.004F);
                if (dy > -0.012F) {
                    box(p, pose, -0.315F, ROLLER_Y + dy - 0.007F, z + dz - 0.009F,
                            0.315F, ROLLER_Y + dy + 0.007F, z + dz + 0.009F, Mat.GRAPHITE, T_DARKER);
                }
            }
        }
        // ---------- 火箭筒段（白漆蒙皮 + 橙环 + 环缝，滚动前进） ----------
        // 筒段本体不封端：相邻传送带格首尾相接拼成连续长筒（封端会在每格边界露出一圈端盖）
        cylOpen(p, pose, 'z', -0.5F, 0.5F, 0.0F, TUBE_Y, 0.0F, TUBE_R, TUBE_R, 16, Mat.TUBE, T_MID);
        final float scroll = t * 0.048F;
        final float bandBase = wrap(scroll + 0.15F, BAND_PERIOD);
        final float seamBase = wrap(scroll + 0.95F, BAND_PERIOD);
        for (int k = -1; k <= 1; k++) {
            final float zc = bandBase + k * BAND_PERIOD;
            if (Math.abs(zc) < 0.5F - 0.05F) {
                cyl(p, pose, 'z', zc - 0.042F, zc + 0.042F, 0.0F, TUBE_Y, 0.0F,
                        TUBE_R + 0.005F, TUBE_R + 0.005F, 16, Mat.ORANGE, T_MID);
                cyl(p, pose, 'z', zc - 0.042F, zc - 0.030F, 0.0F, TUBE_Y, 0.0F,
                        TUBE_R + 0.0065F, TUBE_R + 0.0065F, 16, Mat.STEEL_L, T_MID);
            }
            final float zs = seamBase + k * BAND_PERIOD;
            if (Math.abs(zs) < 0.5F - 0.025F) {
                cyl(p, pose, 'z', zs - 0.014F, zs + 0.014F, 0.0F, TUBE_Y, 0.0F,
                        TUBE_R + 0.004F, TUBE_R + 0.004F, 16, Mat.STEEL, T_DARK);
            }
        }
    }

    /** 把 v 折回 [-period/2, period/2]。 */
    private static float wrap(float v, float period) {
        float r = v % period;
        if (r < 0) {
            r += period;
        }
        return r - period * 0.5F;
    }

    // =====================================================================
    //  带 UV 的盒体 / 棱柱绘制
    // =====================================================================

    private static void box(Pen p, PoseStack pose, float x0, float y0, float z0,
                            float x1, float y1, float z1, Mat m, float tint) {
        boxUV(p.vc, pose, x0, y0, z0, x1, y1, z1, m, tint);
    }

    /** 轴对齐盒体：每个面按平面坐标映射图集 UV（长面自动平铺），法线逐面。 */
    private static void boxUV(VertexConsumer vc, PoseStack pose, float x0, float y0, float z0,
                              float x1, float y1, float z1, Mat m, float tint) {
        // 顶 (+Y)：平面 (x,z)
        face(vc, pose, m, tint, 0, 1, 0,
                x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, 0);
        // 底 (-Y)
        face(vc, pose, m, tint, 0, -1, 0,
                x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1, 0);
        // -Z：平面 (x,y)
        face(vc, pose, m, tint, 0, 0, -1,
                x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, 2);
        // +Z
        face(vc, pose, m, tint, 0, 0, 1,
                x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, 2);
        // +X：平面 (z,y)
        face(vc, pose, m, tint, 1, 0, 0,
                x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, 1);
        // -X
        face(vc, pose, m, tint, -1, 0, 0,
                x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, 1);
    }

    /**
     * 单面四边形：uvCode 0=(x,z) 1=(z,y) 2=(x,y)。stretch 材质（tile<=0，贴纸/铭牌）按该面 4 角归一化 0..1。
     */
    private static void face(VertexConsumer vc, PoseStack pose, Mat m, float tint,
                             float nx, float ny, float nz,
                             float ax, float ay, float az, float bx, float by, float bz,
                             float cx, float cy, float cz, float dx, float dy, float dz, int uvCode) {
        final float[][] pos = {{ax, ay, az}, {bx, by, bz}, {cx, cy, cz}, {dx, dy, dz}};
        final float[][] n = {{nx, ny, nz}, {nx, ny, nz}, {nx, ny, nz}, {nx, ny, nz}};
        final float[][] uv = new float[4][];
        final boolean stretch = m.tile <= 0.0F;
        float minA = 0, maxA = 1, minB = 0, maxB = 1;
        if (stretch) {
            minA = Float.MAX_VALUE;
            maxA = -Float.MAX_VALUE;
            minB = Float.MAX_VALUE;
            maxB = -Float.MAX_VALUE;
            for (float[] q : pos) {
                final float pa = planar(q, uvCode, true);
                final float pb = planar(q, uvCode, false);
                minA = Math.min(minA, pa);
                maxA = Math.max(maxA, pa);
                minB = Math.min(minB, pb);
                maxB = Math.max(maxB, pb);
            }
        }
        for (int i = 0; i < 4; i++) {
            float pa = planar(pos[i], uvCode, true);
            float pb = planar(pos[i], uvCode, false);
            if (stretch) {
                pa = (maxA - minA) < 1e-6F ? 0.5F : (pa - minA) / (maxA - minA);
                pb = (maxB - minB) < 1e-6F ? 0.5F : (pb - minB) / (maxB - minB);
            }
            uv[i] = uvOf(m, pa, pb);
        }
        emitQuad(vc, pose, pos, n, uv, tint, tint, tint, 1.0F);
    }

    private static float planar(float[] q, int code, boolean first) {
        return switch (code) {
            case 0 -> first ? q[0] : q[2]; // (x, z)
            case 1 -> first ? q[2] : q[1]; // (z, y)
            default -> first ? q[0] : q[1]; // (x, y)
        };
    }

    /** 平铺坐标 (a,b) → 图集 uv（b 增高对应贴图向上）。 */
    private static float[] uvOf(Mat m, float a, float b) {
        float fu, fv;
        if (m.tile <= 0.0F) {
            fu = clamp01(a);
            fv = clamp01(b);
        } else {
            fu = a / m.tile;
            fu -= (float) Math.floor(fu);
            final float t = b / m.tile;
            fv = t - (float) Math.floor(t);
        }
        final float pad = 0.5F / PX;
        final float u = m.u0 + pad + fu * (m.u1 - m.u0 - 2.0F * pad);
        final float v = m.v1 - pad - fv * (m.v1 - m.v0 - 2.0F * pad);
        return new float[]{u, v};
    }

    private static float clamp01(float v) {
        return v < 0.0F ? 0.0F : Math.min(1.0F, v);
    }

    /**
     * 多边棱柱/圆台（沿 axis 从 a0 到 a1，半径 r0→r1）。侧面按周向/轴向展开映射 UV 并逐顶点法线；
     * 端盖按径向平面映射。
     */
    private static void cyl(Pen p, PoseStack pose, char axis, float a0, float a1,
                            float cx, float cy, float cz, float r0, float r1, int sides,
                            Mat m, float tint) {
        cylCaps(p, pose, axis, a0, a1, cx, cy, cz, r0, r1, sides, m, tint, true);
    }

    /** 不封端圆筒（连续筒段本体用：跨方块拼接处不留端盖）。 */
    private static void cylOpen(Pen p, PoseStack pose, char axis, float a0, float a1,
                                float cx, float cy, float cz, float r0, float r1, int sides,
                                Mat m, float tint) {
        cylCaps(p, pose, axis, a0, a1, cx, cy, cz, r0, r1, sides, m, tint, false);
    }

    private static void cylCaps(Pen p, PoseStack pose, char axis, float a0, float a1,
                                float cx, float cy, float cz, float r0, float r1, int sides,
                                Mat m, float tint, boolean caps) {
        final VertexConsumer vc = p.vc;
        final float step = (float) (Math.PI * 2.0 / sides);
        final float circ = (float) (2.0 * Math.PI * (r0 + r1) * 0.5F);
        final float reps = m.tile <= 0.0F ? 1.0F : Math.max(1.0F, Math.round(circ / m.tile));
        for (int i = 0; i < sides; i++) {
            final float th0 = i * step;
            final float th1 = th0 + step;
            final float[] p00 = ringPoint(axis, a0, cx, cy, cz, r0, th0);
            final float[] p01 = ringPoint(axis, a0, cx, cy, cz, r0, th1);
            final float[] p10 = ringPoint(axis, a1, cx, cy, cz, r1, th0);
            final float[] p11 = ringPoint(axis, a1, cx, cy, cz, r1, th1);
            final float[][] pos = {p00, p01, p11, p10};
            final float[] n0 = ringNormal(axis, th0);
            final float[] n1 = ringNormal(axis, th1);
            final float[][] n = {n0, n1, n1, n0};
            final float[] u00 = uvCyl(m, th0, reps, a0);
            final float[] u01 = uvCyl(m, th1, reps, a0);
            final float[] u11 = uvCyl(m, th1, reps, a1);
            final float[] u10 = uvCyl(m, th0, reps, a1);
            emitQuad(vc, pose, pos, n, new float[][]{u00, u01, u11, u10}, tint, tint, tint, 1.0F);
        }
        if (!caps) {
            return;
        }
        // 端盖
        for (int end = 0; end < 2; end++) {
            final float a = end == 0 ? a0 : a1;
            final float r = end == 0 ? r0 : r1;
            final int sign = end == 0 ? -1 : 1;
            final float[] cn = axisNormal(axis, sign);
            final float[] cc = axis == 'x' ? new float[]{a, cy, cz}
                    : axis == 'y' ? new float[]{cx, a, cz} : new float[]{cx, cy, a};
            final int uvCode = axis == 'y' ? 0 : axis == 'z' ? 2 : 1;
            final float[][] n4 = {cn, cn, cn, cn};
            for (int i = 0; i < sides; i++) {
                final float th0 = i * step;
                final float th1 = th0 + step;
                final float[] v0 = ringPoint(axis, a, cx, cy, cz, r, th0);
                final float[] v1 = ringPoint(axis, a, cx, cy, cz, r, th1);
                final float[][] pos = {cc, v0, v1, v1};
                final float[][] uv = new float[4][];
                for (int k = 0; k < 4; k++) {
                    uv[k] = uvOf(m, planar(pos[k], uvCode, true), planar(pos[k], uvCode, false));
                }
                emitQuad(vc, pose, pos, n4, uv, tint, tint, tint, 1.0F);
            }
        }
    }

    private static float[] uvCyl(Mat m, float th, float reps, float axis) {
        // 周向坐标 = 角度分数 * 周向重复数；轴向坐标 = 轴坐标（平铺后由 uvOf 归一）
        final float circCoord = (th / (float) (Math.PI * 2.0)) * reps * (m.tile <= 0 ? 1.0F : m.tile);
        return uvOf(m, circCoord, axis);
    }

    private static float[] ringPoint(char axis, float a, float cx, float cy, float cz, float r, float th) {
        final float u = Mth.cos(th) * r;
        final float v = Mth.sin(th) * r;
        return switch (axis) {
            case 'x' -> new float[]{a, cy + u, cz + v};
            case 'y' -> new float[]{cx + u, a, cz + v};
            default -> new float[]{cx + u, cy + v, a};
        };
    }

    private static float[] ringNormal(char axis, float th) {
        final float u = Mth.cos(th);
        final float v = Mth.sin(th);
        return switch (axis) {
            case 'x' -> new float[]{0.0F, u, v};
            case 'y' -> new float[]{u, 0.0F, v};
            default -> new float[]{u, v, 0.0F};
        };
    }

    private static float[] axisNormal(char axis, int sign) {
        return switch (axis) {
            case 'x' -> new float[]{sign, 0, 0};
            case 'y' -> new float[]{0, sign, 0};
            default -> new float[]{0, 0, sign};
        };
    }

    /** 两点间方截面梁（软管/斜撑/鹅颈用），UV 沿梁长平铺。 */
    private static void beam(Pen p, PoseStack pose, float x0, float y0, float z0,
                             float x1, float y1, float z1, float w, float h, Mat m, float tint) {
        final float dx = x1 - x0, dy = y1 - y0, dz = z1 - z0;
        final float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1e-5F) {
            return;
        }
        final float yaw = (float) Math.toDegrees(Math.atan2(dx, dz));
        final float horiz = (float) Math.sqrt(dx * dx + dz * dz);
        final float pitch = (float) Math.toDegrees(Math.atan2(dy, horiz));
        pose.pushPose();
        pose.translate(x0, y0, z0);
        pose.mulPose(Axis.YP.rotationDegrees(yaw));
        pose.mulPose(Axis.XP.rotationDegrees(-pitch));
        boxUV(p.vc, pose, -w * 0.5F, -h * 0.5F, 0.0F, w * 0.5F, h * 0.5F, len, m, tint);
        pose.popPose();
    }

    /** 三次贝塞尔软管（分 6 段方梁近似）。 */
    private static void hose(Pen p, PoseStack pose, float x0, float y0, float z0,
                             float x1, float y1, float z1, float x2, float y2, float z2,
                             float x3, float y3, float z3, float r, Mat m, float tint) {
        final int steps = 6;
        float px = x0, py = y0, pz = z0;
        for (int i = 1; i <= steps; i++) {
            final float u = i / (float) steps;
            final float q = 1.0F - u;
            final float nx = q * q * q * x0 + 3 * q * q * u * x1 + 3 * q * u * u * x2 + u * u * u * x3;
            final float ny = q * q * q * y0 + 3 * q * q * u * y1 + 3 * q * u * u * y2 + u * u * u * y3;
            final float nz = q * q * q * z0 + 3 * q * q * u * z1 + 3 * q * u * u * z2 + u * u * u * z3;
            beam(p, pose, px, py, pz, nx, ny, nz, r * 2.0F, r * 2.0F, m, tint);
            px = nx;
            py = ny;
            pz = nz;
        }
    }

    // =====================================================================
    //  自发光（弧光/火花/状态灯）：不走图集材质，UV 取亮钢白区，颜色直接给
    // =====================================================================

    private static void glowBox(Pen p, PoseStack pose, float x0, float y0, float z0,
                                float x1, float y1, float z1, float r, float g, float b, float a) {
        rawBox(p.glow, pose, x0, y0, z0, x1, y1, z1, r, g, b, a);
    }

    private static void rawBox(VertexConsumer vc, PoseStack pose, float x0, float y0, float z0,
                               float x1, float y1, float z1, float r, float g, float b, float a) {
        rawQuad(vc, pose, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0, 0, 1, 0, r, g, b, a);
        rawQuad(vc, pose, x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1, 0, -1, 0, r, g, b, a);
        rawQuad(vc, pose, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, 0, 0, -1, r, g, b, a);
        rawQuad(vc, pose, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, 0, 0, 1, r, g, b, a);
        rawQuad(vc, pose, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, 1, 0, 0, r, g, b, a);
        rawQuad(vc, pose, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, -1, 0, 0, r, g, b, a);
    }

    private static void rawQuad(VertexConsumer vc, PoseStack pose,
                                float ax, float ay, float az, float bx, float by, float bz,
                                float cx, float cy, float cz, float dx, float dy, float dz,
                                float nx, float ny, float nz, float r, float g, float b, float a) {
        final float[][] pos = {{ax, ay, az}, {bx, by, bz}, {cx, cy, cz}, {dx, dy, dz}};
        final float[] n = {nx, ny, nz};
        final float[][] ns = {n, n, n, n};
        final float[][] uv = {{GLOW_U, GLOW_V}, {GLOW_U, GLOW_V}, {GLOW_U, GLOW_V}, {GLOW_U, GLOW_V}};
        emitQuad(vc, pose, pos, ns, uv, r, g, b, a);
    }

    // =====================================================================
    //  顶点发射（固定主光烘焙 + UV）
    // =====================================================================

    private static void emitQuad(VertexConsumer vc, PoseStack pose,
                                 float[][] pos, float[][] ns, float[][] uvs,
                                 float r, float g, float b, float alpha) {
        final PoseStack.Pose last = pose.last();
        for (int i = 0; i < 4; i++) {
            final float[] q = pos[i];
            final float[] n = ns[i];
            final Vector3f wn = last.normal().transform(new Vector3f(n[0], n[1], n[2]));
            if (wn.lengthSquared() > 1e-8F) {
                wn.normalize();
            }
            final float d = Math.max(0.0F, wn.x() * LX + wn.y() * LY + wn.z() * LZ);
            // 环境 0.46 + 主光 0.54 + 轻微天光反照：多档连续过渡
            final float k = 0.46F + 0.54F * d + 0.05F * Math.max(0.0F, wn.y());
            vc.addVertex(last, q[0], q[1], q[2])
                    .setColor(Math.min(1.0F, r * k), Math.min(1.0F, g * k), Math.min(1.0F, b * k), alpha)
                    .setUv(uvs[i][0], uvs[i][1])
                    .setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(LightTexture.FULL_BRIGHT)
                    .setNormal(wn.x(), wn.y(), wn.z());
        }
    }
}
