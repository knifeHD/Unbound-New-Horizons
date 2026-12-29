package me.moltea.newhorizon.client;

import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;

/** 虚空太空行走（EVA）客户端状态：切换相机模式、供渲染/输入层判断。 */
public final class VoidEvaClient {

    private VoidEvaClient() {
    }

    private static volatile boolean eva;
    private static CameraType prevCamera = CameraType.FIRST_PERSON;

    public static boolean isEva() {
        return eva;
    }

    public static void setEva(boolean on) {
        if (eva == on) {
            return;
        }
        eva = on;
        Minecraft mc = Minecraft.getInstance();
        if (mc.options == null) {
            return;
        }
        if (on) {
            // 2026-12-25：太空 EVA 交回正常 MC 视角/HUD（第一人称宇航员视角，F5 正常切换），不再强锁第三人称。
            prevCamera = mc.options.getCameraType();
            mc.options.setCameraType(CameraType.FIRST_PERSON);
        } else {
            mc.options.setCameraType(prevCamera == null ? CameraType.FIRST_PERSON : prevCamera);
        }
    }

    /** 离开虚空或断线时清理（不广播）。 */
    public static void reset() {
        setEva(false);
    }
}
