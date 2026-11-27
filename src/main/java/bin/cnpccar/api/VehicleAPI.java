package bin.cnpccar.api;

import bin.cnpccar.api.VehicleAdapter.*;
import bin.cnpccar.config.VehicleConfig;
import bin.cnpccar.core.*;
import bin.cnpccar.passenger.PassengerSystem;
import com.google.gson.JsonObject;
import java.util.*;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.Vec3d;
import noppes.npcs.entity.EntityNPCInterface;

/** Version one integration API. Entity queries and operations require the logical server thread. */
public final class VehicleAPI {
    public static final int VERSION=1;
    public static final class Snapshot {
        private final UUID vehicle,driver,target;private final Description description;private final List<UUID> passengers;private final Vec3d destination;
        public Snapshot(UUID vehicle,Description description,List<UUID> passengers,UUID driver,UUID target,Vec3d destination) { this.vehicle=vehicle;this.description=description;this.passengers=Collections.unmodifiableList(new ArrayList<>(passengers));this.driver=driver;this.target=target;this.destination=destination; }
        public UUID vehicle(){return vehicle;}public Description description(){return description;}public List<UUID> passengers(){return passengers;}public UUID driver(){return driver;}public UUID target(){return target;}public Vec3d destination(){return destination;}
        @Override public boolean equals(Object o){if(this==o)return true;if(!(o instanceof Snapshot))return false;Snapshot s=(Snapshot)o;return Objects.equals(vehicle,s.vehicle)&&Objects.equals(description,s.description)&&passengers.equals(s.passengers)&&Objects.equals(driver,s.driver)&&Objects.equals(target,s.target)&&Objects.equals(destination,s.destination);}
        @Override public int hashCode(){return Objects.hash(vehicle,description,passengers,driver,target,destination);}
    }
    private VehicleAPI() {}
    public static boolean supported(Entity entity){return VehicleCore.server(entity)&&VehicleRegistry.find(entity)!=null;}
    public static Snapshot inspect(Entity vehicle){
        VehicleCore.Context c=VehicleCore.INSTANCE.context(vehicle);if(c==null)return null;Description d=c.adapter.describe(c.vehicle);
        UUID driver=null;List<UUID> passengers=new ArrayList<>();for(Seat s:d.seats())if(s.occupant()!=null){if(!passengers.contains(s.occupant()))passengers.add(s.occupant());if(s.driver()&&driver==null)driver=s.occupant();}
        return new Snapshot(c.vehicle.getUniqueID(),d,passengers,driver,c.target==null?null:c.target.getUniqueID(),c.destination);
    }
    public static Entity vehicle(EntityNPCInterface npc){return VehicleCore.validNpc(npc)&&supported(npc.getRidingEntity())?VehicleRegistry.root(npc.getRidingEntity()):null;}
    public static JsonObject configuration(EntityNPCInterface npc,Category category){return VehicleCore.validNpc(npc)?VehicleCore.data(npc).config(category).write():null;}
    public static VehicleResult configure(EntityNPCInterface npc,Category category,JsonObject settings){
        if(!VehicleCore.validNpc(npc))return VehicleResult.fail("INVALID_NPC_OR_THREAD");VehicleConfig checked;
        try{checked=VehicleConfig.read(settings);}catch(IllegalArgumentException|IllegalStateException invalid){return VehicleResult.fail("INVALID_CONFIGURATION");}
        VehicleCore.data(npc).profiles.put(category,checked);VehicleCore.data(npc).revision++;
        VehicleCore.Context c=VehicleCore.INSTANCE.riding(npc);if(c!=null){c.combat.release(c,npc);c.driverControl.release(c,npc);c.generation++;}npc.updateClient=true;return VehicleResult.ok();
    }
    public static VehicleResult enter(EntityNPCInterface npc,Entity vehicle,String seat,boolean driving){return PassengerSystem.enter(npc,vehicle,seat,driving);}
    public static VehicleResult exit(EntityNPCInterface npc){return PassengerSystem.exit(npc);}
    public static VehicleResult unbind(EntityNPCInterface npc){return PassengerSystem.unbind(npc);}
    public static VehicleResult setTarget(EntityNPCInterface npc,Entity target){
        if(!VehicleCore.validNpc(npc))return VehicleResult.fail("INVALID_NPC_OR_THREAD");VehicleCore.Context c=VehicleCore.INSTANCE.riding(npc);
        if(c==null||!c.occupants.contains(npc))return VehicleResult.fail("NOT_MANAGED");target=VehicleRegistry.root(target);
        if(target!=null&&(!target.isEntityAlive()||target.isDead||target.world!=npc.world||VehicleRegistry.root(target)==c.vehicle))return VehicleResult.fail("INVALID_TARGET");
        c.combat.releaseAll(c);c.target=target;c.generation++;return VehicleResult.ok();
    }
    public static VehicleResult navigate(EntityNPCInterface npc,Vec3d destination){
        if(!VehicleCore.validNpc(npc))return VehicleResult.fail("INVALID_NPC_OR_THREAD");VehicleCore.Context c=VehicleCore.INSTANCE.riding(npc);
        if(c==null||!c.occupants.contains(npc)||!c.description.has(Capability.DRIVER)||!VehicleCore.data(npc).config(c.description.category()).bool("drive"))return VehicleResult.fail("DRIVING_UNAVAILABLE");
        if(destination!=null&&(!Double.isFinite(destination.x)||!Double.isFinite(destination.y)||!Double.isFinite(destination.z)||destination.y<0||destination.y>=c.level().getHeight()))return VehicleResult.fail("INVALID_DESTINATION");
        c.driverControl.releaseAll(c);c.destination=destination;c.generation++;return VehicleResult.ok();
    }
    public static VehicleResult control(EntityNPCInterface npc,Control input){
        if(!VehicleCore.validNpc(npc)||input==null)return VehicleResult.fail("INVALID_NPC_OR_INPUT");VehicleCore.Context c=VehicleCore.INSTANCE.riding(npc);return c==null?VehicleResult.fail("NOT_IN_SUPPORTED_VEHICLE"):c.driverControl.request(c,npc,input);
    }
    public static VehicleResult fire(EntityNPCInterface npc,String station,boolean noConsume){
        if(!VehicleCore.validNpc(npc)||station==null||station.length()>256)return VehicleResult.fail("INVALID_NPC_OR_STATION");VehicleCore.Context c=VehicleCore.INSTANCE.riding(npc);return c==null?VehicleResult.fail("NOT_IN_SUPPORTED_VEHICLE"):c.combat.fire(c,npc,station,noConsume);
    }
    public static void registerAdapter(VehicleAdapter adapter){VehicleRegistry.register(adapter);}
}
