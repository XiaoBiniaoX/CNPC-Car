package bin.cnpccar.command;

import bin.cnpccar.api.VehicleAPI;
import bin.cnpccar.api.VehicleResult;
import bin.cnpccar.core.VehicleRegistry;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.UuidArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import noppes.npcs.CustomNpcsPermissions;
import noppes.npcs.entity.EntityNPCInterface;

/** Two command families only: nearby scan/boarding and one ammo-free station shot. */
public final class VehicleCommand {
    private VehicleCommand() {}
    @SubscribeEvent public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("cnpccar").requires(source -> source.hasPermission(2))
            .then(Commands.literal("scan").executes(VehicleCommand::scan))
            .then(Commands.literal("board")
                .then(Commands.argument("npc", UuidArgument.uuid()).suggests((context, builder) -> suggest(context, builder, true))
                    .then(Commands.argument("vehicle", UuidArgument.uuid()).suggests((context, builder) -> suggest(context, builder, false))
                        .executes(context -> board(context, false)).then(Commands.literal("drive").executes(context -> board(context, true))))))
            .then(Commands.literal("fire")
                .then(Commands.argument("npc", UuidArgument.uuid()).suggests((context, builder) -> suggest(context, builder, true))
                    .then(Commands.argument("station", StringArgumentType.string()).suggests((context, builder) -> {
                        Entity npc = context.getSource().getLevel().getEntity(UuidArgument.getUuid(context, "npc"));
                        Entity vehicle = npc instanceof EntityNPCInterface custom ? VehicleAPI.vehicle(custom) : null;
                        var snapshot = vehicle == null ? null : VehicleAPI.inspect(vehicle);
                        return SharedSuggestionProvider.suggest(snapshot == null ? List.of() : snapshot.description().stations().stream()
                            .map(station -> StringArgumentType.escapeIfRequired(station.id())).toList(), builder);
                    }).executes(VehicleCommand::fire)))));
    }
    private static boolean allowed(ServerPlayer player) {
        return player.isAlive() && !player.isSpectator() && CustomNpcsPermissions.hasPermission(player, CustomNpcsPermissions.NPC_GUI)
            && CustomNpcsPermissions.hasPermission(player, CustomNpcsPermissions.NPC_ADVANCED);
    }
    private static List<Entity> nearby(ServerPlayer player) {
        return player.serverLevel().getEntities(player, player.getBoundingBox().inflate(10), entity -> entity.isAlive() && !entity.isRemoved()
            && player.distanceToSqr(entity) <= 100 && (entity instanceof EntityNPCInterface || VehicleAPI.supported(entity)));
    }
    private static CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggest(CommandContext<CommandSourceStack> context, SuggestionsBuilder builder, boolean npcs) {
        ServerPlayer player = context.getSource().getPlayer();
        return SharedSuggestionProvider.suggest(player == null || !allowed(player) ? List.of() : nearby(player).stream()
            .filter(entity -> (entity instanceof EntityNPCInterface) == npcs).map(entity -> entity.getUUID().toString()).toList(), builder);
    }
    private static int scan(CommandContext<CommandSourceStack> context) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        if (!allowed(player)) return report(context, VehicleResult.fail("PERMISSION_DENIED"));
        List<Entity> found = nearby(player);
        context.getSource().sendSuccess(() -> Component.translatable("cnpccar.command.scan", found.size()), false);
        for (Entity entity : found) {
            Component role = entity instanceof EntityNPCInterface ? Component.literal("NPC") : Component.translatable("cnpccar.category."
                + VehicleRegistry.find(entity).describe(entity).category().name().toLowerCase(java.util.Locale.ROOT));
            Component line = role.copy().append(" · ").append(entity.getName()).append(" · " + BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType())
                + " · " + String.format(java.util.Locale.ROOT, "%.1fm", player.distanceTo(entity)) + " · " + entity.getUUID())
                .withStyle(style -> style.withClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, entity.getUUID().toString())));
            context.getSource().sendSuccess(() -> line, false);
        }
        return found.size();
    }
    private static int board(CommandContext<CommandSourceStack> context, boolean driving) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        if (!allowed(player)) return report(context, VehicleResult.fail("PERMISSION_DENIED"));
        UUID npcId = UuidArgument.getUuid(context, "npc"), vehicleId = UuidArgument.getUuid(context, "vehicle");
        Entity npc = player.serverLevel().getEntity(npcId), vehicle = player.serverLevel().getEntity(vehicleId);
        if (!(npc instanceof EntityNPCInterface custom) || vehicle == null || player.distanceToSqr(npc) > 100 || player.distanceToSqr(vehicle) > 100)
            return report(context, VehicleResult.fail("DIMENSION_OR_DISTANCE"));
        return report(context, VehicleAPI.enter(custom, vehicle, "", driving));
    }
    private static int fire(CommandContext<CommandSourceStack> context) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        if (!allowed(player)) return report(context, VehicleResult.fail("PERMISSION_DENIED"));
        Entity entity = player.serverLevel().getEntity(UuidArgument.getUuid(context, "npc"));
        if (!(entity instanceof EntityNPCInterface npc) || player.distanceToSqr(npc) > 100) return report(context, VehicleResult.fail("NPC_NOT_FOUND"));
        return report(context, VehicleAPI.fire(npc, StringArgumentType.getString(context, "station"), true));
    }
    private static int report(CommandContext<CommandSourceStack> context, VehicleResult result) {
        Component message = Component.translatable("cnpccar.result." + result.code().toLowerCase(java.util.Locale.ROOT));
        if (result.success()) context.getSource().sendSuccess(() -> message, true); else context.getSource().sendFailure(message);
        return result.success() ? 1 : 0;
    }
}
