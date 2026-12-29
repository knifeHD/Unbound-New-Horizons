package me.moltea.newhorizon.client;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.network.VenusQuakePayload;
import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

/**
 * 金星活火山喷发时的剧烈震动：相机高频抖动 + 低频轰鸣。
 *
 * <p>由服务端 {@code VenusVolcanoService} 按喷发窗口与玩家距离推送
 * {@link VenusQuakePayload}；客户端按剩余时间平方衰减，结束后自动停止。</p>
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, value = Dist.CLIENT)
public final class VenusQuakeClient {

    private VenusQuakeClient() {
    }

    private record Quake(float intensity, long startTick, long endTick, long seed) {
    }

    private static final List<Quake> ACTIVE = new ArrayList<>();

    public static void onQuake(VenusQuakePayload p) {
        Minecraft mc = Minecraft.getInstance();
        long now = mc.level == null ? 0L : mc.level.getGameTime();
        long end = now + Math.max(20, p.durationTicks());
        ACTIVE.add(new Quake(Mth.clamp(p.intensity(), 0.0F, 1.0F), now, end, p.seed()));
        if (ACTIVE.size() > 8) {
            ACTIVE.remove(0);
        }
        // 轰鸣：距离越近越响，喷发时每 1 秒推一次，不叠加到爆音
        if (mc.player != null && mc.level != null) {
            float vol = Mth.clamp(p.intensity() * 0.55F, 0.05F, 0.55F);
            mc.level.playLocalSound(mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                    SoundEvents.GENERIC_EXPLODE.value(), SoundSource.AMBIENT, vol, 0.55F, false);
        }
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        long now = mc.level == null ? 0L : mc.level.getGameTime();
        Iterator<Quake> it = ACTIVE.iterator();
        while (it.hasNext()) {
            if (it.next().endTick() <= now) {
                it.remove();
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent.LoggingOut event) {
        ACTIVE.clear();
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (ACTIVE.isEmpty()) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        long now = mc.level == null ? 0L : mc.level.getGameTime();
        float pt = (float) event.getPartialTick();
        float yaw = 0.0F, pitch = 0.0F, roll = 0.0F;
        for (Quake q : ACTIVE) {
            float remain = (q.endTick() - now) - pt;
            if (remain <= 0.0F) {
                continue;
            }
            float life = Math.max(20.0F, q.endTick() - q.startTick());
            float f = Mth.clamp(remain / life, 0.0F, 1.0F);
            float amp = 1.85F * q.intensity() * f * f;
            if (amp < 0.002F) {
                continue;
            }
            float t = (float) now + pt + (q.seed() & 0xFF) * 0.13F;
            yaw += Mth.sin(t * 2.7F) * amp + Mth.sin(t * 6.1F) * amp * 0.35F;
            pitch += Mth.cos(t * 3.3F) * amp * 0.85F + Mth.cos(t * 7.3F) * amp * 0.28F;
            roll += Mth.sin(t * 2.1F + 1.1F) * amp * 0.55F;
        }
        if (yaw != 0.0F || pitch != 0.0F || roll != 0.0F) {
            event.setYaw(event.getYaw() + yaw);
            event.setPitch(Mth.clamp(event.getPitch() + pitch, -90.0F, 90.0F));
            event.setRoll(Mth.clamp(event.getRoll() + roll, -45.0F, 45.0F));
        }
    }
}
