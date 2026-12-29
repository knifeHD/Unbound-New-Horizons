package me.moltea.newhorizon.rocket;

/**
 * 登月（LUNAR）火箭的四段分级模型清单。
 *
 * <p>与两处事实源对齐：
 * <ul>
 *   <li>{@code F:/Unbound/adastra_ref/proto/lunar_rocket_stages.json}（offset_px / jettison）；</li>
 *   <li>{@code kubejs/assets/unbound/geo/rocket/lunar_rocket_&lt;id&gt;.geo.json} 等四段资源。</li>
 * </ul>
 *
 * <p>四段 geo 立方体是「局部坐标」（各段自身底部 y=0 起算），拼成整箭时按
 * {@link #offsetPx} 向上平移（1 格 = 16px）。root 骨骼的 pivot 只是旋转中心，
 * 不会移动几何，所以堆叠全靠渲染时的 y 平移。总装高度 229px ≈ 14.31 格。
 */
public enum LunarStageSpec {

    /** 一级：4 喷口发动机 + 尾翼 + 灯 + 一级燃料箱。 */
    STAGE1(0, 0, 1, 88, "lunar_rocket_stage1", true),
    /** 二级：二级发动机（含尾焰）+ 二级燃料箱 + 仪器舱环 + 两个模块挂点。 */
    STAGE2(1, 72, 2, 158, "lunar_rocket_stage2", true),
    /** 载人飞船段（返回舱）：永不抛离。 */
    STAGE3(2, 156, 4, 176, "lunar_rocket_stage3", false),
    /** 逃逸塔：整箭最高段，抛离顺序第一。 */
    TOWER(3, 179, 8, 229, "lunar_rocket_tower", true);

    /** 全部分级都在（满箭）。 */
    public static final int ALL = 0xF;

    /** 抛离顺序：逃逸塔 → 一级 → 二级；载人段不抛。 */
    public static final LunarStageSpec[] JETTISON_ORDER = {TOWER, STAGE1, STAGE2};

    /** 渲染槽位 0..3。 */
    public final int index;
    /** 整箭中的底部偏移（像素，1 格 = 16px）。 */
    public final int offsetPx;
    /** 分级位掩码（同步数据 STAGES 用）。 */
    public final int bit;
    /** 该段顶部在整箭里的高度（像素），用于计算实体包围盒高度。 */
    public final int topPx;
    /** 资源名：{@code unbound:geo/rocket/<modelId>.geo.json} 等。 */
    public final String modelId;
    /** 备注（调试用）。 */
    public final boolean jettisonable;

    LunarStageSpec(int index, int offsetPx, int bit, int topPx, String modelId, boolean jettisonable) {
        this.index = index;
        this.offsetPx = offsetPx;
        this.bit = bit;
        this.topPx = topPx;
        this.modelId = modelId;
        this.jettisonable = jettisonable;
    }

    public float offsetBlocks() {
        return offsetPx / 16.0F;
    }

    public static LunarStageSpec byBit(int bit) {
        for (LunarStageSpec s : values()) {
            if (s.bit == bit) {
                return s;
            }
        }
        return null;
    }
}
