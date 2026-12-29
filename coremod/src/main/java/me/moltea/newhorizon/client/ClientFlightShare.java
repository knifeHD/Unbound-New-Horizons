package me.moltea.newhorizon.client;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import me.moltea.newhorizon.network.SharedFlightsPayload;
import me.moltea.newhorizon.rocket.LunarFlight;
import me.moltea.newhorizon.rocket.RocketKind;

/**
 * 客户端多人共享飞行快照缓存：{@link SharedFlightsPayload} 由服务端每 2 tick 广播，
 * 星图（其他玩家位置 / V 查看轨道）、虚空近距渲染、HUD 对接提示与碰撞预警都从这里读取。
 */
public final class ClientFlightShare {

    private ClientFlightShare() {
    }

    private static volatile List<SharedFlightsPayload.SharedFlight> FLIGHTS = List.of();
    private static volatile long revision;

    public static void accept(SharedFlightsPayload payload) {
        if (payload == null || payload.flights() == null) {
            FLIGHTS = List.of();
        } else {
            FLIGHTS = List.copyOf(payload.flights());
        }
        revision++;
    }

    public static void clear() {
        FLIGHTS = List.of();
        revision++;
    }

    public static List<SharedFlightsPayload.SharedFlight> all() {
        return FLIGHTS;
    }

    public static long revision() {
        return revision;
    }

    /** 除本机（同一 rocketId 或同一驾驶员 UUID）之外的其他玩家飞行记录。 */
    public static List<SharedFlightsPayload.SharedFlight> others(int myRocketId, UUID myPilot) {
        List<SharedFlightsPayload.SharedFlight> src = FLIGHTS;
        if (src.isEmpty()) {
            return List.of();
        }
        List<SharedFlightsPayload.SharedFlight> out = new ArrayList<>(src.size());
        for (SharedFlightsPayload.SharedFlight f : src) {
            if (f == null || f.state() == null) {
                continue;
            }
            if (f.rocketId() == myRocketId && f.rocketId() >= 0) {
                continue;
            }
            if (myPilot != null && myPilot.equals(f.pilotId())) {
                continue;
            }
            out.add(f);
        }
        return out;
    }

    public static RocketKind kindOf(SharedFlightsPayload.SharedFlight f) {
        return f != null && "proton".equalsIgnoreCase(f.kind()) ? RocketKind.PROTON : RocketKind.LUNAR;
    }

    public static LunarFlight.State stateOf(SharedFlightsPayload.SharedFlight f) {
        return f == null ? null : f.state();
    }
}
