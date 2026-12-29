package me.moltea.newhorizon.ltx;

import liedge.limacore.network.sync.AutomaticDataWatcher;
import liedge.limacore.network.sync.DataWatcherHolder;
import liedge.limacore.registry.game.LimaCoreNetworkSerializers;
import liedge.ltxindustries.blockentity.AssemblerBlockEntity;
import liedge.ltxindustries.blockentity.AutoFabricatorBlockEntity;
import net.minecraft.util.Mth;

/**
 * LTX 两台机器的电路配置在菜单通道上的公共接线：
 * <ul>
 *   <li>菜单打开时把机器电路号同步到客户端（LimaDataWatcher）；</li>
 *   <li>客户端点选编号后走菜单自带的 custom button 数据（id 77），
 *       由 {@code LTXLimaMenuMixin} 在服务端截获并写回方块实体。</li>
 * </ul>
 */
public final class LTXCircuitMenuSupport {

    /** 菜单 custom button 通道里的电路设置按钮 id（避开 LTX 已用的 0/1/2/3）。 */
    public static final int CIRCUIT_BUTTON_ID = 77;

    private LTXCircuitMenuSupport() {
    }

    /** 只有这两台目标的方块实体才挂电路配置（其它 LTX 机器不受影响）。 */
    public static boolean isSupported(Object ctx) {
        return ctx instanceof AssemblerBlockEntity || ctx instanceof AutoFabricatorBlockEntity;
    }

    /** 在菜单 defineDataWatchers 末尾调用：给支持的机器注册电路号同步。 */
    public static void registerWatcher(DataWatcherHolder.DataWatcherCollector collector, Object ctx) {
        if (isSupported(ctx) && ctx instanceof LTXCircuitHolder holder) {
            collector.register(AutomaticDataWatcher.keepSynced(
                    LimaCoreNetworkSerializers.VAR_INT.get(), holder::nh$getCircuit, holder::nh$setCircuit));
        }
    }

    /** 服务端收到选号：写入方块实体（lima watcher 会在随后的 tick 自动同步回客户端）。 */
    public static void apply(Object ctx, int value) {
        if (isSupported(ctx) && ctx instanceof LTXCircuitHolder holder) {
            holder.nh$setCircuit(Mth.clamp(value, 0, LTXCircuitHolder.MAX));
        }
    }
}
