package bin.cnpccar.client;

import bin.cnpccar.CNPCCar;
import bin.cnpccar.network.VehicleNetwork;
import bin.cnpccar.network.VehicleNetwork.*;
import bincnpc.gun.common.api.SafeJson;
import com.google.gson.*;
import com.mojang.blaze3d.platform.Lighting;
import com.mojang.math.Axis;
import java.util.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import noppes.npcs.client.gui.util.GuiNPCInterface;
import noppes.npcs.entity.EntityNPCInterface;
import noppes.npcs.shared.client.gui.components.*;
import noppes.npcs.shared.client.gui.listeners.ICustomScrollListener;
import top.cnpcplus.text.client.PlayerTextPreview;
import top.cnpcplus.wand.WandTools;

/** CNPCplus wand layout adapted to Car operations; no native NPC delete/reset/freeze packets. */
final class VehicleWandScreen extends GuiNPCInterface implements ICustomScrollListener {
    private record Entry(UUID uuid, boolean npc, String name, String type, float distance, int id, boolean riding, boolean mounted, boolean managed) {}
    final UUID page = UUID.randomUUID();
    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private VehicleWandScroll list;
    private String search = "", status = "";
    private Entity preview;
    private UUID previewId;
    private int sequence, previewRequest, lastListResponse, pendingRequest;
    private int lastStatusResponse;
    private long nextRefresh;
    private final long opened = System.nanoTime();
    private boolean requested, closed, pending;
    VehicleWandScreen() { imageWidth = 420; imageHeight = 222; setBackground("menubg.png"); }
    private int send(Operation op, UUID npc, UUID vehicle, JsonObject data) {
        int next = ++sequence;
        if (op != Operation.PREVIEW && op != Operation.CLOSE) pendingRequest = next;
        VehicleNetwork.CHANNEL.sendToServer(new Request(page, next, op, npc, vehicle, data.toString())); return next;
    }
    @Override public void init() {
        super.init(); GuiTextFieldNop.unfocus(); setFocused(null); setDragging(false);
        wrapper.npcbuttons.clear(); wrapper.labels.clear(); wrapper.scrolls.clear(); wrapper.textfields.clear();
        addLabel(new GuiLabel(0, "cnpccar.gui.wand", guiLeft + 8, guiTop + 8));
        addLabel(new GuiLabel(1, "cnpcplus.wand.selectionHelp", guiLeft + 8, guiTop + 205));
        addTextField(new GuiTextFieldNop(0, this, guiLeft + 124, guiTop + 6, 200, 20, search));
        addWidget(getTextField(0)); getTextField(0).setResponder(value -> { search = value; filter(); });
        if (list == null) list = new VehicleWandScroll(this);
        list.setSize(200, 170); list.guiLeft = guiLeft + 124; list.guiTop = guiTop + 30; addScroll(list);
        addButton(new GuiButtonNop(this, 0, guiLeft + 330, guiTop + 6, 82, 20, "cnpccar.gui.board"));
        addButton(new GuiButtonNop(this, 1, guiLeft + 330, guiTop + 30, 82, 20, "cnpccar.gui.deleteVehicles"));
        addButton(new GuiButtonNop(this, 2, guiLeft + 330, guiTop + 54, 82, 20, "cnpccar.gui.exit"));
        addButton(new GuiButtonNop(this, 3, guiLeft + 330, guiTop + 78, 82, 20, "cnpccar.gui.unbind"));
        addButton(new GuiButtonNop(this, 6, guiLeft + 330, guiTop + 110, 82, 20, "cnpccar.gui.refresh"));
        filter();
        if (!requested) { requested = true; pending = true; send(Operation.OPEN_WAND, VehicleNetwork.NONE, VehicleNetwork.NONE, new JsonObject()); }
    }
    private List<Entry> selected() { return list == null ? List.of() : list.getSelectedList().stream().map(entries::get).filter(Objects::nonNull).toList(); }
    private void filter() {
        if (list == null) return;
        Set<UUID> selected = new HashSet<>(); selected().forEach(entry -> selected.add(entry.uuid));
        list.setList(new ArrayList<>(entries.keySet().stream().filter(label -> WandTools.matches(search, label)).toList()));
        list.setSelectedList(entries.entrySet().stream().filter(entry -> selected.contains(entry.getValue().uuid) && WandTools.matches(search, entry.getKey())).map(Map.Entry::getKey).toList());
        list.cancelDrag(); selectionChanged();
    }
    void selectionChanged() {
        var selected = selected(); long npcs = selected.stream().filter(Entry::npc).count();
        Entry npc = npcs == 1 ? selected.stream().filter(Entry::npc).findFirst().orElseThrow() : null;
        if (getButton(0) != null) {
            getButton(0).setDisplayText(npc != null && npc.riding ? "cnpccar.gui.exit" : "cnpccar.gui.board");
            getButton(0).setEnabled(!pending && npc != null && (npc.riding || !npc.mounted && selected.size() == 2));
        }
        if (getButton(1) != null) getButton(1).setEnabled(!pending && !selected.isEmpty() && npcs == 0);
        if (getButton(2) != null) getButton(2).setEnabled(!pending && npc != null && npc.riding);
        if (getButton(3) != null) getButton(3).setEnabled(!pending && npc != null && npc.managed);
        UUID id = selected.isEmpty() ? null : selected.get(selected.size() - 1).uuid;
        if (Objects.equals(id, previewId)) return;
        previewId = id; preview = null;
        if (id != null) previewRequest = send(Operation.PREVIEW, VehicleNetwork.NONE, id, new JsonObject());
    }
    void receive(Response packet) {
        if (closed) return;
        JsonObject data = SafeJson.persistedObject(packet.json());
        if (packet.sequence() == previewRequest && data.has("entity") && Objects.equals(previewId, UUID.fromString(data.get("entity").getAsString()))) {
            preview = null;
            if (packet.preview() != null) {
                CompoundTag snapshot = packet.preview().copy();
                try {
                    if (snapshot.contains("CNPCPlusPreviewType")) preview = PlayerTextPreview.npc(snapshot);
                    else {
                        EntityType<?> type = EntityType.byString(snapshot.getString("CarPreviewType")).orElse(null);
                        String namespace = type == null ? "" : net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(type).getNamespace();
                        // Never instantiate arbitrary server-listed non-vehicle entities for preview.
                        boolean listed = entries.values().stream().anyMatch(entry -> entry.uuid.equals(previewId) && !entry.npc
                            && entry.type.equals(snapshot.getString("CarPreviewType")));
                        if (listed && (namespace.equals("superbwarfare") || namespace.equals("ywzj_vehicle")
                            || net.minecraftforge.fml.ModList.get().isLoaded(namespace))) {
                            Entity copy = type.create(minecraft.level);
                            if (copy != null && !(copy instanceof EntityNPCInterface)) { copy.load(snapshot); copy.setPos(0, 0, 0); preview = copy; }
                        }
                    }
                } catch (RuntimeException failure) { CNPCCar.LOGGER.warn("Car preview unavailable", failure); status = Component.translatable("cnpccar.gui.previewUnavailable").getString(); }
            }
        }
        if (data.has("entries") && packet.sequence() == pendingRequest && packet.sequence() > lastListResponse) {
            lastListResponse = packet.sequence(); pending = false;
            Set<UUID> selected = new HashSet<>(); selected().forEach(entry -> selected.add(entry.uuid)); entries.clear();
            for (JsonElement value : data.getAsJsonArray("entries")) {
                JsonObject row = value.getAsJsonObject();
                Entry entry = new Entry(UUID.fromString(row.get("uuid").getAsString()), row.get("npc").getAsBoolean(), Component.Serializer.fromJson(row.get("name").toString()).getString(),
                    row.get("type").getAsString(), row.get("distance").getAsFloat(), row.get("id").getAsInt(),
                    row.has("riding") && row.get("riding").getAsBoolean(), row.has("mounted") && row.get("mounted").getAsBoolean(),
                    row.has("managed") && row.get("managed").getAsBoolean());
                String label = Component.translatable(entry.npc ? "cnpccar.gui.npcPrefix" : "cnpccar.gui.vehiclePrefix").getString()
                    + entry.name + " #" + entry.id + " " + String.format(Locale.ROOT, "%.1fm", entry.distance) + " " + entry.type;
                entries.put(label, entry);
            }
            list.setList(new ArrayList<>(entries.keySet().stream().filter(label -> WandTools.matches(search, label)).toList()));
            list.setSelectedList(entries.entrySet().stream().filter(entry -> selected.contains(entry.getValue().uuid) && WandTools.matches(search, entry.getKey())).map(Map.Entry::getKey).toList());
            list.cancelDrag(); selectionChanged();
        }
        if (packet.sequence() == pendingRequest) pending = false;
        if (packet.sequence() < lastStatusResponse) { selectionChanged(); return; }
        lastStatusResponse = packet.sequence();
        if (!packet.code().equals("SUCCESS")) {
            status = Component.translatable("cnpccar.result." + packet.code().toLowerCase(Locale.ROOT)).getString();
        } else if (data.has("deleted")) status = Component.translatable("cnpccar.gui.deleted", data.get("deleted").getAsInt()).getString();
        else if (!data.has("entity")) status = Component.translatable("cnpccar.result.success").getString();
        selectionChanged();
    }
    @Override public void buttonEvent(GuiButtonNop button) {
        var selected = selected();
        switch (button.id) {
            case 0 -> {
                if (pending || selected.stream().filter(Entry::npc).count() != 1) return;
                Entry npc = selected.stream().filter(Entry::npc).findFirst().orElseThrow();
                if (npc.riding) { pending = true; send(Operation.EXIT, npc.uuid, VehicleNetwork.NONE, new JsonObject()); }
                else if (!npc.mounted && selected.size() == 2) {
                    Entry vehicle = selected.stream().filter(entry -> !entry.npc).findFirst().orElseThrow();
                    pending = true; send(Operation.BOARD, npc.uuid, vehicle.uuid, new JsonObject());
                }
            }
            case 1 -> {
                if (pending || selected.isEmpty() || selected.stream().anyMatch(Entry::npc)) return;
                JsonArray ids = new JsonArray(); selected.forEach(entry -> ids.add(entry.uuid.toString()));
                setSubGui(new ConfirmScreen(yes -> {
                    wrapper.subgui = null;
                    if (yes) { pending = true; JsonObject input = new JsonObject(); input.add("vehicles", ids); send(Operation.DELETE, VehicleNetwork.NONE, VehicleNetwork.NONE, input); }
                    selectionChanged();
                }, Component.translatable("cnpccar.gui.deleteVehicles"), Component.translatable("cnpccar.gui.confirmDelete", ids.size())));
            }
            case 2, 3 -> {
                if (pending || selected.stream().filter(Entry::npc).count() != 1) return;
                Entry npc = selected.stream().filter(Entry::npc).findFirst().orElseThrow();
                if (button.id == 2 ? !npc.riding : !npc.managed) return;
                pending = true; send(button.id == 2 ? Operation.EXIT : Operation.UNBIND, npc.uuid, VehicleNetwork.NONE, new JsonObject());
            }
            case 6 -> { if (!pending) { pending = true; previewId = null; preview = null; send(Operation.REFRESH, VehicleNetwork.NONE, VehicleNetwork.NONE, new JsonObject()); } }
            default -> { }
        }
        selectionChanged();
    }
    @Override public void tick() {
        super.tick();
        if (!pending && minecraft.level != null && minecraft.level.getGameTime() >= nextRefresh && !hasSubGui()) {
            nextRefresh = minecraft.level.getGameTime() + 20; pending = true; send(Operation.REFRESH, VehicleNetwork.NONE, VehicleNetwork.NONE, new JsonObject());
        }
    }
    @Override public boolean mouseClicked(double x, double y, int b) {
        if (hasSubGui()) return wrapper.mouseClicked(x, y, b);
        if (list != null && list.pointerDown(x, y, b)) { GuiTextFieldNop.unfocus(); getTextField(0).setFocused(false); setFocused(null); return true; }
        if (wrapper.mouseClicked(x, y, b)) { if (getTextField(0).isFocused()) { setFocused(getTextField(0)); setDragging(b == 0); } return true; }
        return super.mouseClicked(x, y, b);
    }
    @Override public boolean mouseDragged(double x, double y, int b, double dx, double dy) { return !hasSubGui() && list.pointerDrag(x, y, b) || super.mouseDragged(x, y, b, dx, dy); }
    @Override public boolean mouseReleased(double x, double y, int b) { return !hasSubGui() && list.pointerUp(b) || super.mouseReleased(x, y, b); }
    @Override public void scrollClicked(double x, double y, int b, GuiCustomScrollNop scroll) { selectionChanged(); }
    @Override public void scrollDoubleClicked(String selected, GuiCustomScrollNop scroll) { }
    @Override public void render(GuiGraphics g, int x, int y, float partial) {
        super.render(g, x, y, partial); if (hasSubGui()) return;
        if (preview != null) {
            g.enableScissor(guiLeft + 4, guiTop + 26, guiLeft + 120, guiTop + 200);
            try {
                float rotation = (float)((System.nanoTime() - opened) / 1_000_000_000.0 * 12 % 360);
                if (preview instanceof EntityNPCInterface npc) noppes.npcs.client.gui.custom.components.CustomGuiEntityDisplay.drawEntity(g, npc, 62, 182, 1.7F, (int)rotation, x, y, guiLeft, guiTop, false, false);
                else {
                    g.flush(); g.pose().pushPose();
                    try {
                        var bounds = preview.getBoundingBox(); float scale = (float)Math.min(90 / Math.max(1, Math.max(bounds.getXsize(), bounds.getZsize())), 120 / Math.max(1, bounds.getYsize()));
                        g.pose().translate(guiLeft + 62, guiTop + 145, 100); g.pose().scale(scale, -scale, scale);
                        g.pose().mulPose(Axis.XP.rotationDegrees(15)); g.pose().mulPose(Axis.YP.rotationDegrees(rotation));
                        Lighting.setupForEntityInInventory();
                        minecraft.getEntityRenderDispatcher().render(preview, 0, 0, 0, 0, 0, g.pose(), g.bufferSource(), 15728880); g.flush();
                    } finally { g.pose().popPose(); Lighting.setupFor3DItems(); }
                }
            } catch (RuntimeException failure) { preview = null; status = Component.translatable("cnpccar.gui.previewUnavailable").getString(); CNPCCar.LOGGER.warn("Car preview render unavailable", failure); }
            finally { g.disableScissor(); }
        }
        if (!status.isEmpty()) g.drawString(font, font.plainSubstrByWidth(status, 110), guiLeft + 8, guiTop + 190, 0x404040, false);
    }
    @Override public void removed() {
        if (closed) return; closed = true; GuiTextFieldNop.unfocus(); setFocused(null); setDragging(false);
        preview = null; previewId = null; entries.clear(); if (list != null) list.cancelDrag();
        VehicleNetwork.CHANNEL.sendToServer(new Request(page, ++sequence, Operation.CLOSE, VehicleNetwork.NONE, VehicleNetwork.NONE, "{}")); super.removed();
    }
}
