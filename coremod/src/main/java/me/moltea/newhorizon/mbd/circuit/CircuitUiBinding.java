package me.moltea.newhorizon.mbd.circuit;

import com.lowdragmc.lowdraglib2.gui.texture.ColorRectTexture;
import com.lowdragmc.lowdraglib2.gui.texture.SpriteTexture;
import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.data.Horizontal;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.lowdraglib2.gui.ui.event.HoverTooltips;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.mbd2.common.machine.MBDMachine;
import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.network.SetCircuitPayload;
import com.lowdragmc.mbd2.common.machine.definition.config.event.MachineUIEvent;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import org.appliedenergistics.yoga.YogaPositionType;

/**
 * 给<b>所有</b> MBD2 机器 GUI 挂「编程电路」控件（2026-12-20）。
 *
 * <p>位置：贴在面板左下外缘的 20x20 小标签（向左伸出，不挡任何背包/快捷栏格子）。
 * 点标签弹出 0~34 的选择面板（0 = 不限，1~34 = 只跑该编号的配方），点数字即生效并关闭。</p>
 *
 * <p>为什么在 {@link MachineUIEvent} 里动态挂：MBD2 在 {@code MBDMachine.createUI} 里
 * 先套模板、绑 trait / recipe-logic，再 post 这个事件；此时拿到的 UI 在客户端和服务端都
 * 已经建好（菜单构造器双端各调一次 createUI），所以服务端点击监听（setOnServerClick）
 * 与客户端 TICK 刷新都能正常工作，且多块机器主控、我们自己的各种机器一律通吃。</p>
 */
@EventBusSubscriber(modid = "new_horizoncore")
public final class CircuitUiBinding {

    /** 左下标签按钮 id。 */
    public static final String WIDGET_ID = "ui:nh_circuit_widget";
    /** 选号弹出面板 id。 */
    public static final String POPUP_ID = "ui:nh_circuit_popup";
    /** 选号格子 id 前缀（后接编号 0..34）。 */
    public static final String OPT_ID_PREFIX = "ui:nh_circuit_opt_";

    private static final ResourceLocation TAB_BASE = rl("textures/gui/nh_circuit_tab.png");
    private static final ResourceLocation TAB_HOVER = rl("textures/gui/nh_circuit_tab_hover.png");
    private static final ResourceLocation TAB_PRESSED = rl("textures/gui/nh_circuit_tab_pressed.png");
    private static final ResourceLocation CELL_BASE = rl("textures/gui/nh_circuit_cell_base.png");
    private static final ResourceLocation CELL_HOVER = rl("textures/gui/nh_circuit_cell_hover.png");
    private static final ResourceLocation CELL_PRESSED = rl("textures/gui/nh_circuit_cell_pressed.png");

    /** 弹出面板几何：6 列 x 6 行（35 个格子：0~34，仍放得下）。 */
    private static final float POPUP_W = 142.0F;
    private static final float POPUP_H = 141.0F;
    private static final float POPUP_LEFT = 17.0F;
    private static final float POPUP_BOTTOM = 7.0F;
    private static final int COLS = 6;
    private static final float CELL_W = 20.0F;
    private static final float CELL_H = 18.0F;
    private static final float CELL_X0 = 6.0F;
    private static final float CELL_Y0 = 17.0F;
    private static final float CELL_GAP_X = 2.0F;
    private static final float CELL_GAP_Y = 2.0F;

    private CircuitUiBinding() {
    }

    private static ResourceLocation rl(String path) {
        return ResourceLocation.fromNamespaceAndPath("new_horizoncore", path);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onMachineUi(MachineUIEvent event) {
        final UI ui = event.getUi();
        final MBDMachine machine = event.getMachine();
        if (ui == null || machine == null) {
            return;
        }
        final UIElement root = ui.getRootElement();
        if (root == null) {
            return;
        }
        // 同一 UI 只挂一次（事件可能被重复 post / 其它监听器重建）
        if (ui.selectId(WIDGET_ID).findAny().isPresent()) {
            return;
        }

        final Button[] cells = new Button[MachineCircuit.MAX + 1];
        final UIElement popup = buildPopup(machine, cells);
        final Button widget = buildWidget(machine, popup);
        root.addChild(widget);
        root.addChild(popup);
    }

    // ── 左下标签 ──────────────────────────────────────────────

    private static Button buildWidget(MBDMachine machine, UIElement popup) {
        final Button widget = new Button();
        widget.setId(WIDGET_ID);
        widget.noText();
        widget.buttonStyle(s -> s
                .baseTexture(SpriteTexture.of(TAB_BASE))
                .hoverTexture(SpriteTexture.of(TAB_HOVER))
                .pressedTexture(SpriteTexture.of(TAB_PRESSED)));
        // 贴面板左下外缘：向左伸出 20px，底边与面板底部齐平（1px 边距）
        widget.layout(l -> l.positionType(YogaPositionType.ABSOLUTE)
                .left(-20.0F).bottom(1.0F).width(20.0F).height(20.0F).paddingAll(0.0F));
        widget.style(s -> s.zIndex(200));

        // 右下角深色小牌 + 数字：电路板上必须清楚标出当前编号
        UIElement badge = rect(9.5F, 9.5F, 10.0F, 9.5F, 0xE0101010);
        badge.style(s -> s.zIndex(1));
        widget.addChild(badge);

        final Label num = new Label();
        num.setValue(Component.literal("0"));
        num.textStyle(ts -> ts.fontSize(8.0F).textColor(0xFFFFE95C).textShadow(false)
                .textAlignHorizontal(Horizontal.CENTER));
        num.layout(l -> l.positionType(YogaPositionType.ABSOLUTE)
                .left(9.5F).top(10.0F).width(10.0F).height(8.5F));
        num.setAllowHitTest(false);
        num.style(s -> s.zIndex(2));
        widget.addChild(num);

        // 左键：开/关选号面板（客户端行为）
        widget.setOnClick(e -> {
            boolean show = !popup.isDisplayed();
            NewHorizonCore.LOG.info("[NH-Circuit] 标签点击：pos={} client={} 展开={}", machine.getPos(),
                    machine.getLevel() != null && machine.getLevel().isClientSide, show);
            popup.setDisplay(show);
            if (show) {
                syncHighlight(machine, popup);
            }
        });

        // 数字刷新 + 选中格子高亮（挂在标签本体上：弹出面板收起时也会 tick；只在实际变化时写样式）
        final int[] last = {-1};
        widget.addEventListener(UIEvents.TICK, e -> {
            int cur = MachineCircuit.get(machine);
            if (cur != last[0]) {
                last[0] = cur;
                num.setValue(Component.literal(String.valueOf(cur)));
                if (popup.isDisplayed()) {
                    syncHighlight(machine, popup);
                }
            }
        });

        // 悬停说明（每帧按当前号现拼）
        widget.addEventListener(UIEvents.HOVER_TOOLTIPS, e -> {
            int cur = MachineCircuit.get(machine);
            List<Component> lines = new ArrayList<>();
            if (cur == 0) {
                lines.add(Component.translatable("gui.new_horizoncore.circuit.tooltip.off"));
            } else {
                lines.add(Component.translatable("gui.new_horizoncore.circuit.tooltip.on", cur));
            }
            lines.add(Component.translatable("gui.new_horizoncore.circuit.tooltip.hint"));
            e.hoverTooltips = new HoverTooltips(lines, null, null, null);
            e.stopPropagation();
        });
        return widget;
    }

    // ── 选号弹出面板 ──────────────────────────────────────────

    private static UIElement buildPopup(MBDMachine machine, Button[] cells) {
        final UIElement popup = new UIElement();
        popup.setId(POPUP_ID);
        popup.layout(l -> l.positionType(YogaPositionType.ABSOLUTE)
                .left(POPUP_LEFT).bottom(POPUP_BOTTOM).width(POPUP_W).height(POPUP_H));
        popup.style(s -> s.backgroundTexture(new ColorRectTexture(0xFF373737)).zIndex(500));
        popup.setDisplay(false);

        // 内胆面板灰 + 原版高光/阴影边
        popup.addChild(rect(1.0F, 1.0F, POPUP_W - 2.0F, POPUP_H - 2.0F, 0xFFC6C6C6));
        popup.addChild(rect(1.0F, 1.0F, POPUP_W - 2.0F, 1.0F, 0xFFFFFFFF));
        popup.addChild(rect(1.0F, 1.0F, 1.0F, POPUP_H - 2.0F, 0xFFFFFFFF));
        popup.addChild(rect(1.0F, POPUP_H - 2.0F, POPUP_W - 2.0F, 1.0F, 0xFF8B8B8B));
        popup.addChild(rect(POPUP_W - 2.0F, 1.0F, 1.0F, POPUP_H - 2.0F, 0xFF8B8B8B));

        Label title = new Label();
        title.setValue(Component.translatable("gui.new_horizoncore.circuit.title"));
        title.textStyle(ts -> ts.fontSize(8.0F).textColor(0xFF404040).textShadow(false)
                .textAlignHorizontal(Horizontal.LEFT));
        title.layout(l -> l.positionType(YogaPositionType.ABSOLUTE)
                .left(6.0F).top(4.0F).width(84.0F).height(9.0F));
        title.setAllowHitTest(false);
        popup.addChild(title);

        Label zero = new Label();
        zero.setValue(Component.translatable("gui.new_horizoncore.circuit.zero_any"));
        zero.textStyle(ts -> ts.fontSize(7.0F).textColor(0xFF606060).textShadow(false)
                .textAlignHorizontal(Horizontal.RIGHT));
        zero.layout(l -> l.positionType(YogaPositionType.ABSOLUTE)
                .left(88.0F).top(5.0F).width(48.0F).height(8.0F));
        zero.setAllowHitTest(false);
        popup.addChild(zero);

        for (int n = 0; n <= MachineCircuit.MAX; n++) {
            final int value = n;
            final int idx = n;
            final int col = idx % COLS;
            final int row = idx / COLS;

            final Button cell = new Button();
            cell.setId(OPT_ID_PREFIX + n);
            cell.setText(String.valueOf(n));
            cell.textStyle(ts -> ts.fontSize(9.0F).textColor(0xFF262626).textShadow(false)
                    .textAlignHorizontal(Horizontal.CENTER));
            cell.buttonStyle(s -> s
                    .baseTexture(SpriteTexture.of(CELL_BASE))
                    .hoverTexture(SpriteTexture.of(CELL_HOVER))
                    .pressedTexture(SpriteTexture.of(CELL_PRESSED)));
            cell.layout(l -> l.positionType(YogaPositionType.ABSOLUTE)
                    .left(CELL_X0 + col * (CELL_W + CELL_GAP_X))
                    .top(CELL_Y0 + row * (CELL_H + CELL_GAP_Y))
                    .width(CELL_W).height(CELL_H).paddingAll(0.0F));

            // 只在客户端响应点击：关面板并用独立选号包通知服务端（不依赖 LDlib2 的界面 RPC 编号）
            cell.setOnClick(e -> {
                boolean client = machine.getLevel() != null && machine.getLevel().isClientSide;
                NewHorizonCore.LOG.info("[NH-Circuit] 选号格点击（onClick）：value={} pos={} client={}", value, machine.getPos(), client);
                popup.setDisplay(false);
                if (client) {
                    sendOnce(machine.getPos(), value);
                }
            });
            // 双保险：直接监听 mouseDown（Button 自身就是靠这个事件驱动，必然可达），同一次点击去重只发一包
            cell.addEventListener("mouseDown", e -> {
                if (e.button != 0) {
                    return;
                }
                boolean client = machine.getLevel() != null && machine.getLevel().isClientSide;
                if (client) {
                    popup.setDisplay(false);
                    sendOnce(machine.getPos(), value);
                }
            });

            cell.addEventListener(UIEvents.HOVER_TOOLTIPS, e -> {
                Component line = value == 0
                        ? Component.translatable("gui.new_horizoncore.circuit.cell_zero")
                        : Component.translatable("gui.new_horizoncore.circuit.cell_n", value);
                e.hoverTooltips = new HoverTooltips(List.of(line), null, null, null);
                e.stopPropagation();
            });

            cells[n] = cell;
            popup.addChild(cell);
        }
        return popup;
    }

    // ── 小工具 ────────────────────────────────────────────────

    private static void syncHighlight(MBDMachine machine, UIElement popup) {
        if (popup == null) {
            return;
        }
        int cur = MachineCircuit.get(machine);
        for (UIElement child : childrenOf(popup)) {
            String id = child.getId();
            if (id == null || !id.startsWith(OPT_ID_PREFIX)) {
                continue;
            }
            int n;
            try {
                n = Integer.parseInt(id.substring(OPT_ID_PREFIX.length()));
            } catch (NumberFormatException ex) {
                continue;
            }
            if (child instanceof Button b) {
                int color = n == cur ? 0xFFB01717 : 0xFF262626;
                b.textStyle(ts -> ts.textColor(color));
            }
        }
    }

    private static long lastSendAt;
    private static String lastSendKey;

    /** 同一次点击可能同时触发 onClick 与 mouseDown：100ms 内同坐标同编号只发一包。 */
    private static void sendOnce(net.minecraft.core.BlockPos pos, int value) {
        long now = System.nanoTime();
        String key = pos + ":" + value;
        if (key.equals(lastSendKey) && now - lastSendAt < 100_000_000L) {
            return;
        }
        lastSendKey = key;
        lastSendAt = now;
        NewHorizonCore.LOG.info("[NH-Circuit] 客户端发送选号包：pos={} value={}", pos, value);
        SetCircuitPayload.send(pos, value);
    }

    private static List<UIElement> childrenOf(UIElement element) {
        // UIElement.getChildren() 返回不可变列表；直接遍历
        return element.getChildren();
    }

    private static UIElement rect(float x, float y, float w, float h, int color) {
        UIElement el = new UIElement();
        el.layout(l -> l.positionType(YogaPositionType.ABSOLUTE).left(x).top(y).width(w).height(h));
        el.style(s -> s.backgroundTexture(new ColorRectTexture(color)));
        el.setAllowHitTest(false);
        return el;
    }
}
