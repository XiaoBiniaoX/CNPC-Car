package bin.cnpccar.driver;

import bin.cnpccar.api.VehicleAdapter.*;
import bin.cnpccar.api.VehicleEvents;
import bin.cnpccar.api.VehicleResult;
import bin.cnpccar.config.VehicleConfig;
import bin.cnpccar.core.VehicleCore;
import bin.cnpccar.core.VehicleCore.Context;
import bin.cnpccar.core.VehicleRegistry;
import bin.cnpccar.combat.TargetAcquisition;
import bin.cnpccar.combat.VehicleCombat;
import bin.cnpccar.combat.WeaponStation;
import java.util.*;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.pathfinding.Path;
import net.minecraft.pathfinding.PathPoint;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraftforge.common.MinecraftForge;
import noppes.npcs.entity.EntityNPCInterface;

/** Produces native control intents only. Never changes a vehicle's position, velocity or physics. */
public final class DriverController {
    private final Navigation navigation=new Navigation();
    private EntityNPCInterface controlled;
    private double steering,lift;
    private Vec3d escape,holdingGoal,retreatGoal,retreatAnchor;
    private long escapeUntil,controlUntil;
    private Control requestedControl;
    private Entity retreatTarget,combatTarget;
    private boolean followingTask;
    private double combatDistance;
    public boolean followingTask(){return followingTask;}
    public boolean absoluteGoal(Context c,Vec3d goal){return followingTask||goal.equals(holdingGoal)||goal.equals(retreatGoal);}
    /** Passenger availability queries must not mutate the active driver's task/combat state. */
    public boolean hasGoal(Context c,EntityNPCInterface npc){
        return npc.ais.animationType!=1&&(taskGoal(c,npc)!=null||holdingGoal!=null||escape!=null&&c.level().getTotalWorldTime()<escapeUntil
            ||c.target!=null||npc.getAttackTarget()!=null||c.stations.values().stream().anyMatch(s->s.target!=null)
            ||npc.isFollower()&&npc.getOwner()!=null&&npc.getOwner().world==c.level()&&VehicleRegistry.root(npc.getOwner())!=c.vehicle);
    }
    public String status(){return navigation.status+(navigation.reason.isEmpty()?"":":"+navigation.reason);}
    private Vec3d taskGoal(Context c,EntityNPCInterface npc){
        if(c.destination!=null)return c.destination;
        if(npc.ais.getMovingType()==2&&!npc.ais.getMovingPath().isEmpty()){int[] p=npc.ais.getCurrentMovingPath();return new Vec3d(p[0]+.5,p[1],p[2]+.5);}
        Path path=npc.getNavigator().getPath();
        if(path!=null&&!path.isFinished()&&path.getFinalPathPoint()!=null){PathPoint p=path.getFinalPathPoint();return new Vec3d(p.x+.5,p.y,p.z+.5);}
        return null;
    }
    private Vec3d goal(Context c,EntityNPCInterface npc){
        combatDistance=0;followingTask=false;if(npc.ais.animationType==1)return null;Vec3d task=taskGoal(c,npc);
        Set<Entity> acquired=new LinkedHashSet<>();for(WeaponStation state:c.stations.values())if(state.target!=null)acquired.add(c.level().getEntityFromUuid(state.target));
        acquired.add(c.target);acquired.add(VehicleRegistry.root(npc.getAttackTarget()));VehicleConfig config=VehicleCore.data(npc).config(c.description.category());
        acquired.removeIf(target->{
            if(target==null||!target.isEntityAlive()||target.isDead||target.world!=c.level()||VehicleRegistry.root(target)==c.vehicle||target instanceof EntityPlayer&&((EntityPlayer)target).isSpectator())return true;
            if(c.description.stations().isEmpty())return c.vehicle.getDistanceSq(target)>config.number("searchRange")*config.number("searchRange");
            for(Station station:c.description.stations()){
                WeaponStation state=c.stations.get(station.id());if(state==null||state.operator==null)continue;Entity entity=c.level().getEntityFromUuid(state.operator);if(!(entity instanceof EntityNPCInterface))continue;
                EntityNPCInterface operator=(EntityNPCInterface)entity;VehicleConfig rules=VehicleCore.data(operator).config(c.description.category());
                if(VehicleCombat.permitted(c,operator,station,rules)&&TargetAcquisition.eligible(c,operator,station,rules,target,false,false))return false;
            }return true;
        });
        Entity target=acquired.contains(combatTarget)?combatTarget:acquired.stream().min(Comparator.comparingDouble(t->horizontalGap(c.description.bounds(),t.getPositionVector()))).orElse(null);
        if(target!=null&&engage(task!=null,target==combatTarget,horizontalGap(c.description.bounds(),target.getPositionVector())))combatTarget=target;
        else{combatTarget=null;retreatGoal=retreatAnchor=null;retreatTarget=null;}
        if(task!=null&&combatTarget==null){followingTask=true;return task;}
        if(escape!=null&&c.level().getTotalWorldTime()<escapeUntil)return escape;
        if(combatTarget!=null){
            if(c.description.category()==Category.AIRPLANE){
                Vec3d position=c.vehicle.getPositionVector(),targetPosition=target.getPositionVector();double speed=Math.hypot(c.vehicle.motionX,c.vehicle.motionZ);
                if(retreatTarget!=target)retreatGoal=null;
                if(retreatGoal!=null&&Navigation.horizontalDistance(position,retreatGoal)>Math.max(4,speed*2))return retreatGoal;
                retreatGoal=null;retreatTarget=null;
                double heading=Math.toRadians(c.adapter.heading(c.vehicle));Vec3d forward=new Vec3d(-Math.sin(heading),0,Math.cos(heading)),delta=targetPosition.subtract(position);
                // Fly clear after a close overrun; chasing a point inside the turning circle only produces an orbit.
                if(delta.dotProduct(forward)<0&&Math.hypot(delta.x,delta.z)<Math.max(32,speed*20)){
                    double range=Double.POSITIVE_INFINITY;
                    for(Station station:c.description.stations()){
                        WeaponStation state=c.stations.get(station.id());if(state==null||state.operator==null||!target.getUniqueID().equals(state.target))continue;
                        Entity operator=c.level().getEntityFromUuid(state.operator);if(!(operator instanceof EntityNPCInterface))continue;
                        VehicleConfig rules=VehicleCore.data((EntityNPCInterface)operator).config(c.description.category());if(!VehicleCombat.permitted(c,(EntityNPCInterface)operator,station,rules))continue;
                        double reach=Math.max(0,Math.min(rules.stationNumber(station.id(),"searchRange"),rules.stationNumber(station.id(),"maxRange"))-position.distanceTo(c.adapter.shotOrigin(c.vehicle,station)));
                        double height=position.y-TargetAcquisition.aim(target).y;range=Math.min(range,Math.sqrt(Math.max(0,reach*reach-height*height)));
                    }
                    double responseDistance=c.adapter.turnResponseDistance(c.vehicle)+(config.choice("turn").equals("SMOOTH")?speed*Math.ceil(1/.08):0);
                    double clear=Double.isFinite(range)?flyClearDistance(position.subtract(targetPosition),forward,c.description.turnRadius(),range,responseDistance):Math.max(64,speed*40);
                    if(clear>Math.max(4,speed*2)){retreatAnchor=targetPosition;retreatTarget=target;retreatGoal=position.add(forward.scale(clear));return retreatGoal;}
                }
                return targetPosition;
            }
            AxisAlignedBB hull=c.description.bounds();
            Vec3d toward=target.getPositionVector().subtract(c.vehicle.getPositionVector());toward=new Vec3d(toward.x,0,toward.z).normalize();
            combatDistance=Math.max(4,horizontalExtent(hull,c.vehicle.getPositionVector(),toward)+horizontalExtent(target.getEntityBoundingBox(),target.getPositionVector(),toward.scale(-1))+2);
            double firingDistance=Double.POSITIVE_INFINITY;
            for(Station station:c.description.stations()){
                WeaponStation state=c.stations.get(station.id());if(state==null||!target.getUniqueID().equals(state.target)||state.operator==null)continue;
                Entity operator=c.level().getEntityFromUuid(state.operator);if(!(operator instanceof EntityNPCInterface))continue;
                VehicleConfig rules=VehicleCore.data((EntityNPCInterface)operator).config(c.description.category());double minimum=rules.stationNumber(station.id(),"minRange");
                Vec3d origin=c.adapter.shotOrigin(c.vehicle,station);double vertical=origin.y-TargetAcquisition.aim(target).y;
                double stationDistance=Math.sqrt(Math.max(0,minimum*minimum-vertical*vertical))+origin.subtract(c.vehicle.getPositionVector()).dotProduct(toward);
                if(c.description.has(Capability.HOVER)){
                    Vec3d aim=TargetAcquisition.aim(target);double low=0,high=Math.max(0,Math.min(rules.stationNumber(station.id(),"searchRange"),rules.stationNumber(station.id(),"maxRange"))-origin.distanceTo(aim));
                    // Translating the aim forward tests the same native arc as moving the aircraft back.
                    if(!c.adapter.canAimAt(c.vehicle,station,(EntityNPCInterface)operator,aim)&&high>0&&c.adapter.canAimAt(c.vehicle,station,(EntityNPCInterface)operator,aim.add(toward.scale(high)))){
                        for(int i=0;i<8;i++){double middle=(low+high)/2;if(c.adapter.canAimAt(c.vehicle,station,(EntityNPCInterface)operator,aim.add(toward.scale(middle))))high=middle;else low=middle;}
                        stationDistance=Math.max(stationDistance,Navigation.horizontalDistance(c.vehicle.getPositionVector(),target.getPositionVector())+high);
                    }
                }
                firingDistance=Math.min(firingDistance,stationDistance);
            }
            if(Double.isFinite(firingDistance))combatDistance=Math.max(combatDistance,firingDistance);
            double closing=Math.max(0,new Vec3d(c.vehicle.posX-c.vehicle.prevPosX-target.posX+target.prevPosX,0,c.vehicle.posZ-c.vehicle.prevPosZ-target.posZ+target.prevPosZ).dotProduct(toward));
            double stopping=c.description.has(Capability.GROUND)||c.description.has(Capability.HOVER)?closing*(c.description.has(Capability.HOVER)?20:2)+closing*closing/.04:0;
            if(c.description.has(Capability.HOVER)||Navigation.horizontalDistance(c.vehicle.getPositionVector(),target.getPositionVector())<combatDistance+stopping||retreatGoal!=null&&Navigation.horizontalDistance(c.vehicle.getPositionVector(),retreatGoal)>1){
                // A rotor follows one moving standoff point instead of alternating retreat and pursuit.
                double radius=c.description.has(Capability.HOVER)?Math.max(combatDistance+stopping,retreatGoal!=null&&retreatTarget==target?Navigation.horizontalDistance(retreatGoal,retreatAnchor):0):retreatGoal==null||retreatTarget!=target?Math.max(combatDistance+3,Navigation.horizontalDistance(c.vehicle.getPositionVector(),target.getPositionVector())+stopping):Navigation.horizontalDistance(retreatGoal,retreatAnchor);
                retreatAnchor=target.getPositionVector();retreatTarget=target;double heading=Math.toRadians(c.adapter.heading(c.vehicle));retreatGoal=standoff(c.vehicle.getPositionVector(),retreatAnchor,new Vec3d(-Math.sin(heading),0,Math.cos(heading)),radius);
                return retreatGoal;
            }
            retreatGoal=null;retreatTarget=null;return target.getPositionVector();
        }
        if(task==null&&holdingGoal==null&&npc.isFollower()&&npc.getOwner()!=null&&npc.getOwner().world==c.level()&&VehicleRegistry.root(npc.getOwner())!=c.vehicle)return npc.getOwner().getPositionVector();
        return holdingGoal;
    }
    public static boolean engage(boolean hasTask,boolean sameTarget,double distance){return !hasTask||sameTarget||distance<=5;}
    public static double flyClearDistance(Vec3d away,Vec3d forward,double radius,double range,double responseDistance){
        double lateral=Math.abs(away.x*forward.z-away.z*forward.x)+radius,outer=Math.max(0,range-radius);
        // A turn's farthest point is its centre's target distance plus the native radius.
        // The existing SMOOTH steering ramp still travels before reaching the native turn rate.
        return Math.max(0,Math.sqrt(Math.max(0,outer*outer-lateral*lateral))-away.dotProduct(forward)-responseDistance);
    }
    public static double bearingTurn(Vec3d delta,Vec3d relativeVelocity,double speed,double radius){double squared=delta.x*delta.x+delta.z*delta.z;return squared>0&&speed>.01?(delta.x*relativeVelocity.z-delta.z*relativeVelocity.x)/squared*radius/speed:0;}
    public static double horizontalGap(AxisAlignedBB hull,Vec3d p){return Math.hypot(Math.max(0,Math.max(hull.minX-p.x,p.x-hull.maxX)),Math.max(0,Math.max(hull.minZ-p.z,p.z-hull.maxZ)));}
    public static double horizontalExtent(AxisAlignedBB hull,Vec3d origin,Vec3d direction){return Math.max(0,(direction.x>=0?hull.maxX-origin.x:hull.minX-origin.x)*direction.x+(direction.z>=0?hull.maxZ-origin.z:hull.minZ-origin.z)*direction.z);}
    public static boolean reached(AxisAlignedBB hull,double vehicleY,Vec3d p,boolean alignY){return horizontalGap(hull,p)<=.001&&(!alignY||Math.abs(vehicleY-p.y)<=1.5);}
    public static Vec3d standoff(Vec3d position,Vec3d target,Vec3d forward,double radius){
        Vec3d away=new Vec3d(position.x-target.x,0,position.z-target.z);if(Math.hypot(away.x,away.z)<.1)away=new Vec3d(-forward.x,0,-forward.z);if(Math.hypot(away.x,away.z)<.1)away=new Vec3d(0,0,-1);away=away.normalize().scale(radius);return new Vec3d(target.x+away.x,position.y,target.z+away.z);
    }
    public void escape(Context c,Vec3d point,long ticks){escape=point;escapeUntil=c.level().getTotalWorldTime()+ticks;navigation.clear();}
    public void release(Context c,EntityNPCInterface npc){
        if(controlled!=npc)return;c.adapter.releaseDriver(c.vehicle,npc);controlled=null;steering=lift=0;navigation.clear();escape=null;requestedControl=null;holdingGoal=null;retreatGoal=retreatAnchor=null;retreatTarget=combatTarget=null;followingTask=false;
    }
    public void releaseAll(Context c){if(controlled!=null)release(c,controlled);else navigation.clear();}
    public VehicleResult request(Context c,EntityNPCInterface npc,Control input){
        c.description=c.adapter.describe(c.vehicle);VehicleConfig config=VehicleCore.data(npc).config(c.description.category());Seat seat=c.seat(npc);
        if(!VehicleCore.managed(npc,c.vehicle)||!c.occupants.contains(npc)||seat==null||!c.description.has(Capability.DRIVER)||!config.bool("drive")||config.bool("driverSeatRequired")&&!seat.driver()
            ||c.description.seats().stream().anyMatch(s->s.driver()&&s.occupant()!=null&&!s.occupant().equals(npc.getUniqueID())))return VehicleResult.fail("DRIVER_PERMISSION");
        if(!c.description.has(Capability.AIR)&&(input.pitch()!=0||input.roll()!=0)||input.lift()!=0&&!c.description.has(Capability.AIR)&&!c.description.has(Capability.DIVE)
            ||input.hover()&&!c.description.has(Capability.HOVER)||input.throttle()<0&&!c.description.has(Capability.REVERSE))return VehicleResult.fail("CONTROL_UNSUPPORTED");
        if(controlled!=null&&controlled!=npc)release(c,controlled);navigation.clear();controlled=npc;requestedControl=input;controlUntil=c.level().getTotalWorldTime()+1;return VehicleResult.ok();
    }
    public void tick(Context c){
        boolean requested=requestedControl!=null&&c.level().getTotalWorldTime()<=controlUntil;EntityNPCInterface npc=requested&&c.occupants.contains(controlled)?controlled:c.driver instanceof EntityNPCInterface&&c.occupants.contains(c.driver)?(EntityNPCInterface)c.driver:null;
        if(npc==null&&c.driver==null)npc=c.occupants.stream().filter(n->!VehicleCore.data(n).config(c.description.category()).bool("driverSeatRequired")&&VehicleCore.data(n).config(c.description.category()).bool("drive")).findFirst().orElse(null);
        if(controlled!=null&&controlled!=npc)release(c,controlled);if(npc==null||!c.description.has(Capability.DRIVER))return;VehicleConfig config=VehicleCore.data(npc).config(c.description.category());
        if(!config.bool("drive")||!VehicleCore.validNpc(npc)||!VehicleCore.managed(npc,c.vehicle)||c.driver!=null&&c.driver!=npc||config.bool("driverSeatRequired")&&(c.seat(npc)==null||!c.seat(npc).driver())){release(c,npc);return;}
        if(requestedControl!=null){if(c.level().getTotalWorldTime()<=controlUntil){if(!MinecraftForge.EVENT_BUS.post(new VehicleEvents.DriverControl(c.vehicle,npc,requestedControl)))c.adapter.control(c.vehicle,npc,requestedControl,config.bool("freeEnergy"));else c.adapter.stop(c.vehicle);return;}requestedControl=null;}
        boolean wasTask=followingTask;Vec3d goal=goal(c,npc);if(wasTask!=followingTask)navigation.clear();controlled=npc;
        if(goal==null&&config.bool("groundHeightHold")&&c.description.has(Capability.AIR)&&!c.vehicle.onGround){
            holdAltitude(c,npc,config);return;
        }
        if(goal==null){Control hold=c.description.has(Capability.AIR)&&!c.vehicle.onGround?new Control(.6,0,0,automaticRoll(c),0,0,config.speedFraction(),false,c.description.has(Capability.HOVER),true):Control.STOP;if(!MinecraftForge.EVENT_BUS.post(new VehicleEvents.DriverControl(c.vehicle,npc,hold)))c.adapter.control(c.vehicle,npc,hold,config.bool("freeEnergy"));return;}
        Vec3d waypoint=navigation.waypoint(c,npc,goal,config),arrival=navigation.arrival==null?goal:navigation.arrival;boolean task=followingTask;
        double distance=task?horizontalGap(c.description.bounds(),goal):Navigation.horizontalDistance(c.vehicle.getPositionVector(),arrival),safe=task?0:goal.equals(retreatGoal)?c.description.has(Capability.HOVER)?0:1:combatDistance>0?combatDistance:2;
        boolean atGoal=task?reached(c.description.bounds(),c.vehicle.posY,goal,config.bool("alignPathY")):distance<=safe&&(!c.description.has(Capability.AIR)||waypoint!=null&&Math.abs(c.vehicle.posY-arrival.y)<=1.5);
        boolean movingPath=task&&c.destination==null&&npc.ais.getMovingType()==2&&npc.ais.getMovingPath().size()>1;
        if(atGoal&&task&&c.destination!=null){holdingGoal=arrival;c.destination=null;navigation.clear();}
        if(atGoal&&movingPath){npc.ais.incrementMovingPath();navigation.clear();}
        if(waypoint==null){
            if(config.bool("groundHeightHold")&&c.description.has(Capability.AIR)&&!c.vehicle.onGround)holdAltitude(c,npc,config);
            else{Control hold=c.description.has(Capability.AIR)&&!c.vehicle.onGround?new Control(.6,0,0,automaticRoll(c),0,0,fraction(config,c),false,c.description.has(Capability.HOVER),true):Control.STOP;if(!MinecraftForge.EVENT_BUS.post(new VehicleEvents.DriverControl(c.vehicle,npc,hold)))c.adapter.control(c.vehicle,npc,hold,config.bool("freeEnergy"));}
            return;
        }
        // Fixed-wing aircraft need tighter heading correction to intercept a nearby waypoint at speed.
        Vec3d delta=waypoint.subtract(c.vehicle.getPositionVector());boolean rotorCombat=c.description.has(Capability.HOVER)&&combatTarget!=null&&!task;
        Vec3d facing=rotorCombat?combatTarget.getPositionVector().subtract(c.vehicle.getPositionVector()):delta;
        if(task&&c.description.has(Capability.HOVER)){
            // Point native thrust along the existing position/velocity feedback, including sideways drift.
            facing=new Vec3d(delta.x,0,delta.z).normalize().scale(distance).subtract(new Vec3d(c.vehicle.motionX,0,c.vehicle.motionZ).scale(24));
        }
        double wanted=Math.toDegrees(Math.atan2(-facing.x,facing.z)),heading=c.adapter.heading(c.vehicle);double turn=Math.hypot(facing.x,facing.z)<.1?0:MathHelper.clamp(MathHelper.wrapDegrees(wanted-heading)/(c.description.category()==Category.AIRPLANE?20:60),-1,1);
        if(c.description.category()==Category.AIRPLANE&&combatTarget!=null&&!task&&!goal.equals(retreatGoal)){
            Vec3d targetDelta=combatTarget.getPositionVector().subtract(c.vehicle.getPositionVector());
            if(Math.abs(MathHelper.wrapDegrees(wanted-Math.toDegrees(Math.atan2(-targetDelta.x,targetDelta.z))))<1){
                Vec3d relativeVelocity=new Vec3d(combatTarget.posX-combatTarget.prevPosX-c.vehicle.posX+c.vehicle.prevPosX,0,combatTarget.posZ-combatTarget.prevPosZ-c.vehicle.posZ+c.vehicle.prevPosZ);
                turn=MathHelper.clamp(turn+bearingTurn(targetDelta,relativeVelocity,Math.hypot(c.vehicle.motionX,c.vehicle.motionZ),c.description.turnRadius()),-1,1);
            }
        }
        boolean recovering=navigation.status.equals("GROUND_RECOVERY");
        boolean reverse=recovering||!atGoal&&!c.description.has(Capability.AIR)&&Math.abs(turn)>.9&&c.description.has(Capability.REVERSE)&&goal.equals(retreatGoal);
        if(reverse)turn=-MathHelper.clamp(MathHelper.wrapDegrees(wanted+180-heading)/60,-1,1);
        if(recovering&&!Double.isNaN(navigation.recoveryHeading))turn=-MathHelper.clamp(MathHelper.wrapDegrees(navigation.recoveryHeading-heading)/60,-1,1);
        if(!recovering&&config.choice("turn").equals("SMOOTH"))steering+=MathHelper.clamp(turn-steering,-.08,.08);else steering=turn;double fraction=fraction(config,c);Control input;
        if(c.description.has(Capability.AIR)){
            boolean land=(task?distance==0:distance<=safe)&&config.bool("land")&&c.description.has(Capability.LAND),hover=atGoal&&!land&&config.bool("hover")&&c.description.has(Capability.HOVER);
            if(c.vehicle.onGround&&!config.bool("takeOff")){c.adapter.stop(c.vehicle);return;}
            double altitudeError=delta.y;
            if(config.bool("groundHeightHold")&&delta.y*(arrival.y-c.vehicle.posY)>0)altitudeError=Math.copySign(Math.max(Math.abs(delta.y),Math.abs(arrival.y-c.vehicle.posY)),delta.y);
            // Native wheel constraints can move an aircraft opposite to its motionY accumulator.
            double vertical=MathHelper.clamp(altitudeError/12-(c.vehicle.posY-c.vehicle.prevPosY)*2+c.adapter.altitudeTrim(c.vehicle),-config.number("descend"),config.number("climb"));lift+=MathHelper.clamp(vertical-lift,-.03,.03);
            double pitch=flightPitch(c.description.has(Capability.HOVER),distance,safe,steering,vertical);
            if(c.description.category()==Category.AIRPLANE&&combatTarget!=null&&!task&&!goal.equals(retreatGoal)&&Math.abs(MathHelper.wrapDegrees(wanted-heading))<3
                &&Math.abs(arrival.y-c.vehicle.posY)<1.5&&Math.abs(arrival.y-c.vehicle.posY-(c.vehicle.posY-c.vehicle.prevPosY)*20)<1.5){
                // Aim only on an established approach; height recovery and fly-clear legs retain priority.
                for(Station station:c.description.stations()){
                    WeaponStation state=c.stations.get(station.id());if(!station.driverAllowed()||state==null||state.operator==null||!combatTarget.getUniqueID().equals(state.target))continue;
                    Entity operator=c.level().getEntityFromUuid(state.operator);if(!(operator instanceof EntityNPCInterface))continue;
                    if(!VehicleCombat.permitted(c,(EntityNPCInterface)operator,station,VehicleCore.data((EntityNPCInterface)operator).config(c.description.category())))continue;
                    pitch=c.adapter.pitchToward(c.vehicle,station,TargetAcquisition.aim(combatTarget));break;
                }
            }
            if(c.description.has(Capability.HOVER)){
                double radians=Math.toRadians(heading),error=(-Math.sin(radians)*delta.x+Math.cos(radians)*delta.z)/Math.max(.001,Math.hypot(delta.x,delta.z))*Math.max(0,distance-safe);
                double targetSpeed=rotorCombat?-Math.sin(radians)*(combatTarget.posX-combatTarget.prevPosX)+Math.cos(radians)*(combatTarget.posZ-combatTarget.prevPosZ):0;
                double relativeSpeed=-Math.sin(radians)*c.vehicle.motionX+Math.cos(radians)*c.vehicle.motionZ-targetSpeed;
                pitch=rotorCombatPitch(error,relativeSpeed,targetSpeed);
            }
            input=new Control(land&&c.vehicle.onGround?0:.8,0,pitch,automaticRoll(c),steering,hover?0:lift,fraction,land&&c.vehicle.onGround,hover,config.choice("gear").equals("DOWN")||config.choice("gear").equals("AUTO")&&(land||c.vehicle.onGround));
        }else{
            double throttle=atGoal?0:reverse?(recovering?-.3:-1):1,slowdown=goal.equals(retreatGoal)?1:MathHelper.clamp((distance-safe)/Math.max(4,c.description.turnRadius()*2),.1,1);fraction*=Math.min(slowdown,1-Math.abs(steering)*.65);
            if(throttle!=0&&!recovering&&c.description.has(Capability.GROUND)&&!c.vehicle.isInWater()&&!navigation.driveClear(c,reverse,waypoint)){c.adapter.control(c.vehicle,npc,Control.STOP,config.bool("freeEnergy"));return;}
            double speed=Math.hypot(c.vehicle.motionX,c.vehicle.motionZ);boolean drift=config.choice("turn").equals("DRIFT")&&c.description.has(Capability.DRIFT)&&throttle>0&&Math.abs(steering)>.35&&speed>.15;
            double braking=MathHelper.clamp(speed*speed/(.04*Math.max(.5,distance-safe)),0,1);boolean brake=drift||atGoal||config.choice("braking").equals("GRADUAL")&&c.level().getTotalWorldTime()%10<Math.ceil(braking*10)&&speed>.03;
            double dive=c.description.has(Capability.DIVE)?MathHelper.clamp(delta.y/8,-1,1):0;input=new Control(throttle,steering,0,0,steering,dive,fraction,brake,false,true);
        }
        if(MinecraftForge.EVENT_BUS.post(new VehicleEvents.DriverControl(c.vehicle,npc,input))){c.adapter.stop(c.vehicle);return;}c.adapter.control(c.vehicle,npc,input,config.bool("freeEnergy")&&c.description.has(Capability.FUEL));
    }
    private void holdAltitude(Context c,EntityNPCInterface npc,VehicleConfig config){
        Vec3d target=navigation.altitudeHold(c,config);if(target==null){c.adapter.stop(c.vehicle);return;}
        double vertical=MathHelper.clamp((target.y-c.vehicle.posY)/12-(c.vehicle.posY-c.vehicle.prevPosY)*2+c.adapter.altitudeTrim(c.vehicle),-config.number("descend"),config.number("climb"));lift+=MathHelper.clamp(vertical-lift,-.03,.03);
        boolean hover=Math.abs(target.y-c.vehicle.posY)<=1.5&&Math.abs(c.vehicle.posY-c.vehicle.prevPosY)<.03&&config.bool("hover")&&c.description.has(Capability.HOVER);
        Control hold=new Control(.8,0,0,automaticRoll(c),0,hover?0:lift,fraction(config,c),false,hover,config.choice("gear").equals("DOWN")||config.choice("gear").equals("AUTO"));
        if(!MinecraftForge.EVENT_BUS.post(new VehicleEvents.DriverControl(c.vehicle,npc,hold)))c.adapter.control(c.vehicle,npc,hold,config.bool("freeEnergy")&&c.description.has(Capability.FUEL));
    }
    private static double fraction(VehicleConfig config,Context c){return c.description.has(Capability.SPEED_LIMIT)?config.speedFraction():1;}
    private static double automaticRoll(Context c){return c.description.category()==Category.AIRPLANE?c.adapter.levelRoll(c.vehicle):0;}
    /** Public stick-up positive pitch; rotor forward motion needs native positive X tilt. */
    public static double flightPitch(boolean rotor,double distance,double safe,double steering,double vertical){return rotor?(distance<=safe?0:-.35*(1-Math.abs(steering))*MathHelper.clamp((distance-safe)/20,0,1)):vertical;}
    public static double rotorCombatPitch(double forwardError,double relativeSpeed,double targetSpeed){return MathHelper.clamp(-forwardError/12+relativeSpeed*2-targetSpeed,-.35,.35);}
}
