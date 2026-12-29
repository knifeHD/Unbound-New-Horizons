package me.moltea.newhorizon.rocket;

import java.util.List;
import java.util.UUID;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.network.ComputerStatePayload;
import me.moltea.newhorizon.registry.NHEntities;
import me.moltea.newhorizon.block.ProtonPadArmBlock;
import me.moltea.newhorizon.item.RocketFuelCanisterItem;
import me.moltea.newhorizon.item.TitaniumWrenchItem;
import me.moltea.newhorizon.registry.NHParticles;
import me.moltea.unbound.block.rocket.RocketBlockEntity;
import me.moltea.unbound.rocket.Outfit;
import me.moltea.unbound.rocket.RocketGauges;
import me.moltea.unbound.rocket.RocketSeats;
import me.moltea.unbound.rocket.RocketTier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Containers;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager.ControllerRegistrar;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

/**
 * 火箭实体（当前工作流通用：登月火箭 LUNAR + 质子号 PROTON，型号见 {@link RocketKind}）——
 * 玩家登上装配好的火箭后整箭变成的 1 个实体。
 *
 * <p>规则（用户 2026-12-21 定稿 + {@code lunar_rocket_stages.json} 的 mechanism 字段）：</p>
 * <ul>
 *   <li><b>实体化不可逆</b>：登上即从多方块方块转成实体（{@link LunarRocketMaterializer}），
 *       之后永不回方块 —— 就算落回地面、玩家下船，它仍是一个实体；</li>
 *   <li><b>按型号分级</b>：同步字段 {@code KIND} 决定型号；登月火箭四段（stage1/2/3/tower，0/72/156/179px），
 *       质子号三段（stage1 助推束 / stage2 芯级 / stage3 三级+整流罩，0/0/288px），见 {@link RocketKind}；</li>
 *   <li><b>分级分离</b>：1 个实体拆成 2 个实体 —— 上级（载人/载荷段）继续存在，被抛离段生成
 *       独立的残骸实体（{@link #isDebris()}），带分离冲量；残骸 20 秒（400 tick）后销毁；</li>
 *   <li><b>真实飞行</b>：每 tick 用 {@link LunarFlight}（按型号规格 {@link RocketSpec}：登月 / 质子-M）
 *       做 3D 物理积分（地心引力/推力/大气阻力/逐级耗油），
 *       世界里的 Y 坐标 = 发射台高度 + 真实高度(m) × {@link #BLOCKS_PER_METER}（X/Z 留在发射台上空）；
 *       玩家 W/S 控制俯仰、A/D 控制航向、Z/X 控制油门、空格分级、C 开关自动驾驶（输入由客户端包
 *       {@code LunarControlPayload} 送达）；实时轨道根数 / 撞击预测 / 地月窗口同步给客户端 HUD；</li>
 *   <li><b>损毁 / 爆炸</b>：每 tick 用 {@link RocketDamage} 按 KSP 口径做撞击（触地速度 vs crashTolerance）、
 *       过热（maxTemp）、气动过载（Max-Q）、过载（g 容限）四项判定，任一超限即爆炸解体、乘员殉爆；</li>
 *   <li><b>驾驶员离开即坠落</b>（用户 2026-12-21 补充设定）：驾驶员一离座，火箭立刻关机并从当前世界高度自由落体
 *       （其余乘客留座随箭坠落、坠落中不可登乘）；触地撞击速度超过 crashTolerance（12 m/s）→ 爆炸解体，
 *       否则作为实体落回地面（复位为地面待发，可重新登乘）；在地面离开则不坠落、保持实体。见 {@link #beginAbandonedFall()}；</li>
 *   <li><b>座位</b>：乘客直接骑在实体上（原版 riding），{@link #positionRider} 把乘员放到
 *       {@code RocketSeats} 的舱内眼位（LUNAR 整箭眼位 ±2.0, 169.0, 0.85 px），驾驶位/乘客位顺序同
 *       {@code SeatClient}：第 1 个乘客 = LEFT(0) 驾驶位，第 2 个 = RIGHT(2)。</li>
 * </ul>
 */
public class LunarRocketEntity extends Entity implements GeoEntity {

    private static final EntityDataAccessor<Integer> STAGES =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> FUEL =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.INT);
    /** 燃料种类：0 = 煤油 RP-1，1 = 氢氧燃料（真空比冲 ×1.30）。 */
    private static final EntityDataAccessor<Integer> FUEL_TYPE =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> CHARGE =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.INT);
    /** 电量细分千分比（0..1000）：HUD/程序耗电平滑显示（原版 CHARGE 仍是整数格，兼容 Unbound 方块/充电）。 */
    private static final EntityDataAccessor<Integer> POWER =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> OUTFIT =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> VARIANT =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.INT);
    /** 火箭型号（{@link RocketKind#id}：0=登月火箭、1=质子号）。 */
    private static final EntityDataAccessor<Integer> KIND =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> ENGINE =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DEBRIS =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.BOOLEAN);
    /** 无人坠落中：乘员全部离开后从原高度自由落体（触地按撞击速度爆炸或落地成实体）。 */
    private static final EntityDataAccessor<Boolean> ABANDONED =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.BOOLEAN);

    // ── 飞行遥测（服务端每 tick 写、客户端 KSP 式 HUD 读）─────────────────────
    private static final EntityDataAccessor<Integer> THROTTLE =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> AUTOPILOT =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> TIME_WARP =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> ALT_M =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> SPEED_MPS =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> VSPEED_MPS =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> APO_M =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> PERI_M =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> TO_APO_S =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> PERIOD_S =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> ORBIT_A_M =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> ECC =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> TRUE_ANOM =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> THETA_DEG =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> PITCH =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> HEADING =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DV_S1 =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DV_S2 =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DV_S3 =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DV_TOTAL =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> TWR =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> MISSION_T =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> PHASE_NOW =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> PHASE_REQ =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> WINDOW_S =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> IMPACT_S =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> IMPACT_KM =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> AP_DONE =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> ACTIVE_STAGE =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> ACCEL_G =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> Q_PA =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> INCL_DEG =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> LAUNCHED =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Float> SUB_LAT =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> SUB_LON =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> GND_SPEED =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> EXTERNAL =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.BOOLEAN);
    // 星图用：惯性系位置/速度（FLOAT 精度对地心坐标 6.5e6 m 足够 ~0.5 m，客户端据此重建轨道/预报轨迹）
    private static final EntityDataAccessor<Float> PX_M =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> PY_M =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> PZ_M =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> VX_MS =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> VY_MS =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> VZ_MS =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    // 机动节点同步
    private static final EntityDataAccessor<Boolean> NODE_ACTIVE =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Float> NODE_T =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> NODE_DVP =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> NODE_DVN =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> NODE_DVR =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> NODE_REM =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    // 返回舱降落伞（2026-12-22）：是否已展开（只能一次）+ 伞衣充气比例 0..1
    private static final EntityDataAccessor<Boolean> CHUTE_DEPLOYED =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Float> CHUTE_FILL =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    // 对接状态（2026-12-22 多人 / 质子号）：0=未对接 1=组合体主导(leader) 2=被对接跟随(follower)
    private static final EntityDataAccessor<Integer> DOCK_ROLE =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DOCK_PARTNER_ID =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DOCK_PARTNER_VARIANT =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DOCK_PARTNER_MASK =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.INT);
    /** 热盾累积损伤 0..1（大气再入气动加热；对接组合体 2.2× 更快）。 */
    private static final EntityDataAccessor<Float> SHIELD_DMG =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.FLOAT);
    /** 着陆腿展开状态（登月火箭二级底部旧设计支腿；客户端渲染依据）。 */
    private static final EntityDataAccessor<Boolean> GEAR_DEPLOYED =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.BOOLEAN);
    /** 登月火箭未展开着陆腿硬着陆 → 触地倾倒（倒下，不能再起飞；客户端渲染倾角 90°，随存档保存）。 */
    private static final EntityDataAccessor<Boolean> TOPPLED =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.BOOLEAN);
    /** 当前飞行中心天体 id（星图/HUD 判定轨道中心；实机终端下降在目标维度时不再是 earth）。 */
    private static final EntityDataAccessor<String> CENTER_ID =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.STRING);
    /** 质子号已抛弃着陆级、仅返回舱再入态（2026-12-24）：飞行质量/渲染/伞降按返回舱处理。 */
    private static final EntityDataAccessor<Boolean> CAPSULE_ONLY =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.BOOLEAN);
    /** 质子号已抛弃三级推进级、仅荷载段（着陆器）态（2026-12-24）：渲染 proton_*_landed / 质量按荷载段。 */
    private static final EntityDataAccessor<Boolean> PAYLOAD_ONLY =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.BOOLEAN);
    /** 紧急逃逸状态（2026-12-25）：0=无 1=载着逃逸塔+驾驶舱高速弹射中 2=已抛塔，仅普通驾驶舱。 */
    private static final EntityDataAccessor<Integer> ESCAPE_STATE =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.INT);
    /** 逃逸弹射剩余 tick（5 秒 = 100 tick，仅服务端写、客户端画白烟/倒计时）。 */
    private static final EntityDataAccessor<Integer> ESCAPE_TICKS =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.INT);
    /** 逃逸后分出的特殊箭体残骸（无驾驶舱/无逃逸塔，远离 3 区块后才 20 秒销毁，右键回收部件方块）。 */
    private static final EntityDataAccessor<Boolean> ESCAPE_REMNANT =
            SynchedEntityData.defineId(LunarRocketEntity.class, EntityDataSerializers.BOOLEAN);

    private static final RawAnimation IDLE = RawAnimation.begin().thenLoop("idle");

    /** 被抛离分级的存活时间：20 秒（分离后自动销毁；钛扳手可提前报废回收）。 */
    public static final int DEBRIS_LIFESPAN_TICKS = 20 * 20;
    /** 钛扳手扶正倾倒火箭后的站立宽限：5 秒（100 tick）；期间未展开着陆腿会再次倒下。 */
    public static final int TOPPLE_GRACE_TICKS = 20 * 5;
    /** 紧急逃逸弹射时长：5 秒（100 tick）。 */
    public static final int ESCAPE_EJECT_TICKS = 100;
    /** 逃逸弹射期间保持的高速：径向（向上）速度 m/s。 */
    public static final double ESCAPE_EJECT_SPEED_MPS = 190.0;
    /** 逃逸残骸离开玩家 3 区块（48 格）后才开始 20 秒销毁倒计时。 */
    public static final double ESCAPE_REMNANT_FAR_BLOCKS = 48.0;

    /** 1 格 = 1 m，20 tick = 1 s；残骸用重力 9.80665/400 ≈ 0.0245 格/tick²。 */
    private static final double GRAVITY_BLOCKS_PER_TICK2 = 9.80665 / 400.0;
    private static final double SEA_LEVEL_Y = 63.0;
    private static final double AIR_DENSITY_SEA = 1.225;
    private static final double AIR_SCALE_HEIGHT_M = 8500.0;
    private static final double AMBIENT_K = 288.0;
    private static final double ENGINE_HOT_K = 1500.0;
    private static final double HEAT_RATE_K_PER_TICK = 2.5;
    private static final double COOL_RATE_K_PER_TICK = 1.0;

    /**
     * 火箭自身的损毁阈值：撞击 12 m/s、过热 2200 K、过载 50 g；气动过载（Max-Q）<b>不做解体判定</b>。
     *
     * <p>KSP 原版部件同样不会因动压解体：动压只作为仪表读数与 AP 的 Max-Q 节流桶。曾把上限设为 65 kPa，
     * 结果手动满油门飞到约 2.7 km（q=65.2 kPa）时整箭凭空消失、驾驶员从空中摔下（2026-12-21 用户实报）——
     * 这里把上限放到 1 TPa（实际永不触发），避免"飞着飞着实体没了"。</p>
     */
    public static final RocketDamage.Limits LIMITS = new RocketDamage.Limits(12.0, 2200.0, 1.0E12, 50.0);

    /**
     * 世界投影比例（坐标定位限制，用户 12-20/12-21 约定）：实体是「轨道锚点」——
     * X/Z 固定在发射台（不随星下点高速移动，避免拖区块/出世界边界）；
     * Y 高度按 1 格 = 1000 m 线性压缩：{@code 世界Y = padY + 真实高度(m) × 0.001}，
     * 主世界建筑高度 320、发射台 y≈64~80，所以 200 km 停泊轨道 ≈ +200 格（≤ 318 上限）。
     * 真实轨道/星下点 lat/lon 由 {@link LunarFlight} 的 3D 状态精确计算（同步给 HUD），与视觉位置无关。
     */
    public static final double BLOCKS_PER_METER = 0.001;

    /**
     * 视觉高度映射：真实高度（m）→ 世界格（按游戏手感调参，非现实比例；12-21 22:0x 用户反馈「一级烧三分之一不到 100 格」重标）。
     *
     * <p>双段指数曲线 {@code y = A·(1−e^(−alt/L1)) + B·(1−e^(−alt/L2))}，A=170、L1=360 m、B=130、L2=26 km：</p>
     * <ul>
     *   <li>低空段（L1=360 m）负责起飞助推的「蹿升」视觉：地面斜率 = A/L1 + B/L2 ≈ 0.477 格/m（封顶 &lt;0.5，不放大毫米级抖动）；</li>
     *   <li>高空段（L2=26 km）缓慢爬升到渐近线 300 格，保证 200 km 停泊轨道 ≈ 299 格（≤ WORLD_Y_MAX，不撞顶不变形）。</li>
     * </ul>
     * <p>关键点：100 m→42 格、1 km→164 格、5 km→193 格、14 km（一级 1/3 燃料）→224 格、50 km→281 格、100 km→297 格、200 km→300 格。
     * 物理与 HUD 数字仍是真实米制，这里只影响世界里的显示位置。</p>
     */
    private static final double VIS_A = 170.0;
    private static final double VIS_L1 = 360.0;
    private static final double VIS_B = 470.0;
    private static final double VIS_L2 = 26_000.0;

    public static double altitudeToBlocks(double altM) {
        double a = Math.max(0.0, altM);
        return VIS_A * (1.0 - Math.exp(-a / VIS_L1)) + VIS_B * (1.0 - Math.exp(-a / VIS_L2));
    }

    /** 高度映射的导数 F'(alt)（格/m）：世界速度 = F'(高度) × 真实速度（见 {@link #advanceVisualHorizontal}）。 */
    public static double altitudeToBlocksDerivative(double altM) {
        double a = Math.max(0.0, altM);
        return (VIS_A / VIS_L1) * Math.exp(-a / VIS_L1) + (VIS_B / VIS_L2) * Math.exp(-a / VIS_L2);
    }

    /** 高度映射反函数（格 → 米）：单调平滑，二分求逆（每 tick 至多几次调用，开销可忽略）。 */
    public static double blocksToAltitude(double blocks) {
        if (blocks <= 0.0) {
            return 0.0;
        }
        if (blocks >= VIS_A + VIS_B - 1.0E-3) {
            return 3.0E6;
        }
        double lo = 0.0;
        double hi = 3.0E6;
        for (int i = 0; i < 40; i++) {
            double mid = (lo + hi) * 0.5;
            if (altitudeToBlocks(mid) < blocks) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        return (lo + hi) * 0.5;
    }

    /** 世界 Y 硬上限（200 km 轨道显示高度 = padY + 640，发射台 y≈-59~120 时约 580~760；留足余量）。 */
    public static final double WORLD_Y_MAX = 1100.0;

    // ── 世界水平运动（环绕发射台的有限「轨道环」）──────────────────────────────
    /** 水平活动半径（格，10 个区块内保持加载）：火箭始终在发射台周围该半径的圆环/圆盘内运动，保证下方动态地球始终覆盖。 */
    public static final double RING_R = 160.0;
    /** 上升段视觉水平速度比例（格/s 每 m/s 对地速度）：1 m/s → 0.0012 格/s（最大约 5 格/s 径向漂移）。 */
    public static final double VIS_SCALE_ASCENT = 0.0012;
    /** 入轨后视觉水平速度比例：1 m/s → 0.0045 格/s（7.8 km/s → 35 格/s，绕半径 160 环约 29 s 一圈）。 */
    public static final double VIS_SCALE_ORBIT = 0.0045;

    /** 高度 → 视觉水平速度比例的过渡（60 km → 110 km 由上升比例平滑升到入轨比例）。 */
    public static double groundVisScale(double altM, boolean boundOrbit) {
        double base = VIS_SCALE_ASCENT
                + (VIS_SCALE_ORBIT - VIS_SCALE_ASCENT) * smoothstep01(60_000.0, 110_000.0, Math.max(0.0, altM));
        return boundOrbit ? Math.max(base, VIS_SCALE_ORBIT) : base;
    }

    public static double smoothstep01(double a, double b, double x) {
        double t = Math.max(0.0, Math.min(1.0, (x - a) / (b - a)));
        return t * t * (3.0 - 2.0 * t);
    }

    /** 时间加速档位（KSP 口径：大气内最多 4×，太空可到 100×）。 */
    public static final int[] WARP_STEPS = {1, 2, 4, 10, 50, 100};

    private final AnimatableInstanceCache animatableCache = GeckoLibUtil.createInstanceCache(this);
    /** 货物 + 模块槽（与 RocketBlockEntity 的 19 格一致：0/1 燃料罐、2/3 电池、4..9 挂点、10..18 货舱）。 */
    private final NonNullList<ItemStack> contents = NonNullList.withSize(19, ItemStack.EMPTY);
    private int lifeTicks;
    /** 钛扳手扶正后的站立宽限剩余 tick（仅服务端计时；到期仍未展开着陆腿 → 再次倾倒）。 */
    private int toppleGraceTicks;
    private double heatK = AMBIENT_K;

    /** 飞行动力学状态（真实物理积分，服务端权威；NBT 见 addAdditionalSaveData）。 */
    private LunarFlight flight;
    /** 发射台地面高度（世界 y）：实体 y = padY + 真实高度(m) × BLOCKS_PER_METER。 */
    private double padY;
    private double launchX;
    private double launchZ;
    private boolean padYSet;
    /**
     * 视觉水平位移（格，服务端权威，随 NBT 存档）：按真实对地速度 × F'(高度) 逐 tick 积分。
     * 世界里的实体因此沿真实轨迹（与星图同形、同航向/俯仰）运动，而不是钉在发射台上空只转模型。
     */
    private double visEastBlocks;
    private double visNorthBlocks;
    /** 环绕方向（+1/-1，0=未定）：环上切向运动方向，随 NBT 存档。 */
    private int visRingDir = 0;
    /** 客户端发来的控制输入（俯仰/偏航 -1/0/1），服务端 tick 消费后清零。 */
    private int pendingPitchInput;
    private int pendingYawInput;
    /** 连续轨迹：上一次物理 tick 的服务器游戏时间（区块卸载后按时间差补算）；-1 = 尚未初始化。 */
    private long lastGameTime = -1;
    /** 稳定入轨已通知过 FlightBridge（每次入轨只通知一次）。 */
    private boolean orbitReadyNotified;

    /** 对接搭档实体 UUID（服务端真值；客户端渲染从同步的 DOCK_PARTNER_* 字段读）。 */
    private UUID dockPartnerUuid;

    /** 自动驾驶火箭电脑（安装对应模块后由它接管全部操纵，2026-12-22）。 */
    private final RocketComputer computer = new RocketComputer();

    /** 虚空 EVA 客户端自绘假实体：用真实姿态四元数渲染（仅客户端使用，不参与存档/同步）。 */
    public org.joml.Quaternionf clientVoidQuat;
    private final RocketComputer.Control computerOut = new RocketComputer.Control();
    private int computerSyncTicks;

    /** 客户端渲染用倾角缓存（tick 时由同步 PITCH 推导），渲染器逐帧插值用。 */
    public transient float clientTiltPrev;
    public transient float clientTiltCur;
    /** 客户端地面烟雾：上一 tick 是否在点火喷烟（边沿检测起飞瞬间大烟团）。 */
    private transient boolean smokeFiringPrev;

    /** 渲染器取「本帧插值后的倾角」（0 = 竖直，+ = 机头向飞行方向压低）。 */
    public float tiltForRender(float partialTick) {
        return Mth.lerp(partialTick, this.clientTiltPrev, this.clientTiltCur);
    }
    /** 无人坠落当前竖直速度（格/tick，向下为负；仅服务端用，随 NBT 存档）。 */
    private double fallVy;
    /** 正在执行 {@link #destroy}：期间弹出的乘客不算「离开火箭」，不触发无人坠落。 */
    private boolean destroying;

    public LunarRocketEntity(EntityType<? extends LunarRocketEntity> type, Level level) {
        super(type, level);
        this.noPhysics = false;
        this.setNoGravity(true); // 重力由 LunarFlight 自己积分（按 9.80665 m/s²，不用原版 32 m/s²）
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(STAGES, LunarStageSpec.ALL);
        builder.define(FUEL, 0);
        builder.define(FUEL_TYPE, 0);
        builder.define(CHARGE, 0);
        builder.define(POWER, 0);
        builder.define(OUTFIT, 0);
        builder.define(VARIANT, 0);
        builder.define(KIND, RocketKind.LUNAR.id);
        builder.define(ENGINE, false);
        builder.define(DEBRIS, false);
        builder.define(ABANDONED, false);
        // 遥测
        builder.define(THROTTLE, 0);
        builder.define(AUTOPILOT, false);
        builder.define(TIME_WARP, 0);
        builder.define(ALT_M, 0.0F);
        builder.define(SPEED_MPS, 0.0F);
        builder.define(VSPEED_MPS, 0.0F);
        builder.define(APO_M, (float) LunarFlight.R_EARTH);
        builder.define(PERI_M, (float) LunarFlight.R_EARTH);
        builder.define(TO_APO_S, 0.0F);
        builder.define(PERIOD_S, 0.0F);
        builder.define(ORBIT_A_M, (float) LunarFlight.R_EARTH);
        builder.define(ECC, 0.0F);
        builder.define(TRUE_ANOM, 0.0F);
        builder.define(THETA_DEG, 0.0F);
        builder.define(PITCH, 90.0F);
        builder.define(HEADING, 90.0F);
        builder.define(DV_S1, 0.0F);
        builder.define(DV_S2, 0.0F);
        builder.define(DV_S3, 0.0F);
        builder.define(DV_TOTAL, 0.0F);
        builder.define(TWR, 0.0F);
        builder.define(MISSION_T, 0.0F);
        builder.define(PHASE_NOW, 0.0F);
        builder.define(PHASE_REQ, 0.0F);
        builder.define(WINDOW_S, -1.0F);
        builder.define(IMPACT_S, -1.0F);
        builder.define(IMPACT_KM, 0.0F);
        builder.define(AP_DONE, false);
        builder.define(ACTIVE_STAGE, -1);
        builder.define(ACCEL_G, 0.0F);
        builder.define(Q_PA, 0.0F);
        builder.define(INCL_DEG, 0.0F);
        builder.define(LAUNCHED, false);
        builder.define(SUB_LAT, 0.0F);
        builder.define(SUB_LON, 0.0F);
        builder.define(GND_SPEED, 0.0F);
        builder.define(EXTERNAL, false);
        builder.define(PX_M, 0.0F);
        builder.define(PY_M, 0.0F);
        builder.define(PZ_M, (float) LunarFlight.R_EARTH);
        builder.define(VX_MS, 0.0F);
        builder.define(VY_MS, 0.0F);
        builder.define(VZ_MS, 0.0F);
        builder.define(NODE_ACTIVE, false);
        builder.define(NODE_T, -1.0F);
        builder.define(NODE_DVP, 0.0F);
        builder.define(NODE_DVN, 0.0F);
        builder.define(NODE_DVR, 0.0F);
        builder.define(NODE_REM, 0.0F);
        builder.define(CHUTE_DEPLOYED, false);
        builder.define(CHUTE_FILL, 0.0F);
        builder.define(DOCK_ROLE, 0);
        builder.define(DOCK_PARTNER_ID, -1);
        builder.define(DOCK_PARTNER_VARIANT, 0);
        builder.define(DOCK_PARTNER_MASK, 0);
        builder.define(SHIELD_DMG, 0.0F);
        builder.define(GEAR_DEPLOYED, false);
        builder.define(TOPPLED, false);
        builder.define(CENTER_ID, "earth");
        builder.define(CAPSULE_ONLY, false);
        builder.define(PAYLOAD_ONLY, false);
        builder.define(ESCAPE_STATE, 0);
        builder.define(ESCAPE_TICKS, 0);
        builder.define(ESCAPE_REMNANT, false);
    }

    // ── 同步状态 ────────────────────────────────────────────────────────────

    public int stageMask() {
        return entityData.get(STAGES) & kind().allMask();
    }

    public void setStageMask(int mask) {
        entityData.set(STAGES, mask & kind().allMask());
        refreshDimensions();
    }

    public boolean hasStage(RocketKind.StageDef spec) {
        return spec != null && (stageMask() & spec.bit()) != 0;
    }

    public int fuel() {
        return entityData.get(FUEL);
    }

    public void setFuel(int value) {
        entityData.set(FUEL, Math.max(0, value));
    }

    public int fuelType() {
        return RocketFuel.clampType(entityData.get(FUEL_TYPE));
    }

    /** 设置燃料种类并同步到 flight（不改变推进剂质量；地面 init 会重算线性桶数 Δv 折算）。 */
    public void setFuelType(int type) {
        int t = RocketFuel.clampType(type);
        entityData.set(FUEL_TYPE, t);
        if (flight != null) {
            flight.setFuelType(t);
        }
    }

    /** 虚空写回时同时恢复燃料种类与线性 Δv 折算系数。 */
    public void applyFuelTypeAndScale(int type, double scale) {
        int t = RocketFuel.clampType(type);
        entityData.set(FUEL_TYPE, t);
        if (flight != null) {
            flight.setFuelType(t);
            flight.setDvFuelScale(scale);
            syncTelemetry();
        }
    }

    /** 原版电量格的整数读数（0..chargeCapacity），用于 Unbound 方块存取与外部充电器。 */
    public int charge() {
        return entityData.get(CHARGE);
    }

    public void setCharge(int value) {
        int cap = Math.max(1, chargeCapacity());
        int cells = Math.max(0, Math.min(cap, value));
        entityData.set(CHARGE, cells);
        entityData.set(POWER, (int) Math.round(1000.0 * cells / cap));
    }

    /** 电量千分比 0..1000（平滑显示/耗电；程序耗电按此逐步扣减）。 */
    public int powerPermille() {
        return Math.max(0, Math.min(1000, entityData.get(POWER)));
    }

    public void setPowerPermille(int permille) {
        int p = Math.max(0, Math.min(1000, permille));
        entityData.set(POWER, p);
        int cap = Math.max(1, chargeCapacity());
        int cells = p <= 0 ? 0 : (int) Math.max(1, Math.min(cap, Math.round(p * cap / 1000.0)));
        entityData.set(CHARGE, cells);
    }

    public double chargeFraction() {
        return powerPermille() / 1000.0;
    }

    public void setChargeFraction(double frac) {
        setPowerPermille((int) Math.round(Math.max(0.0, Math.min(1.0, frac)) * 1000.0));
    }

    public int outfitCode() {
        return entityData.get(OUTFIT);
    }

    public void setOutfitCode(int code) {
        entityData.set(OUTFIT, code);
    }

    public Outfit outfit() {
        return Outfit.decode(outfitCode());
    }

    /** 是否安装着陆缓冲器模块（着陆段省油 30%；未安装不再有落地爆炸惩罚）。 */
    public boolean hasLandingGear() {
        Outfit o = outfit();
        return o != null && o.has(me.moltea.unbound.rocket.RocketModule.LANDING_GEAR);
    }

    public int variant() {
        return entityData.get(VARIANT);
    }

    public void setVariant(int variant) {
        entityData.set(VARIANT, Math.max(0, variant));
    }

    /** 火箭型号编号（{@link RocketKind#id}）。 */
    public int kindId() {
        return entityData.get(KIND);
    }

    /** 火箭型号（登月火箭 / 质子号）：决定分级模型、飞行动力学规格、座位布局与 HUD 分级栏。 */
    public RocketKind kind() {
        return RocketKind.of(kindId());
    }

    /** 该型号的飞行物理规格（干重/推进剂/推力/比冲/AP 剖面）。 */
    public RocketSpec spec() {
        return kind().spec;
    }

    public void setKind(int kindId) {
        entityData.set(KIND, Math.max(0, kindId));
        refreshDimensions();
    }

    public boolean engineOn() {
        return entityData.get(ENGINE);
    }

    public void setEngineOn(boolean on) {
        entityData.set(ENGINE, on);
    }

    /** 被抛离的分级残骸（不是完整火箭、不能登乘、20 秒后销毁）。 */
    public boolean isDebris() {
        return entityData.get(DEBRIS);
    }

    public void setDebris(boolean debris) {
        entityData.set(DEBRIS, debris);
    }

    /**
     * 是否还连着驾驶舱段（可驾驶的实体火箭，即载人返回舱/载荷舱仍在位）。
     * 只要还有驾驶舱连着，这枚实体火箭就不参与 20 秒倒计时销毁——玩家离开多久都不会被销毁。
     */
    public boolean hasCockpit() {
        return !isDebris() && !escapeRemnant() && hasStage(kind().cabinStage());
    }

    /** 无驾驶舱的单独脱离火箭（不可驾驶残骸）：20 秒后自动销毁，销毁前可用钛扳手右键报废回收。 */
    public boolean isSalvageable() {
        return !escapeRemnant() && !hasCockpit() && !isRemoved();
    }

    /** 无驾驶舱残骸的报废回收材料：登月=复合材料板，质子号=沉淀硬化型镍基高温合金板(718板)。 */
    public String salvageItemId() {
        return kind() == RocketKind.PROTON ? "alloy_718_plate" : "composite_alloy_plate";
    }

    /** 回收板数量（按被抛离的分级大小：一级 3、二级 2、整流罩/逃逸塔等 1）。 */
    public int salvagePlateCount() {
        int mask = stageMask();
        RocketKind k = kind();
        if ((mask & k.stages()[0].bit()) != 0) {
            return 3;
        }
        if ((mask & k.stages()[1].bit()) != 0) {
            return 2;
        }
        return 1;
    }

    /**
     * 钛扳手右键无驾驶舱残骸：报废回收并掉落对应材料板，然后销毁该残骸实体。
     * 有驾驶舱的可驾驶火箭不允许报废回收（由 {@link #interact} 拦截并提示）。
     */
    public boolean salvageWithWrench(ServerPlayer player) {
        if (this.level().isClientSide || isRemoved() || this.destroying || player == null || !isSalvageable()) {
            return false;
        }
        String itemId = salvageItemId();
        Item item = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("kubejs", itemId));
        if (item == null || item == net.minecraft.world.item.Items.AIR) {
            sendMsg(player, "报废回收失败：未找到材料物品 kubejs:" + itemId);
            return false;
        }
        int count = salvagePlateCount();
        ItemStack drop = new ItemStack(item, count);
        if (this.level() instanceof ServerLevel sl) {
            Containers.dropItemStack(sl, this.getX(), this.getY() + 0.5, this.getZ(), drop);
            sl.sendParticles(ParticleTypes.CRIT, this.getX(), this.getY() + 0.6, this.getZ(), 18, 0.5, 0.4, 0.5, 0.15);
            sl.playSound(null, this.getX(), this.getY(), this.getZ(), SoundEvents.IRON_TRAPDOOR_CLOSE,
                    SoundSource.NEUTRAL, 1.0F, 0.75F);
        }
        sendMsg(player, "已用钛扳手报废回收：" + drop.getHoverName().getString() + " ×" + count);
        NewHorizonCore.LOG.info("[LunarRocket] {} 用钛扳手报废回收 {} 残骸 id={}：{} ×{}（原分级掩码=0x{}）",
                player.getScoreboardName(), kind().zhName, getId(), itemId, count, Integer.toHexString(stageMask()));
        this.discard();
        return true;
    }

    /** 钛扳手右键倾倒的登月火箭：临时扶正 5 秒（期间展开着陆腿 [L] 即安全；否则 5 秒后再次倒下）。 */
    public boolean wrenchUprightRocket(ServerPlayer player) {
        if (this.level().isClientSide || isRemoved() || this.destroying || player == null) {
            return false;
        }
        if (kind() != RocketKind.LUNAR || !this.toppled()) {
            return false;
        }
        ensureFlight();
        this.setToppled(false);
        if (this.flight != null) {
            this.flight.setPitchDeg(90.0);
            this.flight.setExternalGuidance(false);
        }
        this.setThrottle(0);
        this.setAutopilot(false);
        this.setEngineOn(false);
        this.setXRot(0.0F);
        this.toppleGraceTicks = TOPPLE_GRACE_TICKS;
        syncTelemetry();
        if (this.level() instanceof ServerLevel sl) {
            sl.playSound(null, this.getX(), this.getY(), this.getZ(), SoundEvents.PISTON_EXTEND,
                    SoundSource.NEUTRAL, 1.0F, 0.85F);
            sl.sendParticles(ParticleTypes.POOF, this.getX(), this.getY() + 0.4, this.getZ(), 10, 0.5, 0.3, 0.5, 0.02);
        }
        sendMsg(player, "已用钛扳手把火箭扶正——只能立住 5 秒：请尽快展开着陆腿 [L]（5 秒内未展开会再次倒下）");
        NewHorizonCore.LOG.info("[LunarRocket] {} 用钛扳手扶正倾倒火箭 id={}：站立宽限 {} tick（5 秒）",
                player.getScoreboardName(), getId(), toppleGraceTicks);
        return true;
    }

    /** 无人坠落中：驾驶员离开后（无论是否还有乘客），火箭从原高度自由落体（坠落途中不可再登乘）。 */
    public boolean abandoned() {
        return entityData.get(ABANDONED);
    }

    public void setAbandoned(boolean value) {
        entityData.set(ABANDONED, value);
    }

    /** 无人坠落当前竖直速度（格/tick，向下为负）。 */
    public double fallVy() {
        return this.fallVy;
    }

    /** 发动机点火中（残骸不点火）。驱动引擎灯动画、贴图+粒子尾焰（模型尾焰几何已删除）。 */
    public boolean burning() {
        return !isDebris() && engineOn();
    }

    public boolean landed() {
        return this.onGround();
    }

    public int tank() {
        return Math.max(1, outfit().tank(kind().tier));
    }

    /** 指定推进级的剩余推进剂比例（满箱 = 1）；无飞行实例/参数错误返回 -1。 */
    public float stageFuelFrac(int engineIndex) {
        if (this.flight == null || engineIndex < 0 || engineIndex > 2) {
            return -1.0F;
        }
        double cap = kind().spec.stages[engineIndex].propKg();
        return cap > 1.0E-6 ? (float) Math.max(0.0, Math.min(1.0, this.flight.prop(engineIndex) / cap)) : -1.0F;
    }

    public List<ItemStack> contents() {
        return contents;
    }

    public double heatK() {
        return heatK;
    }

    public void setHeatK(double kelvin) {
        this.heatK = Math.max(0.0, kelvin);
    }

    public int lifeTicks() {
        return lifeTicks;
    }

    /** 重置残骸寿命计时（虚空内分出的逃逸残骸创建时清零）。 */
    public void resetLifeTicks() {
        this.lifeTicks = 0;
    }

    /** 当前型号 + 变体的座位布局（null = 无舱内布局）。 */
    private RocketSeats.Layout seatLayout() {
        return RocketSeats.of(kind().tier, variant());
    }

    /** 该火箭可坐的最大人数（型号座位布局席位数 ∩ outfit 座位模块数）。 */
    public int maxSeats() {
        RocketSeats.Layout layout = seatLayout();
        if (layout == null) {
            return 1;
        }
        return Math.max(1, Math.min(layout.capacity(), outfit().seats()));
    }

    /**
     * 该乘客是否坐在驾驶位。
     * 乘客列表顺序固定为「驾驶位在前」：第 1 个乘客 = 驾驶位，座位号由布局 {@code layout.driver} 决定
     * （登月/金星 = LEFT，火星 OREL = MIDDLE）。
     */
    public boolean isDriver(Entity passenger) {
        return passenger != null && this.getPassengers().indexOf(passenger) == 0;
    }

    /**
     * 2026-12-24 用户定稿：质子号玩家登乘后，只要打开节流阀（手操）或程序开始给推力起飞，
     * 发射台四角夹臂立即自动放下（openAround → BE target=1，按 5 tick/档 1 秒折到底）。
     * 只对仍在发射台上、尚未离地（!launched）的质子号生效；夹臂格坐标与结构锚点关系见 ProtonPadArmBlock。
     */
    private void nh$releasePadArmsIfThrottled(boolean compActive) {
        if (kind() != RocketKind.PROTON || this.level().isClientSide || !padArmed) {
            return;
        }
        if (flight == null || flight.launched()) {
            return;
        }
        boolean throttleUp = throttle() > 0 || (compActive && computerOut != null && computerOut.throttle > 0);
        if (!throttleUp) {
            return;
        }
        ProtonPadArmBlock.openAround(this.level(), nh$protonPadAnchor());
    }

    /** 质子号整箭结构锚点（核心格 + coreShift）= 实体发射台基座 (floor(launchX), floor(padY)+24, floor(launchZ))。 */
    private BlockPos nh$protonPadAnchor() {
        return new BlockPos(Mth.floor(launchX), Mth.floor(padY) + 24, Mth.floor(launchZ));
    }

    /** 质子号仍在发射台上且四角夹臂全部夹紧/齐全/朝向正确。 */
    private boolean nh$protonPadArmsReady() {
        return ProtonPadArmBlock.readyState(this.level(), nh$protonPadAnchor()) == 0;
    }

    /** 该实体是否仍处于「由发射台方块实体化、从未起飞离台」的初始发射台状态（夹臂规则只对此生效）。 */
    public boolean onLaunchPad() {
        return this.padArmed;
    }

    // ── 遥控/驾驶输入 ────────────────────────────────────────────────────────

    public int throttle() {
        return entityData.get(THROTTLE);
    }

    public void setThrottle(int percent) {
        entityData.set(THROTTLE, Math.max(0, Math.min(100, percent)));
    }

    /** 自动驾驶（AP：自动重力转弯 + 自动远地点圆化）开/关。 */
    public boolean autopilot() {
        return entityData.get(AUTOPILOT);
    }

    public void setAutopilot(boolean on) {
        entityData.set(AUTOPILOT, on);
    }

    /** 当前时间的快进档位索引（{@link #WARP_STEPS}）。 */
    public int timeWarpIndex() {
        return Math.max(0, Math.min(WARP_STEPS.length - 1, entityData.get(TIME_WARP)));
    }

    public void setTimeWarpIndex(int index) {
        entityData.set(TIME_WARP, Math.max(0, Math.min(WARP_STEPS.length - 1, index)));
    }

    /**
     * 驾驶员控制包（{@code LunarControlPayload} → 服务端）：由客户端每 tick 发一次。
     *
     * @param throttleDelta 本 tick 的油门增量（Z/X 键：±2，约 50%/s）
     * @param pitchInput    -1 = 低头(W)、+1 = 抬头(S)
     * @param yawInput      -1 = 左偏航(A)、+1 = 右偏航(D)
     */
    public void applyControl(ServerPlayer player, int throttleDelta, int pitchInput, int yawInput) {
        if (this.level().isClientSide || player == null || isDebris() || abandoned() || isRemoved()) {
            return;
        }
        if (this.getPassengers().indexOf(player) != 0) {
            return; // 仅驾驶位可操作；乘客没有任何火箭操作权限
        }
        if (isDockedFollower()) {
            return; // 被对接方失去手动操控：由主导方驾驶组合体
        }
        if (hasComputer() && computer.armed) {
            return; // 电脑程序执行中：禁用玩家手动操纵；待机/中断（燃料不足）后可手动操作
        }
        if (throttleDelta != 0) {
            setThrottle(throttle() + Math.max(-10, Math.min(10, throttleDelta)));
        }
        this.pendingPitchInput = Math.max(-1, Math.min(1, pitchInput));
        this.pendingYawInput = Math.max(-1, Math.min(1, yawInput));
    }

    /**
     * 乘员座位操作（客户端按键包 {@code LunarSeatActionPayload} → 服务端调用；对齐原 unbound 座位键 1/2）：
     * <ul>
     *   <li>{@code action == 0}：离开座位（客户端已做三次确认；落点由 {@link #getDismountLocationForPassenger} 找地面）；</li>
     *   <li>{@code action == 1}：仅驾驶员可用 —— 打开旧节流阀/航线面板（保留兼容，HUD 已常驻实时数据）；</li>
     *   <li>{@code action == 2}：仅驾驶员可用 —— 分级分离（抛离下一个分级，等同太空键）；</li>
     *   <li>{@code action == 3}：仅驾驶员可用 —— 开关自动驾驶（AP）。</li>
     * </ul>
     */
    public void acceptSeatAction(ServerPlayer player, int action) {
        if (this.level().isClientSide || player == null || isDebris() || abandoned()) {
            return;
        }
        int index = this.getPassengers().indexOf(player);
        if (index < 0) {
            return;
        }
        // 乘客（非驾驶位）没有操作权限；被对接方除离开/解除对接/交换资源外也不可操作
        if (index != 0 && action != 0) {
            return;
        }
        if (isDockedFollower() && action != 0 && action != 5 && action != 6) {
            return;
        }
        if (action == 0) {
            boolean wasDriver = index == 0;
            // 落地/地面离开前先算好箭体外侧的安全落脚点（stopRiding 内部会把实体还原成方块结构并 discard，
            // 之后再算可能已站在结构里/找不到地面；见 findDismountGround）
            Vec3 safeSpot = (wasDriver && (flight == null || !flight.launched()))
                    ? findDismountGround(player, this.getX(), this.getZ()) : null;
            // 只有驾驶员离开才处理油门（起飞前收油门 / 飞行中立即熄火）；乘客离开不得改变火箭动力
            if (wasDriver && (flight == null || !flight.launched())) {
                setThrottle(0);
            }
            player.stopRiding();
            if (safeSpot != null) {
                player.teleportTo(safeSpot.x, safeSpot.y, safeSpot.z);
                player.setDeltaMovement(Vec3.ZERO);
                player.fallDistance = 0.0F;
            }
            // 双保险：仅驾驶员离开触发无人坠落（乘客离开不得让火箭失控；beginAbandonedFall 自带去重）
            if (wasDriver && !isDebris() && !destroying && !abandoned()) {
                beginAbandonedFall();
            }
            NewHorizonCore.LOG.info(
                    "[LunarRocket] {} 离开座位（id={}）：离开后状态 Y={} padY={} launched={} abandoned={} ext={}",
                    player.getScoreboardName(), this.getId(), fmt(this.getY()), fmt(padY),
                    flight != null && flight.launched(), abandoned(), externalView());
        } else if (action == 1 && index == 0) {
            if (!(hasComputer() && computer.armed)) {
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                        me.moltea.newhorizon.network.ThrottleStatePayload.of(true));
            }
        } else if (action == 2 && index == 0) {
            boolean protonPayloadSep = kind() == RocketKind.PROTON && (stageMask() & 3) == 0
                    && (stageMask() & 4) != 0 && !payloadOnly();
            // 2026-12-24 用户要求：登月火箭玩家也能手动分离一级↔二级、二级↔驾驶舱（返回舱）；
            // 即使电脑程序执行中，手动分级键也立即生效（程序下一步按剩余分级继续）。
            boolean lunarManualSep = kind() == RocketKind.LUNAR
                    && (stageMask() & (RocketKind.LUNAR.stages()[0].bit()
                    | RocketKind.LUNAR.stages()[1].bit()
                    | RocketKind.LUNAR.stages()[3].bit())) != 0;
            boolean compArmed = hasComputer() && computer.armed;
            if (!compArmed || protonPayloadSep || lunarManualSep) {
                int beforeMask = stageMask();
                LunarRocketEntity dropped = jettisonNext();
                if (dropped != null) {
                    NewHorizonCore.LOG.info("[LunarRocket] {} 手动分级：掩码 0x{} → 0x{}（{}）",
                            player.getScoreboardName(), Integer.toHexString(beforeMask),
                            Integer.toHexString(stageMask()), compArmed ? "电脑执行中" : "手动模式");
                    if (compArmed) {
                        sendMsg(player, "手动分离成功：已抛离下一分级（电脑程序按剩余分级继续执行）");
                    }
                }
            }
        } else if (action == 3 && index == 0) {
            if (!(hasComputer() && computer.armed)) {
                setAutopilot(!autopilot());
                NewHorizonCore.LOG.info("[LunarRocket] {} {}自动驾驶", player.getScoreboardName(),
                        autopilot() ? "开启" : "关闭");
            }
        } else if (action == 4 && index == 0) {
            // 返回舱开伞（P 键；任何时候都能开、整趟飞行只能开一次；不受自动驾驶电脑锁定 —— 应急安全装置）
            deployChute(player);
        } else if (action == 5 && index == 0) {
            // 对接 / 解除对接（G 键；仅驾驶位；乘客无权限）
            dockOrUndock(player);
        } else if (action == 6 && index == 0) {
            // 已对接时交换/平衡燃料与电量（T 键；仅驾驶位；乘客无权限）
            transferDockedResources(player);
        } else if (action == 9 && index == 0) {
            // 手动展开着陆腿（L 键；仅登月火箭、仅驾驶位、手动模式；一级抛离后可用）
            deployLandingGear(player);
        } else if (action == 10 && index == 0) {
            // 紧急逃逸（H 键 / HUD 按钮；仅手操 + 逃逸塔未抛弃）
            startEscape(player);
        }
    }

    // ── 对接 / 解除对接 / 燃料电量交换（2026-12-22 多人质子号）─────────────────

    private static void sendMsg(ServerPlayer p, String text) {
        if (p != null) {
            p.sendSystemMessage(net.minecraft.network.chat.Component.literal(text));
        }
    }

    /** 该火箭的驾驶员（乘客列表第 1 位必须是 ServerPlayer）；没有返回 null。 */
    public ServerPlayer driverPlayer() {
        List<Entity> ps = this.getPassengers();
        if (ps.isEmpty() || !(ps.get(0) instanceof ServerPlayer sp)) {
            return null;
        }
        return sp;
    }

    private void notifyRiders(ServerLevel level, String text) {
        for (Entity e : this.getPassengers()) {
            if (e instanceof ServerPlayer sp) {
                sendMsg(sp, text);
            }
        }
    }

    /** 清掉本箭的对接链接与同步的搭档渲染字段（不触碰搭档；解除时由双方各自调用）。 */
    public void clearDockLink() {
        if (!this.level().isClientSide && this.flight != null) {
            this.flight.setDockConfig(false, 0.0);
        }
        this.dockPartnerUuid = null;
        entityData.set(DOCK_ROLE, 0);
        entityData.set(DOCK_PARTNER_ID, -1);
        entityData.set(DOCK_PARTNER_VARIANT, 0);
        entityData.set(DOCK_PARTNER_MASK, 0);
    }

    /**
     * 由虚空航程离开写回实体时恢复对接关系（performLeave 调用）：
     * 实体进入主世界后按 UUID 重新解析搭档实体并恢复组合体物理/渲染。
     */
    public void applyDockFromVoyage(int role, UUID partnerUuid, int partnerVariant, int partnerMask) {
        if (role != 1 && role != 2) {
            clearDockLink();
            return;
        }
        ensureFlight();
        this.dockPartnerUuid = partnerUuid;
        entityData.set(DOCK_ROLE, role);
        entityData.set(DOCK_PARTNER_ID, -1);
        entityData.set(DOCK_PARTNER_VARIANT, partnerVariant);
        entityData.set(DOCK_PARTNER_MASK, partnerMask);
        if (role == 1) {
            this.flight.setDockConfig(true, 0.0); // 搭档实体解析后每 tick 重新填质量
        }
    }

    /** 尝试对接（附近满足全部条件的其他飞行器）或解除对接。仅驾驶位调用。 */
    public void dockOrUndock(ServerPlayer player) {
        if (this.level().isClientSide || isDebris() || abandoned() || isRemoved()) {
            return;
        }
        ensureFlight();
        flight.setAtmosphere(PlanetAtmosphere.byDimensionId(this.level().dimension().location().toString()));
        if (isDocked()) {
            undock(player, "驾驶员解除对接");
            return;
        }
        // 2026-12-23 用户定稿：对接只能在虚空维度进行（进入星球维度前必须解除对接）
        if (!VoidDimension.isVoid(this.level())) {
            sendMsg(player, "对接只能在虚空维度进行（必须在进入星球维度前解除对接）");
            return;
        }
        if (!hasDockingPort()) {
            sendMsg(player, "登月火箭没有对接口，不能对接（只有质子号火星/金星载荷有对接口）");
            return;
        }
        if (!flight.launched()) {
            sendMsg(player, "火箭尚未离地/升空，不能对接");
            return;
        }
        LunarRocketEntity bestOk = null;
        Docking.Check bestOkCheck = null;
        Docking.Check bestFail = null;
        LunarRocketEntity bestFailOther = null;
        Docking.Check fallbackFail = null;
        LunarRocketEntity fallbackOther = null;
        for (Entity e : ((ServerLevel) this.level()).getAllEntities()) {
            if (!(e instanceof LunarRocketEntity o) || o == this || o.isRemoved() || o.isDebris()
                    || o.abandoned() || o.externalView() || o.isDocked() || !o.sharingCandidate()) {
                continue;
            }
            o.ensureFlight();
            Docking.Check c = Docking.check(flight.captureState(), kind(), stageMask(),
                    o.exportFlightState(), o.kind(), o.stageMask());
            if (c.ok()) {
                if (bestOk == null || c.distanceM() < bestOkCheck.distanceM()) {
                    bestOk = o;
                    bestOkCheck = c;
                }
            } else if (o.kind() == RocketKind.PROTON) {
                if (bestFail == null || c.distanceM() < bestFail.distanceM()) {
                    bestFail = c;
                    bestFailOther = o;
                }
            } else if (fallbackFail == null || c.distanceM() < fallbackFail.distanceM()) {
                fallbackFail = c;
                fallbackOther = o;
            }
        }
        if (bestFail == null) {
            bestFail = fallbackFail;
            bestFailOther = fallbackOther;
        }
        if (bestOk == null) {
            if (bestFail != null) {
                sendMsg(player, "无法对接（" + bestFailOther.kind().zhName + "）：" + bestFail.reason());
            } else {
                sendMsg(player, "附近没有可对接的质子号飞行器（需距离≤80m、相对速度≤3m/s、速度平行、姿态对齐）");
            }
            return;
        }
        dockWith(bestOk, player, bestOkCheck);
    }

    /** 建立对接：调用方(this)为组合体主导方(leader)，other 为被对接跟随方(follower)。 */
    public boolean dockWith(LunarRocketEntity other, ServerPlayer by, Docking.Check check) {
        if (this.level().isClientSide || other == null || other == this || other.level() != this.level()
                || other.isRemoved() || this.isDocked() || other.isDocked()) {
            return false;
        }
        if (!hasDockingPort() || !other.hasDockingPort()) {
            sendMsg(by, "对接失败：双方都必须是带对接口的质子号");
            return false;
        }
        ensureFlight();
        other.ensureFlight();
        // 二次校验（防止请求期间状态变化）
        Docking.Check c2 = Docking.check(flight.captureState(), kind(), stageMask(),
                other.exportFlightState(), other.kind(), other.stageMask());
        if (!c2.ok()) {
            sendMsg(by, "对接失败：" + c2.reason());
            return false;
        }
        this.dockPartnerUuid = other.getUUID();
        other.dockPartnerUuid = this.getUUID();
        entityData.set(DOCK_ROLE, 1);
        entityData.set(DOCK_PARTNER_ID, other.getId());
        entityData.set(DOCK_PARTNER_VARIANT, other.variant());
        entityData.set(DOCK_PARTNER_MASK, other.stageMask());
        other.entityData.set(DOCK_ROLE, 2);
        other.entityData.set(DOCK_PARTNER_ID, this.getId());
        other.entityData.set(DOCK_PARTNER_VARIANT, this.variant());
        other.entityData.set(DOCK_PARTNER_MASK, this.stageMask());
        this.flight.setDockConfig(true, other.flightTotalMassKg());
        other.setThrottle(0);
        other.setAutopilot(false);
        other.pendingPitchInput = 0;
        other.pendingYawInput = 0;
        other.computer.armed = false;
        other.computer.phase = 0;
        other.computer.armed = false;
        other.computer.phase = 0;
        other.syncDockedFromLeader(this);
        syncTelemetry();
        other.syncTelemetry();
        String s = "对接成功（质子号 · 平行伴飞锁定）：" + (check == null ? "" : check.reason())
                + " ｜ [G] 解除对接 · [T] 交换燃料/电量；被对接方失去手动操控，由主导方驾驶组合体";
        notifyRiders((ServerLevel) this.level(), s);
        other.notifyRiders((ServerLevel) other.level(), s);
        NewHorizonCore.LOG.info("[Docking] 对接成功：leader id={}（{}） + follower id={}（{}），{}",
                this.getId(), kind().zhName, other.getId(), other.kind().zhName, check == null ? "" : check.reason());
        return true;
    }

    /** 解除对接（任一驾驶员可触发）；双方各自恢复独立飞行。 */
    public void undock(ServerPlayer by, String reason) {
        if (this.level().isClientSide) {
            return;
        }
        if (!isDocked()) {
            if (by != null) {
                sendMsg(by, "当前未对接");
            }
            return;
        }
        LunarRocketEntity partner = dockPartnerEntity();
        LunarRocketEntity leader = isDockedLeader() ? this : partner;
        LunarRocketEntity follower = isDockedLeader() ? partner : this;
        if (leader != null) {
            leader.clearDockLink();
        }
        if (follower != null && follower != leader) {
            follower.clearDockLink();
            if (follower.level() instanceof ServerLevel sl) {
                if (follower.flight != null) {
                    // 分开 20 m（惯性系横向）并错开世界视觉横向，避免两箭实体完全重合
                    follower.flight.nudgePosition(20.0, 0.0, 0.0);
                }
                follower.visEastBlocks += 4.0;
                follower.applyFlightWorldPos();
                follower.syncTelemetry();
                follower.notifyRiders(sl, "已解除对接（" + reason + "）");
            }
        }
        if (leader != null) {
            leader.pendingPitchInput = 0;
            leader.pendingYawInput = 0;
            leader.syncTelemetry();
            if (leader.level() instanceof ServerLevel sl) {
                leader.notifyRiders(sl, "已解除对接（" + reason + "）");
            }
        }
        NewHorizonCore.LOG.info("[Docking] 解除对接：id={}（{}） / id={}（{}）：{}",
                getId(), kind().zhName, partner == null ? -1 : partner.getId(),
                partner == null ? "-" : partner.kind().zhName, reason);
    }

    /** 对接状态下交换/平衡燃料与电量（T 键）。仅驾驶位可调用（acceptSeatAction 已校验 index==0）。 */
    public void transferDockedResources(ServerPlayer player) {
        if (this.level().isClientSide || player == null) {
            return;
        }
        if (!isDocked()) {
            sendMsg(player, "尚未对接：无法交换燃料/电量（需先平稳定位对接）");
            return;
        }
        ensureFlight();
        LunarRocketEntity partner = dockPartnerEntity();
        if (partner == null || partner.isRemoved()) {
            sendMsg(player, "对接对象已不存在，已解除对接");
            clearDockLink();
            return;
        }
        partner.ensureFlight();
        LunarRocketEntity leader = isDockedLeader() ? this : partner;
        LunarRocketEntity follower = isDockedLeader() ? partner : this;
        double[] fuel = leader.fuelType() == follower.fuelType()
                ? Docking.balanceFuel(leader.flight, leader.stageMask(), follower.flight, follower.stageMask()) : null;
        if (fuel != null) {
            leader.flight.setDvFuelScale(1.0);
            follower.flight.setDvFuelScale(1.0);
        }
        if (fuel != null) {
            leader.flight.setDvFuelScale(1.0);
            follower.flight.setDvFuelScale(1.0);
        }
        int capL = leader.chargeCapacity();
        int capF = follower.chargeCapacity();
        int totalCharge = Math.max(0, leader.charge()) + Math.max(0, follower.charge());
        int newL = Math.min(capL, (int) Math.round(totalCharge * (double) capL / Math.max(1, capL + capF)));
        int newF = Math.max(0, Math.min(capF, totalCharge - newL));
        if (newF < capF && newL < capL && newL + newF < totalCharge) {
            newL = Math.min(capL, totalCharge - newF);
        }
        leader.setCharge(newL);
        follower.setCharge(newF);
        leader.flight.setDockConfig(true, follower.flight.totalMassKg(follower.stageMask()));
        leader.setFuel((int) Math.round(leader.flight.fuelFraction(leader.stageMask()) * leader.tank()));
        follower.setFuel((int) Math.round(follower.flight.fuelFraction(follower.stageMask()) * follower.tank()));
        leader.syncTelemetry();
        follower.syncTelemetry();
        String fuelMsg = fuel == null
                ? (leader.fuelType() != follower.fuelType() ? "推进剂种类不同（煤油/氢氧燃料），不可混合转移" : "推进剂：无可转移量")
                : String.format(java.util.Locale.ROOT, "推进剂已平衡：%.1f t ↔ %.1f t（合计 %.1f t 守恒）",
                fuel[2] / 1000.0, fuel[3] / 1000.0, (fuel[0] + fuel[1]) / 1000.0);
        String chgMsg = String.format(java.util.Locale.ROOT, "电量已平衡：%d/%d ↔ %d/%d", newL, capL, newF, capF);
        String full = "对接交换完成 — " + fuelMsg + "；" + chgMsg;
        leader.notifyRiders((ServerLevel) leader.level(), full);
        follower.notifyRiders((ServerLevel) follower.level(), full);
        NewHorizonCore.LOG.info("[Docking] id={} 与 id={} 交换燃料/电量：{}", leader.getId(), follower.getId(), full);
    }

    /** follower：每 tick 从 leader 同步运动学/世界位置/遥测（自身推进剂与伞状态保留）。 */
    void syncDockedFromLeader(LunarRocketEntity leader) {
        if (leader == null || leader.isRemoved()) {
            return;
        }
        ensureFlight();
        leader.ensureFlight();
        this.flight.syncKinematicsFrom(leader.flight);
        this.padY = leader.padY;
        this.padYSet = leader.padYSet;
        this.launchX = leader.launchX;
        this.launchZ = leader.launchZ;
        this.visEastBlocks = leader.visEastBlocks;
        this.visNorthBlocks = leader.visNorthBlocks;
        this.visRingDir = leader.visRingDir;
        this.lastGameTime = leader.lastGameTime;
        this.heatK = leader.heatK;
        this.setPos(leader.getX(), leader.getY(), leader.getZ());
        this.setXRot(leader.getXRot());
        this.setYRot(leader.getYRot());
        this.setDeltaMovement(leader.getDeltaMovement());
        this.setEngineOn(false);
        this.setThrottle(0);
        this.setAutopilot(false);
        entityData.set(DOCK_PARTNER_ID, leader.getId());
        entityData.set(DOCK_PARTNER_VARIANT, leader.variant());
        entityData.set(DOCK_PARTNER_MASK, leader.stageMask());
        this.setFuel((int) Math.round(this.flight.fuelFraction(this.stageMask()) * this.tank()));
        syncTelemetry();
    }

    /** follower 的服务端 tick：不推进物理，只同步 leader 的状态。 */
    private void tickDockedFollower() {
        LunarRocketEntity leader = dockPartnerEntity();
        if (leader == null || leader.isRemoved() || !leader.isDockedLeader()) {
            clearDockLink();
            return;
        }
        syncDockedFromLeader(leader);
    }

    /** leader 的 tick 开头：解析搭档、刷新组合体质量与同步的搭档渲染信息。 */
    private void tickDockedLeader() {
        LunarRocketEntity follower = dockPartnerEntity();
        if (follower == null || follower.isRemoved() || !follower.isDockedFollower()) {
            clearDockLink();
            return;
        }
        follower.ensureFlight();
        this.flight.setDockConfig(true, follower.flightTotalMassKg());
        entityData.set(DOCK_PARTNER_ID, follower.getId());
        entityData.set(DOCK_PARTNER_VARIANT, follower.variant());
        entityData.set(DOCK_PARTNER_MASK, follower.stageMask());
    }


    /**
     * 展开返回舱降落伞（一次性）：任何时候都可以触发；真空/无大气/高空稀薄不会产生阻力，
     * 只有进入有大气星球且动压足够时才充气减速；剩余分级/推进剂越多质量越大减速越慢，只剩返回舱本体最快。
     */
    public boolean deployChute(ServerPlayer player) {
        if (this.level().isClientSide || player == null || isDebris() || abandoned() || isRemoved()) {
            return false;
        }
        if (this.getPassengers().indexOf(player) != 0 || isDockedFollower()) {
            return false;
        }
        ensureFlight();
        flight.setAtmosphere(PlanetAtmosphere.byDimensionId(this.level().dimension().location().toString()));
        if (!flight.deployChute()) {
            player.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                    "返回舱降落伞：已经用过（整趟飞行只能开一次）"));
            return false;
        }
        syncTelemetry();
        PlanetAtmosphere atmo = flight.atmosphere();
        double alt = Math.max(0.0, flight.altitude());
        double rho = atmo.density(alt);
        String msg;
        if (!atmo.hasAtmosphere()) {
            msg = "返回舱降落伞已展开——" + atmo.zhName() + "无大气，伞衣无法充气，不会减速（" + atmo.note() + "）";
        } else if (rho <= 1.0E-6) {
            msg = String.format("返回舱降落伞已展开——当前高度 %.0f km 空气太稀薄，进入大气后自动充气（%s）",
                    alt / 1000.0, atmo.zhName());
        } else {
            msg = String.format("返回舱降落伞已展开——%s：%s；当前最大减速 ≈%.1f m/s²（整趟只能用一次）",
                    atmo.zhName(), atmo.note(), flight.chutePeakDecel(stageMask()));
        }
        player.sendSystemMessage(net.minecraft.network.chat.Component.literal(msg));
        NewHorizonCore.LOG.info("[LunarRocket] 驾驶员 {} 展开返回舱降落伞：{}", player.getScoreboardName(), msg);
        return true;
    }

    /**
     * 手动展开着陆腿（L 键，仅驾驶位，仅登月火箭；手动操作模式）：
     * 必须已经抛离一级、开始二级飞行（二级仍在位，着陆腿装在二级底部）；电脑程序执行中由程序自动控制，禁止抢操作。
     */
    public boolean deployLandingGear(ServerPlayer player) {
        if (this.level().isClientSide || player == null || isDebris() || abandoned() || isRemoved()) {
            return false;
        }
        if (this.getPassengers().indexOf(player) != 0 || isDockedFollower()) {
            return false;
        }
        if (kind() != RocketKind.LUNAR) {
            sendMsg(player, "质子号自带着陆腿，无需手动展开");
            return false;
        }
        if (hasComputer() && computer.armed) {
            sendMsg(player, "电脑程序执行中：着陆腿由程序在下降阶段自动展开（待机/退回手动后再按 L）");
            return false;
        }
        ensureFlight();
        int mask = stageMask();
        if ((mask & RocketKind.LUNAR.stages()[0].bit()) != 0) {
            sendMsg(player, "一级尚未分离：先抛离一级、进入二级飞行后才能展开着陆腿");
            return false;
        }
        if ((mask & RocketKind.LUNAR.stages()[1].bit()) == 0) {
            sendMsg(player, "二级已分离：着陆腿随二级一起抛离，无法展开");
            return false;
        }
        if (flight.gearDeployed()) {
            sendMsg(player, "着陆腿已经展开");
            return true;
        }
        flight.deployLandingGear();
        syncTelemetry();
        sendMsg(player, "着陆腿已展开：着陆时提供支撑（无腿硬着陆会倾倒）");
        if (this.level() instanceof ServerLevel sl) {
            sl.playSound(null, this.getX(), this.getY(), this.getZ(), net.minecraft.sounds.SoundEvents.PISTON_EXTEND,
                    net.minecraft.sounds.SoundSource.NEUTRAL, 1.0F, 0.8F);
        }
        NewHorizonCore.LOG.info("[LunarRocket] 驾驶员 {} 手动展开着陆腿（stageMask=0x{}）",
                player.getScoreboardName(), Integer.toHexString(mask));
        return true;
    }

    /**
     * 星图设置/清除机动节点（{@code LunarNodePayload} → 服务端）：仅驾驶位可操作。
     * 节点由 {@link LunarFlight#step} 在到达节点时刻时自动点火执行（半程提前点火、末段收油门烧完剩余 Δv）。
     *
     * @param active   true = 设置/更新节点；false = 清除节点
     * @param nodeTime 节点绝对任务时间（s，与 missionT 同基准；仅 active=true 用）
     * @param dvP      顺行 Δv（m/s）
     * @param dvN      法向 Δv（m/s，+ = 轨道法向 h_hat）
     * @param dvR      径向 Δv（m/s，+ = 天顶/远离地心）
     */
    public void setManeuverNode(ServerPlayer player, boolean active, double nodeTime, double dvP, double dvN, double dvR) {
        if (this.level().isClientSide || player == null || isDebris() || abandoned() || isRemoved()) {
            return;
        }
        if (this.getPassengers().indexOf(player) != 0) {
            return; // 仅驾驶位
        }
        ensureFlight();
        if (!active) {
            flight.clearNode();
            NewHorizonCore.LOG.info("[LunarRocket] {} 清除机动节点", player.getScoreboardName());
        } else {
            if (nodeTime < flight.missionTime() + 0.2) {
                return; // 节点时间已过
            }
            flight.setNode(nodeTime, dvP, dvN, dvR);
            NewHorizonCore.LOG.info("[LunarRocket] {} 设置机动节点 T+{}s Δv(P/N/R)={}/{}/{} m/s",
                    player.getScoreboardName(), fmt(nodeTime), fmt(dvP), fmt(dvN), fmt(dvR));
        }
        syncTelemetry();
    }

    // ── 自动驾驶火箭电脑（2026-12-22）──────────────────────────────────────

    /**
     * 自动驾驶火箭电脑等级：-1 = 未安装；0 = LV 级（短途/地月空间，最远月球）；
     * 1 = HV 级（当前所有星球均可计算）。按模块 id 匹配，避免与 unbound 编译期枚举常量耦合。
     */
    public int computerTier() {
        Outfit o = outfit();
        if (o == null) {
            return -1;
        }
        // 2026-12-24 用户定稿：质子号不可安装/使用 LV 级程序电脑，只认 HV 级。
        // 旧存档里若已经带 LV 级电脑，这里直接按「未安装」处理（需换装 HV 级）。
        boolean proton = kind() == RocketKind.PROTON;
        int tier = -1;
        for (int i = 0; i < 6; i++) {
            me.moltea.unbound.rocket.RocketModule m = o.at(i);
            if (m == null) {
                continue;
            }
            String id = m.id();
            if ("autopilot_computer_hv".equals(id)) {
                return RocketComputer.TIER_HV;
            }
            if ("autopilot_computer".equals(id) && !proton) {
                tier = RocketComputer.TIER_LV;
            }
        }
        return tier;
    }

    /** 是否安装了「自动驾驶火箭电脑」模块（LV 或 HV 任一）。 */
    public boolean hasComputer() {
        return computerTier() >= 0;
    }

    public RocketComputer computer() {
        return computer;
    }

    public RocketComputer copyComputer() {
        return computer.copy();
    }

    public void copyComputerFrom(RocketComputer src) {
        computer.copyFrom(src);
        syncComputerMeta();
    }

    /** 把本枚火箭的型号/变体写进电脑状态（火星载荷禁止程序去金星等规则要用）。 */
    private void syncComputerMeta() {
        if (computer != null) {
            computer.rocketKindId = kind().idName;
            computer.rocketVariant = variant();
        }
    }

    /** 质子号火星载荷（variant=0）进入金星大气 → 没做金星防热，燃烧中过热解体；金星载荷/其它为 1.0。 */
    private void updateHeatVulnerability() {
        if (flight == null) {
            return;
        }
        boolean marsToVenus = kind() == RocketKind.PROTON && variant() == 0
                && (flight.centerBody() == CelestialBodies.VENUS
                || this.level().dimension().location().getPath().contains("venus"));
        flight.setHeatVulnerability(marsToVenus ? 250.0 : 1.0);
    }

    /** 当前电量还能支撑程序电脑工作的预计任务秒数（与主世界/虚空耗电同一口径，按实时电量折算）。 */
    private double nh$computerAvailPowerSec() {
        boolean hasBat;
        try {
            hasBat = me.moltea.unbound.rocket.Outfit.decode(outfitCode())
                    .has(me.moltea.unbound.rocket.RocketModule.BATTERY_PACK);
        } catch (Throwable t) {
            hasBat = false;
        }
        double budget = VoidService.powerBudgetBase(kind().idName) * (hasBat ? 1.30 : 1.0);
        return Math.max(0.0, Math.min(1.0, powerPermille() / 1000.0)) * budget;
    }

    /** 把当前剩余电量写入电脑可行性上下文（evaluate/tryArm 的电量拦截用）。 */
    private void refreshComputerPowerContext() {
        if (computer != null) {
            computer.availPowerSec = nh$computerAvailPowerSec();
        }
    }

    /** 电脑按钮/星图选点/坐标输入（服务端执行；仅驾驶位且已安装模块）。 */
    public void handleComputerAction(ServerPlayer player, int action, double lat, double lon, String targetId) {
        if (this.level().isClientSide || player == null || isDebris() || abandoned() || isRemoved()) {
            return;
        }
        if (this.getPassengers().indexOf(player) != 0 || !hasComputer() || isDockedFollower()) {
            return;
        }
        ensureFlight();
        computer.tier = Math.max(RocketComputer.TIER_LV, computerTier());
        syncComputerMeta();
        refreshComputerPowerContext();
        flight.setAtmosphere(PlanetAtmosphere.byDimensionId(this.level().dimension().location().toString()));
        updateHeatVulnerability();
        refreshDockTargetState();
        switch (action) {
            case me.moltea.newhorizon.network.LunarComputerPayload.ACT_ORBIT -> computer.selectMode(RocketComputer.MODE_ORBIT);
            case me.moltea.newhorizon.network.LunarComputerPayload.ACT_COORD -> computer.selectMode(RocketComputer.MODE_COORD);
            case me.moltea.newhorizon.network.LunarComputerPayload.ACT_PLANET -> computer.selectMode(RocketComputer.MODE_PLANET);
            case me.moltea.newhorizon.network.LunarComputerPayload.ACT_RETURN -> computer.selectReturnMode();
            case me.moltea.newhorizon.network.LunarComputerPayload.ACT_DOCK -> {
                if (!computer.selectDockMode()) {
                    player.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                            "自动驾驶电脑：请先按 5 打开星图，点选另一架玩家飞行器作为对接目标"));
                }
            }
            case me.moltea.newhorizon.network.LunarComputerPayload.ACT_TOGGLE_FROM_ORBIT -> computer.toggleFromOrbit();
            case me.moltea.newhorizon.network.LunarComputerPayload.ACT_SET_COORD -> computer.setCoordTarget(lat, lon);
            case me.moltea.newhorizon.network.LunarComputerPayload.ACT_SET_PLANET -> computer.setPlanetTarget(targetId);
            case me.moltea.newhorizon.network.LunarComputerPayload.ACT_SET_DOCK -> {
                try {
                    UUID tu = UUID.fromString(targetId == null ? "" : targetId);
                    LunarRocketEntity te = findComputerDockTargetEntity(tu);
                    String tn = te != null && te.driverPlayer() != null ? te.driverPlayer().getScoreboardName() : null;
                    boolean targetInSpace = false;
                    if (tn == null && player.getServer() != null) {
                        VoidVoyageData.Voyage tv = VoidVoyageData.get(player.getServer()).get(tu);
                        if (tv != null) {
                            targetInSpace = true;
                            net.minecraft.server.level.ServerPlayer tp = player.getServer().getPlayerList().getPlayer(tv.pilot);
                            if (tp != null) {
                                tn = tp.getScoreboardName();
                            }
                        }
                    }
                    if (tn == null) {
                        tn = "玩家飞行器";
                    }
                    computer.selectDockTarget(tu, tn);
                    if (te == null) {
                        player.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                                "自动驾驶电脑：已记录对接目标 " + tn + "，但目标飞行器不在当前世界（需双方同在虚空表现层才能执行）"));
                    } else if (targetInSpace || te.externalView()) {
                        player.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                                "自动驾驶电脑：目标 " + tn + " 正在太空中（虚空表现层）；升空进入虚空后再执行对接程序"));
                    }
                } catch (Throwable ignored) {
                }
            }
            case me.moltea.newhorizon.network.LunarComputerPayload.ACT_STOP -> computer.stop("已停止：待机（按 6 重新执行）");
            case me.moltea.newhorizon.network.LunarComputerPayload.ACT_EXECUTE -> {
                if (computer.armed) {
                    computer.stop("已停止：待机（按 6 重新执行）");
                    setAutopilot(false);
                    setThrottle(0);
                } else {
                    if (powerPermille() <= 0) {
                        computer.stop("电量不足：发射前请先给火箭充电（Unbound 电量槽）");
                        player.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                                "自动驾驶电脑：火箭电量不足（0%），无法执行程序；请先给火箭充电（或加装电池模块/太阳能板）"));
                        syncComputerToClient(player);
                        return;
                    }
                    computer.evaluate(flight, kind().spec, stageMask());
                    if (!computer.tryArm(flight, kind().spec, stageMask())) {
                        player.sendSystemMessage(net.minecraft.network.chat.Component.literal("自动驾驶电脑：" + computer.statusMsg));
                    } else {
                        player.sendSystemMessage(net.minecraft.network.chat.Component.literal("自动驾驶电脑：开始执行 → " + computer.modeName()));
                    }
                }
            }
            default -> {
            }
        }
        if (!computer.armed) {
            refreshDockTargetState();
            refreshComputerPowerContext();
            computer.evaluate(flight, kind().spec, stageMask());
        }
        syncComputerToClient(player);
    }

    private void syncComputerToClient(ServerPlayer player) {
        if (player == null) {
            return;
        }
        computer.tier = Math.max(RocketComputer.TIER_LV, computerTier());
        refreshDockTargetState();
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, new ComputerStatePayload(
                this.getId(), hasComputer(), computer.mode, computer.fromOrbit, computer.targetLat,
                computer.targetLon, computer.targetId, computer.armed, computer.statusCode, computer.statusMsg,
                computer.tier, computer.dockTargetName == null ? "" : computer.dockTargetName));
    }

    /** 查找对接程序目标实体（同维度、同 UUID）；找不到/已对接返回 null。 */
    private LunarRocketEntity findComputerDockTargetEntity(UUID targetUuid) {
        if (targetUuid == null || this.level() == null) {
            return null;
        }
        for (Entity e : ((ServerLevel) this.level()).getAllEntities()) {
            if (e instanceof LunarRocketEntity t && t != this && !t.isRemoved() && !t.isDebris()
                    && targetUuid.equals(t.getUUID())) {
                return t;
            }
        }
        return null;
    }

    /** 刷新对接程序的目标实时状态（主世界同维度实体；不在线/已对接置 null）。 */
    private void refreshDockTargetState() {
        if (computer.dockTargetRocketId == null) {
            computer.dockTargetState = null;
            return;
        }
        LunarRocketEntity t = findComputerDockTargetEntity(computer.dockTargetRocketId);
        if (t == null || t.isDocked() || t.abandoned() || t.externalView()) {
            computer.dockTargetState = null;
            return;
        }
        t.ensureFlight();
        t.flight.setAtmosphere(PlanetAtmosphere.byDimensionId(t.level().dimension().location().toString()));
        computer.dockTargetState = t.exportFlightState();
        computer.dockTargetKind = t.kind();
        computer.dockTargetMask = t.stageMask();
        if (t.driverPlayer() != null) {
            computer.dockTargetName = t.driverPlayer().getScoreboardName();
        }
    }

    /** 电脑对接程序判定可对接后，由本实体作为 leader 执行对接。 */
    private boolean dockWithComputerTarget() {
        LunarRocketEntity t = findComputerDockTargetEntity(computer.dockTargetRocketId);
        if (t == null || isDocked() || t.isDocked()) {
            return false;
        }
        t.ensureFlight();
        Docking.Check c = Docking.check(flight.captureState(), kind(), stageMask(),
                t.exportFlightState(), t.kind(), t.stageMask());
        if (!c.ok()) {
            return false;
        }
        return dockWith(t, driverPlayer(), c);
    }

    /** 电脑因燃料不足中断：立即清外部制导/节点/自动油门，退回玩家手动操作，并即时提示。 */
    private void onComputerFuelInterrupt() {
        if (flight != null) {
            flight.setExternalGuidance(false);
            flight.clearNode();
        }
        setAutopilot(false);
        setThrottle(0);
        pendingPitchInput = 0;
        pendingYawInput = 0;
        String msg = "燃料不足，程序中断！已退回玩家手动操作；加注燃料后电脑恢复可用，但需重新选择程序";
        for (Entity e : getPassengers()) {
            if (e instanceof ServerPlayer sp) {
                sendMsg(sp, msg);
                syncComputerToClient(sp);
            }
        }
        NewHorizonCore.LOG.info("[LunarRocket] 电脑程序因燃料不足中断（id={}）", getId());
    }

    /** 每 tick：装了电脑的乘员（驾驶位）同步一次电脑状态（HUD 读）。 */
    private void syncComputerHeartbeat() {
        if (level().isClientSide) {
            return;
        }
        if (++computerSyncTicks % 2 != 0) {
            return;
        }
        for (Entity e : getPassengers()) {
            if (e instanceof ServerPlayer sp && getPassengers().indexOf(e) == 0) {
                syncComputerToClient(sp);
            }
        }
    }

    /** 把电脑本子步输出落到飞行状态上（油门/姿态/外部制导/节点/自动抛级）。 */
    private void applyComputerOutput(RocketComputer.Control out) {
        if (out.setNode) {
            flight.setNode(out.nodeTime, out.nodeDvP, out.nodeDvN, out.nodeDvR);
        }
        if (out.jettison) {
            jettisonBit(out.jettisonBit);
        }
        if (out.capsuleOnly) {
            enterCapsuleOnly();
        }
        if (out.payloadOnly && kind() == RocketKind.PROTON) {
            enterPayloadOnly();
        }
        flight.setExternalGuidance(out.external);
        if (out.external) {
            if (out.usePitchHeading) {
                flight.setGuidancePitchHeading(out.pitchDeg, out.headingDeg);
            } else if (out.hasDir) {
                flight.setGuidanceDirection(out.dx, out.dy, out.dz);
            }
        }
        setAutopilot(out.autopilot);
        setThrottle(Math.max(0, Math.min(100, out.throttle)));
    }

    // ── 从方块实体初始化 ────────────────────────────────────────────────────

    /** 由 {@link LunarRocketMaterializer} 调用：把装配好的登月火箭核心 BE 的状态迁进实体（登月火箭默认）。 */
    public void initFrom(RocketBlockEntity be) {
        initFrom(be, RocketKind.LUNAR);
    }

    /** 由 {@link LunarRocketMaterializer} 调用：按型号（登月火箭 / 质子号）把装配好的火箭核心 BE 状态迁进实体。 */
    public void initFrom(RocketBlockEntity be, RocketKind kind) {
        RocketKind k = kind == null ? RocketKind.LUNAR : kind;
        setKind(k.id);
        setStageMask(k.allMask());
        setFuel(be.fuel());
        setOutfitCode(be.outfit().encode());
        setVariant(be.variant());
        setCharge(be.charge());
        setEngineOn(false);
        setDebris(false);
        setThrottle(0);
        setAutopilot(false);
        setTimeWarpIndex(0);
        this.contents.clear();
        NonNullList<ItemStack> src = be.contents();
        for (int i = 0; i < Math.min(src.size(), contents.size()); i++) {
            contents.set(i, src.get(i).copy());
        }
        this.lifeTicks = 0;
        this.heatK = AMBIENT_K;
        // 发射台位置与飞行初始状态（实体位置 = 剩余箭体视觉重心，地面基准 padY 为箭底所在平面）
        this.padY = this.getY();
        this.launchX = this.getX();
        this.launchZ = this.getZ();
        this.padYSet = true;
        this.padArmed = (k == RocketKind.PROTON);
        this.setPos(launchX, padY + visualAnchorBlocks(), launchZ);
        this.resetVisualHorizontal();
        double fraction = be.fuel() / (double) Math.max(1, outfit().tank(k.tier));
        Object beObj = (Object) be;
        int ftype = beObj instanceof FuelTypeAccess fta ? fta.nhFuelType() : RocketFuel.KEROSENE;
        entityData.set(FUEL_TYPE, RocketFuel.clampType(ftype));
        this.flight = new LunarFlight(k.spec);
        this.flight.setAtmosphere(PlanetAtmosphere.byDimensionId(this.level().dimension().location().toString()));
        this.flight.setFuelType(RocketFuel.clampType(ftype));
        this.flight.init(fraction);
        entityData.set(GEAR_DEPLOYED, false);
        entityData.set(TOPPLED, false);
        entityData.set(CAPSULE_ONLY, false);
        entityData.set(PAYLOAD_ONLY, false);
        this.orbitReadyNotified = false;
        this.toppleGraceTicks = 0;
        this.pendingPitchInput = 0;
        this.pendingYawInput = 0;
        syncTelemetry();
    }

    /**
     * 进入实机终端下降：从虚空/主世界转场到目标维度上方（月球/火星/水星等 1000 m，金星 3000 m），
     * 保留同一份飞行状态/分级/推进剂/电脑程序，由本实体在真实维度继续积分与制导直至触地。
     * 该高度按当前显示映射放到目标维度上空，世界 Y 不超出维度建筑上限。
     */
    public void applyTerminalLanding(LunarFlight.State state, RocketComputer savedComp, int mask,
                                     double siteX, double siteZ, double groundY,
                                     int throttleIn, boolean autopilotIn, int fuelTypeIn,
                                     double dvScaleIn, int chargeIn) {
        // chargeIn：虚空侧传入的是电量千分比（0..1000），主世界直接按千分比还原，避免整数格量化跳变
        if (this.level().isClientSide) {
            return;
        }
        this.setStageMask(mask);
        this.applyFuelTypeAndScale(fuelTypeIn, dvScaleIn);
        if (chargeIn >= 0) {
            if (chargeIn <= 1000) {
                this.setPowerPermille(chargeIn);
            } else {
                this.setCharge(chargeIn);
            }
        }
        if (savedComp != null) {
            this.copyComputerFrom(savedComp);
            this.computer.tier = Math.max(RocketComputer.TIER_LV, computerTier());
        }
        if (this.computer != null) {
            this.computer.realSurfaceDescent = true;
        }
        syncComputerMeta();
        this.launchX = siteX;
        this.launchZ = siteZ;
        this.padY = groundY;
        this.padYSet = true;
        this.orbitReadyNotified = true; // 终端下降/地球再入期间不再次触发「越过卡门线进入虚空」
        this.terminalLanding = true;
        this.padArmed = false;
        this.returnedFromFlight = state != null && "earth".equalsIgnoreCase(state.centerId());
        this.setAbandoned(false);
        this.setExternalView(false);
        this.lastGameTime = -1;
        this.ensureFlight();
        this.importFlightState(state);
        this.resetVisualHorizontal();
        this.flight.setAtmosphere(PlanetAtmosphere.byDimensionId(this.level().dimension().location().toString()));
        this.flight.setLandingGear(hasLandingGear());
        entityData.set(TOPPLED, false);
        this.toppleGraceTicks = 0;
        entityData.set(GEAR_DEPLOYED, this.flight.gearDeployed());
        updateHeatVulnerability();
        // 目标维度建筑上限 320 格：只压缩「显示高度」映射（物理高度/速度/密度全部保持真实），
        // 地球卡门线 100 km 再入时 100 km→约 220 格显示；月球 1 km / 金星 3 km 仍用原映射（164/221 格）。
        double center = visualAnchorBlocks();
        double maxBlocks = Math.max(8.0, this.level().getMaxBuildHeight() - groundY - center - 2.0);
        double rawBlocks = altitudeToBlocks(this.flight.altitude());
        this.terminalVisualScale = rawBlocks > maxBlocks ? Math.max(0.02, maxBlocks / rawBlocks) : 1.0;
        boolean compOn = hasComputer() && computer.armed && computer.mode != RocketComputer.MODE_DOCK;
        if (compOn && this.flight != null && this.flight.launched()
                && !"earth".equalsIgnoreCase(state == null ? null : state.centerId())) {
            // 2026-12-23：大气星球在虚空里是防热大底迎风滑行、进入维度才点火；刚接手时若还保持着横/倒姿态，
            // 姿态缓慢摆动期间推力被 align 判定锁 0 → 1 km 高度来不及减速直接砸毁（质子号火星/金星/登月同）。
            // 接手瞬间把姿态对到当地天顶（≈动力下降推力方向），第一 tick 就能满推力制动。
            double rr = Math.max(1.0, this.flight.r());
            this.flight.setExternalGuidance(true);
            this.flight.setGuidanceDirection(this.flight.px() / rr, this.flight.py() / rr, this.flight.pz() / rr);
            this.flight.snapAttitudeToGuidance();
            this.flight.setExternalGuidance(false);
        }
        this.setThrottle(compOn ? 0 : Math.max(0, Math.min(100, throttleIn)));
        this.setAutopilot(compOn ? false : autopilotIn);
        this.setEngineOn(this.flight.isEngineBurning());
        this.setDeltaMovement(Vec3.ZERO);
        this.setXRot((float) Mth.clamp(90.0 - this.flight.pitchDeg(), -30.0, 90.0));
        this.setYRot((float) (((this.flight.headingDeg() + 180.0) % 360.0 + 360.0) % 360.0));
        this.applyFlightWorldPos();
        this.syncTelemetry();
        NewHorizonCore.LOG.info("[LunarRocket] 实机终端下降开始：{} id={} @ ({}, {}, {}) H={} m（{}）→ 高度 {} m",
                kind().zhName, getId(), fmt(siteX), fmt(groundY), fmt(siteZ),
                this.level().dimension().location(), compOn ? "电脑自动制导" : "玩家手动减速",
                fmt(this.flight.altitude()));
    }

    /**
     * 终端下降中按实体当前 (x,z) 下方真实方块高度刷新地面参考（每 4 tick 一次）。
     *
     * <p>2026-12-27 修复「地球再入 45 km 变成 3000 km / 返回时间暴涨」：旧实现把「世界方块差 ÷ 压缩比」
     * 经 {@code blocksToAltitude} 反推物理高度。地球卡门线再入时未压缩的 45 km 映射成 556 格、被压到
     * 约 320 格（scale≈0.67）；一旦地面参考差 64 格（超平坦世界地表在 Y=-60，而 pickLandingSite 曾把
     * 地面夹到 4.0），反推得到 375/0.67=560+ 格 → 超过映射上限 640 格，{@code blocksToAltitude} 直接返回
     * 3,000,000 m，45 km 的再入器瞬间被改写成 3000 km 椭圆轨道。现在：</p>
     * <ul>
     *   <li>高空压缩显示阶段（scale &lt; 1）只刷新 padY（地面参考），绝不改写物理高度；</li>
     *   <li>仅在低空未压缩（scale ≈ 1、alt &lt; 30 km）且真实地面更高时，才把抬高量折算成 AGL 下调，
     *       且只降不升、结果必须更小，杜绝放大成畸形轨道。</li>
     * </ul>
     */
    private void terminalTerrainFollow() {
        if (!terminalLanding || flight == null || !flight.launched()) {
            return;
        }
        if (this.level().isClientSide || (!this.returnedFromFlight && this.tickCount % 4 != 0)) {
            return;
        }
        int gx = Mth.floor(this.getX());
        int gz = Mth.floor(this.getZ());
        ServerLevel sl = (ServerLevel) this.level();
        double groundY = sl.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, gx, gz);
        if (Math.abs(groundY - this.padY) <= 0.5) {
            return;
        }
        double scale = terminalVisualScale > 0.001 ? terminalVisualScale : 1.0;
        double alt = flight.altitude();
        if (groundY > this.padY && scale >= 0.999 && alt < 30_000.0) {
            double curBlocks = altitudeToBlocks(alt);
            double newBlocks = curBlocks - (groundY - this.padY);
            double newAlt = newBlocks <= 0.0 ? 0.0 : blocksToAltitude(newBlocks);
            if (Double.isFinite(newAlt) && newAlt < alt) {
                flight.setAltitudeM(newAlt);
            }
        }
        this.padY = groundY;
    }

    private double mainPowerAccum = 0.0;

    /** 主世界程序电脑逐步耗电（与虚空同一电量口径；1 格电量充满可工作 powerBudget/格数 秒）。 */
    private void drainComputerPowerMainWorld(double dt) {
        if (!hasComputer() || computer == null || !computer.armed) {
            return;
        }
        boolean hasBat;
        try {
            hasBat = me.moltea.unbound.rocket.Outfit.decode(outfitCode())
                    .has(me.moltea.unbound.rocket.RocketModule.BATTERY_PACK);
        } catch (Throwable t) {
            hasBat = false;
        }
        double budget = VoidService.powerBudgetBase(kind().idName) * (hasBat ? 1.30 : 1.0);
        double perMilli = budget / 1000.0;
        mainPowerAccum += dt;
        int p = powerPermille();
        boolean changed = false;
        while (mainPowerAccum >= perMilli && p > 0) {
            mainPowerAccum -= perMilli;
            p--;
            changed = true;
        }
        if (changed) {
            setPowerPermille(p);
        }
        if (p <= 0) {
            computer.stop("电量不足，程序中断：请给火箭电量槽充电（或装电池模块）");
            for (Entity pe : getPassengers()) {
                if (pe instanceof ServerPlayer sp) sendMsg(sp, "电量不足，程序中断！");
            }
        }
    }

    /** 兜底：实体从旧存档/命令生成而没有 flight 时，按当前同步燃料与位置建一份。 */
    private void ensureFlight() {
        if (flight != null) {
            return;
        }
        if (!padYSet) {
            this.padY = this.getY() - visualAnchorBlocks();
            this.launchX = this.getX();
            this.launchZ = this.getZ();
            this.padYSet = true;
        }
        double fraction = fuel() / (double) Math.max(1, tank());
        this.flight = new LunarFlight(kind().spec);
        this.flight.setAtmosphere(PlanetAtmosphere.byDimensionId(this.level().dimension().location().toString()));
        this.flight.setFuelType(fuelType());
        // 2026-12-27：缺省重建按当前所在维度对应天体停泊（在火星/金星/月球地表不能再初始化成地球发射台）
        this.flight.initOnBody(CelestialBodies.byPlanetId(this.level().dimension().location().getPath()), fraction);
    }

    /** 当前维度对应的中心天体（overworld/hub → 地球；moon/mars/venus/… → 对应天体）。 */
    private CelestialBodies.Body currentBody() {
        CelestialBodies.Body b = CelestialBodies.byPlanetId(this.level().dimension().location().getPath());
        return b == null ? CelestialBodies.EARTH : b;
    }

    /** 发射台基点（世界坐标）：世界轨迹的环绕中心与地面参考。 */
    public double launchPadX() {
        return launchX;
    }

    public double launchPadZ() {
        return launchZ;
    }

    public double launchPadY() {
        return padY;
    }

    /** 飞行模型（只读；调试/命令用）。 */
    public LunarFlight flight() {
        return flight;
    }

    // ── 世界轨迹（让实体沿真实轨迹飞行，与星图一致） ──────────────────────────

    /**
     * 推进视觉水平位移（世界速度与 HUD 对地速度直接挂钩，用户 12-21 定稿「数据要和实体关联起来」）：
     *
     * <p>把真实对地速度矢量 (东, 北) 乘上视觉比例 {@link #groundVisScale}(高度, 是否闭合轨道) 得到世界平面速度
     * (X=东、-Z=北)。火箭在发射台周围半径 {@link #RING_R} 的圆盘内运动：</p>
     * <ul>
     *   <li>半径未到 RING_R：按世界速度自由漂移（径向向外 + 切向）；</li>
     *   <li>到环半径后：径向分量封顶，全部速度转为沿环切向（入轨后即以 {@link #VIS_SCALE_ORBIT} 绕发射台环行，
     *       只要在轨就一直实时飞行，不会在入轨时冻结）；</li>
     * </ul>
     * <p>因此世界水平速率 = 比例 × HUD 对地速度（比例本身随高度 60→110 km 从 0.0012 平滑升到 0.0045），
     * HUD 速度涨、世界里火箭就真的加速；同时始终留在下方动态地球贴图的覆盖范围内。</p>
     */
    private void advanceVisualHorizontal(double dt) {
        if (flight == null || dt <= 0.0 || !flight.launched()) {
            return;
        }
        double vg = flight.groundSpeedMps();
        if (vg < 1.0E-4) {
            return;
        }
        double alt = flight.altitude();
        LunarFlight.Orbit o = flight.orbit();
        boolean bound = o != null && o.bound && o.periAlt > 0.0;
        double k = groundVisScale(alt, bound);
        // 世界平面速度（wx 东 → world X，wz 南 → world +Z；北向速度取负）
        double hx = k * flight.groundEastSpeedMps();
        double hz = -k * flight.groundNorthSpeedMps();
        advanceByWorldVelocity(hx, hz, dt);
    }

    /**
     * 以世界平面速度 (hx, hz)（格/s，X=东、Z=南）推进环内位置：
     * 半径未到 {@link #RING_R} 时自由沿速度方向漂移；到达环半径即「上环锁定」——
     * 方向 {@link #visRingDir} 一旦定下不再反向，之后始终以当前速率（∝ HUD 对地速度）绕发射台环行。
     */
    private void advanceByWorldVelocity(double hx, double hz, double dt) {
        double hMag = Math.sqrt(hx * hx + hz * hz);
        if (hMag < 1.0E-7 || dt <= 0.0) {
            return;
        }
        double wx = this.visEastBlocks;
        double wz = -this.visNorthBlocks;
        double r = Math.sqrt(wx * wx + wz * wz);
        if (r < 0.75) {
            // 发射台正上方：先沿速度方向离台
            wx += hx * dt;
            wz += hz * dt;
            double nr = Math.sqrt(wx * wx + wz * wz);
            if (nr > RING_R) {
                wx *= RING_R / nr;
                wz *= RING_R / nr;
            }
            this.visEastBlocks = wx;
            this.visNorthBlocks = -wz;
            return;
        }
        double rx = wx / r, rz = wz / r;
        double vr = hx * rx + hz * rz;
        double tx = -rz, tz = rx;
        double vt = hx * tx + hz * tz;
        if (r >= RING_R - 0.05 || r + vr * dt >= RING_R - 0.05) {
            // 上环：方向一次定下（到达时的切向分量符号；纯径向到达则默认 +1），此后永不反向
            if (visRingDir == 0) {
                visRingDir = Math.abs(vt) > 0.02 * hMag ? (vt > 0.0 ? 1 : -1) : 1;
            }
            double newR = r + (RING_R - r) * Math.min(1.0, dt * 2.0);
            double ang = visRingDir * hMag * dt / Math.max(newR, 1.0);
            double c = Math.cos(ang), sn = Math.sin(ang);
            double nrx = rx * c - rz * sn;
            double nrz = rx * sn + rz * c;
            this.visEastBlocks = nrx * newR;
            this.visNorthBlocks = -nrz * newR;
            return;
        }
        // 环内自由漂移
        wx += hx * dt;
        wz += hz * dt;
        double nr = Math.sqrt(wx * wx + wz * wz);
        if (nr > RING_R) {
            wx *= RING_R / nr;
            wz *= RING_R / nr;
        }
        this.visEastBlocks = wx;
        this.visNorthBlocks = -wz;
    }

    /** 闭合轨道补算：沿环按角速度 k·vg/R 直接旋转（不依赖速度矢量方向的缓慢转动）。 */
    private void advanceRingCoast(double dtSeconds, double vg) {
        if (dtSeconds <= 0.0 || vg < 1.0E-4) {
            return;
        }
        double wx = this.visEastBlocks;
        double wz = -this.visNorthBlocks;
        double r = Math.sqrt(wx * wx + wz * wz);
        if (r < 1.0) {
            return;
        }
        double k = VIS_SCALE_ORBIT;
        if (visRingDir == 0) {
            visRingDir = 1;
        }
        double ang = visRingDir * k * vg * dtSeconds / r;
        double c = Math.cos(ang), sn = Math.sin(ang);
        double nrx = (wx * c - wz * sn) * (RING_R / r);
        double nrz = (wx * sn + wz * c) * (RING_R / r);
        this.visEastBlocks = nrx;
        this.visNorthBlocks = -nrz;
    }

    /** 世界 X：发射台 + 东向位移（MC +X = 东）。 */
    public double flightWorldX() {
        return launchX + visEastBlocks;
    }

    /** 世界 Z：发射台 − 北向位移（MC −Z = 北）。 */
    public double flightWorldZ() {
        return launchZ - visNorthBlocks;
    }

    /** 世界 Y：发射台 + 高度映射 + 剩余箭体视觉重心偏移（夹在世界建造限内）。 */
    private double flightWorldY() {
        double blocks = altitudeToBlocks(flight != null ? flight.altitude() : 0.0);
        double wy = padY + visualAnchorBlocks() + blocks * (terminalLanding ? terminalVisualScale : 1.0);
        return Math.max(this.level().getMinBuildHeight() + 1.0, Math.min(WORLD_Y_MAX, wy));
    }

    /** 当前剩余分级栈的视觉重心高度（格）：实体位置以它为锚点，分级分离后自动调整。 */
    public float visualCenterBlocks() {
        return kind().centerBlocks(stageMask());
    }

    /** 是否使用旧「落月构型」整模渲染（登月火箭二级+三级、展开腿/未发射）。与渲染器/Void 同一判定。 */
    private boolean usesLandedModel() {
        return kind() == RocketKind.LUNAR
                && RocketKind.lunarLandedConfig(stageMask(), gearDeployed(), launched());
    }

    /**
     * 实体锚点（世界 Y）应位于真实箭底之上多少格：让「模型最低点」正好落在 padY + 高度显示格数，
     * 而不是锚在整箭坐标系的几何中点（那会让二级/落月构型底部凭空悬空 3.5~4.5 格）。
     *
     * <ul>
     *   <li>分段模型：模型最低点在最低在位分段的 offsetPx（bottomPx），渲染按 (offsetPx − centerPx) 平移；
     *       锚点到底部距离 = (centerPx − bottomPx)/16 = (topPx − bottomPx)/32；</li>
     *   <li>落月整模：模型脚垫底在原始 y=0，渲染再平移 (56 − centerPx)/16；
     *       锚点到底部距离 = (centerPx − 56)/16。</li>
     * </ul>
     */
    /** 质子号仅返回舱模型（proton_*_return）机身可见部分（body 骨，不含折叠伞）中心高度 px：火星 21 / 金星 15。 */
    public float capsuleCenterPx() {
        return variant() == 1 ? 15.0F : 21.0F;
    }

    /** 质子号仅返回舱模型机身-top px（伞衣挂点）：火星 42 / 金星 30。 */
    public float capsuleTopPx() {
        return variant() == 1 ? 30.0F : 42.0F;
    }

    private double visualAnchorBlocks() {
        int mask = stageMask();
        if (kind() == RocketKind.PROTON && capsuleOnly()) {
            // 返回舱模型 raw y 0..42（火星）/ 0..30（金星），渲染时以机身中心为实体原点
            return capsuleCenterPx() / 16.0;
        }
        if (kind() == RocketKind.PROTON && payloadOnly()) {
            return 40.0 / 16.0; // 荷载段（proton_*_landed 80px）中心到底部 40px
        }
        float centerPx = kind().centerPx(mask);
        if (usesLandedModel()) {
            return (centerPx - 56.0F) / 16.0;
        }
        return (kind().topPx(mask) - kind().bottomPx(mask)) / 32.0;
    }

    /** 按当前飞行状态把实体放到世界轨迹位置。 */
    private void applyFlightWorldPos() {
        this.setPos(flightWorldX(), flightWorldY(), flightWorldZ());
    }

    /** 视觉水平位移归零（复位到发射台地面时调用）。 */
    private void resetVisualHorizontal() {
        this.visEastBlocks = 0.0;
        this.visNorthBlocks = 0.0;
        this.visRingDir = 0;
    }

    // ── 座位 / 骑乘 ─────────────────────────────────────────────────────────

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        if (!hasCockpit() || abandoned() || isRemoved()) {
            return false;
        }
        return this.getPassengers().size() < maxSeats();
    }

    /**
     * 第几个乘客对应的 {@code RocketSeats} 座位号。
     * 第 1 个乘客（index 0）固定坐布局的驾驶位 {@code layout.driver}（登月/金星=LEFT，火星 OREL=MIDDLE）；
     * 其余乘客按 {@code layout.allowed} 顺序跳过驾驶位依次落座。
     */
    private int seatIdOf(int passengerIndex) {
        RocketSeats.Layout layout = seatLayout();
        if (layout == null || layout.allowed.length == 0) {
            return RocketSeats.LEFT;
        }
        if (passengerIndex <= 0) {
            return layout.driver;
        }
        int k = passengerIndex - 1;
        for (int seat : layout.allowed) {
            if (seat == layout.driver) {
                continue;
            }
            if (k == 0) {
                return seat;
            }
            k--;
        }
        return layout.driver;
    }

    /**
     * 登月舱内眼位微调（模型像素）：串过三档——0（0.85px 贴面板）、+2 嵌进面板、-2 嵌进椅子；
     * 2026-12-21 20:33 用户反馈"-2 太靠后嵌进椅子，出来点"→ 取中间值 -0.8（净 z≈0.05px，坐在椅子正中）。
     */
    private static final float CABIN_EYE_BACK_PX = -0.8F;

    /**
     * 座位局部眼位（模型像素 {x, y, z}）：y 为从箭底向上的高度、z 为向前；登月火箭含舱内后移微调
     * {@link #CABIN_EYE_BACK_PX}。
     */
    private float[] seatEyeLocal(int passengerIndex) {
        RocketSeats.Layout layout = seatLayout();
        if (layout == null) {
            return null;
        }
        int seat = seatIdOf(passengerIndex);
        // 登月火箭抛掉一级/逃逸塔后（二级+三级仍在）渲染器改画旧落月构型 lunar_rocket_landed，
        // 该模型整体比整箭坐标下移 56px、舱内眼位是 MODEL_LANDED（y=105）而不是整箭的 y=169；
        // 必须按当前实际渲染的模型取眼位，否则相机会悬在返回舱顶外面（第一人称看不到舱内）。
        boolean landedModel = this.kind() == RocketKind.LUNAR
                && RocketKind.lunarLandedConfig(stageMask(), gearDeployed(), launched());
        float[] eye = layout.eye(seat, landedModel ? RocketSeats.MODEL_LANDED : RocketSeats.MODEL_WHOLE);
        if (eye == null) {
            eye = layout.eye(layout.driver, landedModel ? RocketSeats.MODEL_LANDED : RocketSeats.MODEL_WHOLE);
        }
        if (eye == null) {
            eye = layout.eye(seat, 0);
        }
        if (eye == null) {
            return null;
        }
        float[] fixed = eye.clone(); // 不改写 RocketSeats 静态数组
        // 主驾驶固定机位：登月火箭固定在左座 x=+2.0（模型原始左座，不随构型左右跳）；
        // 质子号（火星/金星两载荷）固定在中线 x=-8.0（2026-12-24 模型整体 X 对齐修正后模型轴心 raw x=-8，
        // 与结构核心 2×2 中心/脐带块中心一致）。其余乘客按各自真实座位眼位（登月右座 -2.0、
        // 火星载荷左右座 -2/-14、金星载荷右座 -11），都落在舱内座椅上。
        if (passengerIndex <= 0) {
            fixed[0] = this.kind() == RocketKind.PROTON ? -8.0F : 2.0F;
        }
        // 2026-12-24 统一着陆器三级：质子号三级 = БУЛКА 油箱(y0..113) + 着陆器(dy=113)，
        // 2026-12-24 缩短三级：删油箱上段45px、着陆器下移、底部加引擎；着陆器舱内中心 stack y≈411.5（+25.8）。
        // 整箭装配外观仍用旧舱（385.7）；抛罩后切到新三级/着陆器模型，眼位必须同步。
        float protonLanderDy = 0.0F;
        if (this.kind() == RocketKind.PROTON && !this.landed()
                && this.hasStage(RocketKind.PROTON.stages()[2])) {
            // 通用外观：整流罩在位/抛离后，驾驶舱都在三级着陆器内（stack y≈411.5），不再分维度/整流罩状态
            protonLanderDy = 25.8F;
        }
        float zPix = fixed[2];
        if (this.kind() == RocketKind.LUNAR) {
            zPix += CABIN_EYE_BACK_PX; // 往后靠：坐进座椅而不是悬在仪表台前
        }
        // 位置锚点 = 剩余分级栈视觉重心（旋转支点）：眼位相对重心的高度要减去重心像素。
        // lunar_rocket_landed 模型在渲染时整体平移 +56px（对应整箭坐标），眼位同步加回 56px。
        float centerPx = kind().centerPx(stageMask());
        if (this.kind() == RocketKind.PROTON && this.capsuleOnly()) {
            // 2026-12-27（二次修正）：返回舱模型（body raw x 中心 +8、z 中心 -8、y 0..42/0..30）在渲染时
            // 整体平移到实体原点、以机身几何中心为旋转中心/锚点（不再偏在原点旁边 0.5 格）。
            // 座位眼位也放在模型几何中心 (raw x=8, z=-8 → 本地 0,0)，只保留舱内高度 raw y=14px。
            return new float[]{0.0F, 14.0F - capsuleCenterPx(), 0.0F};
        }
        if (this.kind() == RocketKind.PROTON && this.payloadOnly()) {
            // 仅荷载段（proton_*_landed 模型 raw 中心 (8,40,-8)，渲染时对齐到实体原点）：
            // 眼位取舱体中心 x/z 与对应舱内高度（火星 80px 高中心 55.5，金星 68px 高中心 50.5）。
            float payloadEyeY = this.variant() == 1 ? 50.5F : 55.5F;
            return new float[]{0.0F, payloadEyeY - 40.0F, 0.0F};
        }
        float eyeY = fixed[1] + (landedModel ? 56.0F : 0.0F) + protonLanderDy;
        return new float[]{fixed[0], eyeY - centerPx, zPix};
    }

    /**
     * 眼位相对箭体原点（底部中心）的位移（格）：绕箭体底部原点做刚体旋转 R_y(180 − yaw) · R_x(−tilt)。
     * 与 {@code LunarRocketRenderer} 的整箭旋转、以及（反汇编确认的）GeckoLib/方块模型旋转约定完全一致：
     * 偏航 = 180 − yaw（之前手写成 yaw 本身，只有正东 270° 时凑巧相等，一转弯相机就偏到中间）。
     */
    private static Vec3 rotateEye(float[] eye, float tiltDeg, float yawDeg) {
        double tilt = Math.toRadians(tiltDeg);
        double cosT = Math.cos(tilt);
        double sinT = Math.sin(tilt);
        double eyeY = eye[1] * cosT + eye[2] * sinT;
        double eyeZ = -eye[1] * sinT + eye[2] * cosT;
        double th = Math.toRadians(180.0 - yawDeg);
        double c = Math.cos(th);
        double s = Math.sin(th);
        double ux = -eye[0] / 16.0;
        double uz = eyeZ / 16.0;
        return new Vec3(ux * c + uz * s, eyeY / 16.0, -ux * s + uz * c);
    }

    /**
     * 该座位在本 tick 实体位置/朝向下的世界眼位（服务端把乘客放到座位上、以及 {@code positionRider} 用）。
     */
    public Vec3 seatEyeWorld(int passengerIndex) {
        float[] eye = seatEyeLocal(passengerIndex);
        if (eye == null) {
            return this.position();
        }
        // 姿态倾斜（倾角 = 90° − 俯仰角，与同步字段 PITCH 同一约定）：眼位绕箭体底部原点做同一刚体旋转；
        // 未展开着陆腿倾倒后固定 90° 躺地。
        float tilt = this.toppled() ? 90.0F : Mth.clamp(90.0F - entityData.get(PITCH), -90.0F, 90.0F);
        return this.position().add(rotateEye(eye, tilt, this.getYRot()));
    }

    /**
     * 逐帧插值后的世界眼位（客户端第一人称相机机位）。
     *
     * <p>实体位置取 {@code getPosition(partialTick)}、倾角取 {@code tiltForRender(partialTick)}、偏航取 yaw 插值——
     * 与舱体模型渲染用的是<b>同一份插值</b>，相机与舱内模型严格刚性同步。之前相机跟着乘客实体的骑乘位置走
     * （由 positionRider 每 tick 用未插值的实体位置写入），与模型的插值来源/时序不同，飞行中两者会相差一个
     * tick 的位移并在帧间变化，表现为舱内 20 Hz 上下震动（2026-12-21 用户实报）。</p>
     */
    public Vec3 seatEyeInterpolated(int passengerIndex, float partialTick) {
        float[] eye = seatEyeLocal(passengerIndex);
        if (eye == null) {
            return this.getPosition(partialTick);
        }
        float tilt = tiltForRender(partialTick);
        float yaw = Mth.rotLerp(partialTick, this.yRotO, this.getYRot());
        return this.getPosition(partialTick).add(rotateEye(eye, tilt, yaw));
    }

    @Override
    protected void positionRider(Entity passenger, MoveFunction move) {
        if (!this.hasPassenger(passenger)) {
            return;
        }
        int index = this.getPassengers().indexOf(passenger);
        Vec3 eye = seatEyeWorld(Math.max(0, index));
        // 把乘客实体放到「眼位 − 站立眼高」，这样玩家相机正好在舱内座位眼位
        move.accept(passenger, eye.x, eye.y - passenger.getEyeHeight(), eye.z);
    }

    @Override
    protected void addPassenger(Entity passenger) {
        super.addPassenger(passenger);
        if (passenger instanceof Player player) {
            player.setInvisible(true); // 坐在舱里时不在模型里显示站立的人形（与 unbound 座位一致）
        }
    }

    @Override
    protected void removePassenger(Entity passenger) {
        boolean wasDriver = this.getPassengers().indexOf(passenger) == 0; // 驾驶位 = 乘客列表第 1 位
        super.removePassenger(passenger);
        if (passenger instanceof Player player) {
            player.setInvisible(false);
        }
        // 驾驶员离开 → 火箭立即失控（用户 2026-12-21：只要驾驶员离开就开始下坠；其余乘客原座不动随箭坠落）
        if (!this.level().isClientSide && !isDebris() && !destroying && wasDriver) {
            beginAbandonedFall();
            if (abandoned() && passenger instanceof ServerPlayer sp) {
                sp.displayClientMessage(
                        net.minecraft.network.chat.Component.translatable("gui.new_horizoncore.lunar_leave.abandoned_fall"),
                        true);
            }
        }
    }

    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        Vec3 safe = findDismountGround(passenger, this.getX(), this.getZ());
        if (safe != null) {
            return safe;
        }
        return new Vec3(this.getX(), this.getY() + 0.2, this.getZ());
    }

    /**
     * 2026-12-27 修复「下返回舱直接掉进虚空」：旧实现只从实体 Y 向下扫到 Y=0（for y >= 0），
     * 而本整合包主世界超平坦地表在 Y=-60 → 永远找不到地面，退回到箭体中心上方 0.2 格
     * （正好落在即将还原成方块的火箭结构里），玩家随后失去支撑一直跌到 Y=-97 掉进虚空。
     * 现在：
     * <ul>
     *   <li>用高度图直接取当前列地表（支持负 Y），并一直搜索到世界最低建造高度；</li>
     *   <li>候选点放在离箭体中心 3~4.5 格的外侧（质子号返回舱结构 4×4，±2 格；避免站进即将
     *       还原出来的方块结构里、或站在被替换的位置上）；</li>
     *   <li>要求脚部 2 格空气 + 下方实心非流体 + noCollision。</li>
     * </ul>
     */
    private Vec3 findDismountGround(LivingEntity passenger, double cx, double cz) {
        Level level = this.level();
        int minY = level.getMinBuildHeight() + 1;
        double[][] candidates = {
                {0.0, 4.2}, {0.0, -4.2}, {4.2, 0.0}, {-4.2, 0.0},
                {3.2, 3.2}, {3.2, -3.2}, {-3.2, 3.2}, {-3.2, -3.2},
                {0.0, 3.0}, {3.0, 0.0}, {0.0, -3.0}, {-3.0, 0.0},
        };
        for (double[] c : candidates) {
            double x = cx + c[0];
            double z = cz + c[1];
            int h = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                    Mth.floor(x), Mth.floor(z));
            for (int y = h; y >= minY; y--) {
                BlockPos pos = BlockPos.containing(x, y, z);
                BlockState below = level.getBlockState(pos.below());
                if (below.isAir() || !below.getFluidState().isEmpty()) {
                    continue;
                }
                if (!level.getBlockState(pos).isAir() || !level.getBlockState(pos.above()).isAir()) {
                    continue;
                }
                AABB box = passenger.getDimensions(Pose.STANDING).makeBoundingBox(x, y, z);
                if (level.noCollision(passenger, box)) {
                    return new Vec3(x, y, z);
                }
            }
        }
        return null;
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        // 2026-12-24：钛扳手右键
        //   · 无驾驶舱的单独脱离残骸（不可驾驶实体）→ 报废回收（登月掉复合材料板 / 质子号掉沉淀硬化镍板）；
        //   · 倾倒的登月火箭 → 临时扶正 5 秒（期间展开着陆腿即恢复；否则 5 秒后再次倒下）；
        //   · 有驾驶舱的可驾驶火箭 → 拒绝报废回收（也不能因此误登乘）。
        if (escapeRemnant()) {
            // 紧急逃逸残骸：右键直接回收组成火箭的全部部件方块（不含驾驶舱与逃逸塔）
            if (!this.level().isClientSide && player instanceof ServerPlayer sp) {
                recoverEscapeRemnant(sp);
            }
            return InteractionResult.sidedSuccess(this.level().isClientSide);
        }
        boolean holdingWrench = player.getMainHandItem().getItem() instanceof TitaniumWrenchItem
                || player.getOffhandItem().getItem() instanceof TitaniumWrenchItem;
        if (holdingWrench) {
            if (isSalvageable()) {
                if (!this.level().isClientSide && player instanceof ServerPlayer sp) {
                    salvageWithWrench(sp);
                }
                return InteractionResult.sidedSuccess(this.level().isClientSide);
            }
            if (kind() == RocketKind.LUNAR && this.toppled()) {
                if (!this.level().isClientSide && player instanceof ServerPlayer sp) {
                    wrenchUprightRocket(sp);
                }
                return InteractionResult.sidedSuccess(this.level().isClientSide);
            }
            if (!this.level().isClientSide && player instanceof ServerPlayer sp) {
                if (this.toppleGraceTicks > 0) {
                    sendMsg(sp, String.format(java.util.Locale.ROOT,
                            "火箭已用钛扳手扶正：只能立住 %d 秒，请尽快打开着陆腿 [L]（否则会再次倒下）",
                            (this.toppleGraceTicks + 19) / 20));
                } else {
                    sendMsg(sp, "这枚火箭还连着驾驶舱、可以正常驾驶，不能报废回收（钛扳手回收只适用于无驾驶舱的单独脱离残骸）");
                }
            }
            return InteractionResult.sidedSuccess(this.level().isClientSide);
        }
        if (hand != InteractionHand.MAIN_HAND || isDebris()) {
            return InteractionResult.PASS;
        }
        // 手持火箭燃料加注器右键火箭：地面/主世界直接加注（不登乘）；太空 EVA 走 VoidService
        if (player.getItemInHand(hand).getItem() instanceof RocketFuelCanisterItem) {
            if (!this.level().isClientSide && player instanceof ServerPlayer sp) {
                refuelFromCanister(sp, player.getItemInHand(hand), hand);
            }
            return InteractionResult.sidedSuccess(this.level().isClientSide);
        }
        if (player.isPassenger() || !canAddPassenger(player)) {
            return InteractionResult.PASS;
        }
        // 2026-12-24 用户定稿：还在发射台上的质子号，四角夹臂未全部夹紧时实体也不可登乘，提示「火箭没有固定」
        // 2026-12-27 修正：只对「由发射台实体化、尚未起飞」的 proton（padArmed）生效；
        // 实机终端着陆在火星/金星地表的着陆器、返回舱、以及任何已离台/异维度的质子号都不再被夹臂规则拦住
        // （原条件只看 !launched()，在火星触地后 launched=false → 在火星地表要求主世界发射台夹臂 → 永远无法登乘）。
        if (kind() == RocketKind.PROTON && padArmed && !terminalLanding
                && !capsuleOnly() && !payloadOnly()
                && !this.level().isClientSide && flight != null && !flight.launched()
                && !nh$protonPadArmsReady()) {
            if (player instanceof ServerPlayer sp) {
                sendMsg(sp, "火箭没有固定！请用钛扳手把发射台四角夹臂全部夹紧后再登乘");
            }
            return InteractionResult.CONSUME;
        }
        if (!this.level().isClientSide) {
            player.startRiding(this, true);
        }
        return InteractionResult.sidedSuccess(this.level().isClientSide);
    }

    /**
     * 用火箭燃料加注器给本实体加注（服务端；地面与虚空 EVA 共用核心逻辑）。
     * 加注后若电脑因「燃料不足，程序中断」停机，则复位为待机（玩家需重新选择程序）。
     */
    public boolean refuelFromCanister(ServerPlayer player, ItemStack stack, InteractionHand hand) {
        if (this.level().isClientSide || player == null || stack == null || stack.isEmpty()) {
            return false;
        }
        ensureFlight();
        if (isDebris() || abandoned()) {
            sendMsg(player, "火箭已损毁/失控，无法加注燃料");
            return false;
        }
        int canMb = RocketFuelCanisterItem.getFuelMb(stack);
        int canType = RocketFuelCanisterItem.getFuelType(stack);
        if (canMb <= 0) {
            sendMsg(player, "加注器为空：请先在 基础/高级灌装机 中装入煤油(RP-1) 或 氢氧燃料");
            return false;
        }
        if (RocketFuel.hasPropellant(flight, stageMask()) && fuelType() != canType) {
            sendMsg(player, "无法混加：火箭当前使用 " + RocketFuel.nameZh(fuelType())
                    + "，加注器中是 " + RocketFuel.nameZh(canType));
            return false;
        }
        int tank = tank();
        boolean ground = !flight.launched();
        int wasType = fuelType();
        if (!RocketFuel.hasPropellant(flight, stageMask())) {
            flight.setFuelType(canType);
            setFuelType(canType);
        }
        double accepted = RocketFuel.addPropellant(flight, stageMask(), tank, canType, canMb);
        if (accepted <= 0.5) {
            sendMsg(player, "加注失败：燃料箱已满或燃料种类不匹配");
            return false;
        }
        if (!player.isCreative()) {
            RocketFuelCanisterItem.drain(stack, (int) Math.round(accepted));
        }
        flight.setFuelType(canType);
        if (ground) {
            flight.recomputeLinearFuelScale(flight.fuelFraction(stageMask()));
        } else {
            flight.setDvFuelScale(1.0); // 飞行中补加后按真实推进剂质量
        }
        setFuel((int) Math.round(flight.fuelFraction(stageMask()) * tank));
        syncTelemetry();
        syncComputerHeartbeat();

        boolean restored = computer.resetAfterRefuelIfNeeded();
        String msg = String.format(java.util.Locale.ROOT, "加注完成：%s +%d mB（%.2f B）→ 燃料 %d/%d（%s）",
                RocketFuel.nameZh(canType), (int) Math.round(accepted), accepted / 1000.0,
                fuel(), tank(), RocketFuel.nameZh(fuelType()));
        if (wasType != fuelType()) {
            msg += "；燃料种类切换为 " + RocketFuel.nameZh(fuelType());
        }
        if (restored) {
            msg += "；燃料已恢复，电脑程序已复位——请重新选择程序";
            flight.setExternalGuidance(false);
            flight.clearNode();
            setAutopilot(false);
            setThrottle(0);
            pendingPitchInput = 0;
            pendingYawInput = 0;
            syncComputerToClient(player);
        }
        sendMsg(player, msg);
        NewHorizonCore.LOG.info("[Refuel] {} 给火箭 id={} 加注 {}：+{} mB，燃料 {}/{}，type={}，电脑复位={}",
                player.getScoreboardName(), getId(), RocketFuel.nameZh(canType), Math.round(accepted),
                fuel(), tank(), fuelType(), restored);
        return true;
    }

    // ── 无人坠落（用户 2026-12-21 新设定）────────────────────────────────────

    /** 自由落体重力（格/s²）：与残骸同一重力口径（9.80665，1 格 = 1 m）。 */
    private static final double FALL_G_BLOCKS_S2 = 9.80665;
    /** 单个物理 tick 的时长（s）。 */
    private static final double FALL_TICK_S = 0.05;

    /**
     * 返回舱落地后玩家离开 → 把实体还原成 Unbound 方块结构（返回舱/着陆构型），保留燃料/电量/货物/变体。
     * 质子号返回器用 {@link me.moltea.unbound.rocket.RocketStructure#returnOf(RocketTier, int)}；
     * 登月火箭用 {@link me.moltea.unbound.rocket.RocketStructure#landed(RocketTier, int)}。
     */
    private boolean convertLandedToBlocks() {
        if (this.level().isClientSide || this.isRemoved()) {
            return false;
        }
        if (!(this.level() instanceof ServerLevel sl)) {
            return false;
        }
        try {
            double baseY = padYSet ? padY : this.getY() - visualAnchorBlocks();
            BlockPos surface = new BlockPos(Mth.floor(this.getX()), Mth.floor(baseY), Mth.floor(this.getZ()));
            Direction facing = Direction.fromYRot(this.getYRot());
            if (facing == Direction.UP || facing == Direction.DOWN) {
                facing = Direction.NORTH;
            }
            // 2026-12-23：登月火箭从地球再入返回着陆后只剩「返回舱」一块（只有 stageMask=4 的纯返回舱状态才会回地球）；
            // 不再按 lunarLanded 还原成 驾驶舱+二级 的 6 格着陆堆。
            boolean lunarCapsule = kind() == RocketKind.LUNAR
                    && (this.stageMask() & 0x3) == 0 && (this.stageMask() & 0x4) != 0;
            if (lunarCapsule) {
                BlockState cs = me.moltea.unbound.registry.ModBlocks.rocket(RocketTier.LUNAR).get().defaultBlockState();
                if (cs.hasProperty(me.moltea.unbound.block.rocket.RocketBlock.FACING)) {
                    cs = cs.setValue(me.moltea.unbound.block.rocket.RocketBlock.FACING, facing);
                }
                if (cs.hasProperty(me.moltea.unbound.block.rocket.RocketBlock.ASSEMBLED)) {
                    cs = cs.setValue(me.moltea.unbound.block.rocket.RocketBlock.ASSEMBLED, false);
                }
                sl.setBlock(surface, cs, 3);
                if (sl.getBlockEntity(surface) instanceof RocketBlockEntity be) {
                    be.setVariant(0);
                    be.setFuel(this.fuel());
                    be.setCharge(this.charge());
                    be.setLanded(true);
                    if (!this.contents.isEmpty()) {
                        be.restore(new java.util.ArrayList<>(this.contents));
                    }
                }
                NewHorizonCore.LOG.info("[LunarRocket] 返回舱落地后玩家离开 → 只保留单个返回舱方块：{} core={} facing={} stageMask=0x{}",
                        kind().zhName, surface.toShortString(), facing, Integer.toHexString(this.stageMask()));
                this.discard();
                return true;
            }
            RocketTier tier = kind() == RocketKind.PROTON ? RocketTier.INTERPLANETARY : RocketTier.LUNAR;
            int var = kind() == RocketKind.PROTON ? Math.max(0, Math.min(1, variant())) : 0;
            boolean returning = kind() == RocketKind.PROTON;
            me.moltea.unbound.rocket.RocketStructure st = returning
                    ? me.moltea.unbound.rocket.RocketStructure.returnOf(tier, var)
                    : me.moltea.unbound.rocket.RocketStructure.landed(tier, var);
            if (st == null) {
                st = me.moltea.unbound.rocket.RocketStructure.landed(tier, var);
                returning = false;
            }
            if (st == null) {
                return false;
            }
            // 核心舱放在地面第一层空气格（surface = 落点地面高度）：质子号返回舱结构 4×4×2、登月着陆结构由 cabin 决定
            BlockPos core = returning ? surface : surface.above(st.cabin() - 1);
            // 先放置所有部件格（ROCKET_PART 附着到核心坐标），再把核心位置设为对应火箭核心方块
            st.land(sl, core);
            BlockState cs;
            if (returning) {
                // 质子号返回舱：核心必须是质子号核心舱方块（PROTON_CABIN_MARS / VENUS），4×4 结构内包含核心舱
                cs = (var == 1 ? me.moltea.newhorizon.registry.NHBlocks.PROTON_CABIN_VENUS
                        : me.moltea.newhorizon.registry.NHBlocks.PROTON_CABIN_MARS).get().defaultBlockState();
            } else {
                cs = me.moltea.unbound.registry.ModBlocks.rocket(tier).get().defaultBlockState();
            }
            if (cs.hasProperty(me.moltea.unbound.block.rocket.RocketBlock.FACING)) {
                cs = cs.setValue(me.moltea.unbound.block.rocket.RocketBlock.FACING, facing);
            }
            if (cs.hasProperty(me.moltea.unbound.block.rocket.RocketBlock.ASSEMBLED)) {
                cs = cs.setValue(me.moltea.unbound.block.rocket.RocketBlock.ASSEMBLED, true);
            }
            sl.setBlock(core, cs, 3);
            if (sl.getBlockEntity(core) instanceof RocketBlockEntity be) {
                be.setVariant(var);
                be.setFuel(this.fuel());
                be.setCharge(this.charge());
                if (returning) {
                    be.setReturning(true);
                    be.setReturned(true);
                    be.setLanded(true); // 已落地：GUI/世界预览取火箭状态（landed/returned 同置，避免回落成 assembled 整箭）
                } else {
                    be.setLanded(true);
                }
                if (!this.contents.isEmpty()) {
                    be.restore(new java.util.ArrayList<>(this.contents));
                }
            }
            NewHorizonCore.LOG.info("[LunarRocket] 返回舱落地后玩家离开 → 还原方块结构：{} core={} base={} facing={} fuel={} charge={} returning={}",
                    kind().zhName, core.toShortString(), surface.toShortString(), facing, this.fuel(), this.charge(), returning);
            this.discard();
            return true;
        } catch (Throwable t) {
            NewHorizonCore.LOG.error("[LunarRocket] 还原方块结构失败", t);
            return false;
        }
    }

    /**
     * 驾驶员离开后调用（由 {@link #removePassenger} 触发；其余乘客原座不动、随箭坠落）：
     * <ul>
     *   <li>在地面（发射台待发 / 已着陆）：不坠落，只收油门、关 AP；若飞行模型仍是「已发射」则复位为地面待发，保持地面实体可再次登乘；</li>
     *   <li>在空中（已升空 / 入轨）：立刻关机并停止飞行模型（剩余乘客无法再操控），从当前世界高度、初速 0 开始自由落体
     *       （{@link #abandoned()} = true，坠落途中不可登乘）；下方落点为发射台地面 {@code padY}；</li>
     *   <li>触地见 {@link #tickAbandonedFall()}：撞击速度 &gt; {@link #LIMITS} 的 crashTolerance（12 m/s）→ 爆炸解体
     *       （仍在箭上的乘客殉爆）；否则作为实体落到地上（{@link #settleGrounded()} 复位为地面待发，可重新登乘）。</li>
     * </ul>
     */
    public void beginAbandonedFall() {
        if (this.level().isClientSide || this.isRemoved() || isDebris() || destroying || abandoned()) {
            NewHorizonCore.LOG.info("[LunarRocket] 离开触发被忽略：client={} removed={} debris={} destroying={} abandoned={}",
                    this.level().isClientSide, this.isRemoved(), isDebris(), destroying, abandoned());
            return;
        }
        ensureFlight();
        // 虚空冻结（externalView）期间驾驶员在虚空观察位、不在座位上是正常状态：不得触发无人坠落/解除冻结
        if (externalView()) {
            return;
        }
        if (isDocked()) {
            undock(null, "驾驶员离开火箭");
        }
        if (!padYSet) {
            this.padY = this.getY() - visualAnchorBlocks();
            this.launchX = this.getX();
            this.launchZ = this.getZ();
            this.padYSet = true;
        }
        // 外部表现层（入轨后冻结 + 动画接管）：收回实体，按当前飞行状态恢复世界轨迹位置（含 X/Z 位移）
        if (externalView()) {
            setExternalView(false);
            applyFlightWorldPos();
        }
        double curX = this.getX();
        double curY = this.getY();
        double curZ = this.getZ();
        // 无人 = 立刻关机、清空输入
        setThrottle(0);
        setAutopilot(false);
        setEngineOn(false);
        setTimeWarpIndex(0);
        // 驾驶员离开：立即熄火（含自动驾驶电脑/机动节点，防止无人时继续点火）
        computer.armed = false;
        computer.phase = 0;
        if (flight != null) {
            flight.clearNode();
            flight.setExternalGuidance(false);
        }
        this.pendingPitchInput = 0;
        this.pendingYawInput = 0;

        boolean airborne = curY > padY + visualAnchorBlocks() + 1.0E-3
                || (flight != null && flight.launched() && flight.altitude() > 2.0);
        if (!airborne) {
            // 返回舱落地后玩家离开：变回方块状态（质子号返回器 returnOf；登月火箭 landed 构型），保留燃料/电量/货物
            if (returnedFromFlight && this.getPassengers().isEmpty() && convertLandedToBlocks()) {
                return;
            }
            // 已在地面：不坠落；飞行模型若仍是「已发射」（正常着陆后）则复位为地面待发
            NewHorizonCore.LOG.info("[LunarRocket] 驾驶员离开：判定在地面（Y={} padY={} alt={} m）→ 不坠落，留在原地",
                    fmt(curY), fmt(padY), fmt(flight != null ? flight.altitude() : 0.0));
            this.setPos(curX, padY + visualAnchorBlocks(), curZ);
            if (flight != null && flight.launched()) {
                settleGrounded();
            } else {
                syncTelemetry();
            }
            return;
        }
        setAbandoned(true);
        this.fallVy = 0.0;
        this.setPos(curX, curY, curZ);
        NewHorizonCore.LOG.info("[LunarRocket] {} 驾驶员离开 → 失控坠落：从 y={}（离地 {} 格）自由落体",
                kind().zhName, fmt(curY), fmt(curY - padY));
    }

    /** 无人坠落每 tick：自由落体积分 → 触地判定（撞击超容限爆炸，否则落地成实体）。 */
    private void tickAbandonedFall() {
        // 实体位置 = 视觉重心；触地时重心高度 = 地面 padY + 重心偏移
        double groundY = this.padY + visualAnchorBlocks();
        double px = this.getX();
        double pz = this.getZ();
        double y = this.getY();
        double vy = this.fallVy - FALL_G_BLOCKS_S2 * FALL_TICK_S; // 格/tick，向下为负
        double ny = y + vy;
        if (ny <= groundY) {
            double impactMps = Math.abs(vy) / FALL_TICK_S * BLOCKS_PER_METER * 1000.0; // = |vy| × 20 m/s（1 格 = 1 m）
            this.setPos(px, groundY, pz);
            this.fallVy = 0.0;
            RocketDamage.Result r = RocketDamage.impact(impactMps, LIMITS);
            if (r.destroyed()) {
                NewHorizonCore.LOG.info("[LunarRocket] 无人坠落触地：撞击 {} m/s > 容限 {} m/s → 爆炸解体",
                        fmt(impactMps), fmt(r.limit()));
                destroy(r);
            } else {
                NewHorizonCore.LOG.info("[LunarRocket] 无人坠落触地：撞击 {} m/s ≤ 容限 {} m/s → 作为实体落地（可重新登乘）",
                        fmt(impactMps), fmt(r.limit()));
                landIntact();
            }
            return;
        }
        this.fallVy = vy;
        this.setPos(px, ny, pz);
    }

    /** 无人坠落安全着地：扬尘 + 落地声，然后复位为地面实体。 */
    private void landIntact() {
        ServerLevel level = (ServerLevel) this.level();
        level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, this.getX(), this.getY() + 0.2, this.getZ(),
                14, 0.7, 0.15, 0.7, 0.02);
        level.playSound(null, this.getX(), this.getY(), this.getZ(), SoundEvents.STONE_FALL,
                SoundSource.NEUTRAL, 1.0F, 0.8F);
        // 落点即新的发射基点：水平位移清零，世界轨迹从落点重新起算（保留燃料/分级/货物，可再登乘起飞）
        this.launchX = this.getX();
        this.launchZ = this.getZ();
        this.padY = this.getY() - visualAnchorBlocks();
        this.padYSet = true;
        settleGrounded();
    }

    /**
     * 复位为「地面待发实体」：保留当前燃料比例（按总箱数折算）、分级掩码与货物；
     * 飞行模型重置为未发射状态，位置回到发射台地面（launchX, padY, launchZ）。
     */
    private void settleGrounded() {
        double frac = Math.max(0.0, Math.min(1.0, fuel() / (double) Math.max(1, tank())));
        this.flight = new LunarFlight(kind().spec);
        this.flight.setFuelType(fuelType());
        // 2026-12-27：复位为「当前天体地表待发」——火星着陆器/金星着陆器不能复位成地球中心状态（星图显示地球）
        this.flight.initOnBody(currentBody(), frac);
        this.orbitReadyNotified = false;
        this.terminalLanding = false;
        this.padArmed = false;
        this.lastGameTime = this.level().getGameTime();
        this.fallVy = 0.0;
        setAbandoned(false);
        setEngineOn(false);
        setThrottle(0);
        setAutopilot(false);
        setTimeWarpIndex(0);
        this.heatK = AMBIENT_K;
        this.resetVisualHorizontal();
        this.setPos(launchX, padY + visualAnchorBlocks(), launchZ);
        this.setXRot(this.toppled() ? 90.0F : 0.0F); // 复位竖直姿态（倾倒态保持躺地）
        setFuel((int) Math.round(frac * tank()));
        entityData.set(GEAR_DEPLOYED, false);
        syncTelemetry();
    }

    /**
     * 电脑程序抵达目标天体后自动着陆（2026-12-22）：把火箭实体安置在目标维度地表并复位为地面待发，
     * 保留当前燃料种类与各级剩余推进剂，玩家可直接下船挖矿；之后可重新登乘/重新选择程序返回。
     */
    public void landAt(double x, double y, double z, String bodyZh) {
        landAt(x, y, z, bodyZh, null);
    }

    /** 自动着陆（可指定要保留的各级推进剂快照，防止旧实体/重建实体状态丢失）。 */
    public void landAt(double x, double y, double z, String bodyZh, double[] propsOverride) {
        if (this.level().isClientSide) {
            return;
        }
        ensureFlight();
        double[] props = propsOverride != null ? propsOverride : (flight != null ? flight.propSnapshot() : null);
        int ftype = fuelType();
        this.launchX = x;
        this.launchZ = z;
        this.padY = y;
        this.padYSet = true;
        this.terminalLanding = false;
        this.padArmed = false;
        this.orbitReadyNotified = false;
        this.fallVy = 0.0;
        setAbandoned(false);
        setEngineOn(false);
        setThrottle(0);
        setAutopilot(false);
        setTimeWarpIndex(0);
        this.heatK = AMBIENT_K;
        this.resetVisualHorizontal();
        LunarFlight nf = new LunarFlight(kind().spec);
        nf.setFuelType(ftype);
        nf.init(1.0);
        // 2026-12-27：自动着陆在目标星球 → 停泊到该维度对应天体（中心=g Mars/Venus/Moon…）；
        // 原来固定用 init() 的地球发射台状态（中心=earth、速度 465 m/s 地球自转）→ 星图把火星着陆器画成绕地球。
        nf.parkOnBody(currentBody());
        if (props != null) {
            for (int i = 0; i < 3; i++) {
                nf.setProp(i, Math.max(0.0, props[i]));
            }
        }
        nf.recomputeLinearFuelScale(nf.fuelFraction(stageMask()));
        // 程序自动着陆（虚空/终端）：二级仍在则视为已展开着陆腿（落月构型），并清除倾倒状态
        nf.setGearDeployed(kind() == RocketKind.LUNAR
                && (this.stageMask() & RocketKind.LUNAR.stages()[1].bit()) != 0);
        this.flight = nf;
        entityData.set(TOPPLED, false);
        this.toppleGraceTicks = 0;
        entityData.set(GEAR_DEPLOYED, nf.gearDeployed());
        this.lastGameTime = this.level().getGameTime();
        setFuel((int) Math.round(nf.fuelFraction(stageMask()) * tank()));
        this.setPos(x, padY + visualAnchorBlocks(), z);
        this.setXRot(0.0F);
        this.setDeltaMovement(Vec3.ZERO);
        computer.armed = false;
        computer.phase = 0;
        computer.nodeSentT = -1.0;
        computer.statusCode = RocketComputer.ST_DONE;
        computer.statusMsg = "已着陆" + (bodyZh == null ? "目标天体" : bodyZh) + "：可下船挖矿";
        syncTelemetry();
        for (Entity p : getPassengers()) {
            if (p instanceof ServerPlayer sp) {
                sendMsg(sp, computer.statusMsg);
                syncComputerToClient(sp);
            }
        }
        NewHorizonCore.LOG.info("[LunarRocket] 自动着陆：{} id={} 落在 {} @ ({}, {}, {})，保留推进剂 [{}, {}, {}]",
                kind().zhName, getId(), bodyZh, fmt(x), fmt(y), fmt(z),
                fmt(props != null ? props[0] : 0), fmt(props != null ? props[1] : 0), fmt(props != null ? props[2] : 0));
    }

    // ── tick：飞行物理 + 损毁判定 + 残骸寿命 ────────────────────────────────

    /** 模型局部（px）→ 世界方向：先 Rx(-tilt) 再 Ry(180−yaw)，与渲染器 poseStack 完全同序。 */
    private double[] plumeLocalToWorld(float tilt, float yaw, double lx, double ly, double lz) {
        double tiltR = Math.toRadians(tilt);
        double ct = Math.cos(tiltR), st = Math.sin(tiltR);
        double y1 = ly * ct + lz * st;
        double z1 = -ly * st + lz * ct;
        double phi = Math.toRadians(180.0 - yaw);
        double cp = Math.cos(phi), sp = Math.sin(phi);
        return new double[]{lx * cp + z1 * sp, y1, -lx * sp + z1 * cp};
    }

    /**
     * 客户端尾焰粒子（主世界）：按 {@link RocketPlume} 的喷口布局/扩张度，从喷口沿喷流方向持续喷出
     * 贴图粒子；登月返回舱（stage3）走 RCS 分支：四角斜向外下方的小气束（冷气白/淡蓝粒子）。
     */
    private void spawnPlumeParticles() {
        if (this.level() == null || !this.level().isClientSide) {
            return;
        }
        RocketKind k = kind();
        int mask = entityData.get(STAGES);
        int ei = RocketPlume.activeEngineIndex(mask);
        if (ei < 0) {
            return;
        }
        float th = throttle() / 100.0F;
        if (th <= 0.02F) {
            return;
        }
        PlanetAtmosphere atmo = PlanetAtmosphere.byDimensionId(this.level().dimension().location().toString());
        double pressure = atmo.pressureRatio(Math.max(0.0, altM()));
        double e = RocketPlume.expansion(pressure);
        float tilt = 90.0F - entityData.get(PITCH);
        float yaw = this.getYRot();
        float centerPx = k.centerPx(mask);
        double bx = this.getX(), by = this.getY(), bz = this.getZ();

        if (k == RocketKind.LUNAR && ei == 2) {
            // 返回舱 RCS：四角斜向外下方喷出的短小冷气束（不是大尾焰）
            int perCorner = Math.max(1, Math.round(1.0F + 2.0F * th));
            for (int c = 0; c < 4; c++) {
                double a = Math.toRadians(45.0 + 90.0 * c);
                double ox = Math.cos(a), oz = Math.sin(a);
                double dx = ox * 0.78, dy = -0.62, dz = oz * 0.78;
                double dl = Math.sqrt(dx * dx + dy * dy + dz * dz);
                dx /= dl;
                dy /= dl;
                dz /= dl;
                double[] wd = plumeLocalToWorld(tilt, yaw, dx, dy, dz);
                for (int j = 0; j < perCorner; j++) {
                    if (this.random.nextFloat() > 0.72F) {
                        continue;
                    }
                    double[] wp = plumeLocalToWorld(tilt, yaw, ox * 9.0 / 16.0,
                            (163.2 - centerPx) / 16.0, oz * 9.0 / 16.0);
                    double spd = (0.16 + 0.16 * this.random.nextFloat()) * (0.6 + 0.4 * th);
                    double jx = (this.random.nextFloat() - 0.5) * 0.05;
                    double jy = (this.random.nextFloat() - 0.5) * 0.05;
                    this.level().addAlwaysVisibleParticle(NHParticles.PLUME_CORE.get(),
                            bx + wp[0], by + wp[1], bz + wp[2],
                            wd[0] * spd + jx, wd[1] * spd + jy, wd[2] * spd + jx);
                }
            }
            return;
        }

        double y0 = RocketPlume.bottomY(k, mask, payloadOnly());
        double ax = RocketPlume.axisX(k), az = RocketPlume.axisZ(k);
        java.util.List<RocketPlume.Nozzle> noz = RocketPlume.nozzles(k, ei);
        double len = RocketPlume.plumeLength(k, ei, e, th);
        int total = Math.max(1, Math.round((3.0F + 1.25F * noz.size()) * th));
        double[] exhaust = plumeLocalToWorld(tilt, yaw, 0.0, -1.0, 0.0);
        for (int j = 0; j < total; j++) {
            RocketPlume.Nozzle nz = noz.get(this.random.nextInt(noz.size()));
            double t0 = 0.03 + this.random.nextDouble() * 0.22;
            double rr = RocketPlume.radiusAt(t0, nz.r, e);
            double ang = this.random.nextDouble() * Math.PI * 2.0;
            double ca = Math.cos(ang), sa = Math.sin(ang);
            double lx = ax + nz.x + ca * rr * 0.5;
            double ly = y0 - t0 * len;
            double lz = az + nz.z + sa * rr * 0.5;
            double[] wp = plumeLocalToWorld(tilt, yaw, lx / 16.0, (ly - centerPx) / 16.0, lz / 16.0);
            double[] wr = plumeLocalToWorld(tilt, yaw, ca, 0.0, sa);
            double axial = (0.30 + 0.42 * this.random.nextDouble()) * (0.65 + 0.35 * th) * (1.0 + 0.25 * e);
            double radial = (0.015 + 0.10 * e + 0.035) * this.random.nextDouble() * (0.5 + th);
            double vx = exhaust[0] * axial + wr[0] * radial;
            double vy = exhaust[1] * axial + wr[1] * radial;
            double vz = exhaust[2] * axial + wr[2] * radial;
            double px = bx + wp[0] + wr[0] * 0.05;
            double py = by + wp[1];
            double pz = bz + wp[2] + wr[2] * 0.05;
            double roll = this.random.nextDouble();
            if (roll < 0.34) {
                this.level().addAlwaysVisibleParticle(NHParticles.PLUME_CORE.get(), px, py, pz, vx * 0.8, vy * 0.8, vz * 0.8);
            } else if (roll < 0.72) {
                this.level().addAlwaysVisibleParticle(NHParticles.PLUME_FIRE.get(), px, py, pz, vx, vy, vz);
            } else if (roll < 0.86 && e < 0.65) {
                this.level().addAlwaysVisibleParticle(NHParticles.PLUME_SMOKE.get(), px, py, pz, vx * 0.5, vy * 0.5, vz * 0.5);
            } else {
                this.level().addAlwaysVisibleParticle(NHParticles.PLUME_EMBER.get(), px, py, pz, vx * 1.15, vy * 1.15, vz * 1.15);
            }
        }
    }

    /**
     * 地面烟雾（客户端）：
     * <ul>
     *   <li><b>起飞烟雾</b>：发动机点火/起飞上升且离地不高时，在发射台地面扬起大片烟团；
     *       登月火箭范围小、粒子寿命短散得快；质子号范围大、烟团长、停留久散得慢。</li>
     *   <li><b>冲击烟雾</b>：只要主发动机火焰仍能喷到地面（任意一级），在地面持续扬起贴地小烟雾；
     *       发动机熄火或远离地面后停止生成，短寿命粒子很快散尽。</li>
     * </ul>
     */
    private void spawnGroundSmokeParticles(boolean firing) {
        if (this.level() == null || !this.level().isClientSide) {
            return;
        }
        boolean active = firing && !this.toppled() && !this.externalView();
        boolean wasActive = this.smokeFiringPrev;
        this.smokeFiringPrev = active;
        if (!active) {
            return;
        }
        RocketKind k = kind();
        int mask = stageMask();
        int ei = RocketPlume.activeEngineIndex(mask);
        if (ei < 0) {
            return;
        }
        // 登月返回舱（三级）只有 RCS 姿态冷气，不是喷射地面的主发动机火焰
        if (k == RocketKind.LUNAR && ei == 2) {
            return;
        }
        float th = Math.max(0.0F, Math.min(1.0F, throttle() / 100.0F));
        if (th <= 0.04F) {
            return;
        }
        boolean proton = k == RocketKind.PROTON;
        // 2026-12-24 用户定稿：烟雾颜色只按燃料种类 —— 煤油(RP-1) → 黑烟雾；氢氧燃料 → 白烟雾
        boolean blackSmoke = fuelType() == RocketFuel.KEROSENE;
        double alt = Math.max(0.0, altM());
        double blocks = altitudeToBlocks(alt); // 箭底世界高度（格，与实体视觉高度同一映射）
        // 反推地面世界 Y：实体 Y = 地面 + 视觉锚点 + 高度格数（与 flightWorldY / visualAnchorBlocks 同口径）
        double groundY = this.getY() - this.visualAnchorBlocks() - blocks;
        double vs = this.vspeedMps();
        PlanetAtmosphere atmo = PlanetAtmosphere.byDimensionId(this.level().dimension().location().toString());
        double e = RocketPlume.expansion(atmo.pressureRatio(alt));
        double y0 = RocketPlume.bottomY(k, mask, payloadOnly());
        int topPx = k.topPx(mask);
        int botPx = k.bottomPx(mask);
        double len = RocketPlume.plumeLength(k, ei, e, th);

        // ① 起飞烟雾：低空 + 上升（含点火将起未起 vs≈0）阶段；下降着陆时不冒起飞大烟
        // 2026-12-24 修复：视觉高度映射压缩很快，原来用 blocks≤15（≈T+1.5s）烟只出现一瞬几乎看不到；
        // 改用真实高度阈值（质子号 260 m / 登月 130 m），配合 alwaysVisible 粒子形成完整起飞烟云。
        // 2026-12-24：世界视觉高度压缩很快（130 m 已显示在 54 格高），烟雾若只留在发射台地面，镜头跟着火箭根本看不到。
        // 起飞烟改为「发射台地面大云团 + 紧跟火箭底部的尾随烟团」；持续到起飞阶段结束（质子 900 m / 登月 500 m）。
        double launchCeilM = proton ? 900.0 : 500.0;
        double baseY = this.getY() - this.visualAnchorBlocks();
        boolean ascending = vs >= -0.5;
        if (ascending && alt <= launchCeilM && th > 0.08F) {
            float density = 0.55F + 0.45F * th;
            if (!wasActive) {
                // 点火/离地瞬间：地面环形大烟团 + 箭底烟团（镜头在箭上也能立刻看到）
                int burst = Math.max(1, Math.round((proton ? 42 : 22) * density));
                for (int i = 0; i < burst; i++) {
                    spawnLaunchSmoke(proton, blackSmoke, i % 2 == 0 ? groundY : baseY, th, true, i % 2 == 1);
                }
            }
            int cont = proton ? 4 : 2;
            for (int i = 0; i < cont; i++) {
                if (this.random.nextFloat() < density) {
                    spawnLaunchSmoke(proton, blackSmoke, baseY, th, false, true);
                }
            }
            // 离地不高时地面继续扬起冲击烟环
            if (alt < (proton ? 300.0 : 150.0) && this.random.nextFloat() < 0.7F) {
                spawnLaunchSmoke(proton, blackSmoke, groundY, th, false, false);
            }
        }

        // ② 冲击烟雾：火焰长度仍能触及地面（任意一级）；发动机熄火/远离后不再生成
        // （视觉高度映射下原 reach 仅约 1 秒，额外放宽一小段离地高度让冲击烟持续可见）
        double reachBlocks = Math.max(0.0, (len + y0 - botPx) / 16.0) + (proton ? 18.0 : 8.0);
        if (blocks <= reachBlocks + 0.5) {
            int n = 1
                    + (this.random.nextFloat() < 0.25F + 0.55F * th ? 1 : 0)
                    + (proton && this.random.nextFloat() < 0.35F ? 1 : 0);
            double rad = proton ? 1.15 : 0.60;
            for (int i = 0; i < n; i++) {
                double ang = this.random.nextDouble() * Math.PI * 2.0;
                double rr = rad * Math.sqrt(this.random.nextDouble());
                double x = this.getX() + Math.cos(ang) * rr;
                double z = this.getZ() + Math.sin(ang) * rr;
                double y = groundY + 0.05 + this.random.nextDouble() * 0.12;
                double out = (proton ? 0.075 : 0.045) * (0.35 + this.random.nextDouble() * 0.80) * (0.55F + 0.45F * th);
                double up = 0.012 + this.random.nextDouble() * 0.032;
                spawnClientParticle(
                        blackSmoke ? NHParticles.IMPINGE_SMOKE_BLACK.get() : NHParticles.IMPINGE_SMOKE_WHITE.get(),
                        x, y, z, Math.cos(ang) * out, up, Math.sin(ang) * out);
            }
        }
    }

    /**
     * 起飞烟雾单个烟团：围绕箭体底部地面环形喷出；质子号范围/速度明显大于登月火箭。
     * 颜色按燃料：煤油 → 黑烟（smoke_black 云团），氢氧 → 白烟（smoke_white 云团）。
     */
    private void spawnLaunchSmoke(boolean proton, boolean blackSmoke, double groundY, float th, boolean burst,
                                  boolean tight) {
        double radius = (proton ? (tight ? 1.5 : 2.7) : (tight ? 0.75 : 1.15)) * (burst ? 1.05 : 0.95);
        double ang = this.random.nextDouble() * Math.PI * 2.0;
        double rr = radius * Math.sqrt(this.random.nextDouble());
        double x = this.getX() + Math.cos(ang) * rr;
        double z = this.getZ() + Math.sin(ang) * rr;
        double y = groundY + 0.08 + this.random.nextDouble() * (proton ? 0.45 : 0.25);
        double out = (proton ? 0.110 : 0.060) * (0.35 + this.random.nextDouble() * 0.90)
                * (0.55F + 0.45F * th) * (burst ? 1.15 : 1.0);
        double up = (proton ? 0.055 : 0.032) * (0.35 + this.random.nextDouble()) * (0.6F + 0.4F * th);
        SimpleParticleType type = proton
                ? (blackSmoke ? NHParticles.LAUNCH_SMOKE_LARGE_BLACK.get() : NHParticles.LAUNCH_SMOKE_LARGE_WHITE.get())
                : (blackSmoke ? NHParticles.LAUNCH_SMOKE_SMALL_BLACK.get() : NHParticles.LAUNCH_SMOKE_SMALL_WHITE.get());
        spawnClientParticle(type, x, y, z, Math.cos(ang) * out, up, Math.sin(ang) * out);
    }

    /** 客户端直接向粒子引擎投递粒子（绕过 addAlwaysVisibleParticle 的 32 格距离/粒子档位剔除，起飞烟必显）。 */
    private void spawnClientParticle(net.minecraft.core.particles.ParticleOptions type,
                                     double x, double y, double z, double vx, double vy, double vz) {
        try {
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            if (mc != null && mc.particleEngine != null) {
                mc.particleEngine.createParticle(type, x, y, z, vx, vy, vz);
                return;
            }
        } catch (Throwable ignored) {
        }
        if (this.level() != null) {
            this.level().addAlwaysVisibleParticle(type, x, y, z, vx, vy, vz);
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (this.padArmed && this.flight != null && this.flight.launched()) {
            this.padArmed = false; // 已起飞离台：夹臂规则不再适用
        }
        if (this.level().isClientSide) {
            // 客户端：缓存本/上一 tick 的倾角（由同步的 PITCH 推导），供渲染器逐帧插值，
            // 不依赖原版 xRot 的低频同步（xRot 只在传送包里携带，俯仰会几秒才更新一次 → 模型"不旋转"）
            this.clientTiltPrev = this.clientTiltCur;
            if (this.toppled()) {
                // 未展开着陆腿触地：约 1 秒内从竖直倒到 90°（躺地）
                this.clientTiltCur = Math.min(90.0F, this.clientTiltCur + 4.5F);
            } else {
                this.clientTiltCur = 90.0F - entityData.get(PITCH);
            }
            // 2026-12-24：实体飞行尾焰统一只用与虚空相同的 RocketPlume 贴图光斑（LunarRocketRenderer.renderPlume），
            // 不再额外喷旧版粒子尾焰（会导致橙白两套尾焰叠加/偏移）。这里只保留起飞/冲击烟雾。
            boolean firing = burning() && throttle() > 0;
            spawnGroundSmokeParticles(firing);
            // 紧急逃逸：逃逸塔顶部持续喷白色起飞烟雾（5 秒弹射期间）
            if (escapeState() == 1 && !externalView()) {
                spawnEscapeTowerSmoke();
            }
            return;
        }
        ServerLevel level = (ServerLevel) this.level();
        this.lifeTicks++;

        // 2026-12-25：紧急逃逸分出的特殊残骸：原地悬停，玩家远离 3 区块后才开始 20 秒销毁倒计时，可右键回收
        if (escapeRemnant()) {
            tickEscapeRemnant(level);
            return;
        }

        // 2026-12-24：只有连着驾驶舱的可驾驶实体火箭才永久保留（玩家离开多久都不销毁）；
        // 没有驾驶舱的单独脱离实体（不可驾驶）统一按残骸处理：从脱离起 20 秒后自动销毁，销毁前可用钛扳手报废回收。
        if (!isDebris() && !hasCockpit()) {
            setDebris(true);
            this.lifeTicks = 0;
        }

        // ── 残骸：简单抛物线 + 20 秒/掉出世界销毁 ──
        if (isDebris()) {
            if (this.lifeTicks >= DEBRIS_LIFESPAN_TICKS || this.getY() < level.getMinBuildHeight() - 64.0) {
                this.discard();
                return;
            }
            if (this.lifeTicks > 6) {
                this.noPhysics = false; // 分离后前 6 tick 穿透判定：确保脱离箭体/发射架，不再被卡在原地"浮空"
            }
            if (this.lifeTicks % 40 == 0) {
                NewHorizonCore.LOG.info("[LunarRocket] 残骸 id={} t={}s pos=({}, {}, {}) vel=({}, {}, {})",
                        this.getId(), this.lifeTicks / 20, fmt(this.getX()), fmt(this.getY()), fmt(this.getZ()),
                        fmt(this.getDeltaMovement().x), fmt(this.getDeltaMovement().y), fmt(this.getDeltaMovement().z));
            }
            tickDebrisPhysics();
            return;
        }

        // ── 无人坠落（乘员全部离开）：停止飞行模型，从原高度自由落体；触地按撞击速度爆炸 / 落地成实体 ──
        if (abandoned()) {
            tickAbandonedFall();
            return;
        }

        long now = level.getGameTime();
        // ── 外部表现层接管（虚空 + 实时三渲二动画）：世界实体不积分、不移动，轨迹由动画层持有同一份 LunarFlight 推进 ──
        if (externalView()) {
            this.lastGameTime = now;
            return;
        }
        ensureFlight();
        flight.setAtmosphere(PlanetAtmosphere.byDimensionId(this.level().dimension().location().toString()));
        flight.setLandingGear(hasLandingGear());
        updateHeatVulnerability();
        // 2026-12-27 存档自愈：停在异星球地表（未起飞、非终端下降中）的火箭，若飞行中心天体与当前维度不符
        // （旧 landAt/settleGrounded 固定调用 init() 造成中心=地球、速度=地球自转 → 星图把火星/金星/月球
        // 着陆器画成绕地球），立即按当前维度天体重新停泊（保留燃料/分级/任务时间），并同步 CENTER_ID。
        if (this.flight != null && !this.flight.launched() && !this.terminalLanding && !this.isDebris()
                && this.escapeState() != 1 && this.padYSet
                && this.flight.centerBody() != this.currentBody()) {
            this.flight.parkOnBody(this.currentBody());
            syncTelemetry();
        }

        // 2026-12-25：紧急逃逸弹射 5 秒（独立运动段：径向高速上升，不做损毁判定，塔顶冒白烟由客户端播）
        if (escapeState() == 1) {
            tickEscapeEjection(level);
            return;
        }

        // 2026-12-24：钛扳手扶正后的 5 秒站立宽限：期间展开着陆腿则恢复正常站立；否则 5 秒后再次倒下。
        if (this.toppleGraceTicks > 0) {
            if (this.flight != null && (this.flight.gearDeployed() || this.gearDeployed())) {
                this.toppleGraceTicks = 0; // 已展开着陆腿（按 L 或程序自动）：安全立住
            } else if (--this.toppleGraceTicks <= 0) {
                if (lockToppled()) {
                    String msg = "5 秒内未展开着陆腿：登月火箭再次倒下（钛扳手只能临时扶正 5 秒）";
                    for (Entity pe : getPassengers()) {
                        if (pe instanceof ServerPlayer sp) {
                            sendMsg(sp, msg);
                        }
                    }
                    NewHorizonCore.LOG.info("[LunarRocket] 钛扳手扶正 5 秒内未展开着陆腿 → 再次倾倒（id={}）", getId());
                }
            }
        }

        // 2026-12-24：未展开着陆腿触地倾倒后：锁定在「倒下」状态（不能点火起飞/程序中止）；
        // 钛扳手扶正后的 5 秒宽限期内同样锁定油门/自动驾驶（只能选择展开着陆腿，不能直接起飞逃掉）。
        if (this.toppled() || this.toppleGraceTicks > 0) {
            if (throttle() > 0) {
                setThrottle(0);
            }
            if (autopilot()) {
                setAutopilot(false);
            }
            if (this.toppled() && computer.armed) {
                computer.stop("火箭已倾倒（着陆腿未展开）：无法执行程序");
            }
            if (this.toppled() && flight.launched()) {
                flight.setExternalGuidance(false);
            }
        }

        // ── 对接：follower 不推进物理（同步 leader）；leader 开头刷新组合体质量/搭档同步信息 ──
        if (isDockedFollower()) {
            tickDockedFollower();
            return;
        }
        if (isDockedLeader()) {
            tickDockedLeader();
        }

        // ── 轨迹连续性：区块卸载/实体未 tick 期间按世界时间差沿原数据补算 ──
        if (this.lastGameTime >= 0 && now > this.lastGameTime + 1) {
            long missed = Math.min(now - this.lastGameTime - 1, 144_000L); // 上限 2 小时真实任务时间
            if (catchUp(missed)) {
                return; // 补算途中坠毁
            }
        }
        this.lastGameTime = now;

        // 1) 手动姿态输入（自动驾驶开启时由 AP 接管俯仰/航向）
        boolean ap = autopilot();
        if (!ap && flight != null) {
            if (this.pendingPitchInput != 0) {
                flight.nudgePitch(this.pendingPitchInput * LunarFlight.PITCH_RATE_DEG_S * 0.05);
            }
            if (this.pendingYawInput != 0) {
                flight.nudgeHeading(this.pendingYawInput * LunarFlight.YAW_RATE_DEG_S * 0.05);
            }
        }
        this.pendingPitchInput = 0;
        this.pendingYawInput = 0;

        // 2) 物理积分（每 tick 0.05 s × 时间加速档位）
        int warp = WARP_STEPS[timeWarpIndex()];
        int throttle = throttle();
        int mask = stageMask();
        boolean comp = hasComputer();
        if (comp) {
            computer.tier = Math.max(RocketComputer.TIER_LV, computerTier());
            syncComputerMeta();
        }
        boolean compActive = comp && computer.armed;
        if (compActive && this.powerPermille() <= 0) {
            compActive = false;
            computer.stop("电量不足，程序中断：请给火箭电量槽充电（或装电池模块）");
            for (Entity pe : getPassengers()) {
                if (pe instanceof ServerPlayer sp) sendMsg(sp, "电量不足，程序中断！请给火箭充电后重新执行程序");
            }
        }
        // 2026-12-23：地球返回再入/伞降段（程序控制）自适应时间加速 —— 返回舱要快点落下来，不再 1× 慢飘几分钟
        if (terminalLanding && returnedFromFlight && compActive && flight != null
                && flight.launched() && flight.altitude() < 25_000.0) {
            warp = Math.max(warp, 20); // 返回舱再入/伞降段自适应加速（0.05 s 物理子步 ×20 = 1 s/tick）
        }
        if (comp && !compActive) {
            // 未执行/中断待机：只刷新解算状态给 HUD，不接管物理；燃料中断提示保留
            refreshDockTargetState();
            computer.control(flight, kind().spec, kind(), stageMask(), computerOut);
        }
        for (int i = 0; i < warp; i++) {
            if (compActive) {
                refreshDockTargetState();
                // 自动驾驶火箭电脑接管：自动分级 + 外部制导；燃料不足时立即中断退回手动
                computer.control(flight, kind().spec, kind(), stageMask(), computerOut);
                if (computerOut.dock) {
                    boolean docked = dockWithComputerTarget();
                    if (docked) {
                        computer.stop("对接程序完成：已对接（待机；[G] 解除 · [T] 交换燃料/电量）");
                        for (Entity e : getPassengers()) {
                            if (e instanceof ServerPlayer sp) {
                                sendMsg(sp, "对接程序完成：已与 " + computer.dockTargetName + " 平稳对接");
                                syncComputerToClient(sp);
                            }
                        }
                    } else {
                        computer.stop("对接程序待机：目标状态变化未能对接，请重新执行");
                    }
                    flight.setExternalGuidance(false);
                    flight.clearNode();
                    setAutopilot(false);
                    setThrottle(0);
                    compActive = false;
                    break;
                }
                if (!computer.armed) {
                    if (computer.consumeNoFuelNotice()) {
                        onComputerFuelInterrupt();
                    } else {
                        if (flight != null) {
                            flight.setExternalGuidance(false);
                            flight.clearNode();
                        }
                        setAutopilot(false);
                        setThrottle(0);
                    }
                    compActive = false;
                    break;
                }
                applyComputerOutput(computerOut);
                nh$releasePadArmsIfThrottled(true);
                flight.step(0.05, stageMask(), computerOut.throttle, computerOut.autopilot);
                drainComputerPowerMainWorld(0.05);
                if (!flight.launched()) {
                    break;
                }
            } else {
                // 未装电脑 / 电脑待机 / 燃料中断后：玩家手动操作（油门/姿态/自动分级由玩家控制）
                nh$releasePadArmsIfThrottled(false);
                flight.step(0.05, stageMask(), throttle(), autopilot());
            }
            advanceVisualHorizontal(0.05); // 世界水平位移随真实对地速度推进（与星图轨迹同形）
        }

        // 2.45) 登月火箭实机终端下降：手动模式下着陆腿由驾驶员按 [L] 自行展开（一级分离、二级接力后即可）；
        //       只有电脑程序接管终端下降时才在低空自动展开以保证软着陆。未展开落地 → 触地后倾倒（见 maybeToppleLunar）。
        if (terminalLanding && kind() == RocketKind.LUNAR && flight != null && flight.launched()
                && compActive && !flight.gearDeployed() && flight.altitude() < 5_000.0
                && (stageMask() & RocketKind.LUNAR.stages()[1].bit()) != 0) {
            flight.deployLandingGear();
            syncTelemetry();
        }

        // 2.5) 热盾烧穿（大气再入气动加热累积；对接组合体 2.2 倍、更需高精度控制下降）
        if (flight.shieldBurntOut()) {
            NewHorizonCore.LOG.info("[LunarRocket] 热盾烧穿：{} id={} 高度 {} km，热盾损伤 100%{}",
                    kind().zhName, getId(), fmt(flight.altitude() / 1000.0), isDocked() ? "（对接组合体，损伤率更高）" : "");
            destroy(new RocketDamage.Result(RocketDamage.Cause.OVERHEAT, 2200.0, 2200.0));
            return;
        }

        // 3) 触地：速度超过 crashTolerance → 解体；否则已在 flight 内 settle（落地仍是实体）
        double touchdown = flight.consumeTouchdown();
        if (touchdown > 0.0) {
            NewHorizonCore.LOG.info("[LunarRocket] 触地：速度 {} m/s（容限 {} m/s，{}）",
                    fmt(touchdown), fmt(LIMITS.crashToleranceMps()),
                    touchdown > LIMITS.crashToleranceMps() ? "坠毁" : "安全着陆");
            maybeToppleLunar(touchdown);
        }

        // 4) 热：发动机点火升温（到 1500K 平衡，不至于正常烧到 2200K 解体）、熄火降温
        boolean burn = flight.isEngineBurning();
        double targetHeat = burn ? ENGINE_HOT_K : AMBIENT_K;
        double diff = targetHeat - this.heatK;
        if (Math.abs(diff) > 1.0E-6) {
            double step = Math.min(Math.abs(diff), burn ? HEAT_RATE_K_PER_TICK : COOL_RATE_K_PER_TICK);
            this.heatK += Math.signum(diff) * step;
        }

        // 5) KSP 口径四项损毁判定（撞击只在触地这一 tick 传入）
        double qPa = flight.lastQPa();
        double accelMps2 = flight.lastAccelMps2();
        RocketDamage.Result result = RocketDamage.checkAll(touchdown, this.heatK, qPa, accelMps2, LIMITS);
        if (result.destroyed()) {
            destroy(result);
            return;
        }

        // 6) 同步状态 + 世界位置：Y = padY + F(高度)；X/Z 沿真实对地轨迹积分位移（见 advanceVisualHorizontal）——
        //    世界里的火箭沿星图同一条轨迹飞行：升空、转弯、抛级都会实打实地横移，而不是钉在发射台上空只转模型
        setEngineOn(burn);
        setFuel((int) Math.round(flight.fuelFraction(stageMask()) * tank()));
        terminalTerrainFollow();
        applyFlightWorldPos();
        if (!flight.launched() && terminalLanding) {
            terminalLanding = false;
            double td = touchdown > 0.0 ? touchdown : flight.lastTouchdownMps(); // consumeTouchdown 会清空 lastTouchdownMps
            String bodyName = flight.centerBody().zhName();
            NewHorizonCore.LOG.info("[LunarRocket] 实机终端下降完成：{} id={} 在 {} 触地（落点 {} {}，触地速度 {} m/s，燃油保留）",
                    kind().zhName, getId(), this.level().dimension().location(),
                    fmt(this.getX()), fmt(this.getZ()), fmt(td));
            for (Entity pe : getPassengers()) {
                if (pe instanceof ServerPlayer sp) {
                    sendMsg(sp, String.format(java.util.Locale.ROOT,
                            "已实机着陆%s（触地 %.1f m/s，落点 %d, %d）：可下船挖矿",
                            bodyName, td, Mth.floor(this.getX()), Mth.floor(this.getZ())));
                }
            }
        }
        if (isDockedLeader()) {
            LunarRocketEntity follower = dockPartnerEntity();
            if (follower != null && follower.isDockedFollower()) {
                follower.syncDockedFromLeader(this);
            }
        }
        // 姿态：xRot = 偏离竖直的倾角（剔除盒用）；yRot 连续跟随航向（模型偏航朝飞行方向）
        // 倾倒状态固定 90° 躺地（渲染端用客户端平滑插值倒下去）。
        this.setXRot(this.toppled() ? 90.0F : (float) Mth.clamp(90.0 - flight.pitchDeg(), -30.0, 90.0));
        this.setYRot((float) (((flight.headingDeg() + 180.0) % 360.0 + 360.0) % 360.0));
        syncTelemetry();
        syncComputerHeartbeat();

        // 7) 升空到「入空高度」自动进入虚空维度表现层（2026-12-23 用户设定）：
        //    无大气天体 10 km、有大气天体 20 km —— 不再让火箭在星球维度里苦爬到 100 km。
        //    越过即交给 FlightBridge → VoidService 走溶解黑屏切入虚空，后续入轨/机动/返航全在虚空真实物理里进行；
        //    回落到该高度以下后重置，可再次自动进入。
        // 2026-12-24 用户要求：登月火箭与质子号必须同一高度自动进入虚空（主世界升空到 20 km）；
        // 其他天体仍按有无大气区分（有大气 20 km / 无大气 10 km）。
        double voidEntryAlt = flight.centerBody() == CelestialBodies.EARTH
                || (flight.atmosphere() != null && flight.atmosphere().hasAtmosphere())
                ? 20_000.0 : 10_000.0;
        if (escapeState() == 0 && !isDocked() && !orbitReadyNotified && flight.launched() && flight.altitude() >= voidEntryAlt) {
            if (FlightBridge.notifyOrbitReady(this, flight.captureState())) {
                orbitReadyNotified = true;
                NewHorizonCore.LOG.info("[LunarRocket] 到达入空高度：{} km（{}）→ 请求切入虚空表现层",
                        String.format("%.1f", flight.altitude() / 1000.0),
                        voidEntryAlt >= 20_000.0 ? "有大气 20 km" : "无大气 10 km");
            }
        } else if (orbitReadyNotified && flight.launched()
                && flight.altitude() < voidEntryAlt - 2_000.0) {
            orbitReadyNotified = false; // 回落到入空高度以下：清零，下次越线可再次自动进入
        }
    }

    /**
     * 登月火箭「没展开着陆腿落地会倒下」：触地且速度在安全着陆容限内时，如果还能看到二级（着陆腿装在二级底部）
     * 但着陆腿没有展开 → 标记倾倒：机体旋转 90° 躺地，发动机/程序锁定，不能再起飞。
     * 纯返回舱（二级已抛、只剩三级返回舱，靠降落伞着陆）不受影响。
     */
    private void maybeToppleLunar(double touchdownMps) {
        if (kind() != RocketKind.LUNAR || touchdownMps <= 0.0
                || touchdownMps > LIMITS.crashToleranceMps()) {
            return;
        }
        if (!lockToppled()) {
            return;
        }
        String msg = "⚠ 着陆腿未展开：登月火箭触地后倾倒（着陆腿应在抛离一级、二级接力后按 [L] 手动展开；电脑程序会自动展开）";
        for (Entity pe : getPassengers()) {
            if (pe instanceof ServerPlayer sp) {
                sendMsg(sp, msg);
            }
        }
        NewHorizonCore.LOG.info("[LunarRocket] {} 未展开着陆腿触地（{} m/s）→ 倾倒（二级仍在），锁定起飞",
                kind().zhName, fmt(touchdownMps));
    }

    /**
     * 进入倾倒锁定状态（未展开着陆腿就落地 / 钛扳手扶正 5 秒后仍未展开）：
     * 二级仍在位、且飞行状态与同步状态均显示着陆腿未展开时才生效（防误判：正常开腿/程序开腿绝不倾倒）。
     */
    private boolean lockToppled() {
        if (kind() != RocketKind.LUNAR || this.toppled()) {
            return false;
        }
        if ((this.stageMask() & RocketKind.LUNAR.stages()[1].bit()) == 0) {
            return false; // 二级已抛离：只剩返回舱伞降，不需要着陆腿
        }
        ensureFlight();
        // 防误判：飞行状态或已同步的渲染状态任一显示「着陆腿已展开」都绝不倾倒
        // （手动 [L] 展开、程序 phase7/终端自动展开、虚空带腿转场进来都以这两个状态为准）。
        if (flight == null || flight.gearDeployed() || this.gearDeployed()) {
            return false;
        }
        this.toppleGraceTicks = 0;
        this.setToppled(true);
        this.setThrottle(0);
        this.setAutopilot(false);
        this.setEngineOn(false);
        if (computer.armed) {
            computer.stop("火箭倾倒（着陆腿未展开）");
        }
        if (flight.launched()) {
            flight.setExternalGuidance(false);
        }
        return true;
    }

    /**
     * 沿原轨迹补算未 tick 的时间（区块卸载/未加载期间）：
     * 闭合轨道（近地点 &gt; 0）用解析 Kepler 传播 {@link LunarFlight#coastKepler}；亚轨道/大气段用无推力数值积分。
     *
     * @return true = 补算途中触地且撞击超限已解体
     */
    private boolean catchUp(long missedTicks) {
        if (missedTicks <= 0 || flight == null || !flight.launched()) {
            return false;
        }
        flight.setAtmosphere(PlanetAtmosphere.byDimensionId(this.level().dimension().location().toString()));
        LunarFlight.Orbit o = flight.orbit();
        if (o.bound && o.periAlt > 0.0) {
            double seconds = missedTicks * 0.05;
            double vg0 = flight.groundSpeedMps();
            boolean ok = flight.coastKepler(seconds);
            // 闭合轨道：实体在环绕发射台的轨道环上，按入轨比例旋转补算（与主循环同一视觉速度口径）
            double vgAvg = 0.5 * (vg0 + flight.groundSpeedMps());
            advanceRingCoast(seconds, vgAvg);
            if (ok) {
                NewHorizonCore.LOG.info("[LunarRocket] 离线补算（Kepler）：{} tick ≈ {} s，高度 {} km 星下点 {}/{}",
                        missedTicks, fmt(seconds), fmt(flight.altitude() / 1000.0), fmt(flight.latDeg()), fmt(flight.lonDeg()));
            }
            applyFlightWorldPos();
            return false;
        }
        // 亚轨道：无推力数值积分；每步最多 0.05 s，上限 144000 步（= 2 小时）
        int steps = (int) Math.min(missedTicks, 144_000L);
        for (int i = 0; i < steps; i++) {
            flight.step(0.05, stageMask(), 0, false);
            advanceVisualHorizontal(0.05);
            double td = flight.consumeTouchdown();
            if (td > 0.0) {
                maybeToppleLunar(td);
                RocketDamage.Result r = RocketDamage.checkAll(td, this.heatK, 0.0, 0.0, LIMITS);
                if (r.destroyed()) {
                    destroy(r);
                    return true;
                }
                break;
            }
        }
        applyFlightWorldPos();
        return false;
    }

    // ── 外部表现层交接接口（给虚空 + 实时三渲二动画系统用，见 FlightBridge）────────

    /** 世界实体是否处于外部表现层接管（冻结+不渲染）。 */
    public boolean externalView() {
        return entityData.get(EXTERNAL);
    }

    public void setExternalView(boolean external) {
        entityData.set(EXTERNAL, external);
    }

    /** 进入外部表现层：世界实体冻结且不渲染，外部动画层用 exportFlightState() 的状态接管推进。 */
    public void enterExternalView() {
        this.setExternalView(true);
        NewHorizonCore.LOG.info("[LunarRocket] 进入外部实时动画表现层（id={}，高度 {} km，远/近地点 {}/{} km）",
                this.getId(), fmt(altM() / 1000.0), fmt(apoM() / 1000.0), fmt(periM() / 1000.0));
    }

    /** 退出外部表现层：把动画层推进后的最新状态写回实体并恢复世界表现。 */
    public void exitExternalView(LunarFlight.State state) {
        importFlightState(state);
        this.setExternalView(false);
        this.lastGameTime = -1; // 下一 tick 以服务器时间为准，避免误补算
    }

    /**
     * 离开虚空时按星图存档记录完整恢复世界实体（无缝衔接）：飞行状态 + 分级掩码 + 油门 + 自动驾驶 +
     * 机动节点 / 引擎燃烧态；随后退出外部表现层，下一 tick 起实体沿同一条轨道继续积分。
     */
    public void applyVoyageRecord(LunarFlight.State state, int stageMask, int throttle, boolean autopilot,
                                  boolean nodeActive, double nodeTime, double dvP, double dvN, double dvR) {
        if (state == null) {
            return;
        }
        this.orbitReadyNotified = false; // 从虚空回写后允许再次越线自动进入
        this.setStageMask(stageMask & kind().allMask());
        this.setThrottle(throttle);
        this.setAutopilot(autopilot);
        if (this.externalView()) {
            this.exitExternalView(state);
        } else {
            this.importFlightState(state);
            this.lastGameTime = -1;
        }
        ensureFlight();
        flight.setAtmosphere(PlanetAtmosphere.byDimensionId(this.level().dimension().location().toString()));
        if (nodeActive && nodeTime > flight.missionTime() + 0.05) {
            flight.setNode(nodeTime, dvP, dvN, dvR);
        } else {
            flight.clearNode();
        }
        this.setEngineOn(flight.isEngineBurning());
        syncTelemetry();
        applyFlightWorldPos();
    }

    /** 导出完整飞行状态（3D 位置/速度、各级推进剂、任务时间、分级/姿态/AP）。 */
    public LunarFlight.State exportFlightState() {
        ensureFlight();
        return flight.captureState();
    }

    /** 写回完整飞行状态（不重置任务时间/推进剂/分级），同步遥测与世界位置。 */
    public void importFlightState(LunarFlight.State state) {
        if (state == null) {
            return;
        }
        ensureFlight();
        flight.setAtmosphere(PlanetAtmosphere.byDimensionId(this.level().dimension().location().toString()));
        flight.applyState(state);
        // 从写回的真实状态反推视觉水平位移：用对地偏移方向 × 上升视觉比例，并夹到环绕半径内
        double e = flight.groundEastM();
        double n = flight.groundNorthM();
        double d = Math.sqrt(e * e + n * n);
        if (d > 1.0E-6) {
            double r = Math.min(RING_R, VIS_SCALE_ASCENT * d);
            double ux = e / d, un = n / d;
            this.visEastBlocks = ux * r;
            this.visNorthBlocks = un * r;
            double cross = this.visEastBlocks * (-un) - (-this.visNorthBlocks) * ux;
            if (visRingDir == 0 && Math.abs(cross) > 1.0E-9) {
                visRingDir = cross > 0.0 ? 1 : -1;
            }
        }
        applyFlightWorldPos();
        syncTelemetry();
    }

    /** 当前是否在稳定闭合轨道（近地点 &gt; 0）。 */
    public boolean inStableOrbit() {
        ensureFlight();
        LunarFlight.Orbit o = flight.orbit();
        return o.bound && o.periAlt > 0.0;
    }

    /**
     * 残骸（被抛离分级）的简单物理：重力 + 气动阻力 + 原版移动 + 碰撞清零。
     * 阻力按「离发射台高度」衰减：低空横向速度迅速削掉（残骸落到箭体正后方加速下坠，
     * 不再匀速平移），120 格（≈120 km）以上近似真空、几乎无阻力。
     */
    private void tickDebrisPhysics() {
        Vec3 velocity = this.getDeltaMovement();
        // 与全局物理一致：碎片也按所在维度大气密度受阻力、按天体真实重力下落；真空/太空无气动、低重力
        double dragF = AtmosphericPhysics.dragFactor(this, 0.06);
        double horizKeep = dragF;
        double vertKeep = 0.5 + 0.5 * dragF;
        double gScale = AtmosphericPhysics.gravityFactor(this.level());
        velocity = new Vec3(velocity.x * horizKeep, velocity.y * vertKeep, velocity.z * horizKeep);
        velocity = velocity.add(0.0, -GRAVITY_BLOCKS_PER_TICK2 * gScale, 0.0);
        this.setDeltaMovement(velocity);
        double preVy = velocity.y;
        this.move(MoverType.SELF, velocity);
        if (this.verticalCollision) {
            // 触地：撞击速度超过容限 → 爆炸销毁；否则作为实体落在地上
            double impactMps = Math.abs(preVy) * 20.0;
            if (impactMps > LIMITS.crashToleranceMps()) {
                NewHorizonCore.LOG.info("[LunarRocket] 残骸 id={} 触地撞击 {} m/s > 容限 → 爆炸销毁",
                        this.getId(), fmt(impactMps));
                this.level().explode(this, this.getX(), this.getY() + 1.0, this.getZ(), 4.0F,
                        Level.ExplosionInteraction.NONE);
                if (this.level() instanceof ServerLevel dsl) {
                    RocketExplosionEntity.spawn(dsl, this.getX(), this.getY() + 0.8, this.getZ(),
                            3.2F, 0, this.getRandom().nextInt(0x3FFFFFFF), false);
                }
                this.discard();
                return;
            }
            velocity = new Vec3(velocity.x, 0.0, velocity.z);
        }
        if (this.horizontalCollision) {
            velocity = new Vec3(0.0, velocity.y, 0.0);
        }
        if (this.verticalCollision || this.horizontalCollision) {
            this.setDeltaMovement(velocity);
        }
    }

    /** 把飞行模型的最新状态写进同步数据（客户端 HUD 每帧读取）。 */
    private void syncTelemetry() {
        if (flight == null) {
            return;
        }
        LunarFlight.Orbit o = flight.updateOrbit();
        int mask = stageMask();
        double[] p = flight.propSnapshot();
        entityData.set(ALT_M, (float) flight.altitude());
        entityData.set(SPEED_MPS, (float) flight.speed());
        entityData.set(VSPEED_MPS, (float) flight.verticalSpeed());
        entityData.set(APO_M, (float) o.apoAlt);
        entityData.set(PERI_M, (float) o.periAlt);
        entityData.set(TO_APO_S, (float) o.timeToApoSec);
        entityData.set(PERIOD_S, (float) o.periodSec);
        entityData.set(ORBIT_A_M, (float) o.semiMajor);
        entityData.set(ECC, (float) o.ecc);
        entityData.set(TRUE_ANOM, (float) o.trueAnomalyDeg);
        entityData.set(THETA_DEG, (float) Math.toDegrees(flight.theta()));
        entityData.set(PITCH, (float) flight.pitchDeg());
        entityData.set(HEADING, (float) flight.headingDeg());
        entityData.set(DV_S1, (float) flight.dvStage(0, mask));
        entityData.set(DV_S2, (float) flight.dvStage(1, mask));
        entityData.set(DV_S3, (float) flight.dvStage(2, mask));
        entityData.set(DV_TOTAL, (float) flight.dvTotal(mask));
        entityData.set(TWR, (float) flight.currentTwr(mask, throttle()));
        entityData.set(MISSION_T, (float) flight.missionTime());
        entityData.set(PHASE_NOW, (float) flight.moonPhaseNowDeg());
        entityData.set(PHASE_REQ, (float) LunarFlight.requiredPhaseDeg());
        entityData.set(WINDOW_S, (float) flight.secondsToWindow(o));
        entityData.set(IMPACT_S, (float) o.impactSec);
        entityData.set(IMPACT_KM, (float) (o.impactRangeM / 1000.0));
        entityData.set(AP_DONE, flight.isApDone());
        entityData.set(ACTIVE_STAGE, flight.activeStage());
        entityData.set(ACCEL_G, (float) (flight.lastAccelMps2() / 9.80665));
        entityData.set(Q_PA, (float) flight.lastQPa());
        entityData.set(INCL_DEG, (float) o.inclinationDeg);
        entityData.set(LAUNCHED, flight.launched());
        entityData.set(SUB_LAT, (float) flight.latDeg());
        entityData.set(SUB_LON, (float) flight.lonDeg());
        entityData.set(GND_SPEED, (float) flight.groundSpeedMps());
        entityData.set(PX_M, (float) flight.px());
        entityData.set(PY_M, (float) flight.py());
        entityData.set(PZ_M, (float) flight.pz());
        entityData.set(VX_MS, (float) flight.vx());
        entityData.set(VY_MS, (float) flight.vy());
        entityData.set(VZ_MS, (float) flight.vz());
        entityData.set(NODE_ACTIVE, flight.nodeActive());
        entityData.set(NODE_T, (float) flight.nodeTime());
        entityData.set(NODE_DVP, (float) flight.nodeDvP());
        entityData.set(NODE_DVN, (float) flight.nodeDvN());
        entityData.set(NODE_DVR, (float) flight.nodeDvR());
        entityData.set(NODE_REM, (float) flight.nodeRemaining());
        entityData.set(CHUTE_DEPLOYED, flight.chuteDeployed());
        entityData.set(CHUTE_FILL, (float) flight.chuteFill());
        entityData.set(SHIELD_DMG, (float) flight.shieldDamage());
        entityData.set(GEAR_DEPLOYED, flight.gearDeployed());
        entityData.set(CENTER_ID, flight.centerBody().id());
    }

    // ── HUD 遥测读取 ────────────────────────────────────────────────────────

    public double altM() {
        return entityData.get(ALT_M);
    }

    public double speedMps() {
        return entityData.get(SPEED_MPS);
    }

    public double vspeedMps() {
        return entityData.get(VSPEED_MPS);
    }

    public double apoM() {
        return entityData.get(APO_M);
    }

    public double periM() {
        return entityData.get(PERI_M);
    }

    public double toApoS() {
        return entityData.get(TO_APO_S);
    }

    public double periodS() {
        return entityData.get(PERIOD_S);
    }

    public double ecc() {
        return entityData.get(ECC);
    }

    public double trueAnomDeg() {
        return entityData.get(TRUE_ANOM);
    }

    public double thetaDeg() {
        return entityData.get(THETA_DEG);
    }

    public float pitchDeg() {
        return entityData.get(PITCH);
    }

    public float headingDeg() {
        return entityData.get(HEADING);
    }

    public float dvS1() {
        return entityData.get(DV_S1);
    }

    public float dvS2() {
        return entityData.get(DV_S2);
    }

    public float dvS3() {
        return entityData.get(DV_S3);
    }

    public float dvTotal() {
        return entityData.get(DV_TOTAL);
    }

    public float twr() {
        return entityData.get(TWR);
    }

    public double missionT() {
        return entityData.get(MISSION_T);
    }

    public float phaseNow() {
        return entityData.get(PHASE_NOW);
    }

    public float phaseReq() {
        return entityData.get(PHASE_REQ);
    }

    public double windowS() {
        return entityData.get(WINDOW_S);
    }

    public double impactS() {
        return entityData.get(IMPACT_S);
    }

    public double impactKm() {
        return entityData.get(IMPACT_KM);
    }

    public boolean apDone() {
        return entityData.get(AP_DONE);
    }

    public int activeStage() {
        return entityData.get(ACTIVE_STAGE);
    }

    public float accelG() {
        return entityData.get(ACCEL_G);
    }

    public float qPa() {
        return entityData.get(Q_PA);
    }

    public float inclDeg() {
        return entityData.get(INCL_DEG);
    }

    public boolean launched() {
        return entityData.get(LAUNCHED);
    }

    /** 星下点纬度（度，相对赤道；北正）。 */
    public float subLatDeg() {
        return entityData.get(SUB_LAT);
    }

    /** 星下点经度（度，相对发射点；东正）。 */
    public float subLonDeg() {
        return entityData.get(SUB_LON);
    }

    /** 星下点对地速度（m/s）。 */
    public float groundSpeedMps() {
        return entityData.get(GND_SPEED);
    }

    // ── 星图读取：惯性系状态 / 机动节点 ──────────────────────────────────────

    /** 惯性系位置 X（m，地心，X=发射点东）。 */
    public double flightPx() {
        return entityData.get(PX_M);
    }

    public double flightPy() {
        return entityData.get(PY_M);
    }

    public double flightPz() {
        return entityData.get(PZ_M);
    }

    public double flightVx() {
        return entityData.get(VX_MS);
    }

    public double flightVy() {
        return entityData.get(VY_MS);
    }

    public double flightVz() {
        return entityData.get(VZ_MS);
    }

    /** 当前飞行状态快照（客户端星图/预报轨迹用；prop 置 0 仅用于几何，不用于推进/Δv 计算）。 */
    public LunarFlight.State flightStateForMap() {
        return new LunarFlight.State(flightPx(), flightPy(), flightPz(),
                flightVx(), flightVy(), flightVz(), 0.0, 0.0, 0.0,
                missionT(), launched(), apDone(), pitchDeg(), headingDeg(),
                0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0,
                chuteDeployed(), chuteFill(), entityData.get(SHIELD_DMG),
                entityData.get(CENTER_ID), gearDeployed());
    }

    public String centerId() {
        return entityData.get(CENTER_ID);
    }

    /** 实机终端下降（目标维度 1km/3km 实机下降 / 地球卡门线再入）：按真实方块地面反馈 AGL 的标志。 */
    private boolean terminalLanding = false;
    /** 2026-12-27：由发射台方块实体化且尚未起飞——四角夹臂登乘限制只对它生效（星球着陆器/返回舱不受限）。 */
    private boolean padArmed = false;
    /** 本次下降是否属于「从太空返航回到地球」（落地后玩家离开→返回舱变回方块状态）。 */
    private boolean returnedFromFlight = false;
    /** 终端显示高度压缩比（1=用 altitudeToBlocks；地球 100 km 再入时按维度上限等比压缩显示，物理高度不变）。 */
    private double terminalVisualScale = 1.0;

    public boolean terminalLanding() {
        return terminalLanding;
    }

    /** 着陆腿是否已展开（同步自飞行状态；主世界渲染器据此切换旧版落月构型模型）。 */
    public boolean gearDeployed() {
        return entityData.get(GEAR_DEPLOYED);
    }

    /** 登月火箭是否因未展开着陆腿着陆而倾倒（倒下）。 */
    public boolean toppled() {
        return entityData.get(TOPPLED);
    }

    /** 质子号是否已抛弃着陆级、只留返回舱再入（渲染/伞降用它）。 */
    public boolean capsuleOnly() {
        return entityData.get(CAPSULE_ONLY);
    }

    /** 质子号是否已抛弃三级推进级、仅荷载段（着陆器）飞行（渲染 proton_*_landed）。 */
    public boolean payloadOnly() {
        return entityData.get(PAYLOAD_ONLY);
    }

    /** 紧急逃逸状态：0=无 1=逃逸弹射中（带逃逸塔驾驶舱） 2=已抛塔仅普通驾驶舱。 */
    public int escapeState() {
        return entityData.get(ESCAPE_STATE);
    }

    public void setEscapeState(int value) {
        entityData.set(ESCAPE_STATE, Math.max(0, Math.min(2, value)));
    }

    /** 逃逸弹射剩余 tick（5 秒 = 100）。 */
    public int escapeTicks() {
        return entityData.get(ESCAPE_TICKS);
    }

    public void setEscapeTicks(int value) {
        entityData.set(ESCAPE_TICKS, Math.max(0, Math.min(ESCAPE_EJECT_TICKS, value)));
    }

    /** 是否为紧急逃逸分出的特殊残骸。 */
    public boolean escapeRemnant() {
        return entityData.get(ESCAPE_REMNANT);
    }

    public void setEscapeRemnant(boolean value) {
        entityData.set(ESCAPE_REMNANT, value);
    }

    /** 逃逸/返回舱阶段实体锚点（供客户端烟雾定位用）。 */
    public double escapeAnchorBlocks() {
        return visualAnchorBlocks();
    }

    /**
     * 当前逃逸模型的最高点（模型底以上像素，用于塔顶白烟定位）：
     * state1 = 逃逸塔+驾驶舱复合模型 → 塔顶；state2 = 抛塔后普通驾驶舱 → 舱顶。
     */
    public double escapeModelTopPx() {
        boolean proton = kind() == RocketKind.PROTON;
        if (escapeState() == 1) {
            if (!proton) {
                return 73.0; // lunar_escape_capsule 顶 y69 − 底(-4)
            }
            return variant() == 1 ? 38.3 : 46.3; // 金星/火星逃逸塔顶
        }
        if (!proton) {
            return 57.0; // lunar_rocket 顶 53 − 底(-4)
        }
        return variant() == 1 ? 79.0 : 89.0; // proton_*_return 顶
    }

    /** 伞衣挂点（驾驶舱顶，模型底以上像素；复合模型同样取返回舱顶，不取塔顶）。 */
    public double escapeCanopyTopPx() {
        if (kind() == RocketKind.PROTON) {
            return variant() == 1 ? 79.0 : 89.0;
        }
        return 57.0;
    }

    public void setPayloadOnly(boolean value) {
        entityData.set(PAYLOAD_ONLY, value);
    }

    /** 执行「抛弃三级推进级、仅荷载段」：保留三级位（驾驶舱/推进剂视为荷载段自带），切换荷载段质量与外观。 */
    public void enterPayloadOnly() {
        if (this.kind() != RocketKind.PROTON || capsuleOnly()) {
            return; // 已进入仅返回舱态：荷载段（着陆器）已被抛弃，不能反向覆盖
        }
        if (this.flight != null) {
            this.flight.setPayloadOnly(true);
        }
        this.setPayloadOnly(true);
        this.padArmed = false;
        syncTelemetry();
        if (!this.level().isClientSide) {
            NewHorizonCore.LOG.info("[LunarRocket] {} 抛弃三级推进级 → 仅荷载段（着陆器）飞行（id={}）",
                    this.kind().zhName, getId());
        }
    }

    /** 手动/程序抛弃三级推进级（仅剩三级时）：只切换荷载段状态，不丢失驾驶舱位；可选生成三级残骸。 */
    private void separateStage3ToPayload() {
        if (this.level().isClientSide || kind() != RocketKind.PROTON || payloadOnly()) {
            return;
        }
        if ((stageMask() & 4) == 0) {
            return;
        }
        enterPayloadOnly();
        // 三级推进级残骸（视觉）：生成一个独立残骸实体，20 秒后销毁
        if (level() instanceof ServerLevel sl) {
            LunarRocketEntity debris = NHEntities.LUNAR_ROCKET.get().create(sl);
            if (debris != null) {
                double yawRad = Math.toRadians(this.getYRot());
                debris.moveTo(this.getX() + Math.cos(yawRad) * 1.2, this.getY() - 2.0,
                        this.getZ() + Math.sin(yawRad) * 1.2, this.getYRot(), 0.0F);
                debris.setYHeadRot(this.getYRot());
                debris.setKind(this.kindId());
                debris.setVariant(this.variant());
                debris.setStageMask(4);
                debris.setDebris(true);
                debris.noPhysics = true;
                sl.addFreshEntity(debris);
            }
        }
    }

    public void setCapsuleOnly(boolean value) {
        entityData.set(CAPSULE_ONLY, value);
    }

    /** 执行「抛弃着陆级、仅返回舱」：清掉三级推进剂，切换返回舱质量与外观。 */
    public void enterCapsuleOnly() {
        if (this.level().isClientSide) {
            return;
        }
        if (this.kind() != RocketKind.PROTON || this.flight == null) {
            return;
        }
        if (!this.hasStage(RocketKind.PROTON.stages()[2])) {
            return;
        }
        this.flight.setCapsuleOnly(true); // 同时清 payloadOnly（互斥）
        this.setPayloadOnly(false);
        this.setCapsuleOnly(true);
        this.padArmed = false;
        syncTelemetry();
        NewHorizonCore.LOG.info("[LunarRocket] {} 抛弃着陆级 → 仅返回舱再入（id={}）",
                this.kind().zhName, getId());
    }

    public void setToppled(boolean value) {
        entityData.set(TOPPLED, value);
    }

    public boolean chuteDeployed() {
        return entityData.get(CHUTE_DEPLOYED);
    }

    public float chuteFill() {
        return entityData.get(CHUTE_FILL);
    }

    // ── 对接状态（同步字段 + 服务端 UUID 链接）────────────────────────────────

    public int dockRole() {
        return entityData.get(DOCK_ROLE);
    }

    public boolean isDockedLeader() {
        return dockRole() == 1;
    }

    public boolean isDockedFollower() {
        return dockRole() == 2;
    }

    public boolean isDocked() {
        return dockRole() != 0;
    }

    public int dockPartnerId() {
        return entityData.get(DOCK_PARTNER_ID);
    }

    public int dockPartnerVariant() {
        return entityData.get(DOCK_PARTNER_VARIANT);
    }

    public int dockPartnerMask() {
        return entityData.get(DOCK_PARTNER_MASK);
    }

    public float shieldDamage() {
        return entityData.get(SHIELD_DMG);
    }

    public UUID dockPartnerUuid() {
        return dockPartnerUuid;
    }

    /** 服务端解析对接搭档实体（同一维度）；不存在返回 null。 */
    public LunarRocketEntity dockPartnerEntity() {
        if (dockPartnerUuid == null || !(this.level() instanceof ServerLevel sl)) {
            return null;
        }
        try {
            Entity e = sl.getEntity(dockPartnerUuid);
            return e instanceof LunarRocketEntity r && r != this ? r : null;
        } catch (Throwable t) {
            return null;
        }
    }

    public boolean isDockedWith(LunarRocketEntity other) {
        return other != null && dockPartnerUuid != null && dockPartnerUuid.equals(other.getUUID());
    }

    /** 只有质子号（火星/金星两款载荷）有对接口；登月火箭没有。 */
    public boolean hasDockingPort() {
        return kind() == RocketKind.PROTON;
    }

    public int chargeCapacity() {
        return Math.max(1, Math.max(kind().tier.cells(), outfit().cells(kind().tier)));
    }

    /** 是否应参与多人共享 / 碰撞检测（服务端：在飞、非残骸、非无人坠落、非外部冻结、非销毁中）。 */
    public boolean sharingCandidate() {
        if (this.level().isClientSide || isRemoved() || isDebris() || abandoned() || destroying || externalView()) {
            return false;
        }
        ensureFlight();
        return flight != null && flight.launched();
    }

    /** 是否参与高速碰撞检测（含已着陆在发射台/地面的火箭、在飞火箭；不含残骸/无人坠落/外部冻结/销毁中）。 */
    public boolean collisionCandidate() {
        if (this.level().isClientSide || isRemoved() || isDebris() || abandoned() || destroying || externalView()) {
            return false;
        }
        ensureFlight();
        return flight != null;
    }

    /** 该火箭当前总质量（kg，含对接搭档）；供组合体/共享/燃料交换用。 */
    public double flightTotalMassKg() {
        ensureFlight();
        return flight.totalMassKg(stageMask());
    }

    public boolean nodeActive() {
        return entityData.get(NODE_ACTIVE);
    }

    /** 机动节点绝对任务时间（s）；未激活为 -1。 */
    public double nodeTime() {
        return entityData.get(NODE_T);
    }

    public float nodeDvP() {
        return entityData.get(NODE_DVP);
    }

    public float nodeDvN() {
        return entityData.get(NODE_DVN);
    }

    public float nodeDvR() {
        return entityData.get(NODE_DVR);
    }

    /** 节点剩余 Δv 总大小（m/s，点火中递减）。 */
    public float nodeRemaining() {
        return entityData.get(NODE_REM);
    }

    /**
     * 爆炸解体（KSP：撞击超 crashTolerance / 过热超 maxTemp / 气动过载超 Max-Q / 过载超 g 容限）。
     * 乘员殉爆、实体销毁、不留方块（不可逆）。爆炸只做视听与范围伤害，不破坏方块。
     */
    public void destroy(RocketDamage.Result result) {
        if (this.level().isClientSide || this.isRemoved()) {
            return;
        }
        LunarRocketEntity dockedPartner = dockPartnerEntity();
        this.clearDockLink();
        if (dockedPartner != null && !dockedPartner.isRemoved() && !dockedPartner.destroying) {
            dockedPartner.clearDockLink();
            dockedPartner.destroy(result); // 对接组合体一起损毁（搭档自己的爆炸与乘员殉爆）
        }
        this.destroying = true; // 殉爆弹出的乘员不算「离开火箭」，不触发无人坠落
        ServerLevel level = (ServerLevel) this.level();
        double cx = this.getX();
        double cy = this.getY() + Math.max(1.0, this.getBbHeight() * 0.35);
        double cz = this.getZ();

        List<Entity> riders = List.copyOf(this.getPassengers());
        for (Entity rider : riders) {
            if (rider instanceof ServerPlayer sp && !sp.isCreative() && !sp.isSpectator()) {
                sp.hurt(level.damageSources().explosion(this, this), 1000.0F);
            }
        }
        this.ejectPassengers();
        level.explode(this, cx, cy, cz, 7.0F, false, Level.ExplosionInteraction.NONE);
        spawnDestructionFx(level, cx, cy, cz);
        NewHorizonCore.LOG.info("[LunarRocket] 火箭解体：cause={} value={} limit={} @({}, {}, {})",
                result.cause(), fmt(result.value()), fmt(result.limit()), fmt(cx), fmt(cy), fmt(cz));
        this.discard();
    }

    /**
     * 高速碰撞爆炸解体（2026-12-22 用户要求）：强行杀死驾驶员与全部乘客（含创造模式玩家），
     * 爆炸特效 + 实体销毁；对接组合体的其他成员由调用方（SharedFlightsService / VoidService）同时处理。
     */
    public void destroyByCollision(String desc) {
        if (this.level().isClientSide || this.isRemoved()) {
            return;
        }
        this.destroying = true;
        this.clearDockLink();
        ServerLevel level = (ServerLevel) this.level();
        double cx = this.getX();
        double cy = this.getY() + Math.max(1.0, this.getBbHeight() * 0.35);
        double cz = this.getZ();
        List<Entity> riders = List.copyOf(this.getPassengers());
        DamageSource src = level.damageSources().explosion(this, this);
        for (Entity rider : riders) {
            if (rider instanceof ServerPlayer sp) {
                killPlayerForce(sp, src);
            } else if (rider instanceof net.minecraft.world.entity.LivingEntity le) {
                le.kill();
            }
        }
        this.ejectPassengers();
        level.explode(this, cx, cy, cz, 7.0F, false, Level.ExplosionInteraction.NONE);
        spawnDestructionFx(level, cx, cy, cz);
        NewHorizonCore.LOG.info("[LunarRocket] 高速碰撞爆炸：id={} {} @({}, {}, {})",
                getId(), desc == null ? "" : desc, fmt(cx), fmt(cy), fmt(cz));
        this.discard();
    }

    /** 强制击杀玩家（无视创造模式/无敌）：先走正常伤害，仍存活则直接 kill()（触发原版死亡界面与重生）。 */
    public static void killPlayerForce(ServerPlayer sp, DamageSource src) {
        if (sp == null) {
            return;
        }
        try {
            sp.hurt(src, Float.MAX_VALUE);
        } catch (Throwable ignored) {
        }
        if (sp.isAlive()) {
            try {
                sp.kill();
            } catch (Throwable ignored) {
                sp.setHealth(0.0F);
            }
        }
    }

    /**
     * 整箭爆炸特效簇：1 个主爆（大白闪/巨型火球/烟柱/冲击波）+ 沿箭体纵横向错开的 5 个次级殉爆
     * （不同延迟与尺寸），配合服务端分层音效与持续粒子。纯表现、不造成二次伤害。
     */
    private void spawnDestructionFx(ServerLevel level, double cx, double cy, double cz) {
        float h = Math.max(4.0F, this.getBbHeight());
        int seed = this.getRandom().nextInt(0x3FFFFFFF);
        double yaw = Math.toRadians(this.getYRot());
        // 箭体局部横向（垂直于朝向的水平轴），让殉爆沿箭体两侧展开而不是排成一条直线
        double perpX = -Math.sin(yaw);
        double perpZ = Math.cos(yaw);
        RocketExplosionEntity.spawn(level, cx, cy, cz, 7.6F, 0, seed, true);
        RocketExplosionEntity.spawn(level, cx, cy + h * 0.27, cz, 4.8F, 2, seed + 17, false);
        RocketExplosionEntity.spawn(level, cx, cy - h * 0.25, cz, 5.2F, 3, seed + 59, false);
        RocketExplosionEntity.spawn(level, cx + perpX * 1.15, cy + h * 0.10, cz + perpZ * 1.15,
                4.0F, 4, seed + 101, false);
        RocketExplosionEntity.spawn(level, cx - perpX * 1.25, cy - h * 0.08, cz - perpZ * 1.25,
                4.2F, 6, seed + 173, false);
        RocketExplosionEntity.spawn(level, cx + perpX * 0.6, cy + h * 0.40, cz + perpZ * 0.6,
                3.2F, 8, seed + 227, false);
    }

    private static String fmt(double v) {
        return String.format("%.2f", v);
    }

    // ── 分级分离 ─────────────────────────────────────────────────────────────

    /**
     * 按本型号抛离顺序（登月：逃逸塔 → 一级 → 二级；质子号：一级 → 二级；载人段永不抛）抛掉下一个分级。
     *
     * @return 新生成的被抛离段实体；没有可抛分级时返回 null
     */
    public LunarRocketEntity jettisonNext() {
        return jettisonBit(0);
    }

    /** 抛离指定分级位（电脑自适应抛级带明确位；0 = 按抛离顺序取第一个在位可抛级）。 */
    public LunarRocketEntity jettisonBit(int bit) {
        if (this.level().isClientSide) {
            return null;
        }
        // 2026-12-24：质子号只剩三级时，手动「抛弃」= 分离三级推进级、仅荷载段继续（不再生成带着陆器的残骸）
        if (kind() == RocketKind.PROTON && !payloadOnly() && (stageMask() & 3) == 0 && (stageMask() & 4) != 0
                && (bit == 0 || bit == 4 || bit == 32)) {
            separateStage3ToPayload();
            return null;
        }
        if (bit != 0) {
            for (RocketKind.StageDef d : kind().stages()) {
                if (d.bit() == bit && this.hasStage(d) && d.jettisonable()) {
                    return this.jettison(d);
                }
            }
        }
        for (RocketKind.StageDef spec : kind().jettisonOrder()) {
            if (this.hasStage(spec)) {
                return this.jettison(spec);
            }
        }
        return null;
    }

    /**
     * 分离指定分级：1 个实体拆成 2 个实体 ——
     * 本体去掉该分级位（继续带着上级飞行 / 存在）；被抛离段生成独立残骸实体（同一位置 = 本体原点 +
     * 该段偏移，带分离冲量，20 秒后销毁）。
     */
    public LunarRocketEntity jettison(RocketKind.StageDef spec) {
        if (this.level().isClientSide || spec == null || !spec.jettisonable() || !this.hasStage(spec)) {
            return null;
        }
        ServerLevel level = (ServerLevel) this.level();
        float yaw = this.getYRot();
        int newMask = this.stageMask() & ~spec.bit();
        // 2026-12-24：与 VoidService 同口径——质子号整流罩随一级分离一并抛离（主世界实体路径也做，避免整箭外观残留）
        if (kind() == RocketKind.PROTON && "stage1".equals(spec.id())) {
            RocketKind.StageDef f = kind().fairing();
            if (f != null && (newMask & f.bit()) != 0) {
                newMask &= ~f.bit();
            }
        }
        double oldCenterPx = kind().centerPx(this.stageMask());
        double specCenterPx = (spec.offsetPx() + spec.topPx()) * 0.5;
        double stageCenterY = this.getY() + (specCenterPx - oldCenterPx) / 16.0;
        this.setStageMask(newMask);
        if (this.flight != null) {
            if (spec.engineIndex() >= 0) {
                this.flight.jettison(spec.engineIndex());
            }
            this.flight.dropAbsentStages(newMask);
        }
        // 剩余构型变化 → 视觉重心/旋转支点回到新的剩余分级栈中心（世界位置同步重锚，箭底高度不变）
        if (this.padYSet && this.flight != null) {
            applyFlightWorldPos();
        }

        LunarRocketEntity debris = NHEntities.LUNAR_ROCKET.get().create(level);
        if (debris == null) {
            // 极端情况（实体类型未注册成功）：把分级位还回去，别丢级
            this.setStageMask(this.stageMask() | spec.bit());
            return null;
        }
        // 侧向偏移生成：贴着箭体正上/正下生成会被发射架卡住（"浮空"），先挪开 1.2 格再飞
        double yawRad0 = Math.toRadians(yaw);
        double offX = Math.cos(yawRad0) * 1.2;
        double offZ = Math.sin(yawRad0) * 1.2;
        debris.moveTo(this.getX() + offX, stageCenterY, this.getZ() + offZ, yaw, 0.0F);
        debris.setYHeadRot(yaw);
        debris.setKind(this.kindId());
        debris.setVariant(this.variant());
        debris.setStageMask(spec.bit());
        debris.setDebris(true);
        debris.noPhysics = true; // 前 6 tick 穿透碰撞，确保脱离箭体/发射架（tick 里恢复）
        debris.setEngineOn(false);
        debris.setFuel(this.fuel());
        debris.setCharge(this.charge());
        debris.setOutfitCode(this.outfitCode());
        debris.heatK = this.heatK;
        debris.padY = this.padY; // 残骸按离发射台高度算气动阻力

        Vec3 separation = this.separationImpulse(spec);
        debris.setDeltaMovement(separation);
        this.setDeltaMovement(separation.scale(-0.2));

        level.addFreshEntity(debris);

        // 分离点：在世界里的该段结合面附近放特效与声音（逃逸塔从顶部弹开，其余段在段顶）
        double sepY = this.getY() + (spec.offsetPx() - oldCenterPx) / 16.0 + (spec.engineIndex() < 0 ? 0.0 : 1.5);
        level.playSound(null, this.getX(), sepY, this.getZ(), SoundEvents.FIREWORK_ROCKET_LAUNCH,
                SoundSource.NEUTRAL, 1.0F, 0.8F);
        level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, this.getX(), sepY, this.getZ(),
                18, 0.7, 0.5, 0.7, 0.02);
        NewHorizonCore.LOG.info("[LunarRocket] {} 抛离 {}：本体剩余掩码=0x{}，残骸 id={}",
                kind().zhName, spec.id(), Integer.toHexString(this.stageMask()), debris.getId());
        return debris;
    }

    /** 分离冲量（格/tick）：箭体串联段向下推离；逃逸塔（engineIndex &lt; 0）向上 + 侧向弹开（避让返回舱）。 */
    private Vec3 separationImpulse(RocketKind.StageDef spec) {
        if (spec.engineIndex() < 0) {
            double yawRad = Math.toRadians(this.getYRot());
            double rightX = Math.cos(yawRad);
            double rightZ = Math.sin(yawRad);
            // 3 格/s 侧向弹开（原 1.2 格/s 太慢，看起来像贴着箭体平移）
            return new Vec3(rightX * 0.15, 0.05, rightZ * 0.15);
        }
        return new Vec3(0.0, -0.12, 0.0);
    }

    // ── 紧急逃逸（2026-12-25）：逃逸塔带着驾驶舱高速弹射 5 秒 ──────────────────

    /**
     * 启动紧急逃逸（特殊分级）：仅驾驶位、仅手操（电脑未执行程序、自动驾驶关闭）、逃逸塔仍在位。
     * <ul>
     *   <li>分出特殊残骸：登月 = 一级+二级（无驾驶舱/逃逸塔/模块）；质子号 = 带整流罩的箭体（无驾驶舱/逃逸塔）；</li>
     *   <li>本体转为「逃逸塔 + 驾驶舱」复合模型，径向高速弹射 5 秒（{@link #ESCAPE_EJECT_TICKS}）；</li>
     *   <li>5 秒后抛塔（模型变回普通驾驶舱）：星球实体维度瞬间开伞，虚空维度不开伞。</li>
     * </ul>
     */
    public boolean startEscape(ServerPlayer player) {
        if (this.level().isClientSide || player == null || isRemoved() || isDebris() || abandoned()
                || destroying || externalView()) {
            return false;
        }
        if (!isDriver(player)) {
            return false;
        }
        if (escapeState() != 0) {
            sendMsg(player, "紧急逃逸已经启动过了");
            return false;
        }
        if ((stageMask() & 8) == 0) {
            sendMsg(player, "逃逸塔已经被抛离，无法启动紧急逃逸");
            return false;
        }
        if (isDocked()) {
            sendMsg(player, "对接组合体不能启动紧急逃逸：请先按 G 解除对接");
            return false;
        }
        if (autopilot() || (hasComputer() && computer.armed)) {
            sendMsg(player, "只有手操模式（关闭自动驾驶、电脑未执行程序）才能使用紧急逃逸");
            return false;
        }
        ensureFlight();
        if (flight == null) {
            return false;
        }
        ServerLevel level = (ServerLevel) this.level();
        RocketKind k = kind();
        int oldMask = stageMask();
        double oldAnchor = visualAnchorBlocks();
        int remMask;
        if (k == RocketKind.PROTON) {
            remMask = k.stages()[0].bit() | k.stages()[1].bit() | k.stages()[2].bit() | k.stages()[3].bit();
        } else {
            remMask = k.stages()[0].bit() | k.stages()[1].bit();
        }
        // ① 分出特殊残骸（原地不动，实体原点 = 模型底部基准）
        LunarRocketEntity rem = NHEntities.LUNAR_ROCKET.get().create(level);
        if (rem != null) {
            double baseY = this.getY() - oldAnchor;
            // 残骸实体原点 = 剩余箭体视觉重心（最低点以上 (topPx-bottomPx)/32 格），与渲染平移一致
            double remAnchor = (k.topPx(remMask) - k.bottomPx(remMask)) / 32.0;
            rem.moveTo(this.getX(), baseY + remAnchor, this.getZ(), this.getYRot(), 0.0F);
            rem.setYHeadRot(this.getYRot());
            rem.setKind(this.kindId());
            rem.setVariant(this.variant());
            rem.setOutfitCode(this.outfitCode());
            rem.setStageMask(remMask);
            rem.setDebris(true);
            rem.setEscapeRemnant(true);
            rem.setEngineOn(false);
            rem.setThrottle(0);
            rem.setAutopilot(false);
            rem.setFuel(0);
            rem.setCharge(0);
            rem.noPhysics = true;
            rem.lifeTicks = 0;
            level.addFreshEntity(rem);
        }
        // ② 本体立即停火并解除电脑/自动驾驶/节点
        setThrottle(0);
        setAutopilot(false);
        setEngineOn(false);
        pendingPitchInput = 0;
        pendingYawInput = 0;
        if (computer != null) {
            computer.armed = false;
            computer.phase = 0;
            computer.stop("紧急逃逸：电脑已解除，改由逃逸塔接管");
        }
        flight.setExternalGuidance(false);
        flight.clearNode();
        // ③ 本体转为「逃逸塔 + 驾驶舱」：只留驾驶舱位（4），给径向高速弹射初速
        setEscapeState(1);
        setEscapeTicks(ESCAPE_EJECT_TICKS);
        setStageMask(k.stages()[2].bit());
        setCapsuleOnly(true);
        LunarFlight.State st = flight.captureState();
        double px = st.px(), py = st.py(), pz = st.pz();
        double norm = Math.sqrt(px * px + py * py + pz * pz);
        if (norm < 1.0) {
            norm = Math.max(1.0, LunarFlight.R_EARTH);
        }
        double ux = px / norm, uy = py / norm, uz = pz / norm;
        double vx = st.vx(), vy = st.vy(), vz = st.vz();
        double vr = vx * ux + vy * uy + vz * uz;
        if (vr < ESCAPE_EJECT_SPEED_MPS) {
            double add = ESCAPE_EJECT_SPEED_MPS - vr;
            vx += ux * add;
            vy += uy * add;
            vz += uz * add;
        }
        LunarFlight.State ns = new LunarFlight.State(px, py, pz, vx, vy, vz,
                0.0, 0.0, 0.0, st.missionTime(), true, true, 90.0, st.headingDeg(),
                0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0,
                false, 0.0, 0.0, st.centerId(), st.gearDeployed());
        flight.applyState(ns);
        flight.setCapsuleOnly(true);
        this.heatK = AMBIENT_K;
        this.orbitReadyNotified = true; // 逃逸驾驶舱不再自动进入虚空表现层
        this.lastGameTime = level.getGameTime();
        syncTelemetry();
        sendMsg(player, "紧急逃逸启动！逃逸塔带着驾驶舱高速弹射 5 秒……");
        level.playSound(null, this.getX(), this.getY(), this.getZ(), SoundEvents.FIREWORK_ROCKET_LAUNCH,
                SoundSource.NEUTRAL, 1.6F, 1.25F);
        NewHorizonCore.LOG.info("[LunarRocket] {} 紧急逃逸：id={} 原掩码=0x{} → 驾驶舱 0x{}；残骸 id={} 掩码=0x{}（{} 高空 {} km）",
                k.zhName, getId(), Integer.toHexString(oldMask), Integer.toHexString(stageMask()),
                rem != null ? rem.getId() : -1, Integer.toHexString(remMask), player.getScoreboardName(),
                String.format(java.util.Locale.ROOT, "%.1f", flight.altitude() / 1000.0));
        return true;
    }

    /** 弹射段每 tick：保持径向高速 + 推进物理 + 世界位置/姿态同步；倒计时结束自动抛塔。 */
    private void tickEscapeEjection(ServerLevel level) {
        ensureFlight();
        flight.setAtmosphere(PlanetAtmosphere.byDimensionId(level.dimension().location().toString()));
        flight.setLandingGear(false);
        int left = Math.max(0, escapeTicks() - 1);
        // 径向速度不足 190 m/s 就补足（模拟逃逸塔发动机持续推 5 秒）
        LunarFlight.State st = flight.captureState();
        double px = st.px(), py = st.py(), pz = st.pz();
        double norm = Math.sqrt(px * px + py * py + pz * pz);
        if (norm > 1.0) {
            double ux = px / norm, uy = py / norm, uz = pz / norm;
            double vr = st.vx() * ux + st.vy() * uy + st.vz() * uz;
            if (vr < ESCAPE_EJECT_SPEED_MPS) {
                double add = ESCAPE_EJECT_SPEED_MPS - vr;
                LunarFlight.State ns = new LunarFlight.State(px, py, pz,
                        st.vx() + ux * add, st.vy() + uy * add, st.vz() + uz * add,
                        0.0, 0.0, 0.0, st.missionTime(), true, true, 90.0, st.headingDeg(),
                        0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0,
                        false, 0.0, 0.0, st.centerId(), st.gearDeployed());
                flight.applyState(ns);
                flight.setCapsuleOnly(true);
            }
        }
        flight.step(0.05, stageMask(), 0, false);
        advanceVisualHorizontal(0.05);
        setEngineOn(false);
        this.heatK = AMBIENT_K;
        setEscapeTicks(left);
        applyFlightWorldPos();
        this.setXRot((float) Mth.clamp(90.0 - flight.pitchDeg(), -30.0, 90.0));
        this.setYRot((float) (((flight.headingDeg() + 180.0) % 360.0 + 360.0) % 360.0));
        syncTelemetry();
        if (left <= 0) {
            finishEscape(level);
        }
    }

    /** 5 秒弹射结束：抛离逃逸塔（模型变回普通驾驶舱）；星球（非虚空）维度瞬间开伞。 */
    private void finishEscape(ServerLevel level) {
        setEscapeState(2);
        setEscapeTicks(0);
        flight.setCapsuleOnly(true);
        boolean voidDim = VoidDimension.isVoid(level);
        if (!voidDim) {
            if (!flight.chuteDeployed()) {
                flight.deployChute();
            }
        }
        syncTelemetry();
        String msg = voidDim
                ? "逃逸塔已抛离：驾驶舱恢复正常（虚空维度不开伞）"
                : "逃逸塔已抛离：驾驶舱恢复正常并瞬间开伞，等待着陆";
        for (Entity pe : getPassengers()) {
            if (pe instanceof ServerPlayer sp) {
                sendMsg(sp, msg);
            }
        }
        level.playSound(null, this.getX(), this.getY(), this.getZ(), SoundEvents.FIREWORK_ROCKET_LAUNCH,
                SoundSource.NEUTRAL, 1.2F, 0.7F);
        level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, this.getX(), this.getY(), this.getZ(),
                20, 0.8, 0.8, 0.8, 0.02);
        NewHorizonCore.LOG.info("[LunarRocket] 逃逸弹射结束：{} id={} 高度 {} km → {}",
                kind().zhName, getId(), String.format(java.util.Locale.ROOT, "%.2f", flight.altitude() / 1000.0),
                voidDim ? "虚空维度不开伞" : "星球维度瞬间开伞");
    }

    /** 客户端：逃逸弹射期间，逃逸塔顶部持续喷白色起飞烟雾（每 tick 直接投递粒子）。 */
    private void spawnEscapeTowerSmoke() {
        boolean proton = kind() == RocketKind.PROTON;
        double anchor = visualAnchorBlocks();
        double topY = this.getY() - anchor + escapeModelTopPx() / 16.0;
        int n = proton ? 4 : 3;
        for (int i = 0; i < n; i++) {
            double ang = this.random.nextDouble() * Math.PI * 2.0;
            double rr = 0.18 * Math.sqrt(this.random.nextDouble());
            double x = this.getX() + Math.cos(ang) * rr;
            double z = this.getZ() + Math.sin(ang) * rr;
            double y = topY + (this.random.nextDouble() - 0.5) * 0.25;
            double sp = 0.055 + this.random.nextDouble() * 0.06;
            SimpleParticleType type = proton
                    ? NHParticles.LAUNCH_SMOKE_LARGE_WHITE.get()
                    : NHParticles.LAUNCH_SMOKE_SMALL_WHITE.get();
            spawnClientParticle(type, x, y, z,
                    Math.cos(ang) * sp * 0.5, 0.045 + this.random.nextDouble() * 0.045, Math.sin(ang) * sp * 0.5);
            if (this.random.nextFloat() < 0.55F) {
                spawnClientParticle(proton ? NHParticles.LAUNCH_SMOKE_LARGE_WHITE.get()
                                : NHParticles.LAUNCH_SMOKE_SMALL_WHITE.get(),
                        x, y - 0.1, z, Math.cos(ang) * sp, 0.07 + this.random.nextDouble() * 0.05,
                        Math.sin(ang) * sp);
            }
        }
        if (this.random.nextFloat() < 0.12F) {
            spawnClientParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, this.getX(), topY, this.getZ(),
                    0.02, 0.06, 0.02);
        }
    }

    /** 逃逸残骸：原地悬停；任意玩家进入 3 区块（48 格）内清零倒计时，全部远离后才累计 20 秒后销毁。 */
    private void tickEscapeRemnant(ServerLevel level) {
        this.setDeltaMovement(Vec3.ZERO);
        this.noPhysics = true;
        double farSq = ESCAPE_REMNANT_FAR_BLOCKS * ESCAPE_REMNANT_FAR_BLOCKS;
        boolean near = false;
        for (ServerPlayer p : level.players()) {
            if (p.isAlive() && p.distanceToSqr(this) <= farSq) {
                near = true;
                break;
            }
        }
        if (near) {
            this.lifeTicks = 0;
        } else if (this.lifeTicks >= DEBRIS_LIFESPAN_TICKS
                || this.getY() < level.getMinBuildHeight() - 64.0) {
            NewHorizonCore.LOG.info("[LunarRocket] 逃逸残骸 id={} 远离玩家超过 3 区块满 20 秒 → 自动销毁",
                    getId());
            this.discard();
        }
    }

    /**
     * 右键回收逃逸残骸：把组成该枚火箭的全部部件方块发给玩家（去除驾驶舱与逃逸塔；
     * 发射台类 pad 方块不回收）。登月=结构件 11 块；质子号=结构件（氧化剂箱/桁架/各级发动机与储箱/分离环/整流罩等）。
     */
    public boolean recoverEscapeRemnant(ServerPlayer player) {
        if (this.level().isClientSide || isRemoved() || player == null || !escapeRemnant()) {
            return false;
        }
        me.moltea.unbound.rocket.RocketTier tier = kind() == RocketKind.PROTON
                ? me.moltea.unbound.rocket.RocketTier.INTERPLANETARY
                : me.moltea.unbound.rocket.RocketTier.LUNAR;
        int var = kind() == RocketKind.PROTON ? Math.max(0, Math.min(1, variant())) : 0;
        me.moltea.unbound.rocket.RocketStructure st = me.moltea.unbound.rocket.RocketStructure.of(tier, var);
        if (st == null) {
            sendMsg(player, "回收失败：找不到对应的火箭结构定义");
            return false;
        }
        int given = 0;
        int types = 0;
        for (me.moltea.unbound.rocket.RocketStructure.Piece pc : st.pieces()) {
            if (pc.pad()) {
                continue;
            }
            net.minecraft.world.level.block.Block blk;
            try {
                blk = pc.block().get();
            } catch (Throwable t) {
                continue;
            }
            if (blk == null || blk == net.minecraft.world.level.block.Blocks.AIR) {
                continue;
            }
            net.minecraft.resources.ResourceLocation id = BuiltInRegistries.BLOCK.getKey(blk);
            String path = id.getPath();
            if (path.contains("pad") || path.contains("support_tower")) {
                continue; // 发射台/台架固定设施
            }
            if (path.contains("tower_support") || path.contains("tower_cone")
                    || path.contains("payload_") || path.contains("cabin")
                    || path.equals("lunar_rocket")) {
                continue; // 去除驾驶舱（核心舱/载荷舱）与逃逸塔
            }
            ItemStack stack = new ItemStack(blk.asItem());
            if (stack.isEmpty()) {
                continue;
            }
            types++;
            // 同种方块堆叠合并后放入背包（放不下的掉在玩家脚边）
            int remain = stack.getCount();
            while (remain > 0) {
                int n = Math.min(remain, stack.getMaxStackSize());
                ItemStack part = new ItemStack(stack.getItem(), n);
                remain -= n;
                given += n;
                if (!player.getInventory().add(part)) {
                    player.drop(part, false);
                }
            }
        }
        if (this.level() instanceof ServerLevel sl) {
            sl.sendParticles(ParticleTypes.CRIT, this.getX(), this.getY() + 0.8, this.getZ(),
                    24, 0.6, 0.5, 0.6, 0.15);
            sl.playSound(null, this.getX(), this.getY(), this.getZ(), SoundEvents.ITEM_PICKUP,
                    SoundSource.PLAYERS, 1.0F, 0.85F);
        }
        sendMsg(player, "已回收逃逸残骸：获得 " + given + " 件部件方块（" + types + " 组，不含驾驶舱与逃逸塔）");
        NewHorizonCore.LOG.info("[LunarRocket] {} 回收逃逸残骸 id={}（{}）：部件方块 {} 件 / {} 组（去除驾驶舱与逃逸塔）",
                player.getScoreboardName(), getId(), kind().zhName, given, types);
        this.discard();
        return true;
    }

    // ── 其他实体覆写 ─────────────────────────────────────────────────────────

    @Override
    public EntityDimensions getDimensions(Pose pose) {
        if (this.entityData == null) {
            return super.getDimensions(pose);
        }
        int mask = entityData.get(STAGES);
        int topPx = kind().topPx(mask);
        float height = Math.max(1.5F, topPx / 16.0F + 0.15F);
        return EntityDimensions.fixed(2.0F, height);
    }

    /**
     * 真实碰撞体积（2026-12-22 修复「上箭变实体后没有碰撞体积」）：
     * 以实体位置（剩余构型视觉重心）为中心，按当前在地位分级掩码算整箭高度与型号半径，
     * 底部贴发射台/地面、顶部到剩余箭尖，玩家可撞到、走不进去。
     */
    @Override
    protected AABB makeBoundingBox() {
        if (this.entityData == null) {
            return super.makeBoundingBox();
        }
        if (escapeRemnant()) {
            int rm = stageMask();
            double topPx = Math.max(1.0, kind().topPx(rm));
            double botPx = kind().bottomPx(rm);
            double h = Math.max(1.5, (topPx - botPx) / 16.0);
            double anchor = (topPx - botPx) / 32.0;
            double hw = kind() == RocketKind.PROTON ? 2.8 : 1.2;
            double x = this.getX(), y = this.getY(), z = this.getZ();
            return new AABB(x - hw, y - anchor, z - hw, x + hw, y - anchor + h, z + hw);
        }
        int mask = stageMask();
        double topPx = Math.max(24.0, kind().topPx(mask));
        double botPx = kind().bottomPx(mask);
        double heightBlocks = Math.max(1.5, (topPx - Math.min(botPx, topPx)) / 16.0);
        // 与渲染一致：实体 Y = 剩余分级栈视觉重心（centerPx/16）；包围盒上下对称包住剩余箭体
        double halfW = kind() == RocketKind.PROTON ? 2.0 : 1.15;
        double x = this.getX(), y = this.getY(), z = this.getZ();
        return new AABB(x - halfW, y - heightBlocks * 0.5, z - halfW,
                x + halfW, y + heightBlocks * 0.5, z + halfW);
    }

    /** 实体与玩家/其它实体发生实体碰撞（不能只有交互框没有碰撞体）。 */
    @Override
    public boolean canBeCollidedWith() {
        return !isDebris() && !abandoned() && !isRemoved();
    }

    @Override
    public boolean isPickable() {
        // 无驾驶舱残骸允许被钛扳手右键选中报废回收；逃逸残骸可右键回收；倾倒火箭允许被钛扳手右键选中扶正。
        if (isSalvageable() || escapeRemnant() || this.toppled()) {
            return true;
        }
        return !isDebris() && !abandoned() && this.getPassengers().size() < maxSeats();
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean isAttackable() {
        return false;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        return false; // 火箭只受 KSP 口径损毁判定，不吃玩家拳脚 / 原版伤害
    }

    @Override
    public boolean isIgnoringBlockTriggers() {
        return true;
    }

    @Override
    public boolean canUsePortal(boolean allowPassengers) {
        return false;
    }

    @Override
    protected MovementEmission getMovementEmission() {
        return MovementEmission.NONE;
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distanceSqr) {
        return distanceSqr < 512.0 * 512.0;
    }

    @Override
    public AABB getBoundingBoxForCulling() {
        // 整箭 229px 高、带四段分段模型（部件可能有尾焰/避雷塔偏移），给包围盒留余量
        AABB bb = super.getBoundingBoxForCulling().inflate(1.0, 1.0, 1.0);
        if (isDockedLeader()) {
            // 对接 follower 倒扣在顶部：包围盒向上留出整箭高度，避免边缘剔除闪烁
            double h = Math.max(6.0, bb.getYsize());
            bb = bb.inflate(3.0, h, 3.0);
        }
        // 姿态倾斜时模型会斜伸出包围盒（绕箭体底部旋转，横向伸出最多 ≈ 箭高），
        // 按倾角横向/前后各扩一圈，避免边缘视锥剔除闪烁（同时兼容任意偏航方向）
        float tilt = Math.abs(this.getXRot());
        if (tilt > 1.0F) {
            double reach = bb.getYsize();
            double grow = Math.min(18.0, reach * Math.abs(Math.sin(Math.toRadians(tilt))) + 2.0);
            bb = bb.inflate(grow, 0.0, grow);
        }
        return bb;
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putInt("Stages", this.stageMask());
        tag.putInt("Fuel", this.fuel());
        tag.putInt("Charge", this.charge());
        tag.putInt("Power", this.powerPermille());
        tag.putInt("Outfit", this.outfitCode());
        tag.putInt("Variant", this.variant());
        tag.putInt("Kind", this.kindId());
        tag.putBoolean("EngineOn", this.engineOn());
        tag.putBoolean("Debris", this.isDebris());
        tag.putInt("EscapeState", this.escapeState());
        tag.putInt("EscapeTicks", this.escapeTicks());
        tag.putBoolean("EscapeRemnant", this.escapeRemnant());
        tag.putBoolean("Abandoned", this.abandoned());
        tag.putBoolean("Toppled", this.toppled());
        tag.putInt("ToppleGrace", Math.max(0, this.toppleGraceTicks));
        tag.putDouble("FallVy", this.fallVy);
        tag.putInt("LifeTicks", this.lifeTicks);
        tag.putDouble("HeatK", this.heatK);
        tag.putInt("Throttle", this.throttle());
        tag.putBoolean("Autopilot", this.autopilot());
        tag.putInt("TimeWarp", this.timeWarpIndex());
        tag.putBoolean("PadSet", this.padYSet);
        tag.putBoolean("PadArmed", this.padArmed);
        tag.putDouble("PadY", this.padY);
        tag.putDouble("LaunchX", this.launchX);
        tag.putDouble("LaunchZ", this.launchZ);
        tag.putDouble("VisE", this.visEastBlocks);
        tag.putDouble("VisN", this.visNorthBlocks);
        tag.putInt("VisRingDir", this.visRingDir);
        tag.putLong("LastTick", this.lastGameTime);
        tag.putBoolean("OrbitReady", this.orbitReadyNotified);
        tag.putBoolean("External", externalView());
        tag.putInt("DockRole", dockRole());
        if (dockPartnerUuid != null) {
            tag.putString("DockPartner", dockPartnerUuid.toString());
        }
        tag.putInt("DockPVariant", dockPartnerVariant());
        tag.putInt("DockPMask", dockPartnerMask());
        tag.putInt("CompMode", computer.mode);
        tag.putBoolean("CompFromOrbit", computer.fromOrbit);
        tag.putDouble("CompLat", computer.targetLat);
        tag.putDouble("CompLon", computer.targetLon);
        tag.putString("CompTarget", computer.targetId == null ? "moon" : computer.targetId);
        tag.putString("CompDockTarget", computer.dockTargetRocketId == null ? "" : computer.dockTargetRocketId.toString());
        tag.putString("CompDockName", computer.dockTargetName == null ? "" : computer.dockTargetName);
        // 完整电脑运行态（armed/phase/目标/修正锁定…）：读档后继续自动程序，不退回待机手动
        tag.put("Computer", computer.saveNbt(new CompoundTag()));
        tag.putInt("FuelType", fuelType());
        tag.putDouble("DvFuelScale", this.flight != null ? flight.dvFuelScale() : 1.0);
        if (this.flight != null) {
            tag.putDouble("Fx", flight.px());
            tag.putDouble("Fy", flight.py());
            tag.putDouble("Fz", flight.pz());
            tag.putDouble("Fvx", flight.vx());
            tag.putDouble("Fvy", flight.vy());
            tag.putDouble("Fvz", flight.vz());
            tag.putDouble("FTime", flight.missionTime());
            tag.putBoolean("FLaunched", flight.launched());
            tag.putBoolean("FApDone", flight.isApDone());
            tag.putDouble("FPitch", flight.pitchDeg());
            tag.putDouble("FHeading", flight.headingDeg());
            tag.putDouble("FQw", flight.attitude().qw());
            tag.putDouble("FQx", flight.attitude().qx());
            tag.putDouble("FQy", flight.attitude().qy());
            tag.putDouble("FQz", flight.attitude().qz());
            tag.putDouble("FWx", flight.attitude().wx());
            tag.putDouble("FWy", flight.attitude().wy());
            tag.putDouble("FWz", flight.attitude().wz());
            tag.putDouble("FProp0", flight.prop(0));
            tag.putDouble("FProp1", flight.prop(1));
            tag.putDouble("FProp2", flight.prop(2));
            tag.putBoolean("FCapsuleOnly", flight.isCapsuleOnly());
            tag.putBoolean("FPayloadOnly", flight.isPayloadOnly());
            tag.putBoolean("FChuteDeployed", flight.chuteDeployed());
            tag.putDouble("FChuteFill", flight.chuteFill());
            tag.putDouble("FShield", flight.shieldDamage());
            tag.putBoolean("FGearDeployed", flight.gearDeployed());
            tag.putBoolean("NodeActive", flight.nodeActive());
            tag.putDouble("NodeTime", flight.nodeTime());
            tag.putDouble("NodeDvP", flight.nodeDvP());
            tag.putDouble("NodeDvN", flight.nodeDvN());
            tag.putDouble("NodeDvR", flight.nodeDvR());
            tag.putDouble("NodeRemP", flight.nodeRemP());
            tag.putDouble("NodeRemN", flight.nodeRemN());
            tag.putDouble("NodeRemR", flight.nodeRemR());
        }
        ContainerHelper.saveAllItems(tag, this.contents, true, this.level().registryAccess());
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        // 型号先读：分级掩码/座位/飞行规格都按型号解释（旧存档没有 Kind → 登月火箭）
        RocketKind kind = RocketKind.of(tag.contains("Kind") ? tag.getInt("Kind") : RocketKind.LUNAR.id);
        entityData.set(KIND, kind.id);
        if (tag.contains("Stages")) {
            entityData.set(STAGES, tag.getInt("Stages") & kind.allMask());
        }
        entityData.set(FUEL, Math.max(0, tag.getInt("Fuel")));
        entityData.set(FUEL_TYPE, RocketFuel.clampType(tag.getInt("FuelType")));
        entityData.set(OUTFIT, tag.getInt("Outfit"));
        entityData.set(VARIANT, Math.max(0, tag.getInt("Variant")));
        entityData.set(CHARGE, Math.max(0, tag.getInt("Charge")));
        if (tag.contains("Power")) {
            entityData.set(POWER, Math.max(0, Math.min(1000, tag.getInt("Power"))));
        } else {
            entityData.set(POWER, (int) Math.round(1000.0 * Math.max(0, tag.getInt("Charge")) / Math.max(1, chargeCapacity())));
        }
        entityData.set(ENGINE, tag.getBoolean("EngineOn"));
        entityData.set(DEBRIS, tag.getBoolean("Debris"));
        entityData.set(ESCAPE_STATE, Math.max(0, Math.min(2, tag.getInt("EscapeState"))));
        entityData.set(ESCAPE_TICKS, Math.max(0, Math.min(ESCAPE_EJECT_TICKS, tag.getInt("EscapeTicks"))));
        entityData.set(ESCAPE_REMNANT, tag.getBoolean("EscapeRemnant"));
        entityData.set(ABANDONED, tag.getBoolean("Abandoned"));
        entityData.set(TOPPLED, tag.getBoolean("Toppled"));
        this.toppleGraceTicks = Math.max(0, tag.getInt("ToppleGrace"));
        this.fallVy = tag.contains("FallVy") ? tag.getDouble("FallVy") : 0.0;
        this.lifeTicks = tag.getInt("LifeTicks");
        this.heatK = tag.contains("HeatK") ? tag.getDouble("HeatK") : AMBIENT_K;
        entityData.set(THROTTLE, Math.max(0, Math.min(100, tag.getInt("Throttle"))));
        entityData.set(AUTOPILOT, tag.getBoolean("Autopilot"));
        entityData.set(TIME_WARP, Math.max(0, Math.min(WARP_STEPS.length - 1, tag.getInt("TimeWarp"))));
        this.padYSet = tag.getBoolean("PadSet");
        this.padArmed = tag.getBoolean("PadArmed");
        this.padY = tag.getDouble("PadY");
        this.launchX = tag.getDouble("LaunchX");
        this.launchZ = tag.getDouble("LaunchZ");
        this.visEastBlocks = tag.contains("VisE") ? tag.getDouble("VisE") : 0.0;
        this.visNorthBlocks = tag.contains("VisN") ? tag.getDouble("VisN") : 0.0;
        this.visRingDir = tag.getInt("VisRingDir");
        this.lastGameTime = tag.contains("LastTick") ? tag.getLong("LastTick") : -1L;
        this.orbitReadyNotified = tag.getBoolean("OrbitReady");
        entityData.set(EXTERNAL, tag.getBoolean("External"));
        entityData.set(DOCK_ROLE, Math.max(0, Math.min(2, tag.getInt("DockRole"))));
        entityData.set(DOCK_PARTNER_ID, -1);
        entityData.set(DOCK_PARTNER_VARIANT, tag.getInt("DockPVariant"));
        entityData.set(DOCK_PARTNER_MASK, tag.getInt("DockPMask"));
        if (tag.contains("DockPartner")) {
            try {
                this.dockPartnerUuid = UUID.fromString(tag.getString("DockPartner"));
            } catch (Throwable ignored) {
                this.dockPartnerUuid = null;
            }
        } else {
            this.dockPartnerUuid = null;
        }
        if (tag.contains("CompMode")) {
            computer.mode = tag.getInt("CompMode");
            computer.fromOrbit = tag.getBoolean("CompFromOrbit");
            computer.targetLat = tag.getDouble("CompLat");
            computer.targetLon = tag.getDouble("CompLon");
            computer.targetId = tag.contains("CompTarget") ? tag.getString("CompTarget") : "moon";
            if (!tag.contains("Computer")) {
                // 旧存档（无完整 Computer 标签）：保持旧行为，回到待机
                computer.armed = false;
                computer.phase = 0;
                computer.statusCode = RocketComputer.ST_STANDBY;
                computer.statusMsg = tag.getInt("CompMode") == RocketComputer.MODE_DOCK
                        ? "待机：按 6 重新执行对接程序" : "待机：按 1 入轨 / 2 坐标点对点 / 3 目的地星球";
                computer.dockTargetRocketId = null;
                computer.dockTargetName = "";
            }
            if (tag.contains("CompDockTarget") && !tag.getString("CompDockTarget").isEmpty()) {
                try {
                    computer.dockTargetRocketId = UUID.fromString(tag.getString("CompDockTarget"));
                } catch (Throwable ignored) {
                }
            }
            computer.dockTargetName = tag.contains("CompDockName") ? tag.getString("CompDockName") : "";
        }
        if (tag.contains("Computer")) {
            computer.loadNbt(tag.getCompound("Computer"));
        }
        if (tag.contains("Fx")) {
            LunarFlight f = new LunarFlight(kind.spec);
            double[] propKg = {tag.getDouble("FProp0"), tag.getDouble("FProp1"), tag.getDouble("FProp2")};
            f.restoreState(tag.getDouble("Fx"), tag.getDouble("Fy"), tag.getDouble("Fz"),
                    tag.getDouble("Fvx"), tag.getDouble("Fvy"), tag.getDouble("Fvz"),
                    propKg, tag.getDouble("FTime"), tag.getBoolean("FLaunched"),
                    tag.getDouble("FPitch"), tag.getDouble("FHeading"), tag.getBoolean("FApDone"));
            if (tag.contains("FQw")) {
                f.restoreAttitude(tag.getDouble("FQw"), tag.getDouble("FQx"), tag.getDouble("FQy"),
                        tag.getDouble("FQz"), tag.getDouble("FWx"), tag.getDouble("FWy"), tag.getDouble("FWz"));
            }
            f.restoreChute(tag.getBoolean("FChuteDeployed"), tag.getDouble("FChuteFill"));
            f.restoreShieldDamage(tag.getDouble("FShield"));
            f.setGearDeployed(tag.getBoolean("FGearDeployed"));
            f.setCapsuleOnly(tag.getBoolean("FCapsuleOnly"));
            f.setPayloadOnly(tag.getBoolean("FPayloadOnly"));
            f.setFuelType(fuelType());
            f.setDvFuelScale(tag.contains("DvFuelScale") ? tag.getDouble("DvFuelScale") : 1.0);
            if (tag.getBoolean("NodeActive")) {
                f.restoreNode(true, tag.getDouble("NodeTime"),
                        tag.getDouble("NodeDvP"), tag.getDouble("NodeDvN"), tag.getDouble("NodeDvR"),
                        tag.getDouble("NodeRemP"), tag.getDouble("NodeRemN"), tag.getDouble("NodeRemR"));
            }
            this.flight = f;
        } else {
            this.flight = null; // 旧存档/新生成：首次 tick 由 ensureFlight 重建
        }
        this.pendingPitchInput = 0;
        this.pendingYawInput = 0;
        entityData.set(GEAR_DEPLOYED, this.flight != null && this.flight.gearDeployed());
        entityData.set(CAPSULE_ONLY, this.flight != null && this.flight.isCapsuleOnly());
        entityData.set(PAYLOAD_ONLY, this.flight != null && this.flight.isPayloadOnly());
        this.contents.clear();
        ContainerHelper.loadAllItems(tag, this.contents, this.level().registryAccess());
        refreshDimensions();
    }

    // ── GeckoLib 动画 ────────────────────────────────────────────────────────

    @Override
    public void registerControllers(ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "main", 6,
                state -> state.setAndContinue(IDLE))); // 用户 2026-12-21：飞行不要震动（rumble 已停用）
        controllers.add(new AnimationController<>(this, "engine", 4,
                state -> state.setAndContinue(burning() ? RocketGauges.ENGINE_ON : RocketGauges.ENGINE_OFF)));
        controllers.add(new AnimationController<>(this, "fuel", 8,
                state -> state.setAndContinue(RocketGauges.fuel(fuel(), tank()))));
        controllers.add(new AnimationController<>(this, "power", 8,
                state -> state.setAndContinue(RocketGauges.power(charge() > 0 || burning()))));
        int mounts = Math.max(2, kind().tier.mounts());
        for (int i = 0; i < mounts; i++) {
            final int slot = i;
            controllers.add(new AnimationController<>(this, "mount" + i, 0,
                    state -> state.setAndContinue(RocketGauges.mount(slot, outfit().at(slot), kind().tier))));
        }
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return animatableCache;
    }
}
