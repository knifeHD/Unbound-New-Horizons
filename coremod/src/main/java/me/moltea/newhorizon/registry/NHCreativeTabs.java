package me.moltea.newhorizon.registry;

import java.util.List;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.item.ElectricDrillItem;
import me.moltea.newhorizon.item.ElectricChainsawItem;
import me.moltea.newhorizon.item.ElectricWrenchItem;
import me.moltea.newhorizon.item.MobileBatteryItem;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 创造模式页「UNBOUND-新视野：世界」。
 *
 * <p><b>为什么由本模组注册而不是 KubeJS</b>：本包使用的 KubeJS（2101.7.x）只提供
 * {@code StartupEvents.modifyCreativeTab} 修改<b>已有</b>页，没有新建页的注册类型
 * （{@code ItemBuilder} 里的报错文案即「use StartupEvents.modifyCreativeTab!」）。
 * 新建页只能走 Java 的 {@link Registries#CREATIVE_MODE_TAB}。
 *
 * <p><b>为什么不叫 unbound:world</b>：unbound 自己已有一个 {@code unbound:worlds} 页
 * （{@code ModTab.WORLDS}，ModBlocks / ModOres / ModFlora 等都在往里加东西），
 * 只是缺 {@code itemGroup.unbound.worlds} 的翻译，游戏里显示成原始键名。
 * 为避免同一语义出现两个页，本页独立放在 {@code new_horizoncore:worlds}。
 *
 * <p><b>内容</b>：冷阱世界要素 —— 三层水冰 + 冰霜风化层 + 四株植被 + 巨坑带四种方块。
 * 物品本体由 KubeJS 注册（{@code kubejs:*}），这里在 displayItems 生成时按 id 从
 * {@link BuiltInRegistries#ITEM} 现取，因此不持有 Item 引用、不受注册顺序影响；
 * 若某个 id 不存在只是跳过，不会崩。
 */
public final class NHCreativeTabs {

    /**
     * 结构构建器挂到 UNBOUND「设备」页（2026-12-10）。
     *
     * <p>为什么不能用 KubeJS 的 {@code StartupEvents.modifyCreativeTab}：
     * KubeJS startup 阶段早于 Java 物品注册，拿 new_horizoncore 的物品会报
     * "Item with ID ... does not exist"。这里用 NeoForge 的创造页事件，时机正确。
     */
    @net.neoforged.bus.api.SubscribeEvent
    public static void onBuildTab(net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent event) {
        net.minecraft.resources.ResourceLocation tabKey = event.getTabKey().location();
        // 2026-12-25 用户要求：自动驾驶火箭电脑 LV/HV 从 Unbound「飞行」页（unbound:flight）
        // 移植到本模组工具页，原页移除这两件（避免两处重复出现）。
        if (tabKey.equals(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("unbound", "flight"))) {
            removeFromTab(event, "unbound:module_autopilot_computer", "unbound:module_autopilot_computer_hv");
            return;
        }
        if (!tabKey.equals(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("unbound", "devices"))) {
            return;
        }
        event.accept(NHItems.STRUCTURE_BUILDER.get());
        // 火箭燃料加注器（空/满煤油/满氢氧燃料三版）已于 2026-12-25 移植到本模组工具页，此处不再加入设备页。
        // 精英芯片处理核心（2026-12-11）：GT 电路贴图改色相的 JAR 注册物品
        event.accept(NHItems.ELITE_CHIP_CORE.get());
        // 微型精英集成电路（2026-12-12）：GT nano_processor 改色，与电路芯片共用专用标签
        event.accept(NHItems.MICRO_ELITE_CIRCUIT.get());
        // 精英集成电路（2026-12-12）：GT nano_processor_assembly 原样贴图，与高级电路芯片共用专用标签
        event.accept(NHItems.ELITE_INTEGRATED_CIRCUIT.get());
        // 离子推进器（2026-12-13）：栅格式静电离子推力器，COREMOD 注册
        event.accept(NHItems.ION_THRUSTER.get());
        // 高级航天电脑 6 件（2026-12-27）：精英深蓝配色；前 5 件对应旧航天电脑 5 件的高级版，
        // 第 6 件为科研双屏控制台
        event.accept(NHItems.ADVANCED_COMPUTER_CPU.get());
        event.accept(NHItems.ADVANCED_COMPUTER_MOTHERBOARD.get());
        event.accept(NHItems.ADVANCED_COMPUTER_GPU.get());
        event.accept(NHItems.ADVANCED_COMPUTER_CHASSIS.get());
        event.accept(NHItems.ADVANCED_SPACE_INTEGRATED_COMPUTER.get());
        event.accept(NHItems.SPACE_RESEARCH_COMPUTER.get());
        // HV 精英高端部件 ×8（2026-12-14）：GT 原素材改色为外壳深蓝配色，COREMOD 注册
        event.accept(NHItems.ELITE_CONVEYOR.get());
        event.accept(NHItems.ELITE_PUMP.get());
        event.accept(NHItems.ELITE_MOTOR.get());
        event.accept(NHItems.ELITE_PISTON.get());
        event.accept(NHItems.ELITE_EMITTER.get());
        event.accept(NHItems.ELITE_SENSOR.get());
        event.accept(NHItems.ELITE_ROBOT_ARM.get());
        event.accept(NHItems.ELITE_FIELD_GENERATOR.get());
        // 移动电池 ×3（2026-12-13 定稿，2026-12-18 新增大型）：设备页每款放空/满两版
        for (var battery : java.util.List.of(
                NHItems.SMALL_MOBILE_BATTERY.get(), NHItems.MEDIUM_MOBILE_BATTERY.get(),
                NHItems.LARGE_MOBILE_BATTERY.get(), NHItems.ENERGY_ORB.get())) {
            ItemStack empty = new ItemStack(battery);
            MobileBatteryItem.setEnergy(empty, 0);
            event.accept(empty);
            ItemStack full = new ItemStack(battery);
            MobileBatteryItem.setEnergy(full, battery.capacity());
            event.accept(full);
        }
    }

    /** 从当前创造页集合移除指定物品（按集合内实际元素引用移除，父页与搜索页都清）。 */
    private static void removeFromTab(net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent event,
                                      String... ids) {
        for (String id : ids) {
            Item item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
            if (item == null || item == Items.AIR) {
                continue;
            }
            for (ItemStack stack : List.copyOf(event.getParentEntries())) {
                if (stack.getItem() == item) {
                    event.remove(stack, CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
                }
            }
            for (ItemStack stack : List.copyOf(event.getSearchEntries())) {
                if (stack.getItem() == item) {
                    event.remove(stack, CreativeModeTab.TabVisibility.SEARCH_TAB_ONLY);
                }
            }
        }
    }

    public static final DeferredRegister<CreativeModeTab> TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, NewHorizonCore.MODID);

    /** 展示顺序：三层冰 → 风化层 → 四株植被（苔 / 棘草 / 瓮草两段 / 月露果四段）→ 月露果种子。 */
    private static final List<String> WORLD_ITEMS = List.of(
            // 2026-12-10：结构构建器（MBD 多方块一键成型），先挂在自己的页保证能找到
            "new_horizoncore:structure_builder",
            "kubejs:water_ice",
            "kubejs:mid_water_ice",
            "kubejs:deep_water_ice",
            "kubejs:frost_regolith",
            "kubejs:frost_moss",
            "kubejs:rime_thistle",
            "kubejs:frost_pitcher_bottom",
            "kubejs:frost_pitcher_top",
            "kubejs:moondew_seg0",
            "kubejs:moondew_seg1",
            "kubejs:moondew_seg2",
            "kubejs:moondew_seg3",
            "kubejs:moondew_seed",
            // 巨坑带（2026-12-08）：撞击层 / 沉淀层 / 赛特斯石英矿 / 福鲁克伊斯矿
            "new_horizoncore:impact_rock",
            "new_horizoncore:sediment_rock",
            "new_horizoncore:certus_ore",
            "new_horizoncore:fluix_ore",
            // 铂族矿物（2026-12-24）：砷铂矿 PtAs2 + 锇铱矿 Os-Ir，材质按重画方块同款风格
            "kubejs:sperrylite_ore",
            "unbound:osmiridium_ore",
            // 格雷式地表矿脉指示碎石全 30 种（2026-12-24 统一收入本页）
            "kubejs:rubble_coal",
            "kubejs:rubble_iron",
            "kubejs:rubble_copper",
            "kubejs:rubble_gold",
            "kubejs:rubble_redstone",
            "kubejs:rubble_lapis",
            "kubejs:rubble_diamond",
            "kubejs:rubble_tin",
            "kubejs:rubble_natron",
            "kubejs:rubble_aluminum",
            "kubejs:rubble_lead",
            "kubejs:rubble_silver",
            "kubejs:rubble_nickel",
            "kubejs:rubble_uranium",
            "kubejs:rubble_cobalt",
            "kubejs:rubble_vanadium",
            "kubejs:rubble_tellurium",
            "kubejs:rubble_sulfur",
            "kubejs:rubble_tungsten",
            "kubejs:rubble_manganese",
            "kubejs:rubble_niobium",
            "kubejs:rubble_ilmenite",
            "kubejs:rubble_selenite",
            "kubejs:rubble_perchlorate",
            "kubejs:rubble_olivine",
            "kubejs:rubble_galena",
            "kubejs:rubble_bismuth",
            "kubejs:rubble_brimstone",
            "kubejs:rubble_sperrylite",
            "kubejs:rubble_osmiridium",
            // 火星南北极冠 6 种专属群系方块（2026-12-24）
            "kubejs:mars_polar_snow",
            "kubejs:mars_glacier_ice",
            "kubejs:mars_glacier_ice_deep",
            "kubejs:mars_polar_strata",
            "kubejs:mars_polar_strata_dark",
            "kubejs:mars_permafrost",
            // 冻土冰川组合小矿团：冰封远古生物结块 / 疑生物结块
            "kubejs:ancient_frozen_creature",
            "kubejs:ancient_frozen_pseudo_creature",
            // 火星真实地貌 12 种专属方块（2026-12-25）
            "kubejs:mars_sandstone",
            "kubejs:mars_sandstone_red",
            "kubejs:mars_sediment",
            "kubejs:mars_mudstone",
            "kubejs:mars_salt_crust",
            "kubejs:mars_basalt_flow",
            "kubejs:mars_basalt_crust",
            "kubejs:mars_impact_breccia",
            "kubejs:mars_ejecta",
            "kubejs:mars_gravel",
            "kubejs:mars_chaos_block",
            "kubejs:mars_scree",
            "kubejs:mars_olympus_basalt",
            "kubejs:mars_olympus_ash",
            "kubejs:venus_tessera_fold",
            "kubejs:venus_corona_ring",
            "kubejs:venus_lava_ropy",
            "kubejs:venus_sulfur_plate",
            "kubejs:venus_shield_basalt",
            "kubejs:venus_chasma_scarp",
            "kubejs:venus_pancake_dome",
            "kubejs:venus_crater_breccia",
            "kubejs:venus_canali_bank",
            "kubejs:venus_highland_rock",
            "kubejs:venus_arachnoid_vein",
            "kubejs:venus_ash_plain"
    );

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> WORLDS =
            TABS.register("worlds", () -> CreativeModeTab.builder(CreativeModeTab.Row.TOP, 0)
                    .title(Component.translatable("itemGroup.new_horizoncore.worlds"))
                    .icon(NHCreativeTabs::tabIcon)
                    .displayItems((params, output) -> {
                        for (String id : WORLD_ITEMS) {
                            ItemStack stack = stackOf(id);
                            if (!stack.isEmpty()) {
                                output.accept(stack);
                            }
                        }
                    })
                    .build());

    /**
     * 「UNBOUND-新视野：材料」—— 自研合金材料独立成页（2026-12-10 用户要求）。
     *
     * <p>此前自研合金（高强度吸热合金 / 高强度导热合金）没有归属页，只能在搜索里翻。
     * 现在单独开页：吸热合金（银基，吸热面）+ 面板，导热合金（铜基，导走热 / 加热体外壳）。
     */
    private static final List<String> MATERIAL_ITEMS = List.of(
            "kubejs:hs_heat_alloy_ingot",
            "kubejs:hs_heat_alloy_panel",
            "kubejs:hs_thermal_alloy_ingot",
            // 极高压线圈（2026-12-14）：石墨烯材质，COREMOD 注册
            "new_horizoncore:extreme_hv_coil",
            // 铂族矿链两条（2026-12-27）：砷铂矿 / 锇铱矿（粗矿→碎块→污浊粉→干净粉）
            "new_horizoncore:raw_sperrylite",
            "new_horizoncore:clump_sperrylite",
            "new_horizoncore:dirty_dust_sperrylite",
            "new_horizoncore:dust_sperrylite",
            "new_horizoncore:raw_osmiridium",
            "new_horizoncore:clump_osmiridium",
            "new_horizoncore:dirty_dust_osmiridium",
            "new_horizoncore:dust_osmiridium",
            // 2026-12-28 三线新物品：铂精炼 A 线 18 件
            "new_horizoncore:calcine_platinum",
            "new_horizoncore:arsenic_trioxide",
            "new_horizoncore:leach_residue",
            "new_horizoncore:bismuth_slag",
            "new_horizoncore:ammonium_hexachloroplatinate",
            "new_horizoncore:hot_sponge_platinum",
            "new_horizoncore:sponge_platinum",
            "new_horizoncore:platinum_powder",
            "new_horizoncore:hot_platinum_ingot",
            "new_horizoncore:platinum_ingot",
            "new_horizoncore:hot_platinum_ingot_5n",
            "new_horizoncore:platinum_ingot_5n",
            "new_horizoncore:5n_composite_alloy",
            // 2026-12-29 5N 复合合金四件套（板/环/滚珠/杆，COREMOD 注册）
            "new_horizoncore:5n_composite_alloy_plate",
            "new_horizoncore:5n_composite_alloy_ring",
            "new_horizoncore:5n_composite_alloy_ball",
            "new_horizoncore:5n_composite_alloy_rod",
            "new_horizoncore:hot_platinum_powder_5n",
            "new_horizoncore:platinum_powder_5n",
            "new_horizoncore:platinum_granule",
            "new_horizoncore:platinum_wire_5n",
            "new_horizoncore:platinum_sheet",
            "new_horizoncore:platinum_catalyst_net",
            "new_horizoncore:ir_concentrate",
            "new_horizoncore:loaded_soot",
            // 锇铱精炼 B 线 15 件
            "new_horizoncore:iridium_residue",
            "new_horizoncore:hot_sponge_iridium",
            "new_horizoncore:sponge_iridium",
            "new_horizoncore:hot_osmiridium_master_ingot",
            "new_horizoncore:osmiridium_master_ingot",
            "new_horizoncore:hot_iridium_tantalum_target",
            "new_horizoncore:iridium_tantalum_target",
            "new_horizoncore:iridium_tantalum_target_b",
            "new_horizoncore:iridium_ingot_5n",
            "new_horizoncore:lean_iridium_slag",
            // 生物线 F 36 件
            "new_horizoncore:inert_organic_residue",
            "new_horizoncore:denatured_organics",
            "new_horizoncore:phage_trace",
            "new_horizoncore:pure_culture_methanogen",
            "new_horizoncore:pure_culture_enzyme",
            "new_horizoncore:pure_culture_fiber",
            "new_horizoncore:contaminant_colony",
            "new_horizoncore:inactivated_culture",
            "new_horizoncore:culture_vial_methanogen",
            "new_horizoncore:culture_vial_enzyme",
            "new_horizoncore:culture_vial_fiber",
            "new_horizoncore:engineered_methanogen",
            "new_horizoncore:engineered_enzyme",
            "new_horizoncore:engineered_fiber",
            "new_horizoncore:cryoprotectant",
            "new_horizoncore:phage_sample",
            "new_horizoncore:mutagen",
            "new_horizoncore:cryo_enzyme",
            "new_horizoncore:inactivated_enzyme",
            "new_horizoncore:freeze_dried_enzyme",
            "new_horizoncore:freeze_dried_culture",
            // 电力冷冻柜失活专用废料 ×6
            "new_horizoncore:inactivated_culture_vial",
            "new_horizoncore:inactivated_pure_culture",
            "new_horizoncore:inactivated_engineered_culture",
            "new_horizoncore:inactivated_cryo_enzyme",
            "new_horizoncore:inactivated_freeze_dried_culture",
            "new_horizoncore:inactivated_freeze_dried_enzyme",
            "new_horizoncore:agar",
            "new_horizoncore:bio_fiber",
            "new_horizoncore:high_strength_fiber",
            "new_horizoncore:algal_biomass",
            "new_horizoncore:crop_biomass",
            "new_horizoncore:starch",
            "new_horizoncore:mutant_seed",
            "new_horizoncore:stable_seed_cold",
            "new_horizoncore:stable_seed_rad",
            "new_horizoncore:stable_seed_lowg",
            "new_horizoncore:stable_seed_highyield",
            "new_horizoncore:stable_seed_highfiber",
            "new_horizoncore:stable_seed_disease",
            "new_horizoncore:seed_vial",
            "new_horizoncore:gene_fragment",
            // 2026-12-28 三线配方辅料/试剂 ×10
            "new_horizoncore:sodium_hydroxide",
            "new_horizoncore:sodium_sulfide",
            "new_horizoncore:ammonium_chloride",
            "new_horizoncore:iron_salt",
            "new_horizoncore:zinc_dust",
            "new_horizoncore:tantalum_dust",
            // 火箭燃料涡轮发电机转子（2026-12-28）
            "new_horizoncore:alloy718_rotor",
            // 超强耐热盾板材（2026-12-28）
            "new_horizoncore:ultra_heat_shield_plate",
            "new_horizoncore:phosphate_rock_dust",
            "new_horizoncore:sodium_formate",
            "new_horizoncore:silica_residue",
            "new_horizoncore:arsenic_residue",
            "new_horizoncore:inducer",
            // 2026-12-28 三线新流体桶（KubeJS 流体注册，桶物品进本页；流体本体由 kubejs:fluid 注册）
            "kubejs:industrial_coolant_bucket",
            "kubejs:chloroplatinic_solution_bucket",
            "kubejs:bismuth_free_platinum_solution_bucket",
            "kubejs:refined_platinum_solution_bucket",
            "kubejs:mother_liquor_bucket",
            "kubejs:arsenic_chloride_bucket",
            "kubejs:acidic_tail_gas_bucket",
            "kubejs:spent_platinum_solution_bucket",
            "kubejs:ir_rich_residue_bucket",
            "kubejs:osmium_alkali_liquor_bucket",
            "kubejs:high_activity_microbe_liquid_bucket",
            "kubejs:suspect_microbe_liquid_bucket",
            "kubejs:wild_microbe_liquid_bucket",
            "kubejs:enriched_methanogen_bucket",
            "kubejs:enriched_enzyme_bucket",
            "kubejs:enriched_fiber_bucket",
            "kubejs:contaminant_broth_bucket",
            "kubejs:culture_medium_bucket",
            "kubejs:seed_liquid_bucket",
            "kubejs:spent_broth_bucket",
            "kubejs:regen_medium_bucket",
            "kubejs:biogas_slurry_bucket",
            "kubejs:cip_waste_bucket",
            "kubejs:plant_nutrient_bucket",
            "kubejs:bio_methane_bucket",
            "kubejs:inactivated_culture_liquid_bucket",
            "kubejs:trace_element_solution_bucket",
            "kubejs:meltwater_bucket",
            "kubejs:acetic_acid_bucket",
            "kubejs:carbon_dioxide_gas_bucket"
    );

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> MATERIALS =
            TABS.register("materials", () -> CreativeModeTab.builder(CreativeModeTab.Row.TOP, 1)
                    .title(Component.translatable("itemGroup.new_horizoncore.materials"))
                    .icon(NHCreativeTabs::materialIcon)
                    .displayItems((params, output) -> {
                        for (String id : MATERIAL_ITEMS) {
                            ItemStack stack = stackOf(id);
                            if (!stack.isEmpty()) {
                                output.accept(stack);
                            }
                        }
                    })
                    .build());

    /**
     * 「UNBOUND-新视野：工具页」—— 扳手四质感独立成页（2026-12-12 用户要求）。
     * 顺序：铜 → 钢 → 复合合金 → 钛（钛即原版白，压轴）。
     */
    private static final List<String> TOOL_ITEMS = List.of(
            // 机械扳手 ×4
            "new_horizoncore:copper_wrench",
            "new_horizoncore:steel_wrench",
            "new_horizoncore:composite_alloy_wrench",
            "new_horizoncore:titanium_wrench",
            // 剪线钳握把 ×4（木质/电木/橡胶/四氟乙烯）
            "new_horizoncore:grip_wood",
            "new_horizoncore:grip_bakelite",
            "new_horizoncore:grip_rubber",
            "new_horizoncore:grip_ptfe",
            // 剪线钳头 ×4（铜/钢/复合/钛）
            "new_horizoncore:head_copper",
            "new_horizoncore:head_steel",
            "new_horizoncore:head_composite_alloy",
            "new_horizoncore:head_titanium",
            // 完整剪线钳 ×4（ULV/LV/LV/MV）
            "new_horizoncore:copper_wire_cutter",
            "new_horizoncore:steel_wire_cutter",
            "new_horizoncore:composite_alloy_wire_cutter",
            "new_horizoncore:titanium_wire_cutter",
            // 电动扳手系列（2026-12-27）：单元头 / HV 单元 / 完整电动扳手（HV，等级 5）
            "new_horizoncore:electric_wrench_head",
            "new_horizoncore:electric_wrench_unit",
            "new_horizoncore:electric_wrench",
            // 电动剪线钳系列（2026-12-27）：单元头 / HV 单元 / 完整电动剪线钳（HV，等级 4）
            "new_horizoncore:electric_wire_cutter_head",
            "new_horizoncore:electric_wire_cutter_unit",
            "new_horizoncore:electric_wire_cutter",
            // 电动钻头系列 ×6（2026-12-13）
            // 钻头头 ×2（基础复合 / 高级原色）
            "new_horizoncore:basic_drill_head",
            "new_horizoncore:advanced_drill_head",
            // 电动单元 ×2（基础 LV 复合握把 / 高级 MV 白握把）
            "new_horizoncore:basic_power_unit",
            "new_horizoncore:advanced_power_unit",
            // 完整电钻 ×2（基础 / 高级）
            "new_horizoncore:basic_electric_drill",
            "new_horizoncore:advanced_electric_drill",
            // 电动链锯系列 ×6（2026-12-13）
            // 链锯头 ×2（基础复合 / 高级原色）
            "new_horizoncore:basic_chainsaw_head",
            "new_horizoncore:advanced_chainsaw_head",
            // 链锯电动单元 ×2（基础蓝青 / 高级灰白）
            "new_horizoncore:basic_chainsaw_power_unit",
            "new_horizoncore:advanced_chainsaw_power_unit",
            // 完整链锯 ×2（基础 / 高级）
            "new_horizoncore:basic_electric_chainsaw",
            "new_horizoncore:advanced_electric_chainsaw",
            // 宇航服毒气过滤模块（金星活火山剧毒烟雾防护）
            "new_horizoncore:venus_gas_filter",
            // 火箭燃料加注器（2026-12-25 从 unbound:devices 页移植；displayItems 里展开空/满煤油/满氢氧三版）
            "new_horizoncore:rocket_fuel_canister",
            // 自动驾驶火箭电脑 LV / HV（手册「火箭电脑」模块，2026-12-25 从 unbound:flight 页移植）
            "unbound:module_autopilot_computer",
            "unbound:module_autopilot_computer_hv"
    );

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> TOOLS =
            TABS.register("tools", () -> CreativeModeTab.builder(CreativeModeTab.Row.TOP, 2)
                    .title(Component.translatable("itemGroup.new_horizoncore.tools"))
                    .icon(NHCreativeTabs::toolIcon)
                    .displayItems((params, output) -> {
                        for (String id : TOOL_ITEMS) {
                            ItemStack stack = stackOf(id);
                            if (stack.isEmpty()) {
                                continue;
                            }
                            // 完整电钻/链锯：创造栏给两把——没电款（配方同款）+ 满电款。
                            if (stack.getItem() instanceof ElectricDrillItem) {
                                ItemStack empty = stack.copy();
                                ElectricDrillItem.setCharge(empty, 0);
                                output.accept(empty);
                                ItemStack full = stack.copy();
                                ElectricDrillItem.setCharge(full, ElectricDrillItem.getMaxCharge(full));
                                output.accept(full);
                            } else if (stack.getItem() instanceof ElectricChainsawItem) {
                                ItemStack empty = stack.copy();
                                ElectricChainsawItem.setCharge(empty, 0);
                                output.accept(empty);
                                ItemStack full = stack.copy();
                                ElectricChainsawItem.setCharge(full, ElectricChainsawItem.getMaxCharge(full));
                                output.accept(full);
                            } else if (stack.getItem() instanceof ElectricWrenchItem) {
                                ItemStack empty = stack.copy();
                                ElectricWrenchItem.setCharge(empty, 0);
                                output.accept(empty);
                                ItemStack full = stack.copy();
                                ElectricWrenchItem.setCharge(full, ElectricWrenchItem.getMaxCharge(full));
                                output.accept(full);
                            } else if (stack.getItem() instanceof me.moltea.newhorizon.item.ElectricWireCutterItem) {
                                ItemStack empty = stack.copy();
                                me.moltea.newhorizon.item.ElectricWireCutterItem.setCharge(empty, 0);
                                output.accept(empty);
                                ItemStack full = stack.copy();
                                me.moltea.newhorizon.item.ElectricWireCutterItem.setCharge(full,
                                        me.moltea.newhorizon.item.ElectricWireCutterItem.getMaxCharge(full));
                                output.accept(full);
                            } else if (stack.getItem() instanceof me.moltea.newhorizon.item.RocketFuelCanisterItem) {
                                // 火箭燃料加注器（2026-12-25 从设备页移植）：空 / 满煤油(RP-1) / 满氢氧燃料三版方便取用
                                output.accept(stack.copy());
                                ItemStack canK = stack.copy();
                                me.moltea.newhorizon.item.RocketFuelCanisterItem.setFuel(canK,
                                        me.moltea.newhorizon.rocket.RocketFuel.KEROSENE,
                                        me.moltea.newhorizon.rocket.RocketFuel.CANISTER_CAPACITY_MB);
                                output.accept(canK);
                                ItemStack canH = stack.copy();
                                me.moltea.newhorizon.item.RocketFuelCanisterItem.setFuel(canH,
                                        me.moltea.newhorizon.rocket.RocketFuel.HYDROLOX,
                                        me.moltea.newhorizon.rocket.RocketFuel.CANISTER_CAPACITY_MB);
                                output.accept(canH);
                            } else {
                                output.accept(stack);
                            }
                        }
                    })
                    .build());

    /**
     * 「UNBOUND-新视野：航天」—— 质子号火箭部件 + 发射场配套方块独立成页（2026-12-16 用户要求）。
     *
     * <p>核心舱两个变体（{@code proton_cabin_mars / proton_cabin_venus}，本模组新命名注册）
     * + 本模组注册的 12 个结构件 + 7 个发射场方块（台板 / 脐带板 / 支撑点 / 导流口 / 服务塔 / 航标灯 / 运输轨道）+ 1 个折臂 + 支撑塔；塔身第 2 层两格嵌入 HV 通用输入口（hv_fluid_port_in / hv_energy_port_in）。
     * 用户要求：所有新方块都进本页。
     */
    private static final List<String> SPACE_ITEMS = List.of(
            "new_horizoncore:pilot_manual",
            "new_horizoncore:proton_cabin_mars",
            "new_horizoncore:proton_cabin_venus",
            "new_horizoncore:proton_engine_stage1",
            "new_horizoncore:proton_engine_stage2",
            "new_horizoncore:proton_engine_stage3",
            "new_horizoncore:proton_fuel_tank",
            "new_horizoncore:proton_oxidizer_tank",
            "new_horizoncore:proton_interstage_truss",
            "new_horizoncore:proton_stage2",
            "new_horizoncore:proton_stage3",
            "new_horizoncore:proton_separator",
            "new_horizoncore:proton_fairing",
            "new_horizoncore:proton_payload_mars",
            "new_horizoncore:proton_payload_venus",
            "new_horizoncore:proton_pad",
            "new_horizoncore:proton_pad_umbilical",
            "new_horizoncore:proton_pad_support",
            "new_horizoncore:proton_flame_vent",
            "new_horizoncore:proton_pad_arm",
            "new_horizoncore:proton_support_tower"
    );

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> SPACE =
            TABS.register("space", () -> CreativeModeTab.builder(CreativeModeTab.Row.TOP, 3)
                    .title(Component.translatable("itemGroup.new_horizoncore.space"))
                    .icon(NHCreativeTabs::spaceIcon)
                    .displayItems((params, output) -> {
                        for (String id : SPACE_ITEMS) {
                            ItemStack stack = stackOf(id);
                            if (!stack.isEmpty()) {
                                output.accept(stack);
                            }
                        }
                    })
                    .build());

    /** 页图标：质子号一级引擎；没注册就退到原版烟花火箭。 */
    private static ItemStack spaceIcon() {
        ItemStack stack = stackOf("new_horizoncore:proton_engine_stage1");
        return stack.isEmpty() ? new ItemStack(Items.FIREWORK_ROCKET) : stack;
    }

    /** 页图标：钛扳手（原版白），没注册就退到铜扳手，再退到铁锭。 */
    private static ItemStack toolIcon() {
        ItemStack stack = stackOf("new_horizoncore:titanium_wrench");
        if (stack.isEmpty()) {
            stack = stackOf("new_horizoncore:copper_wrench");
        }
        return stack.isEmpty() ? new ItemStack(Items.IRON_PICKAXE) : stack;
    }

    /** 页图标：表层水冰；万一它还没注册，退到浮冰，避免图标为空导致客户端崩。 */
    private static ItemStack tabIcon() {
        ItemStack stack = stackOf("kubejs:water_ice");
        return stack.isEmpty() ? new ItemStack(Items.PACKED_ICE) : stack;
    }

    /** 页图标：吸热合金锭；没注册就退到导热合金锭，再退到铁锭。 */
    private static ItemStack materialIcon() {
        ItemStack stack = stackOf("kubejs:hs_heat_alloy_ingot");
        if (stack.isEmpty()) {
            stack = stackOf("kubejs:hs_thermal_alloy_ingot");
        }
        return stack.isEmpty() ? new ItemStack(Items.IRON_INGOT) : stack;
    }

    private static ItemStack stackOf(String id) {
        Item item = BuiltInRegistries.ITEM.get(ResourceLocation.parse(id));
        if (item == null || item == Items.AIR) {
            return ItemStack.EMPTY;
        }
        return new ItemStack(item);
    }

    public static void register(IEventBus modBus) {
        TABS.register(modBus);
        modBus.register(NHCreativeTabs.class);
    }

    private NHCreativeTabs() {
    }
}
