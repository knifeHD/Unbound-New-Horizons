package me.moltea.newhorizon.client;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.rocket.LunarRocketEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderPlayerEvent;

/**
 * 骑乘火箭时隐藏玩家自身模型。
 *
 * <p>座位把乘客实体放在舱内眼位（{@code positionRider}）；第一人称本来就不画自己，但切到
 * 第三人称舱外环绕后，原版会把这个站在舱里的玩家模型画出来。这里在骑乘期间取消其渲染
 * （玩家隐身仍用于让外人看不见舱内乘员）。</p>
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, value = Dist.CLIENT)
public final class RocketRiderRenderEvents {

    private RocketRiderRenderEvents() {
    }

    @SubscribeEvent
    public static void onRenderPlayer(RenderPlayerEvent.Pre event) {
        if (event.getEntity().getVehicle() instanceof LunarRocketEntity rocket && !rocket.isDebris()) {
            event.setCanceled(true);
        }
    }
}
