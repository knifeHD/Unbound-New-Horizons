package me.moltea.newhorizon.block;

import me.moltea.newhorizon.registry.NHBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 组装车间设备方块实体（机械臂 / 传送带 / 焊枪共用，2026-12-27）。
 *
 * <p>与 {@link RotorBlockEntity} 同一套同步思路：服务端只发「是否在工作」与「朝向」，
 * 客户端自己缓动 + 积分动画相位，因此只在开机 / 停机 / 换向时发包。
 * 服务端本身也跑一个心跳：超过 100t 没被主控点名就退回普通方块外观。
 */
public class WorkshopGearBlockEntity extends BlockEntity {

    /** 心跳超时（tick）：5 秒没被主控点名就自己卸下 3D。 */
    private static final long PING_TIMEOUT = 100L;
    /** 客户端工作强度趋近目标的缓动系数。 */
    private static final float EASE = 0.08F;

    /** 模型正面朝向（世界系水平方向）：机械臂/焊枪 = 指向传送带；传送带 = 带线方向。 */
    private Direction facing = Direction.NORTH;
    /** 目标工作状态（服务端写，客户端读）。 */
    private boolean active;
    /** 服务端心跳：最后一次被主控点名的 gameTime。 */
    private long ping;

    /** 客户端：当前工作强度 0..1（缓动）。 */
    private float motion;
    /** 客户端：累计动画相位（tick）。 */
    private float phase;

    public WorkshopGearBlockEntity(BlockPos pos, BlockState state) {
        super(NHBlockEntities.WORKSHOP_GEAR.get(), pos, state);
    }

    // ---------------- 主控 → 设备 ----------------

    /** 主控认领：切到 3D 外观并写入朝向。 */
    public void assemble(Direction newFacing) {
        final Level level = this.level;
        if (level == null || level.isClientSide) {
            return;
        }
        final boolean facingChanged = this.facing != newFacing;
        this.facing = newFacing;
        final BlockState state = getBlockState();
        if (state.getBlock() instanceof WorkshopGearBlock && !state.getValue(WorkshopGearBlock.ASSEMBLED)) {
            level.setBlock(worldPosition, state.setValue(WorkshopGearBlock.ASSEMBLED, Boolean.TRUE),
                    Block.UPDATE_CLIENTS);
        }
        if (facingChanged) {
            setChanged();
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    /** 主控放手 / 心跳超时：退回普通方块外观。 */
    public void disassemble() {
        final Level level = this.level;
        active = false;
        ping = 0L;
        motion = 0.0F;
        phase = 0.0F;
        if (level == null || level.isClientSide) {
            return;
        }
        final BlockState state = getBlockState();
        if (state.getBlock() instanceof WorkshopGearBlock && state.getValue(WorkshopGearBlock.ASSEMBLED)) {
            level.setBlock(worldPosition, state.setValue(WorkshopGearBlock.ASSEMBLED, Boolean.FALSE),
                    Block.UPDATE_CLIENTS);
        }
        setChanged();
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    /** 主控点名：刷心跳 + 设置是否在工作。 */
    public void serve(boolean working) {
        final Level level = this.level;
        if (level == null) {
            return;
        }
        ping = level.getGameTime();
        if (active != working) {
            active = working;
            setChanged();
            if (!level.isClientSide) {
                level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
            }
        }
    }

    // ---------------- tick ----------------

    public void tick() {
        final Level level = this.level;
        if (level == null) {
            return;
        }
        if (level.isClientSide) {
            final float target = active ? 1.0F : 0.0F;
            motion += (target - motion) * EASE;
            if (Math.abs(target - motion) < 0.01F) {
                motion = target;
            }
            phase += motion;
            if (phase >= 72000.0F) {
                phase -= 72000.0F;
            }
        } else if (level.getGameTime() - ping > PING_TIMEOUT) {
            final BlockState state = getBlockState();
            if (state.getBlock() instanceof WorkshopGearBlock && state.getValue(WorkshopGearBlock.ASSEMBLED)) {
                disassemble();
            }
        }
    }

    // ---------------- 渲染读取 ----------------

    public Direction facing() {
        return facing;
    }

    public boolean isActive() {
        return active;
    }

    /** 工作强度 0..1（停机 0 / 工作 1，客户端缓动）。 */
    public float motion() {
        return motion;
    }

    /** 渲染相位：上一 tick 的累计相位 + 本帧余量（已含缓动）。 */
    public float renderPhase(float partialTick) {
        return phase + motion * partialTick;
    }

    // ---------------- 存档 / 同步 ----------------

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putString("facing", facing.getName());
        tag.putBoolean("active", active);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        facing = Direction.byName(tag.getString("facing"));
        if (facing == null) {
            facing = Direction.NORTH;
        }
        active = tag.getBoolean("active");
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
