package bin.cnpccar.core;

import bin.cnpccar.api.VehicleAdapter;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.entity.Entity;

public final class VehicleRegistry {
    private static final Map<String,VehicleAdapter> ADAPTERS = new LinkedHashMap<>();
    private VehicleRegistry() {}
    public static final class Resolved {
        private final VehicleAdapter adapter; private final Entity vehicle;
        private Resolved(VehicleAdapter adapter, Entity vehicle) { this.adapter=adapter; this.vehicle=vehicle; }
        public VehicleAdapter adapter() { return adapter; }
        public Entity vehicle() { return vehicle; }
        public Entity root() { return vehicle; }
    }
    public static void register(VehicleAdapter adapter) {
        if (adapter.id().trim().isEmpty() || ADAPTERS.putIfAbsent(adapter.id(),adapter)!=null) throw new IllegalArgumentException("Duplicate or empty vehicle adapter: "+adapter.id());
    }
    /** Adapters recognize native seat children, including seats not riding their owning body. */
    public static Resolved resolve(Entity entity) {
        for (Entity current=entity; current!=null; current=current.getRidingEntity()) {
            for (VehicleAdapter adapter:ADAPTERS.values()) {
                Entity root=adapter.root(current);
                if (root!=null && adapter.supports(root)) return new Resolved(adapter,root);
            }
        }
        return null;
    }
    public static VehicleAdapter find(Entity entity) { Resolved r=resolve(entity); return r==null?null:r.adapter(); }
    /** Unsupported entities remain unchanged, null remains null. */
    public static Entity root(Entity entity) { Resolved r=resolve(entity); return r==null?entity:r.vehicle(); }
}
