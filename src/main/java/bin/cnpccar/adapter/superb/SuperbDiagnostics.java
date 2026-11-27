package bin.cnpccar.adapter.superb;

import bin.cnpccar.CNPCCar;
import bin.cnpccar.api.VehicleAPI;
import bin.cnpccar.api.VehicleAdapter.Station;
import bin.cnpccar.api.VehicleAdapter.Shot;
import bincnpc.gun.common.combat.FriendlyFire;
import bin.cnpccar.combat.TargetAcquisition;
import bin.cnpccar.combat.VehicleCombat;
import bin.cnpccar.core.VehicleCore;
import com.atsuishio.superbwarfare.data.gun.*;
import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.atsuishio.superbwarfare.api.event.ProjectileHitEvent;
import java.util.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityMountEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import noppes.npcs.entity.EntityNPCInterface;

/** Read-only server snapshots of touched Superb vehicles; no repair, rebinding or native gate calls. */
public final class SuperbDiagnostics {
    private static final class Observation {
        final Set<UUID> npcs = new LinkedHashSet<>();
        final Map<String, String> rejected = new HashMap<>();
        final Map<String, Long> combatPrinted = new HashMap<>();
        String last = "";
        long printed = -100;
    }
    private static final Map<VehicleEntity, Observation> WATCHED = new WeakHashMap<>();
    private SuperbDiagnostics() {}
    public static void register() {
        MinecraftForge.EVENT_BUS.addListener(SuperbDiagnostics::mount);
        MinecraftForge.EVENT_BUS.addListener(SuperbDiagnostics::tick);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, true, SuperbDiagnostics::hit);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, true, SuperbDiagnostics::attack);
        MinecraftForge.EVENT_BUS.addListener(EventPriority.LOWEST, true, SuperbDiagnostics::damage);
        MinecraftForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> WATCHED.clear());
    }
    private static void mount(EntityMountEvent event) {
        if (event.getEntityBeingMounted() instanceof VehicleEntity vehicle && VehicleCore.server(vehicle)) {
            Observation observation = WATCHED.computeIfAbsent(vehicle, ignored -> new Observation());
            if (event.getEntityMounting() instanceof EntityNPCInterface npc) observation.npcs.add(npc.getUUID());
        }
    }
    private static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        var contexts = VehicleCore.INSTANCE.contexts();
        for (var context : contexts) if (context.vehicle instanceof VehicleEntity vehicle)
            WATCHED.computeIfAbsent(vehicle, ignored -> new Observation());
        for (var entry : WATCHED.entrySet()) {
            VehicleEntity vehicle = entry.getKey();
            long now = ((ServerLevel)vehicle.level()).getServer().getTickCount();
            if (now % 20 != 0) continue;
            Observation observation = entry.getValue();
            var context = contexts.stream().filter(value -> value.vehicle == vehicle).findFirst().orElse(null);
            List<Entity> ordered = vehicle.getOrderedPassengers(), flat = vehicle.getPassengers();
            for (Entity passenger : ordered) if (passenger instanceof EntityNPCInterface npc) observation.npcs.add(npc.getUUID());
            for (Entity passenger : flat) if (passenger instanceof EntityNPCInterface npc) observation.npcs.add(npc.getUUID());
            if (context != null) for (var npc : context.occupants) observation.npcs.add(npc.getUUID());
            if (observation.npcs.isEmpty()) continue;
            List<String> npcStates = new ArrayList<>(), npcTicks = new ArrayList<>(), weapons = new ArrayList<>();
            List<Entity> nativePassengers = new ArrayList<>(flat); nativePassengers.addAll(ordered);
            ServerLevel level = (ServerLevel)vehicle.level();
            for (UUID id : observation.npcs) {
                Entity resolved = level.getEntity(id);
                EntityNPCInterface npc = nativePassengers.stream().filter(passenger -> passenger instanceof EntityNPCInterface && passenger.getUUID().equals(id))
                    .map(passenger -> (EntityNPCInterface)passenger).findFirst().orElse(resolved instanceof EntityNPCInterface custom ? custom : null);
                if (npc == null) { npcStates.add(id + ":NOT_LOADED"); continue; }
                var data = VehicleCore.data(npc);
                npcTicks.add(id + ":" + npc.tickCount);
                npcStates.add("npc=" + id + " id=" + npc.getId() + " identity=" + System.identityHashCode(npc)
                    + " lookupSame=" + (resolved == npc) + " valid=" + VehicleCore.validNpc(npc)
                    + " type=" + net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(npc.getType())
                    + " pos=" + npc.position() + " box=" + npc.getBoundingBox() + " delta=" + npc.getDeltaMovement()
                    + " onGround=" + npc.onGround() + " movementType=" + npc.ais.movementType
                    + " mountControl=" + npc.ais.mountControl + " canFly=" + npc.canFly()
                    + " riding=" + (VehicleAPI.vehicle(npc) != null) + " mounted=" + (npc.getVehicle() != null)
                    + " managed=" + VehicleCore.managed(npc, vehicle) + " actualRide=" + (npc.getVehicle() == null ? null : npc.getVehicle().getUUID())
                    + " rideSame=" + (npc.getVehicle() == vehicle) + " flat=" + flat.contains(npc) + " ordered=" + vehicle.getSeatIndex(npc)
                    + " seatTag=" + npc.getPersistentData().getInt("SBWSeatIndex") + " bound=" + data.vehicle + "/" + data.seat
                    + " ignored=" + data.ignoredVehicle + " moving=" + npc.ais.getMovingType() + "/" + npc.ais.getMovingPos()
                    + " interacting=" + npc.isInteracting());
            }
            if (context != null) for (Station station : context.description.stations()) {
                var state = context.stations.get(station.id());
                Entity target = state == null || state.target == null ? null : level.getEntity(state.target);
                GunData gun = vehicle.getGunData(station.id());
                double angle = target == null ? -1 : Math.toDegrees(Math.acos(Mth.clamp(vehicle.getShootVec(station.id(), 1).normalize()
                    .dot(TargetAcquisition.aim(target).subtract(vehicle.getShootPos(station.id(), 1)).normalize()), -1, 1)));
                List<String> permission = new ArrayList<>();
                for (var npc : context.occupants) {
                    var config = VehicleCore.data(npc).config(context.description.category());
                    permission.add(npc.getUUID() + ":seat=" + VehicleCore.data(npc).seat + ",permitted=" + VehicleCombat.permitted(context, npc, station, config)
                        + ",weapons=" + config.bool("weapons") + ",enabled=" + config.stationEnabled(station.id()) + ",driverWeapons=" + config.bool("driverWeapons")
                        + ",remote=" + config.bool("remoteWeapons") + ",bypass=" + bin.cnpccar.combat.AmmunitionSystem.bypass(config));
                }
                weapons.add(station.id() + " seats=" + station.seats() + " driverAllowed=" + station.driverAllowed()
                    + " operator=" + (state == null ? null : state.operator) + " target=" + (state == null ? null : state.target)
                    + " status=" + (state == null ? "NOT_TICKED" : state.status) + " pending=" + (state != null && state.pending)
                    + " intervalRemaining=" + (state == null ? 0 : Math.max(0, state.nextFire - level.getGameTime()))
                    + " aimOwner=" + ((SuperbAdapter)context.adapter).aimOwner(vehicle, station)
                    + " aimState=" + ((SuperbAdapter)context.adapter).aimState(vehicle, station)
                    + " muzzle=" + vehicle.getShootPos(station.id(), 1) + " targetPos=" + (target == null ? null : TargetAcquisition.aim(target))
                    + " range=" + (target == null ? -1 : vehicle.getShootPos(station.id(), 1).distanceTo(TargetAcquisition.aim(target)))
                    + " targetType=" + (target == null ? null : net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(target.getType()))
                    + " angle=" + String.format(Locale.ROOT, "%.2f", angle) + " permission=" + permission + " " + weapon(vehicle, gun));
            }
            String snapshot = "vehicle=" + vehicle.getUUID() + " id=" + vehicle.getId() + " identity=" + System.identityHashCode(vehicle)
                + " lookupSame=" + (level.getEntity(vehicle.getUUID()) == vehicle) + " removed=" + vehicle.isRemoved()
                + " wreck=" + vehicle.isWreck() + " health=" + vehicle.getHealth() + " energy=" + vehicle.getEnergy()
                + " pos=" + vehicle.position() + " box=" + vehicle.getBoundingBox() + " obbBox=" + vehicle.getCombinedAABB()
                + " delta=" + vehicle.getDeltaMovement() + " deltaO=" + vehicle.getDeltaMovementO()
                + " onGround=" + vehicle.onGround() + " inWater=" + vehicle.isInWater()
                + " engine=" + vehicle.computed().getEngineType() + " power=" + vehicle.getPower()
                + " engineRunning=" + vehicle.engineRunning() + " gravity=" + vehicle.computed().getGravity()
                + " ordered=" + ordered.stream().map(passenger -> passenger == null ? null
                    : passenger.getUUID() + "/" + passenger.getId() + "/" + System.identityHashCode(passenger)).toList()
                + " flat=" + flat.stream().map(passenger -> passenger.getUUID() + "/" + passenger.getId() + "/" + System.identityHashCode(passenger)).toList()
                + " nativeDriver=" + (vehicle.getFirstPassenger() == null ? null : vehicle.getFirstPassenger().getUUID())
                + " core=" + (context != null) + " driver=" + (context == null || context.driver == null ? null : context.driver.getUUID())
                + " controlled=" + (SuperbAdapter.controlledDriver(vehicle) != null) + " freeDriving=" + SuperbAdapter.freeDriving(vehicle)
                + " navigation=" + (context == null ? "NO_CONTEXT" : context.driverControl.status())
                + " input=" + vehicle.forwardInputDown() + "/" + vehicle.backInputDown() + "/" + vehicle.leftInputDown()
                + "/" + vehicle.rightInputDown() + "/" + vehicle.upInputDown() + "/" + vehicle.downInputDown()
                + "/" + vehicle.sprintInputDown() + " speed=" + String.format(Locale.ROOT, "%.3f", vehicle.getDeltaMovement().horizontalDistance())
                + " npcs=" + npcStates + " weapons=" + weapons;
            if (!snapshot.equals(observation.last) || now - observation.printed >= 100) {
                CNPCCar.LOGGER.info("Car Superb snapshot tick={} coreCompletedTick={} npcTicks={} {}", level.getGameTime(), context == null ? -1 : context.completedTick, npcTicks, snapshot);
                observation.last = snapshot; observation.printed = now;
            }
        }
        WATCHED.keySet().removeIf(Entity::isRemoved);
    }
    public static String weapon(VehicleEntity vehicle, GunData gun) {
        var direction = gun.fireDirection();
        String transform = direction.isString() ? direction.getString() : gun.get(GunProp.SHOOT_POS).getTransform();
        return "direction=" + transform + " controller=" + SuperbAim.controller(transform)
            + " reload=" + gun.reloading() + " charging=" + gun.charging() + " overHeat=" + gun.overHeat.get()
            + " heat=" + gun.heat.get() + " shootTimer=" + gun.shootTimer.get() + " boltNeeded=" + gun.bolt.needed.get()
            + " ammo=" + vehicle.getAmmo(gun) + " cost=" + gun.get(GunProp.AMMO_COST_PER_SHOOT) + " projectiles=" + gun.get(GunProp.PROJECTILE_AMOUNT);
    }
    public static void rejected(VehicleEntity vehicle, Station station, EntityNPCInterface npc, boolean bypass, String code, GunData gun) {
        Observation observation = WATCHED.computeIfAbsent(vehicle, ignored -> new Observation());
        observation.npcs.add(npc.getUUID());
        String reason = code + " bypass=" + bypass;
        if (!reason.equals(observation.rejected.put(station.id(), reason)))
            CNPCCar.LOGGER.info("Car Superb native rejected vehicle={} npc={} station={} {} {}", vehicle.getUUID(), npc.getUUID(), station.id(), reason, weapon(vehicle, gun));
    }
    public static void fired(VehicleEntity vehicle, Station station, Shot shot) {
        combat(vehicle, shot.npc(), shot.target(), "FIRED:" + station.id(), "bypass=" + shot.noConsume());
    }
    private static void hit(ProjectileHitEvent.HitEntity event) {
        EntityNPCInterface npc = FriendlyFire.shooter(event.getOwner());
        if (npc == null) npc = FriendlyFire.shooter(event.getProjectile());
        var context = npc == null ? null : VehicleCore.INSTANCE.riding(npc);
        if (context != null && context.vehicle instanceof VehicleEntity vehicle)
            combat(vehicle, npc, event.getTarget(), "HIT_ENTITY", "projectile=" + event.getProjectile().getUUID() + " canceled=" + event.isCanceled());
    }
    private static void attack(LivingAttackEvent event) {
        EntityNPCInterface npc = FriendlyFire.shooter(event.getSource().getEntity());
        if (npc == null) npc = FriendlyFire.shooter(event.getSource().getDirectEntity());
        var context = npc == null ? null : VehicleCore.INSTANCE.riding(npc);
        if (context != null && context.vehicle instanceof VehicleEntity vehicle)
            combat(vehicle, npc, event.getEntity(), "DAMAGE_ATTEMPT", "amount=" + event.getAmount() + " canceled=" + event.isCanceled() + " source=" + event.getSource().getMsgId());
    }
    private static void damage(LivingDamageEvent event) {
        EntityNPCInterface npc = FriendlyFire.shooter(event.getSource().getEntity());
        if (npc == null) npc = FriendlyFire.shooter(event.getSource().getDirectEntity());
        var context = npc == null ? null : VehicleCore.INSTANCE.riding(npc);
        if (context != null && context.vehicle instanceof VehicleEntity vehicle)
            combat(vehicle, npc, event.getEntity(), "DAMAGE_FINAL_EVENT", "amount=" + event.getAmount() + " canceled=" + event.isCanceled() + " source=" + event.getSource().getMsgId());
    }
    private static void combat(VehicleEntity vehicle, EntityNPCInterface npc, Entity target, String stage, String detail) {
        Observation observation = WATCHED.computeIfAbsent(vehicle, ignored -> new Observation());
        long now = vehicle.level().getGameTime();
        String key = stage + "/" + target.getUUID();
        Long last = observation.combatPrinted.putIfAbsent(key, now);
        if (last != null && now - last < 20) return;
        observation.combatPrinted.put(key, now);
        observation.combatPrinted.entrySet().removeIf(entry -> now - entry.getValue() > 1200);
        CNPCCar.LOGGER.info("Car Superb combat vehicle={} npc={} stage={} target={} type={} npcFaction={} targetFaction={} health={} gunProtected={} {}",
            vehicle.getUUID(), npc.getUUID(), stage, target.getUUID(), net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(target.getType()),
            npc.getFaction() == null ? null : npc.getFaction().getId(),
            target instanceof EntityNPCInterface other && other.getFaction() != null ? other.getFaction().getId() : null,
            target instanceof LivingEntity living ? living.getHealth() : null, FriendlyFire.isProtected(npc, target), detail);
    }
}
