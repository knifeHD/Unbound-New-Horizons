package me.moltea.newhorizon.client;

import me.moltea.newhorizon.NewHorizonCore;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterDimensionSpecialEffectsEvent;

/**
 * 虚空维度（new_horizoncore:deep_void）的客户端维度特效：
 * <ul>
 *   <li>{@code SkyType.NONE}：关闭原版天空/日月星辰（改由 {@code VoidSceneRenderer} 的 nh_void_scene 全屏着色器接管）；</li>
 *   <li>{@code cloudLevel = NaN}：关闭原版云层（renderClouds 遇 NaN 直接返回）；</li>
 *   <li>无地面、恒定环境光、深空雾色（全屏场景不参与雾，但兜底防止清屏色发亮）。</li>
 * </ul>
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class VoidSpecialEffects extends DimensionSpecialEffects {

    private VoidSpecialEffects() {
        super(Float.NaN, false, SkyType.NONE, false, true);
    }

    @Override
    public Vec3 getBrightnessDependentFogColor(Vec3 fogColor, float brightness) {
        return new Vec3(0.008, 0.010, 0.026);
    }

    @Override
    public boolean isFoggyAt(int x, int z) {
        return false;
    }

    @SubscribeEvent
    public static void onRegister(RegisterDimensionSpecialEffectsEvent event) {
        event.register(ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "void"), new VoidSpecialEffects());
    }
}
