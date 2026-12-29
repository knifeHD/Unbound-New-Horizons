package me.moltea.newhorizon.client;

import java.io.IOException;

import me.moltea.newhorizon.NewHorizonCore;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;

/**
 * 高空大气/星球核心着色器：
 * <ul>
 *   <li>{@code nh_earth}：下方实时动态地球（全屏反投影射线-球相交，群系贴图 + 海面波光 + 动态云 + 昼夜/晨昏/夜灯/大气临边）；</li>
 *   <li>{@code nh_sky_glow}：高空太阳/月亮光晕与过渡大气辉光带（叠加混合）。</li>
 * </ul>
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class SkyShaders {

    private SkyShaders() {
    }

    private static ShaderInstance earth;
    private static ShaderInstance glow;
    private static ShaderInstance voidScene;
    private static ShaderInstance marsSky;

    public static ShaderInstance earth() {
        return earth;
    }

    public static ShaderInstance glow() {
        return glow;
    }

    /** 虚空维度三渲二太空场景（像素风全屏着色器）。 */
    public static ShaderInstance voidScene() {
        return voidScene;
    }

    /** 火星维度 3D 天空盒（奶油糖日空/蓝色日落/银河繁星/火卫一、二/遥远小地球）。 */
    public static ShaderInstance marsSky() {
        return marsSky;
    }

    @SubscribeEvent
    public static void onRegisterShaders(RegisterShadersEvent event) {
        try {
            event.registerShader(new ShaderInstance(
                            event.getResourceProvider(),
                            ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "nh_earth"),
                            com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION_TEX),
                    shader -> earth = shader);
            event.registerShader(new ShaderInstance(
                            event.getResourceProvider(),
                            ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "nh_sky_glow"),
                            com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION_TEX),
                    shader -> glow = shader);
            event.registerShader(new ShaderInstance(
                            event.getResourceProvider(),
                            ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "nh_void_scene"),
                            com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION_TEX),
                    shader -> voidScene = shader);
            event.registerShader(new ShaderInstance(
                            event.getResourceProvider(),
                            ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "nh_mars_sky"),
                            com.mojang.blaze3d.vertex.DefaultVertexFormat.POSITION_TEX),
                    shader -> marsSky = shader);
        } catch (IOException e) {
            NewHorizonCore.LOG.error("[NH-Flight] 高空天空/星球的着色器加载失败", e);
        }
    }
}
