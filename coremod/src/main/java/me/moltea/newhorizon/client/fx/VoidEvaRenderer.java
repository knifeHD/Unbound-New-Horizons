package me.moltea.newhorizon.client.fx;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.client.VoidClient;
import me.moltea.newhorizon.client.VoidEvaClient;
import me.moltea.newhorizon.registry.NHEntities;
import me.moltea.newhorizon.rocket.LunarFlight;
import me.moltea.newhorizon.rocket.LunarRocketEntity;
import me.moltea.newhorizon.rocket.RocketKind;
import me.moltea.newhorizon.rocket.VoidDimension;
import me.moltea.newhorizon.rocket.VoidEvaGeometry;
import me.moltea.newhorizon.rocket.VoidFlightFrame;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * 虚空 EVA 太空行走渲染（AFTER_ENTITIES，EVA 模式专用）：
 * <ul>
 *   <li>火箭：客户端假实体经 {@code LunarRocketRenderer} 按真实姿态四元数绘制（真实 3D 模型、不是贴图）；</li>
 *   <li>玩家：不再自绘宇航员/替换皮肤 —— 直接按玩家本来的样子（原版皮肤或玩家自己的 YSM 模型）正常渲染；</li>
 *   <li>背景太空场景由 {@code VoidSceneRenderer} 在 AFTER_SKY 用真实玩家相机绘制。</li>
 * </ul>
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, value = Dist.CLIENT)
public final class VoidEvaRenderer {

    private static LunarRocketEntity dummy;

    private VoidEvaRenderer() {
    }

    private static LunarRocketEntity ensureDummy(Minecraft mc) {
        if (dummy == null || dummy.level() != mc.level) {
            dummy = new LunarRocketEntity(NHEntities.LUNAR_ROCKET.get(), mc.level);
            dummy.setNoGravity(true);
            dummy.noPhysics = true;
        }
        return dummy;
    }

    @SubscribeEvent
    public static void onStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || !VoidEvaClient.isEva()
                || !VoidDimension.isVoid(mc.level)) {
            return;
        }
        LunarFlight.State st = VoidClient.state();
        if (st == null) {
            return;
        }
        Camera cam = event.getCamera();
        if (cam == null || cam.getPosition() == null) {
            return;
        }
        Vec3 camPos = cam.getPosition();
        MultiBufferSource.BufferSource buffer = mc.renderBuffers().bufferSource();
        float pt = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        int light = LightTexture.FULL_BRIGHT;

        // 真 3D 火箭模型（按真实飞行姿态四元数，火箭不只是一张贴图）
        try {
            LunarRocketEntity dr = ensureDummy(mc);
            boolean proton = "proton".equalsIgnoreCase(VoidClient.kind());
            dr.setKind(proton ? RocketKind.PROTON.id : RocketKind.LUNAR.id);
            dr.setVariant(VoidClient.variant());
            dr.setOutfitCode(VoidClient.outfitCode());
            dr.setStageMask(VoidClient.stageMask());
            // 2026-12-27：EVA 假实体必须带上与真实飞行一致的荷载/返回舱标志（否则回落为整段三级模型）
            dr.setCapsuleOnly(VoidClient.capsuleOnly());
            dr.setPayloadOnly(VoidClient.payloadOnly() && !VoidClient.capsuleOnly());
            double[] m = VoidFlightFrame.modelToWorld(st);
            double[] q = VoidFlightFrame.quatFromRowMajor(m);
            dr.clientVoidQuat = new org.joml.Quaternionf((float) q[1], (float) q[2], (float) q[3], (float) q[0]);
            mc.getEntityRenderDispatcher().render(dr,
                    VoidEvaGeometry.CENTER_X - camPos.x,
                    VoidEvaGeometry.CENTER_Y - camPos.y,
                    VoidEvaGeometry.CENTER_Z - camPos.z,
                    0.0F, pt, event.getPoseStack(), buffer, light);
        } catch (Throwable t) {
            NewHorizonCore.LOG.error("[VoidEva] 渲染火箭假实体失败", t);
        }
        buffer.endBatch();
    }
}
