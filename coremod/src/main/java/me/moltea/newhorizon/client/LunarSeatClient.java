package me.moltea.newhorizon.client;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.client.gui.LunarFlightHud;
import me.moltea.newhorizon.network.LunarControlPayload;
import me.moltea.newhorizon.network.LunarSeatActionPayload;
import me.moltea.newhorizon.rocket.LunarRocketEntity;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

/**
 * 登月火箭实体乘坐时的客户端交互（火箭操作系统接管层）。
 *
 * <p>骑乘 {@link LunarRocketEntity}（非残骸）或处于虚空飞行表现层时：</p>
 * <ul>
 *   <li><b>HUD 接管</b>：{@link RenderGuiLayerEvent.Pre} 取消所有非 {@code new_horizoncore} 命名空间的
 *       原版/其它模组 GUI 图层（血条、快捷栏、准星、聊天、Boss 条…），只保留本模组的实时飞行 HUD
 *       （{@link LunarFlightHud}）与溶解过渡遮罩；</li>
 *   <li><b>按键接管</b>：配合 {@code MinecraftInputMixin} / {@code KeyMappingGuardMixin} 屏蔽原版键位
 *       （背包/丢弃/攻击/使用/切换视角等）与其它模组经 KeyMapping 抢键（如小地图的 M）；
 *       这里用 GLFW 直接轮询驾驶键 —— W/S 俯仰（低头/抬头）、A/D 偏航（左/右）、Z/X 油门 ±、
 *       空格分级、C 自动驾驶、F5 切换视角、M 星图；
 *       每 tick 把输入打成 {@link LunarControlPayload} 交给服务端（虚空里由 VoidService 路由到星图记录）；</li>
 *   <li><b>离开确认</b>：只认左/右 Shift（不再用数字 1/2），按 Shift 不会立刻下船，而是虚空/外星 2 次、主世界 3 次确认：
 *       第一次提示「离开火箭有坠毁风险，再按两下离开」，第二次提示「再按一下确认离开火箭」，第三次才离开；
 *       在虚空表现层里第三次确认 = 请求退出虚空（解冻实体回到主世界同一位置）；</li>
 *   <li><b>虚空表现层</b>：玩家不骑实体（实体已 enterExternalView 冻结），所有操控/星图/轨迹采样
 *       都走同一份星图记录（{@link VoidClient}），火箭实体 id 不变 → 星图轨迹跨维连续。</li>
 * </ul>
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID, value = Dist.CLIENT)
public final class LunarSeatClient {

    private static final int KEY_STARMAP = GLFW.GLFW_KEY_M;
    /** 返回舱开伞键（P；整趟飞行只能用一次，任何时候可按）。 */
    private static final int KEY_CHUTE = GLFW.GLFW_KEY_P;
    /** 对接 / 解除对接键（G；仅质子号有对接口，需要接近平行速度平稳定位）。 */
    private static final int KEY_DOCK = GLFW.GLFW_KEY_G;
    /** 对接后交换燃料/电量键（T）。 */
    private static final int KEY_TRANSFER = GLFW.GLFW_KEY_T;
    /** 手动展开着陆腿键（L；登月火箭手动模式，抛离一级、二级接力后可展开）。 */
    private static final int KEY_GEAR = GLFW.GLFW_KEY_L;
    /** 紧急逃逸键（H；仅手操模式 + 逃逸塔未抛弃；HUD 红色「紧急逃逸」按钮也可鼠标点击）。 */
    private static final int KEY_ESCAPE = GLFW.GLFW_KEY_H;
    /** 虚空时间加速升档（.）/ 降档（,）；点火中与熄火 5 秒内服务端强制 ×1。 */
    private static final int KEY_WARP_UP = GLFW.GLFW_KEY_PERIOD;
    private static final int KEY_WARP_DOWN = GLFW.GLFW_KEY_COMMA;
    /** 视角键：第一人称舱内 → 第三人称舱外环绕（后视）→ 第三人称正面 → 回到第一人称。 */
    private static final int KEY_VIEW = GLFW.GLFW_KEY_F5;
    private static boolean navToggleWasDown;
    /**
     * 离开键：仅左右 Shift（原版下船键）。虚空/外星连按 2 次，主世界 3 次（4 秒窗口）。
     */
    private static final int[] LEAVE_KEYS = {
            GLFW.GLFW_KEY_LEFT_SHIFT, GLFW.GLFW_KEY_RIGHT_SHIFT};
    /** 确认窗口：4 秒（80 tick）内不继续按就失效。 */
    private static final int CONFIRM_WINDOW_TICKS = 80;
    private static final int CONFIRM_PRESSES = 3;

    private static final boolean[] leaveWasDown = new boolean[LEAVE_KEYS.length];
    private static boolean stageWasDown;
    private static boolean apWasDown;
    private static boolean viewWasDown;
    private static boolean mapWasDown;
    private static boolean chatTWasDown;
    private static boolean chatSlashWasDown;
    private static boolean chuteWasDown;
    private static boolean dockWasDown;
    private static boolean transferWasDown;
    private static boolean gearWasDown;
    private static boolean escapeWasDown;
    private static boolean escapeClickWasDown;
    private static boolean warpUpWasDown;
    private static boolean warpDownWasDown;
    private static final boolean[] numWasDown = new boolean[7];

    private static int confirmRocketId = -1;
    private static int confirmCount;
    private static int confirmTicksLeft;
    /** 2026-12-25：太空 EVA 靠近火箭右键锁定回舱，再按空格确认。 */
    private static boolean evaReturnArmed;
    private static int evaReturnTicksLeft;
    private static boolean evaRmbWasDown;
    private static boolean evaSpaceWasDown;

    /** 舱内视角随箭体偏航的累计偏移（度）：登船归零；箭体转弯时第一人称视野跟着转（KSP 舱内视角）。 */
    private static float cabinYawOffset;
    /** 上一 tick 的累计偏航偏移（渲染时按 partialTick 在本值与下值间插值，转弯时视野平滑跟随不跳格）。 */
    private static float cabinYawOffsetPrev;
    private static int cabinYawRocketId = -1;
    private static float lastRocketYaw;

    /** 第一人称舱内相机附加偏航（度，逐帧插值，累加在玩家鼠标视角之上，见 RocketCameraMixin）。 */
    public static float cabinYawOffset(float partialTick) {
        return net.minecraft.util.Mth.lerp(partialTick, cabinYawOffsetPrev, cabinYawOffset);
    }

    private LunarSeatClient() {
    }

    /** 本地玩家正处于虚空飞行表现层（在虚空维度且星图记录已同步到客户端）。 */
    public static boolean inVoidFlight() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && mc.level != null
                && me.moltea.newhorizon.rocket.VoidDimension.isVoid(mc.level) && VoidClient.active();
    }

    /** 本地玩家正骑着登月火箭实体（非残骸），或正处于虚空飞行表现层（实体冻结、星图记录驱动）。 */
    public static boolean ridingLunar() {
        return riddenRocket(Minecraft.getInstance()) != null || inVoidFlight();
    }

    /** 是否处于驾驶位（可操控火箭；虚空表现层里默认就是驾驶员本人）。 */
    public static boolean piloting() {
        Minecraft mc = Minecraft.getInstance();
        LunarRocketEntity rocket = riddenRocket(mc);
        if (rocket != null) {
            return mc.player != null && rocket.isDriver(mc.player);
        }
        return inVoidFlight();
    }

    public static boolean leaveConfirmActive() {
        return confirmCount > 0 && confirmTicksLeft > 0;
    }

    public static int leaveConfirmCount() {
        return confirmCount;
    }

    /** 离开确认剩余窗口 tick（用于 HUD 环形倒计时图形）。 */
    public static int leaveConfirmTicksLeft() {
        return confirmTicksLeft;
    }

    /** 太空 EVA：向右靠近火箭右键锁定后，空格确认返回驾驶舱。 */
    public static boolean evaReturnConfirmActive() {
        return evaReturnArmed && evaReturnTicksLeft > 0;
    }

    public static int evaReturnTicksLeft() {
        return evaReturnTicksLeft;
    }

    /** 当前场景按几次 Shift 才生效：虚空=2（离开火箭进入太空）；已安全落地=1（直接下船）；外星空中=2；主世界空中=3。 */
    public static int leaveRequiredPressesNow() {
        return requiredLeavePresses(Minecraft.getInstance());
    }

    /**
     * 2026-12-27：已骑乘火箭且已在地面（发射台待发 / 安全着陆，含主世界返回舱触地）。
     * 骑乘实体上 launched=false（未起飞或已 settleGrounded）或高度≈0 即算地面；虚空表现层没有实体骑乘，返回 false。
     */
    private static boolean landedSafe(Minecraft mc) {
        LunarRocketEntity rocket = riddenRocket(mc);
        if (rocket == null) {
            return false;
        }
        return !rocket.launched() || rocket.altM() <= 2.0;
    }

    /** 供 HUD 判断：当前是否「已安全落地」的离舱场景（主世界/外星返回舱落地后不再显示坠毁风险与三下确认）。 */
    public static boolean leaveSafeGroundNow() {
        Minecraft mc = Minecraft.getInstance();
        return !inVoidFlight() && landedSafe(mc);
    }

    private static int requiredLeavePresses(Minecraft mc) {
        if (inVoidFlight()) {
            return 2;
        }
        if (landedSafe(mc)) {
            return 1;
        }
        if (mc.level != null && !mc.level.dimension().equals(net.minecraft.world.level.Level.OVERWORLD)) {
            return 2;
        }
        return 3;
    }

    // ── 虚空表现层：隐藏玩家本体与第一人称手部（画面由三渲二场景全权接管）───────

    @SubscribeEvent
    public static void onRenderHand(net.neoforged.neoforge.client.event.RenderHandEvent event) {
        if (inVoidFlight() && !me.moltea.newhorizon.client.VoidEvaClient.isEva()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onRenderPlayerPre(net.neoforged.neoforge.client.event.RenderPlayerEvent.Pre event) {
        // 驾驶舱里由全屏三渲二画面覆盖（不画玩家）；EVA 太空行走时按玩家原样正常渲染
        if (inVoidFlight() && !me.moltea.newhorizon.client.VoidEvaClient.isEva()) {
            event.setCanceled(true);
        }
    }

    // ── GUI 图层接管：驾驶/乘坐火箭时取消所有原版图层 ─────────────────────────

    @SubscribeEvent
    public static void onRenderGuiLayer(RenderGuiLayerEvent.Pre event) {
        if (!ridingLunar()) {
            return;
        }
        // 2026-12-25：太空 EVA 交回正常 MC HUD（血条/快捷栏/准星等原版图层全部保留），回到火箭才恢复火箭操作系统 HUD
        if (me.moltea.newhorizon.client.VoidEvaClient.isEva()) {
            return;
        }
        ResourceLocation name = event.getName();
        if (!NewHorizonCore.MODID.equals(name.getNamespace())) {
            event.setCanceled(true);
        }
    }

    // ── 每 tick：离开确认 + 驾驶输入 ─────────────────────────────────────────

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LunarRocketEntity rocket = riddenRocket(mc);
        boolean voidFlight = inVoidFlight();
        if (!voidFlight) {
            me.moltea.newhorizon.client.VoidEvaClient.reset();
            me.moltea.newhorizon.client.fx.VoidRocketView.resetForNewFlight();
        }
        if (!me.moltea.newhorizon.client.VoidEvaClient.isEva()) {
            evaReturnArmed = false;
            evaReturnTicksLeft = 0;
        }
        if (rocket == null && !voidFlight) {
            // 步行/未乘火箭：M 打开「多人观测星图」（显示其他玩家飞行器位置，V 查看轨道）
            boolean mDownFoot = glfwPressed(mc, KEY_STARMAP);
            if (mc.screen == null && mc.player != null && mc.player.isAlive()
                    && mc.player.getVehicle() == null && mDownFoot && !mapWasDown) {
                mapWasDown = true;
                resetConfirm();
                clearKeys(mc);
                cabinYawOffset = 0.0F;
                cabinYawOffsetPrev = 0.0F;
                cabinYawRocketId = -1;
                me.moltea.newhorizon.client.map.FlightTrail.clear();
                mc.setScreen(me.moltea.newhorizon.client.map.StarMapScreen.forShared());
                return;
            }
            resetConfirm();
            clearKeys(mc);
            cabinYawOffset = 0.0F;
            cabinYawOffsetPrev = 0.0F;
            cabinYawRocketId = -1;
            me.moltea.newhorizon.client.map.FlightTrail.clear();
            return;
        }
        // 实体（主世界）与星图记录（虚空）用同一个火箭实体 id：星图轨迹在切维处连续不断
        int rocketId = rocket != null ? rocket.getId() : VoidClient.rocketEntityId();
        boolean pilot = rocket != null ? rocket.isDriver(mc.player) : true;
        boolean autopilot = rocket != null ? rocket.autopilot() : VoidClient.autopilot();
        int throttle = rocket != null ? rocket.throttle() : VoidClient.throttle();

        if (rocket != null) {
            // 舱内视角跟随箭体偏航：累加每 tick 的偏航变化（登船时归零）
            cabinYawOffsetPrev = cabinYawOffset;
            if (rocket.getId() != cabinYawRocketId) {
                cabinYawRocketId = rocket.getId();
                lastRocketYaw = rocket.getYRot();
                cabinYawOffset = 0.0F;
                cabinYawOffsetPrev = 0.0F;
            } else {
                float ry = rocket.getYRot();
                cabinYawOffset += net.minecraft.util.Mth.wrapDegrees(ry - lastRocketYaw);
                lastRocketYaw = ry;
            }
            // 星图轨迹采样：骑乘期间每 tick 记录惯性系位置（开图前也要持续记录）
            me.moltea.newhorizon.client.map.FlightTrail.tick(rocket);
        } else {
            cabinYawOffset = 0.0F;
            cabinYawOffsetPrev = 0.0F;
            cabinYawRocketId = -1;
            // 虚空里没有世界实体：从同一条星图记录继续采样（惯性系位置），切维瞬间轨迹不断
            me.moltea.newhorizon.rocket.LunarFlight.State ns = VoidClient.state();
            if (ns != null) {
                me.moltea.newhorizon.client.map.FlightTrail.tickVoid(rocketId, ns.launched(), ns.centerId(),
                        ns.px(), ns.py(), ns.pz(), ns.missionTime());
            }
        }
        // 1.4) 2026-12-24：飞行中（含虚空维度）允许按 T 打开聊天栏、按 / 呼出指令输入
        //      （驾驶时原版 KeyMapping 被屏蔽，这里走 GLFW 裸轮询直接 setScreen；聊天界面内按键正常输入）
        if (mc.screen == null && mc.player != null) {
            boolean tDown = glfwPressed(mc, GLFW.GLFW_KEY_T);
            boolean slashDown = glfwPressed(mc, GLFW.GLFW_KEY_SLASH);
            if (tDown && !chatTWasDown) {
                mc.setScreen(new net.minecraft.client.gui.screens.ChatScreen(""));
            } else if (slashDown && !chatSlashWasDown) {
                mc.setScreen(new net.minecraft.client.gui.screens.ChatScreen("/"));
            }
            chatTWasDown = tDown;
            chatSlashWasDown = slashDown;
        }
        // 1.5) 虚空飞行：VoidRocketView 负责鼠标环绕镜头 + 滚轮缩放（WASD 留给火箭操纵）
        if (voidFlight) {
            if (me.moltea.newhorizon.client.VoidEvaClient.isEva()) {
                evaClientTick(mc);
            } else {
                me.moltea.newhorizon.client.fx.VoidRocketView.tickKeys(mc);
            }
        }
        if (mc.screen != null) {
            // 打开界面（ESC 暂停/聊天/星图等）时不响应驾驶键，也不累积边沿
            clearKeys(mc);
            if (confirmTicksLeft > 0) {
                confirmTicksLeft--;
                if (confirmTicksLeft == 0) {
                    resetConfirm();
                }
            }
            return;
        }

        // 2026-12-25：太空 EVA —— 交回正常 MC 操作/HUD：不响应火箭操作键，仅保留「靠近火箭右键 → 空格确认回舱」
        boolean evaNow = voidFlight && me.moltea.newhorizon.client.VoidEvaClient.isEva();
        if (evaNow) {
            handleEvaReturn(mc, rocketId);
            clearKeys(mc);
            return;
        }
        // 1) 离开确认（左右 Shift 边沿触发）
        boolean leavePressed = false;
        for (int i = 0; i < LEAVE_KEYS.length; i++) {
            boolean down = glfwPressed(mc, LEAVE_KEYS[i]);
            if (down && !leaveWasDown[i]) {
                leavePressed = true;
            }
            leaveWasDown[i] = down;
        }
        if (rocketId != confirmRocketId) {
            resetConfirm();
            confirmRocketId = rocketId;
        }
        if (leavePressed) {
            handleLeavePress(rocketId);
        } else if (confirmTicksLeft > 0) {
            confirmTicksLeft--;
            if (confirmTicksLeft == 0) {
                resetConfirm();
            }
        }

        // 2) 星图（M 开关；主世界与虚空都开，虚空读同一份星图记录）
        boolean mapDown = glfwPressed(mc, KEY_STARMAP);
        if (mapDown && !mapWasDown) {
            mapWasDown = true;
            mc.setScreen(rocket != null
                    ? new me.moltea.newhorizon.client.map.StarMapScreen(rocket)
                    : me.moltea.newhorizon.client.map.StarMapScreen.forVoid());
            return;
        }
        mapWasDown = mapDown;

        {
            // 2.5) 视角切换（F5；EVA 已在上面提前返回，交给原版飞行相机）
            //      虚空表现层：第三人称 KSP 环绕镜头 ⇄ 舱内第一人称；主世界骑乘：原版三态切换（第一人称舱内/后视环绕/正面）
            boolean viewDown = glfwPressed(mc, KEY_VIEW);
            if (viewDown && !viewWasDown) {
                if (voidFlight) {
                    me.moltea.newhorizon.client.fx.VoidRocketView.togglePerspective(mc);
                } else {
                    mc.options.setCameraType(mc.options.getCameraType().cycle());
                }
            }
            viewWasDown = viewDown;
        }

        // 2.6) 虚空时间加速调档（, / .；仅虚空内驾驶位；点火中/熄火 5 秒内由服务端强制 ×1）
        boolean warpUpDown = glfwPressed(mc, KEY_WARP_UP);
        boolean warpDownDown = glfwPressed(mc, KEY_WARP_DOWN);
        if (pilot && voidFlight) {
            if (warpUpDown && !warpUpWasDown) {
                PacketDistributor.sendToServer(new LunarSeatActionPayload(rocketId, LunarSeatActionPayload.ACTION_WARP_UP));
            }
            if (warpDownDown && !warpDownWasDown) {
                PacketDistributor.sendToServer(new LunarSeatActionPayload(rocketId, LunarSeatActionPayload.ACTION_WARP_DOWN));
            }
        }
        warpUpWasDown = warpUpDown;
        warpDownWasDown = warpDownDown;

        // 3) 驾驶位：WASD / ZX / 空格 / C（电脑程序执行中禁用，只响应 1~6 按钮；待机/燃料中断退回手动后恢复）
        //    返回舱开伞 P 键是独立应急装置，任何模式（含电脑接管/自动驾驶/虚空）都可用
        boolean compInstalled = ComputerClient.installed();
        boolean compActive = compInstalled && ComputerClient.armed();
        boolean navDown = glfwPressed(mc, GLFW.GLFW_KEY_N);
        if (navDown && !navToggleWasDown) {
            me.moltea.newhorizon.client.gui.LunarFlightHud.cycleSpeedMode();
        }
        navToggleWasDown = navDown;
        boolean chuteDown = glfwPressed(mc, KEY_CHUTE);
        boolean chuteEdge = chuteDown && !chuteWasDown;
        chuteWasDown = chuteDown;
        boolean dockDown = glfwPressed(mc, KEY_DOCK);
        boolean dockEdge = dockDown && !dockWasDown;
        dockWasDown = dockDown;
        boolean transferDown = glfwPressed(mc, KEY_TRANSFER);
        boolean transferEdge = transferDown && !transferWasDown;
        transferWasDown = transferDown;
        boolean gearDown = glfwPressed(mc, KEY_GEAR);
        boolean gearEdge = gearDown && !gearWasDown;
        gearWasDown = gearDown;
        int[] numKeys = {GLFW.GLFW_KEY_1, GLFW.GLFW_KEY_2, GLFW.GLFW_KEY_3,
                GLFW.GLFW_KEY_4, GLFW.GLFW_KEY_5, GLFW.GLFW_KEY_6, GLFW.GLFW_KEY_7};
        if (pilot && compActive) {
            if (chuteEdge) {
                PacketDistributor.sendToServer(new LunarSeatActionPayload(rocketId, LunarSeatActionPayload.ACTION_CHUTE));
            }
            if (dockEdge) {
                PacketDistributor.sendToServer(new LunarSeatActionPayload(rocketId, LunarSeatActionPayload.ACTION_DOCK));
            }
            if (transferEdge) {
                PacketDistributor.sendToServer(new LunarSeatActionPayload(rocketId, LunarSeatActionPayload.ACTION_TRANSFER));
            }
            int numPressed = 0;
            for (int i = 0; i < 7; i++) {
                boolean down = glfwPressed(mc, numKeys[i]);
                if (down && !numWasDown[i]) {
                    numPressed = i + 1;
                }
                numWasDown[i] = down;
            }
            if (numPressed != 0) {
                handleComputerKey(mc, rocket, rocketId, numPressed);
            }
            // 2026-12-24：电脑执行中仍允许玩家手动分级（服务端按型号/阶段过滤：登月火箭一级/二级/逃逸塔、质子号仅三级→荷载段）
            boolean stageDownComp = glfwPressed(mc, GLFW.GLFW_KEY_SPACE);
            if (pilot && stageDownComp && !stageWasDown) {
                PacketDistributor.sendToServer(new LunarSeatActionPayload(rocketId, LunarSeatActionPayload.ACTION_STAGE));
            }
            // 手动键边沿状态同步，避免松开电脑模块后误触发一次
            stageWasDown = stageDownComp;
            apWasDown = glfwPressed(mc, GLFW.GLFW_KEY_C);
            gearWasDown = glfwPressed(mc, KEY_GEAR); // 电脑执行期间由程序控制着陆腿
            escapeWasDown = glfwPressed(mc, KEY_ESCAPE); // 电脑执行中不开放逃逸（保持手操限定）
            escapeClickWasDown = mc.mouseHandler != null
                    && GLFW.glfwGetMouseButton(mc.getWindow().getWindow(), GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
            return;
        }
        boolean stageDown = glfwPressed(mc, GLFW.GLFW_KEY_SPACE);
        boolean apDown = glfwPressed(mc, GLFW.GLFW_KEY_C);
        boolean escDown = glfwPressed(mc, KEY_ESCAPE);
        boolean lmbDown = mc.mouseHandler != null
                && GLFW.glfwGetMouseButton(mc.getWindow().getWindow(), GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
        boolean escClickEdge = lmbDown && !escapeClickWasDown
                && LunarFlightHud.escapeButtonHit(mc);
        escapeClickWasDown = lmbDown;
        if (pilot) {
            // 紧急逃逸：仅手操（电脑未执行 + 未开自动驾驶）且逃逸塔仍在位时可触发
            int escMask = rocket != null ? rocket.stageMask() : VoidClient.stageMask();
            int escState = rocket != null ? rocket.escapeState() : VoidClient.escapeState();
            if (((escDown && !escapeWasDown) || escClickEdge)
                    && !autopilot && !compActive && escState == 0 && (escMask & 8) != 0) {
                PacketDistributor.sendToServer(new LunarSeatActionPayload(rocketId, LunarSeatActionPayload.ACTION_ESCAPE));
            }
            // 装了电脑但当前未执行（待机 / 燃料不足中断退回手动）：数字键仍可选程序，同时手动键可用
            if (compInstalled) {
                int numPressed = 0;
                for (int i = 0; i < 7; i++) {
                    boolean down = glfwPressed(mc, numKeys[i]);
                    if (down && !numWasDown[i]) {
                        numPressed = i + 1;
                    }
                    numWasDown[i] = down;
                }
                if (numPressed != 0) {
                    handleComputerKey(mc, rocket, rocketId, numPressed);
                }
            } else {
                for (int i = 0; i < 7; i++) {
                    numWasDown[i] = glfwPressed(mc, numKeys[i]);
                }
            }
            if (chuteEdge) {
                PacketDistributor.sendToServer(new LunarSeatActionPayload(rocketId, LunarSeatActionPayload.ACTION_CHUTE));
            }
            if (dockEdge) {
                PacketDistributor.sendToServer(new LunarSeatActionPayload(rocketId, LunarSeatActionPayload.ACTION_DOCK));
            }
            if (transferEdge) {
                PacketDistributor.sendToServer(new LunarSeatActionPayload(rocketId, LunarSeatActionPayload.ACTION_TRANSFER));
            }
            if (gearEdge) {
                PacketDistributor.sendToServer(new LunarSeatActionPayload(rocketId, LunarSeatActionPayload.ACTION_GEAR));
            }
            if (stageDown && !stageWasDown) {
                PacketDistributor.sendToServer(new LunarSeatActionPayload(rocketId, LunarSeatActionPayload.ACTION_STAGE));
            }
            if (apDown && !apWasDown) {
                PacketDistributor.sendToServer(new LunarSeatActionPayload(rocketId, LunarSeatActionPayload.ACTION_AUTOPILOT));
            }
            int pitch = 0;
            int yaw = 0;
            if (!autopilot) {
                // 2026-12-24 用户定稿：主世界与虚空统一 —— WASD 控制火箭俯仰/偏航（镜头由鼠标控制）；
                // 方向键作为兼容别名同样可用。
                if (glfwPressed(mc, GLFW.GLFW_KEY_S) || glfwPressed(mc, GLFW.GLFW_KEY_UP)) {
                    pitch += 1; // 抬头
                }
                if (glfwPressed(mc, GLFW.GLFW_KEY_W) || glfwPressed(mc, GLFW.GLFW_KEY_DOWN)) {
                    pitch -= 1; // 低头
                }
                if (glfwPressed(mc, GLFW.GLFW_KEY_A) || glfwPressed(mc, GLFW.GLFW_KEY_LEFT)) {
                    yaw -= 1; // 左偏航
                }
                if (glfwPressed(mc, GLFW.GLFW_KEY_D) || glfwPressed(mc, GLFW.GLFW_KEY_RIGHT)) {
                    yaw += 1; // 右偏航
                }
            }
            int dThr = 0;
            if (glfwPressed(mc, GLFW.GLFW_KEY_Z) && throttle < 100) {
                dThr += 2;
            }
            if (glfwPressed(mc, GLFW.GLFW_KEY_X) && throttle > 0) {
                dThr -= 2;
            }
            PacketDistributor.sendToServer(new LunarControlPayload(rocketId, dThr, pitch, yaw));
        }
        stageWasDown = stageDown;
        apWasDown = apDown;
        escapeWasDown = escDown;
    }

    /** EVA 客户端 tick：保持无重力飞行速度 + 与火箭真实碰撞体积（胶囊体）推出。 */
    private static void evaClientTick(Minecraft mc) {
        if (mc.player == null || mc.level == null) {
            return;
        }
        mc.player.getAbilities().setFlyingSpeed(0.04F);
        me.moltea.newhorizon.rocket.LunarFlight.State st = VoidClient.state();
        if (st == null) {
            return;
        }
        me.moltea.newhorizon.rocket.RocketKind kind = "proton".equalsIgnoreCase(VoidClient.kind())
                ? me.moltea.newhorizon.rocket.RocketKind.PROTON
                : me.moltea.newhorizon.rocket.RocketKind.LUNAR;
        double[] fix = me.moltea.newhorizon.rocket.VoidEvaGeometry.pushOut(
                mc.player.getX(), mc.player.getY(), mc.player.getZ(), st, kind, VoidClient.stageMask());
        if (fix != null) {
            mc.player.setPos(fix[0], fix[1], fix[2]);
            mc.player.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        }
    }

    private static void handleComputerKey(Minecraft mc, LunarRocketEntity rocket, int rocketId, int key) {
        me.moltea.newhorizon.network.LunarComputerPayload.send(rocketId,
                switch (key) {
                    case 1 -> me.moltea.newhorizon.network.LunarComputerPayload.ACT_ORBIT;
                    case 2 -> me.moltea.newhorizon.network.LunarComputerPayload.ACT_COORD;
                    case 3 -> me.moltea.newhorizon.network.LunarComputerPayload.ACT_PLANET;
                    // 2026-12-26：数字键 4 = 对接程序（与 HUD 第 4 个程序瓦片一致）；Shift+4 仍为切换「起点」
                    case 4 -> mc.player != null && mc.player.isShiftKeyDown()
                            ? me.moltea.newhorizon.network.LunarComputerPayload.ACT_TOGGLE_FROM_ORBIT
                            : me.moltea.newhorizon.network.LunarComputerPayload.ACT_DOCK;
                    case 5 -> me.moltea.newhorizon.network.LunarComputerPayload.ACT_OPEN_SELECT;
                    case 6 -> me.moltea.newhorizon.network.LunarComputerPayload.ACT_EXECUTE;
                    case 7 -> me.moltea.newhorizon.network.LunarComputerPayload.ACT_RETURN;
                    default -> me.moltea.newhorizon.network.LunarComputerPayload.ACT_OPEN_SELECT;
                });
        if (key == 2 || key == 3 || key == 5) {
            // 打开星图选目标：点星球 = 目的地星球；点地球表面 = 坐标点对点目标
            FlightSource src = rocket != null
                    ? new RocketFlightSource(rocket) : VoidFlightSource.INSTANCE;
            mc.setScreen(me.moltea.newhorizon.client.map.StarMapScreen.forComputer(src));
        }
    }

    private static void handleLeavePress(int rocketId) {
        int need = requiredLeavePresses(Minecraft.getInstance());
        if (confirmCount <= 0) {
            confirmCount = 1;
        } else {
            confirmCount++;
        }
        confirmTicksLeft = CONFIRM_WINDOW_TICKS;
        if (confirmCount >= need) {
            PacketDistributor.sendToServer(new LunarSeatActionPayload(rocketId, LunarSeatActionPayload.ACTION_LEAVE));
            resetConfirm();
        }
    }

    /** 太空 EVA 回舱：靠近火箭右键锁定 → 按空格确认发送 ACTION_LEAVE（服务端 EVA→驾驶舱）。 */
    private static void handleEvaReturn(Minecraft mc, int rocketId) {
        if (mc.screen != null || mc.player == null || mc.level == null || mc.getWindow() == null) {
            return;
        }
        boolean near = nearRocket(mc);
        boolean rmb = GLFW.glfwGetMouseButton(mc.getWindow().getWindow(), GLFW.GLFW_MOUSE_BUTTON_RIGHT) == GLFW.GLFW_PRESS;
        if (near && rmb && !evaRmbWasDown) {
            evaReturnArmed = true;
            evaReturnTicksLeft = 100;
        }
        evaRmbWasDown = rmb;
        boolean space = glfwPressed(mc, GLFW.GLFW_KEY_SPACE);
        if (evaReturnArmed) {
            if (!near) {
                evaReturnArmed = false;
                evaReturnTicksLeft = 0;
            } else if (space && !evaSpaceWasDown) {
                PacketDistributor.sendToServer(new LunarSeatActionPayload(rocketId, LunarSeatActionPayload.ACTION_LEAVE));
                evaReturnArmed = false;
                evaReturnTicksLeft = 0;
            } else if (--evaReturnTicksLeft <= 0) {
                evaReturnArmed = false;
                evaReturnTicksLeft = 0;
            }
        }
        evaSpaceWasDown = space;
    }

    private static boolean nearRocket(Minecraft mc) {
        if (mc.player == null) {
            return false;
        }
        me.moltea.newhorizon.rocket.LunarFlight.State st = VoidClient.state();
        if (st == null) {
            return false;
        }
        me.moltea.newhorizon.rocket.RocketKind kind = "proton".equalsIgnoreCase(VoidClient.kind())
                ? me.moltea.newhorizon.rocket.RocketKind.PROTON
                : me.moltea.newhorizon.rocket.RocketKind.LUNAR;
        return me.moltea.newhorizon.rocket.VoidEvaGeometry.nearRocket(
                mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                st, kind, VoidClient.stageMask(), 2.4);
    }

    private static void resetConfirm() {
        confirmCount = 0;
        confirmTicksLeft = 0;
    }

    private static void clearKeys(Minecraft mc) {
        for (int i = 0; i < LEAVE_KEYS.length; i++) {
            leaveWasDown[i] = glfwPressed(mc, LEAVE_KEYS[i]);
        }
        stageWasDown = glfwPressed(mc, GLFW.GLFW_KEY_SPACE);
        apWasDown = glfwPressed(mc, GLFW.GLFW_KEY_C);
        chatTWasDown = glfwPressed(mc, GLFW.GLFW_KEY_T);
        chatSlashWasDown = glfwPressed(mc, GLFW.GLFW_KEY_SLASH);
        viewWasDown = glfwPressed(mc, KEY_VIEW);
        mapWasDown = glfwPressed(mc, KEY_STARMAP);
        chuteWasDown = glfwPressed(mc, KEY_CHUTE);
        dockWasDown = glfwPressed(mc, KEY_DOCK);
        transferWasDown = glfwPressed(mc, KEY_TRANSFER);
        gearWasDown = glfwPressed(mc, KEY_GEAR);
        escapeWasDown = glfwPressed(mc, KEY_ESCAPE);
        escapeClickWasDown = mc.mouseHandler != null
                && GLFW.glfwGetMouseButton(mc.getWindow().getWindow(), GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
        warpUpWasDown = glfwPressed(mc, KEY_WARP_UP);
        warpDownWasDown = glfwPressed(mc, KEY_WARP_DOWN);
        int[] numKeys = {GLFW.GLFW_KEY_1, GLFW.GLFW_KEY_2, GLFW.GLFW_KEY_3,
                GLFW.GLFW_KEY_4, GLFW.GLFW_KEY_5, GLFW.GLFW_KEY_6, GLFW.GLFW_KEY_7};
        for (int i = 0; i < 7; i++) {
            numWasDown[i] = glfwPressed(mc, numKeys[i]);
        }
    }

    private static LunarRocketEntity riddenRocket(Minecraft mc) {
        if (mc.player == null) {
            return null;
        }
        if (mc.player.getVehicle() instanceof LunarRocketEntity rocket && !rocket.isDebris()) {
            return rocket;
        }
        return null;
    }

    private static boolean glfwPressed(Minecraft mc, int key) {
        return mc.getWindow() != null && GLFW.glfwGetKey(mc.getWindow().getWindow(), key) == GLFW.GLFW_PRESS;
    }

    /** GUI 图层入口（NHClientEvents 注册的 new_horizoncore:lunar_seat_hud）：交给实时飞行 HUD。 */
    public static void renderHud(GuiGraphics gfx, DeltaTracker delta) {
        // 虚空飞行：先画实机实时三渲二火箭（自由镜头），HUD 叠在上面
        me.moltea.newhorizon.client.fx.VoidRocketView.render(gfx);
        LunarFlightHud.render(gfx, delta);
    }
}
