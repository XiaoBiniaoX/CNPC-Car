package bin.cnpccar.combat;

import bin.cnpccar.api.VehicleAdapter.*;
import bin.cnpccar.api.VehicleResult;
import bin.cnpccar.config.VehicleConfig;
import bin.cnpccar.core.*;
import bin.cnpccar.core.VehicleCore.Context;
import bin.cnpccar.passenger.PassengerSystem;
import bincnpc.gun.common.combat.CombatContext;
import bincnpc.gun.common.combat.CombatService;
import java.util.*;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.projectile.EntityArrow;
import net.minecraft.entity.projectile.EntityFireball;
import net.minecraft.entity.projectile.EntityThrowable;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import noppes.npcs.entity.EntityNPCInterface;

/** NPC + registered vehicle + station pools; adapters alone own native resource mutations. */
public final class AmmunitionSystem {
    private static final class Hit {final UUID target,npc;Hit(UUID t,UUID n){target=t;npc=n;}@Override public boolean equals(Object o){if(!(o instanceof Hit))return false;Hit h=(Hit)o;return target.equals(h.target)&&npc.equals(h.npc);}@Override public int hashCode(){return Objects.hash(target,npc);}}
    private static final class Credit {final String station;final long until;Credit(String s,long u){station=s;until=u;}}
    private final Map<Hit,Credit> credits=new HashMap<>();private final Set<UUID> counted=new HashSet<>();
    public void clear(){credits.clear();counted.clear();}
    private static String key(Context c,Station s){return c.description.id()+"/"+s.id();}
    public static boolean bypass(VehicleConfig config){return config.bool("infinite")||!config.choice("source").equals("NATIVE");}
    public static boolean managedBypass(Context c,Station station){
        c.description=c.adapter.describe(c.vehicle);EntityNPCInterface npc=c.occupants.stream().filter(n->VehicleCore.managed(n,c.vehicle)&&VehicleCombat.permitted(c,n,station,VehicleCore.data(n).config(c.description.category()))).findFirst().orElse(null);
        return npc!=null&&station.noConsume()&&bypass(VehicleCore.data(npc).config(c.description.category()));
    }
    public static int available(Context c,EntityNPCInterface npc,Station station,VehicleConfig config){
        if(config.bool("infinite"))return Integer.MAX_VALUE;switch(config.choice("source")){case "DIRECT":return config.integer("fakeFull");case "POOL":return VehicleCore.data(npc).pools.computeIfAbsent(key(c,station),k->config.integer("poolCapacity"));default:return c.adapter.ammunition(c.vehicle,station);}
    }
    public static void consumePool(Context c,EntityNPCInterface npc,Station station,VehicleConfig config,int amount){if(!config.bool("infinite")&&config.choice("source").equals("POOL"))VehicleCore.data(npc).pools.compute(key(c,station),(k,v)->Math.max(0,(v==null?config.integer("poolCapacity"):v)-amount));}
    public static VehicleResult replenish(Context c,EntityNPCInterface npc,Station station,VehicleConfig config,int amount){
        if(config.bool("infinite")||config.choice("source").equals("DIRECT"))return VehicleResult.ok();
        if(config.choice("source").equals("NATIVE"))return c.adapter.replenish(c.vehicle,station,amount,config.integer("supplyLimit"));
        int current=available(c,npc,station,config);VehicleCore.data(npc).pools.put(key(c,station),(int)Math.min(Math.min(config.integer("poolCapacity"),config.integer("supplyLimit")),(long)current+amount));return VehicleResult.ok();
    }
    public void tick(Context c){
        long now=c.level().getTotalWorldTime();credits.entrySet().removeIf(e->e.getValue().until<now);counted.removeIf(id->c.level().getEntityFromUuid(id)==null);
        for(EntityNPCInterface npc:c.occupants){NpcVehicleData data=VehicleCore.data(npc);VehicleConfig config=data.config(c.description.category());
            if(!config.bool("timedSupply")||config.bool("infinite")||config.choice("source").equals("DIRECT")){data.nextSupply=0;continue;}
            if(data.nextSupply==0)data.nextSupply=now+config.integer("supplySeconds")*20L;if(now<data.nextSupply)continue;data.nextSupply=now+config.integer("supplySeconds")*20L;
            for(Station s:c.description.stations())if(VehicleCombat.permitted(c,npc,s,config)){VehicleResult result=replenish(c,npc,s,config,config.integer("supplyAmount"));if(!result.success())c.stations.computeIfAbsent(s.id(),k->new WeaponStation()).status=result.code();}
        }
    }
    public void fired(Context c,EntityNPCInterface npc,Station station,Entity target){credits.put(new Hit(target.getUniqueID(),npc.getUniqueID()),new Credit(station.id(),c.level().getTotalWorldTime()+1200));}
    private static EntityNPCInterface shooter(Entity entity){
        if(entity instanceof EntityNPCInterface)return (EntityNPCInterface)entity;Entity owner=null;
        if(entity instanceof EntityArrow)owner=((EntityArrow)entity).shootingEntity;else if(entity instanceof EntityFireball)owner=((EntityFireball)entity).shootingEntity;else if(entity instanceof EntityThrowable)owner=((EntityThrowable)entity).getThrower();
        return owner instanceof EntityNPCInterface?(EntityNPCInterface)owner:null;
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)public static void killed(LivingDeathEvent event){
        if(event.isCanceled()||!VehicleCore.server(event.getEntityLiving()))return;
        EntityNPCInterface killer=shooter(event.getSource().getTrueSource());if(killer==null)killer=shooter(event.getSource().getImmediateSource());if(killer==null)return;
        Context c=VehicleCore.INSTANCE.riding(killer);if(c==null||!c.occupants.contains(killer))return;AmmunitionSystem ammo=c.combat.ammunition;Credit credit=ammo.credits.get(new Hit(event.getEntityLiving().getUniqueID(),killer.getUniqueID()));
        if(credit==null||credit.until<c.level().getTotalWorldTime()||!ammo.counted.add(event.getEntityLiving().getUniqueID()))return;
        VehicleConfig config=VehicleCore.data(killer).config(c.description.category());Station s=c.description.stations().stream().filter(v->v.id().equals(credit.station)).findFirst().orElse(null);
        if(s==null||!config.bool("killSupply")||!VehicleCombat.permitted(c,killer,s,config))return;VehicleResult result=replenish(c,killer,s,config,config.integer("killAmount"));if(!result.success())c.stations.computeIfAbsent(s.id(),k->new WeaponStation()).status=result.code();
    }
    public static void empty(Context c,EntityNPCInterface npc,Entity target,VehicleConfig config){
        if(target==null)return;
        switch(config.choice("empty")){
            case "DISMOUNT":if(CombatService.usableGun(new CombatContext(npc))&&PassengerSystem.exit(npc).success()&&target instanceof EntityLivingBase)npc.setAttackTarget((EntityLivingBase)target);break;
            case "RAM":if(c.description.has(Capability.GROUND)&&c.description.has(Capability.RAM)&&c.driver==npc)c.driverControl.escape(c,target.getPositionVector(),60);break;
            case "PANIC":case "RETREAT":
                if(c.driver!=npc||!c.description.has(Capability.DRIVER))return;Vec3d away=c.vehicle.getPositionVector().subtract(target.getPositionVector());
                if(Math.hypot(away.x,away.z)<.1){double heading=Math.toRadians(c.adapter.heading(c.vehicle));away=new Vec3d(Math.sin(heading),0,-Math.cos(heading));}
                Vec3d point=c.vehicle.getPositionVector().add(new Vec3d(away.x,0,away.z).normalize().scale(16));
                if(config.choice("empty").equals("PANIC"))point=c.vehicle.getPositionVector().add(point.subtract(c.vehicle.getPositionVector()).rotateYaw((float)Math.toRadians(npc.getRNG().nextInt(61)-30)));
                c.driverControl.escape(c,point,100);break;
            default:break;
        }
    }
}
