package bin.cnpccar.script;

import bin.cnpccar.api.VehicleAPI;
import bin.cnpccar.api.VehicleResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import noppes.npcs.api.NpcAPI;
import noppes.npcs.api.entity.IEntity;
import noppes.npcs.controllers.ScriptContainer;
import noppes.npcs.entity.EntityNPCInterface;

/** CNPC engine global `Car`; not the Java integration API. */
public final class CNPCScriptAPI {
    private static EntityNPCInterface npc(IEntity<?> wrapped) {
        if (ScriptContainer.Current == null || wrapped == null || !(wrapped.getMCEntity() instanceof EntityNPCInterface npc))
            throw new IllegalArgumentException("Car is available only inside a CNPC script with a valid NPC");
        return npc;
    }
    public ScriptVehicle getVehicle(IEntity<?> npc) {
        EntityNPCInterface entity = npc(npc); Entity vehicle = VehicleAPI.vehicle(entity);
        return vehicle == null ? null : new ScriptVehicle(entity, vehicle);
    }
    public VehicleResult enterVehicle(IEntity<?> npc, IEntity<?> vehicle) { return enterVehicle(npc, vehicle, "", false); }
    public VehicleResult enterVehicle(IEntity<?> npc, IEntity<?> vehicle, String seat, boolean driving) {
        return VehicleAPI.enter(npc(npc), vehicle == null ? null : vehicle.getMCEntity(), seat, driving);
    }
    public VehicleResult exitVehicle(IEntity<?> npc) { return VehicleAPI.exit(npc(npc)); }
    public VehicleResult unbind(IEntity<?> npc) { return VehicleAPI.unbind(npc(npc)); }
    public static final class ScriptVehicle {
        private final EntityNPCInterface npc;
        private final Entity vehicle;
        private ScriptVehicle(EntityNPCInterface npc, Entity vehicle) { this.npc = npc; this.vehicle = vehicle; }
        private VehicleAPI.Snapshot state() {
            if (ScriptContainer.Current == null || VehicleAPI.vehicle(npc) != vehicle) throw new IllegalStateException("Stale Car vehicle wrapper");
            VehicleAPI.Snapshot state = VehicleAPI.inspect(vehicle);
            if (state == null) throw new IllegalStateException("Vehicle unavailable");
            return state;
        }
        public String getUUID() { state(); return vehicle.getUUID().toString(); }
        public String getType() { return state().description().category().name(); }
        public String[] getCapabilities() { return state().description().capabilities().stream().map(Enum::name).toArray(String[]::new); }
        public IEntity<?>[] getPassengers() {
            state(); return vehicle.getPassengers().stream().map(NpcAPI.Instance()::getIEntity).toArray(IEntity<?>[]::new);
        }
        public IEntity<?> getDriver() {
            var driver = state().driver();
            if (driver == null) return null;
            Entity entity = ((net.minecraft.server.level.ServerLevel)vehicle.level()).getEntity(driver);
            return entity == null ? null : NpcAPI.Instance().getIEntity(entity);
        }
        public String[] getWeaponStations() { return state().description().stations().stream().map(station -> station.id()).toArray(String[]::new); }
        public VehicleResult setTarget(IEntity<?> target) { state(); return VehicleAPI.setTarget(npc, target == null ? null : target.getMCEntity()); }
        public VehicleResult clearTarget() { return setTarget(null); }
        public VehicleResult navigate(double x, double y, double z) { state(); return VehicleAPI.navigate(npc, new Vec3(x, y, z)); }
        public VehicleResult fireWeapon(String station) { return fireWeapon(station, false); }
        public VehicleResult fireWeapon(String station, boolean noConsume) { state(); return VehicleAPI.fire(npc, station, noConsume); }
    }
}
