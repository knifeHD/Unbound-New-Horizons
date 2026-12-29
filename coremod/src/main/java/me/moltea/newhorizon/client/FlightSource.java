package me.moltea.newhorizon.client;

import me.moltea.newhorizon.rocket.LunarFlight;
import me.moltea.newhorizon.rocket.RocketKind;
import net.minecraft.client.Minecraft;

/**
 * 星图 / 飞行 HUD 的统一遥测数据源：
 * <ul>
 *   <li>主世界骑乘中 → {@link RocketFlightSource}（世界火箭实体的同步遥测）；</li>
 *   <li>虚空维度 → {@link VoidFlightSource}（星图存档记录 + 同一套 {@link LunarFlight} 公式现算）。</li>
 * </ul>
 * 两边字段逐项一一对应，切换维度时星图界面/HUD 读到的数值与轨道完全连续（同一枚火箭、同一任务时间轴）。
 */
public interface FlightSource {

    RocketKind kind();

    /** 当前数据源是否仍可显示（主世界=仍骑着该火箭；虚空=在虚空且有快照）。 */
    boolean available(Minecraft mc);

    /** 当前玩家是否可编辑机动节点（主世界=驾驶位；虚空=航程驾驶员）。 */
    boolean canEdit(Minecraft mc);

    /** 星图轨迹 / 节点包使用的实体 id（主世界=实体 id；虚空=冻结时同一实体 id）。 */
    int entityId();

    boolean isDebris();

    LunarFlight.State flightStateForMap();

    int stageMask();

    int throttle();

    boolean autopilot();

    boolean apDone();

    boolean launched();

    int activeStage();

    int tank();

    int fuel();

    double heatK();

    double altM();

    double speedMps();

    double vspeedMps();

    double apoM();

    double periM();

    double toApoS();

    double ecc();

    double inclDeg();

    float pitchDeg();

    float headingDeg();

    double missionT();

    float phaseNow();

    float phaseReq();

    double windowS();

    double impactS();

    double impactKm();

    float accelG();

    float qPa();

    float groundSpeedMps();

    float subLatDeg();

    float subLonDeg();

    float dvS1();

    float dvS2();

    float dvS3();

    /** 指定推进级的剩余推进剂比例 0..1（满箱=1）；未知返回 -1。HUD 分级油量条用。 */
    default float stageFuelFrac(int engineIndex) {
        return -1.0F;
    }

    float dvTotal();

    float twr();

    /** 返回舱降落伞是否已展开（整趟飞行只能开一次）。 */
    boolean chuteDeployed();

    /** 伞衣充气比例 0..1（真空/无大气 = 0）。 */
    double chuteFill();

    /** 热盾累积损伤 0..1（大气再入气动加热；对接组合体更快）。 */
    float shieldDamage();

    /** 对接角色：0=未对接 1=组合体主导方 2=被对接跟随方。 */
    int dockRole();

    /** 是否安装着陆缓冲器（模块；着陆段耗油更少 30%）。 */
    boolean landingGear();

    /** 着陆腿是否已展开（登月火箭手动 [L] / 程序自动；质子号自带着陆腿不参与）。 */
    default boolean gearDeployed() {
        return false;
    }

    /** 紧急逃逸阶段：0=无 1=逃逸弹射中（带逃逸塔） 2=已抛塔仅返回舱。 */
    default int escapeState() {
        return 0;
    }

    /** 逃逸弹射剩余 tick（仅 escapeState=1 时有意义）。 */
    default int escapeTicks() {
        return 0;
    }

    boolean nodeActive();

    double nodeTime();

    float nodeDvP();

    float nodeDvN();

    float nodeDvR();

    float nodeRemaining();

    /** 火箭电量百分比 0..100（未知 = -1）。 */
    default int charge() {
        return -1;
    }

    /** 火箭电量千分比 0..1000（未知 = -1）：HUD 显示一位小数，程序耗电随任务时间平滑变化。 */
    default int chargeFine() {
        return charge() < 0 ? -1 : charge() * 10;
    }

    /** 光伏太阳能板是否展开（仅虚空飞行时有意义）。 */
    default boolean solarOpen() {
        return false;
    }
}
