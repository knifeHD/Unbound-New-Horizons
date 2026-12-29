package me.moltea.newhorizon.registry;

import java.util.function.Supplier;

import me.moltea.newhorizon.NewHorizonCore;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.Registries;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 火箭尾焰粒子类型（2026-12-22：尾焰从模型骨骼改为贴图 + 粒子）。
 *
 * <ul>
 *   <li>{@code plume_core}：喷口白热核心（寿命短、尺寸小、近白色）；</li>
 *   <li>{@code plume_fire}：橙黄火焰团（向外扩张、渐暗）；</li>
 *   <li>{@code plume_smoke}：低空大气里的烟尘（暗灰褐、半透明、膨胀）；</li>
 *   <li>{@code plume_ember}：飘散火星（小亮点、快衰减）。</li>
 * </ul>
 */
public final class NHParticles {

    public static final DeferredRegister<ParticleType<?>> TYPES =
            DeferredRegister.create(Registries.PARTICLE_TYPE, NewHorizonCore.MODID);

    public static final Supplier<SimpleParticleType> PLUME_CORE =
            TYPES.register("plume_core", () -> new SimpleParticleType(false) {
            });
    public static final Supplier<SimpleParticleType> PLUME_FIRE =
            TYPES.register("plume_fire", () -> new SimpleParticleType(false) {
            });
    public static final Supplier<SimpleParticleType> PLUME_SMOKE =
            TYPES.register("plume_smoke", () -> new SimpleParticleType(false) {
            });
    public static final Supplier<SimpleParticleType> PLUME_EMBER =
            TYPES.register("plume_ember", () -> new SimpleParticleType(false) {
            });
    // ── 起飞/冲击烟雾（2026-12-24 定稿：云团贴图单独画；颜色只按燃料：氢氧=白烟、煤油=黑烟；
    //    尺寸与寿命按火箭大小：登月小且散得快、质子号大且散得慢）──
    /** 起飞烟雾·登月（小范围快散）·氢氧燃料白烟。 */
    public static final Supplier<SimpleParticleType> LAUNCH_SMOKE_SMALL_WHITE =
            TYPES.register("launch_smoke_small_white", () -> new SimpleParticleType(false) {
            });
    /** 起飞烟雾·登月（小范围快散）·煤油 RP-1 黑烟。 */
    public static final Supplier<SimpleParticleType> LAUNCH_SMOKE_SMALL_BLACK =
            TYPES.register("launch_smoke_small_black", () -> new SimpleParticleType(false) {
            });
    /** 起飞烟雾·质子号（大范围慢散）·氢氧燃料白烟。 */
    public static final Supplier<SimpleParticleType> LAUNCH_SMOKE_LARGE_WHITE =
            TYPES.register("launch_smoke_large_white", () -> new SimpleParticleType(false) {
            });
    /** 起飞烟雾·质子号（大范围慢散）·煤油 RP-1 黑烟。 */
    public static final Supplier<SimpleParticleType> LAUNCH_SMOKE_LARGE_BLACK =
            TYPES.register("launch_smoke_large_black", () -> new SimpleParticleType(false) {
            });
    /** 发动机火焰持续喷射地面扬起的冲击小烟雾（氢氧白烟；任何一级、熄火即自散）。 */
    public static final Supplier<SimpleParticleType> IMPINGE_SMOKE_WHITE =
            TYPES.register("impinge_smoke_white", () -> new SimpleParticleType(false) {
            });
    /** 发动机火焰持续喷射地面扬起的冲击小烟雾（煤油黑烟；任何一级、熄火即自散）。 */
    public static final Supplier<SimpleParticleType> IMPINGE_SMOKE_BLACK =
            TYPES.register("impinge_smoke_black", () -> new SimpleParticleType(false) {
            });

    // ── 金星活火山喷发粒子（高空降落岩浆弹 / 逐渐下沉的剧毒烟雾 / 喷口喷流）──
    public static final Supplier<SimpleParticleType> VENUS_LAVA_BOMB =
            TYPES.register("venus_lava_bomb", () -> new SimpleParticleType(false) {
            });
    public static final Supplier<SimpleParticleType> VENUS_TOXIC_SMOKE =
            TYPES.register("venus_toxic_smoke", () -> new SimpleParticleType(false) {
            });
    public static final Supplier<SimpleParticleType> VENUS_VENT_JET =
            TYPES.register("venus_vent_jet", () -> new SimpleParticleType(false) {
            });

    private NHParticles() {
    }

    public static void register(IEventBus modBus) {
        TYPES.register(modBus);
    }
}
