package me.moltea.newhorizon.registry;

import java.util.ArrayList;
import java.util.List;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.item.Alloy718RotorItem;
import me.moltea.newhorizon.item.CargoDroneLightItem;
import me.moltea.newhorizon.item.ElectricDrillItem;
import me.moltea.newhorizon.item.ElectricDrillTier;
import me.moltea.newhorizon.item.ElectricChainsawItem;
import me.moltea.newhorizon.item.ElectricChainsawTier;
import me.moltea.newhorizon.item.ElectricWrenchItem;
import me.moltea.newhorizon.item.ElectricWireCutterItem;
import me.moltea.newhorizon.item.MobileBatteryItem;
import me.moltea.newhorizon.item.MobileBatteryTier;
import me.moltea.newhorizon.item.PilotManualItem;
import me.moltea.newhorizon.item.RocketFuelCanisterItem;
import me.moltea.newhorizon.item.StructureBuilderItem;
import me.moltea.newhorizon.item.DockDimensionCardItem;
import me.moltea.newhorizon.item.DockDimensionCards;
import me.moltea.newhorizon.item.FreightAddressCardItem;
import me.moltea.newhorizon.item.WrenchTier;
import me.moltea.newhorizon.item.CutterTier;
import me.moltea.newhorizon.item.WireCutterItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.PickaxeItem;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 船坞系物品注册（原 {@code me.moltea.unbound.registry.ModDrones}）。
 *
 * <p><b>命名空间故意用 {@code unbound}</b>：物品 id 必须与原版逐字节一致
 * （{@code unbound:cargo_drone_light} / {@code unbound:freight_address_card} / {@code unbound:dim_card_*}），
 * 否则玩家背包、船坞链路槽、配方、语言文件与贴图路径全部失效。
 * NeoForge 允许任意 mod 向其它命名空间注册，只要 id 不重复。
 *
 * <p>这三类物品原先由 jarpatch 注入 unbound jar 注册；迁移完成后 jarpatch 侧注册必须删除，
 * 否则同一 id 两处注册 → 注册表冲突。
 */
public final class NHItems {

    /** namespace = unbound（见类注释，不可改成 new_horizoncore）。 */
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("unbound");

    /**
     * 新物品专用注册表（2026-12-12）：命名空间用模组自身 {@code new_horizoncore}。
     * 与上面 {@link #ITEMS}（历史原因固定 unbound）分开，避免新物品继承 unbound 命名空间。
     */
    public static final DeferredRegister.Items CORE_ITEMS =
            DeferredRegister.createItems(NewHorizonCore.MODID);

    /**
     * 精英芯片处理核心（2026-12-11）：GT micro_processor_computer 贴图改色相（内部蓝 / 灰白外框），
     * 由 new_horizoncore JAR 注册、挂 UNBOUND「设备」页。命名空间用模组自身 modid。
     */
    public static final DeferredItem<Item> ELITE_CHIP_CORE =
            ITEMS.registerItem("elite_chip_core", props -> new Item(props.stacksTo(64)));

    /**
     * 微型精英集成电路（2026-12-12）：GT nano_processor 贴图改色（内部青蓝 / 灰白引脚），
     * 由 new_horizoncore JAR 注册、挂 UNBOUND「设备」页。与 LTX 电路芯片共用专用标签 c:circuits/lv。
     */
    public static final DeferredItem<Item> MICRO_ELITE_CIRCUIT =
            ITEMS.registerItem("micro_elite_circuit", props -> new Item(props.stacksTo(64)));

    /**
     * 精英集成电路（2026-12-12）：GT nano_processor_assembly 原样贴图，
     * 由 new_horizoncore JAR 注册、挂 UNBOUND「设备」页。与 LTX 高级电路芯片共用专用标签 c:circuits/mv。
     */
    public static final DeferredItem<Item> ELITE_INTEGRATED_CIRCUIT =
            ITEMS.registerItem("elite_integrated_circuit", props -> new Item(props.stacksTo(64)));

    // ── 扳手四质感（2026-12-12）：GTCEu 扳手成品图改色相，注册成真·镐类工具 ──
    // 耐久见 WrenchTier（铜157/钢325/复合363/钛1717），挖掘等级沿用母版，范围后定。
    // createAttributes 固定传原版镐标准值 (1.0f, -2.8f)：伤害基数+速度修正，
    // 实际攻击伤害 = 1.0 + Tier.getAttackDamageBonus()（继承母版）。
    // 配方见 kubejs/server_scripts/unbound_wrench_recipes.js（5 块对应材料的板，阶梯摆位）
    public static final DeferredItem<PickaxeItem> COPPER_WRENCH = CORE_ITEMS.registerItem(
            "copper_wrench", props -> new PickaxeItem(WrenchTier.COPPER,
                    props.attributes(PickaxeItem.createAttributes(WrenchTier.COPPER, 1.0f, -2.8f))));
    public static final DeferredItem<PickaxeItem> STEEL_WRENCH = CORE_ITEMS.registerItem(
            "steel_wrench", props -> new PickaxeItem(WrenchTier.STEEL,
                    props.attributes(PickaxeItem.createAttributes(WrenchTier.STEEL, 1.0f, -2.8f))));
    public static final DeferredItem<PickaxeItem> COMPOSITE_ALLOY_WRENCH = CORE_ITEMS.registerItem(
            "composite_alloy_wrench", props -> new PickaxeItem(WrenchTier.COMPOSITE_ALLOY,
                    props.attributes(PickaxeItem.createAttributes(WrenchTier.COMPOSITE_ALLOY, 1.0f, -2.8f))));
    public static final DeferredItem<PickaxeItem> TITANIUM_WRENCH = CORE_ITEMS.registerItem(
            "titanium_wrench", props -> new me.moltea.newhorizon.item.TitaniumWrenchItem(
                    WrenchTier.TITANIUM,
                    props.attributes(PickaxeItem.createAttributes(WrenchTier.TITANIUM, 1.0f, -2.8f))));

    // ── 剪线钳系列（2026-12-13）：三类共 12 件，全部进 CORE_ITEMS ──
    // ① 剪线钳握把 ×4（普通物品，可堆叠 64）：木质/电木/橡胶/四氟乙烯
    // ② 剪线钳头   ×4（普通物品，可堆叠 64）：铜/钢/复合/钛
    // ③ 完整剪线钳 ×4（真·镐类工具 PickaxeItem）：只剪电线、不挖方块，
    //    等级 ULV/LV/LV/MV、耐久 157/236/307/430，见 CutterTier。
    // 握把 id 用 grip_ 前缀、钳头用 head_ 前缀、成钳用 *_shears 前缀，三类绝不混名。
    public static final DeferredItem<Item> WOOD_CUTTER_GRIP = CORE_ITEMS.registerItem(
            "grip_wood", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> BAKELITE_CUTTER_GRIP = CORE_ITEMS.registerItem(
            "grip_bakelite", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> RUBBER_CUTTER_GRIP = CORE_ITEMS.registerItem(
            "grip_rubber", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> PTFE_CUTTER_GRIP = CORE_ITEMS.registerItem(
            "grip_ptfe", props -> new Item(props.stacksTo(64)));

    public static final DeferredItem<Item> COPPER_CUTTER_HEAD = CORE_ITEMS.registerItem(
            "head_copper", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> STEEL_CUTTER_HEAD = CORE_ITEMS.registerItem(
            "head_steel", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> COMPOSITE_CUTTER_HEAD = CORE_ITEMS.registerItem(
            "head_composite_alloy", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> TITANIUM_CUTTER_HEAD = CORE_ITEMS.registerItem(
            "head_titanium", props -> new Item(props.stacksTo(64)));

    public static final DeferredItem<WireCutterItem> COPPER_WIRE_CUTTER = CORE_ITEMS.registerItem(
            "copper_wire_cutter", props -> new WireCutterItem(CutterTier.COPPER,
                    props.attributes(PickaxeItem.createAttributes(CutterTier.COPPER, 1.0f, -2.8f))));
    public static final DeferredItem<WireCutterItem> STEEL_WIRE_CUTTER = CORE_ITEMS.registerItem(
            "steel_wire_cutter", props -> new WireCutterItem(CutterTier.STEEL,
                    props.attributes(PickaxeItem.createAttributes(CutterTier.STEEL, 1.0f, -2.8f))));
    public static final DeferredItem<WireCutterItem> COMPOSITE_WIRE_CUTTER = CORE_ITEMS.registerItem(
            "composite_alloy_wire_cutter", props -> new WireCutterItem(CutterTier.COMPOSITE_ALLOY,
                    props.attributes(PickaxeItem.createAttributes(CutterTier.COMPOSITE_ALLOY, 1.0f, -2.8f))));
    public static final DeferredItem<WireCutterItem> TITANIUM_WIRE_CUTTER = CORE_ITEMS.registerItem(
            "titanium_wire_cutter", props -> new WireCutterItem(CutterTier.TITANIUM,
                    props.attributes(PickaxeItem.createAttributes(CutterTier.TITANIUM, 1.0f, -2.8f))));

    /**
     * 离子推进器（2026-12-13）：栅格式静电离子推力器，注册到 COREMOD（new_horizoncore 命名空间），
     * 挂 UNBOUND「设备」页 unbound:devices。高级装配机配方见
     * kubejs/server_scripts/unbound_ion_thruster.js。贴图 ion_thruster.png（超采样管线绘制）。
     */
    public static final DeferredItem<Item> ION_THRUSTER = CORE_ITEMS.registerItem(
            "ion_thruster", props -> new Item(props.stacksTo(64)));

    /**
     * 极高压线圈（2026-12-14 用户定稿）：石墨烯材质，方案A卷轴造型（绕组两条水平亮纹 + 冷灰金属端帽）。
     * 注册到 COREMOD（new_horizoncore 命名空间），挂 UNBOUND-新视野「材料」页。
     * 贴图 extreme_hv_coil.png（由 tmp_dust/coil_uhv 方案A原样管线绘制）。
     */
    public static final DeferredItem<Item> EXTREME_HV_COIL = CORE_ITEMS.registerItem(
            "extreme_hv_coil", props -> new Item(props.stacksTo(64)));

    // ── 高级航天电脑 6 件（2026-12-27 用户定稿）────────────────────────────
    // 造型参考旧 KubeJS 航天电脑系列（computer_cpu / motherboard / gpu / chassis / space_integrated_computer），
    // 配色改为精英高端（深海军蓝壳体 + 钢蓝过渡 + 冰蓝高光 + 青色发光）；
    // 另加 1 件科研控制台：航天科研控与计算集成电脑（双屏 + 旋钮排）。
    // 注册到 COREMOD，挂 UNBOUND-新视野「设备」页 unbound:devices（见 NHCreativeTabs）。
    // 贴图：tmp_elite_pc/gen_elite_pc.py。
    public static final DeferredItem<Item> ADVANCED_COMPUTER_CPU = CORE_ITEMS.registerItem(
            "advanced_computer_cpu", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> ADVANCED_COMPUTER_MOTHERBOARD = CORE_ITEMS.registerItem(
            "advanced_computer_motherboard", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> ADVANCED_COMPUTER_GPU = CORE_ITEMS.registerItem(
            "advanced_computer_gpu", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> ADVANCED_COMPUTER_CHASSIS = CORE_ITEMS.registerItem(
            "advanced_computer_chassis", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> ADVANCED_SPACE_INTEGRATED_COMPUTER = CORE_ITEMS.registerItem(
            "advanced_space_integrated_computer", props -> new Item(props.stacksTo(16)));
    public static final DeferredItem<Item> SPACE_RESEARCH_COMPUTER = CORE_ITEMS.registerItem(
            "space_research_computer", props -> new Item(props.stacksTo(16)));

    // ── 铂族矿链两条（2026-12-27 用户定稿）────────────────────────────────
    // 统一矿链口径：粗矿 → 碎块 → 污浊粉 → 干净粉（全部 CORE_ITEMS / new_horizoncore 命名空间，
    // 挂 UNBOUND-新视野「材料」页；贴图仅参考 MEK 原版系列重着色，见 tmp_pge/gen_pge_tex.py）。
    //   砷铂矿 sperrylite（PtAs2，锡白）：raw → clump → dirty_dust → dust
    //   锇铱矿 osmiridium（Os-Ir，钢蓝）：raw → clump → dirty_dust → dust
    public static final DeferredItem<Item> RAW_SPERRYLITE = CORE_ITEMS.registerItem(
            "raw_sperrylite", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> CLUMP_SPERRYLITE = CORE_ITEMS.registerItem(
            "clump_sperrylite", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> DIRTY_DUST_SPERRYLITE = CORE_ITEMS.registerItem(
            "dirty_dust_sperrylite", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> DUST_SPERRYLITE = CORE_ITEMS.registerItem(
            "dust_sperrylite", props -> new Item(props.stacksTo(64)));

    public static final DeferredItem<Item> RAW_OSMIRIDIUM = CORE_ITEMS.registerItem(
            "raw_osmiridium", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> CLUMP_OSMIRIDIUM = CORE_ITEMS.registerItem(
            "clump_osmiridium", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> DIRTY_DUST_OSMIRIDIUM = CORE_ITEMS.registerItem(
            "dirty_dust_osmiridium", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> DUST_OSMIRIDIUM = CORE_ITEMS.registerItem(
            "dust_osmiridium", props -> new Item(props.stacksTo(64)));

    // ── HV 精英高端部件（2026-12-14 用户定稿）────────────────────────
    // 8 件 GT 原素材改色贴图 → 精英高端外壳深蓝配色，注册到 COREMOD，
    // 挂 UNBOUND-新视野「设备」页 unbound:devices。均为普通物品堆叠 64。
    // 力场发生器为 8 帧动画贴图（elite_field_generator.png + .mcmeta）。
    public static final DeferredItem<Item> ELITE_CONVEYOR = CORE_ITEMS.registerItem(
            "elite_conveyor", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> ELITE_PUMP = CORE_ITEMS.registerItem(
            "elite_pump", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> ELITE_MOTOR = CORE_ITEMS.registerItem(
            "elite_motor", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> ELITE_PISTON = CORE_ITEMS.registerItem(
            "elite_piston", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> ELITE_EMITTER = CORE_ITEMS.registerItem(
            "elite_emitter", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> ELITE_SENSOR = CORE_ITEMS.registerItem(
            "elite_sensor", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> ELITE_ROBOT_ARM = CORE_ITEMS.registerItem(
            "elite_robot_arm", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> ELITE_FIELD_GENERATOR = CORE_ITEMS.registerItem(
            "elite_field_generator", props -> new Item(props.stacksTo(64)));

    // ── 电动钻头系列（2026-12-13 用户定稿）──────────────────────────
    // 三类共 6 件，全部进 CORE_ITEMS，挂工具页 new_horizoncore:tools。
    // ① 钻头头 ×2（普通物品，堆叠 64）：基础=复合合金配色、高级=dull 原色。
    // ② 电动单元 ×2（普通物品，堆叠 16）：基础=LV 复合握把、高级=MV 白握把。
    // ③ 完整电钻 ×2（ElectricDrillItem 真·镐类）：基础=复合头+LV 单元，高级=dull 头+MV 单元。
    //    挖掘等级钻石；钻头耐久 1717/2029；速度 8.8/9.6；电量 3550/9800 次。
    //    钻头耐久耗尽损毁 → 返还对应电动单元；电量耗尽挖不动，可 FE 充电续用。
    public static final DeferredItem<Item> BASIC_DRILL_HEAD = CORE_ITEMS.registerItem(
            "basic_drill_head", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> ADVANCED_DRILL_HEAD = CORE_ITEMS.registerItem(
            "advanced_drill_head", props -> new Item(props.stacksTo(64)));

    public static final DeferredItem<Item> BASIC_POWER_UNIT = CORE_ITEMS.registerItem(
            "basic_power_unit", props -> new Item(props.stacksTo(16)));
    public static final DeferredItem<Item> ADVANCED_POWER_UNIT = CORE_ITEMS.registerItem(
            "advanced_power_unit", props -> new Item(props.stacksTo(16)));

    public static final DeferredItem<ElectricDrillItem> BASIC_ELECTRIC_DRILL = CORE_ITEMS.registerItem(
            "basic_electric_drill", props -> new ElectricDrillItem(
                    ElectricDrillTier.BASIC, props.stacksTo(1), BASIC_POWER_UNIT.get()));
    public static final DeferredItem<ElectricDrillItem> ADVANCED_ELECTRIC_DRILL = CORE_ITEMS.registerItem(
            "advanced_electric_drill", props -> new ElectricDrillItem(
                    ElectricDrillTier.ADVANCED, props.stacksTo(1), ADVANCED_POWER_UNIT.get()));

    // ── 电动链锯系列（2026-12-13 用户定稿）──────────────────────────
    // 三类共 6 件，全部进 CORE_ITEMS，挂工具页 new_horizoncore:tools。
    // 数据设计与电钻一致，基准工具改为钻石斧；电量 3550/9800 次（1 次 = 1 FE）。
    // ① 链锯头 ×2（普通物品，堆叠 64）：基础=复合合金配色、高级=dull 钛原色。
    // ② 链锯电动单元 ×2（普通物品，堆叠 16）：基础=蓝青配色、高级=灰白配色。
    // ③ 完整链锯 ×2（ElectricChainsawItem 真·斧类）：基础=复合头+基础单元，高级=原色头+高级单元。
    //    挖掘等级钻石斧；锯头耐久 1717/2029；速度 8.8/9.6；电量 3550/9800 次。
    //    高级款整树砍伐（只挖连通原木，不伤旁树）；锯头耐久耗尽损毁 → 返还对应电动单元。
    public static final DeferredItem<Item> BASIC_CHAINSAW_HEAD = CORE_ITEMS.registerItem(
            "basic_chainsaw_head", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> ADVANCED_CHAINSAW_HEAD = CORE_ITEMS.registerItem(
            "advanced_chainsaw_head", props -> new Item(props.stacksTo(64)));

    public static final DeferredItem<Item> BASIC_CHAINSAW_POWER_UNIT = CORE_ITEMS.registerItem(
            "basic_chainsaw_power_unit", props -> new Item(props.stacksTo(16)));
    public static final DeferredItem<Item> ADVANCED_CHAINSAW_POWER_UNIT = CORE_ITEMS.registerItem(
            "advanced_chainsaw_power_unit", props -> new Item(props.stacksTo(16)));

    public static final DeferredItem<ElectricChainsawItem> BASIC_ELECTRIC_CHAINSAW = CORE_ITEMS.registerItem(
            "basic_electric_chainsaw", props -> new ElectricChainsawItem(
                    ElectricChainsawTier.BASIC, props.stacksTo(1), BASIC_CHAINSAW_POWER_UNIT.get()));
    public static final DeferredItem<ElectricChainsawItem> ADVANCED_ELECTRIC_CHAINSAW = CORE_ITEMS.registerItem(
            "advanced_electric_chainsaw", props -> new ElectricChainsawItem(
                    ElectricChainsawTier.ADVANCED, props.stacksTo(1), ADVANCED_CHAINSAW_POWER_UNIT.get()));

    // ── 电动扳手系列（2026-12-27 用户定稿）：单元头 / HV 单元 / 完整电动扳手 ──
    // ① 电动扳手单元头 ×1（普通物品，堆叠 64）：718 合金（现名镍铌基塔合金）上色
    // ② 电动扳手单元 ×1（普通物品，堆叠 16）：HV 档，电容量=29400/扳手头耐久=6087
    // ③ 完整电动扳手 ×1（ElectricWrenchItem，等级 5）：下界合金级+20% 挖掘，兼容钛及以下全部等级
    public static final DeferredItem<Item> ELECTRIC_WRENCH_HEAD = CORE_ITEMS.registerItem(
            "electric_wrench_head", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> ELECTRIC_WRENCH_UNIT = CORE_ITEMS.registerItem(
            "electric_wrench_unit", props -> new Item(props.stacksTo(16)));
    public static final DeferredItem<ElectricWrenchItem> ELECTRIC_WRENCH = CORE_ITEMS.registerItem(
            "electric_wrench", props -> new ElectricWrenchItem(
                    WrenchTier.ELECTRIC, props.stacksTo(1), ELECTRIC_WRENCH_UNIT.get()));

    // ── 电动剪线钳系列（2026-12-27 用户定稿）：单元头 / HV 单元 / 完整电动剪线钳 ──
    // ① 电动剪线钳头 ×1（普通物品，堆叠 64）
    // ② 电动剪线钳单元 ×1（普通物品，堆叠 16）：HV 档，电容量=29400/钳头耐久=6087（对齐电动扳手）
    // ③ 完整电动剪线钳 ×1（ElectricWireCutterItem，等级 4）：兼容钛剪线钳及以下全部等级 +
    //    精英通用线缆 / 充能银能量导管专属可剪；精英高端装配机编程电路 #25
    public static final DeferredItem<Item> ELECTRIC_WIRE_CUTTER_HEAD = CORE_ITEMS.registerItem(
            "electric_wire_cutter_head", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> ELECTRIC_WIRE_CUTTER_UNIT = CORE_ITEMS.registerItem(
            "electric_wire_cutter_unit", props -> new Item(props.stacksTo(16)));
    public static final DeferredItem<ElectricWireCutterItem> ELECTRIC_WIRE_CUTTER = CORE_ITEMS.registerItem(
            "electric_wire_cutter", props -> new ElectricWireCutterItem(
                    CutterTier.ELECTRIC, props.stacksTo(1), ELECTRIC_WIRE_CUTTER_UNIT.get()));

    // ── 移动电池 ×2（2026-12-13 用户定稿，设备页）───────────────────
    // 小型 10000 FE / 中型 25000 FE；默认空电，创造栏另放满电款。
    // 下蹲右键切换放电开关，开启后背包自动给电动钻/链锯补 FE（无缺电设备不掉电）。
    public static final DeferredItem<MobileBatteryItem> SMALL_MOBILE_BATTERY = CORE_ITEMS.registerItem(
            "small_mobile_battery", props -> new MobileBatteryItem(
                    MobileBatteryTier.SMALL, props.stacksTo(1)));
    public static final DeferredItem<MobileBatteryItem> MEDIUM_MOBILE_BATTERY = CORE_ITEMS.registerItem(
            "medium_mobile_battery", props -> new MobileBatteryItem(
                    MobileBatteryTier.MEDIUM, props.stacksTo(1)));
    /** 大型移动电池 100000 FE（2026-12-18 用户定稿，高级充电盒配方用）。 */
    public static final DeferredItem<MobileBatteryItem> LARGE_MOBILE_BATTERY = CORE_ITEMS.registerItem(
            "large_mobile_battery", props -> new MobileBatteryItem(
                    MobileBatteryTier.LARGE, props.stacksTo(1)));
    /** 能量球（2026-12-27 用户定稿）：超大型电池，300000 FE（大型 100000 × 3）。 */
    public static final DeferredItem<MobileBatteryItem> ENERGY_ORB = CORE_ITEMS.registerItem(
            "energy_orb", props -> new MobileBatteryItem(
                    MobileBatteryTier.ORB, props.stacksTo(1)));

    /** 火箭燃料加注器：手持 30 B 容量，灌装机装填煤油/氢氧燃料，地面或太空 EVA 右键火箭加注。 */
    public static final DeferredItem<RocketFuelCanisterItem> ROCKET_FUEL_CANISTER = CORE_ITEMS.registerItem(
            "rocket_fuel_canister", props -> new RocketFuelCanisterItem(props.stacksTo(1)));

    /** 航天飞行员手册（2026-12-25）：蓝皮书，右键打开全屏动态 HUD 手册。 */
    public static final DeferredItem<PilotManualItem> PILOT_MANUAL = CORE_ITEMS.registerItem(
            "pilot_manual", props -> new PilotManualItem(props.stacksTo(1)));

    /** 宇航服毒气过滤模块：装进宇航服模块槽后免疫金星活火山下沉剧毒烟雾。 */
    public static final DeferredItem<Item> VENUS_GAS_FILTER = CORE_ITEMS.registerItem(
            "venus_gas_filter", props -> new Item(props.stacksTo(1)));

    /** 货运无人机 T1（轻型）：自带电池，不可堆叠。 */
    /** 结构构建器：右键多方块主控一键补齐结构（扣背包材料，创造不扣）。 */
    public static final DeferredItem<StructureBuilderItem> STRUCTURE_BUILDER =
            ITEMS.registerItem("structure_builder", props -> new StructureBuilderItem(props.stacksTo(1)));

    public static final DeferredItem<CargoDroneLightItem> CARGO_DRONE_LIGHT =
            ITEMS.registerItem("cargo_drone_light", props -> new CargoDroneLightItem(props.stacksTo(1)));

    /** 货运地址卡：两台船坞的配对凭证。 */
    public static final DeferredItem<FreightAddressCardItem> FREIGHT_ADDRESS_CARD =
            ITEMS.registerItem("freight_address_card", props -> new FreightAddressCardItem(props.stacksTo(16)));

    /** 维度卡 9 张（按族合并，清单见 {@link DockDimensionCards#CARDS}）。 */
    public static final List<DeferredItem<DockDimensionCardItem>> DIMENSION_CARDS = registerDimensionCards();

    private static List<DeferredItem<DockDimensionCardItem>> registerDimensionCards() {
        List<DeferredItem<DockDimensionCardItem>> cards = new ArrayList<>(DockDimensionCards.CARDS.size());
        for (DockDimensionCards.Entry entry : DockDimensionCards.CARDS) {
            DeferredItem<DockDimensionCardItem> card = ITEMS.registerItem(
                    "dim_card_" + entry.suffix(),
                    props -> new DockDimensionCardItem(props.stacksTo(16), entry));
            // 把「维度 → 卡物品」挂上（船坞跨维判定用）
            DockDimensionCards.bind(entry, card);
            cards.add(card);
        }
        return List.copyOf(cards);
    }

    /** 创造页顺序：无人机 → 地址卡 → 9 张维度卡。 */
    public static List<DeferredItem<? extends net.minecraft.world.item.Item>> tabItems() {
        List<DeferredItem<? extends net.minecraft.world.item.Item>> out =
                new ArrayList<>(2 + DIMENSION_CARDS.size());
        out.add(CARGO_DRONE_LIGHT);
        out.add(FREIGHT_ADDRESS_CARD);
        out.addAll(DIMENSION_CARDS);
        return out;
    }

    // ── 铂精炼线 v2 物品 ×18（2026-12-28 用户定稿）────────────────────────
    // A 线：焙烧/浸出/除杂/还原/形态加工的全部固相中间品与成品；热法产物一律带 hot_ 前缀（灼热态，须经工业真空冷冻机）。
    // 注册到 COREMOD（new_horizoncore），挂 UNBOUND-新视野「材料」页；贴图见 tmp_newitems/gen_items.py。
    public static final DeferredItem<Item> CALCINE_PLATINUM = CORE_ITEMS.registerItem(
            "calcine_platinum", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> ARSENIC_TRIOXIDE = CORE_ITEMS.registerItem(
            "arsenic_trioxide", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> LEACH_RESIDUE = CORE_ITEMS.registerItem(
            "leach_residue", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> BISMUTH_SLAG = CORE_ITEMS.registerItem(
            "bismuth_slag", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> AMMONIUM_HEXACHLOROPLATINATE = CORE_ITEMS.registerItem(
            "ammonium_hexachloroplatinate", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> HOT_SPONGE_PLATINUM = CORE_ITEMS.registerItem(
            "hot_sponge_platinum", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> SPONGE_PLATINUM = CORE_ITEMS.registerItem(
            "sponge_platinum", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> PLATINUM_POWDER = CORE_ITEMS.registerItem(
            "platinum_powder", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> HOT_PLATINUM_INGOT = CORE_ITEMS.registerItem(
            "hot_platinum_ingot", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> PLATINUM_INGOT = CORE_ITEMS.registerItem(
            "platinum_ingot", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> HOT_PLATINUM_INGOT_5N = CORE_ITEMS.registerItem(
            "hot_platinum_ingot_5n", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> PLATINUM_INGOT_5N = CORE_ITEMS.registerItem(
            "platinum_ingot_5n", props -> new Item(props.stacksTo(64)));
    /** 2026-12-29 用户指定：5N 复合合金（贴图由用户上传，仅材料页展示，无配方）。 */
    public static final DeferredItem<Item> FIVE_N_COMPOSITE_ALLOY = CORE_ITEMS.registerItem(
            "5n_composite_alloy", props -> new Item(props.stacksTo(64)));
    // 2026-12-29 5N 复合合金四件套（板/环/滚珠/杆）：沿用 718 件轮廓几何 + 5N 白→炭黑渐变材质，
    // 走 COREMOD 注册，挂 UNBOUND-新视野「材料」页；精英高端机器专属加工配方。
    public static final DeferredItem<Item> FIVE_N_COMPOSITE_ALLOY_PLATE = CORE_ITEMS.registerItem(
            "5n_composite_alloy_plate", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> FIVE_N_COMPOSITE_ALLOY_RING = CORE_ITEMS.registerItem(
            "5n_composite_alloy_ring", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> FIVE_N_COMPOSITE_ALLOY_BALL = CORE_ITEMS.registerItem(
            "5n_composite_alloy_ball", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> FIVE_N_COMPOSITE_ALLOY_ROD = CORE_ITEMS.registerItem(
            "5n_composite_alloy_rod", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> HOT_PLATINUM_POWDER_5N = CORE_ITEMS.registerItem(
            "hot_platinum_powder_5n", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> PLATINUM_POWDER_5N = CORE_ITEMS.registerItem(
            "platinum_powder_5n", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> PLATINUM_GRANULE = CORE_ITEMS.registerItem(
            "platinum_granule", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> PLATINUM_WIRE_5N = CORE_ITEMS.registerItem(
            "platinum_wire_5n", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> PLATINUM_SHEET = CORE_ITEMS.registerItem(
            "platinum_sheet", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> PLATINUM_CATALYST_NET = CORE_ITEMS.registerItem(
            "platinum_catalyst_net", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> IR_CONCENTRATE = CORE_ITEMS.registerItem(
            "ir_concentrate", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> LOADED_SOOT = CORE_ITEMS.registerItem(
            "loaded_soot", props -> new Item(props.stacksTo(64)));
    // ── 锇铱精炼线 v2 物品 ×15（2026-12-28）────────────────────────────────
    // B 线：碱熔/锇还原/铱精炼/母合金/靶材 + 灼热态 + 可选 5N 锭；同样挂「材料」页。
    public static final DeferredItem<Item> IRIDIUM_RESIDUE = CORE_ITEMS.registerItem(
            "iridium_residue", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> HOT_SPONGE_IRIDIUM = CORE_ITEMS.registerItem(
            "hot_sponge_iridium", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> SPONGE_IRIDIUM = CORE_ITEMS.registerItem(
            "sponge_iridium", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> HOT_OSMIRIDIUM_MASTER_INGOT = CORE_ITEMS.registerItem(
            "hot_osmiridium_master_ingot", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> OSMIRIDIUM_MASTER_INGOT = CORE_ITEMS.registerItem(
            "osmiridium_master_ingot", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> HOT_IRIDIUM_TANTALUM_TARGET = CORE_ITEMS.registerItem(
            "hot_iridium_tantalum_target", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> IRIDIUM_TANTALUM_TARGET = CORE_ITEMS.registerItem(
            "iridium_tantalum_target", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> IRIDIUM_TANTALUM_TARGET_B = CORE_ITEMS.registerItem(
            "iridium_tantalum_target_b", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> IRIDIUM_INGOT_5N = CORE_ITEMS.registerItem(
            "iridium_ingot_5n", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> LEAN_IRIDIUM_SLAG = CORE_ITEMS.registerItem(
            "lean_iridium_slag", props -> new Item(props.stacksTo(64)));
    // ── 生物线 v2 物品 ×36（2026-12-28）────────────────────────────────────
    // F 线：菌源/富集纯化/保种工程菌/发酵产物/温室育种（培养皿、菌种管、安瓿、纤维、种子等）。
    public static final DeferredItem<Item> INERT_ORGANIC_RESIDUE = CORE_ITEMS.registerItem(
            "inert_organic_residue", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> DENATURED_ORGANICS = CORE_ITEMS.registerItem(
            "denatured_organics", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> PHAGE_TRACE = CORE_ITEMS.registerItem(
            "phage_trace", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> PURE_CULTURE_METHANOGEN = CORE_ITEMS.registerItem(
            "pure_culture_methanogen", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> PURE_CULTURE_ENZYME = CORE_ITEMS.registerItem(
            "pure_culture_enzyme", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> PURE_CULTURE_FIBER = CORE_ITEMS.registerItem(
            "pure_culture_fiber", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> CONTAMINANT_COLONY = CORE_ITEMS.registerItem(
            "contaminant_colony", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> INACTIVATED_CULTURE = CORE_ITEMS.registerItem(
            "inactivated_culture", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> CULTURE_VIAL_METHANOGEN = CORE_ITEMS.registerItem(
            "culture_vial_methanogen", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> CULTURE_VIAL_ENZYME = CORE_ITEMS.registerItem(
            "culture_vial_enzyme", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> CULTURE_VIAL_FIBER = CORE_ITEMS.registerItem(
            "culture_vial_fiber", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> ENGINEERED_METHANOGEN = CORE_ITEMS.registerItem(
            "engineered_methanogen", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> ENGINEERED_ENZYME = CORE_ITEMS.registerItem(
            "engineered_enzyme", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> ENGINEERED_FIBER = CORE_ITEMS.registerItem(
            "engineered_fiber", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> CRYOPROTECTANT = CORE_ITEMS.registerItem(
            "cryoprotectant", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> PHAGE_SAMPLE = CORE_ITEMS.registerItem(
            "phage_sample", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> MUTAGEN = CORE_ITEMS.registerItem(
            "mutagen", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> CRYO_ENZYME = CORE_ITEMS.registerItem(
            "cryo_enzyme", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> INACTIVATED_ENZYME = CORE_ITEMS.registerItem(
            "inactivated_enzyme", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> FREEZE_DRIED_ENZYME = CORE_ITEMS.registerItem(
            "freeze_dried_enzyme", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> FREEZE_DRIED_CULTURE = CORE_ITEMS.registerItem(
            "freeze_dried_culture", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> AGAR = CORE_ITEMS.registerItem(
            "agar", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> BIO_FIBER = CORE_ITEMS.registerItem(
            "bio_fiber", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> HIGH_STRENGTH_FIBER = CORE_ITEMS.registerItem(
            "high_strength_fiber", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> ALGAL_BIOMASS = CORE_ITEMS.registerItem(
            "algal_biomass", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> CROP_BIOMASS = CORE_ITEMS.registerItem(
            "crop_biomass", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> STARCH = CORE_ITEMS.registerItem(
            "starch", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> MUTANT_SEED = CORE_ITEMS.registerItem(
            "mutant_seed", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> STABLE_SEED_COLD = CORE_ITEMS.registerItem(
            "stable_seed_cold", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> STABLE_SEED_RAD = CORE_ITEMS.registerItem(
            "stable_seed_rad", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> STABLE_SEED_LOWG = CORE_ITEMS.registerItem(
            "stable_seed_lowg", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> STABLE_SEED_HIGHYIELD = CORE_ITEMS.registerItem(
            "stable_seed_highyield", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> STABLE_SEED_HIGHFIBER = CORE_ITEMS.registerItem(
            "stable_seed_highfiber", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> STABLE_SEED_DISEASE = CORE_ITEMS.registerItem(
            "stable_seed_disease", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> SEED_VIAL = CORE_ITEMS.registerItem(
            "seed_vial", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> GENE_FRAGMENT = CORE_ITEMS.registerItem(
            "gene_fragment", props -> new Item(props.stacksTo(64)));

    // ── 电力冷冻柜：失活专用废料 ×6（2026-12-28，可由 MEK 化学转化室压成 mekanism:bio）──
    public static final DeferredItem<Item> INACTIVATED_CULTURE_VIAL = CORE_ITEMS.registerItem(
            "inactivated_culture_vial", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> INACTIVATED_PURE_CULTURE = CORE_ITEMS.registerItem(
            "inactivated_pure_culture", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> INACTIVATED_ENGINEERED_CULTURE = CORE_ITEMS.registerItem(
            "inactivated_engineered_culture", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> INACTIVATED_CRYO_ENZYME = CORE_ITEMS.registerItem(
            "inactivated_cryo_enzyme", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> INACTIVATED_FREEZE_DRIED_CULTURE = CORE_ITEMS.registerItem(
            "inactivated_freeze_dried_culture", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> INACTIVATED_FREEZE_DRIED_ENZYME = CORE_ITEMS.registerItem(
            "inactivated_freeze_dried_enzyme", props -> new Item(props.stacksTo(64)));

    // ── 三线配方辅料/试剂 ×10（2026-12-28）────────────────────────────────
    // 流程必需、包内原本没有的常见化学品：烧碱/硫化钠/氯化铵/铁盐/锌粉/钽粉/磷矿粉/甲酸钠/硅渣/砷渣；进「材料」页。
    public static final DeferredItem<Item> SODIUM_HYDROXIDE = CORE_ITEMS.registerItem(
            "sodium_hydroxide", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> SODIUM_SULFIDE = CORE_ITEMS.registerItem(
            "sodium_sulfide", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> AMMONIUM_CHLORIDE = CORE_ITEMS.registerItem(
            "ammonium_chloride", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> IRON_SALT = CORE_ITEMS.registerItem(
            "iron_salt", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> ZINC_DUST = CORE_ITEMS.registerItem(
            "zinc_dust", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> TANTALUM_DUST = CORE_ITEMS.registerItem(
            "tantalum_dust", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> PHOSPHATE_ROCK_DUST = CORE_ITEMS.registerItem(
            "phosphate_rock_dust", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> SODIUM_FORMATE = CORE_ITEMS.registerItem(
            "sodium_formate", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> SILICA_RESIDUE = CORE_ITEMS.registerItem(
            "silica_residue", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> ARSENIC_RESIDUE = CORE_ITEMS.registerItem(
            "arsenic_residue", props -> new Item(props.stacksTo(64)));
    public static final DeferredItem<Item> INDUCER = CORE_ITEMS.registerItem(
            "inducer", props -> new Item(props.stacksTo(64)));

    // ── 火箭燃料涡轮发电机转子（2026-12-28）：满耐久可用现实时间 24 小时 ──────
    public static final DeferredItem<Alloy718RotorItem> ALLOY718_ROTOR = CORE_ITEMS.registerItem(
            "alloy718_rotor", props -> new Alloy718RotorItem(props.durability(Alloy718RotorItem.MAX_DURABILITY)));

    // ── 超强耐热盾板材（2026-12-28）：黑钛/碳化陶瓷复合耐热盾板，进「材料」页 ──────
    public static final DeferredItem<Item> ULTRA_HEAT_SHIELD_PLATE = CORE_ITEMS.registerItem(
            "ultra_heat_shield_plate", props -> new Item(props.stacksTo(64)));

    public static void register(IEventBus modBus) {
        ITEMS.register(modBus);
        CORE_ITEMS.register(modBus);
    }

    private NHItems() {
    }
}
