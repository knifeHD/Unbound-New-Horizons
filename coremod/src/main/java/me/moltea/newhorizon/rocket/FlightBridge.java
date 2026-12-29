package me.moltea.newhorizon.rocket;

/**
 * 飞行模拟 ↔ 后续「虚空 + 实时渲染的三渲二动画」太空飞行系统的交接接口（用户 2026-12-21 16:08/16:09 要求留口）。
 *
 * <p><b>设计前提（用户定稿）</b>：太空段不是让世界里的实体火箭继续在天上飞，而是把玩家放进虚空，
 * 用<b>实时渲染的三渲二（cel-shading）动画</b>表现一枚「玩家可操作」的火箭，动画的动力学由同一套
 * {@link LunarFlight} 飞行模拟实时驱动。因此本接口遵循两条铁律：</p>
 * <ol>
 *   <li><b>模拟与表现分离</b>：{@link LunarFlight} 是纯 Java 的权威飞行状态（3D 位置/速度、推进剂、任务时间、
 *       姿态、轨道根数、控制输入、分级），既可以被世界实体推进（上升段），也可以被外部动画层每帧推进
 *       （太空段）—— 两条表现层读写的永远是<b>同一份连续轨迹数据</b>，不重置、不另起炉灶；</li>
 *   <li><b>轨迹到太空不能中断</b>：交给动画层时用 {@link LunarRocketEntity#exportFlightState()} 拿快照，
 *       动画层每帧按玩家输入调 {@link LunarFlight#nudgePitch}/{@link LunarFlight#nudgeHeading}/
 *       {@link LunarFlight#step}/{@link LunarFlight#jettison}（或整段 {@link LunarFlight#coastKepler} 解析传播），
 *       结束再 {@link LunarRocketEntity#importFlightState(LunarFlight.State)} 写回；期间世界实体
 *       {@code externalView} 冻结且不渲染（玩家看不见旧的方块世界火箭），但存档里的状态不会被清。</li>
 * </ol>
 *
 * <p>推荐接手流程：</p>
 * <ol>
 *   <li>火箭进入稳定停泊轨道并关机滑行时，实体触发 {@link Handler#onOrbitReady}（每次入轨一次）；</li>
 *   <li>动画系统返回 true 表示接管：把快照 {@code LunarFlight.fromState(state)} 交给动画层每帧推进 + 渲染三渲二火箭，
 *       同时 {@code rocket.enterExternalView()} 让世界实体隐藏/冻结（并可把玩家放入虚空表现层，由动画系统的相机/HUD 接管）；</li>
 *   <li>结束/切换回世界表现时：{@code rocket.exitExternalView(flight.captureState())}，实体从最新状态继续，
 *       星下点 lat/lon、HUD 遥测同步刷新。</li>
 * </ol>
 *
 * <p>未注册 Handler 时（当前阶段）没有接管方：实体自己连续积分到入轨并持续在轨飞行；所在区块卸载/未 tick
 * 期间，重新加载时会按服务器世界时间差沿原数据补算（闭合轨道用解析 Kepler 传播，亚轨道用数值积分）。</p>
 */
public final class FlightBridge {

    private FlightBridge() {
    }

    /** 过场飞行系统适配器（未来虚空 + 实时三渲二动画实现此接口并注册）。 */
    public interface Handler {
        /**
         * 火箭首次进入稳定停泊轨道并关机滑行时回调（每次入轨只触发一次；回到地面/重置后重新计数）。
         *
         * @param rocket 火箭实体（服务端）
         * @param state  此刻的完整飞行状态快照（交给动画层，用 LunarFlight.fromState 恢复后每帧推进）
         * @return true = 动画系统接管（调用方随后自动 rocket.enterExternalView()）；
         *         false = 暂不接管，实体继续正常飞行
         */
        boolean onOrbitReady(LunarRocketEntity rocket, LunarFlight.State state);
    }

    private static volatile Handler handler;

    /** 注册/替换过场飞行适配器（null = 不接管）。 */
    public static void setHandler(Handler h) {
        handler = h;
    }

    public static Handler handler() {
        return handler;
    }

    /** 由实体调用：通知适配器进入稳定轨道（无适配器返回 false）。 */
    static boolean notifyOrbitReady(LunarRocketEntity rocket, LunarFlight.State state) {
        Handler h = handler;
        if (h == null) {
            return false;
        }
        try {
            return h.onOrbitReady(rocket, state);
        } catch (Throwable t) {
            me.moltea.newhorizon.NewHorizonCore.LOG.error("[LunarRocket] FlightBridge 适配器回调异常", t);
            return false;
        }
    }
}
