package bin.cnpccar.combat;

import bin.cnpccar.api.VehicleAdapter.*;
import bin.cnpccar.api.VehicleResult;
import bin.cnpccar.config.VehicleConfig;
import bin.cnpccar.core.*;
import bin.cnpccar.core.VehicleCore.Context;
import bin.cnpccar.passenger.PassengerSystem;
import bincnpc.gun.common.combat.*;
import java.util.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import noppes.npcs.entity.EntityNPCInterface;

/** NPC-owned per-registered-vehicle/station pools; native resources stay in the adapter. */
public final class AmmunitionSystem {
    private record Hit(UUID target, UUID npc) {}
    private record Credit(String station, long until) {}
    private final Map<Hit, Credit> credits = new HashMap<>();
    private final Set<UUID> counted = new HashSet<>();
    public void clear() { credits.clear(); counted.clear(); }
    private static String key(Context context, Station station) { return context.description.id() + "/" + station.id(); }
    public static boolean bypass(VehicleConfig config) { return config.bool("infinite") || !config.choice("source").equals("NATIVE"); }
    /** Automatic reload suppression uses live managed operators; shot consumption stays request-scoped. */
    public static boolean managedBypass(Context context, Station station) {
        context.description = context.adapter.describe(context.vehicle);
        EntityNPCInterface npc = context.occupants.stream().filter(candidate -> VehicleCore.managed(candidate, context.vehicle)
            && VehicleCombat.permitted(context, candidate, station,
            VehicleCore.data(candidate).config(context.description.category()))).findFirst().orElse(null);
        return npc != null && station.noConsume() && bypass(VehicleCore.data(npc).config(context.description.category()));
    }
    public static int available(Context context, EntityNPCInterface npc, Station station, VehicleConfig config) {
        if (config.bool("infinite")) return Integer.MAX_VALUE;
        return switch (config.choice("source")) {
            case "DIRECT" -> config.integer("fakeFull");
            case "POOL" -> VehicleCore.data(npc).pools.computeIfAbsent(key(context, station), ignored -> config.integer("poolCapacity"));
            default -> context.adapter.ammunition(context.vehicle, station);
        };
    }
    public static void consumePool(Context context, EntityNPCInterface npc, Station station, VehicleConfig config, int amount) {
        if (!config.bool("infinite") && config.choice("source").equals("POOL"))
            VehicleCore.data(npc).pools.compute(key(context, station), (key, current) -> Math.max(0, (current == null ? config.integer("poolCapacity") : current) - amount));
    }
    public static VehicleResult replenish(Context context, EntityNPCInterface npc, Station station, VehicleConfig config, int amount) {
        if (config.bool("infinite") || config.choice("source").equals("DIRECT")) return VehicleResult.ok();
        if (config.choice("source").equals("NATIVE")) return context.adapter.replenish(context.vehicle, station, amount, config.integer("supplyLimit"));
        int current = available(context, npc, station, config);
        VehicleCore.data(npc).pools.put(key(context, station), (int)Math.min(Math.min(config.integer("poolCapacity"), config.integer("supplyLimit")), (long)current + amount));
        return VehicleResult.ok();
    }
    public void tick(Context context) {
        long now = context.level().getGameTime();
        credits.entrySet().removeIf(entry -> entry.getValue().until < now);
        counted.removeIf(uuid -> context.level().getEntity(uuid) == null);
        for (EntityNPCInterface npc : context.occupants) {
            NpcVehicleData data = VehicleCore.data(npc); VehicleConfig config = data.config(context.description.category());
            if (!config.bool("timedSupply") || config.bool("infinite") || config.choice("source").equals("DIRECT")) { data.nextSupply = 0; continue; }
            if (data.nextSupply == 0) data.nextSupply = now + config.integer("supplySeconds") * 20L;
            if (now < data.nextSupply) continue;
            data.nextSupply = now + config.integer("supplySeconds") * 20L;
            for (Station station : context.description.stations()) if (VehicleCombat.permitted(context, npc, station, config)) {
                VehicleResult result = replenish(context, npc, station, config, config.integer("supplyAmount"));
                if (!result.success()) context.stations.computeIfAbsent(station.id(), ignored -> new WeaponStation()).status = result.code();
            }
        }
    }
    public void fired(Context context, EntityNPCInterface npc, Station station, Entity target) {
        credits.put(new Hit(target.getUUID(), npc.getUUID()), new Credit(station.id(), context.level().getGameTime() + 1200));
    }
    @SubscribeEvent(priority = EventPriority.LOWEST) public static void killed(LivingDeathEvent event) {
        if (event.isCanceled() || !VehicleCore.server(event.getEntity())) return;
        EntityNPCInterface killer = FriendlyFire.shooter(event.getSource().getEntity());
        if (killer == null) killer = FriendlyFire.shooter(event.getSource().getDirectEntity());
        if (killer == null) return;
        Context context = VehicleCore.INSTANCE.riding(killer);
        if (context == null || !context.occupants.contains(killer)) return;
        AmmunitionSystem ammo = context.combat.ammunition;
        Credit credit = ammo.credits.get(new Hit(event.getEntity().getUUID(), killer.getUUID()));
        if (credit == null || credit.until < context.level().getGameTime() || !ammo.counted.add(event.getEntity().getUUID())) return;
        VehicleConfig config = VehicleCore.data(killer).config(context.description.category());
        Station station = context.description.stations().stream().filter(value -> value.id().equals(credit.station)).findFirst().orElse(null);
        if (station == null || !config.bool("killSupply") || !VehicleCombat.permitted(context, killer, station, config)) return;
        VehicleResult result = replenish(context, killer, station, config, config.integer("killAmount"));
        if (!result.success()) context.stations.get(station.id()).status = result.code();
    }
    public static void empty(Context context, EntityNPCInterface npc, Entity target, VehicleConfig config) {
        switch (config.choice("empty")) {
            case "DISMOUNT" -> {
                if (CombatService.usableGun(new CombatContext(npc)) && PassengerSystem.exit(npc).success() && target instanceof net.minecraft.world.entity.LivingEntity living)
                    npc.setTarget(living);
            }
            case "RAM" -> {
                if (context.description.has(Capability.GROUND) && context.description.has(Capability.RAM) && context.driver == npc)
                    context.driverControl.escape(context, target.position(), 60);
            }
            case "PANIC", "RETREAT" -> {
                if (context.driver != npc || !context.description.has(Capability.DRIVER)) return;
                Vec3 away = context.vehicle.position().subtract(target.position());
                if (away.horizontalDistance() < .1) away = context.vehicle.getLookAngle().scale(-1);
                Vec3 point = context.vehicle.position().add(new Vec3(away.x, 0, away.z).normalize().scale(16));
                if (config.choice("empty").equals("PANIC")) point = context.vehicle.position().add(point.subtract(context.vehicle.position())
                    .yRot((float)Math.toRadians(npc.getRandom().nextInt(61) - 30)));
                context.driverControl.escape(context, point, 100);
            }
            default -> {}
        }
    }
}
