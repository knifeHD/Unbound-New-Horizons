package me.moltea.newhorizon.rocket;

import me.moltea.newhorizon.NewHorizonCore;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;

/**
 * 虚空维度（{@code new_horizoncore:deep_void}）——太空段三渲二表现层的舞台。
 *
 * <p>数据源：{@code data/new_horizoncore/dimension/deep_void.json}（平坦空层，生物群系 the_void，无天光）。</p>
 *
 * <p><b>铁律（用户 2026-12-21 23:30）</b>：进入虚空时<b>冻结世界里的飞行器</b>（{@code enterExternalView}），
 * 真实轨道/推进剂/任务时间<b>不在这里推进</b>，而是持续记录在星图（{@link VoidVoyageData} 的
 * {@link LunarFlight.State} 快照，与主世界火箭实体/星图界面同一份数据）。三渲二动画层只读/写这份记录，
 * 离开虚空时用最新记录 {@code exitExternalView(state)} 把世界实体无缝接回。</p>
 *
 * <p>玩家本体被传送到虚空原点锚点并逐 tick 钉住，作为三渲二镜头的观察者。</p>
 */
public final class VoidDimension {

    private VoidDimension() {
    }

    public static final ResourceKey<Level> KEY =
            ResourceKey.create(Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath(NewHorizonCore.MODID, "deep_void"));

    /** 虚空观察锚点（玩家/镜头所在处）。 */
    public static final double ANCHOR_X = 0.5;
    public static final double ANCHOR_Y = 128.0;
    public static final double ANCHOR_Z = 0.5;

    /** 是否虚空维度（维度 key 比较，避免跨维度对象比较）。 */
    public static boolean isVoid(Level level) {
        return level != null && KEY.equals(level.dimension());
    }
}
