package bin.cnpccar.adapter.eternal;

import bin.cnpccar.api.VehicleAdapter;
import bin.cnpccar.api.VehicleEvents;
import bin.cnpccar.api.VehicleResult;
import bin.cnpccar.core.VehicleCore;
import bin.cnpccar.combat.AmmunitionSystem;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import noppes.npcs.entity.EntityNPCInterface;
import org.ywzj.vehicle.api.event.VehicleFireEvent;
import org.ywzj.vehicle.custom.CommonAssetsManager;
import org.ywzj.vehicle.custom.part.data.WeaponUnitData;
import org.ywzj.vehicle.entity.vehicle.*;
import org.ywzj.vehicle.vehicle.control.ControlUnit;
import org.ywzj.vehicle.vehicle.part.*;
import org.ywzj.vehicle.vehicle.pojo.AimContext;
import org.ywzj.vehicle.vehicle.weapon.*;

/** Optional ywzj_vehicle types stay in this package. No Car physics or hard-coded vehicle IDs. */
public final class EternalAdapter implements VehicleAdapter {
    private record Driver(EntityNPCInterface npc, long tick) {}
    private record Aim(EntityNPCInterface npc, Vec3 point, double precision, boolean original) {}
    private static final Map<AbstractVehicle, Driver> FREE_DRIVING = new WeakHashMap<>();
    private final Map<WeaponUnit, Aim> aiming = new WeakHashMap<>();
    private static Active active;
    private static final class Active {
        final Entity vehicle;
        final Shot shot;
        final Station station;
        final AbstractVehicleWeapon<?> weapon;
        boolean fired;
        Active(Entity vehicle, Shot shot, Station station, AbstractVehicleWeapon<?> weapon) {
            this.vehicle = vehicle; this.shot = shot; this.station = station; this.weapon = weapon;
        }
    }
    public EternalAdapter() { MinecraftForge.EVENT_BUS.addListener(this::completed); }
    public static boolean managedAuto(WeaponUnit unit) {
        return VehicleCore.managed(unit.getOwner(), unit.getVehicle());
    }
    @Override public String id() { return "ywzj_vehicle"; }
    @Override public boolean supports(Entity entity) {
        return entity instanceof AbstractVehicle vehicle
            && CommonAssetsManager.vehicleDataManager().getVehicleData(vehicle.getVehicleId()).isPresent();
    }
    @Override public boolean valid(Entity vehicle) { return !vehicle.isRemoved() && !((AbstractVehicle)vehicle).isDestroyed(); }
    @Override public Description describe(Entity entity) {
        AbstractVehicle vehicle = (AbstractVehicle)entity;
        EnumSet<Capability> caps = EnumSet.noneOf(Capability.class);
        Category category = Category.FIXED;
        double maxSpeed = 0;
        if (vehicle instanceof WheeledVehicle car) { category = Category.CAR; maxSpeed = car.maxSpeedForward; caps.add(Capability.GROUND); }
        else if (vehicle instanceof TrackedVehicle tank) { category = Category.TANK; maxSpeed = tank.maxSpeedForward; caps.add(Capability.GROUND); }
        else if (vehicle instanceof VesselVehicle boat) { category = Category.BOAT; maxSpeed = boat.maxSpeedForward; caps.add(Capability.WATER); }
        else if (vehicle instanceof RotaryWingVehicle helicopter) {
            category = Category.HELICOPTER; maxSpeed = helicopter.maxAirSpeed;
            caps.addAll(EnumSet.of(Capability.AIR, Capability.HOVER, Capability.TAKE_OFF, Capability.LAND));
            if (helicopter.landingGear != null) caps.add(Capability.GEAR);
        } else if (vehicle instanceof FixedWingVehicle plane) {
            category = Category.AIRPLANE; caps.addAll(EnumSet.of(Capability.AIR, Capability.TAKE_OFF, Capability.LAND));
            if (plane.landingGear != null) caps.add(Capability.GEAR);
            // This native aerodynamic model has no maximum-speed setting. Do not invent one.
        }
        if (maxSpeed > 0) caps.add(Capability.SPEED_LIMIT);
        if (caps.contains(Capability.GROUND) || caps.contains(Capability.WATER)) caps.add(Capability.REVERSE);
        if (caps.contains(Capability.GROUND)) caps.add(Capability.RAM);
        if (vehicle.energyInfo.energyCapacity > 0) caps.add(Capability.FUEL);
        List<Seat> seats = new ArrayList<>();
        List<Station> stations = new ArrayList<>();
        for (PartUnit<?> part : vehicle.getPartUnits()) if (part instanceof WeaponUnit unit) {
            Set<String> allowed = new LinkedHashSet<>();
            for (AbstractVehicle.Seat seat : vehicle.seats)
                if (seat.partUnit == unit || unit.getRootParentWeaponUnit() == seat.partUnit) allowed.add(seat.partUnit.getId());
            boolean driverAllowed = vehicle.seats.stream().anyMatch(seat -> seat.seatIndex == 0 && allowed.contains(seat.partUnit.getId()));
            for (AbstractVehicleWeapon<?> raw : unit.indexedWeapons) {
                AbstractVehicleWeapon<?> weapon = effective(unit, raw);
                stations.add(new Station(unit.getId() + "/" + raw.getSerializeId(), weapon.getDisplayName(),
                    allowed, driverAllowed, false, String.valueOf(weapon.getData().getWeaponId()), Math.max(0, weapon.getMaxCapacity()), true));
            }
            if (unit.getXRotMax() != unit.getXRotMin() || unit.getYRotMax() != unit.getYRotMin()) caps.add(Capability.TURRET);
        }
        boolean moving = caps.contains(Capability.GROUND) || caps.contains(Capability.AIR) || caps.contains(Capability.WATER);
        for (AbstractVehicle.Seat nativeSeat : vehicle.seats) {
            String seatId = nativeSeat.partUnit.getId();
            Set<String> weapons = new LinkedHashSet<>();
            for (Station station : stations) if (station.seats().contains(seatId)) weapons.add(station.id());
            Entity occupant = vehicle.level().getEntity(nativeSeat.passengerId);
            boolean driver = moving && nativeSeat.seatIndex == 0;
            seats.add(new Seat(seatId, nativeSeat.partUnit.getName(), driver, true, true,
                occupant == null ? null : occupant.getUUID(), weapons));
            caps.add(driver ? Capability.DRIVER : Capability.PASSENGER);
        }
        if (!stations.isEmpty()) caps.addAll(EnumSet.of(Capability.WEAPONS, Capability.AMMUNITION));
        return new Description(vehicle.getVehicleId(), category, caps, seats, stations, vehicle.getBoundingBox(), maxSpeed,
            vehicle.maxUpStep(), Math.max(1, vehicle.getBoundingBox().getZsize()));
    }
    @Override public boolean enter(Entity entity, EntityNPCInterface npc, String seatId) {
        AbstractVehicle vehicle = (AbstractVehicle)entity;
        int index = -1;
        for (int i = 0; i < vehicle.seats.size(); i++) if (vehicle.seats.get(i).partUnit.getId().equals(seatId)) { index = i; break; }
        if (index < 0) return false;
        AbstractVehicle.Seat seat = vehicle.seats.get(index);
        if (seat.passengerId == npc.getId() && npc.getVehicle() == vehicle) return true;
        if (seat.passengerId != -1) return false;
        if (npc.getVehicle() != vehicle && !npc.startRiding(vehicle, true)) return false;
        if (seat.passengerId == npc.getId()) return true;
        return vehicle.changeSeat(npc, index); // strict bounds checked above; native <= size check is insufficient
    }
    @Override public void control(Entity entity, EntityNPCInterface npc, Control input, boolean freeEnergy) {
        AbstractVehicle vehicle = (AbstractVehicle)entity;
        if (freeEnergy) FREE_DRIVING.put(vehicle, new Driver(npc, vehicle.level().getGameTime()));
        else FREE_DRIVING.remove(vehicle);
        ControlUnit unit = vehicle.controlUnit;
        unit.setOperator(npc); unit.reset();
        unit.xRot = (float)(-input.pitch() * 30);
        unit.yRot = (float)(vehicle.getYRot() + input.yaw() * 30);
        double speed = vehicle.getDeltaMovement().horizontalDistance();
        double forward = vehicle.getDeltaMovement().dot(vehicle.getLookAngle());
        double max = describe(vehicle).maxSpeed();
        boolean atLimit = max > 0 && speed >= max * input.speedFraction();
        unit.forward = input.throttle() > 0 && !atLimit && !input.brake();
        unit.backward = input.throttle() < 0 && !input.brake();
        if (input.brake() && speed > .02) { unit.backward = forward > 0; unit.forward = forward < 0; }
        unit.left = input.steering() < -.05; unit.right = input.steering() > .05;
        if (vehicle instanceof FixedWingVehicle plane) {
            unit.forward = false; unit.backward = input.brake() && vehicle.onGround();
            plane.setThrottleLevel((float)(Math.max(0, input.throttle()) * 100));
            // Native attitude-following computes pitch/yaw/roll; held keys integrate them indefinitely.
            unit.left = input.roll() < -.05; unit.right = input.roll() > .05;
            if (plane.landingGear != null) plane.landingGear.setOn(!input.gearDown());
            if (plane.airbrakeUnit != null) plane.airbrakeUnit.setOn(input.brake());
        } else if (vehicle instanceof RotaryWingVehicle helicopter) {
            unit.forward = false; unit.backward = false;
            unit.xRot = limitedPitch(vehicle, input, max);
            unit.left = input.roll() < -.05; unit.right = input.roll() > .05;
            Vec3 up = helicopter.relativeRotDirection(new Vec3(0, 1, 0), false);
            double density = vehicle.getY() < 64 ? 1 : Math.pow(Math.max(0, helicopter.ceiling - vehicle.getY()) / (helicopter.ceiling - 64), .2);
            double equilibrium = helicopter.physicsEngine.physicsInfo.mass * org.ywzj.vehicle.vehicle.PhysicsEngine.G * 400 * 100
                / (helicopter.mainRotorForce * density * Math.max(.25, up.y) * Math.max(.01, helicopter.getPower() / 100));
            double correction = input.hover() ? -vehicle.getDeltaMovement().y * 2 : input.lift();
            helicopter.setCollectivePitch((float)Mth.clamp(equilibrium + correction * 40, 0, 100));
            helicopter.hoverMode = input.hover();
            if (helicopter.landingGear != null) helicopter.landingGear.setOn(!input.gearDown());
        } else if (vehicle instanceof WheeledVehicle) unit.up = input.brake();
        if (!vehicle.isEngineOn() && input.throttle() != 0) vehicle.toggleEngine(true);
    }
    private static float limitedPitch(AbstractVehicle vehicle, Control input, double max) {
        if (max > 0 && vehicle.getDeltaMovement().length() >= max * input.speedFraction()) return 0;
        double pitch = -input.pitch() * 30;
        // Native movement discards each axis below .001; a stationary rotor needs a small initial tilt.
        if (pitch != 0 && vehicle.getDeltaMovement().horizontalDistance() < .002 && Math.abs(pitch) < 4) pitch = Math.copySign(4, pitch);
        return (float)pitch;
    }
    @Override public void stop(Entity entity) {
        AbstractVehicle vehicle = (AbstractVehicle)entity;
        FREE_DRIVING.remove(vehicle);
        vehicle.controlUnit.reset();
        if (vehicle instanceof RotaryWingVehicle helicopter) helicopter.hoverMode = true;
        else if (vehicle instanceof FixedWingVehicle plane && !vehicle.onGround()) {
            vehicle.controlUnit.xRot = 0; vehicle.controlUnit.yRot = vehicle.getYRot();
            plane.setThrottleLevel(60); // native level-flight safety input, not replacement flight physics
        } else {
            vehicle.controlUnit.yRot = vehicle.getYRot();
            vehicle.controlUnit.backward = vehicle.getDeltaMovement().dot(vehicle.getLookAngle()) > .02;
        }
    }
    public static boolean freeDriving(AbstractVehicle vehicle) {
        Driver driver = FREE_DRIVING.get(vehicle);
        return driver != null && vehicle.level().getGameTime() - driver.tick() <= 1
            && VehicleCore.managed(driver.npc(), vehicle) && vehicle.controlUnit.getOperator() == driver.npc()
            && (vehicle.seats.isEmpty() || vehicle.seats.get(0).passengerId == -1 || vehicle.seats.get(0).passengerId == driver.npc().getId());
    }
    @Override public void release(Entity entity) {
        FREE_DRIVING.remove(entity);
        aiming.entrySet().removeIf(entry -> {
            if (entry.getKey().getVehicle() != entity) return false;
            entry.getKey().rotByAim = entry.getValue().original(); return true;
        });
    }
    @Override public void releaseDriver(Entity entity, EntityNPCInterface npc) {
        AbstractVehicle vehicle = (AbstractVehicle)entity;
        FREE_DRIVING.remove(vehicle);
        Entity driver = vehicle.seats.isEmpty() ? null : vehicle.level().getEntity(vehicle.seats.get(0).passengerId);
        if (driver == null || driver == npc) {
            stop(entity);
            if (vehicle.controlUnit.getOperator() == npc) vehicle.controlUnit.setOperator(null);
        }
    }
    @Override public void releaseAim(Entity entity, Station station, EntityNPCInterface npc) {
        WeaponUnit root = effective(unit(entity, station), raw(entity, station)).getWeaponUnit();
        aiming.entrySet().removeIf(entry -> {
            WeaponUnit part = entry.getKey();
            if (entry.getValue().npc() != npc || part.getVehicle() != entity
                || (part != root && part.getRootParentWeaponUnit() != root.getRootParentWeaponUnit())) return false;
            part.rotByAim = entry.getValue().original(); return true;
        });
    }
    private WeaponUnit unit(Entity entity, Station station) {
        for (PartUnit<?> part : ((AbstractVehicle)entity).getPartUnits()) if (part instanceof WeaponUnit unit)
            for (AbstractVehicleWeapon<?> weapon : unit.indexedWeapons)
                if ((unit.getId() + "/" + weapon.getSerializeId()).equals(station.id())) return unit;
        throw new IllegalStateException("Native station disappeared: " + station.id());
    }
    private AbstractVehicleWeapon<?> raw(Entity entity, Station station) {
        WeaponUnit unit = unit(entity, station);
        for (AbstractVehicleWeapon<?> weapon : unit.indexedWeapons)
            if ((unit.getId() + "/" + weapon.getSerializeId()).equals(station.id())) return weapon;
        throw new IllegalStateException("Native weapon disappeared: " + station.id());
    }
    private AbstractVehicleWeapon<?> effective(WeaponUnit unit, AbstractVehicleWeapon<?> weapon) {
        weapon = unit.proxyWeapon(weapon);
        return weapon instanceof VehicleMultiWeapons multi ? multi.getSelectedWeapon() : weapon;
    }
    @Override public int ammunition(Entity entity, Station station) { return effective(unit(entity, station), raw(entity, station)).getRemainAmmo(); }
    @Override public Vec3 shotOrigin(Entity entity, Station station) { return effective(unit(entity, station), raw(entity, station)).getWeaponUnit().aimContext().from; }
    @Override public int shotCost(Entity entity, Station station) {
        WeaponUnit unit = effective(unit(entity, station), raw(entity, station)).getWeaponUnit();
        return unit.getFiringMode() == WeaponUnitData.FiringMode.RIPPLE ? 1 : Math.max(1, unit.aimContexts().size());
    }
    @Override public VehicleResult replenish(Entity entity, Station station, int amount, int limit) {
        AbstractVehicleWeapon<?> weapon = effective(unit(entity, station), raw(entity, station));
        weapon.setRemainAmmo((int)Math.min(Math.min(limit, Math.max(0, weapon.getMaxCapacity())), (long)weapon.getRemainAmmo() + amount));
        return VehicleResult.ok();
    }
    @Override public void aim(Entity entity, Station station, EntityNPCInterface npc, Vec3 point, double precision) {
        WeaponUnit unit = effective(unit(entity, station), raw(entity, station)).getWeaponUnit();
        if (unit.getOwner() != npc) return;
        // Child guns can have no yaw axis; their authorized parent must turn the turret.
        WeaponUnit parent = unit.getRootParentWeaponUnit();
        if (parent.getOwner() == npc) unit = parent;
        // Native aim() propagates to child units; restore every flag we change when releasing it.
        Deque<WeaponUnit> parts = new ArrayDeque<>(); parts.add(unit);
        while (!parts.isEmpty()) {
            WeaponUnit part = parts.removeFirst();
            Aim previous = aiming.get(part);
            aiming.put(part, new Aim(npc, point, precision, previous == null ? part.rotByAim : previous.original()));
            part.rotByAim = true; parts.addAll(part.getSubWeaponUnits());
        }
        unit.aim(point);
    }
    @Override public boolean ready(Entity entity, Station station) {
        AbstractVehicleWeapon<?> weapon = effective(unit(entity, station), raw(entity, station));
        WeaponUnit unit = weapon.getWeaponUnit();
        Aim aim = aiming.get(unit);
        if (aim == null || unit.getOwner() != aim.npc() || unit.isDestroyed() || weapon.isCoolingDown() || weapon.isReloading()) return false;
        AimContext context = unit.aimContext();
        Vec3 direction = Vec3.directionFromRotation(context.direction.x, context.direction.y);
        return direction.dot(aim.point().subtract(context.from).normalize()) >= Math.cos(Math.toRadians(aim.precision()));
    }
    @Override public void reload(Entity entity, Station station) {
        AbstractVehicleWeapon<?> weapon = effective(unit(entity, station), raw(entity, station));
        if (weapon.canReload()) weapon.startReload();
    }
    @Override public FireResult fire(Entity entity, Station station, Shot shot, Consumer<FireResult> completion) {
        if (!shot.valid().getAsBoolean()) return FireResult.rejected("STALE_REQUEST");
        WeaponUnit unit = unit(entity, station);
        AbstractVehicleWeapon<?> raw = raw(entity, station);
        AbstractVehicleWeapon<?> weapon = effective(unit, raw);
        if (weapon.getWeaponUnit().getOwner() != shot.npc()) return FireResult.rejected("NATIVE_OPERATOR_REQUIRED");
        List<AimContext> contexts = new ArrayList<>(switch (weapon.getWeaponUnit().getFiringMode()) {
            case RIPPLE -> List.of(weapon.getWeaponUnit().aimContext());
            case SALVO, FULL_SALVO -> weapon.getWeaponUnit().aimContexts();
        });
        if (contexts.isEmpty()) return FireResult.rejected("NATIVE_WEAPON_REJECTED");
        for (AimContext context : contexts) {
            float pitch = context.direction.x + (float)(shot.npc().getRandom().nextGaussian() * shot.spread());
            float yaw = context.direction.y + (float)(shot.npc().getRandom().nextGaussian() * shot.spread());
            context.direction = new Vec2(Mth.clamp(pitch, -90, 90), yaw);
            context.position = context.from.add(Vec3.directionFromRotation(context.direction.x, context.direction.y)
                .scale(context.from.distanceTo(shot.aim())));
        }
        int before = weapon.getRemainAmmo();
        Active previous = active;
        Active request = new Active(entity, shot, station, weapon); active = request;
        try {
            if (!weapon.check(contexts, shot.npc())) return FireResult.rejected("NATIVE_WEAPON_REJECTED");
            ((AbstractVehicle)entity).shoot(unit.getIndex(), raw.getIndex(), contexts, shot.npc());
        }
        finally { active = previous; }
        if (!request.fired) return FireResult.rejected("NATIVE_WEAPON_NOT_FIRED");
        FireResult result = new FireResult(true, shot.noConsume() ? 0 : Math.max(0, before - weapon.getRemainAmmo()), "FIRED");
        completion.accept(result); return result;
    }
    private void completed(VehicleFireEvent.Post event) {
        if (active != null && event.getVehicle() == active.vehicle && event.getOperator() == active.shot.npc()
            && effective(event.getWeapon().getWeaponUnit(), event.getWeapon()) == active.weapon) active.fired = true;
    }
    /** Called only by the tightly scoped consumeAmmo Mixin; null preserves the native consumer. */
    public static boolean noConsume(AbstractVehicleWeapon<?> weapon) {
        return active != null && weapon == active.weapon && active.shot.noConsume();
    }
    public static boolean bypassAutoReload(AbstractVehicleWeapon<?> weapon) {
        AbstractVehicle vehicle = weapon.getVehicle();
        if (!VehicleCore.managed(weapon.getWeaponUnit().getOwner(), vehicle)) return false;
        var context = VehicleCore.INSTANCE.context(vehicle);
        if (context == null || !(context.adapter instanceof EternalAdapter adapter)) return false;
        return context.description.stations().stream().anyMatch(station -> adapter.effective(adapter.unit(vehicle, station), adapter.raw(vehicle, station)) == weapon
            && AmmunitionSystem.managedBypass(context, station));
    }
    public static int throwerCount(AbstractVehicleWeapon<?> weapon, int ammo, int requested) {
        if (noConsume(weapon)) return requested;
        int count = Math.min(ammo, requested);
        return active != null && weapon == active.weapon && count > 0
            && MinecraftForge.EVENT_BUS.post(new VehicleEvents.AmmoConsume(active.vehicle, active.shot.npc(), active.station.id(), count)) ? 0 : count;
    }
    public static Boolean consume(AbstractVehicleWeapon<?> weapon, List<AimContext> contexts) {
        if (active == null || weapon != active.weapon || contexts.isEmpty()) return null;
        if (active.shot.noConsume()) return true;
        int count = Math.min(weapon.getRemainAmmo(), contexts.size());
        return count > 0 && MinecraftForge.EVENT_BUS.post(new VehicleEvents.AmmoConsume(active.vehicle, active.shot.npc(), active.station.id(), count))
            ? false : null;
    }
}
