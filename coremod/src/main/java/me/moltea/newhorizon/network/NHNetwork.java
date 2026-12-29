package me.moltea.newhorizon.network;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * 本模组自定义网络包的注册入口（在 {@code NewHorizonCore} 构造器里挂到 mod 事件总线）。
 */
public final class NHNetwork {

    private NHNetwork() {
    }

    public static void register(IEventBus modBus) {
        modBus.addListener(NHNetwork::onRegisterPayloads);
    }

    private static void onRegisterPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(SetCircuitPayload.TYPE, SetCircuitPayload.STREAM_CODEC, SetCircuitPayload::handle);
        // 航线 B：溶解过渡（服务端 → 客户端）与黑屏回执（客户端 → 服务端）
        registrar.playToClient(DissolvePayload.TYPE, DissolvePayload.STREAM_CODEC, DissolvePayload::handle);
        registrar.playToServer(DissolveAckPayload.TYPE, DissolveAckPayload.STREAM_CODEC, DissolveAckPayload::handle);
        // 节流阀 GUI：服务端快照（含打开标记）与客户端调油门/切目标
        registrar.playToClient(ThrottleStatePayload.TYPE, ThrottleStatePayload.STREAM_CODEC, ThrottleStatePayload::handle);
        registrar.playToServer(SetThrottlePayload.TYPE, SetThrottlePayload.STREAM_CODEC, SetThrottlePayload::handle);
        registrar.playToServer(SelectTargetPayload.TYPE, SelectTargetPayload.STREAM_CODEC, SelectTargetPayload::handle);
        // 登月火箭实体座位操作（1 离开 / 2 面板 / 3 分级 / 4 自动驾驶）
        registrar.playToServer(LunarSeatActionPayload.TYPE, LunarSeatActionPayload.STREAM_CODEC, LunarSeatActionPayload::handle);
        // 登月火箭实体驾驶输入（WASD 俯仰/偏航 + Z/X 油门，每 tick 一次）
        registrar.playToServer(LunarControlPayload.TYPE, LunarControlPayload.STREAM_CODEC, LunarControlPayload::handle);
        // 星图机动节点设置/清除
        registrar.playToServer(LunarNodePayload.TYPE, LunarNodePayload.STREAM_CODEC, LunarNodePayload::handle);
        // 高空地球贴图：客户端请求（C2S）+ 服务端群系采样贴图回包（S2C）
        registrar.playToServer(EarthMapRequestPayload.TYPE, EarthMapRequestPayload.STREAM_CODEC, EarthMapRequestPayload::handle);
        registrar.playToClient(EarthMapPayload.TYPE, EarthMapPayload.STREAM_CODEC, EarthMapPayload::handle);
        // 行星真实种子群系贴图（地球/月球/全部太阳系星球维度）
        registrar.playToClient(PlanetMapPayload.TYPE, PlanetMapPayload.STREAM_CODEC, PlanetMapPayload::handle);
        // 虚空维度框架：星图同构的航程快照（进入/更新/离开虚空时推给三渲二表现层）
        registrar.playToClient(VoidVoyagePayload.TYPE, VoidVoyagePayload.STREAM_CODEC, VoidVoyagePayload::handle);
        // 自动驾驶火箭电脑：按钮/选点操作（C2S）+ 状态回传（S2C）
        registrar.playToServer(LunarComputerPayload.TYPE, LunarComputerPayload.STREAM_CODEC, LunarComputerPayload::handle);
        registrar.playToClient(ComputerStatePayload.TYPE, ComputerStatePayload.STREAM_CODEC, ComputerStatePayload::handle);
        // 多人联机：共享其他玩家飞行器状态（星图位置/轨道、虚空近距渲染、对接提示）
        registrar.playToClient(SharedFlightsPayload.TYPE, SharedFlightsPayload.STREAM_CODEC, SharedFlightsPayload::handle);
        // 虚空太空行走（EVA）开关
        registrar.playToClient(VoidEvaPayload.TYPE, VoidEvaPayload.STREAM_CODEC, VoidEvaPayload::handle);
        // 金星活火山喷发剧烈震动（S2C）
        registrar.playToClient(VenusQuakePayload.TYPE, VenusQuakePayload.STREAM_CODEC, VenusQuakePayload::handle);
    }
}
