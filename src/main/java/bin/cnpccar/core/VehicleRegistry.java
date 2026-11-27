package bin.cnpccar.core;

import bin.cnpccar.api.VehicleAdapter;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.world.entity.Entity;

public final class VehicleRegistry {
    private static final Map<String, VehicleAdapter> ADAPTERS = new LinkedHashMap<>();
    private VehicleRegistry() {}
    public static void register(VehicleAdapter adapter) {
        if (adapter.id().isBlank() || ADAPTERS.putIfAbsent(adapter.id(), adapter) != null)
            throw new IllegalArgumentException("Duplicate or empty vehicle adapter: " + adapter.id());
    }
    public static VehicleAdapter find(Entity entity) {
        if (entity == null) return null;
        for (VehicleAdapter adapter : ADAPTERS.values()) if (adapter.supports(entity)) return adapter;
        return null;
    }
}
