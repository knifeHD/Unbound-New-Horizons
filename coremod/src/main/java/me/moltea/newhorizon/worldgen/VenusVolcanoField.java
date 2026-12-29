package me.moltea.newhorizon.worldgen;

import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;

/**
 * 金星活/死火山确定性共享场（群系源、地形密度函数、服务端喷发调度共用）。
 *
 * <p>现实依据：金星表面约 8 万座火山，其中约 1/3 为仍可能活动的盾状火山
 * （Maat Mons / Sif Mons / Ozza Mons 等），直径数十至数百公里，坡度极缓、
 * 中央塌陷破火山口，周围放射状熔岩流。
 *
 * <p>核心群系（{@code venus_active_volcano} / {@code venus_extinct_volcano}）
 * 仅在整个核心圆盘都落在原版基底 {@code VenusGeoField.biomeAt == 0} 时才覆盖，
 * 因此与 10 类新地貌零硬拼；即使核心群系不覆盖，火山地形与喷发机制仍生效。
 *
 * <p>喷发时刻完全确定：{@code (gameTimeSeconds + phase) % period < DURATION}，
 * 不依赖随机，重启后同一时间戳喷发状态一致。
 */
public final class VenusVolcanoField {

    public static final double CELL = 11000.0;
    public static final double R_CORE_ACTIVE = 920.0;
    public static final double R_CORE_EXTINCT = 820.0;
    public static final double R_SHIELD = 3100.0;
    public static final double DURATION = 50.0;

    private static final double MAXWELL_X = 3556.0, MAXWELL_Z = -72444.0;
    private static final double LAKSHMI_X = -22222.0, LAKSHMI_Z = -77778.0;

    /** 火山实例：网格坐标 + 中心 + 活/死。 */
    public record Volcano(long ix, long iz, double cx, double cz, boolean active) {

        public double period() {
            return 240.0 + Math.floor(VenusGeoField.hash01(ix, iz, 3011) * 120.0);
        }

        public double phase() {
            return VenusGeoField.hash01(ix, iz, 3012) * period();
        }

        /** 给定维度游戏时间（秒），是否正处于喷发窗口。 */
        public boolean erupting(double gameTimeSeconds) {
            return active && ((gameTimeSeconds + phase()) % period()) < DURATION;
        }

        /** 距离喷发开始还剩多少秒（不在喷发期时）；喷发中返回已经喷了多少秒。 */
        public double secondsIntoCycle(double gameTimeSeconds) {
            return (gameTimeSeconds + phase()) % period();
        }
    }

    private static final Map<Long, Boolean> ALLOW_CACHE = new ConcurrentHashMap<>();

    private VenusVolcanoField() {
    }

    /** 给定网格的火山；不存在返回 null。 */
    public static Volcano at(long ix, long iz) {
        if (VenusGeoField.hash01(ix, iz, 3001) < 0.30) {
            return null;
        }
        double cx = ix * CELL + (0.18 + 0.64 * VenusGeoField.hash01(ix, iz, 3003)) * CELL;
        double cz = iz * CELL + (0.18 + 0.64 * VenusGeoField.hash01(ix, iz, 3004)) * CELL;
        if (Math.hypot((cx - MAXWELL_X) / 11000.0, (cz - MAXWELL_Z) / 14000.0) < 1.0) {
            return null;
        }
        if (Math.hypot((cx - LAKSHMI_X) / 11000.0, (cz - LAKSHMI_Z) / 11000.0) < 1.0) {
            return null;
        }
        boolean active = VenusGeoField.hash01(ix, iz, 3002) < 0.34;
        return new Volcano(ix, iz, cx, cz, active);
    }

    private static long key(long ix, long iz) {
        return ix * 73856093L ^ iz * 19349663L;
    }

    /** 核心圆盘及外缘 8 方向采样全在原版基底，才允许覆盖为火山专属群系。 */
    public static boolean coreAllowed(Volcano v) {
        long k = key(v.ix(), v.iz());
        Boolean cached = ALLOW_CACHE.get(k);
        if (cached != null) {
            return cached;
        }
        double r = (v.active() ? R_CORE_ACTIVE : R_CORE_EXTINCT) * 0.84 + 220.0;
        boolean ok = true;
        for (int i = 0; i < 9; i++) {
            double a = i * Math.PI / 4.0;
            int px = (int) Math.round(v.cx() + (i == 8 ? 0.0 : r * Math.cos(a)));
            int pz = (int) Math.round(v.cz() + (i == 8 ? 0.0 : r * Math.sin(a)));
            if (VenusGeoField.biomeAt(px, pz) != VenusGeoField.BASE) {
                ok = false;
                break;
            }
        }
        if (ALLOW_CACHE.size() > 4096) {
            ALLOW_CACHE.clear();
        }
        ALLOW_CACHE.put(k, ok);
        return ok;
    }

    /** 群系索引：12=活火山、13=死火山；否则 -1（沿用金星地貌场）。 */
    public static int biomeAt(int bx, int bz) {
        long ix0 = (long) Math.floor(bx / CELL);
        long iz0 = (long) Math.floor(bz / CELL);
        for (long ix = ix0 - 1; ix <= ix0 + 1; ix++) {
            for (long iz = iz0 - 1; iz <= iz0 + 1; iz++) {
                Volcano v = at(ix, iz);
                if (v == null) {
                    continue;
                }
                double r = Math.hypot(bx - v.cx(), bz - v.cz());
                double rc = (v.active() ? R_CORE_ACTIVE : R_CORE_EXTINCT) * 0.84;
                if (r < rc && coreAllowed(v)) {
                    return v.active() ? 12 : 13;
                }
            }
        }
        return -1;
    }

    /** 连续盾状隆起 + 火山口塌陷 + 环脊 + 放射流纹（外缘平滑归零）。 */
    public static double terrainDelta(double bx, double bz) {
        long ix0 = (long) Math.floor(bx / CELL);
        long iz0 = (long) Math.floor(bz / CELL);
        double out = 0.0;
        for (long ix = ix0 - 1; ix <= ix0 + 1; ix++) {
            for (long iz = iz0 - 1; iz <= iz0 + 1; iz++) {
                Volcano v = at(ix, iz);
                if (v == null) {
                    continue;
                }
                double dx = bx - v.cx(), dz = bz - v.cz();
                double r = Math.hypot(dx, dz);
                if (r > R_SHIELD * 1.04) {
                    continue;
                }
                double t = r / R_SHIELD;
                double w = 1.0 - VenusGeoField.ramp(0.72, 1.04, t);
                double shield = (v.active() ? 22.0 : 26.0) * Math.pow(1.0 - VenusGeoField.smooth(t), 1.35) * w;
                double rcr = v.active() ? 560.0 : 500.0;
                double pit = -14.0 * (1.0 - VenusGeoField.ramp(0.55, 1.0, r / rcr))
                        * VenusGeoField.ramp(0.0, 0.25, r / rcr);
                double rim = 5.0 * Math.exp(-Math.pow((r / rcr - 1.02) / 0.16, 2.0));
                double th = Math.atan2(dz, dx);
                double radial = (2.2 * Math.sin(34.0 * th + 0.0007 * r)
                        + 1.4 * Math.sin(15.0 * th - 0.0004 * r))
                        * VenusGeoField.ramp(0.12, 0.34, t) * w;
                out += shield + pit + rim + radial;
            }
        }
        return out;
    }

    /** 扫描给定坐标附近（±半径格）的火山，供服务端喷发调度使用。 */
    public static void forEachNear(double bx, double bz, double radius, java.util.function.Consumer<Volcano> fn) {
        long ix0 = (long) Math.floor((bx - radius) / CELL);
        long ix1 = (long) Math.floor((bx + radius) / CELL);
        long iz0 = (long) Math.floor((bz - radius) / CELL);
        long iz1 = (long) Math.floor((bz + radius) / CELL);
        for (long ix = ix0; ix <= ix1; ix++) {
            for (long iz = iz0; iz <= iz1; iz++) {
                Volcano v = at(ix, iz);
                if (v != null && Math.hypot(v.cx() - bx, v.cz() - bz) <= radius) {
                    fn.accept(v);
                }
            }
        }
    }
}
