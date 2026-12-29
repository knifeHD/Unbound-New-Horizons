package me.moltea.newhorizon.network;

import com.lowdragmc.mbd2.api.blockentity.IMachineBlockEntity;
import com.lowdragmc.mbd2.api.machine.IMachine;
import com.lowdragmc.mbd2.common.machine.MBDMachine;
import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.block.IceMelterBlockEntity;
import me.moltea.newhorizon.ltx.LTXCircuitHolder;
import me.moltea.newhorizon.mbd.circuit.MachineCircuit;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * 编程电路选号包：客户端选完号 → 服务端直接按方块坐标找到机器并写入电路号。
 *
 * <p>为什么不用界面自带的按钮 RPC：
 * LDlib2 的 {@code setOnServerClick} 把事件塞进 {@code UISyncManager} 的 RPC 事件表，
 * 客户端/服务端两边的事件按 UI 树遍历顺序逐个编号，只要有一侧多挂/少挂一个 RPC 事件，
 * 编号就整体错位（点了没反应或点到别的处理器）；LimaCore 的 custom button 数据同样要经过
 * 菜单对象与序列化器。改走独立的自定义包后，只依赖「坐标 + 编号」两样东西，
 * 与界面框架的变化完全解耦。</p>
 */
public record SetCircuitPayload(BlockPos pos, int value) implements CustomPacketPayload {

    public static final Type<SetCircuitPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "set_circuit"));

    public static final StreamCodec<RegistryFriendlyByteBuf, SetCircuitPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeBlockPos(payload.pos());
                buf.writeVarInt(payload.value());
            },
            buf -> new SetCircuitPayload(buf.readBlockPos(), buf.readVarInt()));

    /** 客户端入口：发一份选号包给服务端。 */
    public static void send(BlockPos pos, int value) {
        if (pos == null) {
            return;
        }
        PacketDistributor.sendToServer(new SetCircuitPayload(pos, value));
    }

    /** 服务端入口：按坐标落地到对应机器（MBD2 全机器 / LTX 两台机器 / 精英水冰熔水器）。 */
    public static void handle(SetCircuitPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            NewHorizonCore.LOG.info("[NH-Circuit] 选号包到达：pos={} value={} player={}", payload.pos(), payload.value(), player.getName().getString());
            ServerLevel level = player.serverLevel();
            BlockPos pos = payload.pos();
            if (pos == null || !level.isLoaded(pos)) {
                NewHorizonCore.LOG.warn("[NH-Circuit] 选号包丢弃：区块未加载 pos={}", pos);
                return;
            }
            // 防离屏滥用：只接受机器附近 12 格内的选号
            if (player.distanceToSqr(Vec3.atCenterOf(pos)) > 12.0 * 12.0) {
                NewHorizonCore.LOG.warn("[NH-Circuit] 选号包丢弃：距离过远 pos={} player={}", pos, player.blockPosition());
                return;
            }
            BlockEntity be = level.getBlockEntity(pos);
            if (be == null) {
                NewHorizonCore.LOG.warn("[NH-Circuit] 选号包丢弃：pos 无方块实体 pos={}", pos);
                return;
            }
            if (!(be instanceof IMachineBlockEntity) && !(be instanceof LTXCircuitHolder)
                    && !(be instanceof IceMelterBlockEntity melter && melter.tier() == IceMelterBlockEntity.Tier.ELITE)) {
                NewHorizonCore.LOG.warn("[NH-Circuit] 选号包丢弃：目标不是可编程机器 pos={} be={}", pos, be.getClass().getName());
                return;
            }
            int v = payload.value();
            if (be instanceof IMachineBlockEntity machineHolder) {
                IMachine meta = machineHolder.getMetaMachine();
                if (meta instanceof MBDMachine machine) {
                    int before = MachineCircuit.get(machine);
                    MachineCircuit.set(machine, v);
                    if (MachineCircuit.get(machine) != before) {
                        NewHorizonCore.LOG.info("[NH-Circuit] 选号包：MBD 机器 pos={} 电路 {} -> {}",
                                pos, before, MachineCircuit.get(machine));
                    }
                }
            } else if (be instanceof LTXCircuitHolder holder) {
                int before = holder.nh$getCircuit();
                holder.nh$setCircuit(v);
                if (holder.nh$getCircuit() != before) {
                    NewHorizonCore.LOG.info("[NH-Circuit] 选号包：LTX 机器 pos={} 电路 {} -> {}",
                            pos, before, holder.nh$getCircuit());
                }
            } else if (be instanceof IceMelterBlockEntity melter) {
                int before = melter.circuit();
                melter.setCircuit(v);
                if (melter.circuit() != before) {
                    NewHorizonCore.LOG.info("[NH-Circuit] 选号包：精英水冰熔水器 pos={} 电路 {} -> {}",
                            pos, before, melter.circuit());
                }
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
