package me.moltea.newhorizon.rocket;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * 虚空维度框架测试命令：{@code /nhvoid enter|leave|sync|info}。
 *
 * <p>用法：先坐在已升空的火箭上（或站在 96 格内），{@code /nhvoid enter} 冻结飞行器并进入虚空；
 * {@code /nhvoid leave} 按星图记录解冻并回到座位；{@code /nhvoid info} 查看星图存档里的航程记录。</p>
 */
public final class VoidCommands {

    private VoidCommands() {
    }

    public static void register(net.neoforged.neoforge.event.RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> d = event.getDispatcher();
        d.register(Commands.literal("nhvoid")
                .then(Commands.literal("enter").executes(VoidCommands::enter))
                .then(Commands.literal("leave").executes(VoidCommands::leave))
                .then(Commands.literal("sync").executes(VoidCommands::sync))
                .then(Commands.literal("info").executes(VoidCommands::info)));
    }

    private static LunarRocketEntity target(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer p = ctx.getSource().getPlayerOrException();
        if (p.getVehicle() instanceof LunarRocketEntity r) {
            return r;
        }
        for (LunarRocketEntity r : p.level().getEntitiesOfClass(LunarRocketEntity.class,
                p.getBoundingBox().inflate(96.0), e -> !e.isRemoved())) {
            return r;
        }
        return null;
    }

    private static int enter(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer p = ctx.getSource().getPlayerOrException();
        LunarRocketEntity r = target(ctx);
        if (r == null) {
            ctx.getSource().sendFailure(Component.literal("附近 96 格内没有火箭实体"));
            return 0;
        }
        return VoidService.enter(p, r) ? 1 : 0;
    }

    private static int leave(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer p = ctx.getSource().getPlayerOrException();
        return VoidService.leave(p) ? 1 : 0;
    }

    private static int sync(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer p = ctx.getSource().getPlayerOrException();
        VoidService.sync(p);
        ctx.getSource().sendSuccess(() -> Component.literal("已按星图存档重发虚空航程快照"), false);
        return 1;
    }

    private static int info(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        ServerPlayer p = ctx.getSource().getPlayerOrException();
        VoidVoyageData data = VoidVoyageData.get(p.getServer());
        if (data.all().isEmpty()) {
            ctx.getSource().sendSuccess(() -> Component.literal("星图虚空记录：空"), false);
            return 1;
        }
        for (VoidVoyageData.Voyage v : data.all()) {
            LunarFlight.State s = v.state;
            LunarFlight.Orbit o = LunarFlight.computeOrbit(s.px(), s.py(), s.pz(), s.vx(), s.vy(), s.vz());
            ctx.getSource().sendSuccess(() -> Component.literal(String.format(
                    "记录[%s] kind=%s t=%.1fs v=%.1f m/s alt=%.1f km bound=%s apo/peri=%.1f/%.1f km 推进剂=%.0f/%.0f/%.0f kg 分级掩码=%d",
                    v.rocketId.toString().substring(0, 8), v.kind, s.missionTime(), Math.sqrt(s.vx()*s.vx()+s.vy()*s.vy()+s.vz()*s.vz()),
                    Math.sqrt(s.px()*s.px()+s.py()*s.py()+s.pz()*s.pz()) / 1000.0 - 6371.0,
                    o.bound, o.apoAlt / 1000.0, o.periAlt / 1000.0, s.prop0(), s.prop1(), s.prop2(), v.stageMask)), false);
        }
        return 1;
    }
}
