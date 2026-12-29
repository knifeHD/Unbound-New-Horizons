package me.moltea.newhorizon.mbd;

import com.lowdragmc.mbd2.api.machine.IMachine;
import com.lowdragmc.mbd2.api.recipe.RecipeLogic;
import com.lowdragmc.mbd2.common.machine.MBDMachine;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.IBlockComponentProvider;
import snownee.jade.api.IServerDataProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaCommonRegistration;
import snownee.jade.api.IWailaPlugin;
import snownee.jade.api.WailaPlugin;
import snownee.jade.api.config.IPluginConfig;

/**
 * Jade（玉）概率显示（2026-12-28 用户要求）：
 * 任意 MBD 机器运行中时，在 Jade 悬浮信息里追加一条「产出概率：X 85% / Y 15%」，
 * 与主控 GUI 提示行同一文案、同一判定（{@link RecipeChanceInfo}）。
 * 数据走 serverData（服务端取 RecipeLogic 当前配方），客户端只负责显示。
 */
@WailaPlugin("new_horizoncore")
public final class MachineChanceJadePlugin implements IWailaPlugin {

    public static final ResourceLocation UID =
            ResourceLocation.fromNamespaceAndPath("new_horizoncore", "machine_chance");
    private static final String K_CHANCE = "nh_chance_text";

    public MachineChanceJadePlugin() {
    }

    @Override
    public void register(IWailaCommonRegistration registration) {
        registration.registerBlockDataProvider(ServerData.INSTANCE, BlockEntity.class);
    }

    @Override
    public void registerClient(IWailaClientRegistration registration) {
        registration.registerBlockComponent(ClientTooltip.INSTANCE, Block.class);
    }

    private static MBDMachine machine(BlockAccessor accessor) {
        BlockEntity holder = accessor.getBlockEntity();
        if (holder == null) {
            return null;
        }
        IMachine machine = IMachine.ofMachine(holder).orElse(null);
        return machine instanceof MBDMachine mbd ? mbd : null;
    }

    private enum ServerData implements IServerDataProvider<BlockAccessor> {
        INSTANCE;

        @Override
        public void appendServerData(CompoundTag data, BlockAccessor accessor) {
            MBDMachine machine = machine(accessor);
            if (machine == null) {
                return;
            }
            RecipeLogic logic = machine.getRecipeLogic();
            if (logic == null || !logic.isWorking()) {
                return;
            }
            Component chance = RecipeChanceInfo.asComponent(logic.getLastRecipe());
            if (chance != null) {
                data.putString(K_CHANCE, Component.Serializer.toJson(
                        chance, accessor.getLevel().registryAccess()));
            }
        }

        @Override
        public boolean shouldRequestData(BlockAccessor accessor) {
            return machine(accessor) != null;
        }

        @Override
        public ResourceLocation getUid() {
            return UID;
        }
    }

    private enum ClientTooltip implements IBlockComponentProvider {
        INSTANCE;

        @Override
        public void appendTooltip(ITooltip tooltip, BlockAccessor accessor, IPluginConfig config) {
            CompoundTag data = accessor.getServerData();
            if (!data.contains(K_CHANCE)) {
                return;
            }
            Component text = Component.Serializer.fromJson(
                    data.getString(K_CHANCE), accessor.getLevel().registryAccess());
            if (text != null) {
                tooltip.add(text.copy().withStyle(net.minecraft.ChatFormatting.GOLD));
            }
        }

        @Override
        public int getDefaultPriority() {
            return 1600;
        }

        @Override
        public ResourceLocation getUid() {
            return UID;
        }
    }
}
