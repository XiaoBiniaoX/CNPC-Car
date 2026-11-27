package bin.cnpccar.command;

import bin.cnpccar.api.*;
import bin.cnpccar.core.VehicleRegistry;
import java.util.*;
import net.minecraft.command.*;
import net.minecraft.entity.*;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.*;
import net.minecraft.util.text.event.ClickEvent;
import net.minecraftforge.fml.common.event.FMLServerStartingEvent;
import noppes.npcs.CustomNpcsPermissions;
import noppes.npcs.entity.EntityNPCInterface;

/** Same three source subcommands, using the native 1.12 ICommand contract. */
public final class VehicleCommand extends CommandBase {
    public static void register(FMLServerStartingEvent event) { event.registerServerCommand(new VehicleCommand()); }
    @Override public String getName() { return "cnpccar"; }
    @Override public String getUsage(ICommandSender sender) { return "/cnpccar scan | board <npc-uuid> <vehicle-uuid> [drive] | fire <npc-uuid> <station>"; }
    @Override public int getRequiredPermissionLevel() { return 2; }
    private static boolean allowed(EntityPlayerMP player) {
        return player.isEntityAlive() && !player.isSpectator()
            && CustomNpcsPermissions.hasPermission(player, CustomNpcsPermissions.NPC_GUI)
            && CustomNpcsPermissions.hasPermission(player, CustomNpcsPermissions.NPC_ADVANCED);
    }
    private static List<Entity> nearby(EntityPlayerMP player) {
        Map<UUID, Entity> found = new LinkedHashMap<>();
        for (Entity candidate : player.world.getEntitiesWithinAABBExcludingEntity(player, player.getEntityBoundingBox().grow(10))) {
            VehicleAdapter adapter = VehicleRegistry.find(candidate);
            Entity entity = candidate instanceof EntityNPCInterface ? candidate : adapter == null ? null : VehicleRegistry.root(candidate);
            if (entity != null && entity.isEntityAlive() && !entity.isDead && entity.world == player.world && player.getDistanceSq(entity) <= 100
                && (entity instanceof EntityNPCInterface || VehicleAPI.supported(entity))) found.put(entity.getUniqueID(), entity);
        }
        return new ArrayList<>(found.values());
    }
    private static UUID uuid(String value) throws CommandException {
        try { return UUID.fromString(value); }
        catch (IllegalArgumentException invalid) { throw new CommandException("commands.generic.entity.invalidUuid", value); }
    }
    @Override public void execute(MinecraftServer server, ICommandSender sender, String[] args) throws CommandException {
        EntityPlayerMP player = getCommandSenderAsPlayer(sender);
        if (!allowed(player)) { report(player, VehicleResult.fail("PERMISSION_DENIED")); return; }
        if (args.length == 1 && args[0].equals("scan")) {
            List<Entity> found = nearby(player); player.sendMessage(new TextComponentTranslation("cnpccar.command.scan", found.size()));
            for (Entity entity : found) {
                ITextComponent role = entity instanceof EntityNPCInterface ? new TextComponentString("NPC") : new TextComponentTranslation("cnpccar.category."
                    + VehicleRegistry.find(entity).describe(entity).category().name().toLowerCase(Locale.ROOT));
                ITextComponent line = role.appendText(" · ").appendSibling(entity.getDisplayName()).appendText(" · " + EntityList.getKey(entity) + " · "
                    + String.format(Locale.ROOT, "%.1fm", player.getDistance(entity)) + " · " + entity.getUniqueID());
                // 1.12 has no COPY_TO_CLIPBOARD; suggest the UUID for native chat copying.
                line.getStyle().setClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, entity.getUniqueID().toString()));
                player.sendMessage(line);
            }
            return;
        }
        if ((args.length == 3 || args.length == 4 && args[3].equals("drive")) && args[0].equals("board")) {
            Entity npc = player.getServerWorld().getEntityFromUuid(uuid(args[1]));
            Entity vehicle = player.getServerWorld().getEntityFromUuid(uuid(args[2]));
            if (!(npc instanceof EntityNPCInterface) || vehicle == null || player.getDistanceSq(npc) > 100 || player.getDistanceSq(vehicle) > 100) {
                report(player, VehicleResult.fail("DIMENSION_OR_DISTANCE")); return;
            }
            vehicle = vehicle instanceof EntityNPCInterface || VehicleRegistry.find(vehicle) == null ? null : VehicleRegistry.root(vehicle);
            if (vehicle == null || vehicle instanceof EntityNPCInterface || vehicle.world != player.world || vehicle.isDead || player.getDistanceSq(vehicle) > 100) {
                report(player, VehicleResult.fail("DIMENSION_OR_DISTANCE")); return;
            }
            report(player, VehicleAPI.enter((EntityNPCInterface)npc, vehicle, "", args.length == 4)); return;
        }
        if (args.length == 3 && args[0].equals("fire")) {
            Entity npc = player.getServerWorld().getEntityFromUuid(uuid(args[1]));
            report(player, npc instanceof EntityNPCInterface && player.getDistanceSq(npc) <= 100
                ? VehicleAPI.fire((EntityNPCInterface)npc, args[2], true) : VehicleResult.fail("NPC_NOT_FOUND")); return;
        }
        throw new WrongUsageException(getUsage(sender));
    }
    private static void report(EntityPlayerMP player, VehicleResult result) {
        ITextComponent message = new TextComponentTranslation("cnpccar.result." + result.code().toLowerCase(Locale.ROOT));
        if (!result.success()) message.getStyle().setColor(TextFormatting.RED); player.sendMessage(message);
    }
    @Override public List<String> getTabCompletions(MinecraftServer server, ICommandSender sender, String[] args, BlockPos position) {
        if (!(sender instanceof EntityPlayerMP) || !checkPermission(server, sender) || !allowed((EntityPlayerMP)sender)) return Collections.emptyList();
        EntityPlayerMP player = (EntityPlayerMP)sender;
        if (args.length == 1) return getListOfStringsMatchingLastWord(args, "scan", "board", "fire");
        if (args.length == 4 && args[0].equals("board")) return getListOfStringsMatchingLastWord(args, "drive");
        if (args.length == 2 && (args[0].equals("board") || args[0].equals("fire")) || args.length == 3 && args[0].equals("board")) {
            List<String> ids = new ArrayList<>();
            for (Entity entity : nearby(player)) if ((entity instanceof EntityNPCInterface) == (args.length == 2)) ids.add(entity.getUniqueID().toString());
            return getListOfStringsMatchingLastWord(args, ids);
        }
        if (args.length == 3 && args[0].equals("fire")) {
            UUID id; try { id = UUID.fromString(args[1]); } catch (IllegalArgumentException invalid) { return Collections.emptyList(); }
            Entity npc = player.getServerWorld().getEntityFromUuid(id);
            Entity vehicle = npc instanceof EntityNPCInterface && player.getDistanceSq(npc) <= 100 ? VehicleAPI.vehicle((EntityNPCInterface)npc) : null;
            VehicleAPI.Snapshot snapshot = vehicle == null ? null : VehicleAPI.inspect(vehicle); List<String> stations = new ArrayList<>();
            if (snapshot != null) for (VehicleAdapter.Station station : snapshot.description().stations()) stations.add(station.id());
            return getListOfStringsMatchingLastWord(args, stations);
        }
        return Collections.emptyList();
    }
}
