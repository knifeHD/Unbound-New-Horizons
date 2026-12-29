package me.moltea.newhorizon.mixin;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import me.moltea.newhorizon.client.RealityFilterToggle;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 在 ESC 暂停菜单底部加一个「现实滤镜：开/关」按钮，即时切换全局滤镜并持久化。
 *
 * <p>位置对齐原版最后一行按钮（disconnectButton），若低分辨率下会超出屏幕则退到右上角。
 *
 * <p>注意：本工程手工打 jar、不带 refmap，因此不 @Shadow Minecraft 自身成员
 * （尤其父类 Screen 的泛型方法 addRenderableWidget 会导致 MixinApplyError）；
 * 宽高直接用 Screen 的 public 字段，私有字段与父类 protected 方法用反射访问。
 */
@Mixin(PauseScreen.class)
public abstract class PauseScreenRealityButtonMixin {

    private static Button nh$disconnectButton(Screen screen) {
        Field fallback = null;
        for (Field f : PauseScreen.class.getDeclaredFields()) {
            if (f.getType() == Button.class) {
                if ("disconnectButton".equals(f.getName())) {
                    try {
                        f.setAccessible(true);
                        return (Button) f.get(screen);
                    } catch (ReflectiveOperationException ignored) {
                        return null;
                    }
                }
                fallback = f;
            }
        }
        if (fallback != null) {
            try {
                fallback.setAccessible(true);
                return (Button) fallback.get(screen);
            } catch (ReflectiveOperationException ignored) {
                return null;
            }
        }
        return null;
    }

    private static void nh$addWidget(Screen screen, Button btn) {
        Method fallback = null;
        for (Method m : Screen.class.getDeclaredMethods()) {
            if (m.getParameterCount() == 1
                    && m.getParameterTypes()[0] == GuiEventListener.class
                    && m.getReturnType() == GuiEventListener.class) {
                if ("addRenderableWidget".equals(m.getName())) {
                    fallback = m;
                    break;
                }
                if (fallback == null) {
                    fallback = m;
                }
            }
        }
        if (fallback == null) {
            return;
        }
        try {
            fallback.setAccessible(true);
            fallback.invoke(screen, btn);
        } catch (ReflectiveOperationException e) {
            // 按钮加不上不应阻断暂停菜单
        }
    }

    @Inject(method = "init", at = @At("TAIL"))
    private void nh$addRealityFilterButton(CallbackInfo ci) {
        Screen screen = (Screen) (Object) this;
        int width = screen.width;
        int height = screen.height;

        int x;
        int y;
        Button disconnect = nh$disconnectButton(screen);
        if (disconnect != null) {
            x = disconnect.getX();
            y = disconnect.getY() + disconnect.getHeight() + 4;
            if (y + 20 > height - 4) {
                x = Math.max(4, width - 204 - 8);
                y = 8;
            }
        } else {
            x = Math.max(4, width - 204 - 8);
            y = 8;
        }

        Button btn = Button.builder(RealityFilterToggle.label(), self -> {
            RealityFilterToggle.toggle();
            self.setMessage(RealityFilterToggle.label());
        }).bounds(x, y, 204, 20).build();
        nh$addWidget(screen, btn);
    }
}
