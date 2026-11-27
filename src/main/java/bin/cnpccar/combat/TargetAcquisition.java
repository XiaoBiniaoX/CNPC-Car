package bin.cnpccar.combat;

import bin.cnpccar.api.VehicleAdapter.*;
import bin.cnpccar.config.VehicleConfig;
import bin.cnpccar.core.VehicleCore.Context;
import bin.cnpccar.core.VehicleRegistry;
import bin.cnpccar.core.VehicleCore;
import bin.cnpccar.core.PureTasks;
import java.util.*;
import java.util.concurrent.Future;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import noppes.npcs.entity.EntityNPCInterface;

/** Shared server-thread candidate/relationship reads; workers rank detached UUID/numeric snapshots only. */
public final class TargetAcquisition {
    public record Candidate(UUID id, double distanceSquared, boolean threat, boolean vehicle, boolean designated) {}
    public record Selection(boolean pending, Entity target) {}
    private record Key(UUID npc, String station) {}
    private record Search(long generation, long stationGeneration, long revision, long created, String dimension,
                          String seat, Station station, UUID preferred, Future<List<UUID>> task) {}
    private final Map<Key, Search> searches = new HashMap<>();
    private List<Entity> candidates = List.of();
    private long nextScan;
    public void clear() {
        searches.values().forEach(search -> PureTasks.cancel(search.task())); searches.clear(); candidates = List.of(); nextScan = 0;
    }
    public void release(EntityNPCInterface npc) {
        searches.entrySet().removeIf(entry -> {
            if (!entry.getKey().npc().equals(npc.getUUID())) return false;
            PureTasks.cancel(entry.getValue().task()); return true;
        });
    }
    public void releaseStation(String station) {
        searches.entrySet().removeIf(entry -> {
            if (!entry.getKey().station().equals(station)) return false;
            PureTasks.cancel(entry.getValue().task()); return true;
        });
    }
    public void scan(Context context) {
        long now = context.level().getGameTime();
        searches.entrySet().removeIf(entry -> {
            Search search = entry.getValue();
            Entity entity = context.level().getEntity(entry.getKey().npc());
            Station station = context.description.stations().stream().filter(value -> value.id().equals(entry.getKey().station())).findFirst().orElse(null);
            if (entity instanceof EntityNPCInterface npc && station != null && station.equals(search.station())
                && search.generation() == context.generation && search.revision() == VehicleCore.data(npc).revision
                && now - search.created() <= 40 && VehicleCombat.permitted(context, npc, station, VehicleCore.data(npc).config(context.description.category()))) return false;
            PureTasks.cancel(search.task()); return true;
        });
        if (now < nextScan) return;
        double range = 5; int interval = 1200;
        for (EntityNPCInterface npc : context.occupants) {
            VehicleConfig config = bin.cnpccar.core.VehicleCore.data(npc).config(context.description.category());
            interval = Math.min(interval, config.integer("searchInterval"));
            for (Station station : context.description.stations()) range = Math.max(range, config.stationNumber(station.id(), "searchRange"));
        }
        candidates = context.level().getEntities(context.vehicle, context.vehicle.getBoundingBox().inflate(range),
            entity -> entity instanceof LivingEntity || VehicleRegistry.find(entity) != null);
        nextScan = now + interval;
    }
    public Selection select(Context context, EntityNPCInterface npc, Station station, VehicleConfig config, Set<UUID> assigned, Entity preferred, long stationGeneration) {
        Key key = new Key(npc.getUUID(), station.id()); Search search = searches.get(key);
        long now = context.level().getGameTime(); UUID preferredId = preferred == null ? null : preferred.getUUID();
        if (search != null && (search.generation() != context.generation || search.stationGeneration() != stationGeneration
            || search.revision() != VehicleCore.data(npc).revision || now - search.created() > 40
            || !search.dimension().equals(context.level().dimension().location().toString())
            || !search.seat().equals(VehicleCore.data(npc).seat) || !search.station().equals(station)
            || !Objects.equals(search.preferred(), preferredId))) {
            PureTasks.cancel(search.task()); searches.remove(key); search = null;
        }
        if (preferred != null && eligible(context, npc, station, config, preferred, true, false)
            && (config.bool("sharedTarget") || !assigned.contains(preferred.getUUID()))) {
            if (search != null) { PureTasks.cancel(search.task()); searches.remove(key); }
            return new Selection(false, preferred);
        }
        if (search == null) {
            ArrayList<Candidate> values = new ArrayList<>();
            for (Entity candidate : candidates) {
                if (!config.bool("sharedTarget") && assigned.contains(candidate.getUUID()) || !eligible(context, npc, station, config, candidate, true, false)) continue;
                boolean threat = candidate instanceof Mob mob && (mob.getTarget() == npc || mob.getTarget() != null && mob.getTarget().getVehicle() == context.vehicle);
                values.add(new Candidate(candidate.getUUID(), context.vehicle.distanceToSqr(candidate), threat, VehicleRegistry.find(candidate) != null, candidate == context.target));
            }
            if (values.isEmpty()) return new Selection(false, null);
            List<Candidate> snapshot = List.copyOf(values); String priority = config.choice("priority");
            Future<List<UUID>> task = PureTasks.submit(() -> rank(snapshot, priority));
            if (task != null) searches.put(key, new Search(context.generation, stationGeneration, VehicleCore.data(npc).revision, now,
                context.level().dimension().location().toString(), VehicleCore.data(npc).seat, station, preferredId, task));
            return new Selection(true, null);
        }
        if (!search.task().isDone()) return new Selection(true, null);
        List<UUID> ranked = PureTasks.result(search.task(), List.of(), "target ranking"); searches.remove(key);
        // Re-resolve in the live server level, then recheck current permissions, sharing, relation, range and LOS.
        if (!VehicleCore.validNpc(npc) || !context.adapter.valid(context.vehicle) || !VehicleCombat.permitted(context, npc, station, config))
            return new Selection(false, null);
        for (UUID id : ranked) {
            Entity target = context.level().getEntity(id);
            if ((config.bool("sharedTarget") || !assigned.contains(id)) && eligible(context, npc, station, config, target, true, false))
                return new Selection(false, target);
        }
        return new Selection(false, null);
    }
    /** Pure deterministic scoring, also exercised by contractCheck without a running Minecraft world. */
    public static List<UUID> rank(List<Candidate> candidates, String priority) {
        return candidates.stream().sorted(Comparator.<Candidate>comparingDouble(candidate -> {
            if (Thread.currentThread().isInterrupted()) throw new java.util.concurrent.CancellationException();
            double score = candidate.distanceSquared();
            if (priority.equals("THREAT")) { if (candidate.threat()) score *= .2; if (candidate.vehicle()) score *= .5; }
            if (priority.equals("DESIGNATED") && candidate.designated()) score *= .01;
            return score;
        })).map(Candidate::id).toList();
    }
    public static boolean eligible(Context context, EntityNPCInterface npc, Station station, VehicleConfig config, Entity target, boolean lineOfSight) {
        return eligible(context, npc, station, config, target, lineOfSight, true);
    }
    public static boolean eligible(Context context, EntityNPCInterface npc, Station station, VehicleConfig config, Entity target, boolean lineOfSight, boolean firing) {
        if (target == null || target == npc || target == context.vehicle || target.getRootVehicle() == context.vehicle
            || target.level() != context.level() || !target.isAlive() || target.isRemoved() || target.isSpectator()) return false;
        if (target instanceof Player player && (player.isCreative() || !config.bool("attackPlayers"))) return false;
        if (VehicleRegistry.find(target) != null) {
            if (!config.bool("attackVehicles")) return false;
            boolean hostile = false;
            for (Entity passenger : target.getPassengers()) {
                int relation = relation(npc, passenger);
                if (relation < 0 && !config.bool("attackAllies")) return false;
                if (relation > 0) hostile = true;
            }
            if (!hostile && !config.bool("attackNeutral")) return false;
        } else {
            int relation = relation(npc, target);
            if (relation < 0 && !config.bool("attackAllies") || relation == 0 && !config.bool("attackNeutral")) return false;
        }
        Vec3 origin = context.adapter.shotOrigin(context.vehicle, station);
        double distance = origin.distanceTo(aim(target));
        if (!inRange(config, station.id(), distance, firing)) return false;
        return !lineOfSight || context.adapter.canAimAt(context.vehicle, station, npc, aim(target))
            && context.level().clip(new ClipContext(origin, aim(target), ClipContext.Block.COLLIDER,
            ClipContext.Fluid.NONE, context.vehicle)).getType() == HitResult.Type.MISS;
    }
    public static boolean inRange(VehicleConfig config, String station, double distance, boolean firing) {
        return distance <= config.stationNumber(station, "searchRange") && (!firing
            || distance >= config.stationNumber(station, "minRange") && distance <= config.stationNumber(station, "maxRange"));
    }
    /** -1 ally, 0 unknown/neutral, 1 reliable enemy; no display-name heuristics. */
    private static int relation(EntityNPCInterface npc, Entity target) {
        if (target == npc.getOwner() || npc.isAlliedTo(target)) return -1;
        var faction = npc.getFaction();
        if (target instanceof Player player) {
            if (faction == null) return 0;
            return faction.isFriendlyToPlayer(player) ? -1 : faction.isAggressiveToPlayer(player) ? 1 : 0;
        }
        if (target instanceof EntityNPCInterface other) {
            if (faction == null || other.getFaction() == null) return 0;
            if (faction.getId() == other.getFaction().getId() || npc.getOwner() != null && npc.getOwner() == other.getOwner()) return -1;
            return faction.isAggressiveToNpc(other) ? 1 : 0;
        }
        if (target instanceof net.minecraft.world.entity.OwnableEntity ownable && ownable.getOwner() == npc.getOwner() && npc.getOwner() != null) return -1;
        return target instanceof Enemy || target == npc.getLastHurtByMob() || target instanceof Mob mob && mob.getTarget() == npc ? 1 : 0;
    }
    public static Vec3 aim(Entity target) { return target.getBoundingBox().getCenter(); }
}
