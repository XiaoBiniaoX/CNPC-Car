package bin.cnpccar.core;

import bin.cnpccar.api.VehicleAdapter.Category;
import bin.cnpccar.config.VehicleConfig;
import com.google.gson.*;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** Persistent NPC-owned settings and per-vehicle/station pools, separated by CNPCplus. */
public final class NpcVehicleData {
    public interface Access { NpcVehicleData cnpccar$data(); }
    public final Map<Category, VehicleConfig> profiles = new EnumMap<>(Category.class);
    public final Map<String, Integer> pools = new HashMap<>();
    public CompoundTag invalidData;
    public UUID vehicle;
    public UUID ignoredVehicle; // runtime-only: unbinding must not immediately re-adopt the same ride
    public String dimension = "", seat = "";
    public long idleSince = -1, nextSupply;
    public long revision; // runtime edit revision; persisted settings still use CNPCplus
    public NpcVehicleData() { for (Category category : Category.values()) profiles.put(category, new VehicleConfig()); }
    public VehicleConfig config(Category category) { return profiles.get(category); }
    public void unbind() { vehicle = null; dimension = ""; seat = ""; idleSince = -1; nextSupply = 0; }
    public CompoundTag write() {
        CompoundTag out = new CompoundTag(); out.putInt("Version", 1);
        JsonObject settings = new JsonObject(); profiles.forEach((key, config) -> settings.add(key.name(), config.write()));
        out.putString("Profiles", settings.toString());
        CompoundTag ammunition = new CompoundTag(); pools.forEach(ammunition::putInt); out.put("Pools", ammunition);
        if (invalidData != null) out.put("InvalidData", invalidData.copy());
        if (vehicle != null) { out.putUUID("Vehicle", vehicle); out.putString("Dimension", dimension); out.putString("Seat", seat); }
        return out;
    }
    public void read(CompoundTag tag) {
        invalidData = tag.contains("InvalidData", 10) ? tag.getCompound("InvalidData").copy() : null;
        if (tag.getInt("Version") > 1) throw new IllegalArgumentException("Unsupported Car data version");
        profiles.clear(); for (Category category : Category.values()) profiles.put(category, new VehicleConfig());
        if (tag.contains("Profiles")) {
            JsonObject source = JsonParser.parseString(tag.getString("Profiles")).getAsJsonObject();
            for (Category category : Category.values()) if (source.has(category.name()))
                profiles.put(category, VehicleConfig.read(source.getAsJsonObject(category.name())));
        }
        pools.clear(); CompoundTag ammo = tag.getCompound("Pools");
        for (String key : ammo.getAllKeys()) if (key.length() <= 320) pools.put(key, Math.max(0, Math.min(1000000, ammo.getInt(key))));
        unbind();
        if (tag.hasUUID("Vehicle")) {
            vehicle = tag.getUUID("Vehicle"); dimension = tag.getString("Dimension"); seat = tag.getString("Seat");
        }
    }
}
