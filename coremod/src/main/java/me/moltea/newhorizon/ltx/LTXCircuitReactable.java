package me.moltea.newhorizon.ltx;

/**
 * 机器在电路号被玩家修改后需要立刻重查配方（由具体机器的 Mixin 实现）。
 */
public interface LTXCircuitReactable {

    void nh$onCircuitChanged();
}
