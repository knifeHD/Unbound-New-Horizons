package me.moltea.newhorizon.mbd;

import com.lowdragmc.mbd2.api.block.RotationState;
import com.lowdragmc.mbd2.api.pattern.Predicates;
import com.lowdragmc.mbd2.api.pattern.TraceabilityPredicate;
import com.lowdragmc.mbd2.api.recipe.content.ContentModifier;
import com.lowdragmc.mbd2.common.event.MBDRegistryEvent;
import com.lowdragmc.mbd2.common.machine.definition.MBDMachineDefinition;
import com.lowdragmc.mbd2.common.machine.definition.config.ConfigBlockProperties;
import com.lowdragmc.mbd2.common.machine.definition.config.ConfigItemProperties;
import com.lowdragmc.mbd2.common.machine.definition.config.ConfigMachineSettings;
import com.lowdragmc.mbd2.common.machine.definition.config.ConfigPartSettings;
import com.lowdragmc.mbd2.common.machine.definition.config.MachineState;
import com.lowdragmc.mbd2.common.machine.definition.config.RecipeModifier;
import com.lowdragmc.mbd2.common.machine.definition.config.toggle.ToggleCreativeTab;
import me.moltea.newhorizon.NewHorizonCore;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.shapes.Shapes;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

/**
 * 4倍并行仓室（2026-12-29 用户定稿）：名为「仓室」，本质是 MBD2 的通用多方块接口部件（part）。
 *
 * <p><b>兼容范围</b>：本模组全部多方块机器均在本仓室的结构谓词里加入
 * {@link #predicate()}，因此任何一台 COREMOD 多方块机器的机壳/接口位都可以插这一个仓室；
 * 其他模组的多方块结构不在本模组控制范围内。
 *
 * <p><b>数量限制</b>：谓词带 {@code setMaxGlobalLimited(1, 0)}，每台多方块机器最多装 1 个，
 * 装 2 个时结构无法成形；{@code canShare(false)} 同时禁止跨主控共享。
 *
 * <p><b>并行实现</b>：不写 mixin，直接使用 MBD2 原生部件配方修饰器 ——
 * {@code ConfigPartSettings.recipeModifiers()} 中的 {@link RecipeModifier#maxParallel}
 * 设为 {@code ContentModifier.multiplier(4)}。主控 {@code MBDMachine.doModifyRecipe()}
 * 会通过 {@code IMultiController.getMaxParallel()} 汇总所有部件的并行倍率，再调用
 * {@code MBDRecipe.accurateParallel(..., 4, false)}：按输入实际存量自动放大到最多 4 路
 * （4 倍原料消耗、4 倍产物、工时不变；原料不足时按可用量降到 2~3 路或 1 路）。
 *
 * <p><b>外观</b>：5N 复合合金机壳基底 + 正面四路并行玻璃视窗；主控 WORKING 时
 * 部件状态切 {@code working}，正面窗口切 8 帧闪烁/扫描动画图集 {@code _front_active}。
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class NHParallelChamber {

    /** 仓室 ID：{@code new_horizoncore:parallel_chamber_4x}。 */
    public static final ResourceLocation ID = rl("parallel_chamber_4x");
    /** 并行倍率。 */
    public static final int PARALLEL = 4;
    /** 每台多方块机器最多装 1 个。 */
    public static final int MAX_PER_MACHINE = 1;
    /** UNBOUND-新视野「设备」页。 */
    private static final ResourceLocation DEVICES_TAB =
            ResourceLocation.fromNamespaceAndPath("unbound", "devices");

    private static TraceabilityPredicate cachedPredicate;

    private NHParallelChamber() {
    }

    private static ResourceLocation rl(String path) {
        return ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, path);
    }

    /**
     * 返回全模组共用的单一结构谓词实例。
     * 同一 {@code TraceabilityPredicate} / {@code PatternPredicate} 对象被各机器的机壳位复用时，
     * MBD2 的全局计数（按 PatternPredicate 对象身份统计）在所有位置共享 → 全结构只允许 1 个仓室。
     */
    public static synchronized TraceabilityPredicate predicate() {
        if (cachedPredicate == null) {
            Block block = BuiltInRegistries.BLOCK.get(ID);
            if (block == Blocks.AIR) {
                throw new IllegalStateException("4倍并行仓室尚未注册: " + ID);
            }
            cachedPredicate = Predicates.blocks(block).setMaxGlobalLimited(MAX_PER_MACHINE, 0);
        }
        return cachedPredicate;
    }

    @SubscribeEvent
    public static void onMachineRegistry(MBDRegistryEvent.Machine event) {
        event.register(definition());
    }

    private static MBDMachineDefinition definition() {
        MachineState rootState = MachineState.baseBuilder()
                .modelRenderer(rl("block/" + ID.getPath()))
                .shape(Shapes.block())
                .lightLevel(0)
                .child("formed", s -> s
                        .modelRenderer(rl("block/" + ID.getPath()))
                        .lightLevel(0))
                .child("working", s -> s
                        .modelRenderer(rl("block/" + ID.getPath() + "_active"))
                        .lightLevel(9))
                .child("waiting", s -> s
                        .modelRenderer(rl("block/" + ID.getPath()))
                        .lightLevel(0))
                .child("suspend", s -> s
                        .modelRenderer(rl("block/" + ID.getPath()))
                        .lightLevel(0))
                .build();

        ConfigMachineSettings settings = ConfigMachineSettings.builder()
                .machineLevel(0)
                .hasUI(false)
                .build();

        RecipeModifier.RecipeModifiers modifiers = new RecipeModifier.RecipeModifiers();
        RecipeModifier parallel = new RecipeModifier();
        // MBD2 的 RecipeModifier.maxParallel 是 public final，仅由 LDLib2 配置器/NBT 反序列化写入；
        // 这里在定义构建期反射注入 4 倍并行倍率（对象尚未发布，无 final 字段可见性问题）。
        try {
            java.lang.reflect.Field field = RecipeModifier.class.getDeclaredField("maxParallel");
            field.setAccessible(true);
            field.set(parallel, ContentModifier.multiplier(PARALLEL));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("无法设置 4 倍并行仓室的 maxParallel", e);
        }
        modifiers.recipeModifiers.add(parallel);

        ConfigPartSettings partSettings = ConfigPartSettings.builder()
                .enable(true)
                .canShare(false)
                .recipeModifiers(modifiers)
                .build();

        return MBDMachineDefinition.builder()
                .id(ID)
                .rootState(rootState)
                .blockProperties(ConfigBlockProperties.builder()
                        .rotationState(RotationState.NON_Y_AXIS)
                        .build())
                .itemProperties(ConfigItemProperties.builder()
                        .creativeTab(new ToggleCreativeTab(DEVICES_TAB))
                        .build())
                .machineSettings(() -> settings)
                .partSettings(() -> partSettings)
                .build();
    }
}
