package me.moltea.newhorizon.client;

import me.moltea.newhorizon.rocket.LunarFlight;
import me.moltea.newhorizon.rocket.RocketKind;
import me.moltea.newhorizon.rocket.RocketSpec;
import me.moltea.newhorizon.rocket.VoidDimension;
import net.minecraft.client.Minecraft;

/**
 * 虚空维度的星图/HUD 遥测数据源：完全由 {@link VoidClient} 的星图记录快照 + 同一套
 * {@link LunarFlight} 公式现算（与主世界实体的 {@code syncTelemetry()} 同口径），不读取任何世界实体。
 */
public final class VoidFlightSource implements FlightSource {

    public static final VoidFlightSource INSTANCE = new VoidFlightSource();

    private VoidFlightSource() {
    }

    @Override
    public boolean available(Minecraft mc) {
        return VoidClient.active() && mc != null && mc.level != null && VoidDimension.isVoid(mc.level);
    }

    @Override
    public boolean canEdit(Minecraft mc) {
        return available(mc);
    }

    @Override
    public RocketKind kind() {
        return "proton".equalsIgnoreCase(VoidClient.kind()) ? RocketKind.PROTON : RocketKind.LUNAR;
    }

    @Override
    public int entityId() {
        return VoidClient.rocketEntityId();
    }

    @Override
    public boolean isDebris() {
        return false;
    }

    @Override
    public LunarFlight.State flightStateForMap() {
        return VoidClient.state();
    }

    @Override
    public int stageMask() { return VoidClient.stageMask(); }

    @Override
    public int escapeState() { return VoidClient.escapeState(); }

    @Override
    public int escapeTicks() { return VoidClient.escapeTicks(); }

    @Override
    public int throttle() { return VoidClient.throttle(); }

    @Override
    public boolean autopilot() { return VoidClient.autopilot(); }

    @Override
    public boolean apDone() {
        LunarFlight f = VoidClient.simulation();
        return f != null && f.isApDone();
    }

    @Override
    public boolean launched() {
        LunarFlight.State s = VoidClient.state();
        return s != null && s.launched();
    }

    @Override
    public int activeStage() {
        LunarFlight f = VoidClient.simulation();
        return f != null ? f.activeStage() : -1;
    }

    @Override
    public int tank() { return VoidClient.tank(); }

    @Override
    public int fuel() {
        LunarFlight f = VoidClient.simulation();
        if (f == null) {
            return 0;
        }
        return (int) Math.round(f.fuelFraction(stageMask()) * VoidClient.tank());
    }

    @Override
    public double heatK() { return VoidClient.heatK(); }

    @Override
    public double altM() {
        LunarFlight f = VoidClient.simulation();
        return f != null ? f.altitude() : 0.0;
    }

    @Override
    public double speedMps() {
        LunarFlight f = VoidClient.simulation();
        return f != null ? f.speed() : 0.0;
    }

    @Override
    public double vspeedMps() {
        LunarFlight f = VoidClient.simulation();
        return f != null ? f.verticalSpeed() : 0.0;
    }

    private LunarFlight.Orbit orbit() {
        LunarFlight f = VoidClient.simulation();
        return f != null ? f.updateOrbit() : new LunarFlight.Orbit();
    }

    @Override
    public double apoM() { return orbit().apoAlt; }

    @Override
    public double periM() { return orbit().periAlt; }

    @Override
    public double toApoS() { return orbit().timeToApoSec; }

    @Override
    public double ecc() { return orbit().ecc; }

    @Override
    public double inclDeg() { return orbit().inclinationDeg; }

    @Override
    public float pitchDeg() {
        LunarFlight f = VoidClient.simulation();
        return f != null ? (float) f.pitchDeg() : 90.0F;
    }

    @Override
    public float headingDeg() {
        LunarFlight f = VoidClient.simulation();
        return f != null ? (float) f.headingDeg() : 90.0F;
    }

    @Override
    public double missionT() {
        LunarFlight.State s = VoidClient.state();
        return s != null ? s.missionTime() : 0.0;
    }

    @Override
    public float phaseNow() {
        LunarFlight f = VoidClient.simulation();
        return f != null ? (float) f.moonPhaseNowDeg() : 0.0F;
    }

    @Override
    public float phaseReq() {
        return (float) LunarFlight.requiredPhaseDeg();
    }

    @Override
    public double windowS() {
        LunarFlight f = VoidClient.simulation();
        return f != null ? f.secondsToWindow(orbit()) : -1.0;
    }

    @Override
    public double impactS() { return orbit().impactSec; }

    @Override
    public double impactKm() { return orbit().impactRangeM / 1000.0; }

    @Override
    public float accelG() {
        LunarFlight f = VoidClient.simulation();
        return f != null ? (float) (f.lastAccelMps2() / 9.80665) : 0.0F;
    }

    @Override
    public float qPa() {
        LunarFlight f = VoidClient.simulation();
        return f != null ? (float) f.lastQPa() : 0.0F;
    }

    @Override
    public float groundSpeedMps() {
        LunarFlight f = VoidClient.simulation();
        return f != null ? (float) f.groundSpeedMps() : 0.0F;
    }

    @Override
    public float subLatDeg() {
        LunarFlight f = VoidClient.simulation();
        return f != null ? (float) f.latDeg() : 0.0F;
    }

    @Override
    public float subLonDeg() {
        LunarFlight f = VoidClient.simulation();
        return f != null ? (float) f.lonDeg() : 0.0F;
    }

    private float dv(int idx) {
        LunarFlight f = VoidClient.simulation();
        if (f == null) {
            return 0.0F;
        }
        return (float) f.dvStage(idx, stageMask());
    }

    @Override
    public float dvS1() { return dv(0); }

    @Override
    public float dvS2() { return dv(1); }

    @Override
    public float dvS3() { return dv(2); }

    @Override
    public float stageFuelFrac(int engineIndex) {
        LunarFlight f = VoidClient.simulation();
        if (f == null || engineIndex < 0 || engineIndex > 2) {
            return -1.0F;
        }
        RocketSpec spec = "proton".equalsIgnoreCase(VoidClient.kind()) ? RocketSpec.PROTON : RocketSpec.LUNAR;
        double cap = spec.stages[engineIndex].propKg();
        return cap > 1.0E-6 ? (float) Math.max(0.0, Math.min(1.0, f.prop(engineIndex) / cap)) : -1.0F;
    }

    @Override
    public float dvTotal() {
        LunarFlight f = VoidClient.simulation();
        return f != null ? (float) f.dvTotal(stageMask()) : 0.0F;
    }

    @Override
    public float twr() {
        LunarFlight f = VoidClient.simulation();
        return f != null ? (float) f.currentTwr(stageMask(), throttle()) : 0.0F;
    }

    @Override
    public boolean chuteDeployed() {
        LunarFlight.State s = VoidClient.state();
        return s != null && s.chuteDeployed();
    }

    @Override
    public double chuteFill() {
        LunarFlight.State s = VoidClient.state();
        return s != null ? s.chuteFill() : 0.0;
    }

    @Override
    public float shieldDamage() {
        LunarFlight.State s = VoidClient.state();
        return s != null ? (float) s.shieldDamage() : 0.0F;
    }

    @Override
    public int dockRole() {
        return VoidClient.dockRole();
    }

    @Override
    public boolean landingGear() {
        try {
            return me.moltea.unbound.rocket.Outfit.decode(VoidClient.outfitCode())
                    .has(me.moltea.unbound.rocket.RocketModule.LANDING_GEAR);
        } catch (Throwable t) {
            return false;
        }
    }

    @Override
    public boolean gearDeployed() {
        LunarFlight.State s = VoidClient.state();
        return s != null && s.gearDeployed();
    }

    @Override
    public boolean nodeActive() { return VoidClient.nodeActive(); }

    @Override
    public double nodeTime() { return VoidClient.nodeTime(); }

    @Override
    public float nodeDvP() { return (float) VoidClient.nodeDvP(); }

    @Override
    public float nodeDvN() { return (float) VoidClient.nodeDvN(); }

    @Override
    public float nodeDvR() { return (float) VoidClient.nodeDvR(); }

    @Override
    public float nodeRemaining() { return (float) VoidClient.nodeRem(); }

    @Override
    public int charge() {
        int fine = chargeFine();
        return fine < 0 ? -1 : (int) Math.round(fine / 10.0);
    }

    @Override
    public int chargeFine() {
        int cap = VoidClient.chargeCap();
        return cap <= 0 ? -1 : (int) Math.round(1000.0 * VoidClient.charge() / (double) cap);
    }

    @Override
    public boolean solarOpen() { return VoidClient.solarOpen(); }
}
