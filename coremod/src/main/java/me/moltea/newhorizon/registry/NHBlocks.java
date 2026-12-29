package me.moltea.newhorizon.registry;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.block.ElectrodePressBlock;
import me.moltea.newhorizon.block.EliteIceMelterBlock;
import me.moltea.newhorizon.block.HeatCollectorCoilBlock;
import me.moltea.newhorizon.block.IceMelterBlock;
import me.moltea.newhorizon.block.ProtonCabinBlock;
import me.moltea.newhorizon.block.ProtonPadArmBlock;
import me.moltea.newhorizon.block.ProtonPartBlock;
import me.moltea.newhorizon.block.ProtonSupportTowerBlock;
import me.moltea.newhorizon.block.RotorBlock;
import me.moltea.newhorizon.block.TurbineSupportFrameBlock;
import me.moltea.newhorizon.block.VerticalCasingBlock;
import me.moltea.newhorizon.block.WorkshopGearBlock;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 方块 / 物品注册入口。
 *
 * <p>阶段 1（本次）：把原先住在 KubeJS 脚本 {@code unbound_drone_dock.js} 里的 7 个船坞结构方块
 * 搬进本模组自己的注册表，作为「脱离补丁 jar / 脱离脚本」的第一批内容。
 * 属性逐项照抄 KubeJS 版：硬度 / 抗性 / 金属音效 / 铁镐可挖。
 *
 * <p>连接纹理：6 个方块使用 {@code fusion:connecting} 模型（资源侧 json 已带 loader），
 * 因此这里**不**声明 {@code noOcclusion()}——与 KubeJS 原状一致；
 * 只有 {@link #POC_FRAME}（镂空 cutout 验证方块）保留 {@code noOcclusion()}。
 */
public final class NHBlocks {

    public static final DeferredRegister.Blocks BLOCKS =
            DeferredRegister.createBlocks(NewHorizonCore.MODID);
    public static final DeferredRegister.Items ITEMS =
            DeferredRegister.createItems(NewHorizonCore.MODID);

    /** 创造页里需要追加的物品（按注册顺序）。 */
    private static final List<DeferredItem<BlockItem>> TAB_ITEMS = new ArrayList<>();

    // ── POC 验证方块（镂空 cutout + noOcclusion） ──────────────────────────────
    public static final DeferredBlock<Block> POC_FRAME = simple("poc_frame", 8.0F, 14.0F, true);

    // ── 火箭组装车间内部设备（2026-12-27 用户定稿）：机械臂 / 传送带 / 焊枪 ──────
    // 未成型：普通方块外观（可看清放的是什么）；成型后：主控认领切 3D 模型并播工作动画。
    // 都进 unbound:devices 页（TAB_ITEMS），并被扳手权限表拆解。
    public static final DeferredBlock<WorkshopGearBlock> ROCKET_ASSEMBLY_ARM =
            registerWorkshopGear("rocket_assembly_arm", WorkshopGearBlock.Kind.ARM);
    public static final DeferredBlock<WorkshopGearBlock> ROCKET_ASSEMBLY_CONVEYOR =
            registerWorkshopGear("rocket_assembly_conveyor", WorkshopGearBlock.Kind.CONVEYOR);
    public static final DeferredBlock<WorkshopGearBlock> ROCKET_ASSEMBLY_WELDER =
            registerWorkshopGear("rocket_assembly_welder", WorkshopGearBlock.Kind.WELDER);

    // ── 隔热夹层（2026-12-28）：工业真空冷冻机冷机柜柜壁 / 真空管道段 ─────────────
    // 16 张贴图 + hilt:connected 模型（cornerless_full）自动连接邻块；金属音效、铁镐可挖。
    public static final DeferredBlock<Block> THERMAL_INSULATION =
            simple("thermal_insulation", 5.0F, 8.0F, false);

    // ── 火箭燃料涡轮发电机结构方块（2026-12-28）────────────────────────────────
    /**
     * 涡轮方块（机身内部三级 3×3 涡轮盘 + 轴向涡轮轴）：718 合金连接纹理 16 变体
     * （Hilt {@code hilt:connected} cornerless_full），金属音效、铁镐可挖。
     */
    public static final DeferredBlock<Block> TURBINE_BLOCK =
            simple("turbine_block", 6.0F, 12.0F, false);

    /**
     * 涡轮支撑架：正面 5×5 拼成 80×80 巨型涡轮大面（25 张切片，空/有转子两套），
     * 其余五面 718 合金连接纹理；属性见 {@link TurbineSupportFrameBlock}。
     */
    public static final DeferredBlock<TurbineSupportFrameBlock> TURBINE_SUPPORT_FRAME =
            registerTurbineSupportFrame();


    /** 涡轮支撑架：金属、铁镐可挖，带朝向/切片/有转子三属性。 */
    private static DeferredBlock<TurbineSupportFrameBlock> registerTurbineSupportFrame() {
        DeferredBlock<TurbineSupportFrameBlock> block = BLOCKS.register("turbine_support_frame",
                () -> new TurbineSupportFrameBlock(BlockBehaviour.Properties.of()
                        .strength(6.0F, 12.0F)
                        .sound(SoundType.METAL)
                        .requiresCorrectToolForDrops()));
        TAB_ITEMS.add(ITEMS.registerSimpleBlockItem("turbine_support_frame", block));
        return block;
    }

    /** 注册组装车间设备方块：金属、铁镐可挖，带方块实体（认领状态 + 动画状态同步）。 */
    private static DeferredBlock<WorkshopGearBlock> registerWorkshopGear(String id, WorkshopGearBlock.Kind kind) {
        DeferredBlock<WorkshopGearBlock> block = BLOCKS.register(id, () -> new WorkshopGearBlock(kind,
                BlockBehaviour.Properties.of()
                        .strength(4.0F, 8.0F)
                        .sound(SoundType.METAL)
                        // 成型后本体 RenderShape.INVISIBLE：必须 noOcclusion，否则相邻方块（甲板/墙裙）
                        // 朝向本格的顶面/侧面会被面剔除，透过设备格直接看到地板外的草地（2026-12-27 实机）
                        .noOcclusion()));
        TAB_ITEMS.add(ITEMS.registerSimpleBlockItem(id, block));
        return block;
    }

    // ── 通用钛机壳（所有 MBD 多方块共用的外壳方块） ────────────────────────────
    /**
     * 通用钛机壳：Fusion connecting 模型，走**原版 blockstate 渲染**。
     *
     * <p>为什么是普通 Block 而不是 MBD 的 part 方块：MBD 的 {@code IModelRenderer.renderModel}
     * 直接调 {@code BakedModel.getQuads(...)}，从不调 {@code getModelData(level,pos,state,..)}，
     * 而 Fusion 的 connecting 判定完全依赖 ModelData 里的 RENDER_DATA（含 world/pos）。
     * 拿不到 pos → 每块都按「无邻居」出图 → 纹理永远不连接。走原版渲染就没有这个断层。
     */
    public static final DeferredBlock<Block> COMMON_TITANIUM_CASING =
            simple("common_titanium_casing", 6.0F, 12.0F, false);

    /**
     * <b>钛机壳框架</b>（2026-12-10 用户要求）。
     *
     * <p>「通用航天级复合合金框架」（{@link #POC_FRAME}）的同款结构件，贴图逐像素复制、
     * 只把紫黑合金配色换成钛机壳色板（灰蓝 #3E444B→#D2DCE8）。孔型 / 斜撑 / 角块
     * 完全一致，两者可混搭在同一结构里而不显得跳。
     *
     * <p>镂空 cutout + {@code noOcclusion}，与 POC_FRAME 同一套渲染设定。
     */
    public static final DeferredBlock<Block> TITANIUM_CASING_FRAME =
            simple("titanium_casing_frame", 6.0F, 12.0F, true);

    // ── 通用 718 合金机壳 + 718 合金框架（2026-12-26 用户要求） ────────────────
    /**
     * 通用 718 合金机壳：与「通用钛机壳」同一套 Fusion connecting 连接纹理
     * （80x16 五图块 pieced 图集 + single/plain 单块），配色换成 718 镍基合金蓝灰钢。
     *
     * <p>同样是普通 {@code Block}（非 MBD part），理由见 {@link #COMMON_TITANIUM_CASING}。
     * 贴图生成见 tools/gen_alloy718_casing.py。
     */
    public static final DeferredBlock<Block> COMMON_ALLOY718_CASING =
            simple("common_alloy718_casing", 6.0F, 12.0F, false);

    /**
     * 718 合金机壳框架：与「钛机壳框架」同款镂空 X 撑造型（cutout + noOcclusion），
     * 配色换成 718 蓝灰钢；16x16 alpha 图见 tools/gen_alloy718_casing.py。
     */
    public static final DeferredBlock<Block> ALLOY718_CASING_FRAME =
            simple("alloy718_casing_frame", 6.0F, 12.0F, true);

    // ── 通用 5N 复合合金机壳（2026-12-29 用户要求） ─────────────────────────────
    /**
     * 通用 5N 复合合金机壳：上白下黑的竖渐变材质，必须做上下连接纹理。
     *
     * <p>用 {@link VerticalCasingBlock} 维护 up/down 两个竖向连接属性（4 套 Fusion 竖向图集
     * 按状态切换，使竖列叠加时黑色渐变始终压在最底块、每加一层下移一层）；横向仍是
     * Fusion connecting pieced 5 图块，与 718 通用机壳同一套画法。
     * 贴图生成见 tools/gen_5n_composite_casing.py。
     */
    public static final DeferredBlock<VerticalCasingBlock> COMMON_5N_COMPOSITE_ALLOY_CASING =
            registerVerticalCasing("common_5n_composite_alloy_casing");

    /**
     * 5N 复合合金框架：与「钛机壳框架」「718 合金机壳框架」同款 16x16 cutout X 撑镂空造型
     * （1px 外框 + 四角冷白铆钉 + X 形斜撑 + 中心高亮块），配色换 5N 上白下黑渐变，
     * 与 5N 机壳 / 5N 板同一材质语言；cutout + noOcclusion，金属音效、铁镐可挖。
     * 贴图生成见 tools/gen_5n_composite_frame.py。
     */
    public static final DeferredBlock<Block> FIVE_N_COMPOSITE_ALLOY_FRAME =
            simple("5n_composite_alloy_frame", 6.0F, 12.0F, true);

    /** 通用 5N 复合合金机壳：金属、铁镐可挖，带 up/down 竖连属性。 */
    private static DeferredBlock<VerticalCasingBlock> registerVerticalCasing(String id) {
        DeferredBlock<VerticalCasingBlock> block = BLOCKS.register(id, () -> new VerticalCasingBlock(
                BlockBehaviour.Properties.of()
                        .strength(6.0F, 12.0F)
                        .sound(SoundType.METAL)
                        .requiresCorrectToolForDrops()));
        TAB_ITEMS.add(ITEMS.registerSimpleBlockItem(id, block));
        return block;
    }

    // ── 5N 超强集热线圈（2026-12-29 用户要求） ─────────────────────────────────
    /**
     * 5N 超强集热线圈：模仿 HTR 线圈 mk1~mk5 的 16x16 结构（上下暗框 + 横条 + 斜向编织发热芯），
     * 配色换 5N 复合合金的黑底→钢灰→冷白渐变；冷/热两套 Fusion connecting pieced 五图块连接纹理
     * （80x16 图集）随 {@code lit} 状态切换。
     *
     * <p>用普通 Block（非 MBD2 部件）才能走原版渲染拿到 Fusion 连接所需的 ModelData，
     * 原因见 {@link #COMMON_TITANIUM_CASING}；作为回报，{@code HtrMachine} 的结构线圈位
     * 直接接受它，{@code HtrEvents} 判档按第 6 档计算，并在 HTR 工作/停机时同步炽热态。
     * 贴图与资源生成见 tools/gen_5n_heat_coil.py。
     */
    public static final DeferredBlock<HeatCollectorCoilBlock> HTR_COIL_MK6 = registerHeatCoilMk6();

    /** 5N 超强集热线圈：金属、铁镐可挖，炽热态自带亮度 13 与发光图集。 */
    private static DeferredBlock<HeatCollectorCoilBlock> registerHeatCoilMk6() {
        DeferredBlock<HeatCollectorCoilBlock> block = BLOCKS.register("htr_coil_mk6",
                () -> new HeatCollectorCoilBlock(BlockBehaviour.Properties.of()
                        .strength(6.0F, 12.0F)
                        .sound(SoundType.METAL)
                        .requiresCorrectToolForDrops()
                        .lightLevel(state -> state.getValue(HeatCollectorCoilBlock.LIT) ? 13 : 0)));
        TAB_ITEMS.add(ITEMS.registerSimpleBlockItem("htr_coil_mk6", block));
        return block;
    }

    // ── CSP 聚光储热发电（2026-12-09 用户定稿配色/用途） ───────────────────────
    // 用户明确：**机壳/框架一律复用现成的「通用钛机壳」和「通用航天级复合合金框架」**，
    // 新增方块只有「汽轮机床板基座」这一个 —— 也就是下面的 ALLOY_CASING。

    /**
     * 通用航天级复合合金机壳：紫黑锻造斜纹，与「通用航天级复合合金框架」同套配色。
     *
     * <p>用途：汽轮机 13×7 床板基座（唯一新增的机壳方块）。贴图周期取 16 的因数
     * （4px 一带），3×3 平铺无缝，所以走普通 cube 模型，不用 Fusion connecting。
     */
    public static final DeferredBlock<Block> ALLOY_CASING =
            simple("alloy_casing", 6.0F, 12.0F, false);

    /** 月壤烧结块：储热介质（罐心 3×3×3 就是 33 块）。石质音效、砖面。 */
    public static final DeferredBlock<Block> REGOLITH_BRICK =
            simple("regolith_brick", 2.5F, 4.0F, false, SoundType.STONE);

    /** 定日镜：塔基镜场里的反射镜（顶面镜片，侧面金属背板）。 */
    public static final DeferredBlock<Block> HELIOSTAT =
            simple("heliostat", 3.0F, 6.0F, false);

    /** 吸热器：塔身上段与顶口的受光面（侧面管排，顶面腔式采光口）。 */
    public static final DeferredBlock<Block> RECEIVER =
            simple("receiver", 4.0F, 8.0F, false);

    /**
     * 汽轮机转子：13 格一整条，横躺在缸体轴线上（轴心高度 = 床板上 3 格）。
     *
     * <p>机器<b>成型后自动变 3D</b>：主控把每一格切成 {@code assembled=true}，本体模型隐藏，
     * 改由 {@code client.RotorRenderer} 画真 3D 叶轮并绕轴旋转（见 {@link RotorBlock}）。
     * 没成型时仍是普通贴图方块，方便摆结构。
     */
    public static final DeferredBlock<RotorBlock> CSP_ROTOR = registerRotor("csp_rotor");

    /**
     * 防爆玻璃：汽轮机缸体两端端盖与侧面观察窗（2026-12-09 用户定稿）。
     *
     * <p>抗性拉满（40）但硬度低，玻璃不该挡挖掘；{@code noOcclusion} + 模型里
     * {@code render_type=translucent} 才能真透明。不透光遮挡（isViewBlocking=false）
     * 让生物/玩家不会把它当实心墙。
     */
    public static final DeferredBlock<Block> BLAST_GLASS =
            registerGlass("blast_glass");

    /**
     * <b>外隔热内置加热器</b>（2026-12-09 用户命名定稿）。
     *
     * <p>一块顶两件事：<b>外表面隔热</b>（不向环境漏热）＋<b>内表面发热</b>（直贴炉膛）。
     * 因为它本身就是「带隔热层的炉壁」，所以在焦化机结构里直接当筒体侧墙用
     * （y=1 / y=5 两排，L1~L4 共 46 格），不需要另配一层钛机壳。
     *
     * <p>贴图：两侧陶瓷隔热板 + 中间下沉电阻带（见 {@code gen_heater_tex.py}）。
     */
    public static final DeferredBlock<Block> INSULATED_HEATER =
            simple("insulated_heater", 6.0F, 12.0F, false);

    /**
     * <b>电极成型机</b>（S2 最后一台，单方块）。
     *
     * <p>机身六面直接引用 {@code kubejs:block/elite_casing_*}（高级现代化机器外壳），
     * 只有正面是自绘的压机视窗（外壳打底 + 挖窗 + 逐帧动画），见
     * {@link me.moltea.newhorizon.block.ElectrodePressBlock}。
     *
     * <p>带方块实体（物品 / 能量 / 杂酚油罐 / 容器菜单），所以不能用 {@link #simple}。
     */
    public static final DeferredBlock<ElectrodePressBlock> ELECTRODE_PRESS =
            registerElectrodePress("electrode_press");

    /**
     * 水冰熔水器（S2-4，单方块，钛制 + 高级现代化机器外壳）——
     * {@link me.moltea.newhorizon.block.IceMelterBlock}。
     *
     * <p>带方块实体（水冰槽 / FE / 出水罐 / 容器菜单）。
     */
    public static final DeferredBlock<IceMelterBlock> ICE_MELTER =
            registerIceMelterLike("ice_melter", IceMelterBlock::new);

    /**
     * <b>精英水冰熔水器</b>：精英高端外壳 + 1408 FE/t·路 ×4 路并行（600,000 FE / 20,480 FE·t⁻¹ 接收、
     * 32,000 mB 水罐、60t/块），与基础款共用同一套参数化注册与逻辑骨架。
     */
    public static final DeferredBlock<EliteIceMelterBlock> ELITE_ICE_MELTER =
            registerIceMelterLike("elite_ice_melter", EliteIceMelterBlock::new);

    // ── 最后三台机器的结构方块（2026-12-09） ─────────────────────────────────
    /**
     * <b>高热光照器</b>：树木栽培场 L4 的两排灯轨（各 14 格，正压水培槽上方）。
     *
     * <p>发光等级 15 —— 它本来就是「高热 + 补光」的灯，进温室顶就该把里面照亮；
     * 同时它是多方块的结构件（不是灯具装饰），所以照样可挖、可合成、进设备页。
     */
    public static final DeferredBlock<Block> GROW_LIGHT = registerGrowLight("grow_light");

    /**
     * <b>水培槽</b>：温室两条沿长向贯通 14 格的长槽（顶面是定植板 + 水槽 + 苗）。
     *
     * <p>只是结构件：真值（种什么、长多久）由主控的配方逻辑管，槽本身不存物品。
     */
    public static final DeferredBlock<Block> HYDROPONIC_TROUGH =
            simple("hydroponic_trough", 3.0F, 6.0F, false);

    /**
     * <b>水冷铜坩埚</b>：电子束熔炼炉中心的 3×3 熔池。
     *
     * <p>分瓣铜壁 + 缝里的冷却水夹套（贴图可见），对应真实电子束炉的水冷铜坩埚。
     */
    public static final DeferredBlock<Block> COPPER_CRUCIBLE =
            simple("copper_crucible", 4.0F, 8.0F, false);

    // ── 月球巨型陨石坑群系（moon_impact_basin） ──────────────────────────────
    /** 撞击层：角砾 + 气孔，脆（硬度低、掉得快）。 */
    public static final DeferredBlock<Block> IMPACT_ROCK   = stone("impact_rock",   1.2F,  3.0F);
    /** 沉淀层：致密层理，坚硬。 */
    public static final DeferredBlock<Block> SEDIMENT_ROCK = stone("sediment_rock", 4.5F,  9.0F);
    /** 赛特斯石英矿（居多）——掉落 ae2:certus_quartz_crystal。 */
    public static final DeferredBlock<Block> CERTUS_ORE    = stone("certus_ore",    3.0F,  3.0F);
    /** 福鲁克伊斯矿（稀少）——掉落 ae2:fluix_crystal。 */
    public static final DeferredBlock<Block> FLUIX_ORE     = stone("fluix_ore",     3.0F,  3.0F);

    // ── 船坞结构方块（6 个，从 KubeJS 迁移） ──────────────────────────────────
    // 2026-12-09：dock_support（船坞支撑钢架）已按用户要求删除，船坞 S 位改用 POC_FRAME。
    // 2026-12-09 二次：船坞机身也不再用专属钛机壳，结构里统一改成 COMMON_TITANIUM_CASING；
    //   dock_hull 方块本体保留注册（旧存档不坏），但**不再进创造页**，避免与通用机壳重复。
    public static final DeferredBlock<Block> DOCK_HULL       = simpleUnlisted("dock_hull", 6.0F, 10.0F);
    public static final DeferredBlock<Block> DOCK_FOUNDATION = simple("dock_foundation", 8.0F, 14.0F, false);
    public static final DeferredBlock<Block> DOCK_RAIL       = simple("dock_rail",       5.0F,  9.0F, false);
    public static final DeferredBlock<Block> DOCK_PUSHER     = simple("dock_pusher",     5.0F,  9.0F, false);
    public static final DeferredBlock<Block> DOCK_BATTERY    = simple("dock_battery",    4.0F,  9.0F, false);

    // ── T1 变电站（2026-12-10）─────────────────────────────────────────────
    /** T1 变电站电池：船坞电池的蓝色版，用作变电站储能层的结构件。 */
    public static final DeferredBlock<Block> T1_SUBSTATION_BATTERY = simple("t1_substation_battery", 4.0F, 9.0F, false);

    public static final DeferredBlock<Block> DOCK_PORT       = simple("dock_port",       5.0F,  9.0F, false);

    // ── 质子号火箭部件（新视野：航天 / 2026-12-16）──────────────────────────
    // 核心舱（unbound:interplanetary_rocket）之外，全部结构件都在本模组注册。
    // 10 个部件共用 ProtonPartBlock（继承 unbound 的 RocketComponentBlock → 右键转发核心 / 末块自动成型）。
    public static final DeferredBlock<ProtonPartBlock> PROTON_ENGINE_STAGE1   = protonPart("proton_engine_stage1", false);
    public static final DeferredBlock<ProtonPartBlock> PROTON_ENGINE_STAGE2   = protonPart("proton_engine_stage2", false);
    public static final DeferredBlock<ProtonPartBlock> PROTON_ENGINE_STAGE3   = protonPart("proton_engine_stage3", false);
    public static final DeferredBlock<ProtonPartBlock> PROTON_FUEL_TANK       = protonPart("proton_fuel_tank", false);
    public static final DeferredBlock<ProtonPartBlock> PROTON_OXIDIZER_TANK   = protonPart("proton_oxidizer_tank", false);
    public static final DeferredBlock<ProtonPartBlock> PROTON_INTERSTAGE_TRUSS = protonPart("proton_interstage_truss", true);
    public static final DeferredBlock<ProtonPartBlock> PROTON_STAGE2         = protonPart("proton_stage2", false);
    public static final DeferredBlock<ProtonPartBlock> PROTON_STAGE3         = protonPart("proton_stage3", false);
    public static final DeferredBlock<ProtonPartBlock> PROTON_SEPARATOR      = protonPart("proton_separator", false);
    public static final DeferredBlock<ProtonPartBlock> PROTON_FAIRING        = protonPart("proton_fairing", false);
    public static final DeferredBlock<ProtonPartBlock> PROTON_PAYLOAD_MARS   = protonPart("proton_payload_mars", false);
    public static final DeferredBlock<ProtonPartBlock> PROTON_PAYLOAD_VENUS  = protonPart("proton_payload_venus", false);
    // ── 质子号发射场方块（2026-12-16 用户要求：全部新方块注册到本模组，原版 unbound:launch_pad 不动，留给登月火箭）──
    /** 发射台板 6×6（CTM connecting；v33 台板 x,z∈[-3,2]，中心 24 格 + 8 导流口 + 4 脐带板 = 36 格）。 */
    public static final DeferredBlock<Block> PROTON_PAD = protonPad("proton_pad", 3.5F, 8.0F, false, 0);
    /** 中央电脐带板 2×2（(-1,-1)(0,-1)(-1,0)(0,0)）：亮棱 + 接口环 + 插头柱。 */
    public static final DeferredBlock<Block> PROTON_PAD_UMBILICAL = protonPad("proton_pad_umbilical", 3.5F, 8.0F, false, 0);
    /** 8 支撑点/液压千斤顶（台板外 (3,-2)(3,1)(1,3)(-2,3)(-4,1)(-4,-2)(-2,-4)(1,-4)）。 */
    public static final DeferredBlock<Block> PROTON_PAD_SUPPORT = protonPad("proton_pad_support", 3.5F, 8.0F, true, 0);
    /** 导流口格栅 ×8（嵌在台板 TANK8 8 台发动机正下方）。 */
    public static final DeferredBlock<Block> PROTON_FLAME_VENT = protonPad("proton_flame_vent", 3.5F, 8.0F, true, 0);
    /** 发射台四角折臂（带 BE，blockstate facing×stage 驱动 5 档折臂模型）。不入结构表。 */
    public static final DeferredBlock<ProtonPadArmBlock> PROTON_PAD_ARM      = registerPadArm("proton_pad_arm");
    /**
     * 质子号核心舱 ×2（A 火星主舱 / B 金星克隆舱）：新命名注册在本模组，核心格 {@code (0,25,0)} 放它。
     * 继承 unbound RocketBlock（tier=INTERPLANETARY），BE 由 {@code ModBlockEntities.rocketBlocks()} 并入。
     * 未成形 = 整格方块（cube_bottom_top 三面贴图）；成型后 INVISIBLE 交给 BE 画整箭（v37/v38）。
     */
    public static final DeferredBlock<ProtonCabinBlock> PROTON_CABIN_MARS   = protonCabin("proton_cabin_mars");
    public static final DeferredBlock<ProtonCabinBlock> PROTON_CABIN_VENUS  = protonCabin("proton_cabin_venus");

    // ── 质子号支撑塔（v41，2026-12-16）──────────────────────────────────────────
    /**
     * 火箭支撑塔：放在台板 +z 边沿 (-1,0,2)，方块 INVISIBLE，塔身（2 宽 × 28 高）由 BER 现画，顶部红色航标灯。
     * 不入结构表；塔身第 2 层两格嵌入 HV 通用输入口（hv_fluid_port_in / hv_energy_port_in，见 NHHvPorts）。
     */
    public static final DeferredBlock<ProtonSupportTowerBlock> PROTON_SUPPORT_TOWER = registerSupportTower("proton_support_tower");

    /**
     * 注册质子号结构件方块 + BlockItem。属性：金属音效、铁镐可挖、需正确工具；
     * 桁架是镂空模型 → {@code noOcclusion()}。
     *
     * <p>不进 {@link #TAB_ITEMS}（那是 unbound:devices 页的追加列表），
     * 改由 {@link NHCreativeTabs#SPACE}（UNBOUND-新视野：航天）按 id 收录。
     */
    private static DeferredBlock<ProtonPartBlock> protonPart(String id, boolean noOcclusion) {
        DeferredBlock<ProtonPartBlock> block = BLOCKS.register(id, () -> {
            BlockBehaviour.Properties p = BlockBehaviour.Properties.of()
                    .strength(3.0F, 6.0F)
                    .sound(SoundType.METAL)
                    .requiresCorrectToolForDrops()
                    // 部件模型都是非满格几何（喷管/贮箱/桁架/整流罩斜裙），必须 noOcclusion，
                    // 否则仍按满格实心体遮挡邻面，放在别的方块上会挖掉下方方块的顶面
                    .noOcclusion();
            return new ProtonPartBlock(p);
        });
        ITEMS.registerSimpleBlockItem(id, block);
        return block;
    }

    /** 注册发射台折臂方块 + BlockItem（属性同上；模型是多 stage 折臂，碰撞箱取整格）。 */
    private static DeferredBlock<ProtonPadArmBlock> registerPadArm(String id) {
        DeferredBlock<ProtonPadArmBlock> block = BLOCKS.register(id, () -> new ProtonPadArmBlock(
                BlockBehaviour.Properties.of()
                        .strength(3.5F, 8.0F)
                        .sound(SoundType.METAL)
                        .noOcclusion()
                        .requiresCorrectToolForDrops()));
        ITEMS.registerSimpleBlockItem(id, block);
        return block;
    }

    /**
     * 注册质子号发射场方块 + BlockItem（进航天页的 {@link NHCreativeTabs#SPACE_ITEMS}，不进设备页）。
     *
     * @param noOcclusion 元素模型非满格 / 镂空（支撑点、导流口）→ 不遮挡邻居
     * @param light       发光等级（当前均为 0）
     */
    private static DeferredBlock<Block> protonPad(String id, float hardness, float resistance,
                                                  boolean noOcclusion, int light) {
        DeferredBlock<Block> block = BLOCKS.register(id, () -> {
            BlockBehaviour.Properties p = BlockBehaviour.Properties.of()
                    .strength(hardness, resistance)
                    .sound(SoundType.METAL)
                    .requiresCorrectToolForDrops();
            if (noOcclusion) {
                p = p.noOcclusion();
            }
            if (light > 0) {
                p = p.lightLevel(state -> light);
            }
            return new Block(p);
        });
        ITEMS.registerSimpleBlockItem(id, block);
        return block;
    }

    /**
     * 注册质子号核心舱方块 + BlockItem（两个变体共用）。
     * 硬度/抗性同整箭级结构件。未成形（assembled=false）走普通方块模型（独立舱体元素模型，物品栏同模型）；
     * 成型（assembled=true）才交给 BER 画整箭（见 {@link ProtonCabinBlock#getRenderShape}）。
     */
    /** 注册支撑塔方块 + BlockItem（进航天页；方块本体 INVISIBLE，靠 BER 渲染）。 */
    private static DeferredBlock<ProtonSupportTowerBlock> registerSupportTower(String id) {
        DeferredBlock<ProtonSupportTowerBlock> block = BLOCKS.register(id, () -> new ProtonSupportTowerBlock(
                BlockBehaviour.Properties.of()
                        .strength(4.5F, 10.0F)
                        .sound(SoundType.METAL)
                        .noOcclusion()
                        .requiresCorrectToolForDrops()));
        ITEMS.registerSimpleBlockItem(id, block);
        return block;
    }

    private static DeferredBlock<ProtonCabinBlock> protonCabin(String id) {
        DeferredBlock<ProtonCabinBlock> block = BLOCKS.register(id, () -> new ProtonCabinBlock(
                BlockBehaviour.Properties.of()
                        .strength(5.0F, 12.0F)
                        .sound(SoundType.METAL)
                        .requiresCorrectToolForDrops()
                        // 渲染走 BER（RenderShape.INVISIBLE），方块本体不可见，
                        // 若不加 noOcclusion 会把相邻方块的面剔除
                        .noOcclusion()));
        ITEMS.registerSimpleBlockItem(id, block);
        return block;
    }

    private NHBlocks() {
    }

    /**
     * 注册一个「金属结构方块」并自动配套 BlockItem。
     *
     * @param id          方块 id（不含命名空间）
     * @param hardness    硬度
     * @param resistance  抗性
     * @param noOcclusion 是否不遮挡邻居（只有 alpha 镂空的 cutout 方块需要）
     */
    private static DeferredBlock<Block> simple(String id, float hardness, float resistance, boolean noOcclusion) {
        return simple(id, hardness, resistance, noOcclusion, SoundType.METAL);
    }

    /** 同上，但可以指定音效（月壤烧结块是石质）。 */
    private static DeferredBlock<Block> simple(String id, float hardness, float resistance,
                                               boolean noOcclusion, SoundType sound) {
        DeferredBlock<Block> block = BLOCKS.register(id, () -> {
            BlockBehaviour.Properties p = BlockBehaviour.Properties.of()
                    .strength(hardness, resistance)
                    .sound(sound)
                    .requiresCorrectToolForDrops();
            if (noOcclusion) {
                p = p.noOcclusion();
            }
            return new Block(p);
        });
        TAB_ITEMS.add(ITEMS.registerSimpleBlockItem(id, block));
        return block;
    }

    /**
     * 注册带方块实体的单方块机器（电极成型机）。
     *
     * <p>硬度 / 抗性 / 音效与其它钛制机器一致；不遮挡邻居（整块立方体，无镂空），
     * `requiresCorrectToolForDrops` 配了 pickaxe 标签与战利品表，挖了会掉。
     */
    private static DeferredBlock<ElectrodePressBlock> registerElectrodePress(String id) {
        DeferredBlock<ElectrodePressBlock> block = BLOCKS.register(id, () -> new ElectrodePressBlock(
                BlockBehaviour.Properties.of()
                        .strength(5.0F, 10.0F)
                        .sound(SoundType.METAL)
                        .requiresCorrectToolForDrops()));
        TAB_ITEMS.add(ITEMS.registerSimpleBlockItem(id, block));
        return block;
    }

    /** 与电极成型机同规格的钛制单方块机器（金属音效、镐挖、需正确工具）。 */
    private static <T extends IceMelterBlock> DeferredBlock<T> registerIceMelterLike(
            String id, Function<BlockBehaviour.Properties, T> factory) {
        DeferredBlock<T> block = BLOCKS.register(id, () -> factory.apply(
                BlockBehaviour.Properties.of()
                        .strength(5.0F, 10.0F)
                        .sound(SoundType.METAL)
                        .requiresCorrectToolForDrops()));
        TAB_ITEMS.add(ITEMS.registerSimpleBlockItem(id, block));
        return block;
    }


    /**
     * 注册「高热光照器」：金属灯壳、铁镐可挖、<b>发光等级 15</b>。
     *
     * <p>{@code lightLevel} 用 lambda 常量即可 —— 这个方块没有状态属性，
     * 不需要按 state 分支；灯轨在温室顶部，照亮的正是下方水培槽。
     */
    private static DeferredBlock<Block> registerGrowLight(String id) {
        DeferredBlock<Block> block = BLOCKS.register(id, () -> new Block(
                BlockBehaviour.Properties.of()
                        .strength(3.0F, 6.0F)
                        .sound(SoundType.METAL)
                        .lightLevel(state -> 15)
                        .requiresCorrectToolForDrops()));
        TAB_ITEMS.add(ITEMS.registerSimpleBlockItem(id, block));
        return block;
    }

    /**
     * 注册转子方块：金属、铁镐可挖，**带方块实体**（存转速 + 驱动 3D 渲染）。
     */
    private static DeferredBlock<RotorBlock> registerRotor(String id) {
        DeferredBlock<RotorBlock> block = BLOCKS.register(id, () -> new RotorBlock(
                BlockBehaviour.Properties.of()
                        .strength(4.0F, 8.0F)
                        .sound(SoundType.METAL)
                        .requiresCorrectToolForDrops()));
        TAB_ITEMS.add(ITEMS.registerSimpleBlockItem(id, block));
        return block;
    }

    /**
     * 注册一个「玻璃类方块」：不遮挡、不挡视线、不用镐、高抗性。
     *
     * <p>透明靠资源侧的 {@code render_type=translucent}（模型 json），不需要客户端注册渲染层。
     */
    private static DeferredBlock<Block> registerGlass(String id) {
        DeferredBlock<Block> block = BLOCKS.register(id, () -> new Block(
                BlockBehaviour.Properties.of()
                        .strength(0.6F, 40.0F)
                        .sound(SoundType.GLASS)
                        .noOcclusion()
                        .isViewBlocking((state, level, pos) -> false)
                        .isSuffocating((state, level, pos) -> false)));
        TAB_ITEMS.add(ITEMS.registerSimpleBlockItem(id, block));
        return block;
    }

    /**
     * 注册一个「金属结构方块」并自动配套 BlockItem，但**不进「设备」创造页**。
     *
     * <p>用于已被其它方块取代、仅为旧存档兼容而保留的方块（例如 {@code dock_hull}）。
     */
    private static DeferredBlock<Block> simpleUnlisted(String id, float hardness, float resistance) {        DeferredBlock<Block> block = BLOCKS.register(id, () -> new Block(
                BlockBehaviour.Properties.of()
                        .strength(hardness, resistance)
                        .sound(SoundType.METAL)
                        .requiresCorrectToolForDrops()));
        ITEMS.registerSimpleBlockItem(id, block);
        return block;
    }

    /**
     * 注册一个「岩石类方块」：石质音效、铁镐可挖、requiresCorrectToolForDrops。
     * 与 {@link #simple} 的区别：音效（metal → stone），以及**不进「设备」创造页**——
     * 撞击层 / 沉淀层 / 两种矿只在 {@link NHCreativeTabs} 的「世界」页出现（2026-12-09 用户要求）。
     */
    private static DeferredBlock<Block> stone(String id, float hardness, float resistance) {
        DeferredBlock<Block> block = BLOCKS.register(id, () -> new Block(
                BlockBehaviour.Properties.of()
                        .strength(hardness, resistance)
                        .sound(SoundType.STONE)
                        .requiresCorrectToolForDrops()));
        ITEMS.registerSimpleBlockItem(id, block);
        return block;
    }

    // ── 精英高端机器外壳（2026-12-12） ────────────────────────────────────────
    /**
     * 精英高端机器外壳：上层沉淀硬化型镍基高温合金（718）拉丝金属、下层四氟乙烯（PTFE）哑光，
     * 六面独立贴图（top / bottom / side / front / back），金属音效、铁镐可挖。
     *
     * <p>材质结构照抄「高级现代化机器外壳」（格栅 / 分模槽 / 检修板 / 拉丝条纹），
     * 只换材料质感与明暗。挂 UNBOUND「设备」页。
     */
    public static final DeferredBlock<Block> ELITE_HIGH_CASING =
            simple("elite_high_casing", 6.0F, 12.0F, false);

    // ── 终极高端机器外壳（2026-12-29） ────────────────────────────────────────
    /**
     * 终极高端机器外壳：上层 5N 复合合金（冷白→炭黑渐变金属）、下层超强隔热盾
     * （黑钛 / 碳化陶瓷绝缘层），中间超强隔热盾层压唇边；六面独立贴图，金属音效、铁镐可挖。
     *
     * <p>沿用「高级现代化机器外壳 / 精英高端机器外壳」的底部绝缘 + 上层金属构造语言，
     * 但构成与二者完全不同。挂 UNBOUND「设备」页（TAB_ITEMS）。
     * 贴图生成见 tools/gen_ultimate_high_casing.py。
     */
    public static final DeferredBlock<Block> ULTIMATE_HIGH_CASING =
            simple("ultimate_high_casing", 8.0F, 16.0F, false);

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        modBus.addListener(NHBlocks::onTabContents);
    }

    /** 往 unbound 已有的「UNBOUND-新视野：设备」页里追加条目（跨 mod 集成验证点）。 */
    private static void onTabContents(BuildCreativeModeTabContentsEvent event) {
        ResourceLocation devices = ResourceLocation.fromNamespaceAndPath("unbound", "devices");
        if (event.getTabKey().location().equals(devices)) {
            for (DeferredItem<BlockItem> item : TAB_ITEMS) {
                event.accept(item.get());
            }
            // 船坞系物品（无人机 / 地址卡 / 维度卡）同样并入设备页
            for (DeferredItem<? extends net.minecraft.world.item.Item> item : NHItems.tabItems()) {
                event.accept(item.get());
            }
        }
    }
}
