package me.moltea.newhorizon.client.map;

import java.util.ArrayList;
import java.util.List;

import me.moltea.newhorizon.rocket.LunarRocketEntity;
import me.moltea.newhorizon.rocket.SolarEphemeris;

/**
 * 客户端飞行轨迹（星图里的青白色「已飞路径」）：乘坐火箭期间每 tick 采样惯性系位置，
 * 升空后约 1 秒一个点（或位移超过 3 km），最多保留 3000 点（≈ 50 分钟轨道飞行）。
 */
public final class FlightTrail {

    private static final int MAX_POINTS = 3000;
    private static final int SAMPLE_INTERVAL_TICKS = 20;
    private static final double SAMPLE_MIN_MOVE_M = 15000.0;

    private static final List<double[]> POINTS = new ArrayList<>();
    private static int entityId = -1;
    private static int sinceSample = 999;

    private FlightTrail() {
    }

    /** 每客户端 tick 调用一次（骑乘登月火箭时）。 */
    public static void tick(LunarRocketEntity rocket) {
        if (rocket == null) {
            return;
        }
        tickPoint(rocket.getId(), rocket.launched(), rocket.centerId(), rocket.flightPx(), rocket.flightPy(),
                rocket.flightPz(), rocket.missionT());
    }

    /** 虚空维度里的采样：位置取星图记录快照（中心天体局部系），转换成地心惯性显示坐标后记录。 */
    public static void tickVoid(int rocketId, boolean launched, String centerId, double x, double y, double z,
                                double missionT) {
        tickPoint(rocketId, launched, centerId, x, y, z, missionT);
    }

    private static void tickPoint(int rocketId, boolean launched, String centerId, double lx, double ly, double lz,
                                  double missionT) {
        if (rocketId != entityId) {
            entityId = rocketId;
            POINTS.clear();
            sinceSample = 999;
        }
        if (!launched) {
            return; // 台上静止不记
        }
        // 星图所有采样统一为地心惯性显示系：中心天体局部坐标必须加上该时刻天体星历位置
        double[] xyz = SolarEphemeris.displayPos(centerId, lx, ly, lz, missionT);
        double x = xyz[0], y = xyz[1], z = xyz[2];
        boolean sample = POINTS.isEmpty() || sinceSample >= SAMPLE_INTERVAL_TICKS;
        if (!sample) {
            double[] last = POINTS.get(POINTS.size() - 1);
            double dx = x - last[0], dy = y - last[1], dz = z - last[2];
            sample = dx * dx + dy * dy + dz * dz > SAMPLE_MIN_MOVE_M * SAMPLE_MIN_MOVE_M;
        }
        if (sample) {
            POINTS.add(new double[]{x, y, z, missionT});
            if (POINTS.size() > MAX_POINTS) {
                POINTS.remove(0);
            }
            sinceSample = 0;
        }
        sinceSample++;
    }

    public static void clear() {
        POINTS.clear();
        entityId = -1;
        sinceSample = 999;
    }

    /** 该火箭的轨迹点（{x,y,z,t}，地心惯性系 m / s）；不是当前追踪的火箭返回空表。 */
    public static List<double[]> points(int id) {
        return id == entityId ? POINTS : List.of();
    }
}
