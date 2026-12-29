package me.moltea.newhorizon.client.map;

import me.moltea.newhorizon.client.FlightSource;
import me.moltea.newhorizon.rocket.LunarFlight;
import me.moltea.newhorizon.rocket.RocketKind;
import net.minecraft.client.Minecraft;

/**
 * 步行/未乘火箭时打开星图的占位数据源：仅用于多人观测模式（{@code StarMapScreen.forShared()}）。
 * 渲染层在 {@code shareOnly} 模式下不读取本数据源的飞行遥测，只显示其他玩家的共享飞行器与轨迹。
 */
public final class SharedMapSource implements FlightSource {

    public static final SharedMapSource INSTANCE = new SharedMapSource();

    private SharedMapSource() {
    }

    @Override public RocketKind kind() { return RocketKind.LUNAR; }
    @Override public boolean available(Minecraft mc) { return mc != null; }
    @Override public boolean canEdit(Minecraft mc) { return false; }
    @Override public int entityId() { return -1; }
    @Override public boolean isDebris() { return false; }

    @Override
    public LunarFlight.State flightStateForMap() {
        return new LunarFlight.State(0.0, 0.0, LunarFlight.R_EARTH,
                LunarFlight.V_ROT_EARTH, 0.0, 0.0,
                0.0, 0.0, 0.0, 0.0, false, false, 90.0, 90.0);
    }

    @Override public int stageMask() { return 0; }
    @Override public int throttle() { return 0; }
    @Override public boolean autopilot() { return false; }
    @Override public boolean apDone() { return false; }
    @Override public boolean launched() { return false; }
    @Override public int activeStage() { return -1; }
    @Override public int tank() { return 1; }
    @Override public int fuel() { return 0; }
    @Override public double heatK() { return 288.0; }
    @Override public double altM() { return 0.0; }
    @Override public double speedMps() { return 0.0; }
    @Override public double vspeedMps() { return 0.0; }
    @Override public double apoM() { return 0.0; }
    @Override public double periM() { return 0.0; }
    @Override public double toApoS() { return 0.0; }
    @Override public double ecc() { return 0.0; }
    @Override public double inclDeg() { return 0.0; }
    @Override public float pitchDeg() { return 90.0F; }
    @Override public float headingDeg() { return 90.0F; }
    @Override public double missionT() { return 0.0; }
    @Override public float phaseNow() { return 0.0F; }
    @Override public float phaseReq() { return 0.0F; }
    @Override public double windowS() { return -1.0; }
    @Override public double impactS() { return -1.0; }
    @Override public double impactKm() { return 0.0; }
    @Override public float accelG() { return 0.0F; }
    @Override public float qPa() { return 0.0F; }
    @Override public float groundSpeedMps() { return 0.0F; }
    @Override public float subLatDeg() { return 0.0F; }
    @Override public float subLonDeg() { return 0.0F; }
    @Override public float dvS1() { return 0.0F; }
    @Override public float dvS2() { return 0.0F; }
    @Override public float dvS3() { return 0.0F; }
    @Override public float dvTotal() { return 0.0F; }
    @Override public float twr() { return 0.0F; }
    @Override public boolean chuteDeployed() { return false; }
    @Override public double chuteFill() { return 0.0; }
    @Override public float shieldDamage() { return 0.0F; }
    @Override public int dockRole() { return 0; }
    @Override public boolean landingGear() { return false; }
    @Override public boolean nodeActive() { return false; }
    @Override public double nodeTime() { return -1.0; }
    @Override public float nodeDvP() { return 0.0F; }
    @Override public float nodeDvN() { return 0.0F; }
    @Override public float nodeDvR() { return 0.0F; }
    @Override public float nodeRemaining() { return 0.0F; }
}
