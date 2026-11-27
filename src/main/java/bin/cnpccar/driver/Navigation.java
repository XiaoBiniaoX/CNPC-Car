package bin.cnpccar.driver;

import bin.cnpccar.api.VehicleAdapter.*;
import bin.cnpccar.config.VehicleConfig;
import bin.cnpccar.core.VehicleCore.Context;
import bin.cnpccar.core.VehicleCore;
import bin.cnpccar.core.PureTasks;
import java.util.*;
import java.util.concurrent.Future;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import top.npcpathfindinglegacy.pathfinding.*;
import noppes.npcs.entity.EntityNPCInterface;

/** Main-thread world sampling/commit; CNPCpathfinding searches only its immutable snapshot on workers. */
public final class Navigation {
    private static long budgetTick = Long.MIN_VALUE;
    private static int samplesLeft, searchesLeft;
    private Capture capture;
    private Future<PlannedRoute> planning;
    private List<Vec3> route = List.of();
    private int index, failures;
    private Vec3 requested, lastProgress;
    private long nextPlan, progressTick, retryAt;
    private boolean waterMode;
    public Vec3 arrival;
    public String status = "IDLE";
    public String reason = "";

    public void clear() {
        PureTasks.cancel(planning); planning = null;
        capture = null; route = List.of(); requested = null; lastProgress = null;
        index = failures = 0; nextPlan = progressTick = retryAt = 0; status = "IDLE"; reason = ""; arrival = null;
    }
    public Vec3 waypoint(Context context, EntityNPCInterface npc, Vec3 goal, VehicleConfig config) {
        long now = context.level().getGameTime();
        boolean water = context.description.has(Capability.WATER) && context.vehicle.isInWater();
        if (requested == null || requested.distanceToSqr(goal) > 9 || waterMode != water) {
            clear(); requested = goal; waterMode = water;
        }
        arrival = goal;
        if (context.description.has(Capability.AIR)) return air(context, goal, config);
        if (water || context.description.has(Capability.WATER) && !context.description.has(Capability.GROUND))
            return water(context, goal, config);
        if (!context.description.has(Capability.GROUND)) { status = "MOVEMENT_UNSUPPORTED"; return null; }
        if (lastProgress == null) { lastProgress = context.vehicle.position(); progressTick = now; }
        else if (now - progressTick >= 100) {
            if (lastProgress.distanceToSqr(context.vehicle.position()) < .25) {
                route = List.of(); PureTasks.cancel(planning); planning = null; capture = null; nextPlan = now + 40; failures++; reason = "NO_PROGRESS";
            } else { failures = 0; retryAt = 0; }
            lastProgress = context.vehicle.position(); progressTick = now;
        }
        if (failures >= 3) {
            if (retryAt == 0) retryAt = now + 100;
            if (now < retryAt) { status = "STUCK_OR_UNREACHABLE"; return null; }
            failures = 0; retryAt = 0; nextPlan = now;
            lastProgress = context.vehicle.position(); progressTick = now;
        }
        while (index < route.size() && horizontalDistance(context.vehicle.position(), route.get(index)) < .6) index++;
        if (capture != null && (capture.generation != context.generation || capture.revision != VehicleCore.data(npc).revision
            || !capture.npc.equals(npc.getUUID()) || !capture.seat.equals(VehicleCore.data(npc).seat)
            || !capture.dimension.equals(context.level().dimension().location().toString()) || now - capture.created > 100
            || capture.origin.distanceToSqr(context.vehicle.position()) > 9)) {
            PureTasks.cancel(planning); planning = null; capture = null; nextPlan = now + 20;
        }
        // A clear first segment must not replace an existing detour or erase its progress timer.
        if (index >= route.size() && capture == null && failures == 0) {
            Vec3 direct = new Vec3(goal.x - context.vehicle.getX(), 0, goal.z - context.vehicle.getZ());
            Vec3 local = context.vehicle.position().add(direct.normalize().scale(Math.min(8, direct.length())));
            if (sweep(context, context.vehicle.position(), local, false, true)) {
                reason = ""; status = "GROUND_DIRECT"; return local;
            }
        }
        if (index >= route.size() && capture == null && now >= nextPlan) {
            capture = new Capture(context, npc, goal, config); index = 0;
        }
        // Global budgets bound world reads and async submissions, not worker ownership of entities.
        long serverTick = context.level().getServer().getTickCount();
        if (budgetTick != serverTick) { budgetTick = serverTick; samplesLeft = 16384; searchesLeft = 1; }
        if (capture != null && !capture.complete() && samplesLeft > 0) {
            int count = Math.min(samplesLeft, 4096); samplesLeft -= count;
            capture.sample(context, count);
        }
        if (capture != null && capture.complete() && planning == null && searchesLeft > 0) {
            searchesLeft--;
            TerrainSnapshot terrain = capture.freeze();
            GridPos start = capture.start, end = capture.goal;
            RoutePlanner.Settings settings = new RoutePlanner.Settings(5, 100, 0, 0, (int)Math.min(1, context.description.stepHeight()), 4096);
            planning = PureTasks.submit(() -> new RoutePlanner(terrain, settings, Set.of()).search(start, end, 0));
        }
        if (planning != null && planning.isDone()) {
            PlannedRoute result = PureTasks.result(planning, null, "ground route"); planning = null;
            ArrayList<Vec3> points = new ArrayList<>();
            if (result != null) {
                double originOffset = context.vehicle.getY() - context.description.bounds().minY;
                Vec3 previous = context.vehicle.position();
                for (PlannedRoute.Step step : result.steps()) {
                    GridPos pos = step.position(); Vec3 point = new Vec3(pos.x() + .5, capture.standY(pos) + originOffset, pos.z() + .5);
                    if (step.action() == PlannedRoute.Action.LADDER || step.action() == PlannedRoute.Action.PARKOUR
                        || Math.abs(point.y - previous.y) > context.description.stepHeight() + .05) break;
                    points.add(point); previous = point;
                }
            }
            route = points; index = points.size() > 1 ? 1 : points.size(); capture = null; nextPlan = now + 40;
            if (index >= route.size()) {
                failures++; reason = result == null ? "PLANNER_NO_RESULT" : result.steps().size() <= 1 ? "NO_FORWARD_STEP" : "NATIVE_ACTION_OR_STEP_HEIGHT";
                status = "NO_SAFE_GROUND_ROUTE";
            } else reason = "";
        }
        if (index >= route.size()) {
            status = planning != null ? "COMPUTING_GROUND" : capture != null ? "SAMPLING_GROUND" : reason.isEmpty() ? "WAITING_FOR_ROUTE" : "NO_SAFE_GROUND_ROUTE";
            return null;
        }
        Vec3 point = route.get(index);
        Vec3 ahead = context.vehicle.position().add(point.subtract(context.vehicle.position()).normalize()
            .scale(Math.min(context.vehicle.position().distanceTo(point), Math.max(2, context.description.turnRadius()))));
        if (!sweep(context, context.vehicle.position(), ahead, false, true)) {
            status = "GROUND_OBSTACLE";
            if (!config.choice("obstacle").equals("WAIT")) { route = List.of(); PureTasks.cancel(planning); planning = null; capture = null; nextPlan = now + 40; }
            return null;
        }
        status = "GROUND_ROUTE"; return point;
    }
    private Vec3 air(Context context, Vec3 goal, VehicleConfig config) {
        Entity vehicle = context.vehicle; BlockPos below = BlockPos.containing(vehicle.getX(), vehicle.getY(), vehicle.getZ());
        if (!context.level().hasChunkAt(below)) { status = "UNLOADED_AIRSPACE"; return null; }
        int floor = context.level().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, below.getX(), below.getZ());
        double offset = vehicle.getY() - context.description.bounds().minY;
        boolean holdHeight = config.bool("groundHeightHold");
        Vec3 lookAhead = vehicle.position().add(new Vec3(goal.x - vehicle.getX(), 0, goal.z - vehicle.getZ()).normalize()
            .scale(Math.min(12, horizontalDistance(vehicle.position(), goal))));
        BlockPos ahead = BlockPos.containing(lookAhead);
        if (!context.level().hasChunkAt(ahead)) { status = "UNLOADED_AIRSPACE"; return null; }
        int aheadFloor = context.level().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, ahead.getX(), ahead.getZ());
        double terrain = Math.max(floor, aheadFloor);
        double low = terrain + offset + (holdHeight ? 3 : config.number("minAltitude"));
        double high = Math.min(context.level().getMaxBuildHeight() - (context.description.bounds().maxY - vehicle.getY()) - 2,
            terrain + offset + config.number("maxAltitude"));
        if (low > high) { status = "ALTITUDE_INTERVAL_BLOCKED"; return null; }
        boolean task = context.driverControl.followingTask();
        boolean landing = config.bool("land") && context.description.has(Capability.LAND)
            && (task ? DriverController.horizontalGap(context.description.bounds(), goal) == 0 : horizontalDistance(vehicle.position(), goal) < 2);
        double altitude = landing ? task && !config.bool("alignPathY") ? floor + offset + .2 : Math.max(goal.y, floor + offset + .2)
            : Mth.clamp(task && config.bool("alignPathY") ? goal.y
                : holdHeight ? terrain + offset + config.number("groundHeight")
                : task ? vehicle.getY()
                : goal.y + (context.driverControl.absoluteGoal(context, goal) ? 0 : config.number("attackAltitude")), low, high);
        Vec3 destination = new Vec3(goal.x, altitude, goal.z);
        arrival = destination;
        Vec3 direct = destination.subtract(vehicle.position());
        if (direct.lengthSqr() < 1) { status = landing ? "LANDING" : "AIR_HOLD"; return destination; }
        double reach = Math.min(direct.length(), Math.max(8, vehicle.getDeltaMovement().length() * 20 + context.description.turnRadius()));
        Vec3 forward = direct.normalize().scale(reach);
        for (double angle : new double[]{0, 30, -30, 60, -60, 90, -90}) for (double rise : new double[]{0, 4, -4}) {
            Vec3 step = forward.yRot((float)Math.toRadians(angle)).add(0, rise, 0);
            Vec3 point = vehicle.position().add(step);
            if (point.y < (landing ? floor : Math.min(vehicle.getY(), low)) || point.y > Math.max(vehicle.getY(), high)) continue;
            if (sweep(context, vehicle.position(), point, false, false)) { status = landing ? "LANDING" : "AIR_ROUTE"; return point; }
        }
        status = "AIR_OBSTACLE"; return null;
    }
    private Vec3 water(Context context, Vec3 goal, VehicleConfig config) {
        Entity vehicle = context.vehicle; Vec3 delta = goal.subtract(vehicle.position());
        double depth = context.description.has(Capability.DIVE) ? Math.min(config.number("depth"), config.number("maxDepth")) : 0;
        double surface = vehicle.getY(); BlockPos pos = vehicle.blockPosition();
        for (int y = 0; y <= config.number("maxDepth") + 4; y++) {
            BlockPos cell = pos.above(y);
            if (!context.level().hasChunkAt(cell)) break;
            if (!context.level().getFluidState(cell).is(FluidTags.WATER)) { surface = cell.getY(); break; }
        }
        double targetY = context.driverControl.followingTask() && config.bool("alignPathY") && context.description.has(Capability.DIVE) ? goal.y : surface - depth;
        arrival = new Vec3(goal.x, targetY, goal.z);
        if (delta.horizontalDistance() < 1) { status = "WATER_HOLD"; return arrival; }
        Vec3 direction = new Vec3(delta.x, 0, delta.z).normalize();
        double reach = Math.min(delta.horizontalDistance(), Math.max(6, vehicle.getDeltaMovement().horizontalDistance() * 20 + context.description.turnRadius()));
        BlockPos targetCell = BlockPos.containing(goal.x, surface - Math.max(.2, depth), goal.z);
        boolean dryGoal = context.level().hasChunkAt(targetCell) && !context.level().getFluidState(targetCell).is(FluidTags.WATER);
        if (dryGoal && config.choice("shore").equals("NEVER")) { status = "SHORE_APPROACH_DISABLED"; return null; }
        if (dryGoal) {
            Vec3 lastSafe = vehicle.position();
            for (double distance = .5; distance <= Math.min(delta.horizontalDistance(), 32); distance += .5) {
                Vec3 point = vehicle.position().add(direction.scale(distance)); point = new Vec3(point.x, surface - depth, point.z);
                if (!sweep(context, vehicle.position(), point, true, false)) break;
                lastSafe = point;
            }
            if (config.choice("shore").equals("DISTANCE")) {
                double travel = Math.max(0, horizontalDistance(vehicle.position(), lastSafe) - 2);
                lastSafe = new Vec3(vehicle.getX() + direction.x * travel, surface - depth, vehicle.getZ() + direction.z * travel);
            }
            arrival = lastSafe; status = "SHORE_APPROACH"; return lastSafe;
        }
        for (double angle : new double[]{0, 30, -30, 60, -60, 90, -90, 120, -120}) {
            Vec3 point = vehicle.position().add(direction.yRot((float)Math.toRadians(angle)).scale(reach));
            point = new Vec3(point.x, targetY, point.z);
            if (sweep(context, vehicle.position(), point, true, false)) { status = "WATER_ROUTE"; return point; }
            if (config.choice("obstacle").equals("WAIT")) break;
        }
        status = "SHORE_OR_WATER_OBSTACLE"; return null;
    }
    /** Sweeps the whole native hull, ignores its own passengers, and never loads chunks. */
    private static boolean sweep(Context context, Vec3 from, Vec3 to, boolean water, boolean ground) {
        AABB hull = context.description.bounds();
        int samples = Math.max(1, (int)Math.ceil(from.distanceTo(to) * 2));
        for (int i = 1; i <= samples; i++) {
            Vec3 point = from.lerp(to, i / (double)samples);
            AABB body = hull.move(point.subtract(context.vehicle.position())).deflate(.02);
            if (body.minY < context.level().getMinBuildHeight() || body.maxY >= context.level().getMaxBuildHeight()) return false;
            double feetY = body.minY;
            for (int x = Mth.floor(body.minX); x <= Mth.floor(body.maxX); x++) for (int z = Mth.floor(body.minZ); z <= Mth.floor(body.maxZ); z++) {
                BlockPos feet = BlockPos.containing(x, feetY - .1, z);
                if (!context.level().hasChunkAt(feet)) return false;
                if (water && !context.level().getFluidState(feet).is(FluidTags.WATER)) return false;
                if (ground) {
                    boolean supported = false;
                    for (int dy = 0; dy <= Math.ceil(context.description.stepHeight()) + 1; dy++) {
                        BlockPos support = BlockPos.containing(x, feetY + context.description.stepHeight() - dy, z);
                        var shape = context.level().getBlockState(support).getCollisionShape(context.level(), support);
                        if (!shape.isEmpty()) {
                            double top = support.getY() + shape.max(Direction.Axis.Y);
                            if (top <= feetY + context.description.stepHeight() + .05 && top >= feetY - 1.05) { supported = true; break; }
                        }
                    }
                    if (!supported) return false;
                }
            }
            double rise = 0;
            for (var collision : context.level().getBlockCollisions(context.vehicle, body))
                for (AABB box : collision.toAabbs()) if (box.intersects(body)) rise = Math.max(rise, box.maxY - body.minY);
            if (rise > 0) {
                if (!ground || rise > context.description.stepHeight() + .05) return false;
                // Only lift the clearance probe when a real step is encountered; native physics moves the vehicle.
                body = body.move(0, rise + .01, 0);
                if (context.level().getBlockCollisions(context.vehicle, body).iterator().hasNext()) return false;
            }
            if (!context.level().getEntities(context.vehicle, body, entity -> entity.isPickable()
                && entity.getRootVehicle() != context.vehicle && entity != context.target
                && context.stations.values().stream().noneMatch(station -> entity.getUUID().equals(station.target))).isEmpty()) return false;
        }
        return true;
    }
    public static double horizontalDistance(Vec3 from, Vec3 to) { return Math.hypot(from.x - to.x, from.z - to.z); }

    private static final class Capture {
        final GridPos minimum, start, goal;
        final int sx, sy, sz, height, radius;
        final double width, actualHeight;
        final byte[] blocks, sight;
        final short[] support;
        final UUID npc;
        final String seat, dimension;
        final long generation, revision, created;
        final Vec3 origin;
        int cursor;
        Capture(Context context, EntityNPCInterface operator, Vec3 destination, VehicleConfig config) {
            npc = operator.getUUID(); seat = VehicleCore.data(operator).seat; revision = VehicleCore.data(operator).revision;
            generation = context.generation; created = context.level().getGameTime(); origin = context.vehicle.position();
            dimension = context.level().dimension().location().toString();
            AABB hull = context.description.bounds();
            width = Math.max(hull.getXsize(), hull.getZsize()) + .2; actualHeight = hull.getYsize();
            height = Math.max(1, Mth.ceil(actualHeight)); radius = Math.max(0, Mth.ceil((width - 1) / 2));
            start = new GridPos(Mth.floor(context.vehicle.getX()), Mth.floor(hull.minY + .05), Mth.floor(context.vehicle.getZ()));
            GridPos wanted = new GridPos(Mth.floor(destination.x), Mth.floor(destination.y), Mth.floor(destination.z));
            int padding = Math.max(6, radius + 3);
            int minX = Math.max(start.x() - 24, Math.min(start.x(), wanted.x()) - padding);
            int maxX = Math.min(start.x() + 24, Math.max(start.x(), wanted.x()) + padding);
            int minZ = Math.max(start.z() - 24, Math.min(start.z(), wanted.z()) - padding);
            int maxZ = Math.min(start.z() + 24, Math.max(start.z(), wanted.z()) + padding);
            int minY = Math.max(context.level().getMinBuildHeight(), start.y() - 6);
            int maxY = Math.min(context.level().getMaxBuildHeight() - 1, start.y() + 8 + height);
            minimum = new GridPos(minX, minY, minZ); sx = maxX - minX + 1; sy = maxY - minY + 1; sz = maxZ - minZ + 1;
            // Long routes advance through bounded segments, with enough hull clearance at each edge.
            goal = new GridPos(Mth.clamp(wanted.x(), minX + radius + 1, maxX - radius - 1),
                Mth.clamp(context.driverControl.followingTask() && !config.bool("alignPathY") ? start.y() : wanted.y(), minY + 1, maxY - height),
                Mth.clamp(wanted.z(), minZ + radius + 1, maxZ - radius - 1));
            blocks = new byte[sx * sy * sz]; sight = new byte[blocks.length]; Arrays.fill(sight, (byte)1); support = new short[blocks.length];
        }
        void sample(Context context, int count) {
            int end = Math.min(blocks.length, cursor + count);
            for (; cursor < end; cursor++) {
                BlockPos pos = new BlockPos(minimum.x() + cursor % sx, minimum.y() + cursor / (sx * sz), minimum.z() + cursor / sx % sz);
                if (!context.level().hasChunkAt(pos)) continue;
                var state = context.level().getBlockState(pos);
                if (!state.getFluidState().isEmpty() || state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE)
                    || state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.CACTUS) || state.is(Blocks.CAMPFIRE)
                    || state.is(Blocks.SOUL_CAMPFIRE) || state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.WITHER_ROSE)) continue;
                var shape = state.getCollisionShape(context.level(), pos);
                if (shape.isEmpty()) { blocks[cursor] = TerrainSnapshot.BODY; sight[cursor] = 0; }
                else if (shape.max(Direction.Axis.Y) <= 1.01) {
                    blocks[cursor] = TerrainSnapshot.SUPPORT; support[cursor] = (short)Math.round(shape.max(Direction.Axis.Y) * 1000);
                }
            }
        }
        boolean complete() { return cursor == blocks.length; }
        TerrainSnapshot freeze() { return new TerrainSnapshot(minimum, sx, sy, sz, height, radius, false, blocks, width, actualHeight, sight, support); }
        double standY(GridPos feet) {
            int x = feet.x() - minimum.x(), y = feet.y() - 1 - minimum.y(), z = feet.z() - minimum.z();
            return y >= 0 && y < sy && x >= 0 && x < sx && z >= 0 && z < sz ? feet.y() - 1 + support[(y * sz + z) * sx + x] / 1000.0 : feet.y();
        }
    }
}
