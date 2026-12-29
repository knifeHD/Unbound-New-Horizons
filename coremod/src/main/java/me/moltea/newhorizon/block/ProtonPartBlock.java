package me.moltea.newhorizon.block;

import me.moltea.unbound.block.rocket.RocketComponentBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;

/**
 * 质子号结构件方块（10 个部件共用）。
 *
 * <p>只继承 <code>unbound</code> 的 {@link RocketComponentBlock}：
 * <ul>
 *   <li>空手右键 → 转发到核心方块（{@code unbound:interplanetary_rocket}）的交互；</li>
 *   <li>放下最后一块 → 自动尝试成型（由核心的 {@code completed} 判定）。</li>
 * </ul>
 *
 * <p>本身无 BE、无 tick、无容器；成型后这些方块会被核心统一替换为不可见的
 * {@code unbound:rocket_part}，外观改由核心 BE 画整枚质子号。
 * 放置期外观 = 自己的方块模型 + 贴图。
 */
public class ProtonPartBlock extends RocketComponentBlock {

    public ProtonPartBlock(BlockBehaviour.Properties properties) {
        super(properties);
    }
}
