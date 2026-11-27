package bin.cnpccar.client;

import bin.cnpccar.api.VehicleAdapter.*;
import bin.cnpccar.config.VehicleConfig;
import bin.cnpccar.network.VehicleNetwork;
import bin.cnpccar.network.VehicleNetwork.*;
import bincnpc.gun.api.client.DrawerApi;
import bincnpc.gun.api.client.LeaveHandler;
import bincnpc.gun.client.gui.editor.*;
import bincnpc.gun.client.gui.legacy.GuiCompat.*;
import bincnpc.gun.common.api.SafeJson;
import bincnpc.gun.common.config.Parameter;
import com.google.gson.*;
import java.util.*;
import java.util.function.Consumer;

/** Real Gun work-area page. Gun owns all nested dialogs, input coordinates and departures. */
final class VehicleConfigScreen extends Screen implements LeaveHandler {
    final UUID page = UUID.randomUUID();
    private final UUID npc;
    private final DrawerApi.Context context;
    private final EditorDialogs.Host host;
    private EditorLayout.Box content;
    private String subtitle = "";
    private Category category = Category.CAR;
    private String section = "passenger";
    private JsonObject snapshot = new JsonObject(), draft;
    private Description description;
    private final Map<Category, JsonObject> drafts = new EnumMap<>(Category.class);
    private static final class View {
        final Category category; final String section, vehicle, station;
        View(Category category, String section, String vehicle, String station) {
            this.category = category; this.section = section; this.vehicle = vehicle; this.station = station;
        }
        @Override public boolean equals(Object value) {
            if (!(value instanceof View)) return false;
            View other = (View)value;
            return category == other.category && section.equals(other.section) && vehicle.equals(other.vehicle) && station.equals(other.station);
        }
        @Override public int hashCode() { return Objects.hash(category, section, vehicle, station); }
    }
    private static final class FormMemory {
        final int scroll; final Map<String, List<String>> invalid;
        FormMemory(int scroll, Map<String, List<String>> invalid) { this.scroll = scroll; this.invalid = invalid; }
    }
    private final Map<View, FormMemory> memories = new HashMap<>();
    private final Map<Category, String> stations = new EnumMap<>(Category.class);
    private View renderedView;
    private EditorForm form;
    private long revision, nextHeartbeat;
    private int sequence, lastResponse;
    private boolean sessionReady, opened, pending, closed, rebuildPending, savingToLeave;
    private Runnable leaveContinuation;
    private final Deque<Category> saveQueue = new ArrayDeque<>();
    private Operation operation;
    private Category savingCategory;
    private String status = "";

    VehicleConfigScreen(DrawerApi.Context context) {
        super(Component.translatable("cnpccar.gui.drawer"));
        this.context = context; npc = context.npcId();
        host = new EditorDialogs.Host() {
            @Override public void openDialog(Screen screen) { context.openDialog().accept(screen); }
            @Override public void closeDialog() { context.closeDialog().run(); }
        };
    }
    private static JsonObject copy(JsonObject value) { return SafeJson.copy(value).getAsJsonObject(); }
    private void send(Operation operation, JsonObject data) {
        pending = true; this.operation = operation;
        savingCategory = operation == Operation.SET ? Category.valueOf(data.get("category").getAsString()) : null;
        VehicleNetwork.CHANNEL.sendToServer(new Request(page, ++sequence, operation, npc, VehicleNetwork.NONE, data.toString()));
        if (form != null) form.locked(true);
        for (AbstractWidget child : children()) child.active = false;
    }
    @Override protected void init() {
        remember(); form = null;
        content = new EditorLayout.Box(0, 28, width, Math.max(0, height - 72));
        subtitle = actual() ? categoryTitle(category).getString() + " · " + description.id() : tr("needVehicle");
        draft = drafts.get(category);
        Station selected = actual() ? description.stations().stream().filter(s -> s.id().equals(stations.get(category))).findFirst().orElse(null) : null;
        if (selected == null) stations.remove(category);
        renderedView = new View(category, section, snapshot.has("vehicle") ? snapshot.get("vehicle").getAsString() : "", selected == null ? "" : selected.id());
        int refreshWidth = 62;
        EditorButton categoryButton = addRenderableWidget(new EditorButton(content.x(), content.y(), content.width() - refreshWidth - 6, 20,
            Component.translatable("cnpccar.gui.category", categoryTitle(category)), EditorButton.Kind.TOOL, () -> {
                if (!canSwitch()) return;
                List<EditorList.Row> rows = new ArrayList<>();
                for (Category value : Category.values()) rows.add(new EditorList.Row(value.name(), categoryTitle(value).getString(), "", true));
                EditorDialogs.chooseRows(host, Component.translatable("cnpccar.gui.categoryTitle"), rows, id -> { category = Category.valueOf(id); refreshForm(); });
            }));
        categoryButton.active = !pending;
        EditorButton refresh = addRenderableWidget(new EditorButton(content.right() - refreshWidth, content.y(), refreshWidth, 20,
            Component.translatable("cnpccar.gui.refresh"), EditorButton.Kind.REFRESH, () -> {
                if (!pending) send(sessionReady ? Operation.REFRESH : Operation.OPEN_CONFIG, new JsonObject());
            }));
        refresh.active = !pending;
        String[] sections = {"passenger", "combat", "ammo", "driver"};
        for (int i = 0; i < sections.length; i++) {
            String value = sections[i]; int x = content.x() + content.width() * i / 4;
            EditorButton tab = addRenderableWidget(new EditorButton(x, content.y() + 26, content.x() + content.width() * (i + 1) / 4 - x, 20,
                Component.translatable("cnpccar.gui." + value), EditorButton.Kind.SEGMENT,
                () -> { if (canSwitch() && !section.equals(value)) { section = value; refreshForm(); } }));
            tab.selected = section.equals(value); tab.active = !pending;
        }
        int offset = 50;
        if (section.equals("combat") && has(Capability.WEAPONS)) {
            List<EditorList.Row> rows = new ArrayList<>();
            rows.add(new EditorList.Row("", tr("categoryDefaults"), tr("defaultStationHint"), true));
            for (Station station : description.stations())
                rows.add(new EditorList.Row(station.id(), station.displayName().getUnformattedText(), station.weaponId() + " · " + station.id(), true));
            if (rows.size() <= 4) {
                for (int i = 0; i < rows.size(); i++) {
                    EditorList.Row row = rows.get(i); int x = content.x() + content.width() * i / rows.size();
                    EditorButton button = addRenderableWidget(new EditorButton(x, content.y() + offset, content.x() + content.width() * (i + 1) / rows.size() - x, 20,
                        Component.literal(row.title()), EditorButton.Kind.SEGMENT, () -> {
                            if (canSwitch()) { stations.put(category, row.id()); refreshForm(); }
                        }));
                    button.selected = renderedView.station.equals(row.id()); button.active = !pending;
                    button.setTooltip(Tooltip.create(Component.literal(row.title() + "\n" + row.subtitle())));
                }
            } else {
                EditorButton stationButton = addRenderableWidget(new EditorButton(content.x(), content.y() + offset, content.width(), 20,
                    Component.translatable("cnpccar.gui.stationChoice", selected == null ? tr("categoryDefaults") : selected.displayName().getUnformattedText(), description.stations().size()),
                    EditorButton.Kind.TOOL, () -> {
                        if (canSwitch()) EditorDialogs.chooseRows(host, Component.translatable("cnpccar.gui.stations", description.stations().size()), rows,
                            id -> { stations.put(category, id); refreshForm(); });
                    }));
                stationButton.active = !pending;
            }
            offset += 24;
        }
        if (draft != null) {
            form = addRenderableWidget(new EditorForm(font, new EditorLayout.Box(content.x(), content.y() + offset, content.width(), Math.max(0, content.height() - offset)),
                (title, options, chosen) -> EditorDialogs.choose(host, title, options, chosen)));
            JsonObject values = draft.getAsJsonObject("values");
            if (selected != null && section.equals("combat")) {
                JsonObject overrides = draft.getAsJsonObject("stations");
                JsonObject settings = overrides.has(selected.id()) ? overrides.getAsJsonObject(selected.id()) : new JsonObject();
                String id = selected.id();
                form.heading(selected.displayName().getUnformattedText() + " · " + id);
                form.heading(Component.translatable("cnpccar.gui.stationPermissions", tr(selected.driverAllowed() ? "allowed" : "denied"),
                    tr(selected.remoteAllowed() ? "allowed" : "denied"), String.join(", ", selected.seats())).getString());
                form.field(Parameter.bool("car.stationEnabled", true), settings.has("enabled") ? settings.get("enabled") : new JsonPrimitive(true),
                    value -> { settings.add("enabled", value); overrides.add(id, settings); });
                form.heading(tr("stationOverrideHint")); addFields(values, settings, id);
            } else {
                if (!actual()) form.heading(tr("needVehicle"));
                else if ((section.equals("combat") || section.equals("ammo")) && !has(Capability.WEAPONS)) form.heading(tr("noWeapons"));
                else if (section.equals("driver") && !has(Capability.DRIVER)) form.heading(tr("noDriver"));
                addFields(values, null, "");
            }
            FormMemory memory = memories.get(renderedView);
            if (memory != null) { form.scrollTo(memory.scroll); form.restoreInvalidText(memory.invalid); }
            form.locked(pending);
        }
        int half = (width - 6) / 2;
        addRenderableWidget(new EditorButton(0, height - 22, half, 20, Component.translatable("cnpccar.gui.back"), EditorButton.Kind.BACK, this::onClose)).active = !pending;
        addRenderableWidget(new EditorButton(half + 6, height - 22, width - half - 6, 20, Component.translatable("cnpccar.gui.save"), EditorButton.Kind.PRIMARY, this::save)).active = draft != null && !pending;
        if (!opened) { opened = true; send(Operation.OPEN_CONFIG, new JsonObject()); }
    }
    void receive(Response packet) {
        if (closed || packet.sequence() != sequence || packet.sequence() <= lastResponse) return;
        lastResponse = packet.sequence(); pending = false;
        if (packet.code().equals("SUCCESS")) sessionReady = true;
        else if (Arrays.asList("STALE_PAGE", "NPC_NOT_FOUND", "PLAYER_UNAVAILABLE", "EDITOR_DISTANCE", "EDITOR_WAND_REQUIRED", "EDITOR_PERMISSION", "EDITOR_BINDING_LOST").contains(packet.code())) sessionReady = false;
        if (minecraft.world != null) nextHeartbeat = minecraft.world.getTotalWorldTime() + 200;
        status = Component.translatable("cnpccar.result." + packet.code().toLowerCase(Locale.ROOT)).getString();
        JsonObject data = SafeJson.persistedObject(packet.json());
        if (data.has("profiles")) {
            boolean first = !snapshot.has("profiles");
            if (!Objects.equals(snapshot.get("vehicle"), data.get("vehicle"))) { stations.clear(); memories.clear(); renderedView = null; }
            snapshot = data; revision = data.get("revision").getAsLong();
            description = data.has("description") ? SafeJson.GSON.fromJson(data.get("description"), Description.class) : null;
            if (first && description != null) category = description.category();
            if (first) for (Map.Entry<String, JsonElement> entry : data.getAsJsonObject("profiles").entrySet())
                drafts.put(Category.valueOf(entry.getKey()), copy(entry.getValue().getAsJsonObject()));
            else if (operation == Operation.SET && packet.code().equals("SUCCESS"))
                drafts.put(savingCategory, copy(data.getAsJsonObject("profiles").getAsJsonObject(savingCategory.name())));
        }
        refreshForm();
        if (savingToLeave) {
            if (!packet.code().equals("SUCCESS")) { savingToLeave = false; saveQueue.clear(); leaveContinuation = null; }
            else if (!saveQueue.isEmpty()) saveCategory(saveQueue.removeFirst());
            else { savingToLeave = false; Runnable leaving = leaveContinuation; leaveContinuation = null; leaving.run(); }
        } else if (leaveContinuation != null) {
            Runnable leaving = leaveContinuation; leaveContinuation = null; requestLeave(leaving);
        }
    }
    private boolean actual() { return description != null && description.category() == category; }
    private boolean has(Capability capability) { return actual() && description.has(capability); }
    private static Component categoryTitle(Category category) { return Component.translatable("cnpccar.category." + category.name().toLowerCase(Locale.ROOT)); }
    private static String tr(String key) { return Component.translatable("cnpccar.gui." + key).getString(); }
    private boolean canSwitch() { return !pending && (form == null || !form.invalid()); }
    private void remember() { if (form != null && renderedView != null) memories.put(renderedView, new FormMemory(form.scrollOffset(), form.invalidText())); }
    private void refreshForm() { rebuildPending = true; }
    private void rebuildNow() {
        if (!rebuildPending || closed) return;
        rebuildPending = false; remember(); clearWidgets(); setFocused(null); setDragging(false); form = null; init();
    }
    private void addFields(JsonObject values, JsonObject settings, String station) {
        String previousGroup = "";
        for (Map.Entry<String, VehicleConfig.Field> entry : VehicleConfig.SCHEMA.entrySet()) {
            String key = entry.getKey(); VehicleConfig.Field field = entry.getValue();
            if (!field.page().equals(section) || field.capability() != null && !has(field.capability())) continue;
            if (settings != null && !Arrays.asList("searchRange", "minRange", "maxRange", "fireInterval", "spread", "precision").contains(key)) continue;
            if (section.equals("ammo")) {
                if (values.get("infinite").getAsBoolean() && !key.equals("infinite")) continue;
                String source = values.get("source").getAsString();
                if (key.equals("fakeFull") && !source.equals("DIRECT") || key.equals("poolCapacity") && !source.equals("POOL")
                    || key.equals("killAmount") && !values.get("killSupply").getAsBoolean()
                    || Arrays.asList("supplySeconds", "supplyAmount").contains(key) && !values.get("timedSupply").getAsBoolean()) continue;
            }
            if (key.equals("groundHeight") && !values.get("groundHeightHold").getAsBoolean()) continue;
            Parameter original = field.parameter(); List<String> options = new ArrayList<>(Arrays.asList(original.values));
            if (key.equals("turn") && !has(Capability.DRIFT)) options.remove("DRIFT");
            if (key.equals("obstacle")) options.remove("BREAK");
            if (key.equals("empty")) options.removeIf(value ->
                value.equals("RAM") ? !has(Capability.GROUND) || !has(Capability.RAM) :
                value.equals("PANIC") || value.equals("RETREAT") ? !has(Capability.DRIVER) :
                value.equals("DISMOUNT") && (!snapshot.has("hasGun") || !snapshot.get("hasGun").getAsBoolean()));
            Parameter parameter = new Parameter("car." + key, original.type, original.defaultValue, original.min, original.max, options.toArray(new String[0]), original.capability);
            String group;
            switch (key) {
                case "ejectable": case "driverSeatRequired": case "hostilePlayers": group = "seatRules"; break;
                case "idle": case "autoBoard": case "replaceDriver": group = "boardingRules"; break;
                case "weapons": case "driverWeapons": case "remoteWeapons": group = "weaponRules"; break;
                case "searchRange": case "minRange": case "maxRange": case "fireInterval": case "spread": case "precision": case "searchInterval": group = "aimRules"; break;
                case "attackPlayers": case "attackNeutral": case "attackAllies": case "attackVehicles": case "priority": case "independentTargets": case "sharedTarget": group = "targetRules"; break;
                case "infinite": case "source": case "fakeFull": case "poolCapacity": case "empty": group = "ammoRules"; break;
                case "killSupply": case "killAmount": case "timedSupply": case "supplySeconds": case "supplyAmount": case "supplyLimit": group = "supplyRules"; break;
                case "drive": case "freeEnergy": case "speed": group = "driveRules"; break;
                case "braking": case "turn": case "obstacle": case "alignPathY": group = "routeRules"; break;
                case "shore": case "depth": case "maxDepth": group = "waterRules"; break;
                default: group = "flightRules";
            }
            if (!group.equals(previousGroup)) { form.heading(tr(group)); previousGroup = group; }
            JsonElement initial = settings != null && settings.has(key) ? settings.get(key) : values.get(key);
            Consumer<JsonElement> changed = next -> {
                if (settings == null) values.add(key, next);
                else { settings.add(key, next); draft.getAsJsonObject("stations").add(station, settings); }
                if (Arrays.asList("infinite", "source", "killSupply", "timedSupply", "groundHeightHold").contains(key)) refreshForm();
            };
            if (parameter.type.equals("enum") && parameter.values.length <= 4) form.segments(parameter, initial, () -> true, "", changed);
            else form.field(parameter, initial, changed);
        }
    }
    private void save() {
        if (pending || draft == null || form == null || form.invalid()) return;
        remember();
        if (!sessionReady) { send(Operation.OPEN_CONFIG, new JsonObject()); return; }
        if (memories.entrySet().stream().anyMatch(entry -> entry.getKey().category == category && !entry.getValue().invalid.isEmpty())) {
            status = Component.translatable("cnpccar.result.invalid_configuration").getString(); return;
        }
        saveCategory(category);
    }
    private void saveCategory(Category category) {
        JsonObject data = drafts.get(category);
        try { VehicleConfig.read(data); }
        catch (IllegalArgumentException | IllegalStateException invalid) { status = Component.translatable("cnpccar.result.invalid_configuration").getString(); return; }
        JsonObject input = new JsonObject(); input.addProperty("category", category.name()); input.addProperty("revision", revision); input.add("config", copy(data));
        send(Operation.SET, input);
    }
    @Override public void tick() {
        super.tick(); rebuildNow(); if (form != null) form.tick();
        if (!pending && sessionReady && minecraft.world != null && minecraft.world.getTotalWorldTime() >= nextHeartbeat) send(Operation.KEEP_ALIVE, new JsonObject());
    }
    @Override public void render(GuiGraphics g, int x, int y, float partial) {
        rebuildNow(); g.fill(0, 0, width, 24, EditorStyle.SLATE);
        EditorStyle.text(g, font, title.getString(), 8, 3, width - 16, EditorStyle.WHITE);
        EditorStyle.text(g, font, subtitle, 8, 14, width - 16, 0xFFC9CEC0); super.render(g, x, y, partial);
        String message = pending ? tr("waiting") : status.isEmpty() ? tr("draftHint") : status;
        EditorStyle.text(g, font, message, 2, height - 38, width - 4, pending ? EditorStyle.MUTED : EditorStyle.INK);
    }
    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (key == Keys.KEY_S && (modifiers & Keys.GLFW_MOD_CONTROL) != 0) { save(); return true; }
        return super.keyPressed(key, scan, modifiers);
    }
    @Override public void onClose() { context.closePage().run(); }
    @Override public void requestLeave(Runnable continueLeaving) {
        if (closed) return;
        if (pending) { leaveContinuation = continueLeaving; return; }
        remember(); boolean invalid = memories.values().stream().anyMatch(memory -> !memory.invalid.isEmpty());
        boolean dirty = invalid || drafts.entrySet().stream().anyMatch(entry -> snapshot.has("profiles")
            && !entry.getValue().equals(snapshot.getAsJsonObject("profiles").get(entry.getKey().name())));
        if (!dirty) { continueLeaving.run(); return; }
        EditorDialogs.confirm(host, title, Component.translatable("cnpccar.gui.discardDrafts").getString(), Arrays.asList(
            new EditorDialogs.Decision(Component.translatable("cnpccar.gui.saveAndLeave"), EditorButton.Kind.PRIMARY, () -> {
                if (invalid) { status = Component.translatable("cnpccar.result.invalid_configuration").getString(); return; }
                if (!sessionReady) { send(Operation.OPEN_CONFIG, new JsonObject()); return; } // Recover without replaying saves or departure.
                saveQueue.clear();
                try {
                    for (Map.Entry<Category, JsonObject> entry : drafts.entrySet()) if (!entry.getValue().equals(snapshot.getAsJsonObject("profiles").get(entry.getKey().name()))) {
                        VehicleConfig.read(entry.getValue()); saveQueue.addLast(entry.getKey());
                    }
                } catch (IllegalArgumentException | IllegalStateException bad) {
                    saveQueue.clear(); status = Component.translatable("cnpccar.result.invalid_configuration").getString(); return;
                }
                if (saveQueue.isEmpty()) { continueLeaving.run(); return; }
                leaveContinuation = continueLeaving; savingToLeave = true; saveCategory(saveQueue.removeFirst());
            }),
            new EditorDialogs.Decision(Component.translatable("cnpccar.gui.discard"), EditorButton.Kind.NORMAL, continueLeaving),
            new EditorDialogs.Decision(Component.translatable("gui.cancel"), EditorButton.Kind.NORMAL, () -> {})));
    }
    @Override public boolean isPauseScreen() { return false; }
    void disconnected() { closeSession(false); }
    @Override public void removed() {
        closeSession(true); super.removed();
    }
    private void closeSession(boolean notifyServer) {
        if (closed) return; closed = true; drafts.clear(); memories.clear(); stations.clear(); saveQueue.clear(); leaveContinuation = null;
        description = null; draft = null; snapshot = new JsonObject(); form = null; renderedView = null;
        if (CarClient.configuration == this) CarClient.configuration = null;
        if (notifyServer && minecraft.getConnection() != null)
            VehicleNetwork.CHANNEL.sendToServer(new Request(page, ++sequence, Operation.CLOSE, npc, VehicleNetwork.NONE, "{}"));
    }
}
