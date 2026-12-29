package me.moltea.newhorizon.ltx;

/**
 * LTX（liedge.ltxindustries）两台机器共用的「编程电路」存储接口。
 *
 * <p>实际字段由 {@code LTXProductionMachineMixin} 注入到
 * {@code ProductionMachineBlockEntity}（AssemblerBlockEntity 与
 * AutoFabricatorBlockEntity 的共同祖先），并随方块实体 NBT 一起存读。</p>
 */
public interface LTXCircuitHolder {

    /** 编号范围：0 = 不限，1..33 = 只跑该号配方（2026-12-27 扩到 33，给 HV 自动驾驶火箭电脑）。 */
    int MAX = 33;

    /** 存进方块实体 NBT 的键（老存档没有该键 = 0 = 不限）。 */
    String NBT_KEY = "programmed_circuit";

    int nh$getCircuit();

    void nh$setCircuit(int value);
}
