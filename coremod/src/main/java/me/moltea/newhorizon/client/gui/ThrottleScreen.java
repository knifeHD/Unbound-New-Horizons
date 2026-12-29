package me.moltea.newhorizon.client.gui;

import me.moltea.newhorizon.network.SelectTargetPayload;
import me.moltea.newhorizon.network.SetThrottlePayload;
import me.moltea.newhorizon.network.ThrottleStatePayload;
import me.moltea.newhorizon.rocket.CelestialBodies;
import me.moltea.newhorizon.rocket.ProtonRocketSpec;
import me.moltea.newhorizon.rocket.RocketStage;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import java.util.List;

/**
 * 节流阀 GUI —— <b>KSP 式飞行 HUD 风格</b>（2026-12-21 用户要求）。
 *
 * <p>布局照 KSP 飞行界面屏幕底部那一排仪表盘：
 * <ul>
 *   <li>最左：<b>分级栏</b>（竖排 1/2/3 级小图标，分级 Δv 标注）；</li>
 *   <li>左中：<b>节流阀竖条</b>（0~100%，绿条 + 10% 刻度 + 白色手柄），下方 G 力/加速度读数；</li>
 *   <li>正中：<b>导航球</b>（上蓝下褐半球 + 白色地平线 + 金色 V 水平标志，纯绘制不占贴图），
 *       上方绿色速度读数、下方 HDG 航向读数；</li>
 *   <li>右侧：<b>信息面板</b>（目标星球选择、状态、可用/需求 Δv、分段 Δv、转移天数/相位角/会合周期、点火总时长）。</li>
 * </ul>
 * 配色沿用 KSP：深色半透明底、KSP 绿（速度/可用）、黄色（顺行/警告）、橙红（不可用/超限）、白色正文。</p>
 */
public class ThrottleScreen extends Screen {

    private static final int W = 360;
    private static final int H = 176;

    // KSP HUD 配色
    private static final int PANEL_BG = 0xD8101418;      // 深色半透明底
    private static final int PANEL_EDGE = 0xFF3C4A58;
    private static final int TROUGH_OUTLINE = 0xFF05070A;
    private static final int TROUGH_FILL = 0xFF141C24;
    private static final int KSP_GREEN = 0xFF7CFC4A;
    private static final int KSP_GREEN_DIM = 0xFF3FA82A;
    private static final int KSP_AMBER = 0xFFF0B040;
    private static final int KSP_YELLOW = 0xFFFFE04A;
    private static final int KSP_RED = 0xFFFF5A4A;
    private static final int KSP_CYAN = 0xFF9FE8FF;
    private static final int TEXT = 0xFFF2F5F8;
    private static final int DIM = 0xFF9AA7B8;

    private static final int SKY_TOP = 0xFF1E6FC4;
    private static final int SKY_LOW = 0xFF63B8F2;
    private static final int GROUND_TOP = 0xFF9A6A32;
    private static final int GROUND_LOW = 0xFF5E3E1C;

    private int leftPos;
    private int topPos;

    private int throttlePercent;
    private String targetId;
    private double twrFull;
    private double twrActual;
    private double dvAvailable;
    private double dvRequired;
    private double launchDv;
    private double departureDv;
    private double captureDv;
    private double landingDv;
    private double phaseAngleDeg;
    private double transferDays;
    private double synodicDays;
    private double burnSecondsAtThrottle;
    private boolean canLiftOff;
    private boolean enoughDeltaV;

    private boolean dragging;
    private int lastSent = -1;

    public ThrottleScreen(ThrottleStatePayload payload) {
        super(Component.translatable("gui.new_horizoncore.throttle.title"));
        this.apply(payload);
    }

    /** 应用服务端快照（打开时与每次回包）。 */
    public void apply(ThrottleStatePayload p) {
        this.throttlePercent = p.throttlePercent();
        this.targetId = p.targetId();
        this.twrFull = p.twrFull();
        this.twrActual = p.twrActual();
        this.dvAvailable = p.dvAvailable();
        this.dvRequired = p.dvRequired();
        this.launchDv = p.launchDv();
        this.departureDv = p.departureDv();
        this.captureDv = p.captureDv();
        this.landingDv = p.landingDv();
        this.phaseAngleDeg = p.phaseAngleDeg();
        this.transferDays = p.transferDays();
        this.synodicDays = p.synodicDays();
        this.burnSecondsAtThrottle = p.burnSecondsAtThrottle();
        this.canLiftOff = p.canLiftOff();
        this.enoughDeltaV = p.enoughDeltaV();
    }

    @Override
    protected void init() {
        // KSP 式：贴在屏幕底部中央（HUD 仪表盘位置）
        this.leftPos = (this.width - W) / 2;
        this.topPos = this.height - H - 12;
    }

    // ── 几何 ──────────────────────────────────────────────────────────────
    private static final int GAUGE_W = 16;
    private static final int GAUGE_H = 96;

    private int gaugeX() {
        return leftPos + 58;
    }

    private int gaugeY() {
        return topPos + 34;
    }

    private int ballCx() {
        return leftPos + 122;
    }

    private int ballCy() {
        return topPos + 86;
    }

    private static final int BALL_R = 34;

    private int targetLeftX() {
        return leftPos + 186;
    }

    private int targetRightX() {
        return leftPos + 348;
    }

    private int targetY() {
        return topPos + 28;
    }

    // ── 渲染 ──────────────────────────────────────────────────────────────
    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        int x = this.leftPos;
        int y = this.topPos;

        // HUD 底板（上缘一条亮线，KSP 面板质感）
        g.fill(x, y, x + W, y + H, PANEL_BG);
        outline(g, x, y, W, H, PANEL_EDGE);
        g.fill(x + 4, y + 18, x + W - 4, y + 19, 0xFF4A5868);
        g.drawString(this.font, Component.translatable("gui.new_horizoncore.throttle.title"),
                x + 8, y + 5, KSP_AMBER, false);

        renderStaging(g);
        renderThrottleAndG(g);
        renderNavball(g);

        // ── 右侧信息面板 ──
        int rx = leftPos + 178;
        int ry = targetY();
        CelestialBodies.Body body = CelestialBodies.byPlanetId(this.targetId);
        String targetName = body != null ? body.zhName() : this.targetId;
        button(g, targetLeftX(), ry, 12, 12, "<", mouseX, mouseY);
        String tgt = Component.translatable("gui.new_horizoncore.throttle.target", targetName).getString();
        g.drawString(this.font, tgt, leftPos + 200 + (130 - this.font.width(tgt)) / 2, ry + 2, KSP_CYAN, false);
        button(g, targetRightX(), ry, 12, 12, ">", mouseX, mouseY);

        int ly = ry + 16;
        line(g, rx, ly, Component.translatable("gui.new_horizoncore.throttle.status").getString(),
                this.statusText(), this.statusColor());
        ly += 11;
        line(g, rx, ly, Component.translatable("gui.new_horizoncore.throttle.dv").getString(),
                String.format("%.0f / %.0f m/s", this.dvAvailable, this.dvRequired),
                this.enoughDeltaV ? KSP_GREEN : KSP_RED);
        ly += 11;
        g.drawString(this.font, Component.translatable("gui.new_horizoncore.throttle.breakdown").getString(),
                rx, ly, DIM, false);
        ly += 10;
        g.drawString(this.font, String.format("%s %.0f  %s %.0f  %s %.0f  %s %.0f",
                "起飞", this.launchDv, "转移", this.departureDv, "捕获", this.captureDv, "着陆", this.landingDv),
                rx, ly, TEXT, false);
        ly += 11;
        g.drawString(this.font, Component.translatable("gui.new_horizoncore.throttle.transfer",
                        String.format("%.1f", this.transferDays), String.format("%+.1f", this.phaseAngleDeg)).getString(),
                rx, ly, KSP_YELLOW, false);
        ly += 10;
        g.drawString(this.font, Component.translatable("gui.new_horizoncore.throttle.synodic",
                String.format("%.1f", this.synodicDays)).getString(), rx, ly, DIM, false);
        ly += 10;
        String burn = Double.isFinite(this.burnSecondsAtThrottle)
                ? String.format("%.0f s", this.burnSecondsAtThrottle) : "∞";
        g.drawString(this.font, Component.translatable("gui.new_horizoncore.throttle.burn", burn).getString(),
                rx, ly, KSP_GREEN, false);

        g.drawString(this.font, Component.translatable("gui.new_horizoncore.throttle.hint"),
                x + 8, y + H - 13, DIM, false);
    }

    /** 左下分级栏：竖排三级（当前起飞级高亮）。 */
    private void renderStaging(GuiGraphics g) {
        int sx = leftPos + 8;
        int sy = topPos + 34;
        List<RocketStage> stages = ProtonRocketSpec.stages();
        for (int i = 0; i < stages.size(); i++) {
            int by = sy + i * 28;
            boolean active = i == 0;
            int bg = active ? 0xFF2A3A22 : 0xFF1A222C;
            int edge = active ? KSP_GREEN : 0xFF3C4A58;
            g.fill(sx, by, sx + 42, by + 24, bg);
            outline(g, sx, by, 42, 24, edge);
            g.drawString(this.font, String.valueOf(i + 1), sx + 3, by + 3, active ? KSP_GREEN : TEXT, false);
            String dv = String.format("%.0f", stages.get(i).deltaV());
            g.drawString(this.font, dv, sx + 42 - 3 - this.font.width(dv), by + 3, active ? KSP_GREEN : DIM, false);
            g.drawString(this.font, "Δv m/s", sx + 3, by + 13, DIM, false);
        }
    }

    /** 节流阀竖条 + 百分比 + G 力表（KSP：导航球左侧）。 */
    private void renderThrottleAndG(GuiGraphics g) {
        int gx = gaugeX();
        int gy = gaugeY();
        // 凹槽
        g.fill(gx, gy, gx + GAUGE_W, gy + GAUGE_H, TROUGH_OUTLINE);
        g.fill(gx + 1, gy + 1, gx + GAUGE_W - 1, gy + GAUGE_H - 1, TROUGH_FILL);
        int innerH = GAUGE_H - 2;
        int fillH = Math.round(innerH * (this.throttlePercent / 100.0F));
        if (fillH > 0) {
            int top = gy + 1 + (innerH - fillH);
            // KSP 绿条带分段横纹
            g.fill(gx + 2, top, gx + GAUGE_W - 2, gy + GAUGE_H - 1, KSP_GREEN_DIM);
            g.fill(gx + 2, top, gx + GAUGE_W - 2, top + Math.max(2, fillH / 6), KSP_GREEN);
            for (int yy = top + 4; yy < gy + GAUGE_H - 1; yy += 6) {
                g.fill(gx + 2, yy, gx + GAUGE_W - 2, yy + 1, 0x55000000);
            }
        }
        // 10% 刻度
        for (int i = 0; i <= 10; i++) {
            int ty = gy + GAUGE_H - 1 - Math.round(innerH * (i / 10.0F));
            int tw = (i % 5 == 0) ? 5 : 3;
            g.fill(gx + GAUGE_W + 1, ty, gx + GAUGE_W + 1 + tw, ty + 1, DIM);
        }
        // 白色手柄（KSP 滑块）
        int handleY = gy + 1 + (innerH - Math.round(innerH * (this.throttlePercent / 100.0F)));
        g.fill(gx - 2, handleY - 2, gx + GAUGE_W + 2, handleY + 2, 0xFFF2F5F8);
        outline(g, gx - 2, handleY - 2, GAUGE_W + 4, 4, 0xFF000000);

        // 百分比
        g.drawString(this.font, this.throttlePercent + "%", gx - 2, gy - 12, KSP_GREEN, false);
        g.drawString(this.font, Component.translatable("gui.new_horizoncore.throttle.label"),
                gx - 2, gy + GAUGE_H + 5, DIM, false);

        // G 力（KSP 节流阀下方的 G 表：当前 = 推重比×g）
        double gNow = this.twrActual;
        g.drawString(this.font, String.format("%.2f G", gNow), gx - 2, gy + GAUGE_H + 15,
                gNow > 4.0 ? KSP_RED : KSP_GREEN, false);
        g.drawString(this.font, Component.translatable("gui.new_horizoncore.throttle.twr_full",
                String.format("%.2f", this.twrFull)).getString(), gx - 2, gy + GAUGE_H + 25, DIM, false);
    }

    /** 导航球（纯绘制）：上蓝天、下褐地、白地平线、金色 V 水平标志。 */
    private void renderNavball(GuiGraphics g) {
        int cx = ballCx();
        int cy = ballCy();
        int r = BALL_R;

        // 顶部速度读数（绿色，KSP 口径 m/s）
        String spd = String.format("%.0f m/s", Math.max(0, this.dvAvailable));
        g.drawString(this.font, spd, cx - this.font.width(spd) / 2, cy - r - 14, KSP_GREEN, false);

        for (int dy = -r; dy <= r; dy++) {
            int half = (int) Math.sqrt((double) (r * r - dy * dy));
            int color;
            if (dy < 0) {
                float t = (dy + r) / (float) r; // 顶部 0 → 地平线 1
                color = blend(SKY_TOP, SKY_LOW, t);
            } else {
                float t = dy / (float) r;
                color = blend(GROUND_TOP, GROUND_LOW, t);
            }
            g.fill(cx - half, cy + dy, cx + half + 1, cy + dy + 1, color);
        }
        // 地平线（白色）
        g.fill(cx - r, cy, cx + r + 1, cy + 1, 0xFFFFFFFF);
        // 俯仰刻度（每 10° 小横线，地平线上下）
        for (int a = 1; a <= 4; a++) {
            int oy = a * (r / 5);
            int w = Math.max(4, r / 6);
            if (cy - oy > cy - r + 2) {
                g.fill(cx - w / 2, cy - oy, cx + w / 2 + 1, cy - oy + 1, 0x99FFFFFF);
                g.fill(cx - w / 2, cy + oy, cx + w / 2 + 1, cy + oy + 1, 0x99FFFFFF);
            }
        }
        // 金色 V 水平标志（固定在中心）
        int gold = 0xFFFFC83A;
        g.fill(cx - 7, cy - 3, cx - 5, cy - 1, gold);
        g.fill(cx - 5, cy - 1, cx - 3, cy + 1, gold);
        g.fill(cx - 3, cy + 1, cx - 1, cy + 3, gold);
        g.fill(cx - 1, cy + 1, cx + 2, cy + 3, gold);
        g.fill(cx + 2, cy + 1, cx + 4, cy - 1, gold);
        g.fill(cx + 4, cy - 1, cx + 6, cy - 3, gold);
        g.fill(cx + 6, cy - 3, cx + 8, cy - 1, gold);

        // 球外圈
        outlineRing(g, cx, cy, r + 2, 0xFF2A3644);

        // 底部航向读数（KSP 的 HDG 090° 绿色小字）
        String hdg = "HDG 090°";
        g.drawString(this.font, hdg, cx - this.font.width(hdg) / 2, cy + r + 5, KSP_GREEN, false);
    }

    private static void outlineRing(GuiGraphics g, int cx, int cy, int r, int color) {
        // 用四段矩形近似圆环（足够像素风）
        g.fill(cx - r, cy - 1, cx + r + 1, cy + 1, color);
        g.fill(cx - 1, cy - r, cx + 1, cy + r + 1, color);
        int d = (int) (r * 0.72);
        g.fill(cx - d, cy - d, cx - d + 2, cy - d + 2, color);
        g.fill(cx + d - 1, cy - d, cx + d + 1, cy - d + 2, color);
        g.fill(cx - d, cy + d - 1, cx - d + 2, cy + d + 1, color);
        g.fill(cx + d - 1, cy + d - 1, cx + d + 1, cy + d + 1, color);
    }

    private static int blend(int a, int b, float t) {
        t = Mth.clamp(t, 0.0F, 1.0F);
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        int rr = (int) (ar + (br - ar) * t);
        int rg = (int) (ag + (bg - ag) * t);
        int rb = (int) (ab + (bb - ab) * t);
        return 0xFF000000 | (rr << 16) | (rg << 8) | rb;
    }

    private String statusText() {
        if (this.throttlePercent <= 0) {
            return Component.translatable("gui.new_horizoncore.throttle.status_zero").getString();
        }
        if (!this.canLiftOff) {
            return Component.translatable("gui.new_horizoncore.throttle.status_no_twr").getString();
        }
        if (!this.enoughDeltaV) {
            return Component.translatable("gui.new_horizoncore.throttle.status_no_dv").getString();
        }
        return Component.translatable("gui.new_horizoncore.throttle.status_ok").getString();
    }

    private int statusColor() {
        if (this.throttlePercent <= 0 || !this.canLiftOff || !this.enoughDeltaV) {
            return KSP_RED;
        }
        return KSP_GREEN;
    }

    private void line(GuiGraphics g, int x, int y, String label, String value, int color) {
        g.drawString(this.font, label, x, y, DIM, false);
        g.drawString(this.font, value, x + 52, y, color, false);
    }

    private void button(GuiGraphics g, int x, int y, int w, int h, String label, int mouseX, int mouseY) {
        boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
        g.fill(x, y, x + w, y + h, hover ? 0xFF3A4E62 : 0xFF1A2634);
        outline(g, x, y, w, h, hover ? KSP_AMBER : 0xFF3C4A58);
        g.drawString(this.font, label, x + (w - this.font.width(label)) / 2, y + 2, TEXT, false);
    }

    private static void outline(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h, color);
        g.fill(x + w - 1, y, x + w, y + h, color);
    }

    // ── 输入 ──────────────────────────────────────────────────────────────
    private void setFromMouse(double my) {
        int gy = gaugeY();
        int innerH = GAUGE_H - 2;
        float frac = (float) (1.0 - (my - (gy + 1)) / innerH);
        int pct = Math.round(Mth.clamp(frac, 0.0F, 1.0F) * 100.0F);
        if (pct != this.throttlePercent) {
            this.throttlePercent = pct;
            sendThrottle();
        }
    }

    private void sendThrottle() {
        if (this.throttlePercent != this.lastSent) {
            this.lastSent = this.throttlePercent;
            SetThrottlePayload.send(this.throttlePercent);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        int gx = gaugeX();
        int gy = gaugeY();
        if (mouseX >= gx - 6 && mouseX < gx + GAUGE_W + 8 && mouseY >= gy - 4 && mouseY < gy + GAUGE_H + 4) {
            this.dragging = true;
            setFromMouse(mouseY);
            return true;
        }
        int ty = targetY();
        if (mouseX >= targetLeftX() && mouseX < targetLeftX() + 12 && mouseY >= ty && mouseY < ty + 12) {
            SelectTargetPayload.send(-1);
            return true;
        }
        if (mouseX >= targetRightX() && mouseX < targetRightX() + 12 && mouseY >= ty && mouseY < ty + 12) {
            SelectTargetPayload.send(1);
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (this.dragging) {
            setFromMouse(mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        this.dragging = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int pct = Mth.clamp(this.throttlePercent + (scrollY > 0 ? 5 : -5), 0, 100);
        if (pct != this.throttlePercent) {
            this.throttlePercent = pct;
            sendThrottle();
            return true;
        }
        return false;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        int step = (modifiers & 1) != 0 ? 10 : 5; // Shift 加速
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_UP || keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_W) {
            changeThrottle(step);
            return true;
        }
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_DOWN || keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_S) {
            changeThrottle(-step);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void changeThrottle(int delta) {
        int pct = Mth.clamp(this.throttlePercent + delta, 0, 100);
        if (pct != this.throttlePercent) {
            this.throttlePercent = pct;
            sendThrottle();
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
