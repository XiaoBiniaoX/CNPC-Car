package bin.cnpccar.core;

import bin.cnpccar.api.VehicleAdapter;
import bin.cnpccar.api.VehicleAdapter.*;
import bin.cnpccar.combat.VehicleCombat;
import bin.cnpccar.combat.WeaponStation;
import bin.cnpccar.driver.DriverController;
import bin.cnpccar.passenger.PassengerSystem;
import java.util.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import noppes.npcs.entity.EntityNPCInterface;

/** Server-thread coordinator; decisions, seats and weapons belong to their respective systems. */
public final class VehicleCore {
    public static final VehicleCore INSTANCE = new VehicleCore();
    public static final class Context {
        public final Entity vehicle;
        public final VehicleAdapter adapter;
        public Description description;
        public final List<EntityNPCInterface> occupants = new ArrayList<>();
        public final Map<String, WeaponStation> stations = new LinkedHashMap<>();
        public Entity driver;
        public Entity target;
        public Vec3 destination;
        public final DriverController driverControl = new DriverController();
        public final VehicleCombat combat = new VehicleCombat();
        public long generation, refreshed = -1, completedTick = -1;
        Context(Entity vehicle, VehicleAdapter adapter) {
            this.vehicle = vehicle; this.adapter = adapter; description = adapter.describe(vehicle);
        }
        public ServerLevel level() { return (ServerLevel)vehicle.level(); }
        public Seat seat(Entity npc) {
            return description.seats().stream().filter(s -> npc.getUUID().equals(s.occupant())).findFirst().orElse(null);
        }
    }
    private final Map<UUID, Context> contexts = new LinkedHashMap<>();
    private final Set<EntityNPCInterface> npcs = new LinkedHashSet<>();
    private VehicleCore() {}
    public static NpcVehicleData data(EntityNPCInterface npc) { return ((NpcVehicleData.Access)npc).cnpccar$data(); }
    public static boolean server(Entity entity) {
        return entity != null && entity.level() instanceof ServerLevel level && level.getServer().isSameThread();
    }
    public static boolean validNpc(EntityNPCInterface npc) {
        return server(npc) && npc.isAlive() && !npc.isRemoved() && ((ServerLevel)npc.level()).getEntity(npc.getUUID()) == npc;
    }
    public static boolean managed(Entity npc, Entity vehicle) {
        return vehicle != null && npc instanceof EntityNPCInterface custom && validNpc(custom)
            && custom.getVehicle() == vehicle && vehicle.getUUID().equals(data(custom).vehicle);
    }
    public Context context(Entity vehicle) {
        if (!server(vehicle) || vehicle.isRemoved()) return null;
        VehicleAdapter adapter = VehicleRegistry.find(vehicle);
        if (adapter == null || !adapter.valid(vehicle)) return null;
        return contexts.computeIfAbsent(vehicle.getUUID(), ignored -> new Context(vehicle, adapter));
    }
    public Context riding(EntityNPCInterface npc) { return context(npc.getVehicle()); }
    public Collection<Context> contexts() { return List.copyOf(contexts.values()); }
    public void bind(EntityNPCInterface npc, Context context, Seat seat) {
        NpcVehicleData data = data(npc);
        if (data.vehicle != null && !context.vehicle.getUUID().equals(data.vehicle)) forget(npc, false);
        if (!context.vehicle.getUUID().equals(data.vehicle) || !seat.id().equals(data.seat)) {
            bin.cnpccar.CNPCCar.LOGGER.info("Car binding changed npc={} oldVehicle={} oldSeat={} vehicle={} seat={} riding={}",
                npc.getUUID(), data.vehicle, data.seat, context.vehicle.getUUID(), seat.id(), npc.getVehicle() == context.vehicle);
            context.combat.release(context, npc); context.driverControl.release(context, npc); context.generation++;
            npc.getNavigation().stop();
        }
        data.vehicle = context.vehicle.getUUID(); data.dimension = context.level().dimension().location().toString();
        data.seat = seat.id(); data.ignoredVehicle = null;
        npcs.add(npc);
        if (!context.occupants.contains(npc)) context.occupants.add(npc);
    }
    public void forget(EntityNPCInterface npc, boolean ignoreCurrentRide) {
        NpcVehicleData data = data(npc);
        Context context = contexts.get(data.vehicle);
        if (data.vehicle != null) bin.cnpccar.CNPCCar.LOGGER.info("Car binding removed npc={} vehicle={} seat={} actualRide={} ignore={}",
            npc.getUUID(), data.vehicle, data.seat, npc.getVehicle() == null ? null : npc.getVehicle().getUUID(), ignoreCurrentRide);
        if (context != null) {
            context.combat.release(context, npc); context.driverControl.release(context, npc);
            context.occupants.remove(npc); context.generation++;
        }
        data.unbind(); data.ignoredVehicle = ignoreCurrentRide && npc.getVehicle() != null ? npc.getVehicle().getUUID() : null;
    }
    public void remove(Entity vehicle) {
        Context context = contexts.remove(vehicle.getUUID());
        if (context == null) return;
        context.generation++; context.combat.releaseAll(context); context.driverControl.releaseAll(context); context.adapter.release(vehicle);
        for (EntityNPCInterface npc : List.copyOf(npcs)) if (vehicle.getUUID().equals(data(npc).vehicle)) data(npc).unbind();
    }
    @SubscribeEvent public void join(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide && event.getEntity() instanceof EntityNPCInterface npc) npcs.add(npc);
    }
    @SubscribeEvent public void leave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide) return;
        if (event.getEntity() instanceof EntityNPCInterface npc) { forget(npc, false); npcs.remove(npc); }
        else remove(event.getEntity());
    }
    @SubscribeEvent public void unload(LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) return;
        for (Context context : contexts()) if (context.vehicle.level() == event.getLevel()) remove(context.vehicle);
        npcs.removeIf(npc -> npc.level() == event.getLevel());
    }
    @SubscribeEvent public void stop(ServerStoppedEvent event) {
        for (Context context : contexts()) remove(context.vehicle);
        npcs.clear(); PureTasks.stop();
    }
    @SubscribeEvent public void start(ServerAboutToStartEvent event) { PureTasks.start(); }
    @SubscribeEvent public void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        for (Context context : contexts()) {
            if (context.vehicle.isRemoved() || !context.adapter.valid(context.vehicle)) {
                if (context.adapter.id().equals("superbwarfare")) bin.cnpccar.CNPCCar.LOGGER.warn("Car Superb core removed vehicle={} reason=INVALID_VEHICLE removed={} completedTick={}",
                    context.vehicle.getUUID(), context.vehicle.isRemoved(), context.completedTick);
                remove(context.vehicle); continue;
            }
            context.occupants.clear();
        }
        for (EntityNPCInterface npc : List.copyOf(npcs)) {
            if (!validNpc(npc)) {
                Context bound = contexts.get(data(npc).vehicle);
                if (bound != null && bound.adapter.id().equals("superbwarfare")) bin.cnpccar.CNPCCar.LOGGER.warn("Car Superb core NPC rejected npc={} id={} alive={} removed={} lookupSame={} actualRide={} completedTick={}",
                    npc.getUUID(), npc.getId(), npc.isAlive(), npc.isRemoved(), ((ServerLevel)npc.level()).getEntity(npc.getUUID()) == npc,
                    npc.getVehicle() == null ? null : npc.getVehicle().getUUID(), bound.completedTick);
                forget(npc, false); continue;
            }
            Entity vehicle = npc.getVehicle(); NpcVehicleData data = data(npc);
            if (vehicle == null) {
                if (data.vehicle != null) forget(npc, false);
                data.ignoredVehicle = null;
                if (npc.tickCount % 20 == 0) PassengerSystem.follow(npc);
                continue;
            }
            if (vehicle.getUUID().equals(data.ignoredVehicle)) continue;
            Context context = context(vehicle);
            if (context == null) { if (data.vehicle != null) forget(npc, false); continue; }
            long now = context.level().getGameTime();
            if (context.refreshed != now) { context.description = context.adapter.describe(vehicle); context.refreshed = now; }
            Seat seat = context.seat(npc);
            if (seat == null) {
                if (data.vehicle != null) bin.cnpccar.CNPCCar.LOGGER.warn("Car native seat missing npc={} vehicle={} boundSeat={} passengers={} seats={}",
                    npc.getUUID(), vehicle.getUUID(), data.seat, vehicle.getPassengers().stream().map(Entity::getUUID).toList(), context.description.seats());
                forget(npc, false); continue;
            }
            bind(npc, context, seat);
        }
        for (Context context : contexts()) {
            if (context.occupants.isEmpty()) {
                if (context.adapter.id().equals("superbwarfare")) bin.cnpccar.CNPCCar.LOGGER.info("Car Superb core removed vehicle={} reason=NO_MANAGED_OCCUPANTS completedTick={}",
                    context.vehicle.getUUID(), context.completedTick);
                remove(context.vehicle); continue;
            }
            PassengerSystem.tick(context);
            context.combat.tick(context);
            context.driverControl.tick(context);
            context.completedTick = context.level().getGameTime();
        }
    }
}
