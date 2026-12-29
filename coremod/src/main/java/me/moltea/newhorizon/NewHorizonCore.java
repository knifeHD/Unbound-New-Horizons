package me.moltea.newhorizon;

import me.moltea.newhorizon.network.NHNetwork;
import me.moltea.newhorizon.registry.NHBlockEntities;
import me.moltea.newhorizon.registry.NHBlocks;
import me.moltea.newhorizon.registry.NhFluidSolidifierRegistry;
import me.moltea.newhorizon.registry.NHCreativeTabs;
import me.moltea.newhorizon.registry.NHEntities;
import me.moltea.newhorizon.registry.NHItems;
import me.moltea.newhorizon.registry.NHMenus;
import me.moltea.newhorizon.registry.NHParticles;
import me.moltea.newhorizon.worldgen.NHWorldgen;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * UNBOUND: New Horizon Core —— 独立附属模组（POC 骨架）。
 *
 * <p>目标：把原本住在 KubeJS 脚本与 unbound jar 补丁里的内容，逐步迁到自己的 modid 下，
 * 使整合包在 unbound / MBD2 等上游大版本更新时的维护成本从「重打别人的 jar」降为
 * 「只修极少数 mixin 断点」。
 *
 * <p>本轮 POC 只验证三件事，不迁任何玩法内容：
 * <ol>
 *   <li>独立 jar 能被 NeoForge 正常加载、注册方块/物品（DeferredRegister 链路通）</li>
 *   <li>能往 unbound 已有的创造页 {@code unbound:devices} 追加条目（跨 mod 集成通）</li>
 *   <li>能订阅 MBD2 的 {@code MBDRegistryEvent.Machine}（本类未见，见 compat.NHMachineHooks）</li>
 * </ol>
 */
@Mod(NewHorizonCore.MODID)
public final class NewHorizonCore {

    /** modid：Minecraft 只允许小写字母、数字、下划线。 */
    public static final String MODID = "new_horizoncore";
    public static final String NAME = "Unbound: New Horizon Core";
    public static final String VERSION = "0.1.0-poc";

    public static final Logger LOG = LoggerFactory.getLogger(NAME);

    public NewHorizonCore(IEventBus modBus) {
        NHBlocks.register(modBus);
        // 基础流体固化机：由 coremod 全量注册并接管（ID 仍为 unbound:fluid_solidifier，老存档兼容）。
        // UNBOUND 侧同 ID 的方块/BE/菜单/物品注册由 UnboundFluidSolidifierSuppressMixin 精准重定向，
        // 能力与旧界面分别由 UnboundSolidifierCapabilitiesCancelMixin / UnboundSolidifierGtScreenCancelMixin 取消。
        NhFluidSolidifierRegistry.register(modBus);
        // 必须在 NHBlocks 之后：方块实体类型要引用已注册的转子方块
        NHBlockEntities.register(modBus);
        // 菜单类型要在方块实体之后（构造器里会查方块实体类型）
        NHMenus.register(modBus);
        NHItems.register(modBus);
        // Mek 化学品（地面大气冷凝器用：CO₂ / Ar / CO）
        me.moltea.newhorizon.registry.NHChemicals.register(modBus);
        NHCreativeTabs.register(modBus);
        NHWorldgen.register(modBus);
        // 2026-12-28：让 Biolith（No Man's Land 等）的 overworld 群系接入 Abyssia layered 上层，
        // 只做幂等维度类型同步，不动存档结构/lower 深渊层/Tectonic 融合地表规则，异常只记日志。
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                me.moltea.newhorizon.worldgen.BiolithOverworldBridge::onServerAboutToStart);
        NHNetwork.register(modBus);
        // 金星活火山：宇航服毒气过滤模块（反射注册到 unbound 宇航服系统，无硬依赖）
        modBus.addListener(me.moltea.newhorizon.compat.VenusSuitModuleBridge::onCommonSetup);
        // 登月火箭实体（玩家登乘后整箭实体化；质子号本轮不动）
        NHEntities.register(modBus);
        // 火箭尾焰粒子（贴图粒子：白热核心/火焰团/烟尘/火星）
        NHParticles.register(modBus);
        // 航线 B 飞行调度：服务端 tick 推进 + /nhflight 测试命令
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(me.moltea.newhorizon.rocket.FlightDirector::onServerTick);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(me.moltea.newhorizon.rocket.FlightCommands::register);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(me.moltea.newhorizon.rocket.LunarRocketCommands::register);
        // 虚空维度框架：/nhvoid 命令 + 服务端逐 tick 钉住虚空观察者
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(me.moltea.newhorizon.rocket.VoidCommands::register);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(me.moltea.newhorizon.rocket.DockComputerCommand::register);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(me.moltea.newhorizon.rocket.VoidService::onServerTick);
        // 2026-12-26：服务器关闭时解除虚空强加载区块并清空静态运行表（否则换服/回单人会被旧状态卡住）
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(me.moltea.newhorizon.rocket.VoidService::onServerStopped);
        // 多人联机共享飞行快照 + 主世界火箭高速碰撞（2026-12-22）
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(me.moltea.newhorizon.rocket.SharedFlightsService::onServerTick);
        // 金星活火山：固定喷发 / 震动 / 高空岩浆弹 / 下沉剧毒烟雾（服务端每秒）
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(me.moltea.newhorizon.rocket.VenusVolcanoService::onServerTick);
        // 入轨 → 自动请求进入虚空（溶解黑屏握手，玩家在驾驶位时触发）
        me.moltea.newhorizon.rocket.FlightBridge.setHandler(me.moltea.newhorizon.rocket.VoidService.bridgeHandler());
        LOG.info("[{}] 构造完成 (modid={}, version={})", NAME, MODID, VERSION);
    }
}
