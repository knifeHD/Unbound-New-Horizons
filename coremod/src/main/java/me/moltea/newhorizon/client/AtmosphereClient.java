package me.moltea.newhorizon.client;

import me.moltea.newhorizon.NewHorizonCore;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.level.material.FogType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

/**
 * 高空大气客户端驱动：
 * <ul>
 *   <li>每 tick 采样玩家视觉高度（{@link AtmosphereState}）并驱动地球贴图请求（{@link EarthClient}）；</li>
 *   <li>雾颜色/雾距离随高度变化：15 km 以上雾色渐变为深空色、雾距拉远，接近 100 km 完全取消地形雾，
 *       大气对远处的遮蔽逐渐消失。</li>
 * </ul>
 * 天穹颜色、星光、云色、日出霞光由 {@code ClientLevelSkyMixin} / {@code DimensionSpecialEffectsSunriseMixin} 处理；
 * 云/雨在高空由 {@code LevelRendererSkyMixin} 关闭。
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, value = Dist.CLIENT)
public final class AtmosphereClient {

    private AtmosphereClient() {
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        AtmosphereState.tick(mc);
        // 主世界天空被 Unbound 的 OverworldSkybox 着色器接管 → 把稀薄度推给它的 NhSpace uniform
        UnboundSkyPush.push(AtmosphereState.spaceFactor());
        EarthClient.tick(mc);
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        AtmosphereState.reset();
    }

    /** 雾色：随高度渐变为深空暗蓝（大气散射减弱，远处不再泛白/泛蓝）。 */
    @SubscribeEvent
    public static void onFogColor(ViewportEvent.ComputeFogColor event) {
        float f = AtmosphereState.spaceFactor();
        if (f > 0.0F) {
            float k = f * 0.96F;
            event.setRed(Mth.lerp(k, event.getRed(), 0.012F));
            event.setGreen(Mth.lerp(k, event.getGreen(), 0.016F));
            event.setBlue(Mth.lerp(k, event.getBlue(), 0.030F));
        }
    }

    /** 地形雾：越往上越稀薄；接近 100 km 完全取消地形雾。 */
    @SubscribeEvent
    public static void onRenderFog(ViewportEvent.RenderFog event) {
        if (event.getType() != FogType.NONE) {
            return;
        }
        if (event.getMode() != net.minecraft.client.renderer.FogRenderer.FogMode.FOG_TERRAIN) {
            return;
        }
        float f = AtmosphereState.spaceFactor();
        if (f <= 0.0F) {
            return;
        }
        if (f > 0.86F) {
            event.setCanceled(true);
            return;
        }
        event.scaleFarPlaneDistance(1.0F + f * 10.0F);
        event.scaleNearPlaneDistance(1.0F + f * 4.0F);
    }
}
