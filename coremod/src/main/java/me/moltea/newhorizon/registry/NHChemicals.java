package me.moltea.newhorizon.registry;

import me.moltea.newhorizon.NewHorizonCore;
import mekanism.api.chemical.Chemical;
import mekanism.api.chemical.ChemicalBuilder;
import mekanism.common.registration.impl.ChemicalDeferredRegister;
import mekanism.common.registration.impl.DeferredChemical;
import net.neoforged.bus.api.IEventBus;

/**
 * 本模组自注册的 Mekanism 化学品（2026-12-28，地面大气冷凝器用）。
 *
 * <p>KubeJS 写不进 Mek 化学品注册表，必须在 Java 侧注册（参考 unbound 的 fluorine 做法）。
 * 3 种气体：二氧化碳 CO₂、氩气 Ar、一氧化碳 CO；均为气态、带染色。
 * 语言键：{@code chemical.new_horizoncore.<name>}。
 */
public final class NHChemicals {

    public static final ChemicalDeferredRegister CHEMICALS =
            new ChemicalDeferredRegister(NewHorizonCore.MODID);

    /** 二氧化碳 CO₂（地球 / 火星 / 金星 主成分之一）。 */
    public static final DeferredChemical<Chemical> CARBON_DIOXIDE = CHEMICALS.register("carbon_dioxide",
            () -> new Chemical(ChemicalBuilder.builder().gaseous().tint(0xB9C7D2)));
    /** 氩气 Ar（地球 / 火星 / 金星 惰性气体）。 */
    public static final DeferredChemical<Chemical> ARGON = CHEMICALS.register("argon",
            () -> new Chemical(ChemicalBuilder.builder().gaseous().tint(0x9C7CE0)));
    /** 一氧化碳 CO（火星 / 金星 痕量气体）。 */
    public static final DeferredChemical<Chemical> CARBON_MONOXIDE = CHEMICALS.register("carbon_monoxide",
            () -> new Chemical(ChemicalBuilder.builder().gaseous().tint(0x8C9AA8)));

    private NHChemicals() {
    }

    public static void register(IEventBus modBus) {
        CHEMICALS.register(modBus);
    }
}
