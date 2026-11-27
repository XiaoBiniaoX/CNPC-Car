package bin.cnpccar.combat;

import bin.cnpccar.api.VehicleAdapter.*;
import bin.cnpccar.api.VehicleEvents;
import bin.cnpccar.api.VehicleResult;
import bin.cnpccar.config.VehicleConfig;
import bin.cnpccar.core.VehicleCore;
import bin.cnpccar.core.VehicleCore.Context;
import java.util.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.common.MinecraftForge;
import noppes.npcs.entity.EntityNPCInterface;

/** Owns station arbitration and deferred shot validity; native factories own actual weapons. */
public final class VehicleCombat {
    private final TargetAcquisition targets = new TargetAcquisition();
    public final AmmunitionSystem ammunition = new AmmunitionSystem();
    private Context current;
    public Entity target(EntityNPCInterface npc) {
        if (current == null) return null;
        for (WeaponStation state : current.stations.values()) if (npc.getUUID().equals(state.operator) && state.target != null)
            return current.level().getEntity(state.target);
        return null;
    }
    public boolean hasTarget(EntityNPCInterface npc) { return target(npc) != null; }
    /** Expose a live authorized station target to Gun's neutral-target check, without rewriting NPC AI. */
    public static LivingEntity gunTarget(EntityNPCInterface npc, Entity victim) {
        if (!(victim instanceof LivingEntity living) || !VehicleCore.managed(npc, npc.getVehicle())) return null;
        Context context = VehicleCore.INSTANCE.riding(npc);
        if (context == null || !context.adapter.id().equals("superbwarfare")) return null;
        VehicleConfig config = VehicleCore.data(npc).config(context.description.category());
        for (Station station : context.description.stations()) {
            WeaponStation state = context.stations.get(station.id());
            if (state != null && npc.getUUID().equals(state.operator) && victim.getUUID().equals(state.target)
                && permitted(context, npc, station, config) && TargetAcquisition.eligible(context, npc, station, config, victim, false)) return living;
        }
        return null;
    }
    public static boolean permitted(Context context, EntityNPCInterface npc, Station station, VehicleConfig config) {
        Seat seat = context.seat(npc);
        return npc.getVehicle() == context.vehicle && context.occupants.contains(npc) && permitted(seat, station, config);
    }
    /** Explicit remote permission is an alternative to native seat mapping, not another native-driver gate. */
    public static boolean permitted(Seat seat, Station station, VehicleConfig config) {
        return seat != null && config.bool("weapons") && config.stationEnabled(station.id())
            && (!seat.driver() || config.bool("driverWeapons"))
            && (station.seats().contains(seat.id()) && (!seat.driver() || station.driverAllowed())
                || config.bool("remoteWeapons") && station.remoteAllowed());
    }
    private void assign(Context context, Station station, WeaponStation state, EntityNPCInterface npc, Entity target) {
        Entity old = state.target == null ? null : context.level().getEntity(state.target);
        UUID operator = npc == null ? null : npc.getUUID(), next = target == null ? null : target.getUUID();
        if (Objects.equals(state.operator, operator) && Objects.equals(state.target, next)) return;
        targets.releaseStation(station.id());
        if (state.operator != null && context.level().getEntity(state.operator) instanceof EntityNPCInterface previous)
            context.adapter.releaseAim(context.vehicle, station, previous);
        state.generation++; state.operator = operator; state.target = next;
        if (npc != null || old != null) {
            EntityNPCInterface owner = npc != null ? npc : context.occupants.stream().findFirst().orElse(null);
            if (owner != null) MinecraftForge.EVENT_BUS.post(new VehicleEvents.TargetChanged(context.vehicle, owner, station.id(), old, target));
        }
    }
    public void release(Context context, EntityNPCInterface npc) {
        targets.release(npc);
        for (Station station : context.description.stations()) {
            WeaponStation state = context.stations.get(station.id());
            if (state != null && npc.getUUID().equals(state.operator)) assign(context, station, state, null, null);
        }
    }
    public void releaseAll(Context context) {
        for (EntityNPCInterface npc : List.copyOf(context.occupants)) release(context, npc);
        targets.clear(); ammunition.clear(); current = null;
    }
    public void tick(Context context) {
        current = context;
        Set<String> ids = new HashSet<>(); for (Station station : context.description.stations()) ids.add(station.id());
        context.stations.entrySet().removeIf(entry -> {
            if (ids.contains(entry.getKey())) return false;
            targets.releaseStation(entry.getKey()); return true;
        });
        targets.scan(context); ammunition.tick(context);
        Set<UUID> assigned = new HashSet<>(); Entity common = null;
        for (Station station : context.description.stations()) {
            WeaponStation state = context.stations.computeIfAbsent(station.id(), ignored -> new WeaponStation());
            EntityNPCInterface npc = context.occupants.stream().filter(candidate -> permitted(context, candidate, station,
                VehicleCore.data(candidate).config(context.description.category()))).findFirst().orElse(null);
            if (npc == null) { assign(context, station, state, null, null); if (!state.pending) state.status = "NO_OPERATOR"; continue; }
            VehicleConfig config = VehicleCore.data(npc).config(context.description.category());
            long now = context.level().getGameTime();
            Entity target = state.target == null ? null : context.level().getEntity(state.target);
            if (!npc.getUUID().equals(state.operator) || now >= state.nextSearch
                || state.target != null && (target == null || !TargetAcquisition.eligible(context, npc, station, config, target, false, false)
                    || !config.bool("sharedTarget") && assigned.contains(target.getUUID()))) {
                Entity preferred = context.target != null ? context.target : !config.bool("independentTargets") ? common : null;
                if (preferred == null && config.choice("priority").equals("DESIGNATED")) preferred = npc.getTarget();
                if (!npc.getUUID().equals(state.operator)) { assign(context, station, state, npc, null); target = null; }
                var selection = targets.select(context, npc, station, config, assigned, preferred, state.generation);
                if (selection.pending()) {
                    state.nextSearch = now + 5;
                    if (target != null && (!TargetAcquisition.eligible(context, npc, station, config, target, false, false)
                        || !config.bool("sharedTarget") && assigned.contains(target.getUUID()))) { assign(context, station, state, npc, null); target = null; }
                } else {
                    target = selection.target(); state.nextSearch = now + config.integer("searchInterval");
                }
                assign(context, station, state, npc, target);
            }
            if (target == null) { if (!state.pending) state.status = "NO_TARGET"; continue; }
            assigned.add(target.getUUID()); if (common == null) common = target;
        }
        // Finish target arbitration before any shared native aiming mechanism chooses its operator.
        for (Station station : context.description.stations()) {
            WeaponStation state = context.stations.get(station.id());
            if (state.operator == null || state.target == null) continue;
            if (!(context.level().getEntity(state.operator) instanceof EntityNPCInterface npc)
                || !VehicleCore.validNpc(npc)) { assign(context, station, state, null, null); continue; }
            Entity target = context.level().getEntity(state.target);
            VehicleConfig config = VehicleCore.data(npc).config(context.description.category());
            if (!permitted(context, npc, station, config)) { assign(context, station, state, null, null); continue; }
            long now = context.level().getGameTime();
            int cost = context.adapter.shotCost(context.vehicle, station);
            if (!state.pending && !config.bool("infinite") && !config.choice("source").equals("DIRECT")
                && AmmunitionSystem.available(context, npc, station, config) < cost) {
                state.status = "NO_AMMUNITION";
                if (now >= state.nextFire) { state.nextFire = now + 20; AmmunitionSystem.empty(context, npc, target, config); }
                assign(context, station, state, npc, null); continue;
            }
            if (!TargetAcquisition.eligible(context, npc, station, config, target, true)) {
                if (!state.pending) state.status = "INVALID_TARGET_OR_RANGE";
                continue;
            }
            if (!state.pending && now < state.nextFire) { state.status = "CAR_INTERVAL"; continue; }
            context.adapter.aim(context.vehicle, station, npc, target, config.stationNumber(station.id(), "precision"));
            if (!context.adapter.ready(context.vehicle, station)) {
                if (!state.pending) state.status = "NATIVE_NOT_READY";
                if (!state.pending && !AmmunitionSystem.bypass(config) && now % 20 == 0) context.adapter.reload(context.vehicle, station);
                continue;
            }
            if (!state.pending && now >= state.nextFire) {
                VehicleResult result = fire(context, npc, station.id(), false);
                if (!result.success()) state.status = result.code();
            } else if (!state.pending) state.status = "CAR_INTERVAL";
        }
    }
    public VehicleResult fire(Context context, EntityNPCInterface npc, String stationId, boolean freeShot) {
        if (!VehicleCore.validNpc(npc) || npc.getVehicle() != context.vehicle || !context.adapter.valid(context.vehicle)) return VehicleResult.fail("INVALID_SHOOTER");
        Station station = context.adapter.describe(context.vehicle).stations().stream().filter(value -> value.id().equals(stationId)).findFirst().orElse(null);
        if (station == null) return VehicleResult.fail("STATION_NOT_FOUND");
        VehicleConfig config = VehicleCore.data(npc).config(context.description.category());
        if (!permitted(context, npc, station, config)) return VehicleResult.fail("STATION_PERMISSION");
        WeaponStation state = context.stations.computeIfAbsent(stationId, ignored -> new WeaponStation());
        Entity target = context.target != null ? context.target : state.target == null ? npc.getTarget() : context.level().getEntity(state.target);
        if (!TargetAcquisition.eligible(context, npc, station, config, target, true))
            return VehicleResult.fail("INVALID_TARGET_OR_RANGE");
        long now = context.level().getGameTime();
        if (state.pending || now < state.nextFire) return VehicleResult.fail("COOLDOWN_OR_PENDING");
        boolean bypass = freeShot || AmmunitionSystem.bypass(config);
        int cost = context.adapter.shotCost(context.vehicle, station);
        if (bypass && !station.noConsume()) return VehicleResult.fail("NO_CONSUME_UNSUPPORTED");
        if (!freeShot && !config.bool("infinite") && !config.choice("source").equals("DIRECT")
            && AmmunitionSystem.available(context, npc, station, config) < cost) return VehicleResult.fail("NO_AMMUNITION");
        context.adapter.aim(context.vehicle, station, npc, target, config.stationNumber(stationId, "precision"));
        if (!context.adapter.ready(context.vehicle, station)) return VehicleResult.fail("NATIVE_NOT_READY");
        if (MinecraftForge.EVENT_BUS.post(new VehicleEvents.BeforeFire(context.vehicle, npc, stationId, target, bypass))) return VehicleResult.fail("CANCELED");
        boolean pool = !freeShot && !config.bool("infinite") && config.choice("source").equals("POOL");
        if (pool && MinecraftForge.EVENT_BUS.post(new VehicleEvents.AmmoConsume(context.vehicle, npc, stationId, cost))) return VehicleResult.fail("AMMO_CONSUME_CANCELED");
        assign(context, station, state, npc, target);
        long generation = context.generation, stationGeneration = state.generation;
        state.pending = true; state.status = "SUBMITTED"; long request = ++state.request;
        state.nextFire = now + (long)config.stationNumber(stationId, "fireInterval");
        Shot shot = new Shot(npc, target, TargetAcquisition.aim(target), config.stationNumber(stationId, "spread"), bypass,
            () -> VehicleCore.validNpc(npc) && !context.vehicle.isRemoved() && context.adapter.valid(context.vehicle)
                && generation == context.generation && stationGeneration == state.generation && request == state.request
                && npc.getVehicle() == context.vehicle && context.occupants.contains(npc)
                && context.adapter.describe(context.vehicle).stations().stream().anyMatch(value -> value.id().equals(station.id()) && value.weaponId().equals(station.weaponId()))
                && permitted(context, npc, station, config) && TargetAcquisition.eligible(context, npc, station, config, target, true));
        FireResult result = context.adapter.fire(context.vehicle, station, shot, completed -> {
            if (state.request != request) return;
            state.pending = false; state.status = completed.code();
            if (!completed.accepted()) return;
            if (pool) AmmunitionSystem.consumePool(context, npc, station, config, cost);
            ammunition.fired(context, npc, station, target);
            MinecraftForge.EVENT_BUS.post(new VehicleEvents.AfterFire(context.vehicle, npc, stationId, pool ? cost : completed.consumed()));
        });
        if (!result.accepted()) { state.pending = false; state.status = result.code(); return VehicleResult.fail(result.code()); }
        return new VehicleResult(true, result.code());
    }
}
