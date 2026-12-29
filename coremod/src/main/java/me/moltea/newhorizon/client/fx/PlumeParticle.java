package me.moltea.newhorizon.client.fx;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleProvider;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.particle.SpriteSet;
import net.minecraft.client.particle.TextureSheetParticle;
import net.minecraft.core.particles.SimpleParticleType;

/**
 * 火箭尾焰贴图粒子（主世界实体尾焰用；虚空里的同类粒子由软光栅尾焰层自绘）。
 *
 * <p>四类：白热核心 / 橙色火焰团 / 低空烟尘 / 火星。粒子生命周期内按 √t 膨胀、渐隐变暗，
 * 全程满亮（自发光），贴图取自 {@code assets/new_horizoncore/textures/particle/plume_0..3.png}。</p>
 */
public class PlumeParticle extends TextureSheetParticle {

    public enum Kind { CORE, FIRE, SMOKE, EMBER, LAUNCH_SMALL, LAUNCH_LARGE, IMPINGE }

    private final Kind kind;
    private final float baseSize;
    private final float growth;
    private final float baseAlpha;

    protected PlumeParticle(Kind kind, SpriteSet sprites, ClientLevel level,
                            double x, double y, double z, double vx, double vy, double vz) {
        super(level, x, y, z, vx, vy, vz);
        this.kind = kind;
        this.xd = vx;
        this.yd = vy;
        this.zd = vz;
        this.hasPhysics = false;
        this.gravity = 0.0F;
        float rnd = this.random.nextFloat();
        switch (kind) {
            case CORE -> {
                this.lifetime = 5 + this.random.nextInt(4);
                this.baseSize = 0.42F + rnd * 0.30F;
                this.growth = 1.8F;
                this.friction = 0.86F;
                this.baseAlpha = 0.92F;
                this.setColor(1.0F, 0.95F, 0.78F);
            }
            case FIRE -> {
                this.lifetime = 9 + this.random.nextInt(7);
                this.baseSize = 0.55F + rnd * 0.55F;
                this.growth = 1.7F;
                this.friction = 0.88F;
                this.baseAlpha = 0.80F;
                this.setColor(1.0F, 0.60F, 0.24F);
            }
            case SMOKE -> {
                this.lifetime = 14 + this.random.nextInt(10);
                this.baseSize = 0.75F + rnd * 0.70F;
                this.growth = 2.0F;
                this.friction = 0.90F;
                this.baseAlpha = 0.42F;
                this.setColor(0.34F, 0.30F, 0.27F);
            }
            case LAUNCH_SMALL -> {
                // 登月火箭起飞烟雾：尺寸小、生命周期短、散得快（贴图颜色按燃料：smoke_white / smoke_black）
                this.lifetime = 26 + this.random.nextInt(16); // 1.3~2.1 s
                this.baseSize = 0.55F + rnd * 0.55F;
                this.growth = 2.4F;
                this.friction = 0.90F;
                this.gravity = -0.22F; // 缓慢上浮
                this.baseAlpha = 0.88F;
                this.setColor(1.0F, 1.0F, 1.0F); // 云团贴图自带颜色/描边/渐变（白烟/黑烟两套）
            }
            case LAUNCH_LARGE -> {
                // 质子号起飞烟雾：尺寸大、烟团大、停留久、散得慢（贴图颜色按燃料：smoke_white / smoke_black）
                this.lifetime = 68 + this.random.nextInt(38); // 3.4~5.3 s
                this.baseSize = 1.45F + rnd * 1.15F;
                this.growth = 3.3F;
                this.friction = 0.925F;
                this.gravity = -0.16F;
                this.baseAlpha = 0.92F;
                this.setColor(1.0F, 1.0F, 1.0F);
            }
            case IMPINGE -> {
                // 火焰喷射地面扬起的持续小烟雾：小、贴地、寿命短（熄火后很快散尽）；白/黑按燃料
                this.lifetime = 9 + this.random.nextInt(8); // 0.45~0.85 s
                this.baseSize = 0.30F + rnd * 0.32F;
                this.growth = 2.0F;
                this.friction = 0.86F;
                this.gravity = 0.015F;
                this.baseAlpha = 0.82F;
                this.setColor(1.0F, 1.0F, 1.0F);
            }
            default -> {
                this.lifetime = 7 + this.random.nextInt(7);
                this.baseSize = 0.20F + rnd * 0.20F;
                this.growth = 1.2F;
                this.friction = 0.93F;
                this.baseAlpha = 0.95F;
                this.setColor(1.0F, 0.80F, 0.42F);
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
            case CORE -> {
                this.alpha = this.baseAlpha * fade;
                // 白热 → 淡黄
                this.setColor(1.0F, 0.82F + 0.14F * f, 0.52F + 0.28F * f);
            }
            case FIRE -> {
                this.alpha = this.baseAlpha * (float) Math.pow(fade, 0.8);
                // 橙黄 → 暗红
                this.setColor(1.0F, 0.48F + 0.20F * f, 0.16F + 0.10F * f);
            }
            case SMOKE -> this.alpha = this.baseAlpha * (float) Math.pow(fade, 0.7);
            case LAUNCH_SMALL -> this.alpha = this.baseAlpha * (float) Math.pow(fade, 0.85);
            case LAUNCH_LARGE -> this.alpha = this.baseAlpha * (float) Math.pow(fade, 0.55);
            case IMPINGE -> this.alpha = this.baseAlpha * (float) Math.pow(fade, 1.35);
            default -> this.alpha = this.baseAlpha * (float) Math.pow(fade, 1.5);
        }
    }

    @Override
    protected int getLightColor(float partialTick) {
        return 0xF000F0; // 满亮：尾焰是自发光
    }

    @Override
    public ParticleRenderType getRenderType() {
        return ParticleRenderType.PARTICLE_SHEET_TRANSLUCENT;
    }

    /** 粒子提供者（按 Kind 绑定 SpriteSet）。 */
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
            return new PlumeParticle(this.kind, this.sprites, level, x, y, z, vx, vy, vz);
        }
    }
}
