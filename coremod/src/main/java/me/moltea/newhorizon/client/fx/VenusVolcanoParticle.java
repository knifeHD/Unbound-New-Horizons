package me.moltea.newhorizon.client.fx;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.core.particles.SimpleParticleType;

/**
 * 金星活火山粒子：高空抛射岩浆弹 / 从高处逐渐下沉的剧毒硫磺烟 / 喷口高速喷流。
 *
 * <p>贴图取 {@code assets/new_horizoncore/textures/particle/venus_*}，
 * 5 级色阶 + Bayer 过渡，低饱和，无死黑外圈。</p>
 */
public class VenusVolcanoParticle extends TextureSheetParticle {

    public enum Kind { LAVA, SMOKE, JET }

    private final Kind kind;
    private final float baseSize;
    private final float growth;
    private final float baseAlpha;

    protected VenusVolcanoParticle(Kind kind, SpriteSet sprites, ClientLevel level,
                                   double x, double y, double z, double vx, double vy, double vz) {
        super(level, x, y, z, vx, vy, vz);
        this.kind = kind;
        this.xd = vx;
        this.yd = vy;
        this.zd = vz;
        this.hasPhysics = false;
        float rnd = this.random.nextFloat();
        switch (kind) {
            case LAVA -> {
                // 从高空抛物线下落：强正重力，亮橙红渐暗
                this.lifetime = 55 + this.random.nextInt(45);
                this.baseSize = 0.42F + rnd * 0.45F;
                this.growth = 0.85F;
                this.friction = 0.996F;
                this.gravity = 0.42F;
                this.baseAlpha = 0.96F;
                this.setColor(1.0F, 0.94F, 0.88F);
            }
            case SMOKE -> {
                // 高处生成 -> 先略上浮 -> 因浓密大气逐渐下沉并扩散
                this.lifetime = 180 + this.random.nextInt(100);
                this.baseSize = 1.10F + rnd * 1.20F;
                this.growth = 2.20F;
                this.friction = 0.990F;
                this.gravity = 0.055F;
                this.baseAlpha = 0.72F;
                this.setColor(1.0F, 1.0F, 0.98F);
            }
            case JET -> {
                // 喷口高速喷流：快速上升、迅速散开
                this.lifetime = 24 + this.random.nextInt(20);
                this.baseSize = 0.55F + rnd * 0.60F;
                this.growth = 1.90F;
                this.friction = 0.965F;
                this.gravity = -0.04F;
                this.baseAlpha = 0.86F;
                this.setColor(1.0F, 0.98F, 0.96F);
            }
            default -> {
                this.lifetime = 30;
                this.baseSize = 0.60F;
                this.growth = 1.5F;
                this.friction = 0.97F;
                this.gravity = -0.02F;
                this.baseAlpha = 0.80F;
                this.setColor(1.0F, 1.0F, 1.0F);
            }
        }
        this.quadSize = this.baseSize;
        this.alpha = this.baseAlpha;
        this.pickSprite(sprites);
    }

    @Override
    public void tick() {
        super.tick();
        float f = this.lifetime <= 0 ? 1.0F : this.age / (float) this.lifetime;
        f = Math.max(0.0F, Math.min(1.0F, f));
        this.quadSize = this.baseSize * (1.0F + (this.growth - 1.0F) * (float) Math.sqrt(f));
        float fade = 1.0F - f;
        switch (this.kind) {
            case LAVA -> {
                this.alpha = this.baseAlpha * (float) Math.pow(fade, 0.55);
                this.setColor(1.0F, 0.82F - 0.28F * f, 0.68F - 0.34F * f);
            }
            case SMOKE -> {
                // 前半段渐浓、后半段缓慢消散
                this.alpha = this.baseAlpha * (float) Math.min(1.0F, f * 6.0F) * (float) Math.pow(fade, 0.65);
                this.setColor(0.98F - 0.18F * f, 0.98F - 0.16F * f, 0.96F - 0.20F * f);
            }
            case JET -> this.alpha = this.baseAlpha * (float) Math.pow(fade, 0.9);
        }
    }

    @Override
    protected int getLightColor(float partialTick) {
        return this.kind == Kind.LAVA ? 0xF000F0 : super.getLightColor(partialTick);
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }

    public static final class Provider implements ParticleProvider<SimpleParticleType> {
        private final SpriteSet sprites;
        private final Kind kind;

        public Provider(SpriteSet sprites, Kind kind) {
            this.sprites = sprites;
            this.kind = kind;
        }

        @Override
        public Particle createParticle(SimpleParticleType type, ClientLevel level,
                                       double x, double y, double z, double vx, double vy, double vz) {
            return new VenusVolcanoParticle(this.kind, this.sprites, level, x, y, z, vx, vy, vz);
        }
    }
}
