package me.moltea.newhorizon.client;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.client.gui.ElectrodePressScreen;
import me.moltea.newhorizon.client.gui.EliteIceMelterScreen;
import me.moltea.newhorizon.client.gui.IceMelterScreen;
import me.moltea.newhorizon.registry.NHBlockEntities;
import me.moltea.newhorizon.client.fx.PlumeParticle;
import me.moltea.newhorizon.registry.NHEntities;
import me.moltea.newhorizon.registry.NHMenus;
import me.moltea.newhorizon.registry.NHParticles;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

/**
 * 客户端注册（只在物理客户端加载）。
 *
 * <p>本模组第一个客户端渲染入口：给 {@code csp_rotor} 的方块实体挂上 3D 转子渲染器。
 * 用 {@code value = Dist.CLIENT} 的 {@code @EventBusSubscriber} 即可，不需要单独的 client 主类。
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class NHClientEvents {

    private NHClientEvents() {
    }

    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(NHBlockEntities.ROTOR.get(), RotorRenderer::new);
        // 火箭组装车间：机械臂 / 传送带 / 焊枪 3D 模型 + 工作动画
        event.registerBlockEntityRenderer(NHBlockEntities.WORKSHOP_GEAR.get(), WorkshopGearRenderer::new);
        event.registerBlockEntityRenderer(NHBlockEntities.PROTON_PAD_ARM.get(), ProtonPadArmRenderer::new);
        event.registerBlockEntityRenderer(NHBlockEntities.PROTON_SUPPORT_TOWER.get(), ProtonSupportTowerRenderer::new);
        // 登月火箭实体：四段分级模型堆叠渲染（stage1/2/3/tower）
        event.registerEntityRenderer(NHEntities.LUNAR_ROCKET.get(), LunarRocketRenderer::new);
        // 火箭爆炸特效实体（像素风火球/浓烟/冲击波/碎片/火星）
        event.registerEntityRenderer(NHEntities.ROCKET_EXPLOSION.get(), RocketExplosionRenderer::new);
    }

    /**
     * 菜单 → 界面。
     *
     * <p>写 lambda 是因为 {@code MenuScreens.ScreenConstructor} 在补丁版客户端 jar 里
     * 已经是 {@code public}（build.py 把 patched jar 排在 classpath 最前），
     * 不需要像 unbound 的 {@code GtScreens} 那样用 {@code Proxy} 反射兜底。
     */
    @SubscribeEvent
    public static void onRegisterScreens(RegisterMenuScreensEvent event) {
        event.register(NHMenus.ELECTRODE_PRESS.get(), ElectrodePressScreen::new);
        event.register(NHMenus.ICE_MELTER.get(), IceMelterScreen::new);
        event.register(NHMenus.ELITE_ICE_MELTER.get(), EliteIceMelterScreen::new);
        // 固化机界面由 coremod 全量接管；UNBOUND 的 GtScreens.screens 已由 MIXIN 取消
        event.register(me.moltea.newhorizon.registry.NhFluidSolidifierRegistry.SOLIDIFIER_MENU.get(),
                me.moltea.newhorizon.client.gui.NhFluidSolidifierScreen::new);
    }

    /** 火箭尾焰粒子（贴图粒子：白热核心 / 火焰团 / 低空烟尘 / 火星）。 */
    @SubscribeEvent
    public static void onRegisterParticles(net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent event) {
        event.registerSpriteSet(NHParticles.PLUME_CORE.get(),
                sprites -> new PlumeParticle.Provider(sprites, PlumeParticle.Kind.CORE));
        event.registerSpriteSet(NHParticles.PLUME_FIRE.get(),
                sprites -> new PlumeParticle.Provider(sprites, PlumeParticle.Kind.FIRE));
        event.registerSpriteSet(NHParticles.PLUME_SMOKE.get(),
                sprites -> new PlumeParticle.Provider(sprites, PlumeParticle.Kind.SMOKE));
        event.registerSpriteSet(NHParticles.PLUME_EMBER.get(),
                sprites -> new PlumeParticle.Provider(sprites, PlumeParticle.Kind.EMBER));
        event.registerSpriteSet(NHParticles.LAUNCH_SMOKE_SMALL_WHITE.get(),
                sprites -> new PlumeParticle.Provider(sprites, PlumeParticle.Kind.LAUNCH_SMALL));
        event.registerSpriteSet(NHParticles.LAUNCH_SMOKE_SMALL_BLACK.get(),
                sprites -> new PlumeParticle.Provider(sprites, PlumeParticle.Kind.LAUNCH_SMALL));
        event.registerSpriteSet(NHParticles.LAUNCH_SMOKE_LARGE_WHITE.get(),
                sprites -> new PlumeParticle.Provider(sprites, PlumeParticle.Kind.LAUNCH_LARGE));
        event.registerSpriteSet(NHParticles.LAUNCH_SMOKE_LARGE_BLACK.get(),
                sprites -> new PlumeParticle.Provider(sprites, PlumeParticle.Kind.LAUNCH_LARGE));
        event.registerSpriteSet(NHParticles.IMPINGE_SMOKE_WHITE.get(),
                sprites -> new PlumeParticle.Provider(sprites, PlumeParticle.Kind.IMPINGE));
        event.registerSpriteSet(NHParticles.IMPINGE_SMOKE_BLACK.get(),
                sprites -> new PlumeParticle.Provider(sprites, PlumeParticle.Kind.IMPINGE));
        // 金星活火山：高空降落岩浆弹 / 下沉毒烟 / 喷口喷流
        event.registerSpriteSet(NHParticles.VENUS_LAVA_BOMB.get(),
                sprites -> new me.moltea.newhorizon.client.fx.VenusVolcanoParticle.Provider(
                        sprites, me.moltea.newhorizon.client.fx.VenusVolcanoParticle.Kind.LAVA));
        event.registerSpriteSet(NHParticles.VENUS_TOXIC_SMOKE.get(),
                sprites -> new me.moltea.newhorizon.client.fx.VenusVolcanoParticle.Provider(
                        sprites, me.moltea.newhorizon.client.fx.VenusVolcanoParticle.Kind.SMOKE));
        event.registerSpriteSet(NHParticles.VENUS_VENT_JET.get(),
                sprites -> new me.moltea.newhorizon.client.fx.VenusVolcanoParticle.Provider(
                        sprites, me.moltea.newhorizon.client.fx.VenusVolcanoParticle.Kind.JET));
    }

    /** 溶解过渡遮罩：挂在 GUI 层最顶层（航线 B 的维度切换遮罩）。 */
    @SubscribeEvent
    public static void onRegisterGuiLayers(net.neoforged.neoforge.client.event.RegisterGuiLayersEvent event) {
        event.registerAboveAll(
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "dissolve_overlay"),
                me.moltea.newhorizon.client.fx.DissolveOverlay::render);
        // 登月火箭实体乘坐提示（1 离开座位 / 2 节流阀与航线）
        event.registerAboveAll(
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "lunar_seat_hud"),
                LunarSeatClient::renderHud);
        // 火箭爆炸初爆白闪（叠在最顶层，不挡任何界面逻辑）
        event.registerAboveAll(
                net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "rocket_explosion_flash"),
                RocketExplosionClient::renderFlash);
    }
}
