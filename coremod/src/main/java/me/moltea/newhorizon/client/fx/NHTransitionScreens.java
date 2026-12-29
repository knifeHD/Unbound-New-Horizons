package me.moltea.newhorizon.client.fx;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.rocket.PlanetDefs;
import me.moltea.newhorizon.rocket.VoidDimension;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.DimensionTransitionScreenManager.ReceivingLevelScreenFactory;
import net.neoforged.neoforge.client.event.RegisterDimensionTransitionScreenEvent;

/**
 * 注册太空飞行维度切换屏：把原版 {@code ReceivingLevelScreen}（「正在加载地形」泥土屏）替换为
 * 无黑屏的冻帧/透明屏 {@link NHDimensionTransitionScreen}。
 * <p>只针对本模组的航天维度集合 {虚空, 主世界, 全部星球维度} 之间的有向切换成对注册
 * （条件屏：key = (目标维度, 来源维度)），不影响下界/末地传送门或登录用的原版界面：</p>
 * <ul>
 *   <li><b>进入虚空</b>：任意维度 → 虚空（主世界高空入轨后自动进入）；</li>
 *   <li><b>退出虚空</b>：虚空 → 主世界 / 任意星球（含一次着陆里 虚空→主世界→目标星球 连续两次切换）；</li>
 *   <li><b>星球航线</b>（FlightDirector）：主世界 ↔ 星球 / 星球之间。</li>
 * </ul>
 * 走 {@code DissolvePayload} 的切换会先抓冻结帧铺在屏上（无黑屏）；没有抓帧的切换屏保持透明。
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class NHTransitionScreens {

    private NHTransitionScreens() {
    }

    @SubscribeEvent
    public static void onRegister(RegisterDimensionTransitionScreenEvent event) {
        ReceivingLevelScreenFactory factory = NHDimensionTransitionScreen::new;
        Set<ResourceKey<Level>> dims = new LinkedHashSet<>();
        dims.add(Level.OVERWORLD);
        dims.add(VoidDimension.KEY);
        for (String id : PlanetDefs.ids()) {
            PlanetDefs.Planet planet = PlanetDefs.get(id);
            if (planet != null) {
                dims.add(planet.dim());
            }
        }
        List<ResourceKey<Level>> list = new ArrayList<>(dims);
        int count = 0;
        for (ResourceKey<Level> from : list) {
            for (ResourceKey<Level> to : list) {
                if (from.equals(to)) {
                    continue;
                }
                // NeoForge 条件屏 map 键 = Pair.of(目标维度, 来源维度)
                if (event.registerConditionalEffect(to, from, factory)) {
                    count++;
                }
            }
        }
        NewHorizonCore.LOG.info("[SpaceFade] 已注册无缝维度切换屏（冻帧/透明）：{} 个航天维度、{} 组有向切换（进入/退出虚空 + 主世界/星球航线）",
                list.size(), count);
    }
}
