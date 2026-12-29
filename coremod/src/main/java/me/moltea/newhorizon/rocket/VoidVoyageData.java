package me.moltea.newhorizon.rocket;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * 星图虚空记录（世界存档持久化，{@code data/new_horizoncore_void_voyages.dat}）：
 * 每枚进入虚空的飞行器一条 {@link Voyage}，保存星图同构的完整飞行状态
 * （{@link LunarFlight.State}）与驾驶输入/分级/机动节点，以及冻结时所在世界坐标与发射台基准。
 *
 * <p><b>全模组唯一事实源（2026-12-22 定稿）</b>：主世界实体冻结后状态不再推进；虚空内服务端
 * 直接推进这条记录（{@link VoidService}），星图界面读的就是它；离开虚空时再写回世界实体。</p>
 */
public final class VoidVoyageData extends SavedData {

    public static final String DATA_NAME = "new_horizoncore_void_voyages";

    /** 一条虚空航程记录（字段与星图界面读取的火箭遥测一一对应）。 */
    public static final class Voyage {
        public final UUID rocketId;
        public final UUID pilot;
        public final String kind;
        /** 质子号变体（0=火星 mars / 1=金星 venus）；登月火箭忽略。 */
        public final int variant;
        /** 座位/设备涂装编码（模型挂载动画用）。 */
        public final int outfitCode;
        /** 燃料箱容量（HUD fuel 显示口径）。 */
        public final int tank;
        /** 发射台地面世界 Y（地球贴图 groundHint；不是入轨时的火箭高度）。 */
        public final double padY;
        public LunarFlight.State state;
        public int stageMask;
        public int throttle;
        public boolean autopilot;
        public boolean nodeActive;
        public double nodeTime;
        public double nodeDvP;
        public double nodeDvN;
        public double nodeDvR;
        public long frozenGameTime;
        /** 进入虚空时火箭所在维度的世界坐标（离开时找不到实体则回到这里附近）。 */
        public final String originDim;
        public final double originX, originY, originZ;
        /** 对接关系（2026-12-22）：follower 记 leader id；leader 记 follower id；null = 未对接。 */
        public UUID dockLeaderId;
        public UUID dockFollowerId;
        /** 搭档的型号变体/剩余分级掩码（渲染对接组合体用；双方都是质子号）。 */
        public int dockPartnerVariant;
        public int dockPartnerMask;

        /** 进入虚空时的电量（-1 = 旧存档未知，离开时不覆盖主世界实体电量）。 */
        public int charge = -1;
        /** 电量槽容量（0 = 旧存档按型号/模块重算）。 */
        public int chargeCap = -1;
        /** 虚空内太阳能板是否展开充电（程序控制时电量<50%自动展开，充满/进入星球前收起）。 */
        public boolean solarOpen = false;
        /** 质子号已抛弃着陆级、仅返回舱再入态（2026-12-24）。 */
        public boolean capsuleOnly = false;
        /** 质子号已抛弃三级推进级、仅荷载段（着陆器）态（2026-12-24）。 */
        public boolean payloadOnly = false;
        /** 紧急逃逸状态：0=无 1=逃逸弹射中（带逃逸塔） 2=已抛塔仅返回舱（2026-12-25）。 */
        public int escapeState = 0;
        /** 逃逸弹射剩余 tick（5 秒 = 100 tick）。 */
        public int escapeTicks = 0;
        /** 燃料种类（0 煤油 RP-1 / 1 氢氧燃料）与地面按桶加注的线性 Δv 折算系数。 */
        public int fuelType = RocketFuel.KEROSENE;
        public double dvScale = 1.0;
        /** 到达目标天体后已发起自动着陆（防止黑屏期间重复触发）。 */
        public transient boolean landingRequested;
        /** 程序电脑完整运行态 NBT（2026-12-23：读档/切维后继续自动飞行与自动着陆程序，不再丢 armed 变手动）。 */
        public CompoundTag computerNbt;

        public Voyage(UUID rocketId, UUID pilot, String kind, int variant, int outfitCode, int tank, double padY,
                      LunarFlight.State state, int stageMask, int throttle, boolean autopilot,
                      boolean nodeActive, double nodeTime, double nodeDvP, double nodeDvN, double nodeDvR,
                      long frozenGameTime, String originDim, double originX, double originY, double originZ) {
            this.rocketId = rocketId;
            this.pilot = pilot;
            this.kind = kind;
            this.variant = variant;
            this.outfitCode = outfitCode;
            this.tank = Math.max(1, tank);
            this.padY = padY;
            this.state = state;
            this.stageMask = stageMask;
            this.throttle = throttle;
            this.autopilot = autopilot;
            this.nodeActive = nodeActive;
            this.nodeTime = nodeTime;
            this.nodeDvP = nodeDvP;
            this.nodeDvN = nodeDvN;
            this.nodeDvR = nodeDvR;
            this.frozenGameTime = frozenGameTime;
            this.originDim = originDim;
            this.originX = originX;
            this.originY = originY;
            this.originZ = originZ;
        }

        public RocketSpec spec() {
            return "proton".equalsIgnoreCase(kind) ? RocketSpec.PROTON : RocketSpec.LUNAR;
        }

        public RocketKind rocketKind() {
            return "proton".equalsIgnoreCase(kind) ? RocketKind.PROTON : RocketKind.LUNAR;
        }

        public CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putUUID("Rocket", rocketId);
            t.putUUID("Pilot", pilot);
            t.putString("Kind", kind == null ? "" : kind);
            t.putInt("Variant", variant);
            t.putInt("Outfit", outfitCode);
            t.putInt("Tank", tank);
            t.putDouble("PdY", padY);
            CompoundTag s = new CompoundTag();
            s.putDouble("px", state.px());
            s.putDouble("py", state.py());
            s.putDouble("pz", state.pz());
            s.putDouble("vx", state.vx());
            s.putDouble("vy", state.vy());
            s.putDouble("vz", state.vz());
            s.putDouble("prop0", state.prop0());
            s.putDouble("prop1", state.prop1());
            s.putDouble("prop2", state.prop2());
            s.putDouble("mt", state.missionTime());
            s.putBoolean("launched", state.launched());
            s.putBoolean("apDone", state.apDone());
            s.putDouble("pitch", state.pitchDeg());
            s.putDouble("heading", state.headingDeg());
            if (state.hasAttitude()) {
                s.putDouble("qw", state.qw());
                s.putDouble("qx", state.qx());
                s.putDouble("qy", state.qy());
                s.putDouble("qz", state.qz());
                s.putDouble("wx", state.wx());
                s.putDouble("wy", state.wy());
                s.putDouble("wz", state.wz());
            }
            s.putBoolean("chuteOn", state.chuteDeployed());
            s.putDouble("chuteFill", state.chuteFill());
            s.putDouble("shieldDmg", state.shieldDamage());
            s.putString("Center", state.centerId() == null ? "earth" : state.centerId());
            s.putBoolean("Gear", state.gearDeployed());
            t.put("State", s);
            t.putInt("StageMask", stageMask);
            t.putInt("Throttle", throttle);
            t.putBoolean("AP", autopilot);
            t.putBoolean("NodeOn", nodeActive);
            t.putDouble("NodeT", nodeTime);
            t.putDouble("DvP", nodeDvP);
            t.putDouble("DvN", nodeDvN);
            t.putDouble("DvR", nodeDvR);
            t.putLong("FrozenAt", frozenGameTime);
            t.putString("OriginDim", originDim == null ? "minecraft:overworld" : originDim);
            t.putDouble("OriginX", originX);
            t.putDouble("OriginY", originY);
            t.putDouble("OriginZ", originZ);
            if (dockLeaderId != null) {
                t.putString("DockLeader", dockLeaderId.toString());
            }
            if (dockFollowerId != null) {
                t.putString("DockFollower", dockFollowerId.toString());
            }
            t.putInt("DockPVariant", dockPartnerVariant);
            t.putInt("DockPMask", dockPartnerMask);
            t.putInt("Charge", charge);
            t.putInt("ChargeCap", chargeCap);
            t.putBoolean("SolarOpen", solarOpen);
            t.putBoolean("CapsuleOnly", capsuleOnly);
            t.putBoolean("PayloadOnly", payloadOnly);
            t.putInt("EscapeState", escapeState);
            t.putInt("EscapeTicks", escapeTicks);
            t.putInt("FuelType", fuelType);
            t.putDouble("DvScale", dvScale);
            if (computerNbt != null) {
                t.put("Computer", computerNbt.copy());
            }
            return t;
        }

        public static Voyage load(CompoundTag t) {
            CompoundTag s = t.getCompound("State");
            LunarFlight.State st = s.contains("qw")
                    ? new LunarFlight.State(
                    s.getDouble("px"), s.getDouble("py"), s.getDouble("pz"),
                    s.getDouble("vx"), s.getDouble("vy"), s.getDouble("vz"),
                    s.getDouble("prop0"), s.getDouble("prop1"), s.getDouble("prop2"),
                    s.getDouble("mt"), s.getBoolean("launched"), s.getBoolean("apDone"),
                    s.getDouble("pitch"), s.getDouble("heading"),
                    s.getDouble("qw"), s.getDouble("qx"), s.getDouble("qy"), s.getDouble("qz"),
                    s.getDouble("wx"), s.getDouble("wy"), s.getDouble("wz"),
                    s.getBoolean("chuteOn"), s.getDouble("chuteFill"), s.getDouble("shieldDmg"))
                    : new LunarFlight.State(
                    s.getDouble("px"), s.getDouble("py"), s.getDouble("pz"),
                    s.getDouble("vx"), s.getDouble("vy"), s.getDouble("vz"),
                    s.getDouble("prop0"), s.getDouble("prop1"), s.getDouble("prop2"),
                    s.getDouble("mt"), s.getBoolean("launched"), s.getBoolean("apDone"),
                    s.getDouble("pitch"), s.getDouble("heading"));
            if (s.contains("Center")) {
                st = st.withCenter(s.getString("Center"), s.getBoolean("Gear"));
            }
            Voyage v = new Voyage(t.getUUID("Rocket"), t.getUUID("Pilot"), t.getString("Kind"),
                    t.getInt("Variant"), t.getInt("Outfit"), Math.max(1, t.getInt("Tank")),
                    t.contains("PdY") ? t.getDouble("PdY") : t.getDouble("OriginY"),
                    st, t.getInt("StageMask"), t.getInt("Throttle"), t.getBoolean("AP"),
                    t.getBoolean("NodeOn"), t.getDouble("NodeT"), t.getDouble("DvP"),
                    t.getDouble("DvN"), t.getDouble("DvR"), t.getLong("FrozenAt"),
                    t.getString("OriginDim"), t.getDouble("OriginX"), t.getDouble("OriginY"), t.getDouble("OriginZ"));
            try {
                if (t.contains("DockLeader")) {
                    v.dockLeaderId = UUID.fromString(t.getString("DockLeader"));
                }
                if (t.contains("DockFollower")) {
                    v.dockFollowerId = UUID.fromString(t.getString("DockFollower"));
                }
            } catch (Throwable ignored) {
                v.dockLeaderId = null;
                v.dockFollowerId = null;
            }
            v.dockPartnerVariant = t.getInt("DockPVariant");
            v.dockPartnerMask = t.getInt("DockPMask");
            v.charge = t.contains("Charge") ? t.getInt("Charge") : -1;
            v.chargeCap = t.contains("ChargeCap") ? t.getInt("ChargeCap") : -1;
            v.solarOpen = t.getBoolean("SolarOpen");
            v.capsuleOnly = t.getBoolean("CapsuleOnly");
            v.payloadOnly = t.getBoolean("PayloadOnly");
            v.escapeState = t.getInt("EscapeState");
            v.escapeTicks = t.getInt("EscapeTicks");
            v.fuelType = RocketFuel.clampType(t.getInt("FuelType"));
            v.dvScale = t.contains("DvScale") ? t.getDouble("DvScale") : 1.0;
            if (t.contains("Computer")) {
                v.computerNbt = t.getCompound("Computer").copy();
            }
            return v;
        }
    }

    private final Map<UUID, Voyage> voyages = new LinkedHashMap<>();

    public VoidVoyageData() {
    }

    public static VoidVoyageData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                new SavedData.Factory<>(VoidVoyageData::new, VoidVoyageData::load, null), DATA_NAME);
    }

    public static VoidVoyageData load(CompoundTag tag, HolderLookup.Provider registries) {
        VoidVoyageData d = new VoidVoyageData();
        ListTag list = tag.getList("Voyages", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            Voyage v = Voyage.load(list.getCompound(i));
            d.voyages.put(v.rocketId, v);
        }
        return d;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Voyage v : voyages.values()) {
            list.add(v.save());
        }
        tag.put("Voyages", list);
        return tag;
    }

    public Voyage get(UUID rocketId) {
        return rocketId == null ? null : voyages.get(rocketId);
    }

    public Voyage byPilot(UUID pilot) {
        if (pilot == null) {
            return null;
        }
        for (Voyage v : voyages.values()) {
            if (pilot.equals(v.pilot)) {
                return v;
            }
        }
        return null;
    }

    public List<Voyage> all() {
        return new ArrayList<>(voyages.values());
    }

    public Voyage put(Voyage v) {
        voyages.put(v.rocketId, v);
        setDirty();
        return v;
    }

    public Voyage remove(UUID rocketId) {
        Voyage v = voyages.remove(rocketId);
        if (v != null) {
            setDirty();
        }
        return v;
    }

    /** 运行时推进后标记存档脏（对象本身已是引用）。 */
    public void touch() {
        setDirty();
    }
}
