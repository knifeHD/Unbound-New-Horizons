package me.moltea.newhorizon.mbd.circuit;

/**
 * 由 {@code MBDRecipeCircuitTagMixin} 注入到 {@code MBDRecipe} 的字段访问器：
 * 把自动分配的编程电路号直接记在配方对象本体上（副本经 copy* 自动继承），
 * 运行期判定不再依赖 recipe.id / HashSet / 签名猜测。
 */
public interface CircuitTagged {

    /** 本配方被分配的电路号（0 = 未分配）。 */
    int nh$getCircuitTag();

    void nh$setCircuitTag(int value);
}
