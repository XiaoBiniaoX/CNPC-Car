package bin.cnpccar.adapter.superb;

import bin.cnpccar.api.VehicleAdapter;
import bin.cnpccar.api.VehicleResult;
import bin.cnpccar.core.VehicleCore;
import bin.cnpccar.combat.AmmunitionSystem;
import bin.cnpccar.combat.TargetAcquisition;
import bin.cnpccar.combat.VehicleCombat;
import bincnpc.gun.compat.superb.SuperbAmmo;
import com.atsuishio.superbwarfare.data.CustomData;
import com.atsuishio.superbwarfare.data.gun.*;
import com.atsuishio.superbwarfare.data.vehicle.subdata.*;
import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.atsuishio.superbwarfare.tools.RangeTool;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import noppes.npcs.entity.EntityNPCInterface;

/** Uses registered vehicle data and the original named vehicleShoot path, including addon weapons. */
public final class SuperbAdapter implements VehicleAdapter {
    private record Driver(EntityNPCInterface npc, long tick, boolean freeEnergy) {}
    private record Aim(EntityNPCInterface npc, Vec3 direction, Vec3 passengerDirection, double precision, long tick, boolean virtualOrigin) {}
    private static final Map<VehicleEntity, Driver> DRIVING = new WeakHashMap<>();
    private final Map<VehicleEntity, Map<String, Aim>> aiming = new WeakHashMap<>();
    private final Map<VehicleEntity, SuperbAim> mechanisms = new WeakHashMap<>();
    public SuperbAdapter() { SuperbNativeFire.register(); SuperbDiagnostics.register(); }
    @Override public String id() { return "superbwarfare"; }
    @Override public boolean supports(Entity entity) {
        return entity instanceof VehicleEntity vehicle && CustomData.VEHICLE_DATA.containsKey(vehicle.data().id);
    }
    @Override public boolean valid(Entity entity) {
        VehicleEntity vehicle = (VehicleEntity)entity;
        return !vehicle.isRemoved() && !vehicle.isWreck() && vehicle.getHealth() > 0;
    }
    @Override public Description describe(Entity entity) {
        VehicleEntity vehicle = (VehicleEntity)entity;
        EngineType engine = vehicle.computed().getEngineType();
        EnumSet<Capability> caps = EnumSet.noneOf(Capability.class);
        Category category = switch (vehicle.getVehicleType()) {
            case HELICOPTER, DRONE -> Category.HELICOPTER;
            case AIRPLANE, AIRSHIP -> Category.AIRPLANE;
            case TANK, APC, AA -> Category.TANK;
            case BOAT -> Category.BOAT;
            case CAR -> Category.CAR;
            default -> Category.FIXED;
        };
        switch (engine) {
            case WHEEL, TRACK, WHEELCHAIR -> caps.add(Capability.GROUND);
            case SHIP -> caps.add(Capability.WATER);
            case HELICOPTER -> caps.addAll(EnumSet.of(Capability.AIR, Capability.HOVER, Capability.TAKE_OFF, Capability.LAND));
            case AIRCRAFT, TOM6 -> caps.addAll(EnumSet.of(Capability.AIR, Capability.TAKE_OFF, Capability.LAND));
            case AIRSHIP -> caps.addAll(EnumSet.of(Capability.AIR, Capability.HOVER));
            default -> {}
        }
        if (vehicle.isAmphibious()) caps.add(Capability.WATER);
        boolean npcDriver = engine != EngineType.EMPTY && engine != EngineType.FIXED && engine != EngineType.TOM6;
        if (npcDriver) caps.add(Capability.DRIVER);
        if (vehicle.hasEnergyStorage() && npcDriver) caps.add(Capability.FUEL);
        double maxSpeed = 0;
        EngineInfo info = vehicle.getEngineInfo();
        if (info instanceof EngineInfo.Wheel wheel) maxSpeed = wheel.getMaxForwardSpeedRate();
        else if (info instanceof EngineInfo.WheelChair chair) maxSpeed = chair.getMaxForwardSpeedRate();
        else if (info instanceof EngineInfo.Ship ship) maxSpeed = ship.getMaxForwardSpeedRate();
        if (maxSpeed > 0) caps.add(Capability.SPEED_LIMIT);
        if (engine == EngineType.WHEEL || engine == EngineType.TRACK || engine == EngineType.WHEELCHAIR || engine == EngineType.SHIP) caps.add(Capability.REVERSE);
        if (vehicle.canCrushEntities() && caps.contains(Capability.GROUND)) caps.add(Capability.RAM);
        if (engine == EngineType.WHEEL || engine == EngineType.TRACK) caps.add(Capability.DRIFT);
        if (info instanceof EngineInfo.Aircraft plane && plane.getHasGear()) caps.add(Capability.GEAR);
        if (vehicle.hasTurret() || vehicle.hasPassengerWeaponStation()) caps.add(Capability.TURRET);
        List<Seat> seats = new ArrayList<>();
        List<Station> stations = new ArrayList<>();
        List<SeatInfo> nativeSeats = vehicle.computed().seats();
        for (var entry : vehicle.getGunDataMap().entrySet()) {
            String name = entry.getKey(); GunData gun = entry.getValue();
            if (name.startsWith("@")) continue; // Native inheritance templates are not mounted weapon stations.
            Set<String> allowed = new LinkedHashSet<>();
            for (int i = 0; i < nativeSeats.size(); i++) if (nativeSeats.get(i).weapons().contains(name)) allowed.add(Integer.toString(i));
            SuperbAmmo.selected(gun); // reuse Gun's native consumer initialization, not a duplicate ammo factory
            stations.add(new Station(name, gun.stack().getHoverName(), allowed, allowed.contains("0"), true,
                gun.id, Math.max(0, gun.get(GunProp.MAGAZINE)), true));
        }
        for (int i = 0; i < nativeSeats.size(); i++) {
            String seat = Integer.toString(i); Set<String> weapons = new LinkedHashSet<>();
            for (Station station : stations) if (station.seats().contains(seat)) weapons.add(station.id());
            Entity passenger = vehicle.getNthEntity(i);
            seats.add(new Seat(seat, i == 0 && npcDriver ? Component.translatable("cnpccar.gui.driverSeat") : Component.translatable("cnpccar.gui.seatNumber", i + 1), i == 0 && npcDriver,
                true, true, passenger == null ? null : passenger.getUUID(), weapons));
        }
        if (!seats.isEmpty()) caps.add(Capability.PASSENGER);
        if (!stations.isEmpty()) caps.addAll(EnumSet.of(Capability.WEAPONS, Capability.AMMUNITION));
        return new Description(new ResourceLocation(vehicle.data().id), category, caps, seats, stations,
            vehicle.getCombinedAABB(), maxSpeed, vehicle.getStepHeight(), Math.max(1, vehicle.getCombinedAABB().getZsize()));
    }
    @Override public boolean enter(Entity entity, EntityNPCInterface npc, String seatId) {
        VehicleEntity vehicle = (VehicleEntity)entity;
        int index = Integer.parseInt(seatId); // only the native seat IDs returned by describe reach this boundary
        if (index < 0 || index >= vehicle.getMaxPassengers()) return false;
        if (npc.getVehicle() == vehicle && vehicle.getSeatIndex(npc) == index) return true;
        if (vehicle.getNthEntity(index) != null) return false;
        if (npc.getVehicle() != vehicle && !npc.startRiding(vehicle, true)) return false;
        return vehicle.getSeatIndex(npc) == index || vehicle.changeSeat(npc, index);
    }
    @Override public void control(Entity entity, EntityNPCInterface npc, Control input, boolean freeEnergy) {
        VehicleEntity vehicle = (VehicleEntity)entity;
        DRIVING.put(vehicle, new Driver(npc, vehicle.level().getGameTime(), freeEnergy));
        EngineType engine = vehicle.computed().getEngineType();
        double max = describe(vehicle).maxSpeed();
        boolean limited = max > 0 && vehicle.getDeltaMovement().horizontalDistance() >= max * input.speedFraction();
        vehicle.setFireInputDown(false); vehicle.setSprintInputDown(false);
        vehicle.setForwardInputDown(input.throttle() > .01 && !limited && !input.brake());
        vehicle.setBackInputDown(input.throttle() < -.01 && !input.brake());
        vehicle.setLeftInputDown(input.steering() < -.05); vehicle.setRightInputDown(input.steering() > .05);
        vehicle.setUpInputDown(input.brake()); vehicle.setDownInputDown(false); vehicle.mouseInput(0, 0);
        if (engine == EngineType.WHEELCHAIR) {
            // The native chair steers from its rider's head; UP is jump, never a brake.
            npc.setYHeadRot((float)(vehicle.getYRot() + input.steering() * 60));
            vehicle.setUpInputDown(false);
            if (input.brake() && vehicle.getDeltaMovement().horizontalDistance() > .03) {
                double forward = vehicle.getDeltaMovement().dot(vehicle.getLookAngle());
                vehicle.setBackInputDown(forward > 0); vehicle.setForwardInputDown(forward < 0);
            }
        } else if (engine == EngineType.AIRCRAFT) {
            double pitchError = Mth.wrapDegrees(-input.pitch() * 30 - vehicle.getXRot());
            double rollError = input.roll() * 20 - vehicle.getRoll();
            vehicle.mouseInput(input.yaw() * 8, Mth.clamp(pitchError * .1, -2, 2));
            vehicle.setLeftInputDown(rollError < -5); vehicle.setRightInputDown(rollError > 5);
            vehicle.setBackInputDown(input.throttle() < .2); vehicle.setDownInputDown(input.brake());
            vehicle.setUpInputDown(false); vehicle.setGearUp(!input.gearDown());
        } else if (engine == EngineType.HELICOPTER) {
            double pitchError = Mth.wrapDegrees(-input.pitch() * 30 - vehicle.getXRot());
            double rollError = input.roll() * 20 - vehicle.getRoll();
            vehicle.mouseInput(input.yaw() * 2, Mth.clamp(pitchError * .1, -2, 2));
            vehicle.setLeftInputDown(rollError < -5); vehicle.setRightInputDown(rollError > 5);
            vehicle.setHoverMode(input.hover()); vehicle.setUpInputDown(false);
            vehicle.setForwardInputDown(input.lift() > .05 || (!vehicle.getEngineStartOver() && input.throttle() > .01));
            vehicle.setBackInputDown(input.lift() < -.05); vehicle.setDownInputDown(input.lift() < -.5);
        } else if (engine == EngineType.AIRSHIP) {
            vehicle.setUpInputDown(input.lift() > .05); vehicle.setDownInputDown(input.lift() < -.05);
        }
    }
    public static EntityNPCInterface controlledDriver(VehicleEntity vehicle) {
        Driver driver = DRIVING.get(vehicle);
        return driver != null && vehicle.level().getGameTime() - driver.tick() <= 1
            && VehicleCore.managed(driver.npc(), vehicle)
            && (vehicle.getNthEntity(0) == null || vehicle.getNthEntity(0) == driver.npc()) ? driver.npc() : null;
    }
    public static boolean freeDriving(VehicleEntity vehicle) {
        Driver driver = DRIVING.get(vehicle);
        return driver != null && driver.freeEnergy() && controlledDriver(vehicle) != null;
    }
    public static boolean bypassAutoReload(Entity supplier, GunData gun) {
        if (!(supplier instanceof VehicleEntity vehicle) || !VehicleCore.server(vehicle)) return false;
        var context = VehicleCore.INSTANCE.context(vehicle);
        return context != null && context.description.stations().stream().anyMatch(station -> vehicle.getGunData(station.id()) == gun
            && AmmunitionSystem.managedBypass(context, station));
    }
    @Override public void stop(Entity entity) {
        VehicleEntity vehicle = (VehicleEntity)entity; DRIVING.remove(vehicle);
        vehicle.processInput((short)0); vehicle.mouseInput(0, 0);
        if (vehicle.computed().getEngineType() == EngineType.HELICOPTER) vehicle.setHoverMode(true);
        else if (vehicle.computed().getEngineType() == EngineType.AIRCRAFT && !vehicle.onGround()) {
            vehicle.setForwardInputDown(vehicle.getPower() < .6F); vehicle.setBackInputDown(vehicle.getPower() > .7F);
        } else vehicle.setUpInputDown(vehicle.computed().getEngineType() != EngineType.WHEELCHAIR);
    }
    @Override public void release(Entity entity) { DRIVING.remove(entity); aiming.remove(entity); mechanisms.remove(entity); }
    @Override public void releaseDriver(Entity entity, EntityNPCInterface npc) {
        VehicleEntity vehicle = (VehicleEntity)entity;
        DRIVING.remove(vehicle);
        Entity driver = vehicle.getNthEntity(0);
        if (driver == null || driver == npc) stop(entity);
    }
    @Override public void releaseAim(Entity entity, Station station, EntityNPCInterface npc) {
        Map<String, Aim> aims = aiming.get(entity);
        if (aims != null) aims.remove(station.id());
        SuperbAim mechanism = mechanisms.get(entity);
        if (mechanism != null) mechanism.finish(station.id());
    }
    @Override public int ammunition(Entity entity, Station station) {
        VehicleEntity vehicle = (VehicleEntity)entity;
        return Math.max(0, vehicle.getGunData(station.id()).currentAvailableAmmo(vehicle.getAmmoSupplier()));
    }
    @Override public int shotCost(Entity entity, Station station) { return Math.max(1, ((VehicleEntity)entity).getGunData(station.id()).get(GunProp.AMMO_COST_PER_SHOOT)); }
    @Override public Vec3 shotOrigin(Entity entity, Station station) { return ((VehicleEntity)entity).getShootPos(station.id(), 1); }
    @Override public VehicleResult replenish(Entity entity, Station station, int amount, int limit) {
        VehicleEntity vehicle = (VehicleEntity)entity;
        GunData data = vehicle.getGunData(station.id());
        AmmoConsumer consumer = SuperbAmmo.selected(data);
        if (consumer.getType() == AmmoConsumer.AmmoConsumeType.INVALID || consumer.getType() == AmmoConsumer.AmmoConsumeType.EMPTY)
            return VehicleResult.fail("NATIVE_AMMO_UNSUPPORTED");
        vehicle.modifyGunData(station.id(), gun -> {
            if (gun.useBackpackAmmo()) {
                int room = Math.max(0, limit - gun.countBackupAmmo(vehicle.getAmmoSupplier()));
                gun.virtualAmmo.set((int)Math.min(Integer.MAX_VALUE, (long)gun.virtualAmmo.get() + Math.min(amount, room)));
                gun.cachedBackupAmmo = -1;
            } else {
                int capacity = Math.min(limit, Math.max(0, gun.get(GunProp.MAGAZINE)));
                gun.ammo.set((int)Math.min(capacity, (long)gun.ammo.get() + amount));
            }
        });
        return VehicleResult.ok();
    }
    @Override public void aim(Entity entity, Station station, EntityNPCInterface npc, Vec3 point, double precision) {
        aim(entity, station, npc, point, Vec3.ZERO, precision);
    }
    @Override public void aim(Entity entity, Station station, EntityNPCInterface npc, Entity target, double precision) {
        aim(entity, station, npc, target.getBoundingBox().getCenter(), target.getDeltaMovement(), precision);
    }
    private int controller(VehicleEntity vehicle, Station station, EntityNPCInterface npc) {
        GunData gun = vehicle.getGunData(station.id());
        var nativeDirection = gun.fireDirection();
        int controller = SuperbAim.controller(nativeDirection.isString() ? nativeDirection.getString() : gun.get(GunProp.SHOOT_POS).getTransform());
        if (controller == 0) {
            int seat = vehicle.getSeatIndex(npc);
            if (vehicle.hasTurret() && seat == vehicle.getTurretControllerIndex()) controller = 1;
            else if (vehicle.hasPassengerWeaponStation() && seat == vehicle.getPassengerWeaponStationControllerIndex()) controller = 2;
        }
        return controller;
    }
    private void aim(Entity entity, Station station, EntityNPCInterface npc, Vec3 point, Vec3 velocity, double precision) {
        VehicleEntity vehicle = (VehicleEntity)entity;
        long now = vehicle.level().getGameTime();
        Map<String, Aim> aims = aiming.computeIfAbsent(vehicle, ignored -> new HashMap<>());
        Aim previous = aims.get(station.id());
        if (previous != null && previous.tick() == now) return;
        int controller = controller(vehicle, station, npc);
        boolean owner = true;
        if (controller > 0) {
            var context = VehicleCore.INSTANCE.context(vehicle);
            List<String> candidates = new ArrayList<>(); Set<String> pending = new HashSet<>();
            for (Station candidate : context.description.stations()) {
                var state = context.stations.get(candidate.id());
                if (state == null || state.operator == null || state.target == null) continue;
                if (!(context.level().getEntity(state.operator) instanceof EntityNPCInterface operator)) continue;
                Entity target = context.level().getEntity(state.target);
                var config = VehicleCore.data(operator).config(context.description.category());
                if (controller(vehicle, candidate, operator) != controller
                    || !VehicleCombat.permitted(context, operator, candidate, config)
                    || !TargetAcquisition.eligible(context, operator, candidate, config, target, true)
                    || !state.pending && now < state.nextFire) continue;
                if (!state.pending && !AmmunitionSystem.bypass(config) && AmmunitionSystem.available(context, operator, candidate, config) < shotCost(vehicle, candidate)) continue;
                GunData candidateGun = vehicle.getGunData(candidate.id());
                if (!state.pending && (candidateGun.reloading() || candidateGun.charging() || candidateGun.overHeat.get() || candidateGun.shootTimer.get() > 0)) continue;
                candidates.add(candidate.id()); if (state.pending) pending.add(candidate.id());
            }
            GunData gun = vehicle.getGunData(station.id());
            if (!candidates.contains(station.id()) && !gun.reloading() && !gun.charging() && !gun.overHeat.get() && gun.shootTimer.get() <= 0)
                candidates.add(station.id()); // Authorized immediate API shot may not yet have runtime assignment.
            String selected = mechanisms.computeIfAbsent(vehicle, ignored -> new SuperbAim()).select(controller, candidates, pending, now);
            owner = station.id().equals(selected);
        }
        Vec3 origin = vehicle.getShootPos(station.id(), 1);
        Vec3 direct = point.subtract(origin);
        // Native UUID automation retreats a virtual origin when the target is behind a long barrel.
        boolean virtualOrigin = controller > 0 && direct.dot(vehicle.getShootVec(station.id(), 1)) <= 0;
        if (virtualOrigin)
            origin = origin.subtract(vehicle.getShootVec(station.id(), 1).normalize().scale(origin.distanceTo(npc.position())));
        double speed = vehicle.getProjectileVelocity(station.id());
        Vec3 direction = speed > 0 ? RangeTool.calculateFiringSolution(origin, point, velocity, speed, vehicle.getProjectileGravity(station.id())).normalize()
            : point.subtract(origin).normalize();
        Vec3 passenger = null;
        if (controller == -1) passenger = clampPassengerDirection(vehicle, station, npc, direction);
        aims.put(station.id(), new Aim(npc, direction, passenger, precision, now, virtualOrigin));
        // Permission was checked by VehicleCombat; only the leased weapon turns this native mechanism once per tick.
        if (owner && vehicle.hasTurret() && controller == 1)
            vehicle.turretAutoAimFromVector(direction);
        else if (owner && vehicle.hasPassengerWeaponStation() && controller == 2)
            vehicle.passengerWeaponAutoAimFormVector(direction);
    }
    @Override public boolean canAimAt(Entity entity, Station station, EntityNPCInterface npc, Vec3 point) {
        VehicleEntity vehicle = (VehicleEntity)entity;
        if (controller(vehicle, station, npc) != -1) return true;
        Vec3 direction = point.subtract(shotOrigin(vehicle, station)).normalize();
        return clampPassengerDirection(vehicle, station, npc, direction).dot(direction) >= Math.cos(Math.toRadians(.1));
    }
    private Vec3 clampPassengerDirection(VehicleEntity vehicle, Station station, EntityNPCInterface npc, Vec3 direction) {
        int seatIndex = station.seats().contains(Integer.toString(vehicle.getSeatIndex(npc))) ? vehicle.getSeatIndex(npc)
            : station.seats().stream().mapToInt(Integer::parseInt).min().orElse(vehicle.getSeatIndex(npc));
        SeatInfo seat = vehicle.getSeat(seatIndex);
        var front = vehicle.getTransformFromString(seat.transform, 1).rotateY(-Math.toRadians(seat.getOrientation()))
            .transformDirection(new org.joml.Vector3d(0, 0, 1));
        double yaw = Math.toDegrees(Math.atan2(-front.x, front.z));
        double pitch = -Math.toDegrees(Math.atan2(front.y, Math.hypot(front.x, front.z)));
        yaw += Mth.clamp(Mth.wrapDegrees(Math.toDegrees(Math.atan2(-direction.x, direction.z)) - yaw), seat.getMinYaw(), seat.getMaxYaw());
        pitch += Mth.clamp(Mth.wrapDegrees(-Math.toDegrees(Math.atan2(direction.y, direction.horizontalDistance())) - pitch),
            -seat.getMaxPitch() + vehicle.getCustomTurretMaxPitch(), -seat.getMinPitch() - vehicle.getCustomTurretMinPitch());
        return Vec3.directionFromRotation((float)pitch, (float)yaw);
    }
    @Override public boolean ready(Entity entity, Station station) {
        VehicleEntity vehicle = (VehicleEntity)entity;
        Map<String, Aim> aims = aiming.get(vehicle); Aim aim = aims == null ? null : aims.get(station.id());
        GunData gun = vehicle.getGunData(station.id());
        if (aim == null || aim.tick() != vehicle.level().getGameTime() || aim.virtualOrigin()
            || gun.reloading() || gun.charging() || gun.overHeat.get() || gun.shootTimer.get() > 0) return false;
        Vec3 direction = passengerDirection(vehicle, station).normalize();
        // Co-aligned weapons may fire together without rotating the shared mechanism again.
        return direction.dot(aim.direction()) >= Math.cos(Math.toRadians(aim.precision()));
    }
    Vec3 passengerDirection(VehicleEntity vehicle, Station station) {
        Aim aim = aiming.get(vehicle).get(station.id()); // Called only after this live Shot passed ready().
        return aim.passengerDirection() != null ? aim.passengerDirection() : vehicle.getShootVec(station.id(), 1);
    }
    @Override public void reload(Entity entity, Station station) {
        VehicleEntity vehicle = (VehicleEntity)entity;
        vehicle.modifyGunData(station.id(), gun -> { if (gun.shouldStartReloading(vehicle.getAmmoSupplier())) gun.startReload(); });
    }
    @Override public FireResult fire(Entity entity, Station station, Shot shot, Consumer<FireResult> completion) {
        VehicleEntity vehicle = (VehicleEntity)entity;
        FireResult result = SuperbNativeFire.fire(vehicle, station, shot, completed -> {
            SuperbAim mechanism = mechanisms.get(vehicle);
            if (mechanism != null) mechanism.finish(station.id());
            completion.accept(completed);
        });
        if (!result.accepted()) {
            SuperbAim mechanism = mechanisms.get(vehicle);
            if (mechanism != null) mechanism.finish(station.id());
        }
        return result;
    }
    public boolean controlsAim(VehicleEntity vehicle, int controller) {
        SuperbAim mechanism = mechanisms.get(vehicle);
        if (mechanism == null) return false;
        Map<String, Aim> aims = aiming.get(vehicle);
        Aim aim = aims == null ? null : aims.get(mechanism.owner(controller));
        return aim != null && vehicle.level().getGameTime() - aim.tick() <= 1 && VehicleCore.managed(aim.npc(), vehicle);
    }
    public String aimOwner(VehicleEntity vehicle, Station station) {
        SuperbAim mechanism = mechanisms.get(vehicle);
        var context = VehicleCore.INSTANCE.context(vehicle);
        var state = context == null ? null : context.stations.get(station.id());
        if (state == null || state.operator == null || !(context.level().getEntity(state.operator) instanceof EntityNPCInterface npc)) return null;
        int controller = controller(vehicle, station, npc);
        return controller == -1 ? station.id() : mechanism == null ? null : mechanism.owner(controller);
    }
    public String aimState(VehicleEntity vehicle, Station station) {
        Map<String, Aim> aims = aiming.get(vehicle); Aim aim = aims == null ? null : aims.get(station.id());
        if (aim == null) return "NO_AIM";
        double error = Math.toDegrees(Math.acos(Mth.clamp(passengerDirection(vehicle, station).normalize().dot(aim.direction()), -1, 1)));
        return "tick=" + aim.tick() + ",error=" + String.format(Locale.ROOT, "%.2f", error) + ",virtual=" + aim.virtualOrigin();
    }
}
