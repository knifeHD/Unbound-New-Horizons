package me.moltea.newhorizon.rocket;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * 多人对接结构程序电脑控制申请：/nhdock accept | deny。
 * 聊天栏里的 [同意]/[拒绝] 可点击文本直接执行对应子命令（服务端校验必须是申请目标玩家）。
 */
public final class DockComputerCommand {

    private DockComputerCommand() {
    }

    public static void register(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> d = event.getDispatcher();
        d.register(Commands.literal("nhdock")
                .then(Commands.literal("accept").executes(ctx -> reply(ctx.getSource(), true)))
                .then(Commands.literal("deny").executes(ctx -> reply(ctx.getSource(), false))));
    }

    private static int reply(CommandSourceStack source, boolean accept) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.literal("只有玩家可以回应程序电脑控制申请"));
            return 0;
        }
        return VoidService.handleDockControlResponse(player, accept);
    }
}
