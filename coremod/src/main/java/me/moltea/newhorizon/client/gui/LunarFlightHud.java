package me.moltea.newhorizon.client.gui;

import com.mojang.blaze3d.vertex.PoseStack;

import me.moltea.newhorizon.client.ClientFlightShare;
import me.moltea.newhorizon.client.ComputerClientAPI;
import me.moltea.newhorizon.client.FlightSource;
import me.moltea.newhorizon.client.LunarSeatClient;
import me.moltea.newhorizon.client.RocketFlightSource;
import me.moltea.newhorizon.client.VoidClient;
import me.moltea.newhorizon.client.VoidEvaClient;
import me.moltea.newhorizon.client.VoidFlightSource;
import me.moltea.newhorizon.network.SharedFlightsPayload;
import me.moltea.newhorizon.rocket.CelestialBodies;
import me.moltea.newhorizon.rocket.Docking;
import me.moltea.newhorizon.rocket.LunarFlight;
import me.moltea.newhorizon.rocket.LunarRocketEntity;
import me.moltea.newhorizon.rocket.RocketKind;
import me.moltea.newhorizon.rocket.VoidDimension;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;

/**
 * 登月火箭实体驾驶时的 <b>图形化实时飞行 HUD</b>（480×270 虚拟画布）。
 *
 * <p>2026-12-23 改版：全部读数尽可能做成图形仪表——
 * 左侧分段卡片（Δv 条 + 火焰）、节流阀竖条、G/TWR/Q 三只半圆表盘；
 * 右上导航球；右侧仪器面板：任务钟、对数高度带、垂直速度柱、轨道椭圆图（Ap/Pe 与飞船亮点）、
 * 伞/热盾/温度三条图标能量条、模式徽标、撞击/节点/窗口芯片、倾角/偏心率条；
 * 左上电脑面板：任务图标瓦片 + 6 步节点时间线 + 电池/太阳能图形 + 键帽行。</p>
 */
public final class LunarFlightHud {

    private static final float VW = 480f;
    private static final float VH = 270f;

    // KSP 配色
    private static final int PANEL_BG = 0xE010161D;
    private static final int PANEL_EDGE = 0xFF3C4A58;
    private static final int PANEL_TOP = 0xFF2B3B4C;
    private static final int SUB_BG = 0xFF0B1319;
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
    private static final int FAINT = 0xFF5A6672;
    private static final int ENERGY_DARK = 0xFF18232D;

    private static final int SKY_TOP = 0xFF1E5FB4;
    private static final int SKY_LOW = 0xFF63B8F2;
    private static final int GROUND_TOP = 0xFF9A6A32;
    private static final int GROUND_LOW = 0xFF5E3E1C;

    private static final int NAV_CX = 416;
    private static final int NAV_CY = 70;
    private static final int NAV_R = 32;

    /** 导航球速度参考系：0 = 地面/地表相对（SURF），1 = 轨道惯性（ORB）；N 键切换。 */
    private static volatile int navSpeedMode = 0;

    public static void cycleSpeedMode() {
        navSpeedMode = (navSpeedMode + 1) % 2;
    }

    private LunarFlightHud() {
    }

    /** GUI 图层入口（NHClientEvents 注册的 new_horizoncore:lunar_seat_hud）。 */
    public static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null) {
            return;
        }
        FlightSource src = null;
        if (mc.player.getVehicle() instanceof LunarRocketEntity rocket && !rocket.isDebris()) {
            src = new RocketFlightSource(rocket);
        } else if (VoidClient.active() && mc.level != null && VoidDimension.isVoid(mc.level)) {
            src = VoidFlightSource.INSTANCE;
        }
        if (src == null) {
            return;
        }
        int guiW = g.guiWidth();
        int guiH = g.guiHeight();
        float k = Math.min(1.0F, Math.min(guiW / VW, guiH / VH));
        PoseStack pose = g.pose();
        pose.pushPose();
        pose.translate((guiW - VW * k) * 0.5F, guiH - VH * k, 0.0F);
        pose.scale(k, k, 1.0F);
        try {
            drawHud(g, mc, src);
        } finally {
            pose.popPose();
        }
    }

    private static void drawHud(GuiGraphics g, Minecraft mc, FlightSource rocket) {
        Font font = mc.font;
        // 2026-12-25：太空 EVA 只画轻量 EVA 面板（防护状态/操作提示/回舱确认），
        // 火箭 HUD 隐藏、原版 MC HUD 恢复显示（见 LunarSeatClient.onRenderGuiLayer）。
        if (VoidEvaClient.isEva()) {
            drawEvaHud(g, font, mc);
            return;
        }
        boolean ap = rocket.autopilot();
        boolean comp = ComputerClientAPI.installed();
        int mask = rocket.stageMask();
        float alt = (float) rocket.altM();
        float spd = (float) rocket.speedMps();
        float vs = (float) rocket.vspeedMps();
        float apo = (float) rocket.apoM();
        float peri = (float) rocket.periM();
        float toApo = (float) rocket.toApoS();
        float ecc = (float) rocket.ecc();
        float incl = (float) rocket.inclDeg();
        float pitch = rocket.pitchDeg();
        float heading = rocket.headingDeg();
        int throttle = rocket.throttle();
        float twr = rocket.twr();
        float gForce = rocket.accelG();
        float qKpa = rocket.qPa() / 1000.0F;
        float heat = (float) rocket.heatK();
        double missionT = rocket.missionT();
        float phaseNow = rocket.phaseNow();
        float phaseReq = rocket.phaseReq();
        double windowS = rocket.windowS();
        double impactS = rocket.impactS();
        double impactKm = rocket.impactKm();
        boolean launched = rocket.launched();
        int active = rocket.activeStage();

        // ── 左上：电脑图形面板 / 键帽提示 ──
        if (comp) {
            drawComputerPanel(g, font, rocket, missionT);
        } else {
            drawManualKeyHints(g, font);
        }

        // ── 对接口雷达胶囊（质子号 / 已对接时）──
        drawDockPill(g, font, mc, rocket, comp ? 104 : 46);

        // ── 左侧：分级卡片（逆序：最高推进级在上）──
        drawStageStack(g, font, rocket, mask, active);

        // ── 节流阀竖条 + G/TWR/Q 三表盘 ──
        drawThrottle(g, font, throttle, active, mask, rocket);
        drawDial(g, font, 120, 152, 12, Mth.clamp(gForce / 8.0F, 0.0F, 1.0F),
                gForce > 4.0F ? KSP_RED : KSP_GREEN, "G", String.format("%.1f", gForce));
        drawDial(g, font, 120, 188, 12, Mth.clamp(twr / 4.0F, 0.0F, 1.0F),
                twr > 3.5F ? KSP_YELLOW : (twr >= 1.0F || throttle == 0 ? KSP_GREEN : KSP_RED),
                "TWR", String.format("%.1f", twr));
        drawDial(g, font, 120, 224, 12, Mth.clamp(qKpa / 60.0F, 0.0F, 1.0F),
                qKpa > 35.0F ? KSP_RED : KSP_CYAN, "Q", String.format("%.0f", qKpa));

        // ── 导航球 ──
        drawNavball(g, NAV_CX, NAV_CY, NAV_R, pitch, heading);
        double spdShown = speedForMode(rocket, spd);
        String spdTag = navSpeedMode == 0 ? "SURF" : "ORB";
        drawNavMarkers(g, NAV_CX, NAV_CY, NAV_R, rocket, pitch, heading);
        String spdText = String.format("%.0f m/s", spdShown);
        int spdW = font.width(spdText);
        g.drawString(font, spdText, NAV_CX - spdW / 2, NAV_CY - NAV_R - 28, KSP_GREEN, false);
        g.drawString(font, spdTag, NAV_CX - spdW / 2 - 6 - font.width(spdTag), NAV_CY - NAV_R - 28, KSP_CYAN, false);
        g.drawString(font, "N", NAV_CX + spdW / 2 + 6, NAV_CY - NAV_R - 28, FAINT, false);
        String hdgText = String.format("HDG %03.0f°", norm360(heading));
        g.drawString(font, hdgText, NAV_CX - font.width(hdgText) / 2, NAV_CY + NAV_R + 9, KSP_GREEN, false);

        // ── 右侧：全图形仪表面板 ──
        drawRightPanel(g, font, rocket, alt, vs, apo, peri, toApo, ecc, incl,
                missionT, windowS, impactS, impactKm, launched, pitch);

        // ── 顶部警告（图形横幅）──
        drawWarnings(g, font, rocket, comp, kind(rocket), mask, active, dvOf(rocket, active), heat, qKpa);
        // ── 紧急逃逸按钮（仅手操 + 逃逸塔在位）/ 弹射倒计时 / 虚空白色烟雾 ──
        drawEscapeUi(g, font, rocket, mask, comp, ap);

        // ── 离开确认（两/三圆点 + 倒计时环）──
        drawLeaveOverlay(g, font);
        // 2026-12-25：装了电脑面板时也常驻显示离舱提示（虚空=离开火箭进入太空；外星=出舱行走）
        if (comp) {
            Minecraft mcHint = Minecraft.getInstance();
            boolean voidHint = mcHint.level != null && VoidDimension.isVoid(mcHint.level);
            boolean alienHint = mcHint.level != null && !voidHint
                    && !mcHint.level.dimension().equals(net.minecraft.world.level.Level.OVERWORLD);
            String hint = voidHint ? "Shift×2 离开火箭 → 进入太空"
                    : LunarSeatClient.leaveSafeGroundNow() ? "Shift 下船出舱"
                    : (alienHint ? "Shift×2 出舱行走" : null);
            if (hint != null) {
                int hw = font.width(hint) + 14;
                int hx = 232 - hw / 2;
                g.fill(hx, 252, hx + hw, 266, 0xE60C1418);
                outline(g, hx, 252, hw, 14, 0xFF57E0B0);
                g.drawString(font, hint, hx + 7, 255, KSP_GREEN, false);
            }
        }
    }

    private static RocketKind kind(FlightSource rocket) {
        return rocket.kind();
    }

    // ══════════════════════════════════════════════════════════════════════
    // 电脑面板
    // ══════════════════════════════════════════════════════════════════════

    private static void drawComputerPanel(GuiGraphics g, Font font, FlightSource rocket, double missionT) {
        int x = 6, y = 6, w = 356, h = 94;
        panel(g, x, y, w, h, 0xE60C1118, 0xFF42566A);
        g.fill(x + 1, y + 1, x + w - 1, y + 3, PANEL_TOP);

        int code = ComputerClientAPI.statusCode();
        int mode = ComputerClientAPI.mode();
        boolean armed = ComputerClientAPI.armed();
        int col = code == 2 ? KSP_GREEN : (code >= 3 && code <= 6) ? KSP_RED
                : code == 1 ? KSP_CYAN : KSP_AMBER;
        String state = code == 2 ? "完成" : code == 5 ? "容量不足" : code == 3 ? "无法执行" : code == 4 ? "执行失败"
                : code == 6 ? "燃料中断" : code == 1 ? "自动飞行中" : "待机";

        chipIcon(g, x + 8, y + 6, code == 1 ? KSP_CYAN : DIM);
        g.drawString(font, "火箭电脑", x + 23, y + 7, TEXT, false);
        int bw = font.width(state) + 16;
        g.fill(x + w - bw - 6, y + 5, x + w - 6, y + 18, 0x55222222 | (col & 0x00FFFFFF));
        outline(g, x + w - bw - 6, y + 5, bw, 13, col);
        fillCircle(g, x + w - bw, y + 12, 2, col);
        g.drawString(font, state, x + w - bw + 4, y + 8, col, false);

        // 5 个任务瓦片：1 入轨 2 坐标 3 星球 4 对接 5 返航
        String[] tileNames = {"入轨", "坐标", "星球", "对接", "返航"};
        for (int i = 0; i < 5; i++) {
            int m = i + 1;
            int tx = x + 7 + i * 39;
            int ty = y + 20;
            boolean on = mode == m;
            g.fill(tx, ty, tx + 36, ty + 28, on ? 0xFF12303A : 0xFF18212B);
            outline(g, tx, ty, 36, 28, on ? KSP_CYAN : 0xFF33414F);
            int ic = on ? KSP_CYAN : 0xFF6D7F91;
            int cx = tx + 18, cy = ty + 10;
            switch (m) {
                case 1 -> orbitIcon(g, cx - 6, cy - 6, ic);
                case 2 -> targetIcon(g, cx - 6, cy - 6, ic);
                case 3 -> planetIcon(g, cx - 6, cy - 6, ic);
                case 4 -> dockIcon(g, cx - 6, cy - 6, ic);
                default -> returnIcon(g, cx - 6, cy - 6, ic);
            }
            g.drawString(font, tileNames[i], cx - font.width(tileNames[i]) / 2, ty + 17, on ? TEXT : 0xFF7D8C9C, false);
        }

        // 6 步节点时间线
        String raw = ComputerClientAPI.statusMsg();
        int segs = 6;
        int lit = progressSegments(mode, armed, code, raw);
        int tlX = x + 214, tlY = y + 33, step = 24;
        g.fill(tlX, tlY, tlX + step * (segs - 1), tlY + 1, 0xFF243240);
        for (int i = 0; i < segs; i++) {
            int nx = tlX + i * step;
            boolean done = i < lit;
            boolean cur = i == lit - 1 && armed && code == 1;
            int nc = done ? (cur ? KSP_AMBER : KSP_GREEN_DIM) : 0xFF2B3845;
            if (i < segs - 1 && i < lit - 1) {
                g.fill(nx, tlY, nx + step, tlY + 1, KSP_GREEN_DIM);
            }
            fillCircle(g, nx, tlY, 6, done ? (cur ? 0x66F0B040 : 0x443FA82A) : 0xFF18222C);
            circleOutline(g, nx, tlY, 6, nc);
            if (done) fillCircle(g, nx, tlY, 2, cur ? KSP_AMBER : KSP_GREEN);
            else fillCircle(g, nx, tlY, 1, 0xFF3B4A59);
        }
        String stepName = stepLabel(mode, lit);
        int sw = font.width(stepName);
        g.drawString(font, stepName, x + 214 + (step * 5 + 12) / 2 - sw / 2, y + 42, lit > 0 ? KSP_CYAN : FAINT, false);

        // 通俗一句话
        String headline = friendlyHeadline(mode, armed, code, raw);
        g.drawString(font, fit(font, headline, w - 14), x + 7, y + 52, col, false);

        // 电池 + 太阳能图形
        int pct = rocket.charge();
        int fine = rocket.chargeFine();
        int pcol = pct < 0 ? FAINT : (pct <= 15 ? KSP_RED : (pct <= 50 ? KSP_AMBER : KSP_GREEN));
        batteryIcon(g, x + 9, y + 64, 22, 10, pct, pcol);
        if (pct >= 0) {
            // 显示一位小数（例如 99.7%）：程序运行耗电逐步变化肉眼可见
            String pctTxt = String.format(java.util.Locale.ROOT, "%.1f%%", Math.max(0, fine) / 10.0);
            g.drawString(font, pctTxt, x + 36, y + 65, pcol, false);
        } else {
            g.drawString(font, "—", x + 36, y + 65, FAINT, false);
        }
        // 只有质子号（火星/金星载荷）有太阳能板；登月火箭不显示太阳能图标/文字
        if (rocket.kind() == RocketKind.PROTON) {
            boolean solar = rocket.solarOpen();
            sunIcon(g, x + 66, y + 69, solar ? (blink() ? KSP_YELLOW : KSP_AMBER) : 0xFF4C5B6A);
            solarPanelIcon(g, x + 76, y + 63, solar ? KSP_YELLOW : 0xFF3D4C5B);
            String sTxt = solar ? "太阳能展开·充电中" : (pct >= 100 ? "已充满·太阳能收起" : "太阳能待命");
            g.drawString(font, sTxt, x + 93, y + 65, solar ? KSP_YELLOW : DIM, false);
        } else {
            g.drawString(font, "电脑运行耗电中（逐步下降）", x + 66, y + 65, DIM, false);
        }

        // 数字键帽行
        int cx = x + 7, cy = y + 79;
        String[] keys = {"1", "2", "3", "4", "5", "6", "7"};
        String[] labels = {"入轨", "坐标", "星球", "对接", "星图", armed ? "停止" : "执行", "返航"};
        for (int i = 0; i < keys.length; i++) {
            int kc = i == 5 ? (armed ? KSP_RED : KSP_GREEN) : (mode == i + 1 ? KSP_CYAN : 0xFFA7B4C2);
            cx = keycap(g, font, cx, cy, keys[i], labels[i],
                    (i == 5 ? (armed ? 0xFF3A1616 : 0xFF17331A) : 0xFF1B2530), kc);
        }
    }

    private static String stepLabel(int mode, int lit) {
        if (mode == 5) {
            return switch (lit) {
                case 1 -> "① 准备起飞";
                case 2 -> "② 上升入轨";
                case 3 -> "③ 等待窗口";
                case 4 -> "④ 返回注入滑行";
                case 5 -> "⑤ 返回轨道修正";
                case 6 -> "⑥ 再入开伞";
                default -> "○ 未启动";
            };
        }
        return switch (lit) {
            case 1 -> "① 准备起飞";
            case 2 -> "② 上升入轨";
            case 3 -> "③ 等待窗口";
            case 4 -> "④ 转移段";
            case 5 -> "⑤ 捕获/择机";
            case 6 -> "⑥ 着陆/再入";
            default -> "○ 未启动";
        };
    }

    private static void drawManualKeyHints(GuiGraphics g, Font font) {
        int x = 6, y = 6;
        g.fill(x, y, x + 398, y + 36, 0x990C1118);
        outline(g, x, y, 398, 36, 0xFF2F3D4B);
        int cx = x + 6, cy = y + 4;
        cx = keycap(g, font, cx, cy, "W/S", "俯仰", 0xFF1B2530, DIM);
        cx = keycap(g, font, cx, cy, "A/D", "偏航", 0xFF1B2530, DIM);
        cx = keycap(g, font, cx, cy, "Z/X", "油门", 0xFF1B2530, DIM);
        cx = keycap(g, font, cx, cy, "P", "开伞", 0xFF1B2530, DIM);
        keycap(g, font, cx, cy, "L", "着陆腿", 0xFF1B2530, DIM);
        cx = x + 6;
        cy = y + 19;
        cx = keycap(g, font, cx, cy, "空格", "分级", 0xFF1B2530, DIM);
        cx = keycap(g, font, cx, cy, "C", "自动驾驶", 0xFF1B2530, DIM);
        cx = keycap(g, font, cx, cy, "M", "星图", 0xFF1B2530, DIM);
        cx = keycap(g, font, cx, cy, "F5", "视角", 0xFF1B2530, DIM);
        Minecraft mcNow = Minecraft.getInstance();
        boolean voidNow = mcNow.level != null && VoidDimension.isVoid(mcNow.level);
        boolean alienNow = mcNow.level != null && !voidNow
                && !mcNow.level.dimension().equals(net.minecraft.world.level.Level.OVERWORLD);
        if (voidNow) {
            keycap(g, font, cx, cy, "Shift×2", "太空行走", 0xFF1B2530, DIM);
        } else if (LunarSeatClient.leaveSafeGroundNow()) {
            keycap(g, font, cx, cy, "Shift", "下船", 0xFF1B2530, DIM);
        } else if (alienNow) {
            keycap(g, font, cx, cy, "Shift×2", "出舱行走", 0xFF1B2530, DIM);
        } else {
            keycap(g, font, cx, cy, "Shift×3", "离开", 0xFF1B2530, DIM);
        }
    }

    private static void drawDockPill(GuiGraphics g, Font font, Minecraft mc, FlightSource rocket, int y) {
        String dockText = dockStatusText(mc, rocket);
        if (dockText == null || dockText.isEmpty()) {
            return;
        }
        boolean docked = rocket.dockRole() != 0;
        boolean ok = docked || dockText.contains("可平稳对接");
        int col = docked || ok ? KSP_GREEN : (dockText.contains("附近暂无") ? FAINT : KSP_AMBER);
        int tx = 25;
        int maxW = 300;
        String txt = fit(font, dockText, maxW);
        int w = tx - 6 + font.width(txt) + 9;
        g.fill(6, y, 6 + w, y + 16, 0xCC0C1418);
        outline(g, 6, y, w, 16, col);
        linkIcon(g, 9, y + 2, col);
        g.drawString(font, txt, 6 + tx, y + 4, col, false);
    }

    // ══════════════════════════════════════════════════════════════════════
    // 分级卡片 / 节流阀
    // ══════════════════════════════════════════════════════════════════════

    private static void drawStageStack(GuiGraphics g, Font font, FlightSource rocket, int mask, int active) {
        RocketKind kind = rocket.kind();
        int sx = 6, sy = 148, sw = 64, rowH = 22;
        RocketKind.StageDef[] all = kind.stages();
        int propCount = 0;
        for (RocketKind.StageDef s : all) {
            if (s.engineIndex() >= 0) propCount++;
        }
        float maxDv = 1.0F;
        for (int e = 0; e < propCount; e++) {
            maxDv = Math.max(maxDv, Math.max(1.0F, dvOf(rocket, e)));
        }
        for (int i = 0; i < propCount; i++) {
            int engineIndex = propCount - 1 - i;
            RocketKind.StageDef spec = null;
            for (RocketKind.StageDef s : all) {
                if (s.engineIndex() == engineIndex) {
                    spec = s;
                    break;
                }
            }
            if (spec == null) {
                continue;
            }
            boolean present = (mask & spec.bit()) != 0;
            boolean isActive = present && active == engineIndex;
            int by = sy + i * (rowH + 3);
            int bg = isActive ? 0xFF233A20 : (present ? 0xFF18212B : 0x88101418);
            int edge = isActive ? KSP_GREEN : (present ? 0xFF3C4A58 : 0x55303A44);
            g.fill(sx, by, sx + sw, by + rowH, bg);
            outline(g, sx, by, sw, rowH, edge);
            float dv = dvOf(rocket, engineIndex);
            String name = stageName(spec);
            int nameCol = isActive ? KSP_GREEN : (present ? TEXT : FAINT);
            if (isActive) {
                flameIcon(g, sx + 5, by + 6, blink() ? KSP_AMBER : KSP_YELLOW);
            }
            g.drawString(font, name, sx + (isActive ? 11 : 4), by + 2, nameCol, false);
            // Δv 条 + 数字
            int bx = sx + 4, byy = by + 14, bw = 26, bh = 4;
            g.fill(bx, byy, bx + bw, byy + bh, 0xFF0B1319);
            // 2026-12-24：油量条改为「该级剩余推进剂比例」而不是「该级 Δv / 全场最大 Δv」——
            // 之前质子号三级 Δv 22564 比二级 11288 大，二级满油时条也只有一半（被误认为只剩半箱油）。
            float fracFuel = rocket.stageFuelFrac(engineIndex);
            float fr = fracFuel >= 0.0F ? Mth.clamp(fracFuel, 0.0F, 1.0F)
                    : Mth.clamp(dv / maxDv, 0.0F, 1.0F);
            int barCol = !present ? 0xFF33414F : (isActive ? KSP_GREEN : KSP_GREEN_DIM);
            if (present && fr > 0.0F) {
                g.fill(bx + 1, byy + 1, bx + 1 + Math.round((bw - 2) * fr), byy + bh - 1, barCol);
            }
            String dvTxt = present ? String.format("%.0f", dv) : "—";
            g.drawString(font, dvTxt, sx + sw - 4 - font.width(dvTxt), by + 11, nameCol, false);
        }
        // 非推进段（逃逸塔 / 整流罩）：在位时按从下到上堆叠
        int extra = 0;
        for (RocketKind.StageDef s : all) {
            if (s.engineIndex() >= 0 || (mask & s.bit()) == 0) {
                continue;
            }
            int by = sy - (extra + 1) * (rowH + 3);
            g.fill(sx, by, sx + sw, by + rowH, 0xFF18212B);
            outline(g, sx, by, sw, rowH, 0xFF3C4A58);
            g.drawString(font, stageName(s), sx + 4, by + 2, TEXT, false);
            g.drawString(font, "可抛离", sx + 4, by + 11, DIM, false);
            extra++;
        }
    }

    private static void drawThrottle(GuiGraphics g, Font font, int throttle, int active, int mask, FlightSource rocket) {
        int gx = 82, gy = 140, gw = 16, gh = 96;
        String pct = throttle + "%";
        g.drawString(font, pct, gx + gw / 2 - font.width(pct) / 2, gy - 12, KSP_GREEN, false);
        g.fill(gx, gy, gx + gw, gy + gh, TROUGH_OUTLINE);
        g.fill(gx + 1, gy + 1, gx + gw - 1, gy + gh - 1, TROUGH_FILL);
        int innerH = gh - 2;
        int fillH = Math.round(innerH * (throttle / 100.0F));
        if (fillH > 0) {
            int top = gy + 1 + (innerH - fillH);
            g.fill(gx + 2, top, gx + gw - 2, gy + gh - 1, KSP_GREEN_DIM);
            g.fill(gx + 2, top, gx + gw - 2, top + Math.max(2, fillH / 7), KSP_GREEN);
            for (int yy = top + 4; yy < gy + gh - 1; yy += 6) {
                g.fill(gx + 2, yy, gx + gw - 2, yy + 1, 0x55000000);
            }
        }
        for (int i = 0; i <= 10; i++) {
            int ty = gy + gh - 1 - Math.round(innerH * (i / 10.0F));
            int tw = (i % 5 == 0) ? 5 : 3;
            g.fill(gx + gw + 1, ty, gx + gw + 1 + tw, ty + 1, DIM);
        }
        int handleY = gy + 1 + (innerH - Math.round(innerH * (throttle / 100.0F)));
        g.fill(gx - 2, handleY - 2, gx + gw + 2, handleY + 2, TEXT);
        outline(g, gx - 2, handleY - 2, gw + 4, 4, 0xFF000000);
        String lbl = "节流";
        g.drawString(font, lbl, gx + gw / 2 - font.width(lbl) / 2, gy + gh + 3, DIM, false);
        // 键帽提示
        keycap(g, font, 76, 248, "Z", "", 0xFF1B2530, DIM);
        keycap(g, font, 91, 248, "X", "", 0xFF1B2530, DIM);
        g.drawString(font, "油门", 104, 249, DIM, false);
    }

    /** 半圆小表盘：240° 弧 + 指针 + 名称/数值行。 */
    private static void drawDial(GuiGraphics g, Font font, int cx, int cy, int r, float frac, int col,
                                 String name, String value) {
        fillCircle(g, cx, cy, r + 1, 0xFF060A0E);
        arc(g, cx, cy, r - 2.5, r, -120.0, 120.0, 0xFF263340, 2.0);
        float f = Mth.clamp(frac, 0.0F, 1.0F);
        if (f > 0.005F) {
            arc(g, cx, cy, r - 2.5, r, -120.0, -120.0 + 240.0 * f, col, 2.6);
        }
        double ang = Math.toRadians(-120.0 + 240.0 * f);
        for (double rr = 0; rr <= r - 3; rr += 0.5) {
            int px = (int) Math.round(cx + Math.sin(ang) * rr);
            int py = (int) Math.round(cy - Math.cos(ang) * rr);
            g.fill(px, py, px + 1, py + 1, 0xFFF2F5F8);
        }
        fillCircle(g, cx, cy, 2, 0xFF9FB2C4);
        String lbl = name + " " + value;
        g.drawString(font, lbl, cx - font.width(lbl) / 2, cy - r - 10,
                col == KSP_RED ? KSP_RED : 0xFFB9C6D4, false);
    }

    // ══════════════════════════════════════════════════════════════════════
    // 右侧图形仪表面板
    // ══════════════════════════════════════════════════════════════════════

    private static void drawRightPanel(GuiGraphics g, Font font, FlightSource rocket,
                                       float alt, float vs, float apo, float peri, float toApo, float ecc, float incl,
                                       double missionT, double windowS, double impactS, double impactKm,
                                       boolean launched, float pitch) {
        int ix = 302, iy = 122, iw = 172, ih = 142;
        panel(g, ix, iy, iw, ih, PANEL_BG, PANEL_EDGE);
        g.fill(ix + 1, iy + 1, ix + iw - 1, iy + 3, PANEL_TOP);

        // 标题行：任务钟 + 总 Δv
        clockIcon(g, ix + 12, iy + 11, 4.5F, KSP_CYAN, missionT);
        g.drawString(font, "T+ " + fmtTime(missionT), ix + 21, iy + 7, TEXT, false);
        String dv = "Δv " + String.format("%.0f", rocket.dvTotal());
        g.drawString(font, dv, ix + iw - 5 - font.width(dv), iy + 7, KSP_CYAN, false);
        g.fill(ix + 4, iy + 16, ix + iw - 4, iy + 17, 0xFF33414F);

        // 1) 高度带（42 × 74）
        int tx = ix + 4, ty = iy + 19, tw = 42, th = 74;
        g.fill(tx, ty, tx + tw, ty + th, SUB_BG);
        outline(g, tx, ty, tw, th, 0xFF2E3D4C);
        int bx0 = tx + 3, bx1 = tx + 29, by0 = ty + 4, by1 = ty + th - 14;
        double top = tapeTop(Math.max(alt * 1.35, 50.0));
        for (int i = 0; i < 5; i++) {
            int yy = tapeY(by0, by1, (float) (top * i / 4.0 / top));
            g.fill(bx0, yy, bx0 + 7, yy + 1, DIM);
            for (int j = 1; j < 4; j++) {
                int my = tapeY(by0, by1, (float) ((i + j / 4.0) / 4.0));
                g.fill(bx0, my, bx0 + 3, my + 1, 0xFF364554);
            }
        }
        int py = tapeY(by0, by1, Mth.clamp((float) (alt / top), 0.0F, 1.0F));
        g.fill(bx0, py, bx1, py + 1, KSP_AMBER);
        // 指针三角（指向左）
        int px = tx + tw - 10;
        for (int r = 0; r <= 4; r++) {
            g.fill(px + r, py - 4 + r, px + r + 1, py + 5 - r, KSP_AMBER);
        }
        g.fill(px + 4, py - 1, tx + tw - 2, py + 1, KSP_AMBER);
        // 上滚动箭头
        triUp(g, tx + tw / 2, ty + 1, 0xFF6D7F91);
        String altTxt = shortDist(alt);
        g.drawString(font, altTxt, tx + tw / 2 - font.width(altTxt) / 2, ty + th - 11, TEXT, false);

        // 2) 垂直速度柱（20 × 74）
        int vx = tx + tw + 3, vy = iy + 19, vw = 20, vh = 74;
        g.fill(vx, vy, vx + vw, vy + vh, SUB_BG);
        outline(g, vx, vy, vw, vh, 0xFF2E3D4C);
        triUp(g, vx + 10, vy + 2, vs >= 0 ? KSP_GREEN : 0xFF3B4A59);
        triDown(g, vx + 10, vy + 7, vs < 0 ? KSP_AMBER : 0xFF3B4A59);
        int barTop = vy + 11, barBot = vy + 56, mid = (barTop + barBot) / 2;
        g.fill(vx + 4, barTop, vx + 16, barBot, 0xFF070D12);
        g.fill(vx + 3, mid, vx + 17, mid + 1, 0xFF3C4A58);
        float vf = Mth.clamp((float) (Math.log10(1.0 + Math.abs(vs)) / Math.log10(1.0 + 2000.0)), 0.0F, 1.0F);
        int col = vs >= 0 ? KSP_GREEN : KSP_AMBER;
        if (vf > 0.002F) {
            int hgt = Math.max(1, Math.round((barBot - barTop) / 2.0F * vf));
            if (vs >= 0) {
                g.fill(vx + 5, mid - hgt, vx + 15, mid, col);
            } else {
                g.fill(vx + 5, mid + 1, vx + 15, mid + 1 + hgt, col);
            }
        }
        int pty = vs >= 0 ? mid - Math.round((barBot - barTop) / 2.0F * vf) : mid + Math.round((barBot - barTop) / 2.0F * vf);
        g.fill(vx + 2, pty, vx + 18, pty + 1, TEXT);
        String vsTxt = String.format("%+.0f", vs);
        g.drawString(font, vsTxt, vx + vw / 2 - font.width(vsTxt) / 2, vy + vh - 11, col, false);

        // 3) 轨道椭圆图（62 × 74）
        int ox = vx + vw + 3, oy = iy + 19, ow = 62, oh = 74;
        g.fill(ox, oy, ox + ow, oy + oh, SUB_BG);
        outline(g, ox, oy, ow, oh, 0xFF2E3D4C);
        drawOrbitDiagram(g, font, ox, oy, ow, oh, alt, vs, apo, peri, toApo, ecc);

        // 4) 右列三条图标能量条：伞 / 热盾 / 温度
        int wx = ox + ow + 2, ww = 32; // 439..471
        // 伞
        boolean chuteOn = rocket.chuteDeployed();
        float chuteFill = (float) rocket.chuteFill();
        int chuteCol = !chuteOn ? 0xFF4C5B6A : (chuteFill < 0.02F ? KSP_AMBER : KSP_GREEN);
        chuteIcon(g, wx + ww / 2, oy + 7, chuteCol, chuteFill);
        drawMiniBar(g, wx + 3, oy + 19, ww - 6, 5, chuteOn ? Math.max(chuteFill, 0.05F) : 0.0F, chuteCol);
        // 热盾
        float shield = rocket.shieldDamage();
        float shieldHp = 1.0F - shield;
        int sc = shield >= 0.8F ? KSP_RED : (shield >= 0.5F ? KSP_AMBER : KSP_GREEN_DIM);
        shieldIcon(g, wx + ww / 2, oy + 37, sc, shieldHp);
        drawMiniBar(g, wx + 3, oy + 44, ww - 6, 5, shieldHp, sc);
        // 温度
        int hc = heatOf((float) rocket.heatK()) > 1800.0F ? KSP_RED : (heatOf((float) rocket.heatK()) > 600.0F ? KSP_AMBER : 0xFF4C5B6A);
        thermoIcon(g, wx + ww / 2, oy + 59, hc, Mth.clamp((float) rocket.heatK() / 2200.0F, 0.0F, 1.0F));
        drawMiniBar(g, wx + 3, oy + 67, ww - 6, 5,
                Mth.clamp((float) rocket.heatK() / 2200.0F, 0.0F, 1.0F), hc);

        // 底部行 A
        g.fill(ix + 4, iy + 96, ix + iw - 4, iy + 97, 0xFF33414F);
        int ry = iy + 100;
        boolean comp = ComputerClientAPI.installed();
        boolean ap = rocket.autopilot();
        int mcol = comp ? KSP_CYAN : (ap ? KSP_AMBER : DIM);
        g.fill(ix + 4, ry, ix + 54, ry + 14, 0xFF131C25);
        outline(g, ix + 4, ry, 50, 14, mcol);
        if (comp) chipIcon(g, ix + 8, ry + 1, KSP_CYAN);
        else if (ap) rocketIcon(g, ix + 8, ry + 1, KSP_AMBER);
        else joystickIcon(g, ix + 8, ry + 1, DIM);
        String mtxt = comp ? "电脑" : (ap ? "自动" : "手动");
        g.drawString(font, mtxt, ix + 22, ry + 3, mcol, false);

        // 撞击 / 节点 / 窗口 芯片
        int cx0 = ix + 59;
        boolean nodeOn = rocket.nodeActive();
        String chipTxt;
        int chipCol;
        int chipIconType;
        if (impactS > 0.0) {
            chipTxt = fmtTime(impactS) + " " + String.format("%.0fkm", impactKm);
            chipCol = KSP_RED;
            chipIconType = 2;
        } else if (nodeOn) {
            chipTxt = "T-" + fmtTime(Math.max(0.0, rocket.nodeTime() - missionT))
                    + " " + String.format("%.0f", rocket.nodeRemaining());
            chipCol = KSP_AMBER;
            chipIconType = 1;
        } else {
            chipTxt = windowS >= 0.0 ? fmtTime(windowS) : "无撞击";
            chipCol = DIM;
            chipIconType = 1;
        }
        int cw = ix + 133 - cx0;
        g.fill(cx0, ry, cx0 + cw, ry + 14, 0xFF131C25);
        outline(g, cx0, ry, cw, 14, 0xFF33414F);
        if (chipIconType == 2) targetIcon(g, cx0 + 2, ry + 1, chipCol);
        else clockIcon(g, cx0 + 8, ry + 7, 4.0F, chipCol, missionT);
        String cfit = fit(font, chipTxt, cw - 16);
        g.drawString(font, cfit, cx0 + 14, ry + 3, chipCol, false);

        // 缓冲器齿轮（装有才亮）
        if (rocket.landingGear()) {
            gearIcon(g, cx0 + cw + 7, ry + 7, KSP_GREEN);
            g.drawString(font, "缓冲", cx0 + cw + 15, ry + 3, KSP_GREEN, false);
        }
        // 着陆腿展开指示（登月火箭手动 [L] / 程序自动）
        if (rocket.gearDeployed()) {
            int gx = cx0 + cw + (rocket.landingGear() ? 54 : 7);
            gearIcon(g, gx, ry + 7, KSP_CYAN);
            g.drawString(font, "腿", gx + 8, ry + 3, KSP_CYAN, false);
        }

        // 底部行 B：倾角条 / 偏心率条
        int by = iy + 119;
        drawScalarBar(g, font, ix + 5, by, "i", Mth.clamp(incl / 90.0F, 0.0F, 1.0F),
                String.format("%.0f°", incl), KSP_CYAN, 30);
        drawScalarBar(g, font, ix + 78, by, "e", Mth.clamp(ecc, 0.0F, 1.0F),
                String.format("%.2f", ecc), ecc > 0.9F ? KSP_AMBER : KSP_GREEN, 30);
    }

    /** 轨道椭圆图：焦点处画天体，飞船亮点沿当前真近点角移动；标 Ap/Pe。 */
    private static void drawOrbitDiagram(GuiGraphics g, Font font, int ox, int oy, int ow, int oh,
                                         float alt, float vs, float apo, float peri, float toApo, float ecc) {
        boolean escape = Float.isInfinite(apo) || apo > 1.0E8F;
        boolean impact = peri < 0.0F;
        double cy = oy + 36;
        double cx = ox + ow / 2.0;
        double A = 13.5;
        double e = Mth.clamp(ecc, 0.0F, 0.92F);
        if (escape) e = 0.92;
        int orbitCol = escape || impact ? KSP_AMBER : KSP_GREEN;
        double b = A * Math.sqrt(Math.max(0.0, 1.0 - e * e));
        double fx = cx - e * A;
        if (escape) {
            // 逃逸轨道：只画右侧开口弧
            for (double a = -105.0; a <= 105.0; a += 1.2) {
                double t = Math.toRadians(a);
                int px = (int) Math.round(cx + A * Math.cos(t));
                int py = (int) Math.round(cy + (A * 0.92) * Math.sin(t));
                g.fill(px, py, px + 1, py + 1, orbitCol);
            }
        } else {
            ellipsePts(g, cx, cy, A, b, orbitCol);
            // Ap（左端）与 Pe（右端）标记
            fillCircle(g, (int) Math.round(cx - A), (int) Math.round(cy), 2, KSP_GREEN);
            fillCircle(g, (int) Math.round(cx + A), (int) Math.round(cy), 2, impact ? KSP_AMBER : KSP_GREEN);
        }
        // 中心天体
        fillCircle(g, (int) Math.round(fx), (int) Math.round(cy), 4, 0xFFB9803C);
        arc(g, (int) Math.round(fx), (int) Math.round(cy), 2.5, 4.0, -70, 70, 0x66301C08, 1.0);

        // 飞船亮点
        double sx;
        double sy;
        if (escape) {
            double f = Mth.clamp((float) (Math.log10(1.0 + Math.max(alt, 0.0)) / 7.0), 0.0F, 1.0F);
            double t = Math.toRadians(-100.0 + 200.0 * f);
            sx = cx + A * Math.cos(t);
            sy = cy + (A * 0.92) * Math.sin(t);
        } else {
            double ra = Math.max(apo, 0.0);
            double rp = Math.max(peri, 0.0);
            if (ra < 1.0 || ra <= rp) {
                ra = rp + 1000.0;
            }
            double aLen = (ra + rp) / 2.0;
            double e2 = Mth.clamp((float) ((ra - rp) / (ra + rp)), 0.0F, 0.92F);
            double rNow = Math.max(alt, 1.0);
            double cosNu;
            if (e2 < 0.015F) {
                cosNu = 1.0;
            } else {
                cosNu = Mth.clamp((float) (((aLen * (1.0 - e2 * e2)) / rNow - 1.0) / e2), -1.0F, 1.0F);
            }
            double nu = Math.acos(cosNu);
            if (vs > 0.0F) nu = -nu;
            double rPx = A * (1.0 - e2 * e2) / Math.max(0.05, 1.0 + e2 * Math.cos(nu));
            sx = fx + rPx * Math.cos(nu);
            sy = cy + rPx * Math.sin(nu);
        }
        // 连线（天体→飞船）
        line(g, (int) Math.round(fx), (int) Math.round(cy), (int) Math.round(sx), (int) Math.round(sy), 0x559FE8FF);
        fillCircle(g, (int) Math.round(sx), (int) Math.round(sy), 2, KSP_CYAN);
        outlineCircle(g, (int) Math.round(sx), (int) Math.round(sy), 3, 0xFF06222E);

        // 顶部 Ap 文字
        String apTxt = "Ap " + (escape ? "∞" : (toApo > 1.0E8F || toApo <= 0.0F ? "—" : fmtTime(toApo)));
        g.drawString(font, fit(font, apTxt, ow - 6), ox + 3, oy + 3, KSP_GREEN, false);
        // 底部 Pe 文字
        String peTxt = "Pe " + shortDist(peri);
        g.drawString(font, fit(font, peTxt, ow - 6), ox + 3, oy + oh - 11, impact ? KSP_AMBER : KSP_GREEN, false);
    }

    private static float heatOf(float heat) {
        return heat;
    }

    private static void drawMiniBar(GuiGraphics g, int x, int y, int w, int h, float frac, int col) {
        g.fill(x, y, x + w, y + h, 0xFF0B1319);
        outline(g, x, y, w, h, 0xFF2E3D4C);
        int fw = Math.round((w - 2) * Mth.clamp(frac, 0.0F, 1.0F));
        if (fw > 0) {
            g.fill(x + 1, y + 1, x + 1 + fw, y + h - 1, col);
        }
    }

    private static void drawScalarBar(GuiGraphics g, Font font, int x, int y, String label, float frac,
                                      String value, int col, int barW) {
        g.drawString(font, label, x, y, DIM, false);
        int bx = x + 8;
        g.fill(bx, y + 3, bx + barW, y + 8, 0xFF0B1319);
        int fw = Math.round(barW * Mth.clamp(frac, 0.0F, 1.0F));
        if (fw > 0) {
            g.fill(bx, y + 3, bx + fw, y + 8, col);
        }
        g.drawString(font, value, bx + barW + 3, y, TEXT, false);
    }

    // ══════════════════════════════════════════════════════════════════════
    // 警告与离开确认
    // ══════════════════════════════════════════════════════════════════════

    private static void drawWarnings(GuiGraphics g, Font font, FlightSource rocket, boolean comp,
                                     RocketKind kind, int mask, int active, float activeDv,
                                     float heat, float qKpa) {
        boolean blink = blink();
        int cx = 180;
        int y = 106;
        if (!comp && active >= 0 && (mask & (1 << active)) != 0 && activeDv <= 1.0F && blink) {
            RocketKind.StageDef st = kind.byEngineIndex(active);
            String nm = st == null ? ("第 " + (active + 1) + " 级") : stageName(st);
            y = warnBanner(g, font, cx, y, nm + " 推进剂耗尽 · 按空格抛离", KSP_RED, 1) + 4;
        }
        if (heat > 1800.0F && blink) {
            y = warnBanner(g, font, cx, y, "过热警告！", KSP_RED, 2) + 4;
        }
        if (rocket.shieldDamage() >= 0.8F && blink) {
            String txt = rocket.dockRole() != 0 ? "热盾损伤过高 · 对接组合体" : "热盾损伤过高";
            y = warnBanner(g, font, cx, y, txt, KSP_RED, 2) + 4;
        }
        if (qKpa > 38.0F && blink) {
            y = warnBanner(g, font, cx, y, "MAX-Q", KSP_AMBER, 0);
        }
    }

    // ── 紧急逃逸按钮（2026-12-25）──────────────────────────────────────────
    /** 逃逸按钮虚拟坐标（480×270 HUD 画布）；LunarSeatClient 鼠标点击命中用同一矩形。 */
    public static final int ESC_BTN_X = 150, ESC_BTN_Y = 222, ESC_BTN_W = 136, ESC_BTN_H = 20;

    /** 鼠标左键是否点在「紧急逃逸」按钮上（把屏幕像素鼠标换算到 HUD 虚拟坐标）。 */
    public static boolean escapeButtonHit(Minecraft mc) {
        if (mc == null || mc.getWindow() == null || mc.mouseHandler == null) {
            return false;
        }
        int guiW = mc.getWindow().getGuiScaledWidth();
        int guiH = mc.getWindow().getGuiScaledHeight();
        double sw = Math.max(1, mc.getWindow().getScreenWidth());
        double sh = Math.max(1, mc.getWindow().getScreenHeight());
        double mx = mc.mouseHandler.xpos() * guiW / sw;
        double my = mc.mouseHandler.ypos() * guiH / sh;
        float k = Math.min(1.0F, Math.min(guiW / VW, guiH / VH));
        double ox = (guiW - VW * k) * 0.5;
        double oy = guiH - VH * k;
        double vx = (mx - ox) / k;
        double vy = (my - oy) / k;
        return vx >= ESC_BTN_X && vx < ESC_BTN_X + ESC_BTN_W && vy >= ESC_BTN_Y && vy < ESC_BTN_Y + ESC_BTN_H;
    }

    private static void drawEscapeUi(GuiGraphics g, Font font, FlightSource rocket, int mask, boolean comp, boolean ap) {
        int es = rocket.escapeState();
        boolean compArmed = comp && ComputerClientAPI.armed();
        boolean manual = !ap && !compArmed;
        if (LunarSeatClient.piloting() && manual && (mask & 8) != 0 && es == 0) {
            boolean hov = escapeButtonHit(Minecraft.getInstance());
            g.fill(ESC_BTN_X, ESC_BTN_Y, ESC_BTN_X + ESC_BTN_W, ESC_BTN_Y + ESC_BTN_H,
                    hov ? 0xF25A1B18 : 0xE62A1212);
            outline(g, ESC_BTN_X, ESC_BTN_Y, ESC_BTN_W, ESC_BTN_H,
                    blink() ? KSP_RED : 0xFFC24A3A);
            fillCircle(g, ESC_BTN_X + 10, ESC_BTN_Y + 10, 6, 0xFFC24A3A);
            g.drawString(font, "!", ESC_BTN_X + 8, ESC_BTN_Y + 6, 0xFFFFF2EE, false);
            g.drawString(font, "紧急逃逸", ESC_BTN_X + 21, ESC_BTN_Y + 6, 0xFFFFE9E4, false);
            // 键帽 H
            int kx = ESC_BTN_X + ESC_BTN_W - 36;
            g.fill(kx, ESC_BTN_Y + 3, kx + 14, ESC_BTN_Y + 17, 0xFF1B2530);
            outline(g, kx, ESC_BTN_Y + 3, 14, 14, 0xFFB05A4A);
            g.drawString(font, "H", kx + 4, ESC_BTN_Y + 6, 0xFFFFE9E4, false);
            g.drawString(font, "保命", kx + 17, ESC_BTN_Y + 6, 0xFFFF9C8C, false);
        }
        if (es == 1) {
            int left = Math.max(0, rocket.escapeTicks());
            float sec = left / 20.0F;
            String txt = String.format(java.util.Locale.ROOT, "逃逸弹射中  %.1f s", sec);
            int w = font.width(txt) + 18;
            int bx = 150, by = 198;
            g.fill(bx, by, bx + w, by + 18, 0xE61A0F0E);
            outline(g, bx, by, w, 18, KSP_RED);
            g.drawString(font, txt, bx + 9, by + 5, 0xFFFFE9E4, false);
            int bw = 130;
            int bx2 = bx + w + 4;
            g.fill(bx2, by + 6, bx2 + bw, by + 12, 0xFF2A1715);
            g.fill(bx2, by + 6, bx2 + Math.round(bw * Mth.clamp(left / 100.0F, 0.0F, 1.0F)), by + 12, KSP_AMBER);
            // 虚空维度：塔顶白色烟雾（2D 烟团，随弹射倒计时持续上飘）
            Minecraft mc = Minecraft.getInstance();
            boolean inVoid = mc.level != null && VoidDimension.isVoid(mc.level);
            if (inVoid) {
                long now = System.currentTimeMillis();
                for (int i = 0; i < 10; i++) {
                    double ph = ((now * 0.00055) + i * 0.11) % 1.0;
                    int sx = 240 + (int) (Math.sin(i * 1.7 + now * 0.002) * (6 + ph * 10));
                    int sy = (int) (104 - ph * 72);
                    int rr = (int) (4 + ph * 10);
                    int a = (int) ((1.0 - ph) * 150);
                    if (a > 6) {
                        fillCircle(g, sx, sy, rr, (a << 24) | 0x00F4F6F8);
                    }
                }
            }
        }
    }

    /** 太空 EVA 轻量面板：操作提示 + 氧气/寒冷/辐射三项防护判定 + 回舱确认。 */
    private static void drawEvaHud(GuiGraphics g, Font font, Minecraft mc) {
        if (mc.player == null) {
            return;
        }
        boolean worn = me.moltea.unbound.api.life.Spacesuit.worn(mc.player);
        boolean o2 = worn && me.moltea.unbound.api.life.Spacesuit.oxygen(mc.player) > 0;
        boolean cold = worn && (me.moltea.unbound.api.life.Spacesuit.hasModule(mc.player, "heater")
                || me.moltea.unbound.api.life.Spacesuit.hasModule(mc.player, "thermal"));
        boolean rad = worn && (me.moltea.unbound.api.life.Spacesuit.hasModule(mc.player, "thermal")
                || me.moltea.unbound.api.life.Spacesuit.hasModule(mc.player, "screen"));
        int x = 6, y = 6, w = 300;
        g.fill(x, y, x + w, y + 66, 0xE60C1418);
        outline(g, x, y, w, 66, 0xFF57E0B0);
        g.drawString(font, "太空 EVA：WASD 移动 · 空格 升 · Shift 降 · 鼠标 转向", x + 6, y + 5, KSP_GREEN, false);
        g.drawString(font, "靠近火箭按 右键 锁定 → 按 空格 确认返回驾驶舱", x + 6, y + 17, DIM, false);
        int cx = x + 6;
        cx = evaChip(g, font, cx, y + 30, "氧气", o2, "缺氧");
        cx = evaChip(g, font, cx, y + 30, "寒冷", cold, "失温");
        evaChip(g, font, cx, y + 30, "辐射", rad, "超标");
        if (LunarSeatClient.evaReturnConfirmActive()) {
            int sec = Math.max(1, (LunarSeatClient.evaReturnTicksLeft() + 19) / 20);
            String line = "已锁定火箭：按 空格 确认返回驾驶舱（" + sec + "s）";
            g.drawString(font, line, x + 6, y + 49, blink() ? KSP_AMBER : KSP_YELLOW, false);
        } else {
            g.drawString(font, "胸甲模块：加热模块防寒 / 温控模块防辐射", x + 6, y + 49, FAINT, false);
        }
    }

    private static int evaChip(GuiGraphics g, Font font, int x, int y, String name, boolean ok, String bad) {
        String st = ok ? name + " 正常" : name + " " + bad;
        int col = ok ? KSP_GREEN : KSP_RED;
        int w = font.width(st) + 10;
        g.fill(x, y, x + w, y + 14, 0xFF102018);
        outline(g, x, y, w, 14, col);
        g.drawString(font, st, x + 5, y + 3, col, false);
        return x + w + 4;
    }

    private static int warnBanner(GuiGraphics g, Font font, int cx, int y, String text, int color, int iconType) {        int w = Math.min(300, font.width(text) + 34);
        int x = cx - w / 2;
        g.fill(x, y, x + w, y + 18, 0xE61C0C0C);
        outline(g, x, y, w, 18, color);
        if (iconType == 2) {
            thermoIcon(g, x + 11, y + 5, color, 0.8F);
        } else if (iconType == 1) {
            rocketIcon(g, x + 5, y + 3, color);
        } else {
            warnTriangle(g, x + 5, y + 3, color);
        }
        g.drawString(font, fit(font, text, w - 30), x + 24, y + 5, color, false);
        return y + 18;
    }

    private static void drawLeaveOverlay(GuiGraphics g, Font font) {
        if (!LunarSeatClient.leaveConfirmActive()) {
            return;
        }
        int cnt = LunarSeatClient.leaveConfirmCount();
        int bx = 120, by = 104, bw = 240, bh = 56;
        g.fill(bx, by, bx + bw, by + bh, 0xF00C1418);
        outline(g, bx, by, bw, bh, KSP_AMBER);
        Minecraft mcNow = Minecraft.getInstance();
        boolean voidNow = mcNow.level != null && VoidDimension.isVoid(mcNow.level);
        boolean alienNow = mcNow.level != null && !voidNow
                && !mcNow.level.dimension().equals(net.minecraft.world.level.Level.OVERWORLD);
        int n = LunarSeatClient.leaveRequiredPressesNow();
        int cxs = bx + bw / 2 - (n - 1) * 16;
        int cy = by + 17;
        g.fill(cxs, cy, cxs + (n - 1) * 32, cy + 1, 0xFF33414F);
        float ringFrac = Mth.clamp(LunarSeatClient.leaveConfirmTicksLeft() / 80.0F, 0.0F, 1.0F);
        for (int i = 0; i < n; i++) {
            int x = cxs + i * 32;
            boolean done = i < cnt;
            boolean cur = i == cnt;
            fillCircle(g, x, cy, 8, done ? 0x5533AA33 : 0xFF18222C);
            circleOutline(g, x, cy, 8, done ? KSP_GREEN : (cur ? KSP_AMBER : 0xFF3B4A59));
            if (done) {
                // 对勾
                line(g, x - 4, cy, x - 1, cy + 3, KSP_GREEN);
                line(g, x - 1, cy + 3, x + 4, cy - 3, KSP_GREEN);
            } else if (cur) {
                arcPx(g, x, cy, 8.0, 10.0, -90.0, -90.0 + 360.0 * ringFrac, KSP_AMBER);
                fillCircle(g, x, cy, 2, KSP_AMBER);
            }
        }
        String t1, t2;
        boolean safeGroundNow = LunarSeatClient.leaveSafeGroundNow();
        if (voidNow) {
            t1 = "离开火箭，进入太空";
            t2 = (n - cnt) <= 1 ? "再按 1 次 Shift 确认离舱（太空行走）" : "再按 " + (n - cnt) + " 次 Shift 继续";
            if (cnt >= n) { t2 = "确认离舱"; }
        } else if (safeGroundNow) {
            t1 = "已安全落地";
            t2 = (n - cnt) <= 1 ? "再按 1 次 Shift 下船出舱" : "再按 " + (n - cnt) + " 次 Shift 继续";
            if (cnt >= n) { t2 = "确认下船"; }
        } else if (alienNow) {
            t1 = "出舱行走";
            t2 = (n - cnt) <= 1 ? "再按 1 次 Shift 确认出舱行走" : "再按 " + (n - cnt) + " 次 Shift 继续";
            if (cnt >= n) { t2 = "确认出舱"; }
        } else {
            t1 = cnt <= 1 ? "离开火箭有坠毁风险" : "即将离开火箭";
            t2 = (n - cnt) <= 1 ? "再按 1 次 Shift 确认离开" : "再按 " + (n - cnt) + " 次 Shift 继续";
        }
        g.drawString(font, t1, bx + bw / 2 - font.width(t1) / 2, by + 30, KSP_AMBER, false);
        g.drawString(font, t2, bx + bw / 2 - font.width(t2) / 2, by + 42, TEXT, false);
    }

    // ══════════════════════════════════════════════════════════════════════
    // 电脑面板逻辑（保留原通俗文案 / 分段判定）
    // ══════════════════════════════════════════════════════════════════════

    private static String friendlyHeadline(int mode, boolean armed, int code, String msg) {
        if (code == 2) return "程序已完成，火箭已安全抵达/着陆。";
        if (code == 3) {
            String why = simplifyStatus(msg == null ? "" : msg).replaceFirst("^拦截：", "").replaceFirst("^无法抵达：", "");
            return why.isEmpty() ? "这枚火箭当前飞不到这个目标，请换目的地或升级燃料/电脑。" : "无法执行：" + why;
        }
        if (code == 5) return "当前电脑容量不够计算这么远的目标，请装 HV 级电脑。";
        if (code == 4) return "程序执行失败，已退回手动操作：" + simplifyStatus(msg);
        if (code == 6) return "燃料不足，程序已中断，火箭交回你手动操作。";
        if (!armed && (code == 0 || code == 1)) return "待机中：选好任务后按 [6] 开始，也可以直接手动驾驶。";
        if (!armed) return simplifyStatus(msg);
        String m = msg == null ? "" : msg;
        if (m.contains("燃料不足") || m.contains("电量不足")) return m;
        return switch (mode) {
            case 1 -> m.contains("圆化") || m.contains("入轨完成") ? "正在圆化轨道，马上进入 200 km 停泊轨道。" : "火箭正在自动上升，目标 200 km 圆轨道。";
            case 2 -> m.contains("动力着陆") ? "正在目标坐标上方自动降落。" : m.contains("滑行") ? "正在滑向目标坐标上空。" : "正在按你选的坐标自动飞行。";
            case 3 -> {
                if (m.contains("上升") || m.contains("起飞")) yield "火箭正在起飞、自动转弯并进入轨道。";
                if (m.contains("等待")) yield "已进入轨道，正在等合适的出发窗口（时间加速中）。";
                if (m.contains("注入点火") || m.contains("注入中") || m.contains("补燃")) yield "正在点火加速，飞向目的地。";
                if (m.contains("转移滑行") || m.contains("滑行")) yield "正在飞往目标星球（途中可时间加速）。";
                if (m.contains("捕获制动") || m.contains("捕获")) yield "已到目标附近，正在点火减速被抓捕。";
                if (m.contains("圆化")) yield "正在调整成环绕目标的稳定轨道。";
                if (m.contains("择机") || m.contains("离轨")) yield "在轨道上等待合适位置，准备下降。";
                if (m.contains("动力下降") || m.contains("着陆")) yield "正在点火减速，准备软着陆。";
                yield "程序正在自动把火箭送往目标星球。";
            }
            case 4 -> m.contains("对接完成") ? "对接完成！" : "正在缓慢靠近另一艘飞船并自动对接。";
            case 5 -> {
                // 只有真正进入地球大气层（≤100 km、RCS/开伞/再入）才说“已抵达地球”；
                // 之前用 m.contains("地球") 会把「返回地球滑行 / 返回轨道修正」全误报成已到地球。
                if (m.contains("地球再入") || m.contains("程序 RCS") || m.contains("已自动开伞") || m.contains("返航完成")) {
                    yield "已抵达地球大气层：电脑正在控制 RCS 姿态并自动开伞着陆。";
                }
                if (m.contains("返回轨道修正")) yield "已进入返回轨道，正在修正再入角度（还在外太空滑行，未到大气层）。";
                if (m.contains("返回轨道已对准")) yield "返回轨道已对准，正在滑回地球（可时间加速）。";
                if (m.contains("返回地球滑行") || m.contains("返航滑行") || m.contains("月球返航滑行")) {
                    yield "正在从目标星球飞回地球，距离还很远（可时间加速）。";
                }
                if (m.contains("准备返回") || m.contains("等待")) yield "在环目标轨道等待返回窗口，随后点火返回地球。";
                if (m.contains("注入完成")) yield "已点火离开目标星球，开始返回地球。";
                if (m.contains("注入点火") || m.contains("注入")) yield "正在点火加速，进入返回地球轨道。";
                if (m.contains("起飞") || m.contains("上升")) yield "正在从目标星球表面起飞并进入轨道。";
                yield "正在自动返航地球。";
            }
            default -> simplifyStatus(msg);
        };
    }

    private static int progressSegments(int mode, boolean armed, int code, String msg) {
        if (code == 2) return 6;
        if (!armed || code != 1) return 0;
        String m = msg == null ? "" : msg;
        if (mode == 3) {
            if (m.contains("着陆")) return 6;
            if (m.contains("动力下降") || m.contains("离轨") || m.contains("择机")) return 5;
            if (m.contains("捕获") || m.contains("圆化")) return 4;
            if (m.contains("转移滑行") || m.contains("滑行")) return 3;
            if (m.contains("注入")) return 2;
            if (m.contains("等待")) return 2;
            return 1;
        }
        if (mode == 5) {
            if (m.contains("地球再入") || m.contains("程序 RCS") || m.contains("已自动开伞") || m.contains("返航完成")
                    || m.contains("已在地球表面")) return 6;
            if (m.contains("返回轨道已对准") || m.contains("返回轨道修正")) return 5;
            if (m.contains("注入完成") || m.contains("滑行")) return 4;
            if (m.contains("注入") || m.contains("等待") || m.contains("准备返回")) return 3;
            return 2;
        }
        if (mode == 4) return m.contains("对接") ? 5 : 3;
        if (mode == 1) return m.contains("圆化") ? 4 : 2;
        if (mode == 2) return m.contains("动力") ? 6 : m.contains("滑行") ? 4 : 2;
        return 1;
    }

    private static String simplifyStatus(String msg) {
        if (msg == null) return "";
        String s = msg;
        s = s.replace("（实测两体/推进/修正全闭环）", "");
        s = s.replace("（N 体）", "");
        if (s.length() > 78) {
            s = s.substring(0, 76) + "…";
        }
        return s;
    }

    private static String fit(Font font, String s, int maxW) {
        if (font.width(s) <= maxW) {
            return s;
        }
        String cut = s;
        while (cut.length() > 1 && font.width(cut + "…") > maxW) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return cut + "…";
    }

    private static float dvOf(FlightSource rocket, int engineIndex) {
        return switch (engineIndex) {
            case 0 -> rocket.dvS1();
            case 1 -> rocket.dvS2();
            case 2 -> rocket.dvS3();
            default -> 0.0F;
        };
    }

    private static String stageName(RocketKind.StageDef spec) {
        return net.minecraft.network.chat.Component.translatable("gui.new_horizoncore.lunar_hud." + spec.langKey()).getString();
    }

    // ══════════════════════════════════════════════════════════════════════
    // 对接状态文本（供胶囊显示）
    // ══════════════════════════════════════════════════════════════════════

    private static String dockStatusText(Minecraft mc, FlightSource rocket) {
        int role = rocket.dockRole();
        if (role != 0) {
            return "已对接：质子号组合体 · [G] 解除 · [T] 交换燃料/电量";
        }
        if (rocket.kind() != RocketKind.PROTON) {
            return "";
        }
        LunarFlight.State own = rocket.flightStateForMap();
        if (own == null) {
            return "";
        }
        if (!rocket.launched()) {
            return "对接：升空后可对接（≤80m · 相对速度≤3m/s · 平行伴飞）";
        }
        boolean ownVoid = mc != null && mc.level != null && VoidDimension.isVoid(mc.level);
        java.util.UUID me = mc != null && mc.player != null ? mc.player.getUUID() : null;
        SharedFlightsPayload.SharedFlight best = null;
        Docking.Check bestCheck = null;
        double bestDist = Double.MAX_VALUE;
        SharedFlightsPayload.SharedFlight fallback = null;
        Docking.Check fallbackCheck = null;
        double fallbackDist = Double.MAX_VALUE;
        for (SharedFlightsPayload.SharedFlight f : ClientFlightShare.others(rocket.entityId(), me)) {
            if (f == null || f.state() == null || f.inVoid() != ownVoid) {
                continue;
            }
            RocketKind otherKind = "proton".equalsIgnoreCase(f.kind()) ? RocketKind.PROTON : RocketKind.LUNAR;
            Docking.Check c = Docking.check(own, rocket.kind(), rocket.stageMask(),
                    f.state(), otherKind, f.stageMask());
            if (otherKind == RocketKind.PROTON) {
                if (c.distanceM() < bestDist) {
                    bestDist = c.distanceM();
                    bestCheck = c;
                    best = f;
                }
            } else if (c.distanceM() < fallbackDist) {
                fallbackDist = c.distanceM();
                fallbackCheck = c;
                fallback = f;
            }
        }
        if (best == null) {
            best = fallback;
            bestCheck = fallbackCheck;
        }
        if (best == null) {
            return "对接雷达：附近暂无其他玩家飞行器";
        }
        if (bestCheck.ok()) {
            return "对接→" + best.pilotName() + "：可平稳对接 · " + bestCheck.reason() + " · [G 对接]";
        }
        return "对接→" + best.pilotName() + "：" + bestCheck.reason();
    }

    // ══════════════════════════════════════════════════════════════════════
    // 导航球（保留逐像素球面）
    // ══════════════════════════════════════════════════════════════════════

    private static double speedForMode(FlightSource rocket, float fallback) {
        LunarFlight.State st = rocket.flightStateForMap();
        if (st == null) {
            return fallback;
        }
        double vx = st.vx(), vy = st.vy(), vz = st.vz();
        boolean earth = LunarFlight.centerFromId(st.centerId()) == CelestialBodies.EARTH;
        if (navSpeedMode == 0 && earth) {
            vx -= LunarFlight.OMEGA_EARTH * st.pz();
            vz += LunarFlight.OMEGA_EARTH * st.px();
        }
        return Math.sqrt(vx * vx + vy * vy + vz * vz);
    }

    private static void drawNavMarkers(GuiGraphics g, int cx, int cy, int r, FlightSource rocket,
                                       float pitchDeg, float headingDeg) {
        LunarFlight.State st = rocket.flightStateForMap();
        if (st == null) {
            return;
        }
        double px = st.px(), py = st.py(), pz = st.pz();
        double rr = Math.sqrt(px * px + py * py + pz * pz);
        if (rr < 1.0) {
            return;
        }
        double upx = px / rr, upy = py / rr, upz = pz / rr;
        double ex = upz, ey = 0.0, ez = -upx;
        double el = Math.sqrt(ex * ex + ez * ez);
        if (el < 1.0E-6) {
            ex = 1.0;
            ez = 0.0;
        } else {
            ex /= el;
            ez /= el;
        }
        double nx = upy * ez - upz * ey;
        double ny = upz * ex - upx * ez;
        double nz = upx * ey - upy * ex;
        double vx = st.vx(), vy = st.vy(), vz = st.vz();
        boolean earth = LunarFlight.centerFromId(st.centerId()) == CelestialBodies.EARTH;
        if (navSpeedMode == 0 && earth) {
            vx -= LunarFlight.OMEGA_EARTH * pz;
            vz += LunarFlight.OMEGA_EARTH * px;
        }
        double vE = vx * ex + vy * ey + vz * ez;
        double vN = vx * nx + vy * ny + vz * nz;
        double vU = vx * upx + vy * upy + vz * upz;
        double vm = Math.sqrt(vE * vE + vN * vN + vU * vU);
        if (vm < 0.5) {
            return;
        }
        double h = Math.toRadians(headingDeg);
        double p = Math.toRadians(Mth.clamp(pitchDeg, -90.0F, 90.0F));
        double cp = Math.cos(p), sp = Math.sin(p);
        double ch = Math.cos(h), sh = Math.sin(h);
        double fx = cp * sh, fy = cp * ch, fz = sp;
        double rx = ch, ry = -sh, rz = 0.0;
        double ux = ry * fz - rz * fy;
        double uy = rz * fx - rx * fz;
        double uz = rx * fy - ry * fx;
        double hx = py * vz - pz * vy, hy = pz * vx - px * vz, hz = px * vy - py * vx;
        double hl = Math.sqrt(hx * hx + hy * hy + hz * hz);
        if (hl < 1.0E-6) {
            hx = 0;
            hy = 0;
            hz = 1;
            hl = 1;
        }
        hx /= hl;
        hy /= hl;
        hz /= hl;
        double nE = hx * ex + hy * ey + hz * ez;
        double nN = hx * nx + hy * ny + hz * nz;
        double nU = hx * upx + hy * upy + hz * upz;
        double mu = 1.0 / vm;
        double[] pro = {vE * mu, vN * mu, vU * mu};
        double radE = upx * ex + upy * ey + upz * ez;
        double radN = upx * nx + upy * ny + upz * nz;
        double radU = upx * upx + upy * upy + upz * upz;
        drawMarker(g, cx, cy, r, pro, -1, fx, fy, fz, rx, ry, rz, ux, uy, uz, 0xFF7CFC4A, 2);
        drawMarker(g, cx, cy, r, pro, +1, fx, fy, fz, rx, ry, rz, ux, uy, uz, 0xFFF0A040, 3);
        drawMarker(g, cx, cy, r, new double[]{nE, nN, nU}, 0, fx, fy, fz, rx, ry, rz, ux, uy, uz, 0xFFC07CFF, 4);
        drawMarker(g, cx, cy, r, new double[]{radE, radN, radU}, 0, fx, fy, fz, rx, ry, rz, ux, uy, uz, 0xFF6EC6FF, 5);
    }

    private static void drawMarker(GuiGraphics g, int cx, int cy, int r, double[] dir, int flip,
                                   double fx, double fy, double fz, double rx, double ry, double rz,
                                   double ux, double uy, double uz, int color, int style) {
        double dx = dir[0] * (flip != 0 ? -flip : 1.0);
        double dy = dir[1] * (flip != 0 ? -flip : 1.0);
        double dz = dir[2] * (flip != 0 ? -flip : 1.0);
        if (flip == 0) {
            dx = dir[0];
            dy = dir[1];
            dz = dir[2];
        }
        double depth = dx * fx + dy * fy + dz * fz;
        double sx = dx * rx + dy * ry + dz * rz;
        double sy = dx * ux + dy * uy + dz * uz;
        double m = Math.sqrt(sx * sx + sy * sy);
        if (m > 0.98) {
            sx = sx / m * 0.98;
            sy = sy / m * 0.98;
        }
        if (depth < -0.25) {
            return;
        }
        int x = cx + (int) Math.round(sx * r);
        int y = cy - (int) Math.round(sy * r);
        if (style == 2 || style == 3) {
            for (int a = 0; a < 12; a++) {
                double ang = a * Math.PI * 2.0 / 12.0;
                int px = x + (int) Math.round(Math.cos(ang) * 3.0);
                int py = y + (int) Math.round(Math.sin(ang) * 3.0);
                g.fill(px, py, px + 1, py + 1, color);
            }
            if (style == 3) {
                g.fill(x - 2, y - 2, x + 2, y + 2, color);
            }
        } else if (style == 4) {
            g.fill(x, y - 3, x + 1, y - 2, color);
            g.fill(x - 1, y - 2, x + 2, y - 1, color);
            g.fill(x - 2, y - 1, x + 3, y, color);
            g.fill(x - 1, y, x + 2, y + 1, color);
            g.fill(x, y + 1, x + 1, y + 2, color);
        } else {
            g.fill(x - 2, y - 2, x + 2, y - 1, color);
            g.fill(x - 1, y - 1, x + 1, y, color);
            g.fill(x - 2, y, x + 2, y + 1, color);
        }
    }

    private static void drawNavball(GuiGraphics g, int cx, int cy, int r, float pitchDeg, float headingDeg) {
        double h = Math.toRadians(headingDeg);
        double p = Math.toRadians(Mth.clamp(pitchDeg, 0.0F, 90.0F));
        double cp = Math.cos(p), sp = Math.sin(p);
        double ch = Math.cos(h), sh = Math.sin(h);
        double fx = cp * sh, fy = cp * ch, fz = sp;
        double rx = ch, ry = -sh, rz = 0.0;
        double ux = ry * fz - rz * fy;
        double uy = rz * fx - rx * fz;
        double uz = rx * fy - ry * fx;

        int rOut = r + 3;
        for (int by = -rOut; by < rOut; by += 1) {
            int runStart = 0;
            int runColor = 0;
            boolean hasRun = false;
            for (int bx = -rOut; bx < rOut; bx += 1) {
                double ccx = bx + 0.5;
                double ccy = by + 0.5;
                double dist = Math.sqrt(ccx * ccx + ccy * ccy);
                int color = 0;
                if (dist <= r + 2.0) {
                    if (dist > r) {
                        color = 0xFF1A222C;
                    } else {
                        double sx = ccx / r;
                        double syUp = -ccy / r;
                        double sq = Math.sqrt(Math.max(0.0, 1.0 - sx * sx - syUp * syUp));
                        double wx = sx * rx - syUp * ux - sq * fx;
                        double wy = sx * ry - syUp * uy - sq * fy;
                        double wz = sx * rz - syUp * uz - sq * fz;
                        color = navballColor(wx, wy, wz, dist > r - 1.0);
                    }
                }
                if (color == 0) {
                    if (hasRun) {
                        g.fill(cx + runStart, cy + by, cx + bx, cy + by + 1, runColor);
                        hasRun = false;
                    }
                    continue;
                }
                if (!hasRun) {
                    hasRun = true;
                    runStart = bx;
                    runColor = color;
                } else if (color != runColor) {
                    g.fill(cx + runStart, cy + by, cx + bx, cy + by + 1, runColor);
                    runStart = bx;
                    runColor = color;
                }
            }
            if (hasRun) {
                g.fill(cx + runStart, cy + by, cx + rOut, cy + by + 1, runColor);
            }
        }

        int gold = 0xFFFFC83A;
        int y0 = cy + 8;
        g.fill(cx - 12, y0 - 4, cx - 10, y0 - 3, gold);
        g.fill(cx - 10, y0 - 3, cx - 8, y0 - 2, gold);
        g.fill(cx - 8, y0 - 2, cx - 6, y0 - 1, gold);
        g.fill(cx - 6, y0 - 1, cx - 2, y0, gold);
        g.fill(cx - 2, y0 - 1, cx + 2, y0, gold);
        g.fill(cx + 2, y0 - 1, cx + 6, y0, gold);
        g.fill(cx + 6, y0 - 2, cx + 8, y0 - 1, gold);
        g.fill(cx + 8, y0 - 3, cx + 10, y0 - 2, gold);
        g.fill(cx + 10, y0 - 4, cx + 12, y0 - 3, gold);
        g.fill(cx - 1, cy - 1, cx + 1, cy + 1, gold);
    }

    private static int navballColor(double wx, double wy, double wz, boolean rim) {
        double elev = Math.toDegrees(Math.asin(Mth.clamp(wz, -1.0, 1.0)));
        int base;
        if (elev >= 0.0) {
            base = blend(SKY_LOW, SKY_TOP, (float) Mth.clamp(elev / 90.0, 0.0, 1.0));
        } else {
            base = blend(GROUND_TOP, GROUND_LOW, (float) Mth.clamp(-elev / 90.0, 0.0, 1.0));
        }
        if (Math.abs(elev) < 1.6) {
            return 0xFFFFFFFF;
        }
        if (!rim) {
            double em = Math.abs(elev % 10.0);
            if (em < 0.9 || em > 9.1) {
                return 0xFFD8E2EC;
            }
            double az = Math.toDegrees(Math.atan2(wx, wy));
            double am = az % 30.0;
            if (am < 0.0) {
                am += 30.0;
            }
            boolean nearPole = Math.abs(elev) > 78.0;
            if (!nearPole && (am < 1.3 || am > 28.7)) {
                return blend(base, 0xFFFFFFFF, 0.35F);
            }
        }
        return base;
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

    // ══════════════════════════════════════════════════════════════════════
    // 图元与图标
    // ══════════════════════════════════════════════════════════════════════

    private static boolean blink() {
        return (System.currentTimeMillis() / 300L) % 2L == 0L;
    }

    private static void panel(GuiGraphics g, int x, int y, int w, int h, int bg, int edge) {
        g.fill(x, y, x + w, y + h, bg);
        outline(g, x, y, w, h, edge);
    }

    private static void outline(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h, color);
        g.fill(x + w - 1, y, x + w, y + h, color);
    }

    private static void fillCircle(GuiGraphics g, int cx, int cy, int r, int col) {
        for (int dy = -r; dy <= r; dy++) {
            int dx = (int) Math.floor(Math.sqrt(Math.max(0, r * r - dy * dy)));
            g.fill(cx - dx, cy + dy, cx + dx + 1, cy + dy + 1, col);
        }
    }

    private static void circleOutline(GuiGraphics g, int cx, int cy, int r, int col) {
        for (int a = 0; a < 360; a += 5) {
            int px = (int) Math.round(cx + Math.cos(Math.toRadians(a)) * r);
            int py = (int) Math.round(cy + Math.sin(Math.toRadians(a)) * r);
            g.fill(px, py, px + 1, py + 1, col);
        }
    }

    private static void outlineCircle(GuiGraphics g, int cx, int cy, int r, int col) {
        circleOutline(g, cx, cy, r, col);
    }

    /** 0° = 正上方，顺时针为正；弧线带宽 r0..r1。 */
    private static void arc(GuiGraphics g, int cx, int cy, double r0, double r1, double a0, double a1, int col, double thick) {
        double rm = Math.max(1.0, (r0 + r1) * 0.5);
        double step = Math.toDegrees(0.7 / rm);
        step = Math.max(0.8, Math.min(6.0, step));
        int steps = Math.max(2, (int) Math.ceil(Math.abs(a1 - a0) / step));
        double lo = Math.max(0.0, Math.min(r0, r1));
        double hi = Math.max(r0, r1);
        double span = hi - Math.min(lo + Math.max(0.9, thick), hi);
        for (int i = 0; i <= steps; i++) {
            double a = Math.toRadians(a0 + (a1 - a0) * i / steps);
            double s = Math.sin(a), c = Math.cos(a);
            for (double r = lo; r <= hi + 1.0E-6; r += 0.75) {
                int px = (int) Math.round(cx + s * r);
                int py = (int) Math.round(cy - c * r);
                g.fill(px, py, px + 1, py + 1, col);
            }
        }
    }

    private static void arcPx(GuiGraphics g, int cx, int cy, double r0, double r1, double a0, double a1, int col) {
        arc(g, cx, cy, r0, r1, a0, a1, col, 1.2);
    }

    private static void line(GuiGraphics g, int x0, int y0, int x1, int y1, int col) {
        int dx = Math.abs(x1 - x0), dy = Math.abs(y1 - y0);
        int steps = Math.max(1, Math.max(dx, dy));
        for (int i = 0; i <= steps; i++) {
            int px = x0 + Math.round((x1 - x0) * (i / (float) steps));
            int py = y0 + Math.round((y1 - y0) * (i / (float) steps));
            g.fill(px, py, px + 1, py + 1, col);
        }
    }

    private static void ellipsePts(GuiGraphics g, double cx, double cy, double rx, double ry, int col) {
        for (double a = 0.0; a < 360.0; a += 1.1) {
            double t = Math.toRadians(a);
            int px = (int) Math.round(cx + rx * Math.cos(t));
            int py = (int) Math.round(cy + ry * Math.sin(t));
            g.fill(px, py, px + 1, py + 1, col);
        }
    }

    private static void triUp(GuiGraphics g, int cx, int y, int col) {
        for (int r = 0; r <= 3; r++) {
            g.fill(cx - r, y + 3 - r, cx + r + 1, y + 4 - r, col);
        }
    }

    private static void triDown(GuiGraphics g, int cx, int y, int col) {
        for (int r = 0; r <= 3; r++) {
            g.fill(cx - r, y + r, cx + r + 1, y + r + 1, col);
        }
    }

    private static int keycap(GuiGraphics g, Font font, int x, int y, String key, String label, int bg, int col) {
        int kw = Math.max(11, font.width(key) + 6);
        g.fill(x, y, x + kw, y + 11, bg);
        outline(g, x, y, kw, 11, 0xFF42566A);
        g.drawString(font, key, x + (kw - font.width(key)) / 2, y + 2, col, false);
        int nx = x + kw + 3;
        if (label != null && !label.isEmpty()) {
            g.drawString(font, label, nx, y + 2, DIM, false);
            nx += font.width(label) + 6;
        } else {
            nx += 3;
        }
        return nx;
    }

    // ── 图标 ──────────────────────────────────────────────────────────────

    private static void chipIcon(GuiGraphics g, int x, int y, int col) {
        g.fill(x + 1, y + 1, x + 10, y + 10, 0xFF122B36);
        outline(g, x + 1, y + 1, 9, 9, col);
        g.fill(x + 4, y + 4, x + 7, y + 7, col);
        for (int i = 2; i <= 8; i += 3) {
            g.fill(x + i, y, x + i + 1, y + 1, col);
            g.fill(x + i, y + 10, x + i + 1, y + 11, col);
            g.fill(x, y + i, x + 1, y + i + 1, col);
            g.fill(x + 10, y + i, x + 11, y + i + 1, col);
        }
    }

    private static void rocketIcon(GuiGraphics g, int x, int y, int col) {
        g.fill(x + 5, y, x + 7, y + 2, col);
        g.fill(x + 4, y + 2, x + 8, y + 9, col);
        g.fill(x + 2, y + 6, x + 4, y + 10, col);
        g.fill(x + 8, y + 6, x + 10, y + 10, col);
        g.fill(x + 4, y + 9, x + 8, y + 11, col);
    }

    private static void orbitIcon(GuiGraphics g, int x, int y, int col) {
        fillCircle(g, x + 6, y + 7, 2, col);
        for (double a = 0.0; a < 360.0; a += 5.0) {
            double t = Math.toRadians(a);
            double ex = 5.5 * Math.cos(t), ey = 2.4 * Math.sin(t);
            double rot = Math.toRadians(-25.0);
            int px = (int) Math.round(x + 6 + ex * Math.cos(rot) - ey * Math.sin(rot));
            int py = (int) Math.round(y + 7 + ex * Math.sin(rot) + ey * Math.cos(rot));
            g.fill(px, py, px + 1, py + 1, col);
        }
    }

    private static void targetIcon(GuiGraphics g, int x, int y, int col) {
        circleOutline(g, x + 6, y + 6, 4, col);
        g.fill(x + 1, y + 6, x + 5, y + 7, col);
        g.fill(x + 8, y + 6, x + 12, y + 7, col);
        g.fill(x + 6, y + 1, x + 7, y + 5, col);
        g.fill(x + 6, y + 8, x + 7, y + 12, col);
        g.fill(x + 5, y + 5, x + 8, y + 8, col);
    }

    private static void dockIcon(GuiGraphics g, int x, int y, int col) {
        circleOutline(g, x + 4, y + 6, 3, col);
        circleOutline(g, x + 8, y + 6, 3, col);
        g.fill(x + 6, y + 5, x + 7, y + 8, col);
    }

    private static void linkIcon(GuiGraphics g, int x, int y, int col) {
        circleOutline(g, x + 4, y + 6, 3, col);
        circleOutline(g, x + 8, y + 6, 3, col);
        g.fill(x + 5, y + 5, x + 8, y + 7, 0xFF0C1418);
        g.fill(x + 6, y + 5, x + 7, y + 8, col);
    }

    private static void planetIcon(GuiGraphics g, int x, int y, int col) {
        fillCircle(g, x + 6, y + 6, 4, col);
        g.fill(x + 3, y + 4, x + 5, y + 5, 0xFF122B36);
        g.fill(x + 7, y + 7, x + 9, y + 8, 0xFF122B36);
    }

    private static void returnIcon(GuiGraphics g, int x, int y, int col) {
        fillCircle(g, x + 7, y + 7, 2, col);
        for (double a = -40.0; a <= 230.0; a += 7.0) {
            double t = Math.toRadians(a);
            int px = (int) Math.round(x + 6 + 5.0 * Math.cos(t));
            int py = (int) Math.round(y + 6 + 5.0 * Math.sin(t));
            g.fill(px, py, px + 1, py + 1, col);
        }
        g.fill(x + 9, y + 1, x + 11, y + 2, col);
        g.fill(x + 10, y + 2, x + 11, y + 4, col);
        g.fill(x + 8, y + 2, x + 10, y + 3, col);
    }

    private static void joystickIcon(GuiGraphics g, int x, int y, int col) {
        g.fill(x + 2, y + 9, x + 9, y + 11, col);
        g.fill(x + 5, y + 4, x + 7, y + 9, col);
        fillCircle(g, x + 6, y + 3, 2, col);
    }

    private static void flameIcon(GuiGraphics g, int cx, int cy, int col) {
        g.fill(cx - 1, cy - 4, cx + 1, cy + 1, col);
        g.fill(cx - 2, cy - 1, cx + 2, cy + 3, col);
        g.fill(cx - 1, cy + 3, cx + 1, cy + 5, col);
    }

    private static void clockIcon(GuiGraphics g, int cx, int cy, float r, int col, double tSec) {
        circleOutline(g, cx, cy, Math.max(3, Math.round(r)), col);
        double m = ((tSec % 60.0) / 60.0) * Math.PI * 2.0 - Math.PI / 2.0;
        double h = ((tSec % 3600.0) / 3600.0) * Math.PI * 2.0 - Math.PI / 2.0;
        int mx = (int) Math.round(cx + Math.cos(m) * (r - 1.5));
        int my = (int) Math.round(cy + Math.sin(m) * (r - 1.5));
        int hx = (int) Math.round(cx + Math.cos(h) * (r - 2.5));
        int hy = (int) Math.round(cy + Math.sin(h) * (r - 2.5));
        line(g, cx, cy, hx, hy, col);
        line(g, cx, cy, mx, my, blend(col, 0xFFFFFFFF, 0.35F));
    }

    private static void batteryIcon(GuiGraphics g, int x, int y, int w, int h, int pct, int col) {
        outline(g, x, y, w, h, col);
        g.fill(x + w, y + h / 3, x + w + 2, y + h - h / 3, col);
        int fw = Math.round((w - 4) * Mth.clamp(pct / 100.0F, 0.0F, 1.0F));
        if (fw > 0) {
            g.fill(x + 2, y + 2, x + 2 + fw, y + h - 2, col);
        }
        // 电量格线
        for (int i = 1; i < 4; i++) {
            int gx = x + 2 + (w - 4) * i / 4;
            g.fill(gx, y + 2, gx + 1, y + h - 2, 0x66000000);
        }
    }

    private static void sunIcon(GuiGraphics g, int cx, int cy, int col) {
        fillCircle(g, cx, cy, 2, col);
        for (int i = 0; i < 8; i++) {
            double a = Math.toRadians(i * 45.0);
            int x0 = (int) Math.round(cx + Math.cos(a) * 4.0);
            int y0 = (int) Math.round(cy + Math.sin(a) * 4.0);
            int x1 = (int) Math.round(cx + Math.cos(a) * 5.6);
            int y1 = (int) Math.round(cy + Math.sin(a) * 5.6);
            g.fill(x0, y0, x1 + 1, y1 + 1, col);
        }
    }

    private static void solarPanelIcon(GuiGraphics g, int x, int y, int col) {
        g.fill(x + 1, y + 1, x + 12, y + 8, 0xFF0E2130);
        outline(g, x + 1, y + 1, 11, 7, col);
        g.fill(x + 4, y + 1, x + 5, y + 8, col);
        g.fill(x + 8, y + 1, x + 9, y + 8, col);
        g.fill(x + 1, y + 4, x + 12, y + 5, col);
        g.fill(x + 6, y + 8, x + 8, y + 11, 0xFF3D4C5B);
    }

    private static void gearIcon(GuiGraphics g, int cx, int cy, int col) {
        fillCircle(g, cx, cy, 3, col);
        for (int i = 0; i < 8; i++) {
            double a = Math.toRadians(i * 45.0);
            int px = (int) Math.round(cx + Math.cos(a) * 4.0);
            int py = (int) Math.round(cy + Math.sin(a) * 4.0);
            g.fill(px, py, px + 2, py + 1, col);
            g.fill(px, py, px + 1, py + 2, col);
        }
        fillCircle(g, cx, cy, 1, 0xFF10161D);
    }

    private static void chuteIcon(GuiGraphics g, int cx, int cy, int col, float fill) {
        // 伞衣：上半圆拱
        for (double a = -80.0; a <= 80.0; a += 5.0) {
            double t = Math.toRadians(a);
            int px = (int) Math.round(cx + Math.sin(t) * 5.5);
            int py = (int) Math.round(cy + 2 - Math.cos(t) * 4.5);
            g.fill(px, py, px + 1, py + 1, col);
            if (fill > 0.05F && Math.abs(a) < 80.0 * fill) {
                g.fill(px, py + 1, px + 1, py + 3, col);
            }
        }
        line(g, cx - 5, cy + 3, cx - 2, cy + 7, col);
        line(g, cx + 5, cy + 3, cx + 2, cy + 7, col);
        g.fill(cx - 2, cy + 7, cx + 2, cy + 10, col);
    }

    private static void shieldIcon(GuiGraphics g, int cx, int cy, int col, float hp) {
        int[] half = {3, 4, 4, 4, 4, 4, 3, 3, 2, 1};
        int filled = Math.round(Mth.clamp(hp, 0.0F, 1.0F) * half.length);
        for (int r = 0; r < half.length; r++) {
            int y = cy - 5 + r;
            int hw = half[r];
            boolean lit = r >= half.length - filled;
            int c = lit ? col : 0xFF2A3642;
            g.fill(cx - hw, y, cx + hw + 1, y + 1, c);
        }
    }

    private static void thermoIcon(GuiGraphics g, int cx, int cy, int col, float frac) {
        g.fill(cx - 1, cy - 5, cx + 1, cy + 2, 0xFF2A3642);
        int fh = Math.round(6 * Mth.clamp(frac, 0.0F, 1.0F));
        if (fh > 0) {
            g.fill(cx - 1, cy + 2 - fh, cx + 1, cy + 2, col);
        }
        fillCircle(g, cx, cy + 4, 2, col);
        g.fill(cx - 3, cy - 5, cx + 3, cy - 4, 0xFF9AA7B8);
    }

    private static void warnTriangle(GuiGraphics g, int x, int y, int col) {
        for (int r = 0; r <= 5; r++) {
            int hw = r / 2 + 1;
            g.fill(x + 6 - hw, y + r + 1, x + 6 + hw + 1, y + r + 2, col);
        }
        g.fill(x + 5, y + 4, x + 7, y + 8, 0xFF1C0C0C);
        g.fill(x + 5, y + 5, x + 7, y + 7, col);
        g.fill(x + 5, y + 8, x + 7, y + 9, col);
    }

    // ══════════════════════════════════════════════════════════════════════
    // 数值格式
    // ══════════════════════════════════════════════════════════════════════

    private static String fmtTime(double seconds) {
        if (!Double.isFinite(seconds) || seconds < 0.0) {
            return "—";
        }
        int s = (int) Math.round(seconds);
        int h = s / 3600;
        int m = (s % 3600) / 60;
        int sec = s % 60;
        if (h > 0) {
            return String.format("%d:%02d:%02d", h, m, sec);
        }
        return String.format("%02d:%02d", m, sec);
    }

    private static String fmtDist(float meters) {
        float a = Math.abs(meters);
        if (a >= 1_000_000.0F) {
            return String.format("%.0f km", meters / 1000.0F);
        }
        if (a >= 10000.0F) {
            return String.format("%.0f km", meters / 1000.0F);
        }
        if (a >= 1000.0F) {
            return String.format("%.1f km", meters / 1000.0F);
        }
        return String.format("%.0f m", meters);
    }

    /** 仪表内短数字：控制宽度在 32px 左右。 */
    private static String shortDist(float meters) {
        float a = Math.abs(meters);
        if (a >= 1.0E8F) {
            return String.format("%.1f亿km", meters / 1.0E8F);
        }
        if (a >= 1.0E7F) { // ≥ 10000 km → 万 km
            return String.format("%.1f万km", meters / 1.0E7F);
        }
        if (a >= 1.0E6F) {
            return String.format("%.0f千km", meters / 1.0E6F);
        }
        if (a >= 1.0E4F) {
            return String.format("%.0f km", meters / 1000.0F);
        }
        if (a >= 1000.0F) {
            return String.format("%.1f km", meters / 1000.0F);
        }
        return String.format("%.0f m", meters);
    }

    private static double tapeTop(double v) {
        double[] nice = {50, 100, 200, 500, 1000, 2000, 5000, 10000, 20000, 50000, 100000, 200000, 500000,
                1000000, 2000000, 5000000, 10000000, 20000000, 50000000, 100000000, 200000000, 500000000};
        for (double n : nice) {
            if (v <= n) {
                return n;
            }
        }
        return 1.0E9;
    }

    private static int tapeY(int y0, int y1, float frac) {
        return y1 - Math.round((y1 - y0) * Mth.clamp(frac, 0.0F, 1.0F));
    }

    private static float norm360(float deg) {
        float d = deg % 360.0F;
        if (d < 0.0F) {
            d += 360.0F;
        }
        return d;
    }
}
