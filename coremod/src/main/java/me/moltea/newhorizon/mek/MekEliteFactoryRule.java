package me.moltea.newhorizon.mek;

import mekanism.common.content.blocktype.FactoryType;
import mekanism.common.tier.FactoryTier;
import mekanism.common.tile.factory.TileEntityFactory;

/**
 * MEK 精英工厂调整规则（2026-12-26 用户定稿）：只针对精英档的
 * 提纯 / 粉碎 / 富集 / 熔炼 / 灌注 五类工厂：
 * <ul>
 *   <li>加工时间 ×0.7（配方时间缩短 30%）；</li>
 *   <li>每 tick 功率 ×1.3（整体功率上调 30%）。</li>
 * </ul>
 *
 * <p><b>2026-12-26 紧急修复</b>：本类原先写在 {@code me.moltea.newhorizon.mixin} 包内
 * （与 {@code @Mixin} 类同文件）。Mixin 框架禁止任何非 mixin 类直接加载已声明 mixin 包
 * （{@code new_horizoncore.mixins.json} 的 {@code package}）里的类，否则抛
 * {@code IllegalClassLoadError: ... is in a defined mixin package ... and cannot be referenced directly}，
 * 导致精英工厂一运行就崩服。故把规则类移到普通包 {@code me.moltea.newhorizon.mek}，
 * mixin 类只引用这里；{@code mixin} 包内只保留真正的 mixin 类。</p>
 *
 * <p>不改 Mekanism 的 jar，全部走本 coremod 的 Mixin；其它档位、其它工厂（压缩/
 * 化学注射/锯木/组合等）完全不受影响。</p>
 */
public final class MekEliteFactoryRule {

    private MekEliteFactoryRule() {
    }

    public static final double TIME_MULTIPLIER = 0.7;
    public static final double ENERGY_MULTIPLIER = 1.3;

    /** 是否精英档的提纯/粉碎/富集/熔炼/灌注工厂。 */
    public static boolean isTarget(TileEntityFactory<?> factory) {
        if (factory == null || factory.tier != FactoryTier.ELITE) {
            return false;
        }
        FactoryType t = factory.getFactoryType();
        return t == FactoryType.PURIFYING || t == FactoryType.CRUSHING
                || t == FactoryType.ENRICHING || t == FactoryType.SMELTING
                || t == FactoryType.INFUSING;
    }
}
