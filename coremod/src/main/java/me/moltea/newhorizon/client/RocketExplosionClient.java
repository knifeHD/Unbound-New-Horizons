package me.moltea.newhorizon.client;

import java.util.ArrayList;
import java.util.List;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.rocket.RocketExplosionEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

/**
 * 爆炸的屏幕侧冲击：相机短促抖动（距离/规模/帧龄衰减）+ 初爆白闪全屏叠加。
 *
 * <p>无状态扫描：每 tick 收集客户端世界里的 {@link RocketExplosionEntity}，
 * 相机事件与 GUI 闪光层按帧龄实时计算，爆炸结束后自动停止。</p>
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, value = Dist.CLIENT)
public final class RocketExplosionClient {

    private RocketExplosionClient() {
    }

    private static final List<RocketExplosionEntity> ACTIVE = new ArrayList<>();

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        scan();
    }

    private static void scan() {
        Minecraft mc = Minecraft.getInstance();
        ACTIVE.clear();
        if (mc.level == null) {
            return;
        }
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof RocketExplosionEntity ex && !ex.isRemoved()) {
                ACTIVE.add(ex);
            }
        }
    }

    private static List<RocketExplosionEntity> active() {
        return ACTIVE;
    }

    /** 退出世界时清空，避免残留实体引用。 */
    @SubscribeEvent
    public static void onLogout(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
        ACTIVE.clear();
    }

    /** 相机冲击抖动：幅度按爆炸规模、距离平方反比与帧龄二次衰减；短促高频。 */
    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        List<RocketExplosionEntity> list = active();
        if (list.isEmpty()) {
            return;
        }
        Vec3 cam = event.getCamera().getPosition();
        float pt = (float) event.getPartialTick();
        float yawAdd = 0.0F;
        float pitchAdd = 0.0F;
        float rollAdd = 0.0F;
        for (RocketExplosionEntity ex : list) {
            int t = ex.ageTicks();
            float age = (t - 1) + pt - ex.delay();
            float size = ex.size();
            float shakeLife = 16.0F + size * 1.1F;
            if (age < 0.0F || age > shakeLife) {
                continue;
            }
            double d2 = ex.position().distanceToSqr(cam);
            float reach = size * size * 14.0F + 36.0F;
            float prox = (float) (1.0 / (1.0 + d2 / reach));
            float decay = 1.0F - age / shakeLife;
            decay *= decay;
            float amp = (0.55F + Math.min(3.0F, size * 0.24F)) * decay * prox * (ex.main() ? 1.0F : 0.72F);
            if (amp < 0.002F) {
                continue;
            }
            float ph = ex.seed() * 0.37F + ex.getId() * 1.13F;
            float a = age + ph;
            yawAdd += Mth.sin(a * 2.15F) * amp;
            pitchAdd += Mth.cos(a * 2.75F) * amp * 0.85F;
            rollAdd += Mth.sin(a * 1.65F + 1.3F) * amp * 0.55F;
        }
        if (yawAdd != 0.0F || pitchAdd != 0.0F || rollAdd != 0.0F) {
            event.setYaw(event.getYaw() + yawAdd);
            event.setPitch(Mth.clamp(event.getPitch() + pitchAdd, -90.0F, 90.0F));
            event.setRoll(Mth.clamp(event.getRoll() + rollAdd, -45.0F, 45.0F));
        }
    }

    /** 初爆白闪强度 0~0.72（前 8 tick 快速衰减，按距离衰减；离得越近越白）。 */
    public static float flashAlpha(float partialTick) {
        List<RocketExplosionEntity> list = active();
        if (list.isEmpty()) {
            return 0.0F;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.gameRenderer == null || mc.level == null) {
            return 0.0F;
        }
        Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
        float best = 0.0F;
        for (RocketExplosionEntity ex : list) {
            float age = ex.ageForRender(partialTick) - ex.delay();
            if (age < 0.0F || age > 9.0F) {
                continue;
            }
            float f = age / 9.0F;
            float base = (ex.main() ? 0.62F : 0.42F) * (1.0F - f) * (1.0F - f);
            double d2 = ex.position().distanceToSqr(cam);
            float size = ex.size();
            float prox = (float) (1.0 / (1.0 + d2 / (size * size * 20.0F + 36.0F)));
            float a = base * Mth.clamp(0.30F + prox * 1.35F, 0.0F, 1.0F);
            if (a > best) {
                best = a;
            }
        }
        return Mth.clamp(best, 0.0F, 0.72F);
    }

    /** GUI 最顶层白闪（RegisterGuiLayersEvent 注册）。 */
    public static void renderFlash(GuiGraphics graphics, net.minecraft.client.DeltaTracker delta) {
        float a = flashAlpha(delta.getGameTimeDeltaPartialTick(false));
        if (a <= 0.004F) {
            return;
        }
        int alpha = Mth.clamp((int) (a * 255.0F), 0, 255) << 24;
        graphics.fill(0, 0, graphics.guiWidth(), graphics.guiHeight(), alpha | 0xFFF3DD);
    }
}
