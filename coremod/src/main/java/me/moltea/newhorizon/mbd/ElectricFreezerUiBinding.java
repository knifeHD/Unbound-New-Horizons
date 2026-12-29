package me.moltea.newhorizon.mbd;

import com.lowdragmc.lowdraglib2.gui.ui.UI;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Label;
import com.lowdragmc.mbd2.common.machine.MBDMachine;
import com.lowdragmc.mbd2.common.machine.definition.config.event.MachineUIEvent;
import java.util.List;
import java.util.function.IntSupplier;
import me.moltea.newhorizon.NewHorizonCore;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

/**
 * 「电力冷冻柜」GUI 状态行绑定：把保温状态（保温中 / 柜内无活体 / 电力不足）
 * 显示到界面里。与 {@link WaterIceHarvesterUiBinding} 同一套机制：
 * 模板里只放一个带 id 的空 Label，动态值由 {@code intValS2C} 同步。
 */
@EventBusSubscriber(modid = NewHorizonCore.MODID)
public final class ElectricFreezerUiBinding {

    /** 模板里状态主行的控件 id。 */
    public static final String STATUS_LABEL_ID = "ui:electric_freezer_status";
    /** 模板里状态说明行的控件 id（第二行，短文案防溢出）。 */
    public static final String STATUS_DETAIL_ID = "ui:electric_freezer_status_detail";

    private ElectricFreezerUiBinding() {
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onMachineUi(MachineUIEvent event) {
        final UI ui = event.getUi();
        final MBDMachine machine = event.getMachine();
        if (ui == null || machine == null
                || !ElectricFreezerMachine.ID.equals(machine.getDefinition().id())) {
            return;
        }
        final List<Label> labels = ui.selectId(STATUS_LABEL_ID, Label.class).toList();
        if (labels.isEmpty()) {
            return;
        }
        UiBind.bindRow(ui, STATUS_LABEL_ID, new IntSupplier[] {
                () -> ElectricFreezerMachine.status(machine),
        }, v -> ElectricFreezerMachine.statusText(v[0]));
        UiBind.bindRow(ui, STATUS_DETAIL_ID, new IntSupplier[] {
                () -> ElectricFreezerMachine.status(machine),
        }, v -> ElectricFreezerMachine.statusDetailText(v[0]));
    }
}
