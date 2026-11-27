package bin.cnpccar.network;

import bin.cnpccar.CNPCCar;
import bin.cnpccar.api.*;
import bin.cnpccar.api.VehicleAdapter.*;
import bin.cnpccar.core.*;
import bin.cnpccar.wand.VehicleWand;
import bincnpc.gun.common.api.SafeJson;
import com.google.gson.*;
import java.util.*;
import java.util.function.Supplier;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.*;
import net.minecraftforge.network.simple.SimpleChannel;
import noppes.npcs.*;
import noppes.npcs.entity.EntityNPCInterface;

/** Bounded main-thread requests. Page nonce + monotonic sequence reject repeat side effects. */
public final class VehicleNetwork {
    public enum Operation { OPEN_CONFIG, OPEN_WAND, REFRESH, SET, PREVIEW, BOARD, DELETE, EXIT, UNBIND, CLOSE, KEEP_ALIVE }
    public static final UUID NONE = new UUID(0, 0);
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(new net.minecraft.resources.ResourceLocation("cnpccar", "main"),
        () -> "2", "2"::equals, "2"::equals);
    public record Request(UUID page, int sequence, Operation operation, UUID npc, UUID vehicle, String json) {
        public void encode(FriendlyByteBuf b) { b.writeUUID(page); b.writeVarInt(sequence); b.writeEnum(operation); b.writeUUID(npc); b.writeUUID(vehicle); b.writeUtf(json, 65536); }
        public static Request decode(FriendlyByteBuf b) { return new Request(b.readUUID(), b.readVarInt(), b.readEnum(Operation.class), b.readUUID(), b.readUUID(), b.readUtf(65536)); }
    }
    public record Response(UUID page, int sequence, String code, String json, CompoundTag preview) {
        public void encode(FriendlyByteBuf b) { b.writeUUID(page); b.writeVarInt(sequence); b.writeUtf(code, 96); b.writeUtf(json, 262144); b.writeNbt(preview); }
        public static Response decode(FriendlyByteBuf b) { return new Response(b.readUUID(), b.readVarInt(), b.readUtf(96), b.readUtf(262144), b.readNbt()); }
    }
    private static final class Session {
        final UUID page, npc;
        final boolean wand;
        final String dimension;
        int last;
        long expires;
        final Map<UUID, String> ridingSnapshots = new HashMap<>();
        Session(Request request, ServerPlayer player) {
            page = request.page; npc = request.npc; wand = request.operation == Operation.OPEN_WAND;
            dimension = player.level().dimension().location().toString();
        }
    }
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();
    private static final class Rate { long window; int count; }
    private static final Map<UUID, Rate> RATES = new HashMap<>();
    private VehicleNetwork() {}
    public static void init() {
        CHANNEL.registerMessage(0, Request.class, Request::encode, Request::decode, VehicleNetwork::handle, Optional.of(NetworkDirection.PLAY_TO_SERVER));
        CHANNEL.registerMessage(1, Response.class, Response::encode, Response::decode, (packet, supplier) -> {
            var context = supplier.get();
            context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> bin.cnpccar.client.CarClient.receive(packet)));
            context.setPacketHandled(true);
        }, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
    }
    private static void handle(Request packet, Supplier<NetworkEvent.Context> supplier) {
        var context = supplier.get(); ServerPlayer player = context.getSender();
        if (player != null) context.enqueueWork(() -> accept(player, packet));
        context.setPacketHandled(true);
    }
    public static boolean allowed(ServerPlayer player, boolean deleting) {
        return player.isAlive() && !player.isSpectator() && VehicleWand.holding(player)
            && CustomNpcsPermissions.hasPermission(player, CustomNpcsPermissions.NPC_GUI)
            && CustomNpcsPermissions.hasPermission(player, deleting ? CustomNpcsPermissions.NPC_DELETE : CustomNpcsPermissions.NPC_ADVANCED);
    }
    private static Entity nearby(ServerPlayer player, UUID id, double distance) {
        Entity entity = player.serverLevel().getEntity(id);
        return entity != null && !entity.isRemoved() && entity.isAlive() && player.distanceToSqr(entity) <= distance * distance ? entity : null;
    }
    private record Editing(EntityNPCInterface npc, String code) {}
    private static Editing editing(ServerPlayer player, UUID id, boolean opening) {
        Entity entity = player.serverLevel().getEntity(id);
        if (!(entity instanceof EntityNPCInterface npc) || !VehicleCore.validNpc(npc)) return new Editing(null, "NPC_NOT_FOUND");
        if (!player.isAlive() || player.isSpectator()) return new Editing(null, "PLAYER_UNAVAILABLE");
        if (player.distanceToSqr(npc) > 256) return new Editing(null, "EDITOR_DISTANCE");
        if (!(player.getMainHandItem().is(CustomItems.wand) || player.getOffhandItem().is(CustomItems.wand))) return new Editing(null, "EDITOR_WAND_REQUIRED");
        if (!CustomNpcsPermissions.hasPermission(player, CustomNpcsPermissions.NPC_GUI)
            || !CustomNpcsPermissions.hasPermission(player, CustomNpcsPermissions.NPC_ADVANCED)) return new Editing(null, "EDITOR_PERMISSION");
        // Like Gun: CNPC grants the initial binding; subsequent packets use our authenticated, expiring page binding.
        if (opening && npc != NoppesUtilServer.getEditingNpc(player)) return new Editing(null, "EDITOR_BINDING_LOST");
        return new Editing(npc, "SUCCESS");
    }
    private static void accept(ServerPlayer player, Request request) {
        if (request.sequence <= 0) return;
        long tick = player.server.getTickCount(); Rate rate = RATES.computeIfAbsent(player.getUUID(), ignored -> new Rate());
        if (tick - rate.window >= 20) { rate.window = tick; rate.count = 0; }
        // Player-owned budget cannot be reset by opening a fresh page UUID, or changing dimensions.
        rate.count = Math.min(rate.count + 1, 9);
        if (rate.count > 8) {
            // A small rejection acknowledges each request so a legitimate UI never waits forever.
            reply(player, request, "RATE_LIMIT", new JsonObject(), null);
            return;
        }
        long now = tick; Session session = SESSIONS.get(player.getUUID());
        boolean opening = request.operation == Operation.OPEN_CONFIG || request.operation == Operation.OPEN_WAND;
        boolean fresh = session == null || !session.page.equals(request.page) || session.expires < now
            || !session.dimension.equals(player.level().dimension().location().toString());
        Editing authorization = null;
        if (!opening && fresh) {
            reply(player, request, "STALE_PAGE", new JsonObject(), null); return;
        }
        if (opening && fresh) {
            if (request.operation == Operation.OPEN_CONFIG) authorization = editing(player, request.npc, true);
            String code = request.operation == Operation.OPEN_WAND ? allowed(player, false) ? "SUCCESS" : "PERMISSION_DENIED" : authorization.code();
            if (!code.equals("SUCCESS")) { denied(player, request, code); return; }
            // Retain the monotonic sequence when recovering the same expired page.
            int last = session != null && session.page.equals(request.page) ? session.last : 0;
            session = new Session(request, player); session.last = last; SESSIONS.put(player.getUUID(), session);
        }
        if ((!session.wand && !session.npc.equals(request.npc)) || opening && session.wand != (request.operation == Operation.OPEN_WAND)) {
            denied(player, request, "EDITOR_BINDING_LOST"); return;
        }
        if (request.sequence <= session.last) { reply(player, request, "REPEATED_REQUEST", new JsonObject(), null); return; }
        session.last = request.sequence;
        if (request.operation == Operation.CLOSE) { SESSIONS.remove(player.getUUID()); return; }
        session.expires = now + 1200;
        if (!session.wand && authorization == null) authorization = editing(player, session.npc, false);
        String code = session.wand ? allowed(player, request.operation == Operation.DELETE) ? "SUCCESS" : "PERMISSION_DENIED" : authorization.code();
        if (!code.equals("SUCCESS")) { SESSIONS.remove(player.getUUID()); denied(player, request, code); return; }
        EntityNPCInterface edited = session.wand ? null : authorization.npc();
        if (request.operation == Operation.KEEP_ALIVE) { reply(player, request, "SUCCESS", new JsonObject(), null); return; }
        JsonObject output = new JsonObject(); CompoundTag preview = null; VehicleResult result = VehicleResult.ok();
        try {
            JsonObject input = SafeJson.parseObject(request.json);
            if (!session.wand) {
                if (request.operation == Operation.SET) {
                    if (!input.has("category") || !input.get("category").isJsonPrimitive() || !input.getAsJsonPrimitive("category").isString()
                        || !input.has("revision") || !input.get("revision").isJsonPrimitive() || !input.getAsJsonPrimitive("revision").isNumber()
                        || !input.has("config") || !input.get("config").isJsonObject()) throw new IllegalArgumentException("configuration request");
                    Category category = Category.valueOf(input.get("category").getAsString());
                    if (input.get("revision").getAsBigDecimal().longValueExact() != VehicleCore.data(edited).revision) result = VehicleResult.fail("CONFIGURATION_CHANGED");
                    else result = VehicleAPI.configure(edited, category, input.getAsJsonObject("config"));
                } else if (!Set.of(Operation.OPEN_CONFIG, Operation.REFRESH).contains(request.operation)) result = VehicleResult.fail("INVALID_OPERATION");
                output = configuration(edited);
            } else {
                switch (request.operation) {
                    case OPEN_WAND, REFRESH -> { }
                    case PREVIEW -> {
                        Entity entity = nearby(player, request.vehicle, VehicleWand.RANGE);
                        if (entity instanceof EntityNPCInterface npc) {
                            preview = npc.writeSpawnData().copy();
                            preview.putString("CNPCPlusPreviewType", BuiltInRegistries.ENTITY_TYPE.getKey(npc.getType()).toString());
                        } else if (VehicleRegistry.find(entity) != null && VehicleRegistry.find(entity).valid(entity)) {
                            preview = entity.saveWithoutId(new CompoundTag());
                            preview.remove("Passengers"); preview.remove("UUID"); preview.remove("Pos"); preview.remove("Motion");
                            preview.putString("CarPreviewType", BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString());
                        } else result = VehicleResult.fail("ENTITY_NOT_FOUND");
                        output.addProperty("entity", request.vehicle.toString());
                    }
                    case BOARD -> {
                        if (input.has("driving") && (!input.get("driving").isJsonPrimitive() || !input.getAsJsonPrimitive("driving").isBoolean()))
                            throw new IllegalArgumentException("driving");
                        Entity npc = nearby(player, request.npc, VehicleWand.RANGE), vehicle = nearby(player, request.vehicle, VehicleWand.RANGE);
                        result = npc instanceof EntityNPCInterface custom ? VehicleAPI.enter(custom, vehicle, "", input.has("driving") && input.get("driving").getAsBoolean())
                            : VehicleResult.fail("NPC_NOT_FOUND");
                    }
                    case DELETE -> {
                        if (!input.has("vehicles") || !input.get("vehicles").isJsonArray()) throw new IllegalArgumentException("vehicles");
                        JsonArray ids = input.getAsJsonArray("vehicles");
                        if (ids.size() == 0 || ids.size() > 128) throw new IllegalArgumentException("vehicles");
                        List<Entity> vehicles = new ArrayList<>(); Set<UUID> unique = new HashSet<>();
                        for (JsonElement id : ids) {
                            if (!id.isJsonPrimitive() || !id.getAsJsonPrimitive().isString()) throw new IllegalArgumentException("vehicle UUID");
                            UUID uuid = UUID.fromString(id.getAsString()); Entity entity = nearby(player, uuid, VehicleWand.RANGE);
                            // A forged NPC UUID rejects the entire batch. No NPC deletion code exists here.
                            var adapter = VehicleRegistry.find(entity);
                            if (!unique.add(uuid) || entity instanceof EntityNPCInterface || adapter == null || !adapter.valid(entity))
                                throw new IllegalArgumentException("not a loaded supported vehicle");
                            vehicles.add(entity);
                        }
                        for (Entity vehicle : vehicles) {
                            VehicleCore.INSTANCE.remove(vehicle); VehicleWand.forgetVehicle(vehicle.getUUID()); vehicle.discard();
                        }
                        output.addProperty("deleted", vehicles.size());
                    }
                    case EXIT, UNBIND -> {
                        Entity npc = nearby(player, request.npc, VehicleWand.RANGE);
                        result = npc instanceof EntityNPCInterface custom ? request.operation == Operation.EXIT ? VehicleAPI.exit(custom) : VehicleAPI.unbind(custom)
                            : VehicleResult.fail("NPC_NOT_FOUND");
                    }
                    default -> result = VehicleResult.fail("INVALID_OPERATION");
                }
                if (request.operation != Operation.PREVIEW) output.add("entries", scan(player));
            }
        } catch (IllegalArgumentException | IllegalStateException | ArithmeticException invalid) {
            result = VehicleResult.fail("INVALID_ARGUMENT");
        } catch (RuntimeException failure) {
            CNPCCar.LOGGER.warn("Car request {} failed for {}", request.operation, player.getUUID(), failure);
            result = VehicleResult.fail("ADAPTER_ERROR");
        }
        if (!result.success() && Set.of(Operation.BOARD, Operation.EXIT, Operation.UNBIND).contains(request.operation))
            CNPCCar.LOGGER.warn("Car passenger request rejected operation={} reason={} player={} npc={} vehicle={}",
                request.operation, result.code(), player.getUUID(), request.npc, request.vehicle);
        reply(player, request, result.code(), output, preview);
    }
    private static JsonObject configuration(EntityNPCInterface npc) {
        JsonObject out = new JsonObject(), profiles = new JsonObject();
        VehicleCore.data(npc).profiles.forEach((category, config) -> profiles.add(category.name(), config.write()));
        out.add("profiles", profiles); out.addProperty("revision", VehicleCore.data(npc).revision);
        var context = VehicleCore.INSTANCE.riding(npc);
        out.addProperty("hasGun", bincnpc.gun.common.combat.CombatService.usableGun(new bincnpc.gun.common.combat.CombatContext(npc)));
        if (context != null) {
            out.addProperty("category", context.description.category().name()); out.addProperty("vehicle", context.vehicle.getUUID().toString());
            out.add("description", SafeJson.GSON.toJsonTree(context.adapter.describe(context.vehicle)));
        }
        return out;
    }
    private static JsonArray scan(ServerPlayer player) {
        JsonArray result = new JsonArray();
        for (Entity entity : player.serverLevel().getEntities(player, player.getBoundingBox().inflate(VehicleWand.RANGE), e -> e instanceof EntityNPCInterface || VehicleRegistry.find(e) != null)) {
            if (result.size() >= 128 || player.distanceToSqr(entity) > VehicleWand.RANGE * VehicleWand.RANGE || !entity.isAlive() || entity.isRemoved()) continue;
            var adapter = VehicleRegistry.find(entity);
            if (!(entity instanceof EntityNPCInterface) && !adapter.valid(entity)) continue;
            JsonObject item = new JsonObject(); item.addProperty("uuid", entity.getUUID().toString()); item.addProperty("id", entity.getId());
            item.addProperty("npc", entity instanceof EntityNPCInterface); item.add("name", JsonParser.parseString(Component.Serializer.toJson(entity.getName())));
            item.addProperty("type", BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString()); item.addProperty("distance", player.distanceTo(entity));
            if (entity instanceof EntityNPCInterface npc) {
                Entity ride = VehicleAPI.vehicle(npc);
                item.addProperty("riding", ride != null);
                item.addProperty("mounted", npc.getVehicle() != null);
                item.addProperty("managed", ride != null && VehicleCore.managed(npc, ride));
                var actualAdapter = VehicleRegistry.find(npc.getVehicle());
                Session session = SESSIONS.get(player.getUUID());
                if (session != null && (actualAdapter != null && actualAdapter.id().equals("superbwarfare") || session.ridingSnapshots.containsKey(npc.getUUID()))) {
                    String snapshot = "riding=" + item.get("riding") + " mounted=" + item.get("mounted") + " managed=" + item.get("managed")
                        + " actualRide=" + (npc.getVehicle() == null ? null : npc.getVehicle().getUUID()) + " bound=" + VehicleCore.data(npc).vehicle
                        + " id=" + npc.getId() + " identity=" + System.identityHashCode(npc);
                    if (!snapshot.equals(session.ridingSnapshots.put(npc.getUUID(), snapshot)))
                        CNPCCar.LOGGER.info("Car Superb wand snapshot player={} page={} npc={} tick={} lookupSame={} {}",
                            player.getUUID(), session.page, npc.getUUID(), player.level().getGameTime(), player.serverLevel().getEntity(npc.getUUID()) == npc, snapshot);
                }
            }
            if (adapter != null) item.addProperty("category", adapter.describe(entity).category().name());
            result.add(item);
        }
        return result;
    }
    private static void reply(ServerPlayer player, Request request, String code, JsonObject output, CompoundTag preview) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new Response(request.page, request.sequence, code, output.toString(), preview));
    }
    private static void denied(ServerPlayer player, Request request, String code) {
        CNPCCar.LOGGER.warn("Car editor rejected operation={} reason={} player={} npc={} page={}",
            request.operation, code, player.getUUID(), request.npc, request.page);
        reply(player, request, code, new JsonObject(), null);
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) { SESSIONS.remove(event.getEntity().getUUID()); RATES.remove(event.getEntity().getUUID()); }
    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) { SESSIONS.remove(event.getEntity().getUUID()); }
    @SubscribeEvent public static void stopped(ServerStoppedEvent event) { SESSIONS.clear(); RATES.clear(); }
}
