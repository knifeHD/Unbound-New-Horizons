package me.moltea.newhorizon.mbd;

import com.lowdragmc.mbd2.api.capability.recipe.IO;
import com.lowdragmc.mbd2.common.trait.CapabilityIO;
import com.lowdragmc.mbd2.common.trait.ToggleAutoIO;

/**
 * IO 朝向统一布局（2026-12-21 用户定稿）。
 *
 * <p><b>背景</b>：玩家反馈「机器和所有接口都没有一个固定的自动弹出朝向，会很麻烦」。
 * 定稿规则：
 * <ul>
 *   <li><b>机器</b>（单方块整机）：自动弹出/推送一律<b>只走背面</b>（front 的对面），
 *       正面留给操作面（图案/窗口）；写入物品 tips。</li>
 *   <li><b>接口</b>（MV/LV/室内/T1/质子号口）：对外输入/输出<b>只走正面</b>
 *       （有图案的那一面）；图案贴图也只铺正面。
 *       {@code internal} 保持原 io —— 无方向查询（side=null）与配方 proxy 不受影响，
 *       配方逻辑走的是 {@code recipeHandlerIO}，与按面 CapabilityIO 无关（已核实 MBD2 源码）。</li>
 *   <li><b>接口主动推送</b>：输出口正面推（对着管道/皮带），能源输入口背面推
 *       （向机内并入，保留 2026-12-10 能源口语义）。</li>
 * </ul>
 *
 * <p><b>链路自洽</b>：机器背面弹出 → 贴在机器背面的接口正面收；接口与接口对接
 * 要面对面（正面相对）。MBD2 语义已核实：{@code AutoIO.getIO(front, side)} 的
 * {@code side} 是世界方向，{@code frontIO} 即机器朝向那一面、{@code backIO} 是对面。
 */
public final class NHIoLayout {

    private NHIoLayout() {
    }

    /** 机器自动输出：仅背面弹出/推送。 */
    public static void ejectBack(ToggleAutoIO autoIO) {
        autoIO.setAllIO(IO.NONE);
        autoIO.setBackIO(IO.OUT);
        autoIO.setEnable(true);
    }

    /** 接口对外能力：仅正面（internal 保留原 io，供无方向查询与配方 proxy）。 */
    public static void frontOnly(CapabilityIO capabilityIO, IO io) {
        capabilityIO.setAllIO(IO.NONE);
        capabilityIO.setFrontIO(io);
        capabilityIO.setInternal(io);
    }

    /** 接口主动推送：仅正面（对着接口图案面送出）。 */
    public static void pushFront(ToggleAutoIO autoIO) {
        autoIO.setAllIO(IO.NONE);
        autoIO.setFrontIO(IO.OUT);
        autoIO.setEnable(true);
    }

    /** 接口主动推送：仅背面（能源输入口向机内/主池并入）。 */
    public static void pushBack(ToggleAutoIO autoIO) {
        autoIO.setAllIO(IO.NONE);
        autoIO.setBackIO(IO.OUT);
        autoIO.setEnable(true);
    }
}
