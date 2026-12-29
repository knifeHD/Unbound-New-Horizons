package me.moltea.newhorizon.client;

import java.lang.reflect.Field;

import me.moltea.newhorizon.NewHorizonCore;
import net.minecraft.client.renderer.ShaderInstance;

/**
 * 把本模组的高空「大气稀薄度」{@link AtmosphereState#spaceFactor()} 推给 UNBOUND 主世界 3D 天空盒着色器
 * （{@code unbound:overworld_sky} 的 {@code NhSpace} uniform）。
 *
 * <p>原因（2026-12-21 23:2x 实测定位）：主世界的天空被 Unbound 模组的 {@code OverworldSkybox}
 * 全屏着色器整体接管，原版 {@code ClientLevel.getSkyColor} 不再参与绘制，所以只改原版颜色完全看不到变化。
 * 这里用反射读取 {@code me.moltea.unbound.client.space.OverworldSkybox.shader}（不引入编译期依赖，
 * Unbound 缺失时安全跳过），每 tick 把最新稀薄度写进着色器；着色器侧据此把蓝天/暮光/大气光晕混合到深空底色，
 * 并让星野随高度显现 —— 天空随主世界 Y 从蓝逐渐变黑。</p>
 */
public final class UnboundSkyPush {

    private static boolean resolved;
    private static Field shaderField;
    private static boolean warned;

    private UnboundSkyPush() {
    }

    private static synchronized void resolve() {
        if (resolved) {
            return;
        }
        resolved = true;
        try {
            Class<?> cls = Class.forName("me.moltea.unbound.client.space.OverworldSkybox");
            Field f = cls.getDeclaredField("shader");
            f.setAccessible(true);
            shaderField = f;
        } catch (Throwable t) {
            shaderField = null; // Unbound 不存在/改名：静默跳过（原版路径不受影响）
        }
    }

    /** 每客户端 tick 调用：space 0=正常大气，1=完全太空。 */
    public static void push(float space) {
        if (!resolved) {
            resolve();
        }
        if (shaderField == null) {
            return;
        }
        try {
            Object o = shaderField.get(null);
            if (!(o instanceof ShaderInstance sh)) {
                return; // 首帧尚未创建着色器实例，下 tick 再推
            }
            var u = sh.getUniform("NhSpace");
            if (u != null) {
                u.set(Math.max(0.0F, Math.min(1.0F, space)));
            }
        } catch (Throwable t) {
            if (!warned) {
                warned = true;
                NewHorizonCore.LOG.warn("[NH-Flight] 推送高空天空参数 NhSpace 失败（忽略）：{}", t.toString());
            }
        }
    }
}
