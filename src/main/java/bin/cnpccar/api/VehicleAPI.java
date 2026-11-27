package bin.cnpccar.api;

import bin.cnpccar.api.VehicleAdapter.*;
import bin.cnpccar.config.VehicleConfig;
import bin.cnpccar.core.*;
import bin.cnpccar.passenger.PassengerSystem;
import com.google.gson.JsonObject;
import java.util.List;
import java.util.UUID;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import noppes.npcs.entity.EntityNPCInterface;

/** Version 1 Java integration API. All calls require the logical server thread. */
public final class VehicleAPI {
    public static final int VERSION = 1;
    public record Snapshot(UUID vehicle, Description description, List<UUID> passengers, UUID driver, UUID target, Vec3 destination) {
        public Snapshot { passengers = List.copyOf(passengers); }
    }
    private VehicleAPI() {}
    public static boolean supported(Entity entity) { return VehicleCore.server(entity) && VehicleRegistry.find(entity) != null; }
    public static Snapshot inspect(Entity vehicle) {
        var context = VehicleCore.INSTANCE.context(vehicle);
        if (context == null) return null;
        Description description = context.adapter.describe(vehicle);
        UUID driver = description.seats().stream().filter(Seat::driver).map(Seat::occupant).filter(java.util.Objects::nonNull).findFirst().orElse(null);
        return new Snapshot(vehicle.getUUID(), description, vehicle.getPassengers().stream().map(Entity::getUUID).toList(), driver,
            context.target == null ? null : context.target.getUUID(), context.destination);
    }
    public static Entity vehicle(EntityNPCInterface npc) { return VehicleCore.validNpc(npc) && supported(npc.getVehicle()) ? npc.getVehicle() : null; }
    public static JsonObject configuration(EntityNPCInterface npc, Category category) {
        return VehicleCore.validNpc(npc) ? VehicleCore.data(npc).config(category).write() : null;
    }
    public static VehicleResult configure(EntityNPCInterface npc, Category category, JsonObject settings) {
        if (!VehicleCore.validNpc(npc)) return VehicleResult.fail("INVALID_NPC_OR_THREAD");
        VehicleConfig checked;
        try { checked = VehicleConfig.read(settings); }
        catch (IllegalArgumentException | IllegalStateException invalid) { return VehicleResult.fail("INVALID_CONFIGURATION"); }
        VehicleCore.data(npc).profiles.put(category, checked); VehicleCore.data(npc).revision++;
        var context = VehicleCore.INSTANCE.riding(npc);
        if (context != null) { context.combat.release(context, npc); context.driverControl.release(context, npc); context.generation++; }
        npc.updateClient = true;
        return VehicleResult.ok();
    }
    public static VehicleResult enter(EntityNPCInterface npc, Entity vehicle, String seat, boolean driving) { return PassengerSystem.enter(npc, vehicle, seat, driving); }
    public static VehicleResult exit(EntityNPCInterface npc) { return PassengerSystem.exit(npc); }
    public static VehicleResult unbind(EntityNPCInterface npc) { return PassengerSystem.unbind(npc); }
    public static VehicleResult setTarget(EntityNPCInterface npc, Entity target) {
        if (!VehicleCore.validNpc(npc)) return VehicleResult.fail("INVALID_NPC_OR_THREAD");
        var context = VehicleCore.INSTANCE.riding(npc);
        if (context == null || !context.occupants.contains(npc)) return VehicleResult.fail("NOT_MANAGED");
        if (target != null && (!target.isAlive() || target.isRemoved() || target.level() != npc.level() || target.getRootVehicle() == context.vehicle))
            return VehicleResult.fail("INVALID_TARGET");
        context.combat.releaseAll(context); context.target = target; context.generation++;
        return VehicleResult.ok();
    }
    public static VehicleResult navigate(EntityNPCInterface npc, Vec3 destination) {
        if (!VehicleCore.validNpc(npc)) return VehicleResult.fail("INVALID_NPC_OR_THREAD");
        var context = VehicleCore.INSTANCE.riding(npc);
        if (context == null || !context.occupants.contains(npc) || !context.description.has(Capability.DRIVER)
            || !VehicleCore.data(npc).config(context.description.category()).bool("drive")) return VehicleResult.fail("DRIVING_UNAVAILABLE");
        if (destination != null && (!Double.isFinite(destination.x) || !Double.isFinite(destination.y) || !Double.isFinite(destination.z)
            || destination.y < context.level().getMinBuildHeight() || destination.y >= context.level().getMaxBuildHeight())) return VehicleResult.fail("INVALID_DESTINATION");
        context.driverControl.releaseAll(context); context.destination = destination; context.generation++;
        return VehicleResult.ok();
    }
    public static VehicleResult control(EntityNPCInterface npc, Control input) {
        if (!VehicleCore.validNpc(npc) || input == null) return VehicleResult.fail("INVALID_NPC_OR_INPUT");
        var context = VehicleCore.INSTANCE.riding(npc);
        return context == null ? VehicleResult.fail("NOT_IN_SUPPORTED_VEHICLE") : context.driverControl.request(context, npc, input);
    }
    public static VehicleResult fire(EntityNPCInterface npc, String station, boolean noConsume) {
        if (!VehicleCore.validNpc(npc) || station == null || station.length() > 256) return VehicleResult.fail("INVALID_NPC_OR_STATION");
        var context = VehicleCore.INSTANCE.riding(npc);
        return context == null ? VehicleResult.fail("NOT_IN_SUPPORTED_VEHICLE") : context.combat.fire(context, npc, station, noConsume);
    }
    /** Register during common setup, before the server starts. */
    public static void registerAdapter(VehicleAdapter adapter) { VehicleRegistry.register(adapter); }
}
