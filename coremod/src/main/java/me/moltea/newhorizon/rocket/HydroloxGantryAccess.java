package me.moltea.newhorizon.rocket;

/** UNBOUND MK 系列加注塔（Gantry）的氢氧燃料侧罐扩展（由 mixin 实现并持久化）。 */
public interface HydroloxGantryAccess {
    boolean nhHydroloxMode();

    int nhHydroloxAmount();

    int nhHydroloxCapacity();

    boolean nhCanAcceptHydrolox();

    /** 注入氢氧燃料（mB）；execute=false 仅模拟。返回实际可接收/已接收量。 */
    int nhFillHydrolox(int amount, boolean execute);
}
