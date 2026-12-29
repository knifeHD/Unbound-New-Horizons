package me.moltea.newhorizon.client;

import com.lowdragmc.mbd2.api.registry.MBDRegistries;
import com.lowdragmc.mbd2.common.machine.definition.MBDMachineDefinition;
import com.lowdragmc.mbd2.common.trait.TraitDefinition;
import com.lowdragmc.mbd2.common.trait.fluid.FluidTankCapabilityTraitDefinition;
import com.lowdragmc.mbd2.common.trait.forgeenergy.ForgeEnergyCapabilityTraitDefinition;
import com.lowdragmc.mbd2.common.trait.item.ItemSlotCapabilityTraitDefinition;
import com.lowdragmc.mbd2.integration.mekanism.trait.chemical.ChemicalTankCapabilityTraitDefinition;
import java.util.List;
import me.moltea.newhorizon.NewHorizonCore;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;

/**
 * 机器 / 接口的 IO 朝向提示（2026-12-21 用户定稿）。
 *
 * <p>玩家反馈「机器和所有接口都没有一个固定的自动弹出朝向，会很麻烦」。
 * 定稿：机器自动弹出固定走<b>背面</b>；接口对外输入/输出只走<b>正面</b>（图案面）。
 * 这里把两条规则写进对应物品的 tips——比逐个注册文件加 tooltip 干净：
 * 按物品 id 反查 MBD2 机器定义，接口（可插结构的 part 且带能力 trait）显示
 * 「正面输入/输出」，带自动弹出的机器显示「背面弹出」。
 *
 * <p>lang 键：{@code tooltip.new_horizoncore.io_front} / {@code io_auto_back}。
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, bus = EventBusSubscriber.Bus.GAME, value = Dist.CLIENT)
public final class NHMachineIOTips {

    /** 接口提示 lang 键：正面输入/输出。 */
    public static final String KEY_PORT_FRONT = "tooltip.new_horizoncore.io_front";
    /** 机器提示 lang 键：自动输出走背面。 */
    public static final String KEY_AUTO_BACK = "tooltip.new_horizoncore.io_auto_back";

    private NHMachineIOTips() {
    }

    @SubscribeEvent
    public static void onItemTooltip(ItemTooltipEvent event) {
        final ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(event.getItemStack().getItem());
        final MBDMachineDefinition def = MBDRegistries.MACHINE_DEFINITIONS.get(itemId);
        if (def == null || def.machineSettings() == null) {
            return;
        }
        final List<TraitDefinition> traits = def.machineSettings().traitDefinitions();
        // 接口：可插结构（partSettings.enable）且带能力 trait 的方块。
        final boolean isPort = def.partSettings() != null && def.partSettings().isEnable() && hasCapabilityTrait(traits);
        // 机器：任一能力 trait 开了自动推送 → 会自动弹出。
        final boolean autoOut = hasAutoOutput(traits);
        if (isPort) {
            event.getToolTip().add(Component.translatable(KEY_PORT_FRONT).withStyle(ChatFormatting.GRAY));
        } else if (autoOut) {
            event.getToolTip().add(Component.translatable(KEY_AUTO_BACK).withStyle(ChatFormatting.GRAY));
        }
    }

    private static boolean hasCapabilityTrait(List<TraitDefinition> traits) {
        for (TraitDefinition t : traits) {
            if (t instanceof ItemSlotCapabilityTraitDefinition
                    || t instanceof FluidTankCapabilityTraitDefinition
                    || t instanceof ForgeEnergyCapabilityTraitDefinition
                    || t instanceof ChemicalTankCapabilityTraitDefinition) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasAutoOutput(List<TraitDefinition> traits) {
        for (TraitDefinition t : traits) {
            if (t instanceof ItemSlotCapabilityTraitDefinition d && d.getAutoIO().isEnable()) {
                return true;
            }
            if (t instanceof FluidTankCapabilityTraitDefinition d && d.getAutoIO().isEnable()) {
                return true;
            }
            if (t instanceof ForgeEnergyCapabilityTraitDefinition d && d.getAutoIO().isEnable()) {
                return true;
            }
            if (t instanceof ChemicalTankCapabilityTraitDefinition d && d.getAutoIO().isEnable()) {
                return true;
            }
        }
        return false;
    }
}
