package me.moltea.newhorizon.client;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import net.minecraft.network.chat.Component;

/**
 * 包内全局「现实」滤镜（me.moltea.unbound.client.space.RealityFilter）的开关状态。
 *
 * <p>状态持久化到 {@code config/new_horizoncore_reality_filter.txt}（"1" 开 / "0" 关），
 * 由 ESC 暂停菜单按钮切换；任何 IO 异常都静默降级为默认开启，不影响进世界。
 */
public final class RealityFilterToggle {

    private static final Path CONFIG = Path.of("config", "new_horizoncore_reality_filter.txt");
    private static boolean enabled = true;

    static {
        try {
            if (Files.isRegularFile(CONFIG)) {
                String raw = Files.readString(CONFIG, StandardCharsets.UTF_8).trim();
                enabled = !"0".equals(raw);
            }
        } catch (Throwable ignored) {
            enabled = true;
        }
    }

    private RealityFilterToggle() {
    }

    public static boolean enabled() {
        return enabled;
    }

    public static Component label() {
        return Component.literal(enabled ? "现实滤镜：开" : "现实滤镜：关");
    }

    public static void toggle() {
        enabled = !enabled;
        try {
            Path parent = CONFIG.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(CONFIG, enabled ? "1" : "0", StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
            // 写配置失败不影响本次会话内即时切换
        }
    }
}
