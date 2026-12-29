package me.moltea.newhorizon.client;

import me.moltea.newhorizon.network.ComputerStatePayload;
import me.moltea.newhorizon.rocket.RocketComputer;

/** 客户端：自动驾驶火箭电脑最新状态（服务端 ComputerStatePayload 同步，HUD/输入层读取）。 */
public final class ComputerClient {

    private ComputerClient() {
    }

    private static volatile boolean installed;
    private static volatile int mode;
    private static volatile boolean fromOrbit;
    private static volatile double lat;
    private static volatile double lon;
    private static volatile String targetId = "moon";
    private static volatile boolean armed;
    private static volatile int statusCode;
    private static volatile String statusMsg = "";
    private static volatile int tier = 0;
    private static volatile String dockTargetName = "";

    public static void accept(ComputerStatePayload p) {
        installed = p.installed();
        mode = p.mode();
        fromOrbit = p.fromOrbit();
        lat = p.targetLat();
        lon = p.targetLon();
        targetId = p.targetId() == null || p.targetId().isEmpty() ? "moon" : p.targetId();
        armed = p.armed();
        statusCode = p.statusCode();
        statusMsg = p.statusMsg() == null ? "" : p.statusMsg();
        tier = p.tier();
        dockTargetName = p.dockTargetName() == null ? "" : p.dockTargetName();
    }

    public static void clear() {
        installed = false;
        mode = 0;
        fromOrbit = false;
        lat = 0;
        lon = 0;
        targetId = "moon";
        armed = false;
        statusCode = 0;
        statusMsg = "";
        tier = 0;
        dockTargetName = "";
    }

    public static boolean installed() { return installed; }
    public static int mode() { return mode; }
    public static boolean fromOrbit() { return fromOrbit; }
    public static double lat() { return lat; }
    public static double lon() { return lon; }
    public static String targetId() { return targetId; }
    public static boolean armed() { return armed; }
    public static int statusCode() { return statusCode; }
    public static String statusMsg() { return statusMsg; }
    public static int tier() { return tier; }
    public static String dockTargetName() { return dockTargetName; }
    public static String tierName() { return tier == 1 ? "HV" : "LV"; }

    public static String modeName() {
        return switch (mode) {
            case RocketComputer.MODE_ORBIT -> "入轨";
            case RocketComputer.MODE_COORD -> "坐标点对点";
            case RocketComputer.MODE_PLANET -> "目的地星球";
            case RocketComputer.MODE_DOCK -> "对接程序";
            default -> "未选择";
        };
    }
}
