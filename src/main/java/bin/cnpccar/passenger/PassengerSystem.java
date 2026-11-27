package bin.cnpccar.passenger;

import bin.cnpccar.api.VehicleAdapter.*;
import bin.cnpccar.api.VehicleEvents;
import bin.cnpccar.api.VehicleResult;
import bin.cnpccar.config.VehicleConfig;
import bin.cnpccar.core.*;
import bin.cnpccar.core.VehicleCore.Context;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityMountEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import noppes.npcs.entity.EntityNPCInterface;
import noppes.npcs.roles.RoleFollower;

/** All seat operations are serialized on the server thread; there is no parallel seat reservation. */
public final class PassengerSystem {
    private static final Set<UUID> LEAVING = new HashSet<>();
    private PassengerSystem() {}
    public static VehicleResult enter(EntityNPCInterface npc, Entity vehicle, String requestedSeat, boolean driving) {
        if (!VehicleCore.validNpc(npc) || !VehicleCore.server(vehicle)) return VehicleResult.fail("INVALID_ENTITY_OR_THREAD");
        if (npc.level() != vehicle.level() || npc.distanceToSqr(vehicle) > bin.cnpccar.wand.VehicleWand.RANGE * bin.cnpccar.wand.VehicleWand.RANGE)
            return VehicleResult.fail("DIMENSION_OR_DISTANCE");
        Context context = VehicleCore.INSTANCE.context(vehicle);
        if (context == null) return VehicleResult.fail("UNSUPPORTED_VEHICLE");
        context.description = context.adapter.describe(vehicle);
        VehicleConfig config = VehicleCore.data(npc).config(context.description.category());
        if (driving && (!context.description.has(Capability.DRIVER) || !config.bool("drive"))) return VehicleResult.fail("NPC_DRIVING_UNAVAILABLE");
        Seat seat = chooseSeat(context.description.seats(), npc.getUUID(), requestedSeat, driving);
        if (seat == null) return VehicleResult.fail("NO_AVAILABLE_SEAT");
        if (npc.getVehicle() != null && npc.getVehicle() != vehicle) return VehicleResult.fail("ALREADY_IN_OTHER_VEHICLE");
        if (npc.getVehicle() == vehicle && seat.occupant() != null) {
            VehicleCore.INSTANCE.bind(npc, context, seat); return VehicleResult.ok();
        }
        if (MinecraftForge.EVENT_BUS.post(new VehicleEvents.Enter(vehicle, npc, seat.id()))) return VehicleResult.fail("CANCELED");
        if (!context.adapter.enter(vehicle, npc, seat.id())) return VehicleResult.fail("NATIVE_ENTER_REJECTED");
        context.description = context.adapter.describe(vehicle);
        Seat actual = context.seat(npc);
        if (actual == null || !actual.id().equals(seat.id())) {
            exit(npc); return VehicleResult.fail("NATIVE_SEAT_MISMATCH");
        }
        npc.getNavigation().stop(); VehicleCore.INSTANCE.bind(npc, context, actual);
        return VehicleResult.ok();
    }
    /** Pure seat choice shared by boarding and the no-world regression checks. */
    public static Seat chooseSeat(List<Seat> seats, UUID npc, String requestedSeat, boolean driving) {
        return seats.stream().filter(s -> s.npcAllowed() && (!driving || s.driver())
            && (requestedSeat == null || requestedSeat.isEmpty() || s.id().equals(requestedSeat))
            && (s.occupant() == null || s.occupant().equals(npc)))
            // Keep an existing seat first; otherwise ordinary boarding prefers a non-driver seat.
            .min(Comparator.<Seat>comparingInt(s -> s.occupant() == null ? 1 : 0).thenComparing(Seat::driver)).orElse(null);
    }
    public static VehicleResult exit(EntityNPCInterface npc) {
        if (!VehicleCore.validNpc(npc)) return VehicleResult.fail("INVALID_NPC_OR_THREAD");
        Context context = VehicleCore.INSTANCE.riding(npc);
        if (context == null) return VehicleResult.fail("NOT_IN_SUPPORTED_VEHICLE");
        Vec3 safe = safeExit(npc, context.vehicle);
        if (safe == null) return VehicleResult.fail("NO_SAFE_EXIT");
        if (MinecraftForge.EVENT_BUS.post(new VehicleEvents.Exit(context.vehicle, npc))) return VehicleResult.fail("CANCELED");
        LEAVING.add(npc.getUUID());
        try { npc.stopRiding(); } finally { LEAVING.remove(npc.getUUID()); }
        if (npc.getVehicle() != null) return VehicleResult.fail("NATIVE_EXIT_REJECTED");
        npc.teleportTo(safe.x, safe.y, safe.z); VehicleCore.INSTANCE.forget(npc, false);
        return VehicleResult.ok();
    }
    public static VehicleResult unbind(EntityNPCInterface npc) {
        if (!VehicleCore.validNpc(npc)) return VehicleResult.fail("INVALID_NPC_OR_THREAD");
        VehicleCore.INSTANCE.forget(npc, true); return VehicleResult.ok();
    }
    public static Vec3 safeExit(EntityNPCInterface npc, Entity vehicle) {
        ServerLevel level = (ServerLevel)npc.level(); AABB bounds = vehicle.getBoundingBox();
        double radius = Math.max(bounds.getXsize(), bounds.getZsize()) * .5 + npc.getBbWidth() + 1;
        for (int ring = 0; ring < 3; ring++) for (int angle = 0; angle < 16; angle++) {
            double radians = angle * Math.PI / 8;
            double x = vehicle.getX() + Math.cos(radians) * (radius + ring * 2);
            double z = vehicle.getZ() + Math.sin(radians) * (radius + ring * 2);
            for (int dy = 2; dy >= -4; dy--) {
                BlockPos feet = BlockPos.containing(x, bounds.minY + dy, z);
                if (!level.hasChunkAt(feet) || feet.getY() <= level.getMinBuildHeight() || feet.getY() >= level.getMaxBuildHeight() - 2) continue;
                var floor = level.getBlockState(feet.below()); var state = level.getBlockState(feet);
                if (!floor.isFaceSturdy(level, feet.below(), Direction.UP) || floor.is(Blocks.MAGMA_BLOCK) || floor.is(Blocks.CACTUS)
                    || state.is(Blocks.FIRE) || state.is(Blocks.SOUL_FIRE) || !level.getFluidState(feet).isEmpty()
                    || level.getFluidState(feet.below()).is(FluidTags.LAVA)) continue;
                Vec3 position = new Vec3(x, feet.getY(), z);
                AABB body = npc.getBoundingBox().move(position.subtract(npc.position()));
                if (level.noCollision(npc, body) && !body.intersects(bounds)) return position;
            }
        }
        return null;
    }
    public static boolean playerAllowed(Entity vehicle, Player player) {
        Context context = VehicleCore.INSTANCE.context(vehicle);
        if (context == null) return true;
        for (Entity passenger : vehicle.getPassengers()) if (passenger instanceof EntityNPCInterface npc) {
            VehicleConfig config = VehicleCore.data(npc).config(context.description.category());
            if (!config.bool("hostilePlayers") && npc.getFaction() != null && npc.getFaction().isAggressiveToPlayer(player)) return false;
        }
        return true;
    }
    public static boolean mayEject(Entity passenger) {
        if (!(passenger instanceof EntityNPCInterface npc) || !npc.isAlive() || npc.isRemoved() || LEAVING.contains(npc.getUUID())) return true;
        Context context = VehicleCore.INSTANCE.riding(npc);
        return context == null || VehicleCore.data(npc).config(context.description.category()).bool("ejectable");
    }
    @SubscribeEvent public static void mount(EntityMountEvent event) {
        if (event.getLevel().isClientSide) return;
        if (event.isMounting() && event.getEntityMounting() instanceof Player player && !playerAllowed(event.getEntityBeingMounted(), player)) event.setCanceled(true);
        else if (event.isDismounting() && !event.getEntityBeingMounted().isRemoved() && !mayEject(event.getEntityMounting())) event.setCanceled(true);
    }
    public static void follow(EntityNPCInterface npc) {
        if (!(npc.role instanceof RoleFollower follower) || !follower.hasOwner() || !follower.isFollowing || follower.getDays() <= 0) return;
        Player player = follower.getOwner();
        if (player == null || player.level() != npc.level() || npc.getTarget() != null || npc.isInteracting() || npc.ais.animationType == 1) return;
        Context context = VehicleCore.INSTANCE.context(player.getVehicle());
        if (context == null || npc.distanceToSqr(context.vehicle) > 256
            || !VehicleCore.data(npc).config(context.description.category()).bool("autoBoard")) return;
        enter(npc, context.vehicle, "", false);
    }
    public static void tick(Context context) {
        Entity previous = context.driver;
        context.driver = context.description.seats().stream().filter(Seat::driver).map(Seat::occupant).filter(Objects::nonNull)
            .map(context.level()::getEntity).findFirst().orElse(null);
        if (context.driver == null && context.description.has(Capability.DRIVER)) {
            for (EntityNPCInterface npc : List.copyOf(context.occupants)) {
                VehicleConfig config = VehicleCore.data(npc).config(context.description.category());
                if (!config.bool("drive") || !config.bool("replaceDriver") || !context.driverControl.hasGoal(context, npc)) continue;
                if (enter(npc, context.vehicle, "", true).success()) { context.driver = npc; break; }
            }
        }
        if (previous != context.driver) {
            bin.cnpccar.CNPCCar.LOGGER.info("Car driver changed vehicle={} previous={} current={} occupants={}",
                context.vehicle.getUUID(), previous == null ? null : previous.getUUID(), context.driver == null ? null : context.driver.getUUID(),
                context.occupants.stream().map(Entity::getUUID).toList());
            context.generation++;
            if (previous instanceof EntityNPCInterface npc) context.driverControl.release(context, npc);
            MinecraftForge.EVENT_BUS.post(new VehicleEvents.DriverChanged(context.vehicle, previous, context.driver));
        }
        long now = context.level().getGameTime();
        for (EntityNPCInterface npc : List.copyOf(context.occupants)) {
            NpcVehicleData data = VehicleCore.data(npc); VehicleConfig config = data.config(context.description.category());
            if (context.driverControl.hasGoal(context, npc) || context.combat.hasTarget(npc)) data.idleSince = -1;
            else if (config.choice("idle").equals("EXIT_10S")) {
                if (data.idleSince < 0) data.idleSince = now;
                if (now - data.idleSince >= 200 && now % 20 == 0) exit(npc);
            } else data.idleSince = -1;
        }
    }
}
