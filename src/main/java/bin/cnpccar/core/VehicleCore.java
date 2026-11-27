package bin.cnpccar.core;

import bin.cnpccar.api.VehicleAdapter;
import bin.cnpccar.api.VehicleAdapter.*;
import bin.cnpccar.combat.VehicleCombat;
import bin.cnpccar.combat.WeaponStation;
import bin.cnpccar.driver.DriverController;
import bin.cnpccar.passenger.PassengerSystem;
import java.util.*;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.WorldServer;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.common.event.FMLServerAboutToStartEvent;
import net.minecraftforge.fml.common.event.FMLServerStoppedEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import noppes.npcs.entity.EntityNPCInterface;

/** Server-thread coordinator. Contexts are keyed by native vehicle bodies, never seat children. */
public final class VehicleCore {
    public static final VehicleCore INSTANCE=new VehicleCore();
    public static final class Context {
        public final Entity vehicle; public final VehicleAdapter adapter;
        public Description description;
        public final List<EntityNPCInterface> occupants=new ArrayList<>();
        public final Map<String,WeaponStation> stations=new LinkedHashMap<>();
        public Entity driver,target; public Vec3d destination;
        public final DriverController driverControl=new DriverController();
        public final VehicleCombat combat=new VehicleCombat();
        public long generation,refreshed=-1,completedTick=-1;
        Context(Entity vehicle,VehicleAdapter adapter) { this.vehicle=vehicle;this.adapter=adapter;description=adapter.describe(vehicle); }
        public WorldServer level() { return (WorldServer)vehicle.world; }
        public Seat seat(Entity npc) { for(Seat s:description.seats())if(npc.getUniqueID().equals(s.occupant()))return s; return null; }
    }
    private final Map<UUID,Context> contexts=new LinkedHashMap<>();
    private final Set<EntityNPCInterface> npcs=new LinkedHashSet<>();
    private VehicleCore() {}
    public static NpcVehicleData data(EntityNPCInterface npc) { return ((NpcVehicleData.Access)npc).cnpccar$data(); }
    public static boolean server(Entity entity) { return entity!=null&&entity.world instanceof WorldServer&&entity.getServer()!=null&&entity.getServer().isCallingFromMinecraftThread(); }
    public static boolean validNpc(EntityNPCInterface npc) { return server(npc)&&npc.isEntityAlive()&&!npc.isDead&&((WorldServer)npc.world).getEntityFromUuid(npc.getUniqueID())==npc; }
    public static boolean managed(Entity npc,Entity vehicle) {
        if(!(npc instanceof EntityNPCInterface))return false;
        EntityNPCInterface custom=(EntityNPCInterface)npc;
        Entity root=VehicleRegistry.root(vehicle);
        return root!=null&&validNpc(custom)&&VehicleRegistry.root(custom.getRidingEntity())==root&&root.getUniqueID().equals(data(custom).vehicle);
    }
    public Context context(Entity entity) {
        if(!server(entity))return null; VehicleRegistry.Resolved resolved=VehicleRegistry.resolve(entity);
        if(resolved==null)return null; Entity vehicle=resolved.vehicle(); VehicleAdapter adapter=resolved.adapter();
        if(vehicle.isDead||!server(vehicle)||!adapter.valid(vehicle))return null;
        Context current=contexts.get(vehicle.getUniqueID());
        if(current!=null&&current.vehicle!=vehicle)remove(current.vehicle);
        return contexts.computeIfAbsent(vehicle.getUniqueID(),id->new Context(vehicle,adapter));
    }
    public Context riding(EntityNPCInterface npc) { return context(npc.getRidingEntity()); }
    public Collection<Context> contexts() { return new ArrayList<>(contexts.values()); }
    public void bind(EntityNPCInterface npc,Context context,Seat seat) {
        NpcVehicleData data=data(npc);
        if(data.vehicle!=null&&!context.vehicle.getUniqueID().equals(data.vehicle))forget(npc,false);
        if(!context.vehicle.getUniqueID().equals(data.vehicle)||!seat.id().equals(data.seat)) {
            context.combat.release(context,npc);context.driverControl.release(context,npc);context.generation++;npc.getNavigator().clearPath();
        }
        data.vehicle=context.vehicle.getUniqueID();data.dimension=Integer.toString(context.vehicle.dimension);data.seat=seat.id();data.ignoredVehicle=null;
        npcs.add(npc);if(!context.occupants.contains(npc))context.occupants.add(npc);
    }
    public void forget(EntityNPCInterface npc,boolean ignoreCurrentRide) {
        NpcVehicleData data=data(npc);Context context=contexts.get(data.vehicle);
        if(context!=null) { context.combat.release(context,npc);context.driverControl.release(context,npc);context.occupants.remove(npc);context.generation++; }
        data.unbind();Entity root=VehicleRegistry.root(npc.getRidingEntity());data.ignoredVehicle=ignoreCurrentRide&&root!=null?root.getUniqueID():null;
    }
    public void remove(Entity entity) {
        Entity root=VehicleRegistry.root(entity); if(root==null)return; Context context=contexts.get(root.getUniqueID());
        if(context==null||context.vehicle!=root)return;contexts.remove(root.getUniqueID());
        context.generation++;context.combat.releaseAll(context);context.driverControl.releaseAll(context);context.adapter.release(root);
        for(EntityNPCInterface npc:new ArrayList<>(npcs))if(root.getUniqueID().equals(data(npc).vehicle))data(npc).unbind();
    }
    @SubscribeEvent public void join(EntityJoinWorldEvent event) { if(!event.getWorld().isRemote&&event.getEntity() instanceof EntityNPCInterface)npcs.add((EntityNPCInterface)event.getEntity()); }
    @SubscribeEvent public void unload(WorldEvent.Unload event) {
        if(event.getWorld().isRemote)return;for(Context c:contexts())if(c.vehicle.world==event.getWorld())remove(c.vehicle);
        npcs.removeIf(npc->npc.world==event.getWorld());
    }
    /** FML lifecycle events are called explicitly by the mod's lifecycle handler, not EVENT_BUS. */
    public void start(FMLServerAboutToStartEvent event) { start(); }
    public void stop(FMLServerStoppedEvent event) { stop(); }
    public void start() { stop();PureTasks.start(); }
    public void stop() { for(Context c:contexts())remove(c.vehicle);npcs.clear();PureTasks.stop(); }
    @SubscribeEvent public void tick(TickEvent.ServerTickEvent event) {
        if(event.phase!=TickEvent.Phase.END)return;
        for(Context c:contexts()) {
            if(c.vehicle.isDead||!c.adapter.valid(c.vehicle)||c.level().getEntityFromUuid(c.vehicle.getUniqueID())!=c.vehicle) { remove(c.vehicle);continue; }
            c.occupants.clear();
        }
        // 1.12.2 has no EntityLeaveLevelEvent: validate identity and loadedness every tick.
        for(EntityNPCInterface npc:new ArrayList<>(npcs)) {
            if(!validNpc(npc)) { forget(npc,false);npcs.remove(npc);continue; }
            Entity vehicle=VehicleRegistry.root(npc.getRidingEntity());NpcVehicleData data=data(npc);
            if(vehicle==null) {
                if(data.vehicle!=null)forget(npc,false);data.ignoredVehicle=null;
                if(npc.ticksExisted%20==0)PassengerSystem.follow(npc);continue;
            }
            if(vehicle.getUniqueID().equals(data.ignoredVehicle))continue;
            Context c=context(vehicle);if(c==null) { if(data.vehicle!=null)forget(npc,false);continue; }
            long now=c.level().getTotalWorldTime();if(c.refreshed!=now) { c.description=c.adapter.describe(vehicle);c.refreshed=now; }
            Seat seat=c.seat(npc);if(seat==null) { forget(npc,false);continue; }bind(npc,c,seat);
        }
        for(Context c:contexts()) {
            if(c.occupants.isEmpty()) { remove(c.vehicle);continue; }
            PassengerSystem.tick(c);c.combat.tick(c);c.driverControl.tick(c);c.completedTick=c.level().getTotalWorldTime();
        }
    }
}
