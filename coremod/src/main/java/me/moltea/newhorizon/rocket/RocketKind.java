package me.moltea.newhorizon.rocket;

import me.moltea.unbound.rocket.RocketTier;

/**
 * 火箭型号（当前工作流：实体飞行 + 分级模型 + 星图/节点 + 外部表现层）。
 *
 * <ul>
 *   <li>{@link #LUNAR} 登月火箭（土星五号级）：四段分级模型 stage1 / stage2 / stage3（载人段）/ tower（逃逸塔）；</li>
 *   <li>{@link #PROTON} 质子号（质子-M，Unbound {@link RocketTier#INTERPLANETARY} 档，火星/金星两种载荷变体）：
 *       三段分级模型 stage1（6 助推束）/ stage2（芯级）/ stage3（三级 + 整流罩 + 载荷舱内）。</li>
 * </ul>
 *
 * <p>分级位掩码沿用工程的 {@code 1/2/4/8} 约定：推进级引擎索引 0/1/2 → bit 1/2/4，逃逸塔 bit 8（仅登月）。</p>
 */
public enum RocketKind {

    LUNAR(0, "lunar", "登月火箭", RocketTier.LUNAR, RocketSpec.LUNAR, new StageDef[]{
            new StageDef(0, "stage1", 0, 1, 88, "lunar_rocket_stage1", true, false, 0, "stage1"),
            new StageDef(1, "stage2", 72, 2, 158, "lunar_rocket_stage2", true, false, 1, "stage2"),
            new StageDef(2, "stage3", 156, 4, 176, "lunar_rocket_stage3", false, true, 2, "stage3"),
            new StageDef(3, "tower", 179, 8, 229, "lunar_rocket_tower", true, false, -1, "stage_tower"),
    }),

    PROTON(1, "proton", "质子号", RocketTier.INTERPLANETARY, RocketSpec.PROTON, new StageDef[]{
            new StageDef(0, "stage1", 0, 1, 176, "proton_%s_stage1", true, false, 0, "pstage1"),
            new StageDef(1, "stage2", 0, 2, 288, "proton_%s_stage2", true, false, 1, "pstage2"),
            new StageDef(2, "stage3", 288, 4, 436, "proton_%s_stage3", false, true, 2, "pstage3"),
            // 2026-12-22 用户补充：质子号整流罩顶上也有逃逸塔（灰色 + 四个小引擎），
            // 抛离顺序：先抛逃逸塔 → 再打开/抛离整流罩 → 一级 → 二级；三级载荷段永不抛离。
            new StageDef(3, "fairing", 288, 16, 467, "proton_%s_fairing", true, false, -1, "pfairing"),
            new StageDef(4, "tower", 288, 8, 479, "proton_%s_tower", true, false, -1, "ptower"),
    });

    /**
     * 一段分级模型定义。
     *
     * @param index        序号（登月：0/1/2/3；质子：0/1/2）
     * @param id           短名（日志/存档识别用）
     * @param offsetPx     整箭中的底部偏移（模型像素，1 格 = 16px）
     * @param bit          分级位掩码
     * @param topPx        该段顶部在整箭里的高度（像素，算包围盒）
     * @param modelTemplate 模型资源名（{@code unbound:geo/rocket/<modelId>.geo.json}）；含 {@code %s} 时按变体填 mars/venus
     * @param jettisonable 是否可抛离
     * @param cabin        是否含第一人称舱内骨骼（cabin / cabin_shell）
     * @param engineIndex  对应的引擎/推进剂索引（0/1/2）；非推进段（逃逸塔）为 -1
     * @param langKey      HUD 分级栏显示名的语言键后缀（gui.new_horizoncore.lunar_hud.&lt;langKey&gt;）
     */
    public record StageDef(int index, String id, int offsetPx, int bit, int topPx, String modelTemplate,
                           boolean jettisonable, boolean cabin, int engineIndex, String langKey) {
        public float offsetBlocks() {
            return offsetPx / 16.0F;
        }

        /** 按火箭变体解析模型名：质子号 0=火星（mars）、1=金星（venus）；登月火箭忽略变体。 */
        public String modelId(int variant) {
            if (modelTemplate.contains("%s")) {
                return String.format(modelTemplate, variant == 1 ? "venus" : "mars");
            }
            return modelTemplate;
        }
    }

    public final int id;
    public final String idName;
    public final String zhName;
    public final RocketTier tier;
    public final RocketSpec spec;
    private final StageDef[] stages;
    private final StageDef[] jettisonOrder;

    RocketKind(int id, String idName, String zhName, RocketTier tier, RocketSpec spec, StageDef[] stages) {
        this.id = id;
        this.idName = idName;
        this.zhName = zhName;
        this.tier = tier;
        this.spec = spec;
        this.stages = stages;
        if (id == 0) { // LUNAR：逃逸塔 → 一级 → 二级
            this.jettisonOrder = new StageDef[]{stages[3], stages[0], stages[1]};
        } else { // PROTON：逃逸塔 → 一级（整流罩随一级分离一并抛离）→ 二级
            this.jettisonOrder = new StageDef[]{stages[4], stages[0], stages[1]};
        }
    }

    public static RocketKind of(int id) {
        return id == PROTON.id ? PROTON : LUNAR;
    }

    /** 全部分级都在（满箭）时的位掩码：登月 0xF、质子号 0x7。 */
    public int allMask() {
        int m = 0;
        for (StageDef d : stages) {
            m |= d.bit;
        }
        return m;
    }

    public StageDef[] stages() {
        return stages;
    }

    /** 抛离顺序。 */
    public StageDef[] jettisonOrder() {
        return jettisonOrder;
    }

    /** 含第一人称舱内骨骼的那一段（载人回来舱 / 质子号载荷舱）。 */
    public StageDef cabinStage() {
        for (StageDef d : stages) {
            if (d.cabin) {
                return d;
            }
        }
        return stages[stages.length - 1];
    }

    /** 逃逸塔（登月火箭/质子号都有）；没有返回 null。 */
    public StageDef tower() {
        for (StageDef d : stages) {
            if (d.engineIndex < 0 && d.bit == 8) {
                return d;
            }
        }
        return null;
    }

    /** 整流罩（质子号有）；没有返回 null。 */
    public StageDef fairing() {
        for (StageDef d : stages) {
            if (d.engineIndex < 0 && d.bit == 16) {
                return d;
            }
        }
        return null;
    }

    public StageDef byBit(int bit) {
        for (StageDef d : stages) {
            if (d.bit == bit) {
                return d;
            }
        }
        return null;
    }

    public StageDef byEngineIndex(int engineIndex) {
        for (StageDef d : stages) {
            if (d.engineIndex == engineIndex) {
                return d;
            }
        }
        return null;
    }

    /** 位掩码 → 该状态下最高的顶部像素（算实体高度）。 */
    public int topPx(int mask) {
        int top = 0;
        for (StageDef d : stages) {
            if ((mask & d.bit) != 0) {
                top = Math.max(top, d.topPx);
            }
        }
        return top;
    }

    /** 位掩码 → 当前剩余箭体的最低底部像素（分级分离后重心/视觉基准下移，2026-12-22）。 */
    public int bottomPx(int mask) {
        int bottom = Integer.MAX_VALUE;
        for (StageDef d : stages) {
            if ((mask & d.bit) != 0) {
                bottom = Math.min(bottom, d.offsetPx);
            }
        }
        return bottom == Integer.MAX_VALUE ? 0 : bottom;
    }

    /** 剩余在地位分段栈的视觉重心（像素高度，底/顶中点）：渲染旋转支点、座位眼位与世界 Y 都用它。 */
    public float centerPx(int mask) {
        int top = topPx(mask);
        int bottom = bottomPx(mask);
        if (top <= bottom) {
            return bottom + 8.0F; // 异常/空栈：给一个保守中心
        }
        return (bottom + top) * 0.5F;
    }

    /** 剩余分段栈视觉重心（格，1 格 = 16px）。 */
    public float centerBlocks(int mask) {
        return centerPx(mask) / 16.0F;
    }

    /**
     * 登月火箭统一外观判定：落月整模（二级 + 三级 + 展开的四条着陆腿）是否应替换分段模型。
     *
     * <p>条件与维度无关（主世界实体 / 虚空装配 / 舱内机位 / 座位眼位共用同一套）：
     * 一级与逃逸塔都已抛离、二级与三级仍在位，且着陆腿已展开（或火箭从未起飞的地面静态展示态）。
     * 对应模型 {@code lunar_rocket_landed}，渲染时整体上移 56px 与整箭分段栈坐标对齐。</p>
     */
    public static boolean lunarLandedConfig(int mask, boolean gearDeployed, boolean launched) {
        int need = LUNAR.stages[1].bit | LUNAR.stages[2].bit;
        int forbid = LUNAR.stages[0].bit | LUNAR.stages[3].bit;
        return (mask & need) == need && (mask & forbid) == 0 && (gearDeployed || !launched);
    }
}
