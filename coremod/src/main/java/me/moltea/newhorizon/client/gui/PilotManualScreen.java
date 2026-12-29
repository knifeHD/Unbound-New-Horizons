package me.moltea.newhorizon.client.gui;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 航天飞行员手册（2026-12-25 重做）：
 * 直接使用 Minecraft GUI 原生坐标与原生字体（不做放大缩放，字迹清晰），
 * 黄纸工程图纸风格。每页只讲一件事，内容放不下就拆到下一页。
 */
public class PilotManualScreen extends Screen {
    private static final int BG = 0xFF060A12;
    private static final int LEATHER = 0xFF24456B, LEATHER_D = 0xFF0F1C2E, LEATHER_L = 0xFF3A618C;
    private static final int PAPER = 0xFFF0E4C0, PAPER_L = 0xFFF7EFD6, PAPER_D = 0xFFDCCB9E, GRID = 0xFFE4D6B0, EDGE = 0xFF8C7A52;
    private static final int INK = 0xFF2A2419, INK2 = 0xFF5D5340, BP = 0xFF2C4F78, BP_L = 0xFF486F99;
    private static final int RED = 0xFF8E3C30, GRN = 0xFF4A683A, OCH = 0xFF8A6A2E, GOLD = 0xFFC6A65C, GOLD_D = 0xFF7A612D;
    private static final int WHITE = 0xFFF2EEE2, STITCH = 0xFFA83A2C;

    private static final String[] TABS = {
            "目录", "轨道", "Δv", "Δv 预算", "全流程", "窗口", "质子号", "质子号·剖面续", "质子号·图例",
            "登月火箭", "登月火箭·续", "火箭模块", "模块清单", "燃料", "手操 HUD", "手操按键", "电脑 HUD",
            "程序规则", "部件", "星图", "机动节点", "EVA", "公式速查", "紧急逃逸"
    };
    private static final int MAX_SPREAD = 24;
    private static final int PAGE_NODE = 21;  // 机动节点页（自动演示计时用）

    private GuiGraphics g;
    private double t;
    private double mvx = -1, mvy = -1;
    /** 小屏缩放到 640×360 虚拟版面时的比例与偏移（大屏 = 1 / 0）。 */
    private float uiScale = 1.0F, uiOffX = 0.0F, uiOffY = 0.0F;
    private long openNs = System.nanoTime();
    private final Map<String, String[]> wrapCache = new HashMap<>();
    private final List<int[]> hits = new ArrayList<>();

    private int spread = 0;
    private int flipDir = 0;
    private long flipNs = -1;
    private int drag = -1;
    private int orbitBody = 0;
    private double orbitX = 0.72;
    private int dvStage = 0;
    private boolean dvHydrolox = false;
    private double dvFill = 1.0;
    private int winTarget = 0;
    private double winErr = 0;
    private int hudHot = 3;
    private int compKey = 2;
    private int compCard = 4;
    private int nodeStep = 2;
    private boolean nodeAuto = false;
    private long nodeAutoNs = System.nanoTime();
    private boolean smOrbit = true, smPred = true, smNode = true;

    private final int[] slX = new int[3], slW = new int[3];
    private final int[][] hudPts = new int[8][2];

    // 当帧布局
    private int BX0, BY0, BX1, BY1, LX, RX, CW, PY0, PY1, CT, CB;

    private static final String[] BODY = {"地球", "月球", "火星", "金星"};
    private static final double[] MU = {398600.44, 4902.8, 42828.4, 324858.6};
    private static final double[] RAD = {6371, 1737.4, 3389.5, 6051.8};
    private static final double[] ALT = {200, 100, 200, 250};

    private static final double[] DV_DRY = {30600, 11715, 6500};
    private static final double[] DV_PROP = {683387, 77877, 10876};
    private static final double[] DV_ISP = {316.0 * 1.68, 680.0, 1800.0};
    private static final double[] DV_THRUST = {11600e3 * 2.5, 2399e3 * 4.5, 613800 * 1.4};
    private static final double G0 = 9.80665;
    private static final String[] DV_NM = {"一级", "二级", "返回器"};

    private static final String[] WN = {"火星", "金星"};
    private static final double[] W_DAYS = {259, 146}, W_SYN = {780, 584}, W_PH = {44, -54}, W_DV1 = {2.94, -2.50}, W_DV2 = {2.66, -2.71};

    private static final String[] HOT_T = {"分级/Δv卡", "油门条", "姿态球", "任务钟", "轨道椭圆图", "伞/热盾/温度", "撞击/节点/窗口", "模式/倾角/偏心率"};
    private static final String[] HOT_D = {
            "左侧竖排每一级：干重、推进剂条、本段 Δv。烧完或抛掉的级会变暗、消失。",
            "当前油门 0~100%。Z 加、X 减；自动节流时也会动，比如过最大动压或节点点火。",
            "蓝褐半球是导航球：蓝是头顶，褐是地面，白线是地平线。上面绿字是速度，按 N 切换地面/轨道参考。",
            "右上角是任务钟 T+。高度带和垂直速度柱告诉你现在多高、在上升还是往下掉。",
            "轨道椭圆：Ap 是远点，Pe 是近点，亮点是你。绿是闭合轨道，琥珀是亚轨道或会撞，开口是逃逸。",
            "伞、防热大底、温度三条能量条。伞只能用一次（P），再入会消耗热盾，太烫会烧坏。",
            "红色是撞击倒计时，琥珀是节点倒计时和剩余 Δv，没节点时显示窗口倒计时。",
            "底部徽标显示手动、自动还是电脑。下面两条刻度是轨道倾角 i 和偏心率 e。"
    };

    private static final String[] HOT_CHIP = {"1 分级", "2 油门", "3 姿态球", "4 任务钟", "5 轨道", "6 伞热盾", "7 倒计时", "8 模式"};
    private static final String[] CK = {"1 入轨", "2 坐标", "3 星球", "4 起点", "5 星图", "6 执行/停止", "7 返航"};
    private static final String[] CD = {
            "从地面起飞，自动控油门、转向、抛级，送到 200km 环地球圆轨道。",
            "指定一个经纬度，从轨道降落或飞过去。按 2 会自动打开星图，在地球表面点位置。",
            "选择目标天体：月球、火星、金星。按 3 开星图，点目标星球。",
            "不重新起飞，从当前轨道状态直接执行后面的程序。",
            "打开星图选目标：星球、坐标，或另一架玩家飞行器（对接）。",
            "开始执行当前程序。运行中再按一次就是停止，回到待机。红字表示已中断。",
            "返航地球：从目标表面或轨道起飞，注入返回，地球再入着陆。已经在环轨时直接返回注入。"
    };
    private static final String[] CK_SHORT = {"入轨", "坐标", "星球", "起点", "星图", "执行", "返航"};

    private static final String[] PN = {"逃逸塔", "整流罩", "分级/发动机", "返回舱/荷载", "火箭电脑", "着陆腿", "降落伞", "热盾/RCS", "对接/太阳能", "燃料罐/加注器"};
    private static final String[] PS = {"紧急逃生", "保护载荷", "推力/抛级", "乘员/货物", "自动驾驶", "L 展开", "P 开伞", "再入/姿态", "G 对接/T 交换", "煤油/氢氧"};
    private static final String[] PD = {
            "逃逸塔装在载人火箭最上面。发射台或上升段出紧急情况时，带着乘员舱脱离。正常飞行会按程序抛掉，抛掉后实体自动换成无塔的整箭模型，不用重新搭。",
            "整流罩包住飞船或卫星，穿过大气时挡气流和热量，大气稀薄后抛掉。质子号有火星、金星两套载荷变体。",
            "每一级有自己的干重、推进剂和发动机。海平面比冲决定起飞推力，真空比冲决定在太空里省不省。按空格抛掉当前级，电脑也会按任务自动抛。",
            "返回舱是乘员待的地方，再入时靠防热大底迎风，落地前开伞（P，只有一次）。质子号抛掉三级后，剩下的部分就是荷载段。",
            "火箭电脑：LV 级只能装登月火箭，最远月球；HV 级才能装质子号，跑月球、火星、金星。负责选程序、算 Δv、自动点火、抛级、再入和着陆。运行耗电。没按 6 执行时就是待机，可以正常手操。",
            "登月火箭用的着陆腿。程序会自动展开，手操按 L。落地前一定确认已经展开，否则会倾倒。",
            "返回舱的降落伞，在大气层低空打开，一次飞行只能用一次。程序会在 2km 以下自动开伞；开得太晚或下降太快会摔坏。",
            "防热大底用来扛再入时的烧蚀，RCS 是姿态用小推力，自动调姿和节点对准都靠它。再入时箭尖朝向来流的反方向，让大底迎风。",
            "质子号可以在虚空里和另一架飞行器对接（G），对接后按 T 交换燃料和电量。太阳能板展开时给电池充电，只有质子号有。",
            "各级推进剂就是燃料，煤油或氢氧，1 槽 1000mB。加注器容量 30B，用灌装机装填，地面或 EVA 时靠近火箭右键加注。少装 1 槽，总 Δv 少 1/槽数。"
    };

    private static final String[] NT = {"① 放节点", "② 拖手柄", "③ Enter 确认", "④ 加速前往", "⑤ 到达点火"};
    private static final String[] NDS = {
            "开星图点青色轨道放点（草稿，不会点火）",
            "拖 6 个手柄调方向：绿顺行、蓝法向、金径向",
            "按 Enter 发给飞船；改过后要重新按 Enter",
            "系统自动加速到节点前，再减速回实时",
            "到点前 RCS 自动对准，提前半个点火时长"
    };
    private static final String[] ND = {
            "按 M 开星图，点青色轨道放节点。这时只是本地草稿，飞船不会动。",
            "拖 6 个手柄：绿是顺行/逆行，蓝是法向，金是径向。右边读数和黄色预报会跟着变。",
            "按 Enter 把节点发给飞船。每次改过都要重新按；不要了按 Backspace 或用右键清除。",
            "确认后系统会自动沿轨道滑行加速到节点前，再减速回实时。也可按 . / , 手动加速。",
            "到点前 RCS 自动对准，提前半个点火时长自动点火，烧完自动清除节点。"
    };

    public PilotManualScreen() {
        super(Component.literal("航天飞行员手册"));
    }

    public void open() {
        Minecraft.getInstance().setScreen(this);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static boolean in(double x, double y, int rx, int ry, int rw, int rh) {
        return x >= rx && x < rx + rw && y >= ry && y < ry + rh;
    }

    private void addHit(int x, int y, int w, int h, int type, int arg) {
        hits.add(new int[]{x, y, w, h, type, arg});
    }

    // ══════════════════════════════════════════════════════════════════════
    // 主流程
    // ══════════════════════════════════════════════════════════════════════

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.g = g;
        this.t = (System.nanoTime() - openNs) / 1.0e9;
        // 2026-12-25：MC 自动 GUI 缩放的最大档在 1080p 上只有 480×270 逻辑像素（最小可到 320×240）。
        // 书本版面按 640×360 设计；小于该尺寸时整体等比缩放到屏幕内（虚拟坐标仍是 640×360），
        // 避免任何一页底部文字越出纸页/撞到底栏。大屏仍按原生坐标绘制（文字不放大、不发虚）。
        int realW = this.width, realH = this.height;
        float sc = Math.min(1.0F, Math.min(realW / 640.0F, realH / 360.0F));
        if (sc < 0.999F) {
            int vw = 640, vh = 360;
            float ox = (realW - vw * sc) * 0.5F;
            float oy = (realH - vh * sc) * 0.5F;
            this.uiScale = sc;
            this.uiOffX = ox;
            this.uiOffY = oy;
            this.width = vw;
            this.height = vh;
            this.mvx = (mouseX - ox) / sc;
            this.mvy = (mouseY - oy) / sc;
            g.fill(0, 0, realW, realH, 0xFF060A12);
            com.mojang.blaze3d.vertex.PoseStack pose = g.pose();
            pose.pushPose();
            pose.translate(ox, oy, 0.0F);
            pose.scale(sc, sc, 1.0F);
            try {
                drawFrame(partialTick);
            } finally {
                pose.popPose();
                this.width = realW;
                this.height = realH;
            }
        } else {
            this.uiScale = 1.0F;
            this.uiOffX = 0.0F;
            this.uiOffY = 0.0F;
            this.mvx = mouseX;
            this.mvy = mouseY;
            drawFrame(partialTick);
        }
    }

    private void drawFrame(float partialTick) {
        this.hits.clear();
        computeLayout();
        if (nodeAuto && spread == PAGE_NODE && System.nanoTime() - nodeAutoNs > 1_500_000_000L) {
            nodeAutoNs = System.nanoTime();
            nodeStep = (nodeStep + 1) % 5;
        }
        drawBg();
        drawBook();
        if (spread == 0) {
            drawCover();
        } else {
            drawContent(spread);
        }
        drawTop();
        drawBottom();
        drawFlip();
        this.g = null;
    }

    private double toVmx(double mx) {
        return (mx - this.uiOffX) / this.uiScale;
    }

    private double toVmy(double my) {
        return (my - this.uiOffY) / this.uiScale;
    }

    private void computeLayout() {
        int top = 24, bot = 22;
        int bw = Math.min(this.width - 16, 940);
        int bh = Math.max(170, this.height - top - bot - 6);
        BX0 = (this.width - bw) / 2;
        BY0 = top + 1;
        BX1 = BX0 + bw;
        BY1 = BY0 + bh;
        int mid = (BX0 + BX1) / 2;
        int pad = 7;
        int lx0 = BX0 + pad + 2, lx1 = mid - 5;
        int rx0 = mid + 5, rx1 = BX1 - pad - 2;
        PY0 = BY0 + pad + 1;
        PY1 = BY1 - pad - 3;
        LX = lx0 + 12;
        RX = rx0 + 12;
        CW = (lx1 - lx0) - 24;
        CT = PY0 + 22;
        CB = PY1 - 10;
    }

    private void goTo(int idx, int dir) {
        idx = Mth.clamp(idx, 0, MAX_SPREAD);
        if (idx == spread) return;
        flipDir = dir != 0 ? dir : (idx > spread ? 1 : -1);
        flipNs = System.nanoTime();
        spread = idx;
        drag = -1;
        if (spread != PAGE_NODE) nodeAuto = false;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_RIGHT || keyCode == GLFW.GLFW_KEY_D || keyCode == GLFW.GLFW_KEY_SPACE || keyCode == GLFW.GLFW_KEY_PAGE_DOWN) {
            goTo(spread + 1, 1);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_LEFT || keyCode == GLFW.GLFW_KEY_A || keyCode == GLFW.GLFW_KEY_PAGE_UP) {
            goTo(spread - 1, -1);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        double vmx = toVmx(mx), vmy = toVmy(my);
        if (button == 0) {
            for (int i = hits.size() - 1; i >= 0; i--) {
                int[] h = hits.get(i);
                if (in(vmx, vmy, h[0], h[1], h[2], h[3])) {
                    if (action(h[4], h[5], vmx)) return true;
                }
            }
        } else if (button == 1 && spread > 0) {
            goTo(spread - 1, -1);
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double dx, double dy) {
        if (drag > 0 && button == 0) {
            setSlider(drag - 1, toVmx(mx));
            return true;
        }
        return super.mouseDragged(mx, my, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        if (button == 0 && drag > 0) {
            drag = -1;
            return true;
        }
        return super.mouseReleased(mx, my, button);
    }

    private void setSlider(int idx, double mx) {
        if (idx == 0 && slW[0] > 0) orbitX = Mth.clamp(0.35 + (mx - slX[0]) / (double) slW[0] * 1.20, 0.35, 1.55);
        if (idx == 1 && slW[1] > 0) dvFill = Mth.clamp((mx - slX[1]) / (double) slW[1], 0.15, 1.0);
        if (idx == 2 && slW[2] > 0) winErr = Mth.clamp(-90.0 + (mx - slX[2]) / (double) slW[2] * 180.0, -90.0, 90.0);
    }

    private boolean action(int type, int arg, double mx) {
        switch (type) {
            case 1 -> { onClose(); return true; }
            case 2 -> { goTo(spread - 1, -1); return true; }
            case 3 -> { goTo(spread + 1, 1); return true; }
            case 4 -> { goTo(arg, 0); return true; }
            case 10 -> { orbitBody = arg; return true; }
            case 11 -> { orbitX = arg == 0 ? 1.0 : (arg == 1 ? 0.72 : 1.47); return true; }
            case 12 -> { dvStage = arg; return true; }
            case 13 -> { dvHydrolox = false; return true; }
            case 14 -> { dvHydrolox = true; return true; }
            case 15 -> { winTarget = arg; return true; }
            case 16 -> { winErr = 0; return true; }
            case 17 -> { hudHot = arg + 1; return true; }
            case 18 -> { compKey = arg; return true; }
            case 19 -> { compCard = arg; return true; }
            case 20 -> {
                if (arg == 0) smOrbit = !smOrbit;
                else if (arg == 1) smPred = !smPred;
                else smNode = !smNode;
                return true;
            }
            case 21 -> { nodeStep = arg; nodeAuto = false; return true; }
            case 22 -> { nodeAuto = !nodeAuto; nodeAutoNs = System.nanoTime(); return true; }
            case 23 -> { nodeStep = (nodeStep + 1) % 5; nodeAuto = false; return true; }
            case 100, 101, 102 -> { drag = type - 99; setSlider(type - 100, mx); return true; }
            default -> { return false; }
        }
    }

    // ══════════════════════════════════════════════════════════════════════
    // 基础绘制与文字工具（原生 GUI 坐标，不缩放字形）
    // ══════════════════════════════════════════════════════════════════════

    private void t(String s, int x, int y, int col) {
        g.drawString(font, s, x, y, col, false);
    }

    private void tb(String s, int x, int y, int col) {
        g.drawString(font, Component.literal(s).withStyle(ChatFormatting.BOLD), x, y, col, false);
    }

    private void tc(String s, int cx, int y, int col) {
        g.drawString(font, s, cx - font.width(s) / 2, y, col, false);
    }

    private void tcb(String s, int cx, int y, int col) {
        g.drawString(font, Component.literal(s).withStyle(ChatFormatting.BOLD), cx - font.width(s) / 2, y, col, false);
    }

    private void px(int x, int y, int c) {
        g.fill(x, y, x + 1, y + 1, c);
    }

    private void frame(int x, int y, int w, int h, int c) {
        if (w <= 0 || h <= 0) return;
        g.fill(x, y, x + w, y + 1, c);
        g.fill(x, y + h - 1, x + w, y + h, c);
        g.fill(x, y, x + 1, y + h, c);
        g.fill(x + w - 1, y, x + w, y + h, c);
    }

    private void roundBox(int x, int y, int w, int h, int fill, int border) {
        g.fill(x + 2, y, x + w - 2, y + h, fill);
        g.fill(x, y + 2, x + w, y + h - 2, fill);
        if (border != 0) {
            g.fill(x + 2, y, x + w - 2, y + 1, border);
            g.fill(x + 2, y + h - 1, x + w - 2, y + h, border);
            g.fill(x, y + 2, x + 1, y + h - 2, border);
            g.fill(x + w - 1, y + 2, x + w, y + h - 2, border);
            px(x + 1, y + 1, border);
            px(x + w - 2, y + 1, border);
            px(x + 1, y + h - 2, border);
            px(x + w - 2, y + h - 2, border);
        }
    }

    private void line(int x0, int y0, int x1, int y1, int col) {
        int dx = Math.abs(x1 - x0), dy = Math.abs(y1 - y0);
        int n = Math.max(dx, dy);
        if (n == 0) {
            px(x0, y0, col);
            return;
        }
        for (int i = 0; i <= n; i++) {
            int x = x0 + Math.round((float) (x1 - x0) * i / n);
            int y = y0 + Math.round((float) (y1 - y0) * i / n);
            px(x, y, col);
        }
    }

    private void disc(int cx, int cy, int r, int col) {
        if (r <= 0) return;
        for (int yy = -r; yy <= r; yy++) {
            int ww = (int) Math.sqrt(Math.max(0, r * r - yy * yy));
            g.fill(cx - ww, cy + yy, cx + ww + 1, cy + yy + 1, col);
        }
    }

    private void ring(int cx, int cy, int rx, int ry, int col) {
        if (rx <= 0 || ry <= 0) return;
        int steps = Math.max(48, Math.min(360, rx + ry));
        int prevX = -99999, prevY = -99999;
        for (int i = 0; i <= steps; i++) {
            double a = i * 2.0 * Math.PI / steps;
            int x = cx + (int) Math.round(Math.cos(a) * rx);
            int y = cy + (int) Math.round(Math.sin(a) * ry);
            if (prevX > -9999) {
                if (prevX == x) px(x, y, col);
                else line(prevX, prevY, x, y, col);
            }
            prevX = x;
            prevY = y;
        }
    }

    private void arrow(int x0, int y0, int x1, int y1, int col) {
        line(x0, y0, x1, y1, col);
        double a = Math.atan2(y1 - y0, x1 - x0);
        for (int i = 0; i < 2; i++) {
            double b = a + (i == 0 ? 2.6 : -2.6);
            line(x1, y1, x1 + (int) Math.round(Math.cos(b) * 5), y1 + (int) Math.round(Math.sin(b) * 5), col);
        }
    }

    private void slider(int type, int x, int y, int w, double frac) {
        int idx = type - 100;
        if (idx >= 0 && idx < 3) {
            slX[idx] = x;
            slW[idx] = w;
        }
        g.fill(x, y, x + w, y + 3, 0xFFB0A88A);
        frame(x, y, w, 3, INK2);
        int kx = x + (int) Math.round(w * Mth.clamp(frac, 0.0, 1.0));
        g.fill(x, y, kx, y + 2, BP);
        g.fill(kx - 3, y - 4, kx + 4, y + 7, GOLD);
        frame(kx - 3, y - 4, 7, 11, GOLD_D);
        addHit(x - 4, y - 6, w + 8, 15, type, 0);
    }

    private void btn(String label, int x, int y, int w, int h, boolean active, int type, int arg) {
        boolean hov = in(mvx, mvy, x, y, w, h);
        int fill = active ? BP : (hov ? 0xFF3A4E64 : 0xFF26384A);
        int edge = active ? GOLD : (hov ? 0xFF9BB4C8 : 0xFF5A748E);
        g.fill(x + 1, y, x + w - 1, y + h, fill);
        g.fill(x, y + 1, x + w, y + h - 1, fill);
        frame(x, y, w, h, edge);
        String s = label;
        while (font.width(s) > w - 6 && s.length() > 1) s = s.substring(0, s.length() - 1);
        g.drawString(font, s, x + (w - font.width(s)) / 2, y + (h - 9) / 2 + 1, active ? WHITE : 0xFFDCE3EA, false);
        addHit(x, y, w, h, type, arg);
    }

    private List<String> wrap(String text, int maxW) {
        String key = maxW + "|" + text;
        String[] cached = wrapCache.get(key);
        if (cached != null) return Arrays.asList(cached);
        List<String> out = new ArrayList<>();
        for (String raw : text.split("\n", -1)) {
            if (raw.isEmpty()) {
                out.add("");
                continue;
            }
            StringBuilder cur = new StringBuilder();
            int curW = 0;
            for (int i = 0; i < raw.length(); i++) {
                char ch = raw.charAt(i);
                int cw = font.width(String.valueOf(ch));
                boolean punct = "，。、；：！？）》”’…—".indexOf(ch) >= 0;
                if (curW + cw > maxW && cur.length() > 0 && !punct) {
                    out.add(cur.toString().trim());
                    cur.setLength(0);
                    curW = 0;
                    if (ch == ' ') continue;
                }
                cur.append(ch);
                curW += cw;
            }
            if (cur.length() > 0) out.add(cur.toString());
        }
        String[] arr = out.toArray(new String[0]);
        wrapCache.put(key, arr);
        return out;
    }

    private int para(String text, int x, int y, int maxW, int col) {
        for (String ln : wrap(text, maxW)) {
            t(ln, x, y, col);
            y += 11;
        }
        return y;
    }

    private int head(String s, int x, int y) {
        g.fill(x, y + 1, x + 2, y + 9, BP);
        t(s, x + 6, y, BP);
        return y + 14;
    }

    private int bl(String s, int x, int y, int maxW) {
        List<String> ls = wrap(s, maxW - 8);
        g.fill(x + 1, y + 4, x + 3, y + 6, BP);
        for (int i = 0; i < ls.size(); i++) t(ls.get(i), x + 8, y + i * 11, INK2);
        return y + ls.size() * 11 + 2;
    }

    private int bl(String s, int x, int y, int maxW, int col, String bold) {
        g.fill(x + 1, y + 4, x + 3, y + 6, BP);
        t(bold, x + 8, y, INK);
        int bx = x + 8 + font.width(bold) + 4;
        List<String> ls = wrap(s, Math.max(24, maxW - (bx - x)));
        for (int i = 0; i < ls.size(); i++) {
            if (i > 0) bx = x + 8;
            t(ls.get(i), bx, y + i * 11, col);
        }
        return y + ls.size() * 11 + 2;
    }

    private int fx(String s, int x, int y) {
        int w = Math.min(CW, font.width(s) + 10);
        g.fill(x, y, x + w, y + 14, 0xFFE4D2A6);
        frame(x, y, w, 14, 0xFFB8A67C);
        g.fill(x, y, x + 2, y + 14, BP);
        t(s, x + 6, y + 3, INK);
        return y + 17;
    }

    private int big(String s, int x, int y, int col) {
        g.fill(x, y + 1, x + 2, y + 9, BP);
        tb(s, x + 6, y, col);
        return y + 15;
    }

    private void panel(int x, int y, int w, int h, int fill, int border) {
        g.fill(x, y, x + w, y + h, fill);
        frame(x, y, w, h, border);
    }

    private static double frac(double v) {
        return v - Math.floor(v);
    }

    // ══════════════════════════════════════════════════════════════════════
    // 背景 / 书本 / 顶栏 / 底栏
    // ══════════════════════════════════════════════════════════════════════

    private void drawBg() {
        g.fill(0, 0, width, height, BG);
        for (int x = 0; x < width; x += 24) g.fill(x, 0, x + 1, height, 0x120A1322);
        for (int y = 0; y < height; y += 24) g.fill(0, y, width, y + 1, 0x120A1322);
        int n = Mth.clamp(width * height / 3200, 40, 140);
        for (int i = 0; i < n; i++) {
            int x = (int) (frac(Math.sin(i * 12.9898 + 4.1) * 43758.5453) * width);
            int y = (int) (frac(Math.sin(i * 78.233 + 1.7) * 12543.1231) * height);
            double ph = frac(Math.sin(i * 3.17) * 9151.73) * 6.283;
            double tw = 0.5 + 0.5 * Math.sin(t * (0.6 + frac(Math.sin(i * 5.71) * 3121.3) * 1.6) + ph);
            int col = i % 6 == 0 ? (tw > 0.45 ? 0xFFCFBE92 : 0xFF655B40) : (tw > 0.4 ? 0xFF9DB0C4 : 0xFF3E5064);
            g.fill(x, y, x + (i % 11 == 0 ? 2 : 1), y + (i % 11 == 0 ? 2 : 1), col);
        }
        for (int i = 0; i < 2; i++) {
            double a = t * (0.10 + i * 0.05) + i * 2.4;
            int x = BX0 + 80 + (int) (Math.cos(a) * (BX1 - BX0) * 0.45);
            int y = BY0 + 40 + (int) (Math.sin(a) * (BY1 - BY0) * 0.42);
            g.fill(x, y, x + 2, y + 2, i == 0 ? 0xFF6C865C : 0xFF7C98AC);
        }
    }

    private void drawBook() {
        roundBox(BX0, BY0, BX1 - BX0, BY1 - BY0, LEATHER, 0xFF07121F);
        g.fill(BX0 + 3, BY0 + 2, BX1 - 3, BY0 + 3, LEATHER_L);
        g.fill(BX0 + 2, BY0 + 3, BX0 + 3, BY1 - 3, LEATHER_L);
        g.fill(BX0 + 3, BY1 - 3, BX1 - 3, BY1 - 2, LEATHER_D);
        for (int[] c : new int[][]{{BX0 + 2, BY0 + 2}, {BX1 - 8, BY0 + 2}, {BX0 + 2, BY1 - 8}, {BX1 - 8, BY1 - 8}}) {
            g.fill(c[0], c[1], c[0] + 6, c[1] + 6, GOLD_D);
            g.fill(c[0] + 1, c[1] + 1, c[0] + 5, c[1] + 5, GOLD);
            g.fill(c[0] + 2, c[1] + 2, c[0] + 4, c[1] + 4, GOLD_D);
        }
        int mid = (BX0 + BX1) / 2;
        int lx0 = LX - 12, lx1 = LX + CW + 12;
        int rx0 = RX - 12, rx1 = RX + CW + 12;
        int pw = lx1 - lx0, ph = PY1 - PY0;
        g.fill(lx0, PY0, lx1, PY1, PAPER);
        g.fill(rx0, PY0, rx1, PY1, PAPER);
        // 纸页细网格
        for (int gx = lx0 + 14; gx < lx1 - 4; gx += 16) g.fill(gx, PY0 + 2, gx + 1, PY1 - 2, GRID);
        for (int gx = rx0 + 14; gx < rx1 - 4; gx += 16) g.fill(gx, PY0 + 2, gx + 1, PY1 - 2, GRID);
        for (int gy = PY0 + 14; gy < PY1 - 4; gy += 16) {
            g.fill(lx0 + 2, gy, lx1 - 2, gy + 1, GRID);
            g.fill(rx0 + 2, gy, rx1 - 2, gy + 1, GRID);
        }
        frame(lx0, PY0, pw, ph, 0xFF9B8A62);
        frame(rx0, PY0, pw, ph, 0xFF9B8A62);
        frame(lx0 + 5, PY0 + 5, pw - 10, ph - 10, 0xFF9A8A62);
        frame(rx0 + 5, PY0 + 5, pw - 10, ph - 10, 0xFF9A8A62);
        // 书脊阴影
        g.fill(mid - 5, PY0, mid, PY1, PAPER_D);
        g.fill(mid, PY0, mid + 3, PY1, LEATHER_D);
        g.fill(mid - 2, PY0, mid, PY1, 0xFFE7D8B2);
        // 装订线
        for (int y = PY0 + 8; y < PY1 - 8; y += 9) {
            g.fill(BX0 + 4, y, BX0 + 6, y + 5, STITCH);
            g.fill(BX0 + 5, y + 1, BX0 + 6, y + 4, 0xFF7A2A20);
            g.fill(BX1 - 6, y, BX1 - 4, y + 5, STITCH);
            g.fill(BX1 - 6, y + 1, BX1 - 5, y + 4, 0xFF7A2A20);
        }
    }

    private void drawTop() {
        g.fill(0, 0, width, 22, 0xE80A121E);
        g.fill(0, 21, width, 22, 0xFF24384E);
        t("UNBOUND 宇航局 · 航天飞行员手册", 10, 7, 0xFFE4DBC4);
        String pg = spread == 0 ? "封面" : String.format(Locale.ROOT, "第 %d / %d 页 · %s", spread, MAX_SPREAD, TABS[spread - 1]);
        g.drawString(font, pg, width - 36 - font.width(pg), 7, 0xFFA8B6C6, false);
        boolean hov = in(mvx, mvy, width - 27, 3, 20, 16);
        g.fill(width - 27, 3, width - 7, 19, hov ? 0xFF8E3A30 : 0xFF132132);
        frame(width - 27, 3, 20, 16, hov ? 0xFFD8BEB8 : 0xFF5A748E);
        line(width - 22, 7, width - 12, 15, 0xFFE8E2D2);
        line(width - 12, 7, width - 22, 15, 0xFFE8E2D2);
        addHit(width - 27, 3, 20, 16, 1, 0);
    }

    private void drawBottom() {
        int by = height - 20;
        g.fill(0, by, width, height, 0xE80A121E);
        g.fill(0, by, width, by + 1, 0xFF24384E);
        String hint = "←/→ 或 A/D 翻页 · Esc 关闭 · 目录行可直接跳页";
        if (font.width(hint) > width - 150) hint = "←/→ 翻页 · Esc 关闭";
        t(hint, 10, by + 6, 0xFF8FA0B4);
        if (spread > 0) {
            int cx = width / 2;
            btn("<", cx - 46, by + 2, 20, 15, false, 2, 0);
            btn(">", cx + 26, by + 2, 20, 15, false, 3, 0);
            String p = String.format(Locale.ROOT, "%02d / %02d", spread, MAX_SPREAD);
            g.drawString(font, p, cx - font.width(p) / 2, by + 6, 0xFFD2C6A8, false);
        }
    }

    private void drawFlip() {
        long age = System.nanoTime() - flipNs;
        if (flipNs <= 0 || age > 260_000_000L) return;
        double k = age / 260e6;
        int mid = (BX0 + BX1) / 2;
        int w = (int) (Math.sin(k * Math.PI) * 60);
        if (flipDir > 0) {
            g.fill(mid, BY0 + 6, mid + w, BY1 - 6, 0x30E8D9B0);
        } else if (flipDir < 0) {
            g.fill(mid - w, BY0 + 6, mid, BY1 - 6, 0x30E8D9B0);
        }
    }

    // ══════════════════════════════════════════════════════════════════════
    // 封面
    // ══════════════════════════════════════════════════════════════════════

    private void drawCover() {
        int x0 = BX0 + 4, y0 = BY0 + 4, x1 = BX1 - 4, y1 = BY1 - 4;
        roundBox(x0, y0, x1 - x0, y1 - y0, LEATHER, 0xFF07121F);
        g.fill(x0 + 3, y0 + 3, x1 - 3, y0 + 16, LEATHER_L);
        g.fill(x0 + 3, y1 - 20, x1 - 3, y1 - 3, LEATHER_D);
        for (int y = y0 + 16; y < y0 + 30; y += 2) {
            for (int x = x0 + ((y / 2) % 2) * 2; x < x1 - 2; x += 4) g.fill(x, y, x + 2, y + 1, LEATHER_L);
        }
        for (int y = y1 - 34; y < y1 - 20; y += 2) {
            for (int x = x0 + ((y / 2) % 2) * 2; x < x1 - 2; x += 4) g.fill(x, y, x + 2, y + 1, LEATHER);
        }
        frame(x0 + 10, y0 + 10, x1 - x0 - 20, y1 - y0 - 20, GOLD_D);
        frame(x0 + 12, y0 + 12, x1 - x0 - 24, y1 - y0 - 24, GOLD);
        for (int[] c : new int[][]{{x0 + 14, y0 + 14}, {x1 - 26, y0 + 14}, {x0 + 14, y1 - 26}, {x1 - 26, y1 - 26}}) {
            g.fill(c[0], c[1], c[0] + 12, c[1] + 12, GOLD_D);
            g.fill(c[0] + 2, c[1] + 2, c[0] + 10, c[1] + 10, GOLD);
            g.fill(c[0] + 4, c[1] + 4, c[0] + 8, c[1] + 8, GOLD_D);
        }
        int cx = (x0 + x1) / 2, cy = y0 + (y1 - y0) * 52 / 100;
        int rr = (int) Math.min((x1 - x0) * 0.24, (y1 - y0) * 0.27);
        ring(cx, cy, rr, rr / 3, GOLD_D);
        ring(cx, cy, rr + 22, (rr + 22) / 3, 0xFF6A5A34);
        ring(cx, cy, rr * 2 / 3, rr * 2 / 9, 0xFF6A5A34);
        for (int i = 0; i < 3; i++) {
            double a = 0.6 + i * 2.0 + t * 0.12 * (i == 1 ? -1 : 1);
            int sx = cx + (int) Math.round(Math.cos(a) * (rr + i * 11));
            int sy = cy + (int) Math.round(Math.sin(a) * ((rr + i * 11) / 3.0));
            g.fill(sx, sy, sx + 2, sy + 2, GOLD);
        }
        drawRocket(cx, cy - 46, 108, BP, 0xFF1F3A5C, 0xFF5C84B4, true);
        for (int i = 0; i < 14; i++) {
            int sx = x0 + 24 + (int) (frac(Math.sin(i * 7.7 + 2.2) * 9000) * (x1 - x0 - 48));
            int sy = y0 + 22 + (int) (frac(Math.sin(i * 3.3 + 5.1) * 8000) * 26);
            px(sx, sy, GOLD);
        }
        tcb("航天飞行员手册", cx, y0 + 34, 0xFFEEDBA6);
        tc("ASTRONAUT PILOT MANUAL", cx, y0 + 48, 0xFFC9D6E2);
        tc("UNBOUND 宇航局 · 飞行员训练教材", cx, y1 - 86, 0xFFD6E0E8);
        tc("从开普勒轨道到火星金星往返", cx, y1 - 72, 0xFFB6C6D6);
        tc("图文讲解 + 可点击 / 可拖动示意", cx, y1 - 60, 0xFFB6C6D6);
        int pw = Math.min(250, x1 - x0 - 60);
        int px0 = cx - pw / 2;
        g.fill(px0, y1 - 46, px0 + pw, y1 - 24, 0xFF0A1B30);
        frame(px0, y1 - 46, pw, 22, GOLD);
        tc("按 → / D 或点底栏 > 翻页开始阅读", cx, y1 - 40, 0xFFEEDBA6);
        tc("Esc 或右上角 × 关闭", cx, y1 - 18, 0xFF9DB2C8);
    }

    // ══════════════════════════════════════════════════════════════════════
    //  蓝图：质子号 / 登月火箭 逐层剖面（页面内原生像素矢量绘制；纸底深字，不缩放不压缩）
    //  尺寸按 640×360 虚拟版面设计：面板 CW×242（约 274×242），任何文字不越界。
    // ══════════════════════════════════════════════════════════════════════
    private static final int BP_BG = 0xFFF7EFD6, BP_EDGE = 0xFF8C7A52, BP_TXT = 0xFF2A2419,
            BP_SUB = 0xFF6B5F49, BP_CYAN = 0xFF2E6580, BP_ACC = 0xFF8E4F10, BP_SEP = 0xFFE0D2AC,
            BP_EMPTY = 0xFFEADDBE;

    private static int bp(int r, int g_, int b) {
        return 0xFF000000 | (r << 16) | (g_ << 8) | b;
    }

    /** 质子号每格方块代号（xi,zi ∈ -2..1；层 y=0..26）；null=空。 */
    private static String protonCode(int y, int xi, int zi) {
        boolean c4 = (xi == -1 || xi == 0) && (zi == -1 || zi == 0);
        boolean t8 = (xi == -1 || xi == 0) && (zi == -2 || zi == 1)
                || (zi == -1 || zi == 0) && (xi == -2 || xi == 1);
        boolean ring = !c4 && xi >= -2 && xi <= 1 && zi >= -2 && zi <= 1;
        if (y == 0) return t8 ? "E1" : null;
        if (y >= 1 && y <= 8) return c4 ? "O" : (t8 ? "F" : null);
        if (y == 9) return (c4 || t8) ? "T" : null;
        if (y == 10) return c4 ? "E2" : null;
        if (y >= 11 && y <= 16) return c4 ? "S2" : null;
        if (y == 17) return c4 ? "E3" : null;
        if (y >= 18 && y <= 19) return c4 ? "S3" : null;
        if (y == 20) return c4 ? "SA" : (ring ? "N" : null);
        if (y >= 21 && y <= 25) {
            if (y == 24 && xi == 0 && zi == 0) return "C";
            return c4 ? "LD" : (ring ? "N" : null);
        }
        if (y == 26) return (c4 || ring) ? "N" : null;
        return null;
    }

    /** 质子号各代号颜色（剖面格 / 图例色块共用）。 */
    private static int protonColor(String code) {
        if (code == null) return 0;
        return switch (code) {
            case "E1" -> bp(198, 86, 70);
            case "O" -> bp(92, 168, 142);
            case "F" -> bp(196, 146, 82);
            case "T" -> bp(96, 108, 132);
            case "E2" -> bp(222, 138, 74);
            case "S2" -> bp(168, 180, 200);
            case "E3" -> bp(238, 202, 110);
            case "S3" -> bp(206, 212, 224);
            case "SA" -> bp(104, 156, 164);
            case "LD" -> bp(226, 166, 74);
            case "C" -> bp(214, 84, 62);
            case "N" -> bp(238, 240, 246);
            case "P" -> bp(92, 116, 152);
            case "U" -> bp(230, 196, 86);
            case "V" -> bp(232, 128, 64);
            case "SP" -> bp(120, 140, 160);
            case "AR" -> bp(190, 120, 70);
            case "TW" -> bp(130, 150, 170);
            case "HF" -> bp(70, 150, 130);
            case "HE" -> bp(212, 168, 66);
            default -> 0;
        };
    }

    /** 质子号图例（代号, 中文名, new_horizoncore:proton_<后缀>）。 */
    private static final String[][] PROTON_LEGEND = {
            {"E1", "一级引擎", "engine_stage1"},
            {"O", "氧化剂箱", "oxidizer_tank"},
            {"F", "一级燃料箱", "fuel_tank"},
            {"T", "级间桁架", "interstage_truss"},
            {"E2", "二级引擎", "engine_stage2"},
            {"S2", "二级箱体", "stage2"},
            {"E3", "三级引擎", "engine_stage3"},
            {"S3", "三级箱体", "stage3"},
            {"SA", "分离器", "separator"},
            {"LD", "载荷箱", "payload_mars/_venus"},
            {"C", "核心舱", "cabin_mars/_venus"},
            {"N", "整流罩", "fairing"},
            {"P", "发射台板", "pad"},
            {"U", "脐带板", "pad_umbilical"},
            {"V", "导流口", "flame_vent"},
            {"SP", "发射台支撑点", "pad_support"},
            {"AR", "发射台夹臂", "pad_arm"},
            {"TW", "火箭支撑塔", "support_tower"},
            {"HF", "HV 流体输入口", "hv_fluid_port_in"},
            {"HE", "HV 电源输入口", "hv_energy_port_in"},
    };

    /** 某层 4×4 剖面的方块清单文字（代号+完整中文名+数量）。 */
    private static String protonLayerText(int y) {
        int[] cnt = new int[PROTON_LEGEND.length];
        for (int zi = -2; zi <= 1; zi++) {
            for (int xi = -2; xi <= 1; xi++) {
                String c = protonCode(y, xi, zi);
                if (c == null) continue;
                for (int i = 0; i < PROTON_LEGEND.length; i++) {
                    if (PROTON_LEGEND[i][0].equals(c)) {
                        cnt[i]++;
                        break;
                    }
                }
            }
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < PROTON_LEGEND.length; i++) {
            if (cnt[i] <= 0) continue;
            if (sb.length() > 0) sb.append(" + ");
            sb.append(PROTON_LEGEND[i][0]).append(PROTON_LEGEND[i][1]).append('×').append(cnt[i]);
        }
        return sb.toString();
    }

    private void bpPanel(int px, int py, int pw, int ph, String title) {
        g.fill(px, py, px + pw, py + ph, BP_BG);
        frame(px, py, pw, ph, BP_EDGE);
        t(title, px + 5, py + 5, BP_SUB);
    }

    /** 质子号逐层剖面面板：从 yHi 起向下 n 层，每层一行（层号 + 4×4 剖面 + 方块清单）。 */
    private void protonLayerPanel(int px, int py, int pw, int ph, int yHi, int n, String title) {
        bpPanel(px, py, pw, ph, title);
        int top = py + 15;
        int rh = Math.max(11, Math.min(24, (ph - 15 - 5) / n));
        int cell = Math.max(2, Math.min(5, (rh - 2) / 4));
        int gw = cell * 4;
        for (int i = 0; i < n; i++) {
            int y = yHi - i;
            int ry = top + i * rh;
            int ty = ry + (rh - 8) / 2;
            t("L" + y, px + 5, ty, BP_ACC);
            int gx = px + 30, gy = ry + (rh - gw) / 2;
            for (int zi = 0; zi < 4; zi++) {
                for (int xi = 0; xi < 4; xi++) {
                    String code = protonCode(y, xi - 2, zi - 2);
                    int col = code == null ? BP_EMPTY : protonColor(code);
                    g.fill(gx + xi * cell, gy + zi * cell,
                            gx + (xi + 1) * cell, gy + (zi + 1) * cell, col);
                }
            }
            frame(gx - 1, gy - 1, gw + 2, gw + 2, BP_EDGE);
            t(protonLayerText(y), gx + gw + 6, ty, BP_TXT);
            if (i < n - 1) g.fill(px + 5, ry + rh - 1, px + pw - 5, ry + rh, BP_SEP);
        }
    }

    /** 质子号发射场俯视（8×8：x∈[-3,4], z∈[-4,3]）：台板 P/U/V + 支撑点 S + 夹臂 A + 支撑塔 T。 */
    private void protonPadPanel(int px, int py, int pw, int ph) {
        bpPanel(px, py, pw, ph, "质子号发射场 · 8×8 俯视（x=-3..4, z=-4..3）");
        int pc = Math.max(9, Math.min(18, (ph - 126) / 8));
        int gx = px + (pw - 8 * pc) / 2, gy = py + 18;
        int[] sx = {4, 4, 2, -1, -3, -3, -1, 2};
        int[] sz = {-2, 1, 3, 3, 1, -2, -4, -4};
        int[] ax = {-2, 3, 3, -2};
        int[] az = {-3, -3, 2, 2};
        for (int zi = 0; zi < 8; zi++) {
            for (int xi = 0; xi < 8; xi++) {
                int wx = xi - 3, wz = zi - 4;
                String code = "";
                if (wx >= -2 && wx <= 3 && wz >= -3 && wz <= 2) {
                    boolean u = (wx == 0 || wx == 1) && (wz == -1 || wz == 0);
                    boolean v = (wz == -2 && (wx == 0 || wx == 1))
                            || ((wx == -1 || wx == 2) && (wz == -1 || wz == 0))
                            || (wz == 1 && (wx == 0 || wx == 1));
                    code = u ? "U" : (v ? "V" : "P");
                }
                for (int i = 0; i < 8; i++) {
                    if (wx == sx[i] && wz == sz[i]) code = "S";
                }
                for (int i = 0; i < 4; i++) {
                    if (wx == ax[i] && wz == az[i]) code = "A";
                }
                if ((wx == 0 || wx == 1) && wz == -3) code = "T";
                int col;
                switch (code) {
                    case "S" -> col = bp(120, 140, 160);
                    case "A" -> col = bp(190, 120, 70);
                    case "T" -> col = bp(130, 150, 170);
                    case "P" -> col = bp(92, 116, 152);
                    case "U" -> col = bp(230, 196, 86);
                    case "V" -> col = bp(232, 128, 64);
                    default -> col = BP_BG;
                }
                int x0 = gx + xi * pc, y0 = gy + zi * pc;
                g.fill(x0, y0, x0 + pc, y0 + pc, col);
                frame(x0, y0, pc, pc, BP_SEP);
                if (!code.isEmpty()) {
                    int ink = code.equals("P") ? 0xFFF2EEE2 : 0xFF2A2015;
                    tc(code, x0 + pc / 2, y0 + (pc - 8) / 2 + 1, ink);
                }
            }
        }
        frame(gx - 1, gy - 1, 8 * pc + 2, 8 * pc + 2, BP_EDGE);

        int y = gy + 8 * pc + 6;
        t("P 台板×24 U 脐带板×4 V 导流口×8 = 36（y=-1）", px + 8, y, BP_TXT);
        y += 10;
        t("S 支撑点×8（外沿 y=-1） A 夹臂×4（上层 y=0）", px + 8, y, BP_TXT);
        y += 10;
        t("T 支撑塔 54 格：x=0..1, z=-3，L0→L26（2×27）", px + 8, y, BP_TXT);
        y += 10;
        t("  塔第 2 层两格 = HV 通用口（代替专用口）", px + 8, y, BP_ACC);
        y += 10;
        t("  流体：hv_fluid_port_in", px + 8, y, BP_ACC);
        y += 10;
        t("  电源：hv_energy_port_in", px + 8, y, BP_ACC);
        y += 10;
        t("箭体 268 + 发射场 102 = 370 格；缺格不成型", px + 8, y, BP_TXT);
        y += 10;
        t("夹臂四臂闭合（状态 0）才允许发射", px + 8, y, BP_TXT);
    }

    /** 质子号方块图例（代号+中文名+后缀；表头说明统一前缀 new_horizoncore:）。 */
    private void protonLegendPanel(int px, int py, int pw, int ph) {
        bpPanel(px, py, pw, ph, "图例：完整 ID = new_horizoncore:<ID>");
        int y = py + 15;
        for (String[] e : PROTON_LEGEND) {
            g.fill(px + 8, y, px + 16, y + 8, protonColor(e[0]));
            t(e[0] + "  " + e[1] + "  " + e[2], px + 20, y, BP_TXT);
            y += 9;
        }
        y += 3;
        y = bl("LD 载荷：payload_mars 火星 / payload_venus 金星", px + 6, y, pw - 12);
        y = bl("C 核心：cabin_mars 火星 / cabin_venus 金星（二选一）", px + 6, y, pw - 12);
    }

    /** 质子号完整方块 ID（代号 + new_horizoncore:…；LD/C 火星/金星两行）。 */
    private void protonIdPanel(int px, int py, int pw, int ph) {
        bpPanel(px, py, pw, ph, "完整方块 ID（物品栏搜索用）");
        int y = py + 15;
        for (String[] e : PROTON_LEGEND) {
            g.fill(px + 6, y, px + 14, y + 8, protonColor(e[0]));
            if (e[0].equals("LD")) {
                t("LD  new_horizoncore:proton_payload_mars", px + 18, y, BP_TXT);
                y += 9;
                t("    new_horizoncore:proton_payload_venus", px + 18, y, BP_SUB);
                y += 10;
            } else if (e[0].equals("C")) {
                t("C   new_horizoncore:proton_cabin_mars", px + 18, y, BP_TXT);
                y += 9;
                t("    new_horizoncore:proton_cabin_venus", px + 18, y, BP_SUB);
                y += 10;
            } else {
                String id = e[2].startsWith("hv_") ? e[2] : "proton_" + e[2];
                t(e[0] + "  new_horizoncore:" + id, px + 18, y, BP_TXT);
                y += 9;
            }
        }
        y += 3;
        y = bl("LD/C 按版本二选一（A 火星 mars / B 金星 venus）；核心舱 C 放 L24 的 (0,0) 格。", px + 6, y, pw - 12);
    }

    // ---------------- 登月火箭（单列 14 格 + 3×3 台板） ----------------
    private static final String[][] LUNAR_LAYERS = {
            {"y=+2", "逃逸塔锥", "tower_cone"},
            {"y=+1", "逃逸塔支撑架", "tower_support"},
            {"y=0", "载人飞船·核心", "rocket"},
            {"y=-1", "仪器舱", "service"},
            {"y=-2", "二级燃料箱", "tank_b"},
            {"y=-3", "二级燃料箱", "tank_b"},
            {"y=-4", "二级燃料箱", "tank_b"},
            {"y=-5", "二级引擎", "engine_b"},
            {"y=-6", "一级燃料箱", "tank_a"},
            {"y=-7", "一级燃料箱", "tank_a"},
            {"y=-8", "一级燃料箱", "tank_a"},
            {"y=-9", "一级燃料箱", "tank_a"},
            {"y=-10", "基础引擎支架", "chamber"},
            {"y=-11", "一级引擎", "nozzle"},
    };
    private static final int[] LUNAR_COLORS = {
            bp(230, 196, 120), bp(150, 162, 180), bp(214, 84, 62), bp(146, 156, 176),
            bp(178, 152, 92), bp(178, 152, 92), bp(178, 152, 92), bp(222, 138, 74),
            bp(196, 146, 82), bp(196, 146, 82), bp(196, 146, 82), bp(196, 146, 82),
            bp(186, 120, 80), bp(198, 86, 70),
    };

    /** 登月火箭逐层剖面面板：from 起 n 层（单列 1×1，每层一块），可选末尾加 3×3 台板行 + 搭建顺序。 */
    private void lunarLayerPanel(int px, int py, int pw, int ph, int from, int n, boolean pad, String title) {
        bpPanel(px, py, pw, ph, title);
        int top = py + 15;
        int rows = n + (pad ? 1 : 0);
        int rh = Math.max(11, Math.min(28, (ph - 15 - (pad ? 44 : 5)) / rows));
        int bw = Math.max(8, Math.min(18, rh - 8));
        for (int i = 0; i < n; i++) {
            int idx = from + i;
            String[] e = LUNAR_LAYERS[idx];
            int ry = top + i * rh;
            int ty = ry + (rh - 8) / 2;
            t(e[0], px + 5, ty, BP_ACC);
            int bx = px + 36, by = ry + (rh - bw) / 2;
            g.fill(bx, by, bx + bw, by + bw, LUNAR_COLORS[idx]);
            frame(bx - 1, by - 1, bw + 2, bw + 2, BP_EDGE);
            t(e[1] + " " + e[2] + " ×1", bx + bw + 5, ty, BP_TXT);
            if (i < rows - 1) g.fill(px + 5, ry + rh - 1, px + pw - 5, ry + rh, BP_SEP);
        }
        if (pad) {
            int ry = top + n * rh;
            int ty = ry + (rh - 8) / 2;
            t("y=-12", px + 5, ty, BP_ACC);
            int bx = px + 36, by = ry + (rh - bw) / 2;
            int sc = Math.max(2, bw / 3);
            int off = (bw - sc * 3) / 2;
            for (int zi = 0; zi < 3; zi++) {
                for (int xi = 0; xi < 3; xi++) {
                    g.fill(bx + off + xi * sc, by + off + zi * sc,
                            bx + off + (xi + 1) * sc, by + off + (zi + 1) * sc, protonColor("P"));
                }
            }
            frame(bx - 1, by - 1, bw + 2, bw + 2, BP_EDGE);
            t("台板 launch_pad ×9（3×3）", bx + bw + 5, ty, BP_TXT);
            int ny = ry + rh + 2;
            bl("搭建顺序：台板 → 一级引擎 → 支架 → 一级燃料箱×4 → 二级引擎 → 二级燃料箱×3 → 仪器舱 → 核心 → 逃逸塔支撑架 → 逃逸塔锥；缺一格（含台板）不成型。", px + 6, ny, pw - 12);
        }
    }

    /** 登月火箭方块全名表（中文名 + 完整 unbound:lunar_* ID）。 */
    private void lunarIdPanel(int px, int py, int pw, int ph) {
        bpPanel(px, py, pw, ph, "登月火箭 · 方块全名表（完整 ID）");
        String[][] ids = {
                {"逃逸塔锥", "unbound:lunar_tower_cone", "230,196,120"},
                {"逃逸塔支撑架", "unbound:lunar_tower_support", "150,162,180"},
                {"载人飞船（核心）", "unbound:lunar_rocket", "214,84,62"},
                {"仪器舱", "unbound:lunar_service", "146,156,176"},
                {"二级燃料箱", "unbound:lunar_tank_b", "178,152,92"},
                {"二级引擎", "unbound:lunar_engine_b", "222,138,74"},
                {"一级燃料箱", "unbound:lunar_tank_a", "196,146,82"},
                {"基础引擎支架", "unbound:lunar_chamber", "186,120,80"},
                {"一级引擎", "unbound:lunar_nozzle", "198,86,70"},
                {"发射台板", "unbound:launch_pad", "92,116,152"},
        };
        int y = py + 18;
        for (String[] e : ids) {
            int[] rgb = parseRgb(e[2]);
            g.fill(px + 6, y + 1, px + 14, y + 9, bp(rgb[0], rgb[1], rgb[2]));
            t(e[0] + "  " + e[1], px + 18, y, BP_TXT);
            y += 11;
        }
        y += 3;
        y = bl("核心 y=0 为 unbound:lunar_rocket（载人飞船·控制核心，最后放）。", px + 6, y, pw - 12);
        y = bl("台板 y=-12：unbound:launch_pad ×9，3×3 整面（x,z∈[-1,1]），中心 (0,0) 正对箭轴；缺一格（含台板）不成型。", px + 6, y, pw - 12);
        y = bl("两种燃料箱都在同一条单列里：一级 tank_a ×4（y=-9..-6），二级 tank_b ×3（y=-4..-2）。", px + 6, y, pw - 12);
    }

    private static int[] parseRgb(String s) {
        String[] p = s.split(",");
        return new int[]{Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2])};
    }

    private void drawRocket(int cx, int top, int h, int body, int bodyD, int bodyL, boolean flame) {
        int w = Math.max(10, h / 10);
        int nose = Math.max(8, h / 7);
        int stage1 = (int) (h * 0.46), stage2 = (int) (h * 0.24), stage3 = h - nose - stage1 - stage2;
        int y = top;
        for (int i = 0; i < nose; i++) {
            double k = (i + 1) / (double) nose;
            int ww = Math.max(1, (int) Math.round(w * 0.62 * (0.25 + 0.75 * k)));
            g.fill(cx - ww, y + i, cx + ww + 1, y + i + 1, bodyL);
            if (i > 2 && i < nose - 3) px(cx - ww + 1, y + i, 0xFF2F4A68);
        }
        y += nose;
        g.fill(cx - w / 2, y, cx + w / 2 + 1, y + stage3, body);
        g.fill(cx - w / 2, y, cx - w / 2 + Math.max(1, w / 5), y + stage3, bodyL);
        g.fill(cx + w / 2 - Math.max(1, w / 5), y, cx + w / 2 + 1, y + stage3, bodyD);
        y += stage3;
        g.fill(cx - w / 2 - 1, y - 1, cx + w / 2 + 2, y + 1, bodyD);
        g.fill(cx - w / 2, y, cx + w / 2 + 1, y + stage2, body);
        g.fill(cx - w / 2, y, cx - w / 2 + Math.max(1, w / 5), y + stage2, bodyL);
        g.fill(cx + w / 2 - Math.max(1, w / 5), y, cx + w / 2 + 1, y + stage2, bodyD);
        for (int i = 1; i <= 2; i++) {
            int yy = y + stage2 * i / 3;
            g.fill(cx - w / 2, yy, cx + w / 2 + 1, yy + 1, bodyD);
        }
        y += stage2;
        g.fill(cx - w / 2 - 1, y - 1, cx + w / 2 + 2, y + 1, bodyD);
        int sw = Math.max(3, w / 3);
        for (int s = -1; s <= 1; s += 2) {
            int bx = s < 0 ? cx - w / 2 - sw - 1 : cx + w / 2 + 2;
            g.fill(bx, y + (int) (stage1 * 0.10), bx + sw, y + stage1, body);
            g.fill(bx, y + (int) (stage1 * 0.10), bx + Math.max(1, sw / 3), y + stage1, bodyL);
            g.fill(bx + sw - Math.max(1, sw / 3), y + (int) (stage1 * 0.10), bx + sw, y + stage1, bodyD);
            g.fill(bx, y + (int) (stage1 * 0.35), bx + sw, y + (int) (stage1 * 0.35) + 1, bodyD);
        }
        g.fill(cx - w / 2, y, cx + w / 2 + 1, y + stage1, body);
        g.fill(cx - w / 2, y, cx - w / 2 + Math.max(1, w / 5), y + stage1, bodyL);
        g.fill(cx + w / 2 - Math.max(1, w / 5), y, cx + w / 2 + 1, y + stage1, bodyD);
        for (int i = 1; i <= 3; i++) {
            int yy = y + stage1 * i / 4;
            g.fill(cx - w / 2, yy, cx + w / 2 + 1, yy + 1, bodyD);
        }
        int by = y + stage1;
        g.fill(cx - w / 3, by, cx + w / 3 + 1, by + 4, 0xFF2A2F38);
        for (int s = -1; s <= 1; s += 2) {
            int bx = s < 0 ? cx - w / 2 - sw - 1 : cx + w / 2 + 2;
            g.fill(bx + 1, y + stage1, bx + sw - 1, y + stage1 + 3, 0xFF2A2F38);
        }
        if (flame) {
            int fh = Math.max(10, h / 6);
            for (int i = 0; i < fh; i++) {
                double k = 1 - i / (double) fh;
                int fw = Math.max(1, (int) Math.round(w * 0.36 * k));
                int col = i < fh / 3 ? 0xFFE8C070 : (i < fh * 2 / 3 ? 0xFFD08A3C : 0xFF9A5528);
                g.fill(cx - fw, by + 5 + i, cx + fw + 1, by + 6 + i, col);
            }
        }
    }

    // ══════════════════════════════════════════════════════════════════════
    // 内容页分发
    // ══════════════════════════════════════════════════════════════════════

    private void drawContent(int s) {
        t("第 " + s + " 页", LX, PY0 + 5, GOLD_D);
        String rn = "航天飞行员手册 · " + TABS[s - 1];
        g.drawString(font, rn, RX + CW - font.width(rn), PY0 + 5, INK2, false);
        g.fill(LX, PY0 + 16, LX + CW, PY0 + 17, EDGE);
        g.fill(RX, PY0 + 16, RX + CW, PY0 + 17, EDGE);
        switch (s) {
            case 1 -> pToc();
            case 2 -> pOrbit();
            case 3 -> pDv();
            case 4 -> pDvBudget();
            case 5 -> pFlow();
            case 6 -> pWindow();
            case 7 -> pProton();
            case 8 -> pProton2();
            case 9 -> pProton3();
            case 10 -> pLunar();
            case 11 -> pLunar2();
            case 12 -> pRocketModules();
            case 13 -> pModuleList();
            case 14 -> pFuel();
            case 15 -> pManualHud();
            case 16 -> pManualKeys();
            case 17 -> pComputer();
            case 18 -> pTasks();
            case 19 -> pParts();
            case 20 -> pStarMap();
            case 21 -> pNode();
            case 22 -> pEva();
            case 23 -> pFormula();
            default -> pEscape();
        }
    }

    // ── 1 目录 ───────────────────────────────────────────────────────────
    private void pToc() {
        int x = LX, y = CT;
        y = big("怎么用这本手册", x, y, INK);
        y = para("每一节先讲原理，再配一张能点、能拖的图。看不懂就先拖一下，比读文字快。", x, y, CW, INK2);
        y += 3;
        y = head("翻页与关闭", x, y);
        y = bl("←/→、A/D、空格翻页；Esc 或右上角 × 关闭", x, y, CW);
        y = bl("右侧目录点任意一行直接跳页", x, y, CW);
        y = bl("页面里深蓝按钮、滑条、键帽都能点或拖", x, y, CW);
        y += 3;
        y = head("三个基本概念", x, y);
        y = para("轨道：横着飞得够快，飞船一直往下掉但掉不到地面，就绕起来了。", x, y, CW, INK);
        y = para("Δv：速度预算，单位 m/s。加速、减速、改方向、着陆都要从里面扣。", x, y, CW, INK);
        para("节点：计划在某个时刻做的变轨。放好后必须按 Enter 确认，不然飞船不会理它。", x, y, CW, INK);

        x = RX;
        y = CT;
        y = big("目录", x, y, INK);
        t("点一行跳过去", x + 40, CT + 1, INK2);
        int rows = MAX_SPREAD - 1;
        int rowH = Mth.clamp((CB - y - 26) / rows, 10, 14);
        for (int i = 0; i < rows; i++) {
            int sp = i + 2;
            int ry = y + i * rowH;
            boolean hov = in(mvx, mvy, x, ry, CW, rowH - 1);
            if (hov) g.fill(x, ry, x + CW, ry + rowH - 1, 0xFFE2D3A8);
            t(String.format(Locale.ROOT, "%02d", sp), x, ry, GOLD_D);
            t(TABS[sp - 1], x + 22, ry, INK);
            String pg = "P" + sp;
            g.drawString(font, pg, x + CW - font.width(pg), ry, INK2, false);
            g.fill(x + 18, ry + rowH - 2, x + CW, ry + rowH - 1, GRID);
            addHit(x, ry, CW, rowH - 1, 4, sp);
        }
        int fy = y + rows * rowH + 4;
        if (fy + 20 <= CB) {
            t("色标：蓝=轨道/正常  黄=预报/警告  红=危险", x, fy, INK2);
            t("[Enter] = 确认机动节点", x, fy + 11, INK2);
        }
    }

    // ── 2 轨道 ───────────────────────────────────────────────────────────
    private void pOrbit() {
        int x = LX, y = CT;
        y = big("轨道是怎么绕起来的", x, y, INK);
        y = para("把石头横着扔出去，它一边向前一边下落。速度够快时，地面也在往下弯，石头就一直落不到地上，变成绕圈。", x, y, CW, INK2);
        y += 3;
        y = bl("轨道是椭圆，天体在其中一个焦点上。", x, y, CW);
        y = bl("离天体近时飞得快，远时飞得慢。", x, y, CW);
        y = bl("半长轴 a 越大，绕一圈时间越长。", x, y, CW);
        y += 1;
        y = fx("v_c = √(μ/r)    逃逸 v_esc = 1.414 v_c", x, y);
        y = fx("周期 T = 2π√(a³/μ)", x, y);
        y += 2;
        y = para("μ 是天体引力常数，r 是到天体中心的距离。速度不到 v_c 会掉回来；刚好到 v_esc 就一去不回。", x, y, CW, INK);
        y += 2;
        t("参考（圆轨道 / 逃逸，km/s）", x, y, BP);
        y += 12;
        t("地球200km  7.79 / 11.0    月球100km  1.63 / 2.31", x, y, INK2);
        y += 11;
        t("火星200km  3.46 / 4.89    金星250km  7.18 / 10.15", x, y, INK2);

        x = RX;
        y = CT;
        int bw4 = (CW - 9) / 4;
        for (int i = 0; i < 4; i++) btn(BODY[i], x + i * (bw4 + 3), y, bw4, 15, orbitBody == i, 10, i);
        y += 19;
        double mu = MU[orbitBody];
        double r0 = RAD[orbitBody] + ALT[orbitBody];
        double vc = Math.sqrt(mu / r0);
        double vr = orbitX;
        boolean esc = vr >= 1.415;
        double e = esc ? vr * vr - 1 : Math.max(0, (1 - vr * vr) / (1 + vr * vr));
        double a = esc ? 0 : r0 / (1 + e);
        double rp = esc ? 0 : r0 * (1 - e) / (1 + e);
        int col = esc ? RED : (rp < RAD[orbitBody] + 15 ? OCH : BP);
        t(String.format(Locale.ROOT, "v = %.2f × v_c = %.2f km/s", vr, vr * vc), x, y, INK);
        y += 11;
        t(esc ? "逃逸 / 双曲线" : (rp < RAD[orbitBody] + 15 ? "速度不够，会撞上" : (Math.abs(vr - 1) < 0.02 ? "圆轨道" : "椭圆轨道（闭合）")), x, y, col);
        y += 14;
        int dh = Math.max(64, CB - y - 64);
        panel(x, y, CW, dh, 0xFFE8DAB2, EDGE);
        drawOrbitBox(x, y, CW, dh, orbitBody, orbitX, mu, r0, vc, e, a, rp, col, esc);
        y += dh + 4;
        int bw3 = (CW - 8) / 3;
        btn("圆轨道", x, y, bw3, 15, Math.abs(vr - 1) < 0.02, 11, 0);
        btn("椭圆", x + bw3 + 4, y, bw3, 15, Math.abs(vr - 0.72) < 0.02, 11, 1);
        btn("逃逸", x + 2 * (bw3 + 4), y, bw3, 15, vr > 1.414, 11, 2);
        y += 19;
        t("慢", x, y, INK2);
        tc("v_c", x + CW / 2, y, GRN);
        t("逃逸", x + CW - font.width("逃逸"), y, RED);
        y += 11;
        slider(100, x + 4, y, CW - 8, (orbitX - 0.35) / 1.20);
        y += 10;
        if (y + 9 <= CB) t("拖滑块改横向速度（0.35 ~ 1.55 倍 v_c）", x, y + 1, INK2);
    }

    private void drawOrbitBox(int x, int y, int w, int h, int body, double vr, double mu, double r0, double vc,
                              double e, double a, double rp, int col, boolean esc) {
        int cx = x + (int) (w * 0.44);
        int cy = y + h / 2;
        int R0 = (int) Math.min(h * 0.40, w * 0.27);
        int pr = Mth.clamp((int) (R0 * 0.18), 5, 15);
        disc(cx, cy, pr, BP_L);
        disc(cx - Math.max(1, pr / 3), cy - Math.max(1, pr / 3), Math.max(1, pr / 3), 0xFF88A8C6);
        String nm = BODY[body];
        t(nm, cx - font.width(nm) / 2, Math.min(y + h - 10, cy + pr + 2), INK2);
        if (!esc) {
            double k = R0 / r0;
            int rx = Math.max(3, (int) Math.round(a * k));
            int cxx = cx + (int) Math.round((r0 - a) * k);
            int ry = Math.max(2, (int) Math.round(a * Math.sqrt(Math.max(0, 1 - e * e)) * k));
            ring(cxx, cy, rx, ry, col);
            double n = Math.sqrt(mu / (a * a * a));
            double M = n * t * 0.20;
            double E = M;
            for (int k2 = 0; k2 < 6; k2++) E -= (E - e * Math.sin(E) - M) / (1 - e * Math.cos(E));
            int sx = cxx + (int) Math.round((Math.cos(E) - e) * rx);
            int sy = cy - (int) Math.round(Math.sin(E) * ry);
            disc(sx, sy, 2, OCH);
            t("近点 " + Math.max(0, Math.round(rp - RAD[body])) + " km", x + 4, y + h - 11, GRN);
        } else {
            double p = vr * vr * R0;
            int nmax = (int) Math.toDegrees(Math.acos(-1.0 / e) - 0.08);
            int maxR = (int) Math.min(w - (cx - x) - 3, h * 1.2);
            int prevx = 0, prevy = 0;
            boolean first = true;
            for (int deg = -nmax; deg <= nmax; deg += 2) {
                double nu = Math.toRadians(deg);
                double rr = p / (1 + e * Math.cos(nu));
                if (rr < 0 || rr > maxR) {
                    first = true;
                    continue;
                }
                int ax = cx + (int) Math.round(rr * Math.cos(nu));
                int ay = cy - (int) Math.round(rr * Math.sin(nu) * 0.62);
                if (ay < y + 2 || ay > y + h - 2) {
                    first = true;
                    continue;
                }
                if (!first) line(prevx, prevy, ax, ay, col);
                prevx = ax;
                prevy = ay;
                first = false;
            }
            t("逃逸，不再回来", x + 4, y + h - 11, RED);
        }
    }

    // ── 3 Δv 计算器 ──────────────────────────────────────────────────────
    private void pDv() {
        int x = LX, y = CT;
        y = big("Δv 是怎么算的", x, y, INK);
        y = para("Δv 就是速度预算，单位 m/s。加速、减速、转向、着陆都从预算里扣。", x, y, CW, INK2);
        y += 3;
        y = fx("Δv = Isp × g0 × ln(m0 / m1)    g0=9.81", x, y);
        y = fx("每秒耗流 dm/dt = F / (Isp × g0)", x, y);
        y = fx("点火时间 t = 推进剂质量 / 耗流", x, y);
        y += 3;
        y = para("Isp 比冲（秒）越大越省燃料。m0 是点火前总重，m1 是烧完后的重量。", x, y, CW, INK);
        y = para("空油箱也是重量。先把烧完的级抛掉，剩下的发动机推更轻的箭，就能多出 Δv。", x, y, CW, INK);
        y += 3;
        y = head("算一遍", x, y);
        y = para("Isp=300s，从 100t 烧到 60t：Δv = 300 × 9.81 × ln(1.667) ≈ 1503 m/s。", x, y, CW, INK2);
        y += 3;
        y = bl("右边可以切换级、燃料和加注量，Δv 会实时变。", x, y, CW);

        x = RX;
        y = CT;
        y = big("Δv 计算器（质子号·真空）", x, y, BP);
        int bw3 = (CW - 8) / 3;
        btn("一级 31t/683t", x, y, bw3, 15, dvStage == 0, 12, 0);
        btn("二级 12t/78t", x + bw3 + 4, y, bw3, 15, dvStage == 1, 12, 1);
        btn("返回器 7t/11t", x + 2 * (bw3 + 4), y, bw3, 15, dvStage == 2, 12, 2);
        y += 19;
        int hw = (CW - 4) / 2;
        btn("煤油 RP-1", x, y, hw, 15, !dvHydrolox, 13, 0);
        btn("氢氧（真空 ×1.3）", x + hw + 4, y, hw, 15, dvHydrolox, 14, 0);
        y += 21;
        double dv = dvOf(dvStage, dvFill, dvHydrolox);
        double bt = dvBurn(dvStage, dvFill, dvHydrolox);
        double upper = 0;
        for (int j = dvStage + 1; j < 3; j++) upper += DV_DRY[j] + DV_PROP[j];
        double m0 = DV_DRY[dvStage] + DV_PROP[dvStage] + upper;
        double m1 = m0 - DV_PROP[dvStage] * dvFill;
        double isp = DV_ISP[dvStage] * (dvHydrolox ? 1.30 : 1.0);
        double mdot = DV_THRUST[dvStage] / (isp * G0);
        panel(x, y, CW, 50, 0xFFE8DAB2, EDGE);
        t("这段能用的 Δv", x + 6, y + 4, INK2);
        tb(String.format(Locale.ROOT, "%.0f m/s  ≈  %.2f km/s", dv, dv / 1000), x + 6, y + 15, BP);
        t(String.format(Locale.ROOT, "点火 %.0f 秒 · 耗流 %.0f kg/s · 质量比 %.2f", bt, mdot, m0 / m1), x + 6, y + 27, INK2);
        t(String.format(Locale.ROOT, "m0 = %.1f t  →  m1 = %.1f t", m0 / 1000, m1 / 1000), x + 6, y + 37, INK2);
        y += 54;
        t(String.format(Locale.ROOT, "加注 %.0f%%（拖动滑块改变）", dvFill * 100), x, y, INK);
        y += 12;
        slider(101, x + 4, y, CW - 8, (dvFill - 0.15) / 0.85);
        y += 9;
        t("加注越少，Δv 降得越快（对数关系）", x, y, INK2);
        y += 15;
        double d1 = dvOf(0, 1, dvHydrolox), d2 = dvOf(1, 1, dvHydrolox), d3 = dvOf(2, 1, dvHydrolox);
        double tot = d1 + d2 + d3;
        t(String.format(Locale.ROOT, "满装（%s）：%.1f km/s", dvHydrolox ? "氢氧" : "煤油", tot / 1000), x, y, BP);
        y += 12;
        double[] ds = {d1, d2, d3};
        int[] cols = {BP, GRN, OCH};
        String[] nm = {"一级 ", "二级 ", "返回器 "};
        int bx = x;
        for (int i = 0; i < 3; i++) {
            int w = (int) Math.round(CW * ds[i] / tot);
            g.fill(bx, y, bx + w, y + 14, cols[i]);
            if (i == dvStage) frame(bx, y, w, 14, INK);
            String lb = nm[i] + (Math.round(ds[i] / 100.0) / 10.0) + "k";
            if (w > font.width(lb) + 6) t(lb, bx + 3, y + 3, WHITE);
            bx += w;
        }
        y += 19;
        y = bl("灰蓝=一级入轨  绿=二级转移  橙=返回器", x, y, CW);
        y = bl("换氢氧：真空比冲 ×1.30，整箭 Δv 多约 30%", x, y, CW);
        y = bl("数值为游戏平衡后的质子号，满装煤油约 31.1 km/s", x, y, CW);
    }

    private static double dvOf(int i, double fill, boolean hy) {
        double up = 0;
        for (int j = i + 1; j < 3; j++) up += DV_DRY[j] + DV_PROP[j];
        double m0 = DV_DRY[i] + DV_PROP[i] + up;
        double m1 = m0 - DV_PROP[i] * fill;
        return DV_ISP[i] * (hy ? 1.30 : 1.0) * G0 * Math.log(m0 / m1);
    }

    private static double dvBurn(int i, double fill, boolean hy) {
        double isp = DV_ISP[i] * (hy ? 1.30 : 1.0);
        return DV_PROP[i] * fill / (DV_THRUST[i] / (isp * G0));
    }

    // ── 4 Δv 预算 ────────────────────────────────────────────────────────
    private void pDvBudget() {
        int x = LX, y = CT;
        y = big("Δv 都花在哪", x, y, INK);
        y = head("一趟任务的主要开销", x, y);
        y = bl("起飞爬升：克服重力、空气阻力、转向", x, y, CW);
        y = bl("转移注入：飞向目标，通常最大一笔", x, y, CW);
        y = bl("中途修正：几十 m/s 的小调整", x, y, CW);
        y = bl("捕获、离轨、着陆：真空也要反推减速", x, y, CW);
        y = bl("返航：目标起飞或注入，再加地球再入余量", x, y, CW);
        y += 3;
        y = head("省 Δv 的三个办法", x, y);
        y = bl("尽早抛掉空级和富余箱级，减少死重", x, y, CW);
        y = bl("用氢氧提高真空比冲，上面级收益最大", x, y, CW);
        y = bl("别硬堆燃料：Δv 随质量比按对数涨，越加越不划算", x, y, CW);
        y += 3;
        y = bl("着陆和返回都要留余量；宁可多带一点，也别刚好烧干。", x, y, CW);

        x = RX;
        y = CT;
        y = big("满装分阶段 Δv（真空）", x, y, BP);
        y = fuelBars(x, y, false);
        y += 8;
        y = fuelBars(x, y, true);
        y += 8;
        y = head("分项数据", x, y);
        int c0 = x, c1 = x + 30, c2 = x + 84, c3 = x + 142, c4 = x + 198;
        t("级", c0, y, BP);
        t("干重", c1, y, BP);
        t("推进剂", c2, y, BP);
        t("真空Isp", c3, y, BP);
        t("满装Δv(煤/氢)", c4, y, BP);
        y += 11;
        String[][] rows = {
                {"一级", "30.6t", "683t", "531s", "9.3 / 12.1"},
                {"二级", "11.7t", "78t", "680s", "8.3 / 10.8"},
                {"返回器", "6.5t", "10.9t", "1800s", "13.5 / 17.6"}
        };
        for (String[] r : rows) {
            t(r[0], c0, y, INK);
            t(r[1], c1, y, INK2);
            t(r[2], c2, y, INK2);
            t(r[3], c3, y, INK2);
            t(r[4], c4, y, INK);
            y += 11;
        }
        y += 3;
        y = para("同样推力下，氢氧每秒少烧约 23% 推进剂（一级 5607 → 4313 kg/s），但烧得更久。", x, y, CW, INK2);
    }

    private int fuelBars(int x, int y, boolean hy) {
        double[] ds = {dvOf(0, 1, hy), dvOf(1, 1, hy), dvOf(2, 1, hy)};
        double tot = ds[0] + ds[1] + ds[2];
        String title = String.format(Locale.ROOT, "%s · 合计 %.1f km/s", hy ? "氢氧 Hydrolox" : "煤油 RP-1", tot / 1000);
        t(title, x, y, hy ? GRN : BP);
        y += 11;
        int[] cols = {BP, hy ? GRN : 0xFF5F7048, OCH};
        String[] nm = {"一级", "二级", "返回器"};
        int bx = x;
        for (int i = 0; i < 3; i++) {
            int w = (int) Math.round(CW * ds[i] / tot);
            g.fill(bx, y, bx + w, y + 14, cols[i]);
            g.fill(bx, y, bx + w, y + 2, 0x30FFFFFF);
            String lb = nm[i] + " " + (Math.round(ds[i] / 100.0) / 10.0) + "k";
            if (w > font.width(lb) + 6) t(lb, bx + 3, y + 3, WHITE);
            bx += w;
        }
        return y + 19;
    }

    // ── 5 全流程 ─────────────────────────────────────────────────────────
    private static final String[] FLOW = {
            "起飞爬升|全推力、压速度、倾斜转弯",
            "入轨 200km|约 7.8 km/s 进圆轨道",
            "转移注入|等窗口，上面级点火加速",
            "中途修正|小 Δv 修近点或落点",
            "捕获进轨|有大气可气动捕获，真空反推",
            "离轨与再入|减速落下，转目标维度实体",
            "返航地球|注入返回，地球再入伞降"
    };

    private void pFlow() {
        int x = LX, y = CT;
        y = big("从地面到外星要走哪几步", x, y, INK);
        for (String s : FLOW) {
            String[] kv = s.split("\\|");
            y = bl(kv[1], x, y, CW, INK2, kv[0]);
            y += 1;
        }
        y += 5;
        y = head("虚空和实体的分工", x, y);
        y = para("深空和转移在虚空按真实轨道走，可时间加速。到目标附近切实体下降：月球/火星 1000m，金星 250m，地球 45km。", x, y, CW, INK);
        y += 2;
        y = para("地球上 20km 以上进虚空，两型火箭一样。", x, y, CW, INK2);

        x = RX;
        y = CT;
        y = big("任务剖面（循环播放）", x, y, BP);
        int dh = Math.max(70, CB - y - 44);
        panel(x, y, CW, dh, 0xFF0A1526, 0xFF28466E);
        int step = (int) ((t / 2.0) % 7);
        drawFlowBox(x, y, CW, dh, step);
        y += dh + 5;
        String[] names = new String[7];
        for (int i = 0; i < 7; i++) names[i] = FLOW[i].split("\\|")[0];
        t("当前第 " + (step + 1) + " 步：" + names[step], x, y, BP);
        y += 11;
        if (y + 9 <= CB) t("程序会先算够不够 Δv，不够就不点火。", x, y, INK2);
    }

    private void drawFlowBox(int x, int y, int w, int h, int step) {
        int ex = x + (int) (w * 0.17), mx = x + (int) (w * 0.83), cy = y + h / 2 + 2;
        int er = Math.min(18, Math.max(9, h / 6));
        int mr = Math.max(6, er / 2);
        disc(ex, cy, er, BP_L);
        disc(ex - er / 3, cy - er / 3, Math.max(2, er / 3), 0xFF7C9CBC);
        tc("地球", ex, Math.min(y + h - 10, cy + er + 3), 0xFF9FB4CC);
        disc(mx, cy, mr, OCH);
        disc(mx - mr / 3, cy - mr / 3, Math.max(1, mr / 3), GOLD);
        tc("目标", mx, Math.min(y + h - 10, cy + mr + 3), 0xFFC8B48E);
        ring(ex, cy, (int) (er * 1.55), er, BP_L);
        ring(mx, cy, (int) (mr * 2.4), (int) (mr * 1.5), BP_L);
        int ax0 = ex + (int) (er * 1.55), ax1 = mx - (int) (mr * 2.4);
        int peak = (int) (h * 0.32);
        int prevx = -1, prevy = -1;
        for (int i = 0; i <= 40; i++) {
            double u = i / 40.0;
            int ax = ax0 + (int) ((ax1 - ax0) * u);
            int ay = arcY(cy, u, peak);
            if (prevx >= 0) line(prevx, prevy, ax, ay, OCH);
            prevx = ax;
            prevy = ay;
        }
        int sx, sy;
        if (step == 0) {
            sx = ex + 5 + (int) ((t % 2.0) * 3);
            sy = cy - 6 - (int) ((t % 2.0) * peak * 0.8);
        } else if (step == 1) {
            double a = t * 2.2;
            sx = ex + (int) (Math.cos(a) * er * 1.55);
            sy = cy - (int) (Math.sin(a) * er);
        } else if (step <= 4) {
            double u = step == 2 ? ((t % 2.0) / 2.0 * 0.8) : (step == 3 ? 0.45 : 0.78);
            sx = ax0 + (int) ((ax1 - ax0) * u);
            sy = arcY(cy, u, peak);
        } else if (step == 5) {
            sx = ax1 + (int) ((t % 2.0) * (w * 0.08));
            sy = cy + 6 + (int) ((t % 2.0) * (h * 0.2));
        } else {
            double u = 0.8 - (t % 2.0) / 2.0 * 0.7;
            sx = ax0 + (int) ((ax1 - ax0) * u);
            sy = arcY(cy, u, peak) - 4;
        }
        sx = Mth.clamp(sx, x + 3, x + w - 4);
        sy = Mth.clamp(sy, y + 3, y + h - 4);
        disc(sx, sy, 2, RED);
        if (step == 0 || step == 2 || step == 5) disc(sx, sy + 4, 1, GOLD);
    }

    private int arcY(int cy, double u, int peak) {
        return cy - (int) (Math.sin(u * Math.PI) * peak * (0.65 + 0.35 * u));
    }

    // ── 6 窗口 ───────────────────────────────────────────────────────────
    private void pWindow() {
        int x = LX, y = CT;
        y = big("霍曼转移和发射窗口", x, y, INK);
        y = para("从 A 去 B 省 Δv 的办法是走半个大椭圆：A 处加速进椭圆，另一头加/减速贴上 B 的圆轨道。", x, y, CW, INK2);
        y += 3;
        y = fx("a = (r1 + r2) / 2", x, y);
        y = fx("v_p = √(μ(2/r1 − 1/a))   v_a = √(μ(2/r2 − 1/a))", x, y);
        y = fx("Δv1 = v_p − v1     Δv2 = v2 − v_a", x, y);
        y = fx("飞行时间 t = π√(a³/μ)（半个周期）", x, y);
        y += 4;
        int cw6 = CW / 6;
        String[] hd = {"目标", "Δv1", "Δv2", "合计", "飞行", "相位"};
        for (int i = 0; i < 6; i++) t(hd[i], x + i * cw6, y, BP);
        y += 11;
        g.fill(x, y, x + CW, y + 1, GRID);
        y += 2;
        String[][] rows = {
                {"火星", "+2.94", "+2.66", "5.60", "259天", "领先44°"},
                {"金星", "-2.50", "-2.71", "5.21", "146天", "落后54°"}
        };
        for (String[] r : rows) {
            for (int i = 0; i < 6; i++) t(r[i], x + i * cw6, y, INK2);
            y += 11;
        }
        y += 6;
        y = head("为什么会有窗口", x, y);
        y = para("内圈跑得快，外圈跑得慢。要让飞船到达时目标正好在那个位置，出发时目标得提前一个角度（相位角）。错过了就得等会合周期。", x, y, CW, INK);
        y += 2;
        y = fx("理想相位 ≈ 180° − 360° × t / T目标", x, y);
        y = fx("会合周期 T会 = 1 / |1/T1 − 1/T2|", x, y);

        x = RX;
        y = CT;
        y = big("窗口偏差与等待时间", x, y, BP);
        int bw3 = (CW - 8) / 3;
        btn("火星 259天", x, y, bw3, 15, winTarget == 0, 15, 0);
        btn("金星 146天", x + bw3 + 4, y, bw3, 15, winTarget == 1, 15, 1);
        btn("对齐窗口", x + 2 * (bw3 + 4), y, bw3, 15, false, 16, 0);
        y += 19;
        int dh = Math.max(70, CB - y - 62);
        panel(x, y, CW, dh, 0xFFE8DAB2, EDGE);
        drawWindowBox(x, y, CW, dh);
        y += dh + 5;
        boolean open = Math.abs(winErr) < 7;
        t(open ? "窗口正好，可以出发" : String.format(Locale.ROOT, "偏差 %.0f°，还要等约 %.0f 天", winErr,
                Math.abs(winErr) / 360.0 * (winTarget == 0 ? W_SYN[0] : W_SYN[1])), x, y, open ? GRN : RED);
        y += 11;
        t(String.format(Locale.ROOT, "%s：Δv1 %+.2f  Δv2 %+.2f  合计 %.2f km/s", WN[winTarget], W_DV1[winTarget], W_DV2[winTarget],
                Math.abs(W_DV1[winTarget]) + Math.abs(W_DV2[winTarget])), x, y, INK);
        y += 11;
        t(String.format(Locale.ROOT, "飞行 %.0f 天 · 会合 %.0f 天 · 理想 %.0f° · 当前 %.0f°", W_DAYS[winTarget], W_SYN[winTarget],
                W_PH[winTarget], W_PH[winTarget] + winErr), x, y, INK2);
        y += 15;
        t("早 -90°", x, y, INK2);
        tc("0 窗口", x + CW / 2, y, GRN);
        t("晚 +90°", x + CW - font.width("晚 +90°"), y, INK2);
        y += 15;
        slider(102, x + 4, y, CW - 8, (winErr + 90) / 180.0);
        y += 10;
        if (y + 9 <= CB) t("拖滑条看要等多久；绿圈是理想位置", x, y + 1, INK2);
    }

    private void drawWindowBox(int x, int y, int w, int h) {
        int cx = x + w / 2, cy = y + h / 2;
        int r1 = winTarget == 0 ? Math.min((int) (h * 0.25), (int) (w * 0.16)) : Math.min((int) (h * 0.36), (int) (w * 0.22));
        int r2 = winTarget == 0 ? (int) (r1 * 1.85) : (int) (r1 * 0.62);
        int maxR = h / 2 - 10;
        if (Math.max(r1, r2) > maxR) {
            double k = maxR / (double) Math.max(r1, r2);
            r1 = Math.max(9, (int) (r1 * k));
            r2 = Math.max(6, (int) (r2 * k));
        }
        disc(cx, cy, 6, GOLD);
        disc(cx - 2, cy - 2, 2, 0xFFE6D6A6);
        ring(cx, cy, r1, r1, BP_L);
        ring(cx, cy, r2, r2, OCH);
        double a1 = 0.7 + t * 0.10;
        double a2 = a1 + Math.toRadians(W_PH[winTarget] + winErr);
        int ex = cx + (int) Math.round(Math.cos(a1) * r1), ey = cy - (int) Math.round(Math.sin(a1) * r1);
        int tx = cx + (int) Math.round(Math.cos(a2) * r2), ty = cy - (int) Math.round(Math.sin(a2) * r2);
        disc(ex, ey, 3, BP_L);
        disc(tx, ty, 3, OCH);
        double ia = a1 + Math.toRadians(W_PH[winTarget]);
        int ix = cx + (int) Math.round(Math.cos(ia) * r2), iy = cy - (int) Math.round(Math.sin(ia) * r2);
        ring(ix, iy, 4, 4, GRN);
        int rxx = (r1 + r2) / 2;
        int ox1 = cx + r1 - rxx;
        int ryy = (int) Math.sqrt(Math.max(4, rxx * rxx - Math.pow((r1 - r2) / 2.0, 2)));
        ryy = Math.min(ryy, h / 2 - 2);
        ring(ox1, cy, rxx, ryy, OCH);
        double u = (t * 0.16) % 1.0;
        int sx = cx + r1 + (int) ((r2 - r1) * u);
        int sy = cy - (int) (Math.sin(u * Math.PI) * ryy * 0.35);
        disc(sx, sy, 2, RED);
        t("地球", cx + r1 - font.width("地球") / 2, Math.min(y + h - 10, cy + r1 + 3), 0xFF7C9AB0);
    }

    // ── 7 质子号 ─────────────────────────────────────────────────────────
    private void pProton() {
        int x = LX, y = CT;
        y = big("质子号（三级，行星际）", x, y, INK);
        y = para("现在的主力行星际火箭，月球、火星、金星往返都靠它。只能装 HV 级电脑，有对接口和太阳能板；发射台塔身第 2 层用 HV 通用口加注/充电。", x, y, CW, INK2);
        y += 4;
        int c0 = x, c1 = x + 32, c2 = x + 82, c3 = x + 132, c4 = x + 184;
        t("级", c0, y, BP);
        t("干重", c1, y, BP);
        t("推进剂", c2, y, BP);
        t("真空Isp", c3, y, BP);
        t("满装Δv", c4, y, BP);
        y += 11;
        g.fill(x, y, x + CW, y + 1, GRID);
        y += 2;
        String[][] rows = {
                {"一级", "30.6t", "683t", "531s", "9.3 km/s"},
                {"二级", "11.7t", "78t", "680s", "8.3 km/s"},
                {"返回器", "6.5t", "10.9t", "1800s", "13.5 km/s"}
        };
        for (String[] r : rows) {
            t(r[0], c0, y, INK);
            t(r[1], c1, y, INK2);
            t(r[2], c2, y, INK2);
            t(r[3], c3, y, INK2);
            t(r[4], c4, y, INK);
            y += 11;
        }
        y += 6;
        y = bl("满装：煤油约 31.1 km/s，氢氧约 40.4 km/s", x, y, CW);
        y = bl("一级入轨；二级只做行星际转移注入，到转移滑行就抛", x, y, CW);
        y = bl("三级负责捕获、离轨、着陆，以及把返回舱送回地球", x, y, CW);
        y = bl("三级到地球 115km 附近抛掉，返回舱单独再入开伞", x, y, CW);
        y = bl("氢氧富余多，按任务角色尽早抛掉富余箱级减重", x, y, CW);
        y = bl("手动可抛三级成荷载段；二级必须抛，不能带去目标星球", x, y, CW);
        y = bl("G 对接/解除，T 交换燃料电量；在轨返航直达再入", x, y, CW);
        y = bl("结构：箭体 268 + 发射场 102 = 370 格；缺格不成型", x, y, CW);

        x = RX;
        y = CT;
        y = big("质子号 · 逐层剖面（上）", x, y, BP);
        protonLayerPanel(x, y + 1, CW, CB - (y + 1), 26, 13, "质子号剖面（上）L26→L14 · 每层 4×4 俯视");
    }

    // ── 8 质子号（续）：台板详图 + 剖面（下）────────────────────────────
    private void pProton2() {
        int x = LX, y = CT;
        y = big("质子号 · 发射场（俯视）", x, y, BP);
        protonPadPanel(x, y + 1, CW, CB - (y + 1));

        x = RX;
        y = CT;
        y = big("质子号 · 逐层剖面（下）", x, y, BP);
        protonLayerPanel(x, y + 1, CW, CB - (y + 1), 13, 14, "质子号剖面（下）L13→L0 · 每层 4×4 俯视");
    }

    // ── 9 质子号（续）：方块图例 + 完整 ID ────────────────────────────────
    private void pProton3() {
        int x = LX, y = CT;
        y = big("质子号 · 方块图例", x, y, BP);
        protonLegendPanel(x, y + 1, CW, CB - (y + 1));

        x = RX;
        y = CT;
        y = big("质子号 · 完整方块 ID", x, y, BP);
        protonIdPanel(x, y + 1, CW, CB - (y + 1));
    }

    // ── 10 登月火箭 ──────────────────────────────────────────────────────
    private void pLunar() {
        int x = LX, y = CT;
        y = big("登月火箭（地月专精）", x, y, INK);
        y = para("土星五号级的三级载人火箭，专跑地月往返，只能装 LV 级电脑。带逃逸塔，抛一级后可按 L 展开着陆腿。", x, y, CW, INK2);
        y += 4;
        int c0 = x, c1 = x + 32, c2 = x + 78, c3 = x + 130, c4 = x + 178;
        t("级", c0, y, BP);
        t("干重", c1, y, BP);
        t("推进剂", c2, y, BP);
        t("真空Isp", c3, y, BP);
        t("满装Δv", c4, y, BP);
        y += 11;
        g.fill(x, y, x + CW, y + 1, GRID);
        y += 2;
        String[][] rows = {
                {"一级", "137t", "2150t", "552/638s", "≈11.8"},
                {"二级", "40t", "170t", "500s", "≈5.7"},
                {"返回舱", "16t", "0.9t", "620s", "≈0.3"}
        };
        for (String[] r : rows) {
            t(r[0], c0, y, INK);
            t(r[1], c1, y, INK2);
            t(r[2], c2, y, INK2);
            t(r[3], c3, y, INK2);
            t(r[4], c4, y, INK);
            y += 11;
        }
        y += 6;
        y = bl("一级：起飞 → 200km 入轨 → 地月注入", x, y, CW);
        y = bl("二级：环月捕获 0.82 + 下降 2.02 + 月面起飞 1.78 + 返回地球 1.03 ≈ 5.7 km/s", x, y, CW);
        y = bl("返回舱：末段修正约 0.3 km/s，2km 以下自动开伞", x, y, CW);
        y = bl("整箭满装 ≈ 17.85 km/s；地月往返需求 ≈ 17.69 km/s", x, y, CW);
        y = bl("余量很紧：别乱飞、别浪费，回不来只能读档", x, y, CW, RED, "注意：");
        y = bl("手动分级：一级 ↔ 二级、二级 ↔ 驾驶舱（程序中也能用）", x, y, CW);
        y = bl("落月要展开着陆腿；没展开落地会倾倒", x, y, CW);

        x = RX;
        y = CT;
        y = big("登月火箭 · 逐层剖面（上）", x, y, BP);
        lunarLayerPanel(x, y + 1, CW, CB - (y + 1), 0, 8, false, "登月剖面（上）y=+2→-5 · 前缀 unbound:lunar_");
    }

    // ── 11 登月火箭（续）：剖面（下）+ 台板 + 全名表 ─────────────────────
    private void pLunar2() {
        int x = LX, y = CT;
        y = big("登月火箭 · 逐层剖面（下）", x, y, BP);
        lunarLayerPanel(x, y + 1, CW, CB - (y + 1), 8, 6, true, "登月剖面（下）y=-6→-11 + 台板 · 前缀 unbound:lunar_");

        x = RX;
        y = CT;
        y = big("登月火箭 · 方块全名表", x, y, BP);
        lunarIdPanel(x, y + 1, CW, CB - (y + 1));
    }

    // ── 12 火箭模块安装 ──────────────────────────────────────────────────
    private void pRocketModules() {
        int x = LX, y = CT;
        y = big("火箭模块怎么装", x, y, INK);
        y = para("UNBOUND 原版火箭模块装在火箭本体方块上；质子号/登月火箭的核心就是原版 RocketBlock。", x, y, CW, INK2);
        y += 3;
        y = head("安装与卸下", x, y);
        y = bl("手持模块对火箭方块右键：原版会提示模块该装在哪。", x, y, CW);
        y = bl("没对准接口时：「这里没有接口：空闲接口会在船体上闪烁」，箭体会闪烁标出接口，对闪光处再右键。", x, y, CW);
        y = bl("对准后：「已装上 <模块名>」。", x, y, CW);
        y = bl("卸下：潜行（Shift）+ 空手右键接口 →「模块已卸下」。", x, y, CW);
        y = bl("接口被占：「这个接口已被占用。潜行点击可卸下模块」。", x, y, CW);
        y = bl("装错型号：原版提示「<模块>只能装在火箭上」，模块留在背包。", x, y, CW);

        x = RX;
        y = CT;
        y = big("原版提示与槽位", x, y, INK);
        y = head("游戏中会看到的原版提示", x, y);
        y = bl("这里没有接口：空闲接口会在船体上闪烁", x, y, CW);
        y = bl("已装上 <模块名> / 模块已卸下", x, y, CW);
        y = bl("模块接口。模块要装在火箭本身上：点击箭体上的插座", x, y, CW);
        y = bl("这个接口已被占用。潜行点击可卸下模块", x, y, CW);
        y = bl("<模块>只能装在火箭上", x, y, CW);
        y += 2;
        y = head("槽位与配置", x, y);
        y = bl("槽位数：登月火箭 2 个；质子号（行星际型）3 个；重型 4；深空 6。", x, y, CW);
        y = bl("首飞先装着陆缓冲器 + 返回级：没有着陆缓冲器，只有空油箱舱室落地。", x, y, CW);
        y = bl("自动驾驶电脑：质子号只认 HV 级；登月火箭可用 LV 级。", x, y, CW);
    }

    // ── 13 火箭模块清单 ──────────────────────────────────────────────────
    private void pModuleList() {
        int x = LX, y = CT;
        y = big("火箭模块清单（上）", x, y, INK);
        y = para("全部为 UNBOUND 原版模块；括号里是物品 ID 的后缀。", x, y, CW, INK2);
        y += 3;
        y = bl("着陆缓冲器 landing_gear：整箭一起着陆；没有它各级烧毁，只有空油箱舱室落地。", x, y, CW);
        y = bl("返回级 return_stage：没有发射台的空地也能起飞。", x, y, CW);
        y = bl("附加储箱 extra_tank：燃料增至 1.5 倍。", x, y, CW);
        y = bl("推进级 booster_pack：每次航程省 20% 燃料（可叠）。", x, y, CW);
        y = bl("电池组 battery_pack：多 2 个电池槽。", x, y, CW);
        y = bl("太阳能阵列 solar_array：日照下每 30 秒充一块电池。", x, y, CW);

        x = RX;
        y = CT;
        y = big("火箭模块清单（下）", x, y, INK);
        y += 17;
        y = bl("生命维持 life_support：有电时着陆火箭周围 8 格有空气。", x, y, CW);
        y = bl("货舱 cargo_bay：9 格货舱。", x, y, CW);
        y = bl("乘客座椅 passenger_seat：多载 1 名乘客。", x, y, CW);
        y = bl("地表扫描仪 surface_scanner：着陆后指向最近聚落。", x, y, CW);
        y = bl("自动驾驶电脑 autopilot_computer（LV）/ autopilot_computer_hv（HV）。", x, y, CW);
        y += 4;
        y = bl("模块装在火箭本体接口上；成型后的质子号/登月火箭核心即原版火箭方块，右键即可安装。", x, y, CW);
    }

    // ── 14 燃料 ──────────────────────────────────────────────────────────
    private void pFuel() {
        int x = LX, y = CT;
        y = big("煤油和氢氧的区别", x, y, INK);
        y = para("两种燃料都能加进同一枚火箭。煤油密度大；氢氧轻，真空里更省。", x, y, CW, INK2);
        y += 4;
        panel(x, y, CW, 46, 0xFFE8DAB2, BP_L);
        tb("煤油 RP-1（unbound:rocket_fuel）", x + 5, y + 4, INK);
        y += 17;
        y = para("1 桶 = 1000mB = 1 个燃料槽。海平面和真空都按原值，没有加成。", x, y, CW, INK2);
        y += 9;
        panel(x, y, CW, 46, 0xFFE8DAB2, GRN);
        tb("氢氧 Hydrolox（kubejs:hydrolox）", x + 5, y + 4, GRN);
        y += 17;
        y = para("真空比冲 ×1.30，海平面不加成。同一枚质子号 31.1 → 40.4 km/s。", x, y, CW, INK);
        y += 9;
        y = head("加注和携带", x, y);
        y = bl("地面火箭核心有燃料槽（1 槽 1000mB），少装 1 槽少 1/槽数 Δv", x, y, CW);
        y = bl("灌装机给加注器装燃料（容量 30B）", x, y, CW);
        y = bl("飞行中 EVA 拿加注器，靠近火箭面向箭体右键", x, y, CW);
        y = bl("电脑按实际加注量算 Δv，不够会红字拦截", x, y, CW);

        x = RX;
        y = CT;
        y = big("同一枚质子号，两种燃料", x, y, BP);
        int barMax = Math.max(80, CW - 96);
        for (int i = 0; i < 2; i++) {
            boolean hy = i == 1;
            String lb = hy ? "氢氧" : "煤油";
            double v = hy ? 40.4 : 31.1;
            t(lb, x, y, INK);
            int bw = (int) Math.round(barMax * v / 40.4);
            g.fill(x + 34, y + 1, x + 34 + bw, y + 11, hy ? GRN : BP);
            t(String.format(Locale.ROOT, "%.1f km/s", v), x + 40 + bw, y + 1, hy ? GRN : INK2);
            y += 17;
        }
        y += 2;
        y = head("分阶段（满装，真空）", x, y);
        double[] k = {9.3, 8.3, 13.5}, h2 = {12.1, 10.8, 17.6};
        for (int i = 0; i < 3; i++) {
            t(DV_NM[i], x, y, INK2);
            int bwr = (int) (barMax * 0.55);
            g.fill(x + 34, y + 1, x + 34 + (int) (bwr * k[i] / 17.6), y + 5, BP);
            g.fill(x + 34, y + 7, x + 34 + (int) (bwr * h2[i] / 17.6), y + 11, GRN);
            t(String.format(Locale.ROOT, "%.1f / %.1f km/s", k[i], h2[i]), x + 40 + bwr, y + 1, INK2);
            y += 18;
        }
        y += 2;
        y = para("同样推力下，氢氧每秒少烧约 23% 推进剂（一级 5607 → 4313 kg/s），但烧得更久。", x, y, CW, INK2);
        y += 3;
        y = head("要点", x, y);
        y = bl("燃料越满，Δv 涨得越慢（对数关系）", x, y, CW);
        y = bl("想飞更远：升比冲、抛空级，比多塞燃料有用", x, y, CW);
        y = bl("氢氧来源：高级电解分离器 + 化学反应釜", x, y, CW);
    }

    // ── 10 手操 HUD ──────────────────────────────────────────────────────
    private void pManualHud() {
        int x = LX, y = CT;
        y = big("手操 HUD 各块看什么", x, y, INK);
        y = para("点左边 1~8 号圆点，或点右页按钮，下面会解释它。", x, y, CW, INK2);
        y += 4;
        int dh = Math.max(84, CB - y - 46);
        drawManualHudBox(x, y, CW, dh);
        for (int i = 0; i < 8; i++) {
            addHit(hudPts[i][0] - 8, hudPts[i][1] - 8, 17, 17, 17, i);
        }
        y += dh + 5;
        int hiL = Mth.clamp(hudHot, 1, 8) - 1;
        t("热点 " + (hiL + 1) + "：" + HOT_T[hiL], x, y, BP);
        y += 11;
        y = para(HOT_D[hiL], x, y, CW, INK);

        x = RX;
        y = CT;
        y = big("8 个热点", x, y, BP);
        y = para("点这里切换：", x, y, CW, INK2);
        y += 2;
        int bw = (CW - 9) / 4;
        for (int i = 0; i < 8; i++) {
            int col = i % 4, row = i / 4;
            String lb = HOT_CHIP[i];
            btn(lb, x + col * (bw + 3), y + row * 19, bw, 16, hudHot == i + 1, 17, i);
        }
        y += 42;
        int hi = Mth.clamp(hudHot, 1, 8) - 1;
        y = head((hi + 1) + "  " + HOT_T[hi], x, y);
        y = para(HOT_D[hi], x, y, CW, INK);
        y += 5;
        y = head("颜色含义", x, y);
        y = bl("绿 = 正常；琥珀 = 节点或警告；红 = 危险 / 撞击", x, y, CW);
        y = bl("蓝 = 当前轨道 / 可操作", x, y, CW);
        y += 4;
        y = head("提示", x, y);
        y = bl("N 键切换速度参考：地面（SURF）或轨道（ORB）", x, y, CW);
        y = bl("EVA 时自动切回原版 MC HUD，火箭操作键暂停", x, y, CW);
    }

    private void drawManualHudBox(int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, 0xFF10161D);
        frame(x, y, w, h, 0xFF3C4A58);
        g.fill(x + 3, y + 3, x + w - 3, y + 15, 0xFF0C1118);
        frame(x + 3, y + 3, w - 6, 12, 0xFF42566A);
        t("火箭电脑 / 模式", x + 6, y + 5, 0xFF9AA7B8);
        int colW = Math.max(46, (int) (w * 0.24));
        int bodyY = y + 18, bodyB = y + h - 3;
        g.fill(x + 3, bodyY, x + 3 + colW, bodyB, 0xFF0C1118);
        frame(x + 3, bodyY, colW, bodyB - bodyY, 0xFF33414F);
        t("Δv", x + 6, bodyY + 2, 0xFFB58A3C);
        int cardH = Math.max(14, (bodyB - bodyY - 16) / 3 - 2);
        String[] dvS = {"9.3k", "8.3k", "13.5k"};
        for (int i = 0; i < 3; i++) {
            int sy = bodyY + 13 + i * (cardH + 2);
            frame(x + 5, sy, colW - 4, cardH, 0xFF33414F);
            t("第" + (i + 1) + "级", x + 7, sy + 1, 0xFFD6E2F0);
            if (cardH >= 28) {
                g.fill(x + 7, sy + 11, x + colW - 9, sy + 13, 0xFF6F8A4A);
                t(dvS[i], x + 7, sy + 16, 0xFF8FAF7A);
            } else if (cardH >= 18) {
                t(dvS[i], x + 7, sy + 11, 0xFF8FAF7A);
            }
        }
        int thX = x + colW + 9;
        frame(thX, bodyY + 2, 6, bodyB - bodyY - 6, 0xFF33414F);
        g.fill(thX + 2, bodyY + (int) ((bodyB - bodyY) * 0.35), thX + 4, bodyB - 5, 0xFF6F8A4A);
        int ncx = x + (int) (w * 0.45), ncy = y + (int) (h * 0.42);
        int nr = Math.max(12, Math.min(20, h / 6));
        disc(ncx, ncy, nr, 0xFF456A92);
        for (int yy = 0; yy <= nr; yy++) {
            int ww = (int) Math.sqrt(Math.max(0, nr * nr - yy * yy));
            g.fill(ncx - ww, ncy + yy, ncx + ww + 1, ncy + yy + 1, 0xFF9C7B4E);
        }
        g.fill(ncx - nr + 2, ncy, ncx + nr - 1, ncy + 1, 0xFFF2F5F8);
        ring(ncx, ncy, nr, nr, 0xFFD6E2F0);
        String sv = "1.63";
        g.drawString(font, sv, ncx - font.width(sv) / 2, ncy - nr - 11, 0xFF8FAF7A, false);
        int rx0 = x + (int) (w * 0.64), rw = x + w - 3 - rx0;
        g.fill(rx0, bodyY, x + w - 3, bodyB, 0xFF0C1118);
        frame(rx0, bodyY, rw, bodyB - bodyY, 0xFF33414F);
        t("T+ 00:04:12", rx0 + 3, bodyY + 3, 0xFFF2F5F8);
        int ocx = rx0 + rw / 2, ocy = bodyY + (int) ((bodyB - bodyY) * 0.42);
        int orx = Math.max(12, (int) (rw * 0.34)), ory = Math.max(6, (int) ((bodyB - bodyY) * 0.13));
        ring(ocx, ocy, orx, ory, 0xFF6F8A4A);
        disc(ocx, ocy, Math.max(3, ory / 4), 0xFF4A6E96);
        disc(ocx + orx - 2, ocy, 2, 0xFFB58A3C);
        int nlY = bodyY + (int) ((bodyB - bodyY) * 0.68);
        g.fill(rx0 + 4, nlY, rx0 + rw - 4, nlY + 10, 0xFF131C25);
        frame(rx0 + 4, nlY, rw - 8, 10, 0xFF33414F);
        String ns = "T-02:10 节点850";
        if (font.width(ns) > rw - 12) ns = "T-02:10 节点";
        t(ns, rx0 + 6, nlY + 1, 0xFFB58A3C);
        int mY = bodyY + (int) ((bodyB - bodyY) * 0.84);
        g.fill(rx0 + 4, mY, rx0 + 34, mY + 11, 0xFF15281C);
        frame(rx0 + 4, mY, 30, 11, 0xFF6F8A4A);
        t("手动", rx0 + 7, mY + 1, 0xFF8FAF7A);
        if (rw > 70) t("e 0.00", rx0 + 40, mY + 1, 0xFF7D8C9C);
        hudPts[0][0] = x + 5 + (colW - 4) / 2;
        hudPts[0][1] = bodyY + 13 + cardH / 2;
        hudPts[1][0] = thX + 3;
        hudPts[1][1] = bodyY + (bodyB - bodyY) / 2;
        hudPts[2][0] = ncx;
        hudPts[2][1] = ncy;
        hudPts[3][0] = rx0 + rw - 12;
        hudPts[3][1] = bodyY + 8;
        hudPts[4][0] = ocx;
        hudPts[4][1] = ocy;
        hudPts[5][0] = ncx;
        hudPts[5][1] = bodyB - 9;
        hudPts[6][0] = rx0 + rw / 2;
        hudPts[6][1] = nlY + 5;
        hudPts[7][0] = rx0 + 19;
        hudPts[7][1] = mY + 5;
        for (int i = 0; i < 8; i++) {
            int px = hudPts[i][0], py = hudPts[i][1];
            boolean on = hudHot == i + 1;
            disc(px, py, on ? 5 : 4, on ? 0xFFB58A3C : BP);
            ring(px, py, 6, 6, WHITE);
            String num = String.valueOf(i + 1);
            g.drawString(font, num, px - font.width(num) / 2, py - 4, WHITE, false);
        }
    }

    // ── 11 手操按键 ──────────────────────────────────────────────────────
    private void pManualKeys() {
        int x = LX, y = CT;
        y = big("手操按键：飞行控制", x, y, INK);
        String[][] keys = {
                {"W / S", "低头 / 抬头（俯仰）"},
                {"A / D", "左 / 右偏航"},
                {"Z / X", "油门 加 / 减"},
                {"空格", "分级：抛掉当前级"},
                {"C", "自动驾驶 AP 开关"},
                {"L", "展开着陆腿"},
                {"P", "返回舱开伞（一次）"},
                {"H", "紧急逃逸（手操 + 逃逸塔在位）"},
                {"G", "对接 / 解除对接"},
                {"T", "对接后交换燃料电量"},
                {". / ,", "时间加速 升 / 降档"},
                {"N", "切换速度参考（地面 / 轨道）"}
        };
        for (String[] kv : keys) {
            t(kv[0], x, y, BP);
            t(kv[1], x + 62, y, INK2);
            y += 12;
        }
        y += 4;
        y = para("虚空中 WASD 控火箭姿态，鼠标控制镜头，R 回正。", x, y, CW, INK2);
        y = para("大气里抬头太猛会失速；真空里先转到方向再点火，歪着烧只是浪费 Δv。", x, y, CW, INK2);

        x = RX;
        y = CT;
        y = big("系统按键与手操要点", x, y, INK);
        String[][] sys = {
                {"M", "开 / 关星图"},
                {"F5", "切换视角"},
                {"Shift ×2", "太空 / 外星 EVA 离舱"},
                {"T 或 /", "虚空开聊天 / 指令"},
                {"Esc", "关闭界面"},
                {"鼠标", "在星图里旋转 / 缩放"}
        };
        for (String[] kv : sys) {
            t(kv[0], x, y, BP);
            t(kv[1], x + 62, y, INK2);
            y += 12;
        }
        y += 6;
        y = head("手操注意", x, y);
        y = bl("起飞：按 Z 把油门推满，跟住导航球中心的顺行方向", x, y, CW);
        y = bl("大气层里留意温度条，别一直满油门硬顶", x, y, CW);
        y = bl("着陆：先把垂直速度减下来，按 L 展腿，再慢慢落下", x, y, CW);
        y = bl("手操没有程序保护，撞地就是撞地，拿不准先存档", x, y, CW);
        y += 2;
        y = para("EVA 时这些驾驶键会全部暂停，回舱后再恢复。", x, y, CW, INK2);
    }

    // ── 12 电脑 HUD ──────────────────────────────────────────────────────
    private void pComputer() {
        int x = LX, y = CT;
        y = big("电脑程序 HUD 怎么看", x, y, INK);
        y += 1;
        drawComputerHud(x, y, CW, 88);
        y += 92;
        int kw = (CW - 18) / 7;
        for (int i = 0; i < 7; i++) {
            int kx = x + i * (kw + 3);
            boolean on = compKey == i;
            g.fill(kx, y, kx + kw, y + 25, on ? BP : 0xFF26384A);
            frame(kx, y, kw, 25, on ? GOLD : 0xFF5A748E);
            String n = String.valueOf(i + 1);
            g.drawString(font, n, kx + (kw - font.width(n)) / 2, y + 2, GOLD, false);
            String s = CK_SHORT[i];
            while (font.width(s) > kw - 2 && s.length() > 1) s = s.substring(0, s.length() - 1);
            g.drawString(font, s, kx + (kw - font.width(s)) / 2, y + 13, WHITE, false);
            addHit(kx, y, kw, 25, 18, i);
        }
        y += 30;
        int k = Mth.clamp(compKey, 0, 6);
        g.fill(x, y, x + CW, y + 42, 0xFFE8DAB2);
        frame(x, y, CW, 42, BP);
        t(CK[k], x + 5, y + 4, BP);
        para(CD[k], x + 5, y + 15, CW - 10, INK);
        y += 47;
        y = bl("点键帽看作用（键盘数字键 1~7 同效）", x, y, CW);
        t("状态色：待机琥珀 · 运行青 · 完成绿 · 红=中断", x, y, INK2);

        x = RX;
        y = CT;
        y = big("程序怎么开", x, y, BP);
        y = head("选程序 → 选目标 → 执行", x, y);
        y = bl("1 入轨 2 坐标 3 星球 4 起点 5 星图 6 执行/停止 7 返航", x, y, CW);
        y = bl("按 2、3、5 会打开星图：点星球选目的地，点地球表面选坐标，点其他玩家选对接目标", x, y, CW);
        y = bl("按 6 执行；运行中再按 6 停止；红字表示已中断", x, y, CW);
        y += 4;
        y = head("Δv 按实际情况算", x, y);
        y = para("程序先算这趟任务要多少 Δv，再和你实际加的燃料比，不够就拦截不起飞。氢氧富余的箱级会尽早抛掉。对接程序不主动抛级，烧完为止。", x, y, CW, INK2);
        y += 4;
        y = head("耗电与中断", x, y);
        y = bl("运行耗电，电量低会中断；质子号可展开太阳能充电", x, y, CW);
        y = bl("没按 6 执行时就是待机，手动键一直有效", x, y, CW);
        y = bl("离座或 EVA 会立即熄火并解除电脑", x, y, CW);
    }

    private void drawComputerHud(int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, 0xFF0C1118);
        frame(x, y, w, h, 0xFF42566A);
        t("火箭电脑", x + 5, y + 5, WHITE);
        String run = "自动运行中";
        int rw = font.width(run) + 8;
        g.fill(x + w - rw - 4, y + 3, x + w - 3, y + 15, 0xFF1D3A2E);
        frame(x + w - rw - 4, y + 3, rw + 1, 12, GRN);
        t(run, x + w - rw, y + 5, 0xFF8FAF7A);
        String[] tiles = {"入轨", "坐标", "星球", "对接", "返航"};
        int tileW = 28, tileH = 18;
        for (int i = 0; i < 5; i++) {
            int tx = x + 5 + i * (tileW + 2), ty = y + 19;
            g.fill(tx, ty, tx + tileW, ty + tileH, i == 0 ? 0xFF1B3A3A : 0xFF18212B);
            frame(tx, ty, tileW, tileH, i == 0 ? 0xFF8FB4C2 : 0xFF33414F);
            tc(tiles[i], tx + tileW / 2, ty + 5, i == 0 ? WHITE : 0xFF7D8C9C);
        }
        int tlX = x + 5 + 5 * (tileW + 2) + 12, tlY = y + 26;
        for (int i = 0; i < 6; i++) {
            int nx = tlX + i * 11;
            disc(nx, tlY, 3, i < 3 ? 0xFF6F8A4A : 0xFF18222C);
            frame(nx - 3, tlY - 3, 7, 7, i == 2 ? 0xFFB58A3C : (i < 3 ? 0xFF4A683A : 0xFF33414F));
        }
        t("3 等窗口", tlX, tlY + 8, 0xFF8FB4C2);
        t("自动运行中：入轨 200km，等待转移窗口", x + 5, y + 43, 0xFF8FAF7A);
        frame(x + 5, y + 57, 16, 8, 0xFF6F8A4A);
        g.fill(x + 7, y + 59, x + 15, y + 63, 0xFF6F8A4A);
        t("电量 76.4%  太阳能展开·充电中（仅质子号）", x + 25, y + 56, 0xFF9AA7B8);
        t("点下方键帽看 1~7 的作用；运行中可随时按 6 停止", x + 5, y + 71, 0xFF6F8090);
    }

    // ── 13 程序规则 ──────────────────────────────────────────────────────
    private void pTasks() {
        int x = LX, y = CT;
        y = big("七个程序分别做什么", x, y, INK);
        String[] prog = {
                "入轨|从地面起飞，自动控油门、转向、抛级，送到 200km 环地球圆轨道",
                "坐标|指定经纬度，从轨道降落或飞过去（按 2 自动开星图点位置）",
                "星球|选择目标天体：月球、火星、金星；按 3 开星图点星球",
                "起点|不重新起飞，从当前轨道状态直接执行后面的程序",
                "星图|打开星图选目标：星球、坐标，或其他玩家飞行器（对接）",
                "执行|开始运行当前程序；运行中再按一次就是停止，回到待机",
                "返航|从目标表面或轨道返回地球，注入再入着陆"
        };
        for (String s : prog) {
            String[] kv = s.split("\\|");
            y = bl(kv[1], x, y, CW, INK2, kv[0]);
            y += 2;
        }
        y += 4;
        y = para("程序运行会耗电；电量耗尽或燃料不足时会中断并退回手动。", x, y, CW, INK2);

        x = RX;
        y = CT;
        y = big("各飞行器任务分工", x, y, INK);
        y = bl("月球：入轨 → 转移 → 捕获 → 离轨 → 动力下降；返航：月面起飞 → 注入 → 地球再入", x, y, CW);
        y = bl("火星 / 金星：另有中途修正、捕获、离轨、大气再入、动力下降；金星大气更厚，再入更久", x, y, CW);
        y = bl("质子号：三级负责捕获、离轨、着陆和送回地球；到地球 115km 左右抛三级，返回舱单独再入", x, y, CW);
        y = bl("登月火箭：一级入轨注入，二级环月捕获 / 下降 / 月面起飞 / 返回，返回舱修正伞降", x, y, CW);
        y = bl("在轨时选返航：直接返回注入或离轨再入，不会再做表面起飞", x, y, CW);
        y = bl("程序中允许部分手动分级：质子号可抛三级；登月可抛一级、二级、逃逸塔", x, y, CW);
        y = bl("对接程序不主动抛级，烧完为止；氢氧富余箱级尽早抛掉减重", x, y, CW);
        y += 3;
        y = para("每个程序都先算 Δv 够不够；不够直接拦截，不会点火飞到一半没油。", x, y, CW, BP);
    }

    // ── 14 部件 ──────────────────────────────────────────────────────────
    private void pParts() {
        int x = LX, y = CT;
        y = big("各部件做什么", x, y, INK);
        t("点左边卡片看说明", x + 78, y - 13, INK2);
        y += 4;
        int cw2 = (CW - 6) / 2;
        int ch = Mth.clamp((CB - y - 4) / 5 - 2, 20, 32);
        for (int i = 0; i < 10; i++) {
            int cx = i % 2, cy = i / 2;
            int px = x + cx * (cw2 + 6), py = y + cy * (ch + 2);
            boolean on = compCard == i;
            g.fill(px, py, px + cw2, py + ch, on ? 0xFFD9C690 : 0xFFEFE4C2);
            frame(px, py, cw2, ch, on ? BP : EDGE);
            disc(px + 10, py + ch / 2, 5, on ? BP : 0xFF7890A0);
            String nm = PN[i];
            while (font.width(nm) > cw2 - 22) nm = nm.substring(0, nm.length() - 1);
            t(nm, px + 19, py + (ch >= 26 ? 3 : 1), on ? BP : INK);
            if (ch >= 24) {
                String sub = String.format(Locale.ROOT, "%02d %s", i + 1, PS[i]);
                while (font.width(sub) > cw2 - 22 && sub.length() > 1) sub = sub.substring(0, sub.length() - 1);
                t(sub, px + 19, py + (ch >= 28 ? 14 : 12), INK2);
            }
            addHit(px, py, cw2, ch, 19, i);
        }

        x = RX;
        y = CT;
        int k = Mth.clamp(compCard, 0, 9);
        y = big(String.format(Locale.ROOT, "%02d  %s", k + 1, PN[k]), x, y, BP);
        y = para(PD[k], x, y, CW, INK);
        y += 5;
        y = head("顺手记一下", x, y);
        String[] tips = switch (k) {
            case 0 -> new String[]{"抛离后自动换无塔模型，不用手搭", "发射台或上升段紧急逃生用", "登月火箭带塔，质子号用整流罩包载荷"};
            case 1 -> new String[]{"穿出大气后程序自动抛", "别在稠密大气里提前抛", "质子号有火星、金星两套载荷"};
            case 2 -> new String[]{"空格抛掉当前级，下一级接手", "程序会抛富余级，不会一口气烧干", "二级不能带去目标星球"};
            case 3 -> new String[]{"质子号抛三级后只剩荷载段和返回舱", "到地球大气层附近自动抛三级", "P 只能开一次伞"};
            case 4 -> new String[]{"LV 只能装登月火箭，HV 才能装质子号", "按 6 执行才接管，待机时可以手操", "运行耗电，质子号能展太阳能充电"};
            case 5 -> new String[]{"抛掉一级、进入二级后才能手动展开", "着陆前确认已展开，否则会倾倒", "程序在动力下降阶段自动展开"};
            case 6 -> new String[]{"只有返回舱有伞", "整趟飞行只能开一次", "程序再入时 2km 以下自动开伞"};
            case 7 -> new String[]{"再入时箭尖朝来流反方向，大底迎风", "温度过高会烧坏", "RCS 也负责节点对准和调姿"};
            case 8 -> new String[]{"质子号有对接口，登月火箭没有", "G 对接或解除，T 交换燃料电量", "对接只在虚空进行，太阳能只有质子号有"};
            default -> new String[]{"1 槽 1000mB，少装 1 槽少 1/槽数 Δv", "加注器 30B，灌装机装填", "EVA 靠近火箭面向箭体右键加注"};
        };
        for (String s : tips) y = bl(s, x, y, CW);
        if (y + 9 <= CB) t("具体数值以游戏里的 HUD 和 JEI 为准。", x, y + 3, INK2);
    }

    // ── 15 星图 ──────────────────────────────────────────────────────────
    private void pStarMap() {
        int x = LX, y = CT;
        y = big("星图怎么看", x, y, INK);
        y = para("按 M 打开；左键拖动旋转，滚轮缩放。", x, y, CW, INK2);
        y += 4;
        int dh = Math.max(70, CB - y - 36);
        drawStarMapBox(x, y, CW, dh);
        y += dh + 4;
        int bw3 = (CW - 8) / 3;
        btn((smOrbit ? "[开] " : "[关] ") + "当前轨道", x, y, bw3, 15, smOrbit, 20, 0);
        btn((smPred ? "[开] " : "[关] ") + "节点预报", x + bw3 + 4, y, bw3, 15, smPred, 20, 1);
        btn((smNode ? "[开] " : "[关] ") + "机动节点", x + 2 * (bw3 + 4), y, bw3, 15, smNode, 20, 2);
        y += 19;
        if (y + 9 <= CB) t("点按钮开关图层（游戏里是实时三维星图）", x, y, INK2);

        x = RX;
        y = CT;
        y = big("星图操作", x, y, BP);
        String[][] ops = {
                {"左键拖动", "旋转视角"},
                {"滚轮", "缩放（不会钻进星球）"},
                {"点击星球", "聚焦（Tab 轮换）"},
                {"F", "聚焦自己的火箭"},
                {"点击轨道", "放机动节点（起飞后）"},
                {"拖手柄", "调 Δv（Shift 精调）"},
                {"Enter", "确认节点（必按）"},
                {"Backspace", "清除节点"},
                {"右键节点", "清除节点"},
                {"V", "看其他玩家轨道"},
                {"M / Esc", "关闭星图"},
                {"F2", "星图截图"}
        };
        for (String[] kv : ops) {
            t(kv[0], x, y, BP);
            t(kv[1], x + 58, y, INK2);
            y += 11;
        }
        y += 6;
        y = head("飞行中先看这几样", x, y);
        y = bl("轨道闭合 = 在轨；开口 = 会逃逸或掉回来", x, y, CW);
        y = bl("Ap 和 Pe 越接近 = 越接近圆轨道", x, y, CW);
        y = bl("想脱离轨道，先把近心点抬出大气", x, y, CW);
        y = bl("红色是撞击倒计时；黄色是烧完节点后的轨道", x, y, CW);
        y += 2;
        y = para("星图只负责看和计划，真正点火由飞船执行：放好节点一定记得按 Enter 确认。", x, y, CW, BP);
    }

    private void drawStarMapBox(int x, int y, int w, int h) {
        g.fill(x, y, x + w, y + h, 0xFF07111F);
        frame(x, y, w, h, 0xFF28466E);
        for (int i = 0; i < 46; i++) {
            int sx = x + 3 + (int) (frac(Math.sin(i * 4.1 + 1.3) * 8000) * (w - 6));
            int sy = y + 3 + (int) (frac(Math.sin(i * 7.3 + 2.1) * 9000) * (h - 6));
            px(sx, sy, 0xFF8EA6C2);
        }
        // 地球放在轨道里面（一个焦点上），不是孤立的两块图
        int cx = x + (int) (w * 0.56), cy = y + (int) (h * 0.54);
        int a = Math.max(30, (int) Math.min(w * 0.32, h * 0.62));
        int b = Math.max(10, (int) (a * 0.44));
        int ex = cx - (int) (a * 0.36), ey = cy;
        int pr = Mth.clamp((int) (b * 0.42), 6, 12);
        disc(ex, ey, pr, BP_L);
        disc(ex - Math.max(1, pr / 3), ey - Math.max(1, pr / 3), Math.max(1, pr / 3), 0xFF88A8C6);
        t("地球", ex - font.width("地球") / 2, Math.min(y + h - 10, ey + pr + 3), 0xFF9FB4CC);
        int nx = cx + (int) (Math.cos(0.62) * a), ny = cy - (int) (Math.sin(0.62) * b);
        if (smOrbit) {
            ring(cx, cy, a, b, BP_L);
            int ang = (int) Math.toDegrees(t * 0.55) % 360;
            int sx = cx + (int) (Math.cos(Math.toRadians(ang)) * a);
            int sy = cy - (int) (Math.sin(Math.toRadians(ang)) * b);
            disc(sx, sy, 2, GOLD);
            t("蓝线 当前轨道", x + 5, y + 5, 0xFF7C9AB0);
        }
        if (smPred) {
            ring(cx + 8, cy - 6, a + 8, b + 10, GOLD);
            t("黄线 节点后轨道", x + 5, y + 16, 0xFFC2A052);
        }
        if (smNode) {
            ring(nx, ny, 5, 5, WHITE);
            int[][] hd = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {-1, -1}};
            for (int i = 0; i < 6; i++) {
                int hx = nx + hd[i][0] * 12, hy = ny + hd[i][1] * 12;
                line(nx, ny, hx, hy, 0xFFCED8E2);
                disc(hx, hy, 2, i < 2 ? GRN : (i < 4 ? BP_L : GOLD));
            }
            t("白环 机动节点", x + 5, y + 27, WHITE);
        }
    }

    // ── 16 机动节点 ──────────────────────────────────────────────────────
    private void pNode() {
        int x = LX, y = CT;
        y = big("机动节点怎么用", x, y, INK);
        y = para("没按 Enter 确认的节点只是草稿，不会点火。", x, y, CW, INK2);
        y += 4;
        int bh = Math.min(30, Math.max(22, (CB - y - 66) / 5));
        for (int i = 0; i < 5; i++) {
            boolean on = nodeStep == i;
            int oy = y + i * (bh + 2);
            g.fill(x, oy, x + CW, oy + bh, on ? 0xFFD9C690 : 0xFFEFE4C2);
            frame(x, oy, CW, bh, on ? BP : EDGE);
            tb(NT[i], x + 5, oy + 3, on ? BP : INK);
            if (bh >= 26) {
                String s = NDS[i];
                while (font.width(s) > CW - 10 && s.length() > 2) s = s.substring(0, s.length() - 2);
                t(s, x + 5, oy + 14, on ? INK : INK2);
            }
            addHit(x, oy, CW, bh, 21, i);
        }
        y += 5 * (bh + 2) + 2;
        y = para(ND[Mth.clamp(nodeStep, 0, 4)], x, y, CW, INK);
        y += 3;
        for (int i = 0; i < 5; i++) btn(String.valueOf(i + 1), x + i * 24, y, 21, 15, nodeStep == i, 21, i);
        btn(nodeAuto ? "停止演示" : "自动演示", x + 126, y, 62, 15, nodeAuto, 22, 0);
        btn("下一步", x + 192, y, 48, 15, false, 23, 0);
        y += 19;
        if (y + 9 <= CB) t("自动演示每 1.5 秒走一步；点 1~5 也可切换。", x, y, INK2);

        x = RX;
        y = CT;
        y = big("节点操作示意", x, y, BP);
        int dh = Math.max(80, CB - y - 88);
        panel(x, y, CW, dh, 0xFF0A1526, 0xFF28466E);
        drawNodeBox(x, y, CW, dh);
        y += dh + 5;
        y = head("注意", x, y);
        y = bl("没按 Enter 的节点只是草稿，不是真节点", x, y, CW);
        y = bl("改动节点后要重新按 Enter 确认", x, y, CW);
        y = bl("到点自动对准、自动油门，烧完自动清除", x, y, CW);
        y += 2;
        if (y + 9 <= CB) t("点火期间强制实时；取消按 Backspace 或右键。", x, y, INK2);
    }

    private void drawNodeBox(int x, int y, int w, int h) {
        // 地球在轨道椭圆内部（焦点位置），轨道是绕地球转的
        int cx = x + (int) (w * 0.58), cy = y + (int) (h * 0.52);
        int a = Math.max(34, (int) Math.min(w * 0.36, h * 0.72));
        int b = Math.max(10, (int) (a * 0.44));
        int pcx = cx - (int) (a * 0.36), pcy = cy;
        int pr = Mth.clamp((int) (b * 0.42), 6, 13);
        disc(pcx, pcy, pr, BP_L);
        disc(pcx - Math.max(1, pr / 3), pcy - Math.max(1, pr / 3), Math.max(1, pr / 3), 0xFF7C9CBC);
        t("地球", pcx - font.width("地球") / 2, Math.min(y + h - 10, pcy + pr + 3), 0xFF9FB4CC);
        ring(cx, cy, a, b, BP_L);
        int nx = cx + (int) (Math.cos(0.72) * a), ny = cy - (int) (Math.sin(0.72) * b);
        boolean conf = nodeStep >= 2;
        if (nodeStep >= 1) ring(cx + 6, cy - 5, a + 6, b + 8, GOLD);
        ring(nx, ny, 5, 5, conf ? GRN : WHITE);
        int[][] hd = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {-1, -1}};
        for (int i = 0; i < 6; i++) {
            int hx = Mth.clamp(nx + hd[i][0] * 12, x + 3, x + w - 4);
            int hy = Mth.clamp(ny + hd[i][1] * 12, y + 3, y + h - 4);
            line(nx, ny, hx, hy, 0xFFB8C4D0);
            disc(hx, hy, nodeStep == 1 ? 3 : 2, i < 2 ? GRN : (i < 4 ? BP_L : GOLD));
        }
        String st = conf ? "节点：已确认" : "节点：草稿";
        int stx = Mth.clamp(nx - font.width(st) / 2, x + 3, x + w - font.width(st) - 3);
        int sty = Math.max(y + 3, ny - 24);
        t(st, stx, sty, conf ? 0xFF8FB07A : 0xFFC9A052);
        String dv = "T-00:46  Δv850";
        int dvx = Mth.clamp(nx - font.width(dv) / 2, x + 3, x + w - font.width(dv) - 10);
        t(dv, dvx, Math.min(y + h - 11, ny + 20), WHITE);
        double sn = 0.40 - (0.03 * nodeStep);
        int sx = cx + (int) (Math.cos(sn) * a), sy = cy - (int) (Math.sin(sn) * b);
        disc(sx, sy, 2, GOLD);
        if (nodeStep == 2) {
            int bx = Mth.clamp(nx - 12, x + 3, x + w - 68);
            int by = Math.min(y + h - 18, ny + 34);
            g.fill(bx, by, bx + 38, by + 14, 0xFF1C2E44);
            frame(bx, by, 38, 14, GRN);
            t("Enter", bx + 4, by + 3, WHITE);
            t("确认", bx + 42, by + 3, 0xFF8FB07A);
        }
        if (nodeStep >= 3) {
            for (int i = 0; i < 3; i++) disc(sx + 4 + i * 6, sy - 3 - i, 1, 0xFF8FB4C2);
            int ax = Math.min(x + w - 46, sx + 42);
            arrow(sx + 4, sy, ax, sy - 12, 0xFF8FB4C2);
            int alx = Mth.clamp(sx + 24, x + 3, x + w - font.width("自动加速") - 3);
            t("自动加速", alx, Math.max(y + 3, sy - 26), 0xFF8FB4C2);
        }
        if (nodeStep == 4) {
            disc(sx - 3, sy + 3, 2, OCH);
            disc(sx - 6, sy + 4, 1, RED);
            arrow(sx - 2, sy - 2, sx - 24, sy - 10, GOLD);
            t("RCS 对准，提前点火", Math.max(x + 4, sx - 58), Math.min(y + h - 11, sy + 12), GOLD);
        }
    }

    // ── 17 EVA ───────────────────────────────────────────────────────────
    private void pEva() {
        int x = LX, y = CT;
        y = big("EVA 和生存", x, y, INK);
        y = head("太空行走（EVA）", x, y);
        y = bl("虚空：连按两下 Shift，离开火箭进入太空", x, y, CW);
        y = bl("外星地表：两下 Shift 出舱行走；主世界三下", x, y, CW);
        y = bl("回舱：靠近火箭 → 右键锁定 → 空格确认", x, y, CW);
        y = bl("EVA 时恢复原版 MC HUD，所有按键解放", x, y, CW);
        y = bl("离舱会立即熄火、解除电脑、清空节点", x, y, CW);
        y = bl("驾驶位按 T 或 / 可打开聊天和指令", x, y, CW);
        y += 4;
        y = head("三项生存判定", x, y);
        String[][] st = {{"氧气", "宇航服本体"}, {"寒冷", "防寒/加热模块"}, {"辐射", "控温模块"}};
        int cw3 = (CW - 8) / 3;
        for (int i = 0; i < 3; i++) {
            int lx = x + i * (cw3 + 4);
            panel(lx, y, cw3, 26, 0xFFE8DAB2, EDGE);
            disc(lx + 6, y + 6, 2, GRN);
            t(st[i][0], lx + 11, y + 3, INK);
            String sub = st[i][1];
            while (font.width(sub) > cw3 - 6 && sub.length() > 1) sub = sub.substring(0, sub.length() - 1);
            t(sub, lx + 3, y + 14, INK2);
        }
        y += 31;
        y = para("缺哪项都会约每 2 秒掉 1 点血：没穿宇航服缺氧，没防寒/加热模块冻伤，没控温模块受辐射。", x, y, CW, INK2);

        x = RX;
        y = CT;
        y = big("回舱流程与注意", x, y, BP);
        int dh = 64;
        panel(x, y, CW, dh, 0xFF0A1526, 0xFF28466E);
        drawEvaBox(x, y, CW, dh);
        y += dh + 6;
        y = head("回舱三步", x, y);
        y = bl("靠近火箭（够近会出现提示）", x, y, CW);
        y = bl("右键点火箭，锁定返回目标", x, y, CW);
        y = bl("按空格确认，回到驾驶位", x, y, CW);
        y += 4;
        y = head("注意", x, y);
        y = bl("回舱后恢复火箭 HUD 和驾驶按键", x, y, CW);
        y = bl("EVA 中按不了火箭键，想开火箭先回舱", x, y, CW);
        y = bl("虚空 / 外星两下 Shift；主世界三下 Shift", x, y, CW);
        y += 4;
        y = head("驾驶位应急操作", x, y);
        y = bl("P 开伞（返回舱一次）；L 展着陆腿", x, y, CW);
        y = bl("M 星图；C 开 / 关自动驾驶", x, y, CW);
        y = bl("燃料不够：先回停泊轨道或地表再处理", x, y, CW);
    }

    private void drawEvaBox(int x, int y, int w, int h) {
        int nw = (w - 30) / 3;
        int ny = y + (h - 34) / 2;
        String[] tt = {"火箭驾驶", "EVA", "回舱"};
        String[] ss = {"两下 Shift 离开", "原版 HUD/按键", "右键 + 空格"};
        for (int i = 0; i < 3; i++) {
            int bx = x + 6 + i * (nw + 9);
            g.fill(bx, ny, bx + nw, ny + 34, i == 1 ? 0xFF12304A : 0xFF0F2238);
            frame(bx, ny, nw, 34, i == 1 ? 0xFF6C97B8 : 0xFF3C5A7A);
            tc(tt[i], bx + nw / 2, ny + 6, i == 1 ? WHITE : 0xFFBFD0E0);
            String s = ss[i];
            while (font.width(s) > nw - 4 && s.length() > 1) s = s.substring(0, s.length() - 1);
            tc(s, bx + nw / 2, ny + 19, 0xFF8FA8BE);
            if (i < 2) {
                int ax0 = bx + nw + 1, ax1 = bx + nw + 8;
                arrow(ax0, ny + 17, ax1, ny + 17, 0xFF9DB4C8);
            }
        }
        double u = (t * 0.5) % 1.0;
        int dotX = x + 6 + (int) (u * (w - 12));
        disc(Mth.clamp(dotX, x + 4, x + w - 5), y + 8, 2, 0xFFC6A65C);
    }

    // ── 18 公式速查 ──────────────────────────────────────────────────────
    private void pFormula() {
        int x = LX, y = CT;
        y = big("公式速查", x, y, INK);
        y += 2;
        String[] fs = {
                "圆轨道速度   v_c = √(μ / r)",
                "逃逸速度     v_esc = √(2μ / r) = 1.414 v_c",
                "轨道周期     T = 2π√(a³ / μ)",
                "火箭方程     Δv = Isp × g0 × ln(m0 / m1)",
                "质量流率     dm/dt = F / (Isp × g0)",
                "点火时间     t = 推进剂质量 / (dm/dt)",
                "霍曼转移     a = (r1 + r2) / 2",
                "霍曼时间     t = π√(a³ / μ)",
                "理想相位     ≈ 180° − 360° × t / T目标",
                "会合周期     T会 = 1 / |1/T1 − 1/T2|"
        };
        for (String s : fs) y = fx(s, x, y);
        y += 3;
        y = para("g0 = 9.81 m/s²；μ：地球 398600、月球 4903、火星 42828、金星 324859 km³/s²。", x, y, CW, INK2);
        y += 2;
        y = para("换算：1 km/s = 1000 m/s；1 t = 1000 kg。", x, y, CW, INK2);

        x = RX;
        y = CT;
        y = big("常见问题", x, y, INK);
        y = bl("Δv 不够被拦截：换氢氧、少装载荷或抛掉多余箱级", x, y, CW);
        y = bl("节点放了没反应：没按 Enter 确认，或确认后又改了节点", x, y, CW);
        y = bl("程序中途停了：燃料或电量耗尽，退回手动", x, y, CW);
        y = bl("一直绕圈等不到窗口：开时间加速（. / , 或电脑自动）", x, y, CW);
        y = bl("着陆翻倒：忘按 L 展腿，或下降太快", x, y, CW);
        y = bl("EVA 回不去：要靠近火箭右键锁定，再按空格确认", x, y, CW);
        y = bl("虚空里 WASD 不动：在虚空中 WASD 控姿态，鼠标只转镜头", x, y, CW);
        y += 8;
        y = head("最后提醒", x, y);
        y = para("拿不准就存档；先手操熟悉轨道和 HUD，再用电脑跑整趟任务。", x, y, CW, INK2);
        y += 12;
        tcb("—— 祝任务顺利，飞行员 ——", x + CW / 2, Math.min(CB - 9, y), GOLD_D);
    }

    // ── 19 紧急逃逸 ──────────────────────────────────────────────────────
    private void pEscape() {
        int x = LX, y = CT;
        y = big("应急逃逸：手操保命", x, y, INK);
        y = para("火箭开坏了，或者气动过载快到临界点，可以启动逃逸塔把驾驶舱拽走——总比摔箭强。", x, y, CW, INK2);
        y += 3;
        y = head("按钮什么时候出现", x, y);
        y = bl("只有手操模式：电脑没在执行程序、自动驾驶关闭", x, y, CW);
        y = bl("逃逸塔还没被抛离；对接状态下不能用", x, y, CW);
        y = bl("出现在 HUD 下方：红色「! 紧急逃逸 保命 H」", x, y, CW);
        y = bl("按键盘 H，或直接用鼠标点这个红色按钮", x, y, CW);
        y += 3;
        y = head("按下之后发生什么", x, y);
        y = bl("逃逸塔带着驾驶舱沿天顶方向高速弹射 5 秒（约 190 m/s）", x, y, CW);
        y = bl("弹射期间不做损毁判定，塔顶持续喷白色起飞烟雾", x, y, CW);
        y = bl("5 秒后抛掉逃逸塔：模型变回普通驾驶舱", x, y, CW);
        y = bl("在星球维度（主世界 / 外星地表）：瞬间自动开伞", x, y, CW);
        y = bl("在虚空维度：不开伞，只保留驾驶舱", x, y, CW);
        y += 2;
        y = para("一次只能启动一次；已经抛掉逃逸塔后按钮不再出现。", x, y, CW, BP);

        x = RX;
        y = CT;
        y = big("分出的残骸怎么处理", x, y, BP);
        panel(x, y, CW, 20, 0xFFD9C690, EDGE);
        t("登月火箭：一级 + 二级（无驾驶舱/逃逸塔/模块）", x + 5, y + 6, INK);
        y += 23;
        panel(x, y, CW, 20, 0xFFD9C690, EDGE);
        t("质子号：带整流罩的箭体（无驾驶舱/逃逸塔）", x + 5, y + 6, INK);
        y += 28;
        y = head("不是普通残骸", x, y);
        y = bl("原地悬停；所有玩家都离它超过 3 个区块，才开始 20 秒销毁倒计时", x, y, CW);
        y = bl("只要有人还在 3 区块内，倒计时清零，不会销毁", x, y, CW);
        y = bl("右键回收：返还组成火箭的全部部件方块（去掉驾驶舱与逃逸塔）", x, y, CW);
        y = bl("发射台类固定设施不返还；虚空里的残骸要先 EVA 靠近再右键", x, y, CW);
        y += 4;
        y = head("什么时候别乱用", x, y);
        y = bl("它是应急保命，不是正常分级；正常飞行请按时机抛塔、抛级", x, y, CW);
        y = bl("程序执行中不显示也不能触发；想保命先停程序再手动操作", x, y, CW);
        y += 4;
        panel(x, y, CW, 50, 0xFFE8DAB2, EDGE);
        int ey = para("口诀：手操才亮、塔在才按；5 秒后抛塔，星球开伞、虚空不开。", x + 5, y + 5, CW - 10, BP);
        para("回收来的部件方块可直接重新搭箭或当零件用。", x + 5, ey + 1, CW - 10, INK2);
    }
}
