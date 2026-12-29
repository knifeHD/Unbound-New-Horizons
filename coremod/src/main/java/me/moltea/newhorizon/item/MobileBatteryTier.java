package me.moltea.newhorizon.item;

/** 移动电池三档容量（2026-12-13 定稿，2026-12-18 新增大型档）。 */
public enum MobileBatteryTier {
    /** 小型移动电池：10000 FE（1 万 FE）。 */
    SMALL(10_000),
    /** 中型移动电池：25000 FE（2.5 万 FE）。 */
    MEDIUM(25_000),
    /** 大型移动电池：100000 FE（10 万 FE，中型 4 倍）。 */
    LARGE(100_000),
    /** 能量球（2026-12-27）：超大型电池，300000 FE（大型 100000 × 3）。 */
    ORB(300_000);

    private final int capacity;

    MobileBatteryTier(int capacity) {
        this.capacity = capacity;
    }

    public int capacity() {
        return capacity;
    }
}
