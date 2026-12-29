package me.moltea.newhorizon.registry;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.block.NhFluidSolidifierBlock;
import me.moltea.newhorizon.block.NhFluidSolidifierBlockEntity;
import me.moltea.newhorizon.menu.NhFluidSolidifierMenu;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 基础流体固化机注册（COREMOD 自包含，零 {@code me.moltea.unbound.*} 依赖）。
 *
 * <p><b>为什么用 {@code "unbound"} 命名空间</b>：老存档里已放置的方块 ID 是
 * {@code unbound:fluid_solidifier}，保留同一 ID 才能 100% 识别（含库存/流体/能量）；
 * 注册归属在 coremod，与 unbound jar 解耦。unbound 仍在时由
 * {@code UnboundFluidSolidifierSuppressMixin} 阻止其重复注册同一 ID。
 * 创造页追加到 {@code unbound:devices}（UNBOUND-新视野：设备）。
 */
public final class NhFluidSolidifierRegistry {

    /** 兼容老存档的原 ID。 */
    public static final String LEGACY_NS = "unbound";
    public static final String ID = "fluid_solidifier";
    public static final ResourceLocation DEVICES_TAB =
            ResourceLocation.fromNamespaceAndPath("unbound", "devices");

    public static final DeferredRegister.Blocks RAW_BLOCKS = DeferredRegister.createBlocks(LEGACY_NS);
    public static final DeferredRegister<BlockEntityType<?>> BE_TYPES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, LEGACY_NS);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(LEGACY_NS);
    public static final DeferredRegister<MenuType<?>> MENUS =
            DeferredRegister.create(Registries.MENU, LEGACY_NS);

    public static final net.neoforged.neoforge.registries.DeferredBlock<Block> SOLIDIFIER_BLOCK =
            RAW_BLOCKS.register(ID, () -> new NhFluidSolidifierBlock(BlockBehaviour.Properties.of()
                    .mapColor(MapColor.METAL)
                    .strength(3.5F, 8.0F)
                    .sound(SoundType.COPPER)
                    .requiresCorrectToolForDrops()
                    .noOcclusion()
                    .pushReaction(PushReaction.BLOCK)));

    public static final net.neoforged.neoforge.registries.DeferredItem<BlockItem> SOLIDIFIER_ITEM =
            ITEMS.register(ID, () -> new BlockItem(SOLIDIFIER_BLOCK.get(),
                    new Item.Properties()));

    public static final net.neoforged.neoforge.registries.DeferredHolder<BlockEntityType<?>, BlockEntityType<NhFluidSolidifierBlockEntity>> SOLIDIFIER_BE =
            BE_TYPES.register(ID, () -> BlockEntityType.Builder.of(NhFluidSolidifierBlockEntity::new,
                    SOLIDIFIER_BLOCK.get()).build(null));

    public static final net.neoforged.neoforge.registries.DeferredHolder<MenuType<?>, MenuType<NhFluidSolidifierMenu>> SOLIDIFIER_MENU =
            MENUS.register(ID, () -> IMenuTypeExtension.create(NhFluidSolidifierMenu::new));

    private NhFluidSolidifierRegistry() {
    }

    public static void register(IEventBus modBus) {
        RAW_BLOCKS.register(modBus);
        BE_TYPES.register(modBus);
        ITEMS.register(modBus);
        MENUS.register(modBus);
        // BuildCreativeModeTabContentsEvent 属于 IModBusEvent：必须挂在 mod 总线（挂在 common 总线会在构造期直接崩端）
        modBus.addListener(NhFluidSolidifierRegistry::onBuildTab);
    }

    /** 追加到 UNBOUND-新视野：设备页（即使原版未加载也保证可见）。 */
    public static void onBuildTab(BuildCreativeModeTabContentsEvent event) {
        if (!DEVICES_TAB.equals(event.getTabKey().location())) {
            return;
        }
        // unbound 存在时由 ModItems.registerMachine（已重定向到 coremod 物品）添加，避免重复占格；
        // unbound 不存在时由 coremod 自行保证设备页可见。
        if (!net.neoforged.fml.ModList.get().isLoaded("unbound")) {
            event.accept(SOLIDIFIER_ITEM.get());
        }
    }
}
