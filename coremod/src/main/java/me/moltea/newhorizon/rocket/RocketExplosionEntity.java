package me.moltea.newhorizon.rocket;

import me.moltea.newhorizon.registry.NHEntities;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;

/**
 * 火箭爆炸纯表现实体（无碰撞/无伤害/不存档）：多段爆炸、火球、烟、冲击波、碎片与火星。
 *
 * <p>服务端 {@link #spawn} 生成后：首帧播分层音效 + 持续发射原版粒子（火舌、浓烟、余烬）；
 * 客户端 {@code client.RocketExplosionRenderer} 按 {@link #age} 逐帧绘制像素风贴图特效，
 * {@code client.RocketExplosionClient} 按距离提供屏幕闪光与相机冲击抖动。</p>
 */
public class RocketExplosionEntity extends Entity {

    private static final EntityDataAccessor<Float> DATA_SIZE =
            SynchedEntityData.defineId(RocketExplosionEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> DATA_DELAY =
            SynchedEntityData.defineId(RocketExplosionEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_SEED =
            SynchedEntityData.defineId(RocketExplosionEntity.class, EntityDataSerializers.INT);
    /** 主爆（带最重的低频轰鸣与地面/烟柱）；次级殉爆=false。 */
    private static final EntityDataAccessor<Boolean> DATA_MAIN =
            SynchedEntityData.defineId(RocketExplosionEntity.class, EntityDataSerializers.BOOLEAN);

    /** 两侧同步的本地帧龄（tick）：客户端渲染要按帧插值，服务器发射粒子也按它推进。 */
    private int age;

    public RocketExplosionEntity(EntityType<?> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        this.setNoGravity(true);
        this.setInvulnerable(true);
    }

    /** 生成一次爆炸表现。size ≈ 火球半径（格）；delay 为延迟帧龄（tick）。 */
    public static RocketExplosionEntity spawn(ServerLevel level, double x, double y, double z,
                                              float size, int delay, int seed, boolean main) {
        RocketExplosionEntity ex = NHEntities.ROCKET_EXPLOSION.get().create(level);
        if (ex == null) {
            return null;
        }
        ex.moveTo(x, y, z, 0.0F, 0.0F);
        ex.entityData.set(DATA_SIZE, Math.max(0.4F, size));
        ex.entityData.set(DATA_DELAY, Math.max(0, delay));
        ex.entityData.set(DATA_SEED, seed);
        ex.entityData.set(DATA_MAIN, main);
        level.addFreshEntity(ex);
        return ex;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_SIZE, 1.0F);
        builder.define(DATA_DELAY, 0);
        builder.define(DATA_SEED, 0);
        builder.define(DATA_MAIN, false);
    }

    public float size() {
        return entityData.get(DATA_SIZE);
    }

    public int delay() {
        return entityData.get(DATA_DELAY);
    }

    public int seed() {
        return entityData.get(DATA_SEED);
    }

    public boolean main() {
        return entityData.get(DATA_MAIN);
    }

    /** 客户端渲染用帧龄（含 partialTick 插值；首 tick 前为负）。 */
    public float ageForRender(float partialTick) {
        return (this.age - 1) + partialTick;
    }

    public int ageTicks() {
        return age;
    }

    /** 总体存活帧数：渲染层最晚在 ~lifetime 处淡出，服务器略晚回收实体。 */
    public int lifetimeTicks() {
        return Math.max(70, Math.round(64 + size() * 9.0F));
    }

    @Override
    public void tick() {
        super.tick();
        this.age++;
        if (!this.level().isClientSide && this.level() instanceof ServerLevel sl) {
            serverTick(sl, this.age - delay());
        }
    }

    // ── 服务端：分层音效 + 持续发射原版粒子（补充贴图特效的纵深与拖尾）────────────

    private void serverTick(ServerLevel level, int t) {
        float s = size();
        int sd = seed();
        double x = this.getX();
        double y = this.getY();
        double z = this.getZ();

        if (t < 1) {
            return;
        }
        if (t == 1) {
            // 首帧：分层音效（低频轰鸣 + 爆炸 + 二次爆裂），音量随规模；次级的音效压低避免叠加爆音
            float vol = main()
                    ? Math.min(10.0F, 4.0F + s * 0.78F)
                    : Math.min(4.0F, 1.6F + s * 0.42F);
            float pitch = 0.45F + Math.min(0.3F, 3.0F / (s + 7.0F));
            level.playSound(null, x, y, z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.NEUTRAL, vol, pitch);
            if (main()) {
                level.playSound(null, x, y, z, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.WEATHER,
                        Math.min(8.0F, 3.0F + s * 0.5F), 0.55F);
                level.playSound(null, x, y, z, SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, SoundSource.NEUTRAL,
                        4.5F, 0.55F);
            }
            // 白闪/初爆烟团（一次大爆炸粒子；次级用小号）
            level.sendParticles(ParticleTypes.EXPLOSION, x, y, z, main() ? 3 : 1, s * 0.22, s * 0.22, s * 0.22, 0.0);
            level.sendParticles(ParticleTypes.FLASH, x, y, z, main() ? 2 : 1, s * 0.15, s * 0.15, s * 0.15, 0.0);
            level.sendParticles(ParticleTypes.LARGE_SMOKE, x, y, z, Math.round(6 + s), s * 0.32, s * 0.32, s * 0.32, 0.04);
            level.sendParticles(ParticleTypes.FIREWORK, x, y, z, Math.round(6 + s * 2.0F), s * 0.25, s * 0.25, s * 0.25, 0.35);
        }
        if (t == 4) {
            // 延迟的二次爆响 + 破片噼啪声
            level.playSound(null, x, y, z, SoundEvents.FIREWORK_ROCKET_BLAST, SoundSource.NEUTRAL,
                    Math.min(6.0F, 2.0F + s * 0.4F), 0.72F);
            if (main()) {
                level.playSound(null, x, y, z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.NEUTRAL, 3.5F, 0.85F);
            }
        }
        if (t == 10 && main()) {
            level.playSound(null, x, y, z, SoundEvents.FIREWORK_ROCKET_TWINKLE, SoundSource.NEUTRAL, 2.5F, 0.55F);
        }

        int fireTicks = main() ? Math.round(22 + s * 2.0F) : Math.round(14 + s * 1.5F);
        int smokeTicks = main() ? Math.round(58 + s * 5.0F) : Math.round(34 + s * 2.6F);

        if (t <= fireTicks) {
            // 火舌：随帧龄向外扩散的火焰 / 小火苗
            double rad = s * 0.10D * t * (1.0D - 0.35D * t / fireTicks);
            int n = Math.max(1, Math.round(s * 0.45F));
            for (int i = 0; i < n; i++) {
                double ox = (level.random.nextDouble() - 0.5) * 2.0 * rad;
                double oy = (level.random.nextDouble() - 0.45) * 1.6 * rad;
                double oz = (level.random.nextDouble() - 0.5) * 2.0 * rad;
                level.sendParticles(ParticleTypes.FLAME, x + ox, y + oy, z + oz, 1, 0.06, 0.06, 0.06, 0.02);
            }
            if (t % 2 == 0) {
                level.sendParticles(ParticleTypes.SMALL_FLAME, x, y, z, n, rad * 0.7, rad * 0.5, rad * 0.7, 0.04);
                level.sendParticles(ParticleTypes.LARGE_SMOKE, x, y + s * 0.15, z, Math.max(1, n - 1),
                        rad * 0.6, rad * 0.45, rad * 0.6, 0.03);
            }
            if (t <= 10) {
                // 高速飞溅的余烬/电火花
                level.sendParticles(ParticleTypes.FIREWORK, x, y, z, Math.round(3 + s * 0.9F),
                        rad * 0.7 + 0.3, rad * 0.5 + 0.3, rad * 0.7 + 0.3, 0.45);
            }
            if (t <= 14 && level.random.nextInt(3) == 0) {
                level.sendParticles(ParticleTypes.LAVA, x, y, z, Math.max(1, Math.round(s * 0.25F)),
                        rad * 0.5 + 0.2, rad * 0.4 + 0.2, rad * 0.5 + 0.2, 0.15);
            }
        }

        if (t <= smokeTicks) {
            // 残烟柱：缓慢上升、逐渐稀薄
            float f = t / (float) smokeTicks;
            double rise = s * 0.25 + t * 0.14 * (0.5 + 0.5 * s / 8.0);
            double spread = s * (0.28 + 0.45 * f);
            if (t % 2 == 0) {
                int n = Math.max(1, Math.round((1.0F - f) * (2.0F + s * 0.55F)));
                level.sendParticles(ParticleTypes.LARGE_SMOKE, x, y + rise, z, n, spread, 0.35 + spread * 0.25, spread, 0.012);
            }
            if (t % 3 == 0) {
                level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, x, y + rise * 0.7, z, 1, spread * 0.5, 0.25, spread * 0.5, 0.008);
            }
            if (t % 5 == 0 && t < smokeTicks * 0.65) {
                level.sendParticles(ParticleTypes.SMOKE, x, y + s * 0.18, z, Math.round(2 + s * 0.4F), spread * 0.8, spread * 0.4, spread * 0.8, 0.03);
            }
        }

        if (this.age > this.lifetimeTicks() + 12) {
            this.discard();
        }
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean canBeCollidedWith() {
        return false;
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distSqr) {
        double d = Math.max(64.0D, size() * 24.0D + 64.0D);
        return distSqr < d * d * 64.0D;
    }

    /** 客户端浮点哈希（不使用全局随机，保证每帧碎片/烟团轨迹连续）。 */
    public static float hash01(int a, int b) {
        int h = a * 374761393 + b * 668265263;
        h = (h ^ (h >>> 13)) * 1274126177;
        h = h ^ (h >>> 16);
        return ((h >>> 8) & 0xFFFFFF) / 16777216.0F;
    }

    public static float hash01(int a, int b, int c) {
        return hash01(a * 31 + b * 131 + 7, c);
    }

    /** 简单 Mth 别名，供渲染器做缓动。 */
    public static float easeOut(float f) {
        return Mth.clamp(f, 0.0F, 1.0F);
    }
}
