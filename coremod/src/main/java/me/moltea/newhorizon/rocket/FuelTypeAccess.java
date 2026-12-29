package me.moltea.newhorizon.rocket;

/** 火箭核心方块（unbound RocketBlockEntity）的燃料种类扩展（由 mixin 实现并持久化）。 */
public interface FuelTypeAccess {
    int nhFuelType();

    void nhSetFuelType(int type);
}
