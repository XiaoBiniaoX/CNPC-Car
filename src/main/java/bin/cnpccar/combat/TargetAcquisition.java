package bin.cnpccar.combat;

import bin.cnpccar.api.VehicleAdapter.*;
import bin.cnpccar.config.VehicleConfig;
import bin.cnpccar.core.*;
import bin.cnpccar.core.VehicleCore.Context;
import java.util.*;
import java.util.concurrent.Future;
import java.util.stream.Collectors;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLiving;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.monster.IMob;
import net.minecraft.entity.passive.EntityTameable;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import noppes.npcs.entity.EntityNPCInterface;

/** World/faction reads stay on the server; workers see UUIDs, numbers and booleans only. */
public final class TargetAcquisition {
    public static final class Candidate {
        private final UUID id;private final double distanceSquared;private final boolean threat,vehicle,designated;
        public Candidate(UUID id,double distanceSquared,boolean threat,boolean vehicle,boolean designated){this.id=id;this.distanceSquared=distanceSquared;this.threat=threat;this.vehicle=vehicle;this.designated=designated;}
        public UUID id(){return id;}public double distanceSquared(){return distanceSquared;}public boolean threat(){return threat;}public boolean vehicle(){return vehicle;}public boolean designated(){return designated;}
        @Override public boolean equals(Object o){if(this==o)return true;if(!(o instanceof Candidate))return false;Candidate c=(Candidate)o;return Objects.equals(id,c.id)&&Double.compare(distanceSquared,c.distanceSquared)==0&&threat==c.threat&&vehicle==c.vehicle&&designated==c.designated;}
        @Override public int hashCode(){return Objects.hash(id,distanceSquared,threat,vehicle,designated);}
    }
    public static final class Selection {
        private final boolean pending;private final Entity target;
        public Selection(boolean pending,Entity target){this.pending=pending;this.target=target;}
        public boolean pending(){return pending;}public Entity target(){return target;}
        @Override public boolean equals(Object o){if(this==o)return true;if(!(o instanceof Selection))return false;Selection s=(Selection)o;return pending==s.pending&&Objects.equals(target,s.target);}
        @Override public int hashCode(){return Objects.hash(pending,target);}
    }
    private static final class Key {
        final UUID npc;final String station;Key(UUID npc,String station){this.npc=npc;this.station=station;}
        @Override public boolean equals(Object o){if(!(o instanceof Key))return false;Key k=(Key)o;return npc.equals(k.npc)&&station.equals(k.station);}
        @Override public int hashCode(){return Objects.hash(npc,station);}
    }
    private static final class Search {
        final long generation,stationGeneration,revision,created;final String dimension,seat;final Station station;final UUID preferred;final Future<List<UUID>> task;
        Search(long generation,long stationGeneration,long revision,long created,String dimension,String seat,Station station,UUID preferred,Future<List<UUID>> task){this.generation=generation;this.stationGeneration=stationGeneration;this.revision=revision;this.created=created;this.dimension=dimension;this.seat=seat;this.station=station;this.preferred=preferred;this.task=task;}
    }
    private final Map<Key,Search> searches=new HashMap<>();
    private List<Entity> candidates=Collections.emptyList();
    private long nextScan;
    public void clear(){searches.values().forEach(s->PureTasks.cancel(s.task));searches.clear();candidates=Collections.emptyList();nextScan=0;}
    public void release(EntityNPCInterface npc){searches.entrySet().removeIf(e->{if(!e.getKey().npc.equals(npc.getUniqueID()))return false;PureTasks.cancel(e.getValue().task);return true;});}
    public void releaseStation(String station){searches.entrySet().removeIf(e->{if(!e.getKey().station.equals(station))return false;PureTasks.cancel(e.getValue().task);return true;});}
    public void scan(Context c){
        long now=c.level().getTotalWorldTime();
        searches.entrySet().removeIf(e->{
            Search s=e.getValue();Entity entity=c.level().getEntityFromUuid(e.getKey().npc);Station station=c.description.stations().stream().filter(v->v.id().equals(e.getKey().station)).findFirst().orElse(null);
            if(entity instanceof EntityNPCInterface&&station!=null&&station.equals(s.station)&&s.generation==c.generation&&s.revision==VehicleCore.data((EntityNPCInterface)entity).revision&&now-s.created<=40&&VehicleCombat.permitted(c,(EntityNPCInterface)entity,station,VehicleCore.data((EntityNPCInterface)entity).config(c.description.category())))return false;
            PureTasks.cancel(s.task);return true;
        });
        if(now<nextScan)return;double range=5;int interval=1200;
        for(EntityNPCInterface npc:c.occupants){VehicleConfig config=VehicleCore.data(npc).config(c.description.category());interval=Math.min(interval,config.integer("searchInterval"));for(Station station:c.description.stations())range=Math.max(range,config.stationNumber(station.id(),"searchRange"));}
        // Seat child entities must not appear as separate targets, nor hide a vehicle's occupants.
        Map<UUID,Entity> unique=new LinkedHashMap<>();
        for(Entity entity:c.level().getEntitiesInAABBexcluding(c.vehicle,c.vehicle.getEntityBoundingBox().grow(range),e->e instanceof EntityLivingBase||VehicleRegistry.find(e)!=null)){
            Entity root=VehicleRegistry.root(entity);unique.put(root.getUniqueID(),root);
        }
        candidates=new ArrayList<>(unique.values());nextScan=now+interval;
    }
    public Selection select(Context c,EntityNPCInterface npc,Station station,VehicleConfig config,Set<UUID> assigned,Entity preferred,long stationGeneration){
        Key key=new Key(npc.getUniqueID(),station.id());Search search=searches.get(key);long now=c.level().getTotalWorldTime();preferred=VehicleRegistry.root(preferred);UUID preferredId=preferred==null?null:preferred.getUniqueID();
        if(search!=null&&(search.generation!=c.generation||search.stationGeneration!=stationGeneration||search.revision!=VehicleCore.data(npc).revision||now-search.created>40||!search.dimension.equals(Integer.toString(c.vehicle.dimension))||!search.seat.equals(VehicleCore.data(npc).seat)||!search.station.equals(station)||!Objects.equals(search.preferred,preferredId))){PureTasks.cancel(search.task);searches.remove(key);search=null;}
        if(preferred!=null&&eligible(c,npc,station,config,preferred,true,false)&&(config.bool("sharedTarget")||!assigned.contains(preferred.getUniqueID()))){if(search!=null){PureTasks.cancel(search.task);searches.remove(key);}return new Selection(false,preferred);}
        if(search==null){
            ArrayList<Candidate> values=new ArrayList<>();
            for(Entity candidate:candidates){
                if(!config.bool("sharedTarget")&&assigned.contains(candidate.getUniqueID())||!eligible(c,npc,station,config,candidate,true,false))continue;
                Entity attack=candidate instanceof EntityLiving?((EntityLiving)candidate).getAttackTarget():null;
                boolean threat=attack==npc||attack!=null&&VehicleRegistry.root(attack.getRidingEntity())==c.vehicle;
                values.add(new Candidate(candidate.getUniqueID(),c.vehicle.getDistanceSq(candidate),threat,VehicleRegistry.find(candidate)!=null,candidate==c.target));
            }
            if(values.isEmpty())return new Selection(false,null);
            List<Candidate> snapshot=Collections.unmodifiableList(new ArrayList<>(values));String priority=config.choice("priority");
            Future<List<UUID>> task=PureTasks.submit(()->rank(snapshot,priority));
            if(task!=null)searches.put(key,new Search(c.generation,stationGeneration,VehicleCore.data(npc).revision,now,Integer.toString(c.vehicle.dimension),VehicleCore.data(npc).seat,station,preferredId,task));
            return new Selection(true,null);
        }
        if(!search.task.isDone())return new Selection(true,null);
        List<UUID> ranked=PureTasks.result(search.task,Collections.<UUID>emptyList(),"target ranking");searches.remove(key);
        if(!VehicleCore.validNpc(npc)||!c.adapter.valid(c.vehicle)||!VehicleCombat.permitted(c,npc,station,config))return new Selection(false,null);
        for(UUID id:ranked){Entity target=c.level().getEntityFromUuid(id);if((config.bool("sharedTarget")||!assigned.contains(id))&&eligible(c,npc,station,config,target,true,false))return new Selection(false,target);}
        return new Selection(false,null);
    }
    public static List<UUID> rank(List<Candidate> candidates,String priority){
        return candidates.stream().sorted(Comparator.<Candidate>comparingDouble(candidate->{
            if(Thread.currentThread().isInterrupted())throw new java.util.concurrent.CancellationException();double score=candidate.distanceSquared();
            if(priority.equals("THREAT")){if(candidate.threat())score*=.2;if(candidate.vehicle())score*=.5;}
            if(priority.equals("DESIGNATED")&&candidate.designated())score*=.01;return score;
        })).map(Candidate::id).collect(Collectors.toList());
    }
    public static boolean eligible(Context c,EntityNPCInterface npc,Station station,VehicleConfig config,Entity target,boolean lineOfSight){return eligible(c,npc,station,config,target,lineOfSight,true);}
    public static boolean eligible(Context c,EntityNPCInterface npc,Station station,VehicleConfig config,Entity target,boolean lineOfSight,boolean firing){
        if(target==null||target==npc||VehicleRegistry.root(target)==c.vehicle||target.world!=c.level()||!target.isEntityAlive()||target.isDead)return false;
        if(target instanceof EntityPlayer&&(((EntityPlayer)target).isSpectator()||((EntityPlayer)target).isCreative()||!config.bool("attackPlayers")))return false;
        VehicleRegistry.Resolved resolved=VehicleRegistry.resolve(target);
        if(resolved!=null){
            if(!config.bool("attackVehicles"))return false;boolean hostile=false;
            Description description=resolved.adapter().describe(resolved.vehicle());
            for(Seat seat:description.seats()){Entity passenger=seat.occupant()==null?null:c.level().getEntityFromUuid(seat.occupant());if(passenger==null)continue;int relation=relation(npc,passenger);if(relation<0&&!config.bool("attackAllies"))return false;if(relation>0)hostile=true;}
            if(!hostile&&!config.bool("attackNeutral"))return false;
        }else{int relation=relation(npc,target);if(relation<0&&!config.bool("attackAllies")||relation==0&&!config.bool("attackNeutral"))return false;}
        Vec3d origin=c.adapter.shotOrigin(c.vehicle,station);double distance=origin.distanceTo(aim(target));if(!inRange(config,station.id(),distance,firing))return false;
        if(!lineOfSight)return true;
        // Fixed-wing pilots must acquire a visible target before steering its fixed guns onto it.
        if((firing||c.description.category()!=Category.AIRPLANE)&&!c.adapter.canAimAt(c.vehicle,station,npc,aim(target)))return false;
        // Reject unloaded ray cells before rayTraceBlocks, which otherwise can request chunks.
        Vec3d end=aim(target);int steps=Math.max(1,(int)Math.ceil(origin.distanceTo(end)));
        for(int i=0;i<=steps;i++){double t=i/(double)steps;if(!c.level().isBlockLoaded(new net.minecraft.util.math.BlockPos(origin.x+(end.x-origin.x)*t,origin.y+(end.y-origin.y)*t,origin.z+(end.z-origin.z)*t),false))return false;}
        RayTraceResult hit=c.level().rayTraceBlocks(origin,end,false,true,false);return hit==null||hit.typeOfHit==RayTraceResult.Type.MISS;
    }
    public static boolean inRange(VehicleConfig config,String station,double distance,boolean firing){return distance<=config.stationNumber(station,"searchRange")&&(!firing||distance>=config.stationNumber(station,"minRange")&&distance<=config.stationNumber(station,"maxRange"));}
    /** -1 ally, 0 unknown, 1 reliable enemy; never guess from display names. */
    private static int relation(EntityNPCInterface npc,Entity target){
        if(target==npc.getOwner()||npc.isOnSameTeam(target))return -1;noppes.npcs.controllers.data.Faction faction=npc.getFaction();
        if(target instanceof EntityPlayer){EntityPlayer player=(EntityPlayer)target;return faction==null?0:faction.isFriendlyToPlayer(player)?-1:faction.isAggressiveToPlayer(player)?1:0;}
        if(target instanceof EntityNPCInterface){EntityNPCInterface other=(EntityNPCInterface)target;if(faction==null||other.getFaction()==null)return 0;if(faction.getId()==other.getFaction().getId()||npc.getOwner()!=null&&npc.getOwner()==other.getOwner())return -1;return faction.isAggressiveToNpc(other)?1:0;}
        if(target instanceof EntityTameable&&npc.getOwner()!=null&&((EntityTameable)target).getOwner()==npc.getOwner())return -1;
        return target instanceof IMob||target==npc.getRevengeTarget()||target instanceof EntityLiving&&((EntityLiving)target).getAttackTarget()==npc?1:0;
    }
    public static Vec3d aim(Entity target){return target.getEntityBoundingBox().getCenter();}
}
