package bin.cnpccar.passenger;

import bin.cnpccar.api.VehicleAdapter.*;
import bin.cnpccar.api.VehicleEvents;
import bin.cnpccar.api.VehicleResult;
import bin.cnpccar.config.VehicleConfig;
import bin.cnpccar.core.*;
import bin.cnpccar.core.VehicleCore.Context;
import java.util.*;
import net.minecraft.block.state.IBlockState;
import net.minecraft.block.material.Material;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.*;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.EntityMountEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import noppes.npcs.entity.EntityNPCInterface;
import noppes.npcs.roles.RoleFollower;

/** Native seats remain authoritative. All operations are serialized on the server thread. */
public final class PassengerSystem {
    public static final double RANGE=50;
    private static final Set<UUID> LEAVING=new HashSet<>();
    private PassengerSystem(){}
    public static VehicleResult enter(EntityNPCInterface npc,Entity entity,String requestedSeat,boolean driving){
        if(!VehicleCore.validNpc(npc)||!VehicleCore.server(entity))return VehicleResult.fail("INVALID_ENTITY_OR_THREAD");
        Context c=VehicleCore.INSTANCE.context(entity);if(c==null)return VehicleResult.fail("UNSUPPORTED_VEHICLE");Entity vehicle=c.vehicle;
        if(npc.world!=vehicle.world||npc.getDistanceSq(vehicle)>RANGE*RANGE)return VehicleResult.fail("DIMENSION_OR_DISTANCE");
        c.description=c.adapter.describe(vehicle);VehicleConfig config=VehicleCore.data(npc).config(c.description.category());
        if(driving&&(!c.description.has(Capability.DRIVER)||!config.bool("drive")))return VehicleResult.fail("NPC_DRIVING_UNAVAILABLE");
        Seat seat=chooseSeat(c.description.seats(),npc.getUniqueID(),requestedSeat,driving);if(seat==null)return VehicleResult.fail("NO_AVAILABLE_SEAT");
        Entity ride=VehicleRegistry.root(npc.getRidingEntity());
        if(ride!=null&&ride!=vehicle)return VehicleResult.fail("ALREADY_IN_OTHER_VEHICLE");
        if(ride==vehicle&&npc.getUniqueID().equals(seat.occupant())){VehicleCore.INSTANCE.bind(npc,c,seat);return VehicleResult.ok();}
        if(MinecraftForge.EVENT_BUS.post(new VehicleEvents.Enter(vehicle,npc,seat.id())))return VehicleResult.fail("CANCELED");
        // Native change-seat operations may dismount first; allow only this explicitly authorized operation.
        LEAVING.add(npc.getUniqueID());boolean entered;
        try{entered=c.adapter.enter(vehicle,npc,seat.id());}finally{LEAVING.remove(npc.getUniqueID());}
        if(!entered)return VehicleResult.fail("NATIVE_ENTER_REJECTED");
        c.description=c.adapter.describe(vehicle);Seat actual=c.seat(npc);
        if(VehicleRegistry.root(npc.getRidingEntity())!=vehicle||actual==null||!actual.id().equals(seat.id())){exit(npc);return VehicleResult.fail("NATIVE_SEAT_MISMATCH");}
        npc.getNavigator().clearPath();VehicleCore.INSTANCE.bind(npc,c,actual);return VehicleResult.ok();
    }
    public static Seat chooseSeat(List<Seat> seats,UUID npc,String requestedSeat,boolean driving){
        return seats.stream().filter(s->s.npcAllowed()&&(!driving||s.driver())&&(requestedSeat==null||requestedSeat.isEmpty()||s.id().equals(requestedSeat))&&(s.occupant()==null||s.occupant().equals(npc)))
            .min(Comparator.<Seat>comparingInt(s->s.occupant()==null?1:0).thenComparing(Seat::driver)).orElse(null);
    }
    public static VehicleResult exit(EntityNPCInterface npc){
        if(!VehicleCore.validNpc(npc))return VehicleResult.fail("INVALID_NPC_OR_THREAD");Context c=VehicleCore.INSTANCE.riding(npc);
        if(c==null)return VehicleResult.fail("NOT_IN_SUPPORTED_VEHICLE");Vec3d safe=safeExit(npc,c.vehicle);if(safe==null)return VehicleResult.fail("NO_SAFE_EXIT");
        if(MinecraftForge.EVENT_BUS.post(new VehicleEvents.Exit(c.vehicle,npc)))return VehicleResult.fail("CANCELED");
        LEAVING.add(npc.getUniqueID());try{npc.dismountRidingEntity();}finally{LEAVING.remove(npc.getUniqueID());}
        if(npc.getRidingEntity()!=null)return VehicleResult.fail("NATIVE_EXIT_REJECTED");
        npc.setPositionAndUpdate(safe.x,safe.y,safe.z);VehicleCore.INSTANCE.forget(npc,false);return VehicleResult.ok();
    }
    public static VehicleResult unbind(EntityNPCInterface npc){if(!VehicleCore.validNpc(npc))return VehicleResult.fail("INVALID_NPC_OR_THREAD");VehicleCore.INSTANCE.forget(npc,true);return VehicleResult.ok();}
    public static Vec3d safeExit(EntityNPCInterface npc,Entity entity){
        Entity vehicle=VehicleRegistry.root(entity);WorldServer world=(WorldServer)npc.world;AxisAlignedBB bounds=vehicle.getEntityBoundingBox();
        double radius=Math.max(bounds.maxX-bounds.minX,bounds.maxZ-bounds.minZ)*.5+npc.width+1;
        for(int ring=0;ring<3;ring++)for(int angle=0;angle<16;angle++){
            double radians=angle*Math.PI/8,x=vehicle.posX+Math.cos(radians)*(radius+ring*2),z=vehicle.posZ+Math.sin(radians)*(radius+ring*2);
            for(int dy=2;dy>=-4;dy--){
                BlockPos feet=new BlockPos(x,bounds.minY+dy,z);if(feet.getY()<=0||feet.getY()>=world.getHeight()-2||!world.isBlockLoaded(feet,false))continue;
                IBlockState floor=world.getBlockState(feet.down()),state=world.getBlockState(feet);
                if(!floor.isSideSolid(world,feet.down(),EnumFacing.UP)||floor.getBlock()==Blocks.MAGMA||floor.getBlock()==Blocks.CACTUS||state.getBlock()==Blocks.FIRE||state.getMaterial().isLiquid()||floor.getMaterial()==Material.LAVA)continue;
                Vec3d position=new Vec3d(x,feet.getY(),z);AxisAlignedBB body=npc.getEntityBoundingBox().offset(position.subtract(npc.getPositionVector()));
                if(world.isAreaLoaded(new BlockPos(body.minX,body.minY,body.minZ),new BlockPos(body.maxX,body.maxY,body.maxZ),false)&&world.getCollisionBoxes(npc,body).isEmpty()&&!world.containsAnyLiquid(body)&&!body.intersects(bounds))return position;
            }
        }return null;
    }
    public static boolean playerAllowed(Entity entity,EntityPlayer player){
        Context c=VehicleCore.INSTANCE.context(entity);if(c==null)return true;
        // Native bodies often carry only seat entities. Read the actual occupants from Description.
        c.description=c.adapter.describe(c.vehicle);
        for(Seat seat:c.description.seats()){Entity passenger=seat.occupant()==null?null:c.level().getEntityFromUuid(seat.occupant());if(passenger instanceof EntityNPCInterface){
            EntityNPCInterface npc=(EntityNPCInterface)passenger;VehicleConfig config=VehicleCore.data(npc).config(c.description.category());
            if(!config.bool("hostilePlayers")&&npc.getFaction()!=null&&npc.getFaction().isAggressiveToPlayer(player))return false;
        }}return true;
    }
    public static boolean mayEject(Entity passenger){
        if(!(passenger instanceof EntityNPCInterface)||!passenger.isEntityAlive()||passenger.isDead||LEAVING.contains(passenger.getUniqueID()))return true;
        EntityNPCInterface npc=(EntityNPCInterface)passenger;Context c=VehicleCore.INSTANCE.riding(npc);
        return c==null||!VehicleCore.managed(npc,c.vehicle)||VehicleCore.data(npc).config(c.description.category()).bool("ejectable");
    }
    @SubscribeEvent public static void mount(EntityMountEvent event){
        if(event.getWorldObj().isRemote)return;Entity mounted=event.getEntityBeingMounted();if(mounted==null)return;
        if(event.isMounting()&&event.getEntityMounting() instanceof EntityPlayer&&!playerAllowed(mounted,(EntityPlayer)event.getEntityMounting()))event.setCanceled(true);
        else if(event.isDismounting()&&!mounted.isDead&&!VehicleRegistry.root(mounted).isDead&&!mayEject(event.getEntityMounting()))event.setCanceled(true);
    }
    public static void follow(EntityNPCInterface npc){
        if(!(npc.roleInterface instanceof RoleFollower))return;RoleFollower follower=(RoleFollower)npc.roleInterface;
        if(!follower.hasOwner()||!follower.isFollowing||follower.getDays()<=0)return;EntityPlayer player=follower.getOwner();
        if(player==null||player.world!=npc.world||npc.getAttackTarget()!=null||npc.isInteracting()||npc.ais.animationType==1)return;
        Context c=VehicleCore.INSTANCE.context(player.getRidingEntity());
        if(c==null||npc.getDistanceSq(c.vehicle)>256||!VehicleCore.data(npc).config(c.description.category()).bool("autoBoard"))return;enter(npc,c.vehicle,"",false);
    }
    public static void tick(Context c){
        Entity previous=c.driver;c.driver=null;
        for(Seat seat:c.description.seats())if(seat.driver()&&seat.occupant()!=null){c.driver=c.level().getEntityFromUuid(seat.occupant());if(c.driver!=null)break;}
        if(c.driver==null&&c.description.has(Capability.DRIVER))for(EntityNPCInterface npc:new ArrayList<>(c.occupants)){
            VehicleConfig config=VehicleCore.data(npc).config(c.description.category());if(!config.bool("drive")||!config.bool("replaceDriver")||!c.driverControl.hasGoal(c,npc))continue;
            if(enter(npc,c.vehicle,"",true).success()){c.driver=npc;break;}
        }
        if(previous!=c.driver){c.generation++;if(previous instanceof EntityNPCInterface)c.driverControl.release(c,(EntityNPCInterface)previous);MinecraftForge.EVENT_BUS.post(new VehicleEvents.DriverChanged(c.vehicle,previous,c.driver));}
        long now=c.level().getTotalWorldTime();for(EntityNPCInterface npc:new ArrayList<>(c.occupants)){
            NpcVehicleData data=VehicleCore.data(npc);VehicleConfig config=data.config(c.description.category());
            if(c.driverControl.hasGoal(c,npc)||c.combat.hasTarget(npc))data.idleSince=-1;
            else if(config.choice("idle").equals("EXIT_10S")){if(data.idleSince<0)data.idleSince=now;if(now-data.idleSince>=200&&now%20==0)exit(npc);}else data.idleSince=-1;
        }
    }
}
