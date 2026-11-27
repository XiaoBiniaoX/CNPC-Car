package bin.cnpccar.driver;

import bin.cnpccar.api.VehicleAdapter.*;
import bin.cnpccar.api.VehicleEvents;
import bin.cnpccar.api.VehicleResult;
import bin.cnpccar.config.VehicleConfig;
import bin.cnpccar.core.VehicleCore;
import bin.cnpccar.core.VehicleCore.Context;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import noppes.npcs.entity.EntityNPCInterface;

/** Generates native control intents only; never writes position or velocity. */
public final class DriverController {
    private final Navigation navigation = new Navigation();
    private EntityNPCInterface controlled;
    private double steering;
    private double lift;
    private Vec3 escape;
    private long escapeUntil;
    private Control requestedControl;
    private long controlUntil;
    private Vec3 holdingGoal;
    private Vec3 retreatGoal, retreatAnchor;
    private Entity retreatTarget;
    private Entity combatTarget;
    private boolean followingTask;
    private double combatDistance;
    public boolean followingTask() { return followingTask; }
    public boolean absoluteGoal(Context context, Vec3 goal) {
        return followingTask || goal.equals(holdingGoal) || goal.equals(retreatGoal);
    }
    /** Passenger availability checks must not change the active driver's combat/task state. */
    public boolean hasGoal(Context context, EntityNPCInterface npc) {
        return npc.ais.animationType != 1 && (taskGoal(context, npc) != null || holdingGoal != null
            || escape != null && context.level().getGameTime() < escapeUntil || context.target != null || npc.getTarget() != null
            || context.stations.values().stream().anyMatch(state -> state.target != null)
            || npc.isFollower() && npc.getOwner() != null && npc.getOwner().level() == context.level()
                && npc.getOwner().getRootVehicle() != context.vehicle);
    }
    public String status() { return navigation.status + (navigation.reason.isEmpty() ? "" : ":" + navigation.reason); }
    private Vec3 taskGoal(Context context, EntityNPCInterface npc) {
        if (context.destination != null) return context.destination;
        if (npc.ais.getMovingType() == 2 && !npc.ais.getMovingPath().isEmpty()) {
            int[] point = npc.ais.getCurrentMovingPath(); return new Vec3(point[0] + .5, point[1], point[2] + .5);
        }
        var path = npc.getNavigation().getPath();
        if (path != null && !path.isDone() && path.getEndNode() != null) {
            var node = path.getEndNode(); return new Vec3(node.x + .5, node.y, node.z + .5);
        }
        return null;
    }
    private Vec3 goal(Context context, EntityNPCInterface npc) {
        combatDistance = 0; followingTask = false;
        if (npc.ais.animationType == 1) return null;
        Vec3 task = taskGoal(context, npc);
        var acquired = new java.util.LinkedHashSet<Entity>();
        for (var state : context.stations.values()) if (state.target != null) acquired.add(context.level().getEntity(state.target));
        acquired.add(context.target); acquired.add(npc.getTarget());
        VehicleConfig config = VehicleCore.data(npc).config(context.description.category());
        acquired.removeIf(target -> {
            if (target == null || !target.isAlive() || target.isRemoved() || target.level() != context.level()
                || target.getRootVehicle() == context.vehicle || target.isSpectator()) return true;
            if (context.description.stations().isEmpty()) return context.vehicle.distanceToSqr(target) > config.number("searchRange") * config.number("searchRange");
            for (Station station : context.description.stations()) {
                var state = context.stations.get(station.id());
                if (state == null || state.operator == null || !(context.level().getEntity(state.operator) instanceof EntityNPCInterface operator)) continue;
                VehicleConfig rules = VehicleCore.data(operator).config(context.description.category());
                if (bin.cnpccar.combat.VehicleCombat.permitted(context, operator, station, rules)
                    && bin.cnpccar.combat.TargetAcquisition.eligible(context, operator, station, rules, target, false, false)) return false;
            }
            return true;
        });
        Entity target = acquired.contains(combatTarget) ? combatTarget : acquired.stream()
            .min(java.util.Comparator.comparingDouble(value -> horizontalGap(context.description.bounds(), value.position()))).orElse(null);
        if (target != null && engage(task != null, target == combatTarget, horizontalGap(context.description.bounds(), target.position()))) {
            combatTarget = target;
        } else {
            combatTarget = null; retreatGoal = retreatAnchor = null; retreatTarget = null;
        }
        if (task != null && combatTarget == null) { followingTask = true; return task; }
        if (escape != null && context.level().getGameTime() < escapeUntil) return escape;
        if (combatTarget != null) {
            // Movement spacing only: no gun or whole-vehicle firing restriction depends on it.
            var hull = context.description.bounds();
            combatDistance = Math.max(4, Math.hypot(hull.getXsize(), hull.getZsize()) * .5 + 2);
            if (Navigation.horizontalDistance(context.vehicle.position(), target.position()) < combatDistance
                || retreatGoal != null && Navigation.horizontalDistance(context.vehicle.position(), retreatGoal) > 1) {
                if (retreatGoal == null || retreatTarget != target || retreatAnchor.distanceToSqr(target.position()) > 9) {
                    retreatAnchor = target.position(); retreatTarget = target;
                    retreatGoal = standoff(context.vehicle.position(), retreatAnchor, context.vehicle.getLookAngle(), combatDistance + 3);
                }
                return retreatGoal;
            }
            retreatGoal = null; retreatTarget = null;
            return target.position();
        }
        if (task == null && holdingGoal == null && npc.isFollower() && npc.getOwner() != null && npc.getOwner().level() == context.level()
            && npc.getOwner().getRootVehicle() != context.vehicle) return npc.getOwner().position();
        return holdingGoal;
    }
    public static boolean engage(boolean hasTask, boolean sameTarget, double distance) { return !hasTask || sameTarget || distance <= 5; }
    public static double horizontalGap(AABB hull, Vec3 point) {
        return Math.hypot(Math.max(0, Math.max(hull.minX - point.x, point.x - hull.maxX)),
            Math.max(0, Math.max(hull.minZ - point.z, point.z - hull.maxZ)));
    }
    public static boolean reached(AABB hull, double vehicleY, Vec3 point, boolean alignY) {
        return horizontalGap(hull, point) == 0 && (!alignY || Math.abs(vehicleY - point.y) <= 1.5);
    }
    /** Horizontal retreat keeps the vehicle's current task height and uses native navigation. */
    public static Vec3 standoff(Vec3 position, Vec3 target, Vec3 forward, double radius) {
        Vec3 away = new Vec3(position.x - target.x, 0, position.z - target.z);
        if (away.horizontalDistance() < .1) away = new Vec3(-forward.x, 0, -forward.z);
        if (away.horizontalDistance() < .1) away = new Vec3(0, 0, -1);
        away = away.normalize().scale(radius);
        return new Vec3(target.x + away.x, position.y, target.z + away.z);
    }
    public void escape(Context context, Vec3 point, long ticks) { escape = point; escapeUntil = context.level().getGameTime() + ticks; navigation.clear(); }
    public void release(Context context, EntityNPCInterface npc) {
        if (controlled != npc) return;
        context.adapter.releaseDriver(context.vehicle, npc);
        controlled = null; steering = lift = 0; navigation.clear(); escape = null; requestedControl = null; holdingGoal = null;
        retreatGoal = retreatAnchor = null; retreatTarget = combatTarget = null; followingTask = false;
    }
    public void releaseAll(Context context) { if (controlled != null) release(context, controlled); }
    public VehicleResult request(Context context, EntityNPCInterface npc, Control input) {
        context.description = context.adapter.describe(context.vehicle);
        var config = VehicleCore.data(npc).config(context.description.category());
        var seat = context.seat(npc);
        if (!context.occupants.contains(npc) || seat == null || !context.description.has(Capability.DRIVER) || !config.bool("drive")
            || config.bool("driverSeatRequired") && !seat.driver()
            || context.description.seats().stream().anyMatch(value -> value.driver() && value.occupant() != null && !value.occupant().equals(npc.getUUID())))
            return VehicleResult.fail("DRIVER_PERMISSION");
        if (!context.description.has(Capability.AIR) && (input.pitch() != 0 || input.roll() != 0)
            || input.lift() != 0 && !context.description.has(Capability.AIR) && !context.description.has(Capability.DIVE)
            || input.hover() && !context.description.has(Capability.HOVER)
            || input.throttle() < 0 && !context.description.has(Capability.REVERSE)) return VehicleResult.fail("CONTROL_UNSUPPORTED");
        if (controlled != null && controlled != npc) release(context, controlled);
        navigation.clear();
        controlled = npc; requestedControl = input; controlUntil = context.level().getGameTime() + 1;
        return VehicleResult.ok();
    }
    public void tick(Context context) {
        boolean requested = requestedControl != null && context.level().getGameTime() <= controlUntil;
        EntityNPCInterface npc = requested && context.occupants.contains(controlled) ? controlled
            : context.driver instanceof EntityNPCInterface driver && context.occupants.contains(driver) ? driver : null;
        if (npc == null && context.driver == null) {
            npc = context.occupants.stream().filter(passenger -> !VehicleCore.data(passenger).config(context.description.category()).bool("driverSeatRequired")
                && VehicleCore.data(passenger).config(context.description.category()).bool("drive")).findFirst().orElse(null);
        }
        if (controlled != null && controlled != npc) release(context, controlled);
        if (npc == null || !context.description.has(Capability.DRIVER)) return;
        VehicleConfig config = VehicleCore.data(npc).config(context.description.category());
        if (!config.bool("drive") || !VehicleCore.validNpc(npc) || npc.getVehicle() != context.vehicle
            || context.driver != null && context.driver != npc
            || config.bool("driverSeatRequired") && (context.seat(npc) == null || !context.seat(npc).driver())) { release(context, npc); return; }
        if (requestedControl != null) {
            if (context.level().getGameTime() <= controlUntil) {
                if (!MinecraftForge.EVENT_BUS.post(new VehicleEvents.DriverControl(context.vehicle, npc, requestedControl)))
                    context.adapter.control(context.vehicle, npc, requestedControl, config.bool("freeEnergy"));
                else context.adapter.stop(context.vehicle);
                return;
            }
            requestedControl = null;
        }
        boolean wasTask = followingTask;
        Vec3 goal = goal(context, npc);
        if (wasTask != followingTask) navigation.clear();
        controlled = npc;
        if (goal == null && config.bool("groundHeightHold") && context.description.has(Capability.AIR) && !context.vehicle.onGround())
            goal = holdingGoal = context.vehicle.position();
        if (goal == null) {
            Control hold = context.description.has(Capability.AIR) && !context.vehicle.onGround()
                ? new Control(.6, 0, 0, 0, 0, 0, config.speedFraction(), false, context.description.has(Capability.HOVER), true) : Control.STOP;
            if (!MinecraftForge.EVENT_BUS.post(new VehicleEvents.DriverControl(context.vehicle, npc, hold)))
                context.adapter.control(context.vehicle, npc, hold, config.bool("freeEnergy"));
            return;
        }
        Vec3 waypoint = navigation.waypoint(context, npc, goal, config);
        Vec3 arrival = navigation.arrival == null ? goal : navigation.arrival;
        boolean task = followingTask;
        double distance = task ? horizontalGap(context.description.bounds(), goal) : Navigation.horizontalDistance(context.vehicle.position(), arrival);
        double safe = task ? 0 : goal.equals(retreatGoal) ? 1 : combatDistance > 0 ? combatDistance : 2;
        boolean atGoal = task ? reached(context.description.bounds(), context.vehicle.getY(), goal, config.bool("alignPathY"))
            : distance <= safe && (!context.description.has(Capability.AIR) || waypoint != null && Math.abs(context.vehicle.getY() - arrival.y) <= 1.5);
        boolean movingPath = task && context.destination == null && npc.ais.getMovingType() == 2 && npc.ais.getMovingPath().size() > 1;
        if (atGoal && task && context.destination != null) { holdingGoal = arrival; context.destination = null; navigation.clear(); }
        if (atGoal && movingPath) {
            npc.ais.incrementMovingPath(); navigation.clear();
        }
        Control input;
        if (waypoint == null) {
            Control hold = context.description.has(Capability.AIR) && !context.vehicle.onGround()
                ? new Control(.6, 0, 0, 0, 0, 0, fraction(config, context), false, context.description.has(Capability.HOVER), true) : Control.STOP;
            if (!MinecraftForge.EVENT_BUS.post(new VehicleEvents.DriverControl(context.vehicle, npc, hold)))
                context.adapter.control(context.vehicle, npc, hold, config.bool("freeEnergy"));
            return;
        }
        Vec3 delta = waypoint.subtract(context.vehicle.position());
        double wanted = Math.toDegrees(Math.atan2(-delta.x, delta.z));
        double turn = delta.horizontalDistance() < .1 ? 0 : Mth.clamp(Mth.wrapDegrees(wanted - context.vehicle.getYRot()) / 60, -1, 1);
        boolean reverse = !atGoal && !context.description.has(Capability.AIR) && Math.abs(turn) > .9 && context.description.has(Capability.REVERSE)
            && (goal.equals(retreatGoal) || distance < context.description.turnRadius() * 2);
        if (reverse) turn = -Mth.clamp(Mth.wrapDegrees(wanted + 180 - context.vehicle.getYRot()) / 60, -1, 1);
        if (config.choice("turn").equals("SMOOTH")) steering += Mth.clamp(turn - steering, -.08, .08); else steering = turn;
        double fraction = fraction(config, context);
        if (context.description.has(Capability.AIR)) {
            boolean land = (task ? distance == 0 : distance <= safe) && config.bool("land") && context.description.has(Capability.LAND);
            boolean hover = atGoal && !land && config.bool("hover") && context.description.has(Capability.HOVER);
            if (context.vehicle.onGround() && !config.bool("takeOff")) { context.adapter.stop(context.vehicle); return; }
            double vertical = Mth.clamp(delta.y / 12 - context.vehicle.getDeltaMovement().y * 2,
                -config.number("descend"), config.number("climb"));
            lift += Mth.clamp(vertical - lift, -.03, .03);
            double pitch = flightPitch(context.description.has(Capability.HOVER), distance, safe, steering, vertical);
            input = new Control(land && context.vehicle.onGround() ? 0 : .8, 0, pitch, 0, steering, hover ? 0 : lift,
                fraction, land && context.vehicle.onGround(), hover,
                config.choice("gear").equals("DOWN") || config.choice("gear").equals("AUTO") && (land || context.vehicle.onGround()));
        } else {
            double throttle = atGoal ? 0 : reverse ? -.3 : 1;
            double slowdown = Mth.clamp((distance - safe) / Math.max(4, context.description.turnRadius() * 2), .1, 1);
            fraction *= Math.min(slowdown, 1 - Math.abs(steering) * .65);
            boolean drift = config.choice("turn").equals("DRIFT") && context.description.has(Capability.DRIFT)
                && throttle > 0 && Math.abs(steering) > .35 && context.vehicle.getDeltaMovement().horizontalDistance() > .15;
            double speed = context.vehicle.getDeltaMovement().horizontalDistance();
            // Native digital brake pulses progressively before arrival, not only after overshooting.
            double braking = Mth.clamp(speed * speed / (.04 * Math.max(.5, distance - safe)), 0, 1);
            boolean brake = drift || atGoal || config.choice("braking").equals("GRADUAL")
                && context.level().getGameTime() % 10 < Math.ceil(braking * 10) && speed > .03;
            double lift = context.description.has(Capability.DIVE) ? Mth.clamp(delta.y / 8, -1, 1) : 0;
            input = new Control(throttle, steering, 0, 0, steering, lift, fraction, brake, false, true);
        }
        if (MinecraftForge.EVENT_BUS.post(new VehicleEvents.DriverControl(context.vehicle, npc, input))) { context.adapter.stop(context.vehicle); return; }
        context.adapter.control(context.vehicle, npc, input, config.bool("freeEnergy") && context.description.has(Capability.FUEL));
    }
    private static double fraction(VehicleConfig config, Context context) {
        return context.description.has(Capability.SPEED_LIMIT) ? config.speedFraction() : 1;
    }
    public static double flightPitch(boolean rotor, double distance, double safe, double steering, double vertical) {
        // Control.pitch remains stick-up positive; rotor forward thrust needs native positive X rotation.
        return rotor ? (distance <= safe ? 0 : -.35 * (1 - Math.abs(steering)) * Mth.clamp((distance - safe) / 20, 0, 1)) : vertical;
    }
}
