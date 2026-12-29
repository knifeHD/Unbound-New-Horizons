package me.moltea.newhorizon.client;

/** 自动驾驶火箭电脑客户端只读状态门面（静态方法转发到 {@link ComputerClient}，供 HUD 等直接调用）。 */
public final class ComputerClientAPI {
    private ComputerClientAPI() {
    }

    public static boolean installed() { return ComputerClient.installed(); }
    public static int mode() { return ComputerClient.mode(); }
    public static boolean fromOrbit() { return ComputerClient.fromOrbit(); }
    public static double lat() { return ComputerClient.lat(); }
    public static double lon() { return ComputerClient.lon(); }
    public static String targetId() { return ComputerClient.targetId(); }
    public static boolean armed() { return ComputerClient.armed(); }
    public static int statusCode() { return ComputerClient.statusCode(); }
    public static String statusMsg() { return ComputerClient.statusMsg(); }
    public static String modeName() { return ComputerClient.modeName(); }
    public static int tier() { return ComputerClient.tier(); }
    public static String dockTargetName() { return ComputerClient.dockTargetName(); }
    /** 电脑是否正在执行程序（执行中才封锁玩家手动操纵；中断/待机时玩家可手动操作）。 */
    public static boolean active() { return ComputerClient.installed() && ComputerClient.armed(); }
    public static String tierName() { return ComputerClient.tierName(); }
}
