package me.moltea.newhorizon.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.block.ProtonPadArmBlock;
import me.moltea.newhorizon.block.ProtonPadArmBlockEntity;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 质子号发射台折臂 BER：按方块状态的 FACING × STAGE 画 3D 折臂。
 *
 * <p>网格基准朝 north（角格 (-3,-3)），其余朝向绕格心做 y 旋转 90/180/270。
 * 亮度用 FULL_BRIGHT，明暗已烘进顶点色（同 {@link RotorRenderer}）。
 */
public class ProtonPadArmRenderer implements BlockEntityRenderer<ProtonPadArmBlockEntity> {

    private static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(
            NewHorizonCore.MODID, "textures/block/proton_pad_arm.png");

    public ProtonPadArmRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public void render(ProtonPadArmBlockEntity be, float partialTick, PoseStack pose,
                       MultiBufferSource buffers, int packedLight, int packedOverlay) {
        final BlockState state = be.getBlockState();
        if (!(state.getBlock() instanceof ProtonPadArmBlock)) {
            return;
        }
        final int stage = state.getValue(ProtonPadArmBlock.STAGE);
        final Direction facing = state.getValue(ProtonPadArmBlock.FACING);
        // 基准模型朝 +x+z（对应角 (-3,-3)，FACING=NORTH）。
        // JOML 绕 +y 正角把 +z 转向 +x，故：WEST→90°（角 (-3,2) 朝内 +x,-z）、
        // SOUTH→180°（角 (2,2)）、EAST→270°（角 (2,-3) 朝内 -x,+z）。
        final float deg = switch (facing) {
            case WEST -> 90.0F;
            case SOUTH -> 180.0F;
            case EAST -> 270.0F;
            default -> 0.0F;
        };
        final float[] mesh = ProtonPadArmMesh.get(stage);
        if (mesh.length == 0) {
            return;
        }
        final VertexConsumer consumer = buffers.getBuffer(RenderType.entityCutoutNoCull(TEXTURE));
        pose.pushPose();
        pose.translate(0.5D, 0.0D, 0.5D);
        pose.mulPose(Axis.YP.rotationDegrees(deg));
        pose.translate(-0.5D, 0.0D, -0.5D);
        final PoseStack.Pose entry = pose.last();
        for (int i = 0; i < mesh.length; i += ProtonPadArmMesh.STRIDE) {
            consumer.addVertex(entry, mesh[i], mesh[i + 1], mesh[i + 2])
                    .setColor(mesh[i + 5], mesh[i + 6], mesh[i + 7], 1.0F)
                    .setUv(mesh[i + 3], mesh[i + 4])
                    .setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(LightTexture.FULL_BRIGHT)
                    .setNormal(entry, mesh[i + 8], mesh[i + 9], mesh[i + 10]);
        }
        pose.popPose();
    }
}
