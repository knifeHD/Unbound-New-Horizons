package me.moltea.newhorizon.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.block.ProtonSupportTowerBlock;
import me.moltea.newhorizon.block.ProtonSupportTowerBlockEntity;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 质子号火箭支撑塔 BER（v45）：每个 {@code proton_support_tower} 方块只画 1×1×1 的塔架段，
 * 由 2 宽 × 28 层方块堆叠成完整支架塔。上下相邻为塔体/输入口方块时自动去掉底座/顶帽，
 * 只有最底层加底座、最顶层加顶帽与红色航标灯；每 4 层一圈橙色箍带。
 *
 * <p>嵌入塔身的流体/电量输入口是 HV 通用接口（MBD2 机器），本渲染器把它们视为塔体连续段。
 */
public class ProtonSupportTowerRenderer implements BlockEntityRenderer<ProtonSupportTowerBlockEntity> {

    private static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(
            NewHorizonCore.MODID, "textures/block/proton_support_tower.png");

    public ProtonSupportTowerRenderer(BlockEntityRendererProvider.Context context) {
    }

    /** 塔体方块：支撑塔本体 + 嵌在塔身里的两个输入口。 */
    static boolean isTowerPart(BlockState state) {
        if (state.getBlock() instanceof ProtonSupportTowerBlock) {
            return true;
        }
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        if (!NewHorizonCore.MODID.equals(id.getNamespace())) {
            return false;
        }
        String path = id.getPath();
        return "hv_fluid_port_in".equals(path) || "hv_energy_port_in".equals(path);
    }

    @Override
    public void render(ProtonSupportTowerBlockEntity be, float partialTick, PoseStack pose,
                       MultiBufferSource buffers, int packedLight, int packedOverlay) {
        final Level level = be.getLevel();
        final BlockPos pos = be.getBlockPos();
        int flags = 0;
        if (level == null || !isTowerPart(level.getBlockState(pos.below()))) {
            flags |= ProtonSupportTowerMesh.BOTTOM;
        }
        if (level == null || !isTowerPart(level.getBlockState(pos.above()))) {
            flags |= ProtonSupportTowerMesh.TOP;
        }
        if (Math.floorMod(pos.getY(), 4) == 0) {
            flags |= ProtonSupportTowerMesh.BELT;
        }
        final float[] mesh = ProtonSupportTowerMesh.get(flags);
        if (mesh.length == 0) {
            return;
        }
        final VertexConsumer consumer = buffers.getBuffer(RenderType.entityCutoutNoCull(TEXTURE));
        final PoseStack.Pose entry = pose.last();
        for (int i = 0; i < mesh.length; i += ProtonSupportTowerMesh.STRIDE) {
            consumer.addVertex(entry, mesh[i], mesh[i + 1], mesh[i + 2])
                    .setColor(mesh[i + 5], mesh[i + 6], mesh[i + 7], 1.0F)
                    .setUv(mesh[i + 3], mesh[i + 4])
                    .setOverlay(OverlayTexture.NO_OVERLAY)
                    .setLight(LightTexture.FULL_BRIGHT)
                    .setNormal(entry, mesh[i + 8], mesh[i + 9], mesh[i + 10]);
        }
    }
}
