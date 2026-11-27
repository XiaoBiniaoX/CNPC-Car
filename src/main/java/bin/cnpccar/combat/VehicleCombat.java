package bin.cnpccar.combat;

import bin.cnpccar.api.VehicleAdapter.*;
import bin.cnpccar.api.VehicleEvents;
import bin.cnpccar.api.VehicleResult;
import bin.cnpccar.config.VehicleConfig;
import bin.cnpccar.core.VehicleCore;
import bin.cnpccar.core.VehicleRegistry;
import bin.cnpccar.core.VehicleCore.Context;
import java.util.*;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraftforge.common.MinecraftForge;
import noppes.npcs.entity.EntityNPCInterface;

/** Arbitrates stations and deferred validity. Actual weapons, projectiles and physics stay native. */
public final class VehicleCombat {
    private final TargetAcquisition targets=new TargetAcquisition();
    public final AmmunitionSystem ammunition=new AmmunitionSystem();
    private Context current;
    public Entity target(EntityNPCInterface npc){
        if(current==null)return null;for(WeaponStation state:current.stations.values())if(npc.getUniqueID().equals(state.operator)&&state.target!=null)return current.level().getEntityFromUuid(state.target);return null;
    }
    public boolean hasTarget(EntityNPCInterface npc){return target(npc)!=null;}
    /** Optional Gun integration reads a live authorized target; it never changes NPC AI or ally protection. */
    public static EntityLivingBase gunTarget(EntityNPCInterface npc,Entity victim){
        if(!(victim instanceof EntityLivingBase)||!VehicleCore.managed(npc,npc.getRidingEntity()))return null;
        Context c=VehicleCore.INSTANCE.riding(npc);if(c==null)return null;VehicleConfig config=VehicleCore.data(npc).config(c.description.category());
        for(Station station:c.description.stations()){WeaponStation state=c.stations.get(station.id());
            if(state!=null&&npc.getUniqueID().equals(state.operator)&&victim.getUniqueID().equals(state.target)&&permitted(c,npc,station,config)&&TargetAcquisition.eligible(c,npc,station,config,victim,false))return (EntityLivingBase)victim;
        }return null;
    }
    public static boolean permitted(Context c,EntityNPCInterface npc,Station station,VehicleConfig config){return VehicleRegistry.root(npc.getRidingEntity())==c.vehicle&&c.occupants.contains(npc)&&permitted(c.seat(npc),station,config);}
    public static boolean permitted(Seat seat,Station station,VehicleConfig config){
        return seat!=null&&config.bool("weapons")&&config.stationEnabled(station.id())&&(!seat.driver()||config.bool("driverWeapons"))
            &&(station.seats().contains(seat.id())&&(!seat.driver()||station.driverAllowed())||config.bool("remoteWeapons")&&station.remoteAllowed());
    }
    private void assign(Context c,Station station,WeaponStation state,EntityNPCInterface npc,Entity target){
        Entity old=state.target==null?null:c.level().getEntityFromUuid(state.target);UUID operator=npc==null?null:npc.getUniqueID(),next=target==null?null:target.getUniqueID();
        if(Objects.equals(state.operator,operator)&&Objects.equals(state.target,next))return;targets.releaseStation(station.id());
        Entity previous=state.operator==null?null:c.level().getEntityFromUuid(state.operator);if(previous instanceof EntityNPCInterface)c.adapter.releaseAim(c.vehicle,station,(EntityNPCInterface)previous);
        state.generation++;state.request++;state.pending=false;state.operator=operator;state.target=next;
        if(npc!=null||old!=null){EntityNPCInterface owner=npc!=null?npc:c.occupants.stream().findFirst().orElse(null);if(owner!=null)MinecraftForge.EVENT_BUS.post(new VehicleEvents.TargetChanged(c.vehicle,owner,station.id(),old,target));}
    }
    public void release(Context c,EntityNPCInterface npc){
        targets.release(npc);for(Station station:c.description.stations()){WeaponStation state=c.stations.get(station.id());if(state!=null&&npc.getUniqueID().equals(state.operator))assign(c,station,state,null,null);}
    }
    public void releaseAll(Context c){
        for(EntityNPCInterface npc:new ArrayList<>(c.occupants))release(c,npc);
        // Also revoke operators whose NPC unloaded before the occupants list could be rebuilt.
        for(WeaponStation state:c.stations.values()){state.generation++;state.request++;state.pending=false;state.operator=null;state.target=null;}
        targets.clear();ammunition.clear();current=null;
    }
    public void tick(Context c){
        current=c;Set<String> ids=new HashSet<>();for(Station s:c.description.stations())ids.add(s.id());
        c.stations.entrySet().removeIf(e->{if(ids.contains(e.getKey()))return false;targets.releaseStation(e.getKey());e.getValue().generation++;e.getValue().request++;e.getValue().pending=false;return true;});
        targets.scan(c);ammunition.tick(c);Set<UUID> assigned=new HashSet<>();Entity common=null;
        for(Station station:c.description.stations()){
            WeaponStation state=c.stations.computeIfAbsent(station.id(),id->new WeaponStation());
            EntityNPCInterface npc=c.occupants.stream().filter(n->permitted(c,n,station,VehicleCore.data(n).config(c.description.category()))).findFirst().orElse(null);
            if(npc==null){assign(c,station,state,null,null);if(!state.pending)state.status="NO_OPERATOR";continue;}
            VehicleConfig config=VehicleCore.data(npc).config(c.description.category());long now=c.level().getTotalWorldTime();Entity target=state.target==null?null:c.level().getEntityFromUuid(state.target);
            boolean retain=target!=null&&TargetAcquisition.eligible(c,npc,station,config,target,false,false)&&(config.bool("sharedTarget")||!assigned.contains(target.getUniqueID()));
            if(!npc.getUniqueID().equals(state.operator)||now>=state.nextSearch||state.target!=null&&!retain){
                Entity preferred=c.target!=null?c.target:!config.bool("independentTargets")?common:null;
                if(preferred==null&&config.choice("priority").equals("DESIGNATED"))preferred=npc.getAttackTarget();
                if(!npc.getUniqueID().equals(state.operator)){assign(c,station,state,npc,null);target=null;retain=false;}
                TargetAcquisition.Selection selection=targets.select(c,npc,station,config,assigned,preferred,state.generation);
                // Search needs LOS (and an arc except for fixed-wing); retention needs basic validity.
                if(!retain||!selection.pending()&&selection.target()!=null)target=selection.target();
                state.nextSearch=now+(selection.pending()?5:config.integer("searchInterval"));
                assign(c,station,state,npc,target);
            }
            if(target==null){if(!state.pending)state.status="NO_TARGET";continue;}assigned.add(target.getUniqueID());if(common==null)common=target;
        }
        // All targets are assigned before adapters arbitrate a shared native turret mechanism.
        for(Station station:c.description.stations()){
            WeaponStation state=c.stations.get(station.id());if(state.operator==null||state.target==null)continue;
            Entity operator=c.level().getEntityFromUuid(state.operator);if(!(operator instanceof EntityNPCInterface)||!VehicleCore.validNpc((EntityNPCInterface)operator)){assign(c,station,state,null,null);continue;}
            EntityNPCInterface npc=(EntityNPCInterface)operator;Entity target=c.level().getEntityFromUuid(state.target);VehicleConfig config=VehicleCore.data(npc).config(c.description.category());
            if(!permitted(c,npc,station,config)){assign(c,station,state,null,null);continue;}long now=c.level().getTotalWorldTime();int cost=c.adapter.shotCost(c.vehicle,station);
            if(!state.pending&&!config.bool("infinite")&&!config.choice("source").equals("DIRECT")&&AmmunitionSystem.available(c,npc,station,config)<cost){
                state.status="NO_AMMUNITION";if(now>=state.nextFire){state.nextFire=now+20;AmmunitionSystem.empty(c,npc,target,config);}assign(c,station,state,npc,null);continue;
            }
            if(!TargetAcquisition.eligible(c,npc,station,config,target,true)){if(!state.pending)state.status="INVALID_TARGET_OR_RANGE";continue;}
            c.adapter.aim(c.vehicle,station,npc,target,config.stationNumber(station.id(),"precision"));
            if(!state.pending&&now<state.nextFire){state.status="CAR_INTERVAL";continue;}
            if(!c.adapter.ready(c.vehicle,station)){
                if(!state.pending)state.status="NATIVE_NOT_READY";if(!state.pending&&!AmmunitionSystem.bypass(config)&&now%20==0)c.adapter.reload(c.vehicle,station);continue;
            }
            if(!state.pending&&now>=state.nextFire){VehicleResult result=fire(c,npc,station.id(),false);if(!result.success())state.status=result.code();}else if(!state.pending)state.status="CAR_INTERVAL";
        }
    }
    public VehicleResult fire(Context c,EntityNPCInterface npc,String stationId,boolean freeShot){
        if(!VehicleCore.validNpc(npc)||VehicleRegistry.root(npc.getRidingEntity())!=c.vehicle||!c.adapter.valid(c.vehicle))return VehicleResult.fail("INVALID_SHOOTER");
        c.description=c.adapter.describe(c.vehicle);Station station=c.description.stations().stream().filter(s->s.id().equals(stationId)).findFirst().orElse(null);if(station==null)return VehicleResult.fail("STATION_NOT_FOUND");
        VehicleConfig config=VehicleCore.data(npc).config(c.description.category());if(!permitted(c,npc,station,config))return VehicleResult.fail("STATION_PERMISSION");
        WeaponStation state=c.stations.computeIfAbsent(stationId,id->new WeaponStation());Entity target=c.target!=null?c.target:state.target==null?npc.getAttackTarget():c.level().getEntityFromUuid(state.target);target=VehicleRegistry.root(target);
        if(!TargetAcquisition.eligible(c,npc,station,config,target,true))return VehicleResult.fail("INVALID_TARGET_OR_RANGE");
        long now=c.level().getTotalWorldTime();if(state.pending||now<state.nextFire)return VehicleResult.fail("COOLDOWN_OR_PENDING");
        boolean bypass=freeShot||AmmunitionSystem.bypass(config);int cost=c.adapter.shotCost(c.vehicle,station);if(bypass&&!station.noConsume())return VehicleResult.fail("NO_CONSUME_UNSUPPORTED");
        if(!freeShot&&!config.bool("infinite")&&!config.choice("source").equals("DIRECT")&&AmmunitionSystem.available(c,npc,station,config)<cost)return VehicleResult.fail("NO_AMMUNITION");
        c.adapter.aim(c.vehicle,station,npc,target,config.stationNumber(stationId,"precision"));if(!c.adapter.ready(c.vehicle,station))return VehicleResult.fail("NATIVE_NOT_READY");
        if(MinecraftForge.EVENT_BUS.post(new VehicleEvents.BeforeFire(c.vehicle,npc,stationId,target,bypass)))return VehicleResult.fail("CANCELED");
        boolean pool=!freeShot&&!config.bool("infinite")&&config.choice("source").equals("POOL");
        if(pool&&MinecraftForge.EVENT_BUS.post(new VehicleEvents.AmmoConsume(c.vehicle,npc,stationId,cost)))return VehicleResult.fail("AMMO_CONSUME_CANCELED");
        assign(c,station,state,npc,target);long generation=c.generation,stationGeneration=state.generation,revision=VehicleCore.data(npc).revision;
        state.pending=true;state.status="SUBMITTED";long request=++state.request;state.nextFire=now+(long)config.stationNumber(stationId,"fireInterval");final Entity actualTarget=target;
        Shot shot=new Shot(npc,target,TargetAcquisition.aim(target),config.stationNumber(stationId,"spread"),bypass,()->
            VehicleCore.validNpc(npc)&&!c.vehicle.isDead&&c.adapter.valid(c.vehicle)&&generation==c.generation&&stationGeneration==state.generation&&request==state.request&&revision==VehicleCore.data(npc).revision
            &&VehicleRegistry.root(npc.getRidingEntity())==c.vehicle&&c.occupants.contains(npc)
            &&c.adapter.describe(c.vehicle).stations().stream().anyMatch(s->s.id().equals(station.id())&&s.weaponId().equals(station.weaponId()))
            &&permitted(c,npc,station,config)&&TargetAcquisition.eligible(c,npc,station,config,actualTarget,true));
        FireResult result=c.adapter.fire(c.vehicle,station,shot,completed->{
            if(!VehicleCore.server(npc))throw new IllegalStateException("Native shot completion must run on server thread");
            if(state.request!=request)return;state.pending=false;state.status=completed.code();if(!completed.accepted())return;
            if(pool)AmmunitionSystem.consumePool(c,npc,station,config,cost);ammunition.fired(c,npc,station,actualTarget);
            MinecraftForge.EVENT_BUS.post(new VehicleEvents.AfterFire(c.vehicle,npc,stationId,pool?cost:completed.consumed()));
        });
        if(!result.accepted()){state.pending=false;state.status=result.code();return VehicleResult.fail(result.code());}return new VehicleResult(true,result.code());
    }
}
