package me.moltea.newhorizon.client.fx;

import me.moltea.newhorizon.NewHorizonCore;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;

import java.io.IOException;

/**
 * 溶解过渡的核心着色器（{@code new_horizoncore:nh_dissolve}）。
 * 资源：assets/new_horizoncore/shaders/core/nh_dissolve.{json,vsh,fsh}。
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class DissolveShaders {

    private DissolveShaders() {
    }

    private static ShaderInstance dissolve;

    public static ShaderInstance dissolve() {
        return dissolve;
    }

    @SubscribeEvent
    public static void onRegisterShaders(RegisterShadersEvent event) {
        try {
            event.registerShader(new ShaderInstance(
                            event.getResourceProvider(),
                            ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "nh_dissolve"),
                            com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION_TEX_COLOR),
                    shader -> dissolve = shader);
        } catch (IOException e) {
            NewHorizonCore.LOG.error("[NH-Flight] 溶解着色器加载失败（过渡将退化为瞬切）", e);
        }
    }
}
