package me.moltea.newhorizon.block;

import me.moltea.newhorizon.registry.NHBlockEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 质子号夹臂方块实体：只保存「目标状态」{@code target}（0=闭合 / 1=打开）。
 *
 * <p>动画推进不靠 BE 计时同步：每 5 tick 把 blockstate 的 {@code stage} 改一档
 * （0..4，共 20 tick = 1.0 s），stage 本身在 blockstate 里 → 自动同步客户端、
 * 区块卸载/重启不丢。BE 的 target 持久化，重载后 ticker 会继续把 stage 推到位。
 */
public class ProtonPadArmBlockEntity extends BlockEntity {

    /** 每档停留 tick：4 档 × 5 = 20 tick = 1.0 s。 */
    public static final int TICKS_PER_STAGE = 5;

    /** 0 = 闭合夹紧，1 = 折开让出净空。 */
    private int target;
    /** 当前档位停留计数（不持久化）。 */
    private int progress;

    public ProtonPadArmBlockEntity(BlockPos pos, BlockState state) {
        super(NHBlockEntities.PROTON_PAD_ARM.get(), pos, state);
    }

    public int target() {
        return this.target;
    }

    public boolean isOpen() {
        return this.target == 1 && this.getBlockState().getValue(ProtonPadArmBlock.STAGE) == 4;
    }

    /** 发射流程调用（只由 {@link ProtonPadArmBlock#openAround} 调）。 */
    public void open() {
        setTarget(1);
    }

    public void setTarget(int value) {
        int v = value == 0 ? 0 : 1;
        if (this.target == v) {
            return;
        }
        this.target = v;
        this.progress = 0;
        setChanged();
    }

    /** 服务端 tick：按 target 把 stage 每 5 tick 推一档，档位变化时放铁门音效。 */
    public static void serverTick(Level level, BlockPos pos, BlockState state, ProtonPadArmBlockEntity be) {
        if (!(state.getBlock() instanceof ProtonPadArmBlock)) {
            return;
        }
        int cur = state.getValue(ProtonPadArmBlock.STAGE);
        int dest = be.target * 4;
        if (cur == dest) {
            be.progress = 0;
            return;
        }
        be.progress++;
        if (be.progress < TICKS_PER_STAGE) {
            return;
        }
        be.progress = 0;
        int next = cur + (dest > cur ? 1 : -1);
        level.setBlock(pos, state.setValue(ProtonPadArmBlock.STAGE, next), 3);
        level.playSound(null, pos,
                next > cur ? SoundEvents.IRON_DOOR_OPEN : SoundEvents.IRON_DOOR_CLOSE,
                SoundSource.BLOCKS, 0.6F, next > cur ? 1.0F : 0.8F);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("target", this.target);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        this.target = tag.getInt("target") == 0 ? 0 : 1;
    }
}
