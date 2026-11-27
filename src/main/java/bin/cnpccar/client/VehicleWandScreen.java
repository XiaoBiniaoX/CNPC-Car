package bin.cnpccar.client;

import bin.cnpccar.CNPCCar;
import bin.cnpccar.network.VehicleNetwork;
import bin.cnpccar.network.VehicleNetwork.*;
import bincnpc.gun.common.api.SafeJson;
import com.google.gson.*;
import java.util.*;
import net.minecraft.client.gui.*;
import net.minecraft.client.renderer.*;
import net.minecraft.client.resources.I18n;
import net.minecraft.entity.*;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.text.ITextComponent;
import noppes.npcs.client.gui.util.*;
import noppes.npcs.entity.EntityNPCInterface;
import org.lwjgl.opengl.GL11;

/** CNPC's native GUI and widgets; never sends CNPC NPC delete/reset/freeze packets. */
final class VehicleWandScreen extends GuiNPCInterface implements ICustomScrollListener {
    private static final class Entry {
        final UUID uuid; final boolean npc, riding, mounted, managed; final String name, type; final float distance; final int id;
        Entry(JsonObject row) {
            uuid = UUID.fromString(row.get("uuid").getAsString()); npc = row.get("npc").getAsBoolean();
            ITextComponent text = ITextComponent.Serializer.jsonToComponent(row.get("name").toString()); name = text == null ? "" : text.getUnformattedText();
            type = row.get("type").getAsString(); distance = row.get("distance").getAsFloat(); id = row.get("id").getAsInt();
            riding = row.has("riding") && row.get("riding").getAsBoolean(); mounted = row.has("mounted") && row.get("mounted").getAsBoolean();
            managed = row.has("managed") && row.get("managed").getAsBoolean();
        }
    }
    final UUID page = UUID.randomUUID();
    private final Map<String, Entry> entries = new LinkedHashMap<>();
    private VehicleWandScroll list;
    private String search = "", status = "";
    private Entity preview;
    private UUID previewId;
    private int sequence, previewRequest, lastListResponse, pendingRequest, lastStatusResponse;
    private long nextRefresh, previewDue;
    private final long opened = System.nanoTime();
    private boolean requested, closed, pending, previewQueued, sessionReady;
    VehicleWandScreen() { xSize = 420; ySize = 222; closeOnEsc = true; setBackground("menubg.png"); }
    private int send(Operation op, UUID npc, UUID vehicle, JsonObject data) {
        int next = ++sequence;
        if (op != Operation.PREVIEW && op != Operation.CLOSE) pendingRequest = next;
        VehicleNetwork.CHANNEL.sendToServer(new Request(page, next, op, npc, vehicle, data.toString())); return next;
    }
    @Override public void initGui() {
        super.initGui(); GuiNpcTextField.unfocus();
        addLabel(new GuiNpcLabel(0, "cnpccar.gui.wand", guiLeft + 8, guiTop + 8));
        addLabel(new GuiNpcLabel(1, "cnpcplus.wand.selectionHelp", guiLeft + 8, guiTop + 205));
        GuiNpcTextField input = new GuiNpcTextField(0, this, guiLeft + 124, guiTop + 6, 200, 20, search);
        input.setMaxStringLength(256); addTextField(input);
        if (list == null) list = new VehicleWandScroll(this);
        list.setSize(200, 170); list.guiLeft = guiLeft + 124; list.guiTop = guiTop + 30; addScroll(list);
        addButton(new GuiNpcButton(0, guiLeft + 330, guiTop + 6, 82, 20, "cnpccar.gui.board"));
        addButton(new GuiNpcButton(1, guiLeft + 330, guiTop + 30, 82, 20, "cnpccar.gui.deleteVehicles"));
        addButton(new GuiNpcButton(2, guiLeft + 330, guiTop + 54, 82, 20, "cnpccar.gui.exit"));
        addButton(new GuiNpcButton(3, guiLeft + 330, guiTop + 78, 82, 20, "cnpccar.gui.unbind"));
        addButton(new GuiNpcButton(6, guiLeft + 330, guiTop + 110, 82, 20, "cnpccar.gui.refresh"));
        filter();
        if (!requested) { requested = true; pending = true; send(Operation.OPEN_WAND, VehicleNetwork.NONE, VehicleNetwork.NONE, new JsonObject()); }
    }
    private List<Entry> selected() {
        List<Entry> result = new ArrayList<>();
        if (list != null) for (Map.Entry<String, Entry> row : entries.entrySet()) if (list.getSelectedList().contains(row.getKey())) result.add(row.getValue());
        return result;
    }
    private boolean matches(String label) {
        String text = label.toLowerCase(Locale.ROOT);
        for (String token : search.toLowerCase(Locale.ROOT).trim().split("\\s+")) if (!text.contains(token)) return false;
        return true;
    }
    private void filter() {
        if (list == null) return;
        Set<UUID> ids = new HashSet<>(); for (Entry entry : selected()) ids.add(entry.uuid);
        rebuildList(ids);
    }
    private void rebuildList(Set<UUID> selected) {
        List<String> rows = new ArrayList<>(); HashSet<String> checked = new HashSet<>();
        for (Map.Entry<String, Entry> row : entries.entrySet()) if (matches(row.getKey())) {
            rows.add(row.getKey()); if (selected.contains(row.getValue().uuid)) checked.add(row.getKey());
        }
        list.setUnsortedList(rows); list.setSelectedList(checked); list.cancelDrag(); selectionChanged();
    }
    void selectionChanged() {
        List<Entry> selected = selected(); Entry npc = null; int npcs = 0;
        for (Entry entry : selected) if (entry.npc) { npc = entry; npcs++; }
        if (npcs != 1) npc = null;
        if (getButton(0) != null) {
            getButton(0).setDisplayText(npc != null && npc.riding ? "cnpccar.gui.exit" : "cnpccar.gui.board");
            getButton(0).setEnabled(!pending && npc != null && (npc.riding || !npc.mounted && selected.size() == 2));
            getButton(1).setEnabled(!pending && !selected.isEmpty() && npcs == 0);
            getButton(2).setEnabled(!pending && npc != null && npc.riding); getButton(3).setEnabled(!pending && npc != null && npc.managed);
            getButton(6).setEnabled(!pending);
        }
        Entry focused = list == null ? null : entries.get(list.getSelected());
        UUID id = selected.isEmpty() ? null : focused != null && selected.contains(focused) ? focused.uuid : selected.get(selected.size() - 1).uuid;
        if (Objects.equals(id, previewId)) return;
        previewId = id; preview = null; previewQueued = id != null; previewDue = System.nanoTime() + 250_000_000L;
    }
    void receive(Response packet) {
        if (closed) return;
        JsonObject data = SafeJson.persistedObject(packet.json());
        if (packet.sequence() == pendingRequest) { pending = false; sessionReady = packet.code().equals("SUCCESS"); }
        if (packet.sequence() == previewRequest && data.has("entity") && Objects.equals(previewId, UUID.fromString(data.get("entity").getAsString()))) {
            preview = null;
            if (packet.preview() != null) {
                NBTTagCompound snapshot = packet.preview().copy();
                try {
                    boolean npc = snapshot.hasKey("CNPCPlusPreviewType", 8);
                    String type = snapshot.getString(npc ? "CNPCPlusPreviewType" : "CarPreviewType");
                    Entry listed = null; for (Entry row : entries.values()) if (row.uuid.equals(previewId) && row.npc == npc && row.type.equals(type)) { listed = row; break; }
                    if (listed != null && mc.world != null) {
                        Class<? extends Entity> entityClass = EntityList.getClass(new ResourceLocation(type));
                        if (entityClass != null && EntityNPCInterface.class.isAssignableFrom(entityClass) == npc) {
                            Entity copy = EntityList.createEntityByIDFromName(new ResourceLocation(type), mc.world);
                            if (copy instanceof EntityNPCInterface) ((EntityNPCInterface)copy).readSpawnData(snapshot);
                            else if (copy != null) copy.readFromNBT(snapshot);
                            if (copy != null) { copy.setPosition(0, 0, 0); preview = copy; }
                        }
                    }
                } catch (RuntimeException failure) { CNPCCar.LOGGER.warn("Car preview unavailable", failure); status = I18n.format("cnpccar.gui.previewUnavailable"); }
            }
        }
        if (data.has("entries") && packet.sequence() == pendingRequest && packet.sequence() > lastListResponse) {
            lastListResponse = packet.sequence(); Set<UUID> checked = new HashSet<>();
            for (Entry row : selected()) checked.add(row.uuid); entries.clear();
            for (JsonElement value : data.getAsJsonArray("entries")) {
                Entry row = new Entry(value.getAsJsonObject());
                String label = I18n.format(row.npc ? "cnpccar.gui.npcPrefix" : "cnpccar.gui.vehiclePrefix") + row.name + " #" + row.id
                    + " " + String.format(Locale.ROOT, "%.1fm", row.distance) + " " + row.type;
                entries.put(label, row);
            }
            rebuildList(checked);
        }
        if (packet.sequence() < lastStatusResponse) { selectionChanged(); return; }
        lastStatusResponse = packet.sequence();
        if (!packet.code().equals("SUCCESS")) status = I18n.format("cnpccar.result." + packet.code().toLowerCase(Locale.ROOT));
        else if (data.has("deleted")) status = I18n.format("cnpccar.gui.deleted", data.get("deleted").getAsInt());
        else if (!data.has("entity")) status = I18n.format("cnpccar.result.success");
        selectionChanged();
    }
    @Override public void buttonEvent(GuiButton button) {
        if (pending) return; List<Entry> selected = selected(); Entry npc = null; int npcs = 0;
        for (Entry row : selected) if (row.npc) { npcs++; npc = row; }
        switch (button.id) {
            case 0:
                if (npcs != 1) return;
                if (npc.riding) { pending = true; send(Operation.EXIT, npc.uuid, VehicleNetwork.NONE, new JsonObject()); }
                else if (!npc.mounted && selected.size() == 2) for (Entry row : selected) if (!row.npc) { pending = true; send(Operation.BOARD, npc.uuid, row.uuid, new JsonObject()); break; }
                break;
            case 1:
                if (selected.isEmpty() || npcs != 0) return;
                JsonArray ids = new JsonArray(); for (Entry row : selected) ids.add(row.uuid.toString());
                list.cancelDrag(); GuiNpcTextField.unfocus();
                setSubGui(new SubGuiInterface() {
                    { xSize = 300; ySize = 110; setBackground("menubg.png"); }
                    @Override public void initGui() {
                        super.initGui(); addLabel(new GuiNpcLabel(0, I18n.format("cnpccar.gui.confirmDelete", ids.size()), guiLeft + 12, guiTop + 25));
                        addButton(new GuiNpcButton(0, guiLeft + 20, guiTop + 65, 120, 20, "gui.yes"));
                        addButton(new GuiNpcButton(1, guiLeft + 160, guiTop + 65, 120, 20, "gui.no"));
                    }
                    @Override public void buttonEvent(GuiButton choice) {
                        close();
                        if (choice.id == 0 && !closed) { pending = true; JsonObject input = new JsonObject(); input.add("vehicles", ids); send(Operation.DELETE, VehicleNetwork.NONE, VehicleNetwork.NONE, input); }
                        selectionChanged();
                    }
                });
                break;
            case 2: case 3:
                if (npcs != 1 || (button.id == 2 ? !npc.riding : !npc.managed)) return;
                pending = true; send(button.id == 2 ? Operation.EXIT : Operation.UNBIND, npc.uuid, VehicleNetwork.NONE, new JsonObject()); break;
            case 6:
                pending = true; previewId = null; preview = null;
                send(sessionReady ? Operation.REFRESH : Operation.OPEN_WAND, VehicleNetwork.NONE, VehicleNetwork.NONE, new JsonObject()); break;
            default: break;
        }
        selectionChanged();
    }
    @Override public void updateScreen() {
        super.updateScreen(); if (closed || hasSubGui() || mc.world == null) return;
        String value = getTextField(0).getText(); if (!search.equals(value)) { search = value; filter(); }
        if (!pending && previewQueued && System.nanoTime() >= previewDue) { previewQueued = false; previewRequest = send(Operation.PREVIEW, VehicleNetwork.NONE, previewId, new JsonObject()); }
        if (!pending && sessionReady && mc.world.getTotalWorldTime() >= nextRefresh) {
            nextRefresh = mc.world.getTotalWorldTime() + 20; pending = true; send(Operation.REFRESH, VehicleNetwork.NONE, VehicleNetwork.NONE, new JsonObject()); selectionChanged();
        }
    }
    @Override public void mouseClicked(int x, int y, int button) {
        if (!hasSubGui() && list != null && list.pointerDown(x, y, button)) { GuiNpcTextField.unfocus(); getTextField(0).setFocused(false); return; }
        super.mouseClicked(x, y, button);
    }
    @Override protected void mouseClickMove(int x, int y, int button, long elapsed) {
        if (!hasSubGui() && list != null && list.pointerDrag(x, y, button)) return; super.mouseClickMove(x, y, button, elapsed);
    }
    @Override public void mouseReleased(int x, int y, int button) {
        if (list != null && list.pointerUp(button)) return; super.mouseReleased(x, y, button);
    }
    @Override public void scrollClicked(int x, int y, int button, GuiCustomScroll scroll) { selectionChanged(); }
    @Override public void scrollDoubleClicked(String selected, GuiCustomScroll scroll) { }
    @Override public void drawScreen(int x, int y, float partial) {
        super.drawScreen(x, y, partial); if (hasSubGui()) return;
        if (preview != null) {
            ScaledResolution scaled = new ScaledResolution(mc); int factor = scaled.getScaleFactor();
            GL11.glPushAttrib(GL11.GL_SCISSOR_BIT); GL11.glEnable(GL11.GL_SCISSOR_TEST);
            GL11.glScissor((guiLeft + 4) * factor, mc.displayHeight - (guiTop + 200) * factor, 116 * factor, 174 * factor);
            GlStateManager.pushMatrix();
            try {
                float rotation = (float)((System.nanoTime() - opened) / 1_000_000_000.0 * 12 % 360);
                if (preview instanceof EntityNPCInterface) drawNpc((EntityNPCInterface)preview, 62, 182, 1.7F, (int)rotation);
                else {
                    net.minecraft.util.math.AxisAlignedBB bounds = preview.getEntityBoundingBox();
                    double size = Math.max(bounds.maxX - bounds.minX, bounds.maxZ - bounds.minZ);
                    float scale = (float)Math.min(90 / Math.max(1, size), 120 / Math.max(1, bounds.maxY - bounds.minY));
                    GlStateManager.translate(guiLeft + 62, guiTop + 145, 100); GlStateManager.scale(scale, -scale, scale);
                    GlStateManager.rotate(15, 1, 0, 0); GlStateManager.rotate(rotation, 0, 1, 0);
                    GlStateManager.enableColorMaterial(); RenderHelper.enableStandardItemLighting();
                    mc.getRenderManager().setRenderShadow(false); mc.getRenderManager().renderEntity(preview, 0, 0, 0, 0, partial, false);
                }
            } catch (RuntimeException failure) { preview = null; status = I18n.format("cnpccar.gui.previewUnavailable"); CNPCCar.LOGGER.warn("Car preview render unavailable", failure); }
            finally {
                mc.getRenderManager().setRenderShadow(true); GlStateManager.popMatrix(); RenderHelper.disableStandardItemLighting();
                GlStateManager.disableRescaleNormal(); GlStateManager.setActiveTexture(OpenGlHelper.lightmapTexUnit); GlStateManager.disableTexture2D();
                GlStateManager.setActiveTexture(OpenGlHelper.defaultTexUnit); GlStateManager.enableTexture2D(); GlStateManager.color(1, 1, 1, 1); GL11.glPopAttrib();
            }
        }
        if (!status.isEmpty()) fontRenderer.drawString(fontRenderer.trimStringToWidth(status, 110), guiLeft + 8, guiTop + 190, 0x404040);
    }
    /** The page has no native CNPC editor save packet; mutations use VehicleNetwork only. */
    @Override public void save() { }
    @Override public void onGuiClosed() {
        if (closed) return; closed = true; GuiNpcTextField.unfocus(); preview = null; previewId = null; entries.clear();
        if (list != null) list.cancelDrag();
        if (mc.getConnection() != null)
            VehicleNetwork.CHANNEL.sendToServer(new Request(page, ++sequence, Operation.CLOSE, VehicleNetwork.NONE, VehicleNetwork.NONE, "{}"));
        super.onGuiClosed();
    }
}
