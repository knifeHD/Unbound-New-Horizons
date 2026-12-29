package me.moltea.newhorizon.registry;

import java.util.function.Supplier;

import me.moltea.newhorizon.NewHorizonCore;
import me.moltea.newhorizon.rocket.LunarRocketEntity;
import me.moltea.newhorizon.rocket.RocketExplosionEntity;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 实体类型注册。
 *
 * <p>目前只有登月火箭（{@code new_horizoncore:lunar_rocket}）：玩家登上装配好的
 * 登月火箭后，整箭从多方块方块变成 1 个实体（不可逆，落地仍是实体）。质子号暂不迁移。</p>
 */
public final class NHEntities {

    public static final DeferredRegister<EntityType<?>> TYPES =
            DeferredRegister.create(Registries.ENTITY_TYPE, NewHorizonCore.MODID);

    /** 登月火箭实体：包围盒 2×14.5 格（整箭 229px ≈ 14.3 格，四段模型按 0/72/156/179px 堆叠）。 */
    public static final Supplier<EntityType<LunarRocketEntity>> LUNAR_ROCKET =
            TYPES.register("lunar_rocket", () -> EntityType.Builder
                    .of(LunarRocketEntity::new, MobCategory.MISC)
                    .sized(2.0F, 14.5F)
                    .eyeHeight(10.6F)
                    .clientTrackingRange(16)
                    .updateInterval(1)
                    .build("new_horizoncore:lunar_rocket"));

    /** 火箭爆炸纯表现实体（不存档、无碰撞）：火球/烟/冲击波/碎片/火星 + 相机震动闪白。 */
    public static final Supplier<EntityType<RocketExplosionEntity>> ROCKET_EXPLOSION =
            TYPES.register("rocket_explosion", () -> EntityType.Builder
                    .of(RocketExplosionEntity::new, MobCategory.MISC)
                    .sized(0.5F, 0.5F)
                    .noSave()
                    .fireImmune()
                    .clientTrackingRange(16)
                    .updateInterval(1)
                    .build("new_horizoncore:rocket_explosion"));

    private NHEntities() {
    }

    public static void register(IEventBus modBus) {
        TYPES.register(modBus);
    }
}
