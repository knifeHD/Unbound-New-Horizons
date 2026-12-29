package me.moltea.newhorizon.client;

import me.moltea.newhorizon.rocket.LunarFlight;
import me.moltea.newhorizon.rocket.LunarRocketEntity;
import me.moltea.newhorizon.rocket.RocketKind;
import net.minecraft.client.Minecraft;

/** 主世界骑乘中的火箭实体遥测数据源（直接读实体同步字段，与旧 HUD/星图 100% 同口径）。 */
public final class RocketFlightSource implements FlightSource {

    private final LunarRocketEntity rocket;

    public RocketFlightSource(LunarRocketEntity rocket) {
        this.rocket = rocket;
    }

    public LunarRocketEntity entity() {
        return rocket;
    }

    @Override
    public boolean available(Minecraft mc) {
        return mc != null && mc.player != null && !rocket.isRemoved() && mc.player.getVehicle() == rocket;
    }

    @Override
    public boolean canEdit(Minecraft mc) {
        return mc != null && mc.player != null && rocket.isDriver(mc.player);
    }

    @Override
    public RocketKind kind() { return rocket.kind(); }

    @Override
    public int entityId() { return rocket.getId(); }

    @Override
    public boolean isDebris() { return rocket.isDebris(); }

    @Override
    public LunarFlight.State flightStateForMap() { return rocket.flightStateForMap(); }

    @Override
    public int stageMask() { return rocket.stageMask(); }

    @Override
    public int throttle() { return rocket.throttle(); }

    @Override
    public boolean autopilot() { return rocket.autopilot(); }

    @Override
    public boolean apDone() { return rocket.apDone(); }

    @Override
    public boolean launched() { return rocket.launched(); }

    @Override
    public int activeStage() { return rocket.activeStage(); }

    @Override
    public int tank() { return rocket.tank(); }

    @Override
    public int fuel() { return rocket.fuel(); }

    @Override
    public double heatK() { return rocket.heatK(); }

    @Override
    public double altM() { return rocket.altM(); }

    @Override
    public double speedMps() { return rocket.speedMps(); }

    @Override
    public double vspeedMps() { return rocket.vspeedMps(); }

    @Override
    public double apoM() { return rocket.apoM(); }

    @Override
    public double periM() { return rocket.periM(); }

    @Override
    public double toApoS() { return rocket.toApoS(); }

    @Override
    public double ecc() { return rocket.ecc(); }

    @Override
    public double inclDeg() { return rocket.inclDeg(); }

    @Override
    public float pitchDeg() { return rocket.pitchDeg(); }

    @Override
    public float headingDeg() { return rocket.headingDeg(); }

    @Override
    public double missionT() { return rocket.missionT(); }

    @Override
    public float phaseNow() { return rocket.phaseNow(); }

    @Override
    public float phaseReq() { return rocket.phaseReq(); }

    @Override
    public double windowS() { return rocket.windowS(); }

    @Override
    public double impactS() { return rocket.impactS(); }

    @Override
    public double impactKm() { return rocket.impactKm(); }

    @Override
    public float accelG() { return rocket.accelG(); }

    @Override
    public float qPa() { return rocket.qPa(); }

    @Override
    public float groundSpeedMps() { return rocket.groundSpeedMps(); }

    @Override
    public float subLatDeg() { return rocket.subLatDeg(); }

    @Override
    public float subLonDeg() { return rocket.subLonDeg(); }

    @Override
    public float dvS1() { return rocket.dvS1(); }

    @Override
    public float dvS2() { return rocket.dvS2(); }

    @Override
    public float dvS3() { return rocket.dvS3(); }

    @Override
    public float stageFuelFrac(int engineIndex) {
        return rocket.stageFuelFrac(engineIndex);
    }

    @Override
    public float dvTotal() { return rocket.dvTotal(); }

    @Override
    public float twr() { return rocket.twr(); }

    @Override
    public boolean chuteDeployed() { return rocket.chuteDeployed(); }

    @Override
    public double chuteFill() { return rocket.chuteFill(); }

    @Override
    public float shieldDamage() { return rocket.shieldDamage(); }

    @Override
    public int dockRole() { return rocket.dockRole(); }

    @Override
    public boolean landingGear() { return rocket.hasLandingGear(); }

    @Override
    public boolean gearDeployed() { return rocket.gearDeployed(); }

    @Override
    public int escapeState() { return rocket.escapeState(); }

    @Override
    public int escapeTicks() { return rocket.escapeTicks(); }

    @Override
    public boolean nodeActive() { return rocket.nodeActive(); }

    @Override
    public double nodeTime() { return rocket.nodeTime(); }

    @Override
    public float nodeDvP() { return rocket.nodeDvP(); }

    @Override
    public float nodeDvN() { return rocket.nodeDvN(); }

    @Override
    public float nodeDvR() { return rocket.nodeDvR(); }

    @Override
    public float nodeRemaining() { return rocket.nodeRemaining(); }

    @Override
    public int charge() {
        // 用千分比细分电量换算百分比（主世界也连续下降，不再 0/50/100 跳变）
        return (int) Math.round(rocket.powerPermille() / 10.0);
    }

    @Override
    public int chargeFine() {
        return rocket.powerPermille();
    }
}
