package bin.cnpccar.api;

import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.entity.Entity;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.text.ITextComponent;
import net.minecraft.util.text.TextComponentString;
import noppes.npcs.entity.EntityNPCInterface;

/** All mutations run on the logical server thread. describe may also serve previews. */
public interface VehicleAdapter {
    enum Category { HELICOPTER, AIRPLANE, TANK, CAR, FIXED, BOAT }
    enum Capability { GROUND, AIR, WATER, DRIVER, PASSENGER, WEAPONS, TURRET, FUEL, AMMUNITION, REVERSE, SPEED_LIMIT, HOVER, TAKE_OFF, LAND, DIVE, GEAR, DRIFT, RAM }

    final class Seat {
        private final String id, name, nameJson;
        private final boolean driver, npcAllowed, playerAllowed;
        private final UUID occupant;
        private final Set<String> stations;
        public Seat(String id, String name, boolean driver, boolean npcAllowed, boolean playerAllowed, UUID occupant, Set<String> stations, String nameJson) {
            this.id = id; this.name = name; this.driver = driver; this.npcAllowed = npcAllowed; this.playerAllowed = playerAllowed; this.occupant = occupant;
            this.stations = Collections.unmodifiableSet(new LinkedHashSet<>(stations)); this.nameJson = nameJson;
        }
        public Seat(String id, String name, boolean driver, boolean npcAllowed, boolean playerAllowed, UUID occupant, Set<String> stations) { this(id, new TextComponentString(name), driver, npcAllowed, playerAllowed, occupant, stations); }
        public Seat(String id, ITextComponent name, boolean driver, boolean npcAllowed, boolean playerAllowed, UUID occupant, Set<String> stations) { this(id, name.getUnformattedText(), driver, npcAllowed, playerAllowed, occupant, stations, ITextComponent.Serializer.componentToJson(name)); }
        public String id() { return id; }
        public String name() { return name; }
        public boolean driver() { return driver; }
        public boolean npcAllowed() { return npcAllowed; }
        public boolean playerAllowed() { return playerAllowed; }
        public UUID occupant() { return occupant; }
        public Set<String> stations() { return stations; }
        public String nameJson() { return nameJson; }
        public ITextComponent displayName() { return ITextComponent.Serializer.jsonToComponent(nameJson); }
        @Override public boolean equals(Object o) { if (this == o) return true; if (!(o instanceof Seat)) return false; Seat s = (Seat)o; return driver == s.driver && npcAllowed == s.npcAllowed && playerAllowed == s.playerAllowed && Objects.equals(id, s.id) && Objects.equals(name, s.name) && Objects.equals(occupant, s.occupant) && stations.equals(s.stations) && Objects.equals(nameJson, s.nameJson); }
        @Override public int hashCode() { return Objects.hash(id, name, driver, npcAllowed, playerAllowed, occupant, stations, nameJson); }
    }
    final class Station {
        private final String id, name, weaponId, nameJson;
        private final Set<String> seats;
        private final boolean driverAllowed, remoteAllowed, noConsume;
        private final int capacity;
        public Station(String id, String name, Set<String> seats, boolean driverAllowed, boolean remoteAllowed, String weaponId, int capacity, boolean noConsume, String nameJson) {
            this.id = id; this.name = name; this.seats = Collections.unmodifiableSet(new LinkedHashSet<>(seats)); this.driverAllowed = driverAllowed; this.remoteAllowed = remoteAllowed; this.weaponId = weaponId; this.capacity = capacity; this.noConsume = noConsume; this.nameJson = nameJson;
        }
        public Station(String id, String name, Set<String> seats, boolean driverAllowed, boolean remoteAllowed, String weaponId, int capacity, boolean noConsume) { this(id, new TextComponentString(name), seats, driverAllowed, remoteAllowed, weaponId, capacity, noConsume); }
        public Station(String id, ITextComponent name, Set<String> seats, boolean driverAllowed, boolean remoteAllowed, String weaponId, int capacity, boolean noConsume) { this(id, name.getUnformattedText(), seats, driverAllowed, remoteAllowed, weaponId, capacity, noConsume, ITextComponent.Serializer.componentToJson(name)); }
        public String id() { return id; }
        public String name() { return name; }
        public Set<String> seats() { return seats; }
        public boolean driverAllowed() { return driverAllowed; }
        public boolean remoteAllowed() { return remoteAllowed; }
        public String weaponId() { return weaponId; }
        public int capacity() { return capacity; }
        public boolean noConsume() { return noConsume; }
        public String nameJson() { return nameJson; }
        public ITextComponent displayName() { return ITextComponent.Serializer.jsonToComponent(nameJson); }
        @Override public boolean equals(Object o) { if (this == o) return true; if (!(o instanceof Station)) return false; Station s = (Station)o; return driverAllowed == s.driverAllowed && remoteAllowed == s.remoteAllowed && noConsume == s.noConsume && capacity == s.capacity && Objects.equals(id, s.id) && Objects.equals(name, s.name) && seats.equals(s.seats) && Objects.equals(weaponId, s.weaponId) && Objects.equals(nameJson, s.nameJson); }
        @Override public int hashCode() { return Objects.hash(id, name, seats, driverAllowed, remoteAllowed, weaponId, capacity, noConsume, nameJson); }
    }
    final class Description {
        private final ResourceLocation id;
        private final Category category;
        private final Set<Capability> capabilities;
        private final List<Seat> seats;
        private final List<Station> stations;
        private final AxisAlignedBB bounds;
        private final double maxSpeed, stepHeight, turnRadius;
        public Description(ResourceLocation id, Category category, Set<Capability> capabilities, List<Seat> seats, List<Station> stations, AxisAlignedBB bounds, double maxSpeed, double stepHeight, double turnRadius) {
            this.id = id; this.category = category; this.capabilities = Collections.unmodifiableSet(new LinkedHashSet<>(capabilities)); this.seats = Collections.unmodifiableList(new ArrayList<>(seats)); this.stations = Collections.unmodifiableList(new ArrayList<>(stations)); this.bounds = bounds; this.maxSpeed = maxSpeed; this.stepHeight = stepHeight; this.turnRadius = turnRadius;
        }
        public ResourceLocation id() { return id; }
        public Category category() { return category; }
        public Set<Capability> capabilities() { return capabilities; }
        public List<Seat> seats() { return seats; }
        public List<Station> stations() { return stations; }
        public AxisAlignedBB bounds() { return bounds; }
        public double maxSpeed() { return maxSpeed; }
        public double stepHeight() { return stepHeight; }
        public double turnRadius() { return turnRadius; }
        public boolean has(Capability capability) { return capabilities.contains(capability); }
        @Override public boolean equals(Object o) { if (this == o) return true; if (!(o instanceof Description)) return false; Description d = (Description)o; return Objects.equals(id, d.id) && category == d.category && capabilities.equals(d.capabilities) && seats.equals(d.seats) && stations.equals(d.stations) && Objects.equals(bounds, d.bounds) && Double.compare(maxSpeed, d.maxSpeed) == 0 && Double.compare(stepHeight, d.stepHeight) == 0 && Double.compare(turnRadius, d.turnRadius) == 0; }
        @Override public int hashCode() { return Objects.hash(id, category, capabilities, seats, stations, bounds, maxSpeed, stepHeight, turnRadius); }
    }
    final class Control {
        public static final Control STOP = new Control(0, 0, 0, 0, 0, 0, 0, true, false, true);
        private final double throttle, steering, pitch, roll, yaw, lift, speedFraction;
        private final boolean brake, hover, gearDown;
        public Control(double throttle, double steering, double pitch, double roll, double yaw, double lift, double speedFraction, boolean brake, boolean hover, boolean gearDown) {
            for (double value : new double[]{throttle, steering, pitch, roll, yaw, lift}) if (!Double.isFinite(value) || Math.abs(value) > 1) throw new IllegalArgumentException("control");
            if (!Double.isFinite(speedFraction) || speedFraction < 0 || speedFraction > 1) throw new IllegalArgumentException("speedFraction");
            this.throttle = throttle; this.steering = steering; this.pitch = pitch; this.roll = roll; this.yaw = yaw; this.lift = lift; this.speedFraction = speedFraction; this.brake = brake; this.hover = hover; this.gearDown = gearDown;
        }
        public double throttle() { return throttle; }
        public double steering() { return steering; }
        public double pitch() { return pitch; }
        public double roll() { return roll; }
        public double yaw() { return yaw; }
        public double lift() { return lift; }
        public double speedFraction() { return speedFraction; }
        public boolean brake() { return brake; }
        public boolean hover() { return hover; }
        public boolean gearDown() { return gearDown; }
        @Override public boolean equals(Object o) { if (this == o) return true; if (!(o instanceof Control)) return false; Control c = (Control)o; return Double.compare(throttle,c.throttle)==0 && Double.compare(steering,c.steering)==0 && Double.compare(pitch,c.pitch)==0 && Double.compare(roll,c.roll)==0 && Double.compare(yaw,c.yaw)==0 && Double.compare(lift,c.lift)==0 && Double.compare(speedFraction,c.speedFraction)==0 && brake==c.brake && hover==c.hover && gearDown==c.gearDown; }
        @Override public int hashCode() { return Objects.hash(throttle, steering, pitch, roll, yaw, lift, speedFraction, brake, hover, gearDown); }
    }
    final class Shot {
        private final EntityNPCInterface npc; private final Entity target; private final Vec3d aim; private final double spread; private final boolean noConsume; private final BooleanSupplier valid;
        public Shot(EntityNPCInterface npc, Entity target, Vec3d aim, double spread, boolean noConsume, BooleanSupplier valid) { this.npc=npc; this.target=target; this.aim=aim; this.spread=spread; this.noConsume=noConsume; this.valid=valid; }
        public EntityNPCInterface npc() { return npc; } public Entity target() { return target; } public Vec3d aim() { return aim; } public double spread() { return spread; } public boolean noConsume() { return noConsume; } public BooleanSupplier valid() { return valid; }
        @Override public boolean equals(Object o) { if (this==o) return true; if (!(o instanceof Shot)) return false; Shot s=(Shot)o; return Objects.equals(npc,s.npc) && Objects.equals(target,s.target) && Objects.equals(aim,s.aim) && Double.compare(spread,s.spread)==0 && noConsume==s.noConsume && Objects.equals(valid,s.valid); }
        @Override public int hashCode() { return Objects.hash(npc,target,aim,spread,noConsume,valid); }
    }
    final class FireResult {
        private final boolean accepted; private final int consumed; private final String code;
        public FireResult(boolean accepted, int consumed, String code) { this.accepted=accepted; this.consumed=consumed; this.code=code; }
        public boolean accepted() { return accepted; } public int consumed() { return consumed; } public String code() { return code; }
        public static FireResult rejected(String code) { return new FireResult(false,0,code); }
        @Override public boolean equals(Object o) { if (this==o) return true; if (!(o instanceof FireResult)) return false; FireResult r=(FireResult)o; return accepted==r.accepted && consumed==r.consumed && Objects.equals(code,r.code); }
        @Override public int hashCode() { return Objects.hash(accepted,consumed,code); }
    }
    String id();
    /** Convert a native seat child to its real vehicle. Never replace actual Seat.occupant UUIDs. */
    default Entity root(Entity entity) { return entity; }
    boolean supports(Entity entity);
    boolean valid(Entity vehicle);
    Description describe(Entity vehicle);
    /** Native forward heading in Minecraft degrees: 0 is +Z, -90 is +X. */
    default double heading(Entity vehicle) { return vehicle.rotationYaw; }
    boolean enter(Entity vehicle, EntityNPCInterface npc, String seatId);
    void control(Entity vehicle, EntityNPCInterface npc, Control input, boolean freeEnergy);
    void stop(Entity vehicle);
    default void releaseDriver(Entity vehicle, EntityNPCInterface npc) {
        boolean otherDriver = describe(vehicle).seats().stream().anyMatch(s -> s.driver() && s.occupant()!=null && !s.occupant().equals(npc.getUniqueID()));
        if (!otherDriver) stop(vehicle);
    }
    void release(Entity vehicle);
    void releaseAim(Entity vehicle, Station station, EntityNPCInterface npc);
    int ammunition(Entity vehicle, Station station);
    default int shotCost(Entity vehicle, Station station) { return 1; }
    default Vec3d shotOrigin(Entity vehicle, Station station) { return describe(vehicle).bounds().getCenter(); }
    /** Native stick intent that pitches a fixed-wing weapon toward a world point. */
    double pitchToward(Entity vehicle, Station station, Vec3d point);
    /** Native aileron intent for wings-level autonomous flight; public Control stays a stick request. */
    default double levelRoll(Entity vehicle) { return 0; }
    /** Collective needed to balance native gravity at the current attitude during autonomous altitude control. */
    default double altitudeTrim(Entity vehicle) { return 0; }
    /** Extra forward travel while native thrust redirects a fixed-wing velocity vector. */
    default double turnResponseDistance(Entity vehicle) { return 0; }
    /** A vehicle's outgoing native projectile is not a persistent navigation obstacle. */
    default boolean ownsProjectile(Entity vehicle, Entity projectile) { return false; }
    default boolean canAimAt(Entity vehicle, Station station, EntityNPCInterface npc, Vec3d point) { return true; }
    VehicleResult replenish(Entity vehicle, Station station, int amount, int limit);
    void aim(Entity vehicle, Station station, EntityNPCInterface npc, Vec3d point, double precision);
    default void aim(Entity vehicle, Station station, EntityNPCInterface npc, Entity target, double precision) { aim(vehicle,station,npc,target.getEntityBoundingBox().getCenter(),precision); }
    /** accepted is submission, not a confirmed native shot; completion runs on the server thread. */
    FireResult fire(Entity vehicle, Station station, Shot shot, Consumer<FireResult> completion);
    boolean ready(Entity vehicle, Station station);
    void reload(Entity vehicle, Station station);
}
