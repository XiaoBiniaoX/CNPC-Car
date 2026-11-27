package bin.cnpccar.network;

import bin.cnpccar.CNPCCar;
import bin.cnpccar.api.VehicleAPI;
import bin.cnpccar.api.VehicleAdapter;
import bin.cnpccar.api.VehicleAdapter.Category;
import bin.cnpccar.api.VehicleResult;
import bin.cnpccar.core.VehicleCore;
import bin.cnpccar.core.VehicleRegistry;
import bin.cnpccar.wand.VehicleWand;
import bincnpc.gun.common.api.SafeJson;
import bincnpc.gun.common.network.LegacyBuffer;
import com.google.gson.*;
import io.netty.buffer.ByteBuf;
import java.io.IOException;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityList;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.text.ITextComponent;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.PlayerEvent;
import net.minecraftforge.fml.common.network.NetworkRegistry;
import net.minecraftforge.fml.common.network.simpleimpl.*;
import net.minecraftforge.fml.relauncher.Side;
import noppes.npcs.CustomItems;
import noppes.npcs.CustomNpcsPermissions;
import noppes.npcs.NoppesUtilServer;
import noppes.npcs.entity.EntityNPCInterface;

/** Server-thread page bindings; a page UUID never replaces real CNPC authorization. */
public final class VehicleNetwork {
    public enum Operation { OPEN_CONFIG, OPEN_WAND, REFRESH, SET, PREVIEW, BOARD, DELETE, EXIT, UNBIND, CLOSE, KEEP_ALIVE }
    public static final UUID NONE = new UUID(0, 0);
    public static final SimpleNetworkWrapper CHANNEL = NetworkRegistry.INSTANCE.newSimpleChannel("cnpccar");

    public static final class Request implements IMessage {
        private UUID page, npc, vehicle;
        private int sequence;
        private Operation operation;
        private String json;
        public Request() {}
        public Request(UUID page, int sequence, Operation operation, UUID npc, UUID vehicle, String json) {
            this.page = page; this.sequence = sequence; this.operation = operation;
            this.npc = npc; this.vehicle = vehicle; this.json = json;
        }
        public UUID page() { return page; }
        public int sequence() { return sequence; }
        public Operation operation() { return operation; }
        public UUID npc() { return npc; }
        public UUID vehicle() { return vehicle; }
        public String json() { return json; }
        public void encode(LegacyBuffer b) {
            b.writeUUID(page); b.writeVarInt(sequence); b.writeEnum(operation);
            b.writeUUID(npc); b.writeUUID(vehicle); b.writeUtf(json, 65536);
        }
        public static Request decode(LegacyBuffer b) {
            return new Request(b.readUUID(), b.readVarInt(), b.readEnum(Operation.class), b.readUUID(), b.readUUID(), b.readUtf(65536));
        }
        @Override public void toBytes(ByteBuf bytes) { encode(new LegacyBuffer(bytes)); }
        @Override public void fromBytes(ByteBuf bytes) {
            Request p = decode(new LegacyBuffer(bytes));
            page = p.page; sequence = p.sequence; operation = p.operation; npc = p.npc; vehicle = p.vehicle; json = p.json;
        }
    }

    public static final class Response implements IMessage {
        private UUID page;
        private int sequence;
        private String code, json;
        private NBTTagCompound preview;
        public Response() {}
        public Response(UUID page, int sequence, String code, String json, NBTTagCompound preview) {
            this.page = page; this.sequence = sequence; this.code = code; this.json = json; this.preview = preview;
        }
        public UUID page() { return page; }
        public int sequence() { return sequence; }
        public String code() { return code; }
        public String json() { return json; }
        public NBTTagCompound preview() { return preview; }
        public void encode(LegacyBuffer b) {
            b.writeUUID(page); b.writeVarInt(sequence); b.writeUtf(code, 96); b.writeUtf(json, 262144); b.writeCompoundTag(preview);
        }
        public static Response decode(LegacyBuffer b) {
            UUID page = b.readUUID(); int sequence = b.readVarInt(); String code = b.readUtf(96), json = b.readUtf(262144);
            try { return new Response(page, sequence, code, json, b.readCompoundTag()); }
            catch (IOException invalid) { throw new IllegalArgumentException("preview NBT", invalid); }
        }
        @Override public void toBytes(ByteBuf bytes) { encode(new LegacyBuffer(bytes)); }
        @Override public void fromBytes(ByteBuf bytes) {
            Response p = decode(new LegacyBuffer(bytes));
            page = p.page; sequence = p.sequence; code = p.code; json = p.json; preview = p.preview;
        }
    }

    private static final class Session {
        final UUID page, npc;
        final boolean wand;
        final int dimension;
        int last;
        long expires;
        Session(Request r, EntityPlayerMP player) {
            page = r.page; npc = r.npc; wand = r.operation == Operation.OPEN_WAND; dimension = player.dimension;
        }
    }
    private static final class Rate { long window; int count; }
    private static final class Editing {
        final EntityNPCInterface npc; final String code;
        Editing(EntityNPCInterface npc, String code) { this.npc = npc; this.code = code; }
    }
    private static final Map<UUID, Session> SESSIONS = new HashMap<>();
    private static final Map<UUID, Rate> RATES = new HashMap<>();
    private static Consumer<Response> clientReceiver;
    private VehicleNetwork() {}
    public static void clientReceiver(Consumer<Response> receiver) { clientReceiver = Objects.requireNonNull(receiver); }

    public static void init() {
        CHANNEL.registerMessage(new RequestHandler(), Request.class, 0, Side.SERVER);
        CHANNEL.registerMessage(new ResponseHandler(), Response.class, 1, Side.CLIENT);
    }
    public static final class RequestHandler implements IMessageHandler<Request, IMessage> {
        @Override public IMessage onMessage(Request request, MessageContext context) {
            EntityPlayerMP player = context.getServerHandler().player;
            player.getServerWorld().addScheduledTask(() -> accept(player, request));
            return null;
        }
    }
    public static final class ResponseHandler implements IMessageHandler<Response, IMessage> {
        @Override public IMessage onMessage(Response response, MessageContext context) {
            if (clientReceiver != null) clientReceiver.accept(response);
            return null;
        }
    }
    public static boolean allowed(EntityPlayerMP player, boolean deleting) {
        return player.isEntityAlive() && !player.isSpectator() && VehicleWand.holding(player)
            && CustomNpcsPermissions.hasPermission(player, CustomNpcsPermissions.NPC_GUI)
            && CustomNpcsPermissions.hasPermission(player, deleting ? CustomNpcsPermissions.NPC_DELETE : CustomNpcsPermissions.NPC_ADVANCED);
    }
    private static Entity nearby(EntityPlayerMP player, UUID id, double distance) {
        Entity entity = player.getServerWorld().getEntityFromUuid(id);
        return entity != null && !entity.isDead && entity.isEntityAlive() && entity.world == player.world
            && player.getDistanceSq(entity) <= distance * distance ? entity : null;
    }
    private static Entity root(Entity entity) {
        VehicleRegistry.Resolved resolved = entity instanceof EntityNPCInterface ? null : VehicleRegistry.resolve(entity);
        return resolved == null ? null : resolved.vehicle();
    }
    private static Editing editing(EntityPlayerMP player, UUID id, boolean opening) {
        Entity entity = player.getServerWorld().getEntityFromUuid(id);
        if (!(entity instanceof EntityNPCInterface) || !VehicleCore.validNpc((EntityNPCInterface)entity)) return new Editing(null, "NPC_NOT_FOUND");
        EntityNPCInterface npc = (EntityNPCInterface)entity;
        if (!player.isEntityAlive() || player.isSpectator()) return new Editing(null, "PLAYER_UNAVAILABLE");
        if (npc.world != player.world || player.getDistanceSq(npc) > 256) return new Editing(null, "EDITOR_DISTANCE");
        if (player.getHeldItemMainhand().getItem() != CustomItems.wand && player.getHeldItemOffhand().getItem() != CustomItems.wand)
            return new Editing(null, "EDITOR_WAND_REQUIRED");
        if (!CustomNpcsPermissions.hasPermission(player, CustomNpcsPermissions.NPC_GUI)
            || !CustomNpcsPermissions.hasPermission(player, CustomNpcsPermissions.NPC_ADVANCED)) return new Editing(null, "EDITOR_PERMISSION");
        if (opening && npc != NoppesUtilServer.getEditingNpc(player)) return new Editing(null, "EDITOR_BINDING_LOST");
        return new Editing(npc, "SUCCESS");
    }
    private static void accept(EntityPlayerMP player, Request request) {
        if (request.sequence <= 0) return;
        long now = player.getServer().getTickCounter();
        Rate rate = RATES.computeIfAbsent(player.getUniqueID(), ignored -> new Rate());
        if (now < rate.window || now - rate.window >= 20) { rate.window = now; rate.count = 0; }
        rate.count = Math.min(rate.count + 1, 9);
        if (rate.count > 8) { reply(player, request, "RATE_LIMIT", new JsonObject(), null); return; }
        Session session = SESSIONS.get(player.getUniqueID());
        boolean opening = request.operation == Operation.OPEN_CONFIG || request.operation == Operation.OPEN_WAND;
        boolean fresh = session == null || !session.page.equals(request.page) || session.expires < now || session.dimension != player.dimension;
        Editing authorization = null;
        if (!opening && fresh) { reply(player, request, "STALE_PAGE", new JsonObject(), null); return; }
        if (opening && fresh) {
            if (request.operation == Operation.OPEN_CONFIG) authorization = editing(player, request.npc, true);
            String code = request.operation == Operation.OPEN_WAND ? allowed(player, false) ? "SUCCESS" : "PERMISSION_DENIED" : authorization.code;
            if (!"SUCCESS".equals(code)) { denied(player, request, code); return; }
            int last = session != null && session.page.equals(request.page) ? session.last : 0;
            session = new Session(request, player); session.last = last; SESSIONS.put(player.getUniqueID(), session);
        }
        if ((!session.wand && !session.npc.equals(request.npc)) || opening && session.wand != (request.operation == Operation.OPEN_WAND)) {
            denied(player, request, "EDITOR_BINDING_LOST"); return;
        }
        if (request.sequence <= session.last) { reply(player, request, "REPEATED_REQUEST", new JsonObject(), null); return; }
        session.last = request.sequence;
        if (request.operation == Operation.CLOSE) { SESSIONS.remove(player.getUniqueID()); return; }
        session.expires = now + 1200;
        if (!session.wand && authorization == null) authorization = editing(player, session.npc, false);
        String code = session.wand ? allowed(player, request.operation == Operation.DELETE) ? "SUCCESS" : "PERMISSION_DENIED" : authorization.code;
        if (!"SUCCESS".equals(code)) { SESSIONS.remove(player.getUniqueID()); denied(player, request, code); return; }
        if (request.operation == Operation.KEEP_ALIVE) { reply(player, request, "SUCCESS", new JsonObject(), null); return; }
        EntityNPCInterface edited = session.wand ? null : authorization.npc;
        JsonObject output = new JsonObject(); NBTTagCompound preview = null; VehicleResult result = VehicleResult.ok();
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
                } else if (request.operation != Operation.OPEN_CONFIG && request.operation != Operation.REFRESH) result = VehicleResult.fail("INVALID_OPERATION");
                output = configuration(edited);
            } else {
                switch (request.operation) {
                    case OPEN_WAND: case REFRESH: break;
                    case PREVIEW: {
                        Entity entity = nearby(player, request.vehicle, VehicleWand.RANGE);
                        if (entity instanceof EntityNPCInterface) {
                            preview = ((EntityNPCInterface)entity).writeSpawnData().copy();
                            preview.setString("CNPCPlusPreviewType", String.valueOf(EntityList.getKey(entity)));
                        } else {
                            entity = root(entity);
                            VehicleAdapter adapter = VehicleRegistry.find(entity);
                            if (entity != null && entity.world == player.world && !entity.isDead && player.getDistanceSq(entity) <= VehicleWand.RANGE * VehicleWand.RANGE
                                && !(entity instanceof EntityNPCInterface) && adapter != null && adapter.valid(entity)) {
                                preview = entity.writeToNBT(new NBTTagCompound());
                                preview.removeTag("Passengers"); preview.removeTag("UUIDMost"); preview.removeTag("UUIDLeast");
                                preview.removeTag("Pos"); preview.removeTag("Motion");
                                preview.setString("CarPreviewType", String.valueOf(EntityList.getKey(entity)));
                            } else result = VehicleResult.fail("ENTITY_NOT_FOUND");
                        }
                        output.addProperty("entity", request.vehicle.toString()); break;
                    }
                    case BOARD: {
                        if (input.has("driving") && (!input.get("driving").isJsonPrimitive() || !input.getAsJsonPrimitive("driving").isBoolean()))
                            throw new IllegalArgumentException("driving");
                        Entity npc = nearby(player, request.npc, VehicleWand.RANGE), vehicle = root(nearby(player, request.vehicle, VehicleWand.RANGE));
                        if (vehicle == null || vehicle.world != player.world || vehicle.isDead || player.getDistanceSq(vehicle) > VehicleWand.RANGE * VehicleWand.RANGE) result = VehicleResult.fail("ENTITY_NOT_FOUND");
                        else result = npc instanceof EntityNPCInterface ? VehicleAPI.enter((EntityNPCInterface)npc, vehicle, "", input.has("driving") && input.get("driving").getAsBoolean())
                            : VehicleResult.fail("NPC_NOT_FOUND");
                        break;
                    }
                    case DELETE: {
                        if (!input.has("vehicles") || !input.get("vehicles").isJsonArray()) throw new IllegalArgumentException("vehicles");
                        JsonArray ids = input.getAsJsonArray("vehicles");
                        if (ids.size() == 0 || ids.size() > 128) throw new IllegalArgumentException("vehicles");
                        List<Entity> vehicles = new ArrayList<>(); Set<UUID> unique = new HashSet<>();
                        for (JsonElement id : ids) {
                            if (!id.isJsonPrimitive() || !id.getAsJsonPrimitive().isString()) throw new IllegalArgumentException("vehicle UUID");
                            Entity candidate = nearby(player, UUID.fromString(id.getAsString()), VehicleWand.RANGE);
                            // Reject the entire batch before side effects; never normalize an NPC into its mount.
                            if (candidate instanceof EntityNPCInterface) throw new IllegalArgumentException("NPC deletion forbidden");
                            Entity vehicle = root(candidate); VehicleAdapter adapter = VehicleRegistry.find(vehicle);
                            if (vehicle == null || vehicle instanceof EntityNPCInterface || vehicle.world != player.world || vehicle.isDead
                                || player.getDistanceSq(vehicle) > VehicleWand.RANGE * VehicleWand.RANGE || adapter == null || !adapter.valid(vehicle)
                                || !unique.add(vehicle.getUniqueID())) throw new IllegalArgumentException("not a loaded supported vehicle");
                            vehicles.add(vehicle);
                        }
                        for (Entity vehicle : vehicles) {
                            VehicleWand.forgetVehicle(vehicle.getUniqueID()); VehicleCore.INSTANCE.remove(vehicle); vehicle.setDead();
                        }
                        output.addProperty("deleted", vehicles.size()); break;
                    }
                    case EXIT: case UNBIND: {
                        Entity npc = nearby(player, request.npc, VehicleWand.RANGE);
                        result = npc instanceof EntityNPCInterface ? request.operation == Operation.EXIT ? VehicleAPI.exit((EntityNPCInterface)npc) : VehicleAPI.unbind((EntityNPCInterface)npc)
                            : VehicleResult.fail("NPC_NOT_FOUND"); break;
                    }
                    default: result = VehicleResult.fail("INVALID_OPERATION");
                }
                if (request.operation != Operation.PREVIEW) output.add("entries", scan(player));
            }
        } catch (IllegalArgumentException | IllegalStateException | ArithmeticException invalid) { result = VehicleResult.fail("INVALID_ARGUMENT");
        } catch (RuntimeException failure) {
            CNPCCar.LOGGER.warn("Car request {} failed for {}", request.operation, player.getUniqueID(), failure);
            result = VehicleResult.fail("ADAPTER_ERROR");
        }
        if (!result.success() && (request.operation == Operation.BOARD || request.operation == Operation.EXIT || request.operation == Operation.UNBIND))
            CNPCCar.LOGGER.warn("Car passenger request rejected operation={} reason={} player={} npc={} vehicle={}",
                request.operation, result.code(), player.getUniqueID(), request.npc, request.vehicle);
        reply(player, request, result.code(), output, preview);
    }
    private static JsonObject configuration(EntityNPCInterface npc) {
        JsonObject out = new JsonObject(), profiles = new JsonObject();
        VehicleCore.data(npc).profiles.forEach((category, config) -> profiles.add(category.name(), config.write()));
        out.add("profiles", profiles); out.addProperty("revision", VehicleCore.data(npc).revision);
        VehicleCore.Context context = VehicleCore.INSTANCE.riding(npc);
        out.addProperty("hasGun", bincnpc.gun.common.combat.CombatService.usableGun(new bincnpc.gun.common.combat.CombatContext(npc)));
        if (context != null) {
            out.addProperty("category", context.description.category().name()); out.addProperty("vehicle", context.vehicle.getUniqueID().toString());
            out.add("description", SafeJson.GSON.toJsonTree(context.adapter.describe(context.vehicle)));
        }
        return out;
    }
    private static JsonArray scan(EntityPlayerMP player) {
        JsonArray result = new JsonArray(); Set<UUID> included = new HashSet<>();
        for (Entity candidate : player.world.getEntitiesWithinAABBExcludingEntity(player, player.getEntityBoundingBox().grow(VehicleWand.RANGE))) {
            if (!(candidate instanceof EntityNPCInterface) && VehicleRegistry.find(candidate) == null) continue;
            Entity entity = candidate instanceof EntityNPCInterface ? candidate : root(candidate);
            if (entity == null || result.size() >= 128 || !entity.isEntityAlive() || entity.isDead || entity.world != player.world
                || player.getDistanceSq(entity) > VehicleWand.RANGE * VehicleWand.RANGE || !included.add(entity.getUniqueID())) continue;
            VehicleAdapter adapter = VehicleRegistry.find(entity);
            if (!(entity instanceof EntityNPCInterface) && (adapter == null || !adapter.valid(entity))) continue;
            JsonObject item = new JsonObject(); item.addProperty("uuid", entity.getUniqueID().toString()); item.addProperty("id", entity.getEntityId());
            item.addProperty("npc", entity instanceof EntityNPCInterface); item.add("name", new JsonParser().parse(ITextComponent.Serializer.componentToJson(entity.getDisplayName())));
            item.addProperty("type", String.valueOf(EntityList.getKey(entity))); item.addProperty("distance", player.getDistance(entity));
            if (entity instanceof EntityNPCInterface) {
                EntityNPCInterface npc = (EntityNPCInterface)entity; Entity ride = VehicleAPI.vehicle(npc);
                item.addProperty("riding", ride != null); item.addProperty("mounted", npc.getRidingEntity() != null);
                item.addProperty("managed", ride != null && VehicleCore.managed(npc, ride));
            }
            if (!(entity instanceof EntityNPCInterface) && adapter != null) item.addProperty("category", adapter.describe(entity).category().name());
            result.add(item);
        }
        return result;
    }
    private static void reply(EntityPlayerMP player, Request request, String code, JsonObject output, NBTTagCompound preview) {
        CHANNEL.sendTo(new Response(request.page, request.sequence, code, output.toString(), preview), player);
    }
    private static void denied(EntityPlayerMP player, Request request, String code) {
        CNPCCar.LOGGER.warn("Car editor rejected operation={} reason={} player={} npc={} page={}", request.operation, code, player.getUniqueID(), request.npc, request.page);
        reply(player, request, code, new JsonObject(), null);
    }
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent event) { SESSIONS.remove(event.player.getUniqueID()); RATES.remove(event.player.getUniqueID()); }
    @SubscribeEvent public static void dimension(PlayerEvent.PlayerChangedDimensionEvent event) { SESSIONS.remove(event.player.getUniqueID()); }
    @SubscribeEvent public static void unload(WorldEvent.Unload event) {
        if (!event.getWorld().isRemote && event.getWorld().provider.getDimension() == 0) stopped();
    }
    /** Also callable from FMLServerStoppedEvent; lifecycle events are not Forge-bus events in 1.12. */
    public static void stopped() { SESSIONS.clear(); RATES.clear(); }
}
