package bin.cnpccar.api;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.BooleanSupplier;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import noppes.npcs.entity.EntityNPCInterface;

/** Adapter methods run on the server thread; describe() may also serve client previews. */
public interface VehicleAdapter {
    enum Category { HELICOPTER, AIRPLANE, TANK, CAR, FIXED, BOAT }
    enum Capability {
        GROUND, AIR, WATER, DRIVER, PASSENGER, WEAPONS, TURRET, FUEL, AMMUNITION,
        REVERSE, SPEED_LIMIT, HOVER, TAKE_OFF, LAND, DIVE, GEAR, DRIFT, RAM
    }
    record Seat(String id, String name, boolean driver, boolean npcAllowed, boolean playerAllowed,
                UUID occupant, Set<String> stations, String nameJson) {
        public Seat { stations = Set.copyOf(stations); }
        public Seat(String id, String name, boolean driver, boolean npcAllowed, boolean playerAllowed, UUID occupant, Set<String> stations) {
            this(id, Component.literal(name), driver, npcAllowed, playerAllowed, occupant, stations);
        }
        public Seat(String id, Component name, boolean driver, boolean npcAllowed, boolean playerAllowed, UUID occupant, Set<String> stations) {
            this(id, name.getString(), driver, npcAllowed, playerAllowed, occupant, stations, Component.Serializer.toJson(name));
        }
        public Component displayName() { return Component.Serializer.fromJson(nameJson); }
    }
    record Station(String id, String name, Set<String> seats, boolean driverAllowed,
                   boolean remoteAllowed, String weaponId, int capacity, boolean noConsume, String nameJson) {
        public Station { seats = Set.copyOf(seats); }
        public Station(String id, String name, Set<String> seats, boolean driverAllowed, boolean remoteAllowed, String weaponId, int capacity, boolean noConsume) {
            this(id, Component.literal(name), seats, driverAllowed, remoteAllowed, weaponId, capacity, noConsume);
        }
        public Station(String id, Component name, Set<String> seats, boolean driverAllowed, boolean remoteAllowed, String weaponId, int capacity, boolean noConsume) {
            this(id, name.getString(), seats, driverAllowed, remoteAllowed, weaponId, capacity, noConsume, Component.Serializer.toJson(name));
        }
        public Component displayName() { return Component.Serializer.fromJson(nameJson); }
    }
    record Description(ResourceLocation id, Category category, Set<Capability> capabilities,
                       List<Seat> seats, List<Station> stations, AABB bounds,
                       double maxSpeed, double stepHeight, double turnRadius) {
        public Description {
            capabilities = Set.copyOf(capabilities); seats = List.copyOf(seats); stations = List.copyOf(stations);
        }
        public boolean has(Capability capability) { return capabilities.contains(capability); }
    }
    record Control(double throttle, double steering, double pitch, double roll, double yaw, double lift,
                   double speedFraction, boolean brake, boolean hover, boolean gearDown) {
        public static final Control STOP = new Control(0, 0, 0, 0, 0, 0, 0, true, false, true);
        public Control {
            for (double value : new double[]{throttle, steering, pitch, roll, yaw, lift})
                if (!Double.isFinite(value) || Math.abs(value) > 1) throw new IllegalArgumentException("control");
            if (!Double.isFinite(speedFraction) || speedFraction < 0 || speedFraction > 1)
                throw new IllegalArgumentException("speedFraction");
        }
    }
    record Shot(EntityNPCInterface npc, Entity target, Vec3 aim, double spread, boolean noConsume, BooleanSupplier valid) {}
    /** accepted means submitted, not fired. Completion reports the native shot, on the server thread. */
    record FireResult(boolean accepted, int consumed, String code) {
        public static FireResult rejected(String code) { return new FireResult(false, 0, code); }
    }
    String id();
    boolean supports(Entity entity);
    boolean valid(Entity vehicle);
    Description describe(Entity vehicle);
    boolean enter(Entity vehicle, EntityNPCInterface npc, String seatId);
    void control(Entity vehicle, EntityNPCInterface npc, Control input, boolean freeEnergy);
    void stop(Entity vehicle);
    /** Release only this NPC's input; never overwrite a different native driver's input. */
    default void releaseDriver(Entity vehicle, EntityNPCInterface npc) {
        boolean otherDriver = describe(vehicle).seats().stream().anyMatch(seat -> seat.driver()
            && seat.occupant() != null && !seat.occupant().equals(npc.getUUID()));
        if (!otherDriver) stop(vehicle);
    }
    /** Release temporary aim/control overrides when management ends, including entity unload. */
    void release(Entity vehicle);
    void releaseAim(Entity vehicle, Station station, EntityNPCInterface npc);
    int ammunition(Entity vehicle, Station station);
    default int shotCost(Entity vehicle, Station station) { return 1; }
    default Vec3 shotOrigin(Entity vehicle, Station station) { return describe(vehicle).bounds().getCenter(); }
    /** Side-effect-free native firing-arc check, independent of current alignment or cooldown. */
    default boolean canAimAt(Entity vehicle, Station station, EntityNPCInterface npc, Vec3 point) { return true; }
    /** Real native supply; unsupported resource strategies return a failure, never a fabricated success. */
    VehicleResult replenish(Entity vehicle, Station station, int amount, int limit);
    void aim(Entity vehicle, Station station, EntityNPCInterface npc, Vec3 point, double precision);
    /** Existing point-only adapters remain compatible; native ballistic adapters can use target motion. */
    default void aim(Entity vehicle, Station station, EntityNPCInterface npc, Entity target, double precision) {
        aim(vehicle, station, npc, target.getBoundingBox().getCenter(), precision);
    }
    FireResult fire(Entity vehicle, Station station, Shot shot, Consumer<FireResult> completion);
    boolean ready(Entity vehicle, Station station);
    void reload(Entity vehicle, Station station);
}
