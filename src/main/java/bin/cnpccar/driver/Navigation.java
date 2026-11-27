package bin.cnpccar.driver;

import bin.cnpccar.api.VehicleAdapter.*;
import bin.cnpccar.config.VehicleConfig;
import bin.cnpccar.core.VehicleCore;
import bin.cnpccar.core.VehicleRegistry;
import bin.cnpccar.core.VehicleCore.Context;
import bin.cnpccar.core.PureTasks;
import java.util.*;
import java.util.concurrent.Future;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.init.Blocks;
import net.minecraft.util.math.*;
import net.minecraft.world.World;
import top.npcpathfindinglegacy.pathfinding.*;
import noppes.npcs.entity.EntityNPCInterface;

/** Main-thread world sampling and route validation; workers receive immutable value snapshots only. */
public final class Navigation {
    private static long budgetTick=Long.MIN_VALUE;private static int samplesLeft,searchesLeft;
    private Capture capture;private Future<PlannedRoute> planning;private List<Vec3d> route=Collections.emptyList();private int index,failures;
    private Vec3d requested,lastProgress,recovery,blockedWaypoint,detourGoal;private long nextPlan,progressTick,retryAt,recoveryUntil;private boolean waterMode;
    private Vec3d progressWaypoint;private double closestGap;private long approachTick;
    double recoveryHeading=Double.NaN;
    public Vec3d arrival;public String status="IDLE",reason="";
    public void clear(){PureTasks.cancel(planning);planning=null;capture=null;route=Collections.emptyList();requested=null;lastProgress=recovery=blockedWaypoint=detourGoal=progressWaypoint=null;recoveryHeading=Double.NaN;index=failures=0;nextPlan=progressTick=retryAt=recoveryUntil=approachTick=0;status="IDLE";reason="";arrival=null;}
    public Vec3d waypoint(Context c,EntityNPCInterface npc,Vec3d goal,VehicleConfig config){
        long now=c.level().getTotalWorldTime();boolean water=c.description.has(Capability.WATER)&&c.vehicle.isInWater();
        if(requested==null||requested.squareDistanceTo(goal)>9||waterMode!=water){clear();requested=goal;waterMode=water;}arrival=goal;
        if(c.description.has(Capability.AIR))return air(c,goal,config);
        if(water||c.description.has(Capability.WATER)&&!c.description.has(Capability.GROUND))return water(c,goal,config);
        if(!c.description.has(Capability.GROUND)){status="MOVEMENT_UNSUPPORTED";return null;}
        if(detourGoal!=null){
            if(DriverController.horizontalGap(c.description.bounds(),detourGoal)==0){detourGoal=null;route=Collections.emptyList();PureTasks.cancel(planning);planning=null;capture=null;index=0;nextPlan=now;failures=0;retryAt=0;}
            else goal=detourGoal;
        }
        // Circling a route or task point is not progress unless the actual hull gets closer.
        boolean noApproach=false,turnBlocked=false;
        if(recovery==null&&(index<route.size()||c.driverControl.followingTask())){
            boolean routed=index<route.size();Vec3d point=routed?route.get(index):goal;double gap=DriverController.horizontalGap(c.description.bounds(),point);
            if(!point.equals(progressWaypoint)||gap<closestGap-.5){progressWaypoint=point;closestGap=gap;approachTick=now;}
            else if(gap>0&&now-approachTick>=100){noApproach=true;blockedWaypoint=point;if(detourGoal==null)detourGoal=point;}
            if(routed&&gap>0&&c.description.turnRadius()>0&&c.description.has(Capability.REVERSE)&&!config.choice("obstacle").equals("WAIT")){
                AxisAlignedBB hull=c.description.bounds();double heading=Math.toRadians(c.adapter.heading(c.vehicle)),dx=point.x-c.vehicle.posX,dz=point.z-c.vehicle.posZ;
                double forward=-Math.sin(heading)*dx+Math.cos(heading)*dz,lateral=Math.cos(heading)*dx+Math.sin(heading)*dz,radius=c.description.turnRadius();
                double reach=Math.hypot(Math.max(Math.abs(hull.minX-c.vehicle.posX),Math.abs(hull.maxX-c.vehicle.posX)),Math.max(Math.abs(hull.minZ-c.vehicle.posZ),Math.abs(hull.maxZ-c.vehicle.posZ)));
                // A route point inside even the hull's inner turning circle needs a safe shunt.
                if(Math.hypot(forward,Math.abs(lateral)-radius)<radius-reach){turnBlocked=true;blockedWaypoint=point;if(detourGoal==null)detourGoal=point;}
            }
        }else progressWaypoint=null;
        if(lastProgress==null){lastProgress=c.vehicle.getPositionVector();progressTick=now;}
        else if(recovery==null&&(blockedWaypoint!=null||now-progressTick>=100)){if(blockedWaypoint!=null||lastProgress.squareDistanceTo(c.vehicle.getPositionVector())<.25){
            route=Collections.emptyList();PureTasks.cancel(planning);planning=null;capture=null;nextPlan=now+40;failures++;reason=turnBlocked?"ROUTE_TURN_TOO_TIGHT":noApproach?"ROUTE_NO_APPROACH":"NO_PROGRESS";
            if(c.description.has(Capability.REVERSE)&&!config.choice("obstacle").equals("WAIT")){
                double heading=Math.toRadians(c.adapter.heading(c.vehicle));AxisAlignedBB hull=c.description.bounds();double length=Math.max(2,Math.max(hull.maxX-hull.minX,hull.maxZ-hull.minZ));
                double angle=blockedWaypoint==null||c.description.turnRadius()==0?0:MathHelper.clamp(MathHelper.wrapDegrees(Math.toDegrees(Math.atan2(c.vehicle.posX-blockedWaypoint.x,blockedWaypoint.z-c.vehicle.posZ))-Math.toDegrees(heading)),-60,60);
                length=Math.max(length,c.description.turnRadius()*Math.abs(Math.toRadians(angle)));
                // A rear obstacle can block a full manoeuvre while leaving room for a safe short shunt.
                for(double direction:new double[]{angle,-angle,0}){
                    for(double distance=length;distance>=2;distance=distance>2?Math.max(2,distance*.5):0){
                        double rotation=direction*distance/length;Vec3d back=backwardPoint(c,distance,rotation);
                        if(sweep(c,c.vehicle.getPositionVector(),back,false,true,true,rotation)){recovery=back;recoveryHeading=rotation==0?Double.NaN:Math.toDegrees(heading)+rotation;recoveryUntil=now+Math.max(100,(long)Math.ceil(distance/.08));break;}
                    }
                    if(recovery!=null)break;
                }
            }
            blockedWaypoint=null;
        }else{failures=0;retryAt=0;}lastProgress=c.vehicle.getPositionVector();progressTick=now;}
        if(recovery!=null){
            double angle=Double.isNaN(recoveryHeading)?0:MathHelper.wrapDegrees(recoveryHeading-c.adapter.heading(c.vehicle));
            Vec3d back=Double.isNaN(recoveryHeading)?recovery:backwardPoint(c,Math.max(2,c.description.turnRadius()*Math.abs(Math.toRadians(angle))),angle);
            if(now<recoveryUntil&&horizontalDistance(c.vehicle.getPositionVector(),recovery)>.6&&(Double.isNaN(recoveryHeading)||Math.abs(angle)>2)&&sweep(c,c.vehicle.getPositionVector(),back,false,true,true,angle)){status="GROUND_RECOVERY";return back;}
            recovery=null;recoveryHeading=Double.NaN;lastProgress=c.vehicle.getPositionVector();progressTick=now;nextPlan=now;failures=0;retryAt=0;
        }
        if(failures>=3){if(retryAt==0)retryAt=now+100;if(now<retryAt){status="STUCK_OR_UNREACHABLE";return null;}failures=0;retryAt=0;nextPlan=now;lastProgress=c.vehicle.getPositionVector();progressTick=now;}
        // A missed internal corner need not be revisited after crossing it with a safe next leg.
        while(index<route.size()&&(horizontalDistance(c.vehicle.getPositionVector(),route.get(index))<.6
            ||index+1<route.size()&&(DriverController.reached(c.description.bounds(),c.vehicle.posY,route.get(index),true)
                ||index>0&&new Vec3d(c.vehicle.posX-route.get(index).x,0,c.vehicle.posZ-route.get(index).z).dotProduct(new Vec3d(route.get(index).x-route.get(index-1).x,0,route.get(index).z-route.get(index-1).z))>=0)
                &&sweep(c,c.vehicle.getPositionVector(),route.get(index+1),false,true)))index++;
        if(capture!=null&&(capture.generation!=c.generation||capture.revision!=VehicleCore.data(npc).revision||!capture.npc.equals(npc.getUniqueID())||!capture.seat.equals(VehicleCore.data(npc).seat)||capture.dimension!=c.vehicle.dimension||now-capture.created>100||capture.origin.squareDistanceTo(c.vehicle.getPositionVector())>9)){PureTasks.cancel(planning);planning=null;capture=null;nextPlan=now+20;}
        if(index>=route.size()&&capture==null&&failures==0){Vec3d direct=new Vec3d(goal.x-c.vehicle.posX,0,goal.z-c.vehicle.posZ);Vec3d local=c.vehicle.getPositionVector().add(direct.normalize().scale(Math.min(8,direct.length()))),lookahead=c.vehicle.getPositionVector().add(direct.normalize().scale(Math.min(48,direct.length())));if(sweep(c,c.vehicle.getPositionVector(),lookahead,false,true)){reason="";status="GROUND_DIRECT";return local;}}
        if(index>=route.size()&&capture==null&&now>=nextPlan){capture=new Capture(c,npc,goal,config);index=0;}
        long tick=c.vehicle.getServer().getTickCounter();if(budgetTick!=tick){budgetTick=tick;samplesLeft=16384;searchesLeft=1;}
        if(capture!=null&&!capture.complete()&&samplesLeft>0){int count=Math.min(samplesLeft,4096);samplesLeft-=count;capture.sample(c,count);}
        if(capture!=null&&capture.complete()&&planning==null&&searchesLeft>0){searchesLeft--;TerrainSnapshot terrain=capture.freeze();GridPos start=capture.start,end=capture.goal;RoutePlanner.Settings settings=new RoutePlanner.Settings(5,100,0,0,Math.min(1,(int)c.description.stepHeight()),4096);planning=PureTasks.submit(()->new RoutePlanner(terrain,settings,Collections.<PlannedRoute.Edge>emptySet()).search(start,end,0));}
        if(planning!=null&&planning.isDone()){
            Capture sampled=capture;PlannedRoute result=PureTasks.result(planning,null,"ground route");planning=null;ArrayList<Vec3d> points=new ArrayList<>();
            if(result!=null){double offset=c.vehicle.posY-c.description.bounds().minY;Vec3d previous=c.vehicle.getPositionVector();for(PlannedRoute.Step step:result.steps()){
                GridPos p=step.position();Vec3d point=new Vec3d(p.x()+.5,capture.standY(p)+offset,p.z()+.5);
                if(step.action()==PlannedRoute.Action.LADDER||step.action()==PlannedRoute.Action.PARKOUR||Math.abs(point.y-previous.y)>c.description.stepHeight()+.05)break;points.add(point);previous=point;
            }}
              route=points;index=points.size()>1?1:points.size();capture=null;nextPlan=now+40;
              if(index>=route.size()){
                  failures++;
                  if(result==null){
                      TerrainSnapshot terrain=sampled.freeze();int empty=0,body=0,support=0,other=0;
                      for(byte cell:sampled.blocks)if(cell==0)empty++;else if(cell==TerrainSnapshot.BODY)body++;else if(cell==TerrainSnapshot.SUPPORT)support++;else other++;
                       reason="PLANNER_NO_RESULT(min="+sampled.minimum.x()+","+sampled.minimum.y()+","+sampled.minimum.z()+",grid="+sampled.sx+"x"+sampled.sy+"x"+sampled.sz+",shape="+sampled.width+"/"+sampled.actualHeight+"/"+sampled.height+"/"+sampled.radius
                           +",cells="+empty+"/"+body+"/"+support+"/"+other+",start="+sampled.start.x()+","+sampled.start.y()+","+sampled.start.z()+"/"+terrain.standable(sampled.start,true)+"/"+terrain.flags(sampled.start.below())+"/"+terrain.bodyClear(sampled.start)+"/"+sampled.standY(sampled.start)
                           +",goal="+sampled.goal.x()+","+sampled.goal.y()+","+sampled.goal.z()+"/"+terrain.standable(sampled.goal,true)+"/"+terrain.flags(sampled.goal.below())+"/"+terrain.bodyClear(sampled.goal)+"/"+sampled.standY(sampled.goal)+")";
                  }
                  else reason=result.steps().size()<=1?"NO_FORWARD_STEP":"NATIVE_ACTION_OR_STEP_HEIGHT";
                  status="NO_SAFE_GROUND_ROUTE";
              }else reason="";
        }
        if(index>=route.size()){status=planning!=null?"COMPUTING_GROUND":capture!=null?"SAMPLING_GROUND":reason.isEmpty()?"WAITING_FOR_ROUTE":"NO_SAFE_GROUND_ROUTE";return null;}
        Vec3d point=route.get(index);Vec3d ahead=c.vehicle.getPositionVector().add(point.subtract(c.vehicle.getPositionVector()).normalize().scale(Math.min(c.vehicle.getPositionVector().distanceTo(point),Math.max(2,c.description.turnRadius()))));
        if(!sweep(c,c.vehicle.getPositionVector(),ahead,false,true)){status="GROUND_OBSTACLE";if(!config.choice("obstacle").equals("WAIT")){route=Collections.emptyList();PureTasks.cancel(planning);planning=null;capture=null;nextPlan=now;}return null;}
        status="GROUND_ROUTE";return point;
    }
    private Vec3d air(Context c,Vec3d goal,VehicleConfig config){
        World world=c.level();BlockPos below=new BlockPos(c.vehicle.posX,c.vehicle.posY,c.vehicle.posZ);if(!world.isBlockLoaded(below,false)){status="UNLOADED_AIRSPACE";return null;}
        double offset=c.vehicle.posY-c.description.bounds().minY;int floor=surfaceHeight(world,below);Vec3d toward=new Vec3d(goal.x-c.vehicle.posX,0,goal.z-c.vehicle.posZ);Vec3d ahead=c.vehicle.getPositionVector().add(toward.normalize().scale(Math.min(12,Math.hypot(toward.x,toward.z))));BlockPos aheadPos=new BlockPos(ahead.x,ahead.y,ahead.z);
        Vec3d travel=new Vec3d(c.vehicle.posX-c.vehicle.prevPosX,0,c.vehicle.posZ-c.vehicle.prevPosZ);BlockPos travelPos=new BlockPos(c.vehicle.getPositionVector().add(travel.normalize().scale(Math.min(12,travel.length()*20))));
        if(!world.isBlockLoaded(aheadPos,false)||!world.isBlockLoaded(travelPos,false)){status="UNLOADED_AIRSPACE";return null;}double terrain=Math.max(Math.max(floor,surfaceHeight(world,aheadPos)),surfaceHeight(world,travelPos));boolean hold=config.bool("groundHeightHold");
        double trackLow=floor,trackHigh=floor;
        if(hold){
            // Read the whole native travel corridor: its endpoint can already lie beyond a narrow dip.
            // Altitude damping and native collective response outlast the short collision lookahead.
            double reach=Math.max(8,travel.length()*40);Vec3d preview=travel.normalize().scale(reach);
            // A rotor can reverse before reaching the old velocity's endpoint. Keep its intended corridor through the stop.
            Vec3d[] corridors=c.description.has(Capability.HOVER)?new Vec3d[]{preview,toward.normalize().scale(Math.min(toward.length(),reach))}:new Vec3d[]{preview};
            for(Vec3d corridor:corridors){int samples=Math.max(1,(int)Math.ceil(corridor.length()*2));
                for(int i=1;i<=samples;i++){BlockPos column=new BlockPos(c.vehicle.getPositionVector().add(corridor.scale(i/(double)samples)));if(!world.isBlockLoaded(column,false)){status="UNLOADED_AIRSPACE";return null;}int surface=surfaceHeight(world,column);trackLow=Math.min(trackLow,surface);trackHigh=Math.max(trackHigh,surface);terrain=Math.max(terrain,surface);}
            }
        }
        double low=terrain+offset+(hold?3:config.number("minAltitude")),high=Math.min(world.getHeight()- (c.description.bounds().maxY-c.vehicle.posY)-2,terrain+offset+config.number("maxAltitude"));
        if(low>high){status="ALTITUDE_INTERVAL_BLOCKED";return null;}
        boolean task=c.driverControl.followingTask();double horizontal=Math.hypot(goal.x-c.vehicle.posX,goal.z-c.vehicle.posZ);boolean landing=config.bool("land")&&c.description.has(Capability.LAND)&&(task?DriverController.horizontalGap(c.description.bounds(),goal)==0:horizontal<2);
        double altitude=landing?task&&!config.bool("alignPathY")?floor+offset+.2:Math.max(goal.y,floor+offset+.2):clamp(task&&config.bool("alignPathY")?goal.y:hold?(trackLow+trackHigh)/2+offset+config.number("groundHeight"):task?c.vehicle.posY:goal.y+(c.driverControl.absoluteGoal(c,goal)?0:config.number("attackAltitude")),low,high);
        Vec3d destination=new Vec3d(goal.x,altitude,goal.z);arrival=destination;Vec3d delta=destination.subtract(c.vehicle.getPositionVector());if(delta.lengthSquared()<1){status=landing?"LANDING":"AIR_HOLD";return destination;}
        Vec3d forward=delta.normalize().scale(Math.min(delta.length(),Math.max(8,c.vehicle.getDistance(c.vehicle.posX+c.vehicle.motionX*20,c.vehicle.posY+c.vehicle.motionY*20,c.vehicle.posZ+c.vehicle.motionZ*20)+c.description.turnRadius())));
        double[] angles={0,30,-30,60,-60,90,-90};double[] rises={0,4,-4};
        for(double angle:angles)for(double rise:rises){Vec3d point=c.vehicle.getPositionVector().add(rotateYaw(forward,Math.toRadians(angle))).add(0,rise,0);if(point.y<(landing?floor:Math.min(c.vehicle.posY,low))||point.y>Math.max(c.vehicle.posY,high))continue;if(sweep(c,c.vehicle.getPositionVector(),point,false,false)){status=landing?"LANDING":"AIR_ROUTE";return point;}}
        status="AIR_OBSTACLE";return null;
    }
    public Vec3d altitudeHold(Context c,VehicleConfig config){
        BlockPos pos=new BlockPos(c.vehicle.posX,c.vehicle.posY,c.vehicle.posZ);
        if(!c.level().isBlockLoaded(pos,false)){status="UNLOADED_AIRSPACE";return null;}
        double offset=c.vehicle.posY-c.description.bounds().minY;int terrain=surfaceHeight(c.level(),pos);
        double low=terrain+offset+3,high=Math.min(c.level().getHeight()-(c.description.bounds().maxY-c.vehicle.posY)-2,terrain+offset+config.number("maxAltitude"));
        if(low>high){status="ALTITUDE_INTERVAL_BLOCKED";return null;}
        status="ALTITUDE_HOLD";return new Vec3d(c.vehicle.posX,clamp(terrain+offset+config.number("groundHeight"),low,high),c.vehicle.posZ);
    }
    /** Equivalent to MOTION_BLOCKING_NO_LEAVES; callers have already checked this column is loaded. */
    private static int surfaceHeight(World world,BlockPos column){
        for(BlockPos pos=world.getHeight(column).down();pos.getY()>=0;pos=pos.down()){
            IBlockState state=world.getBlockState(pos);
            if((state.getMaterial().blocksMovement()||state.getMaterial().isLiquid())&&!state.getBlock().isLeaves(state,world,pos))return pos.getY()+1;
        }
        return 0;
    }
    private Vec3d water(Context c,Vec3d goal,VehicleConfig config){
        Vec3d pos=c.vehicle.getPositionVector(),delta=goal.subtract(pos);double depth=c.description.has(Capability.DIVE)?Math.min(config.number("depth"),config.number("maxDepth")):0;double surface=c.vehicle.posY;
        for(int y=0;y<=config.number("maxDepth")+4;y++){BlockPos cell=new BlockPos(c.vehicle.posX,c.vehicle.posY+y,c.vehicle.posZ);if(!c.level().isBlockLoaded(cell,false))break;if(c.level().getBlockState(cell).getMaterial()!=net.minecraft.block.material.Material.WATER){surface=cell.getY();break;}}
        double targetY=c.driverControl.followingTask()&&config.bool("alignPathY")&&c.description.has(Capability.DIVE)?goal.y:surface-depth;arrival=new Vec3d(goal.x,targetY,goal.z);
        if(Math.hypot(delta.x,delta.z)<1){status="WATER_HOLD";return arrival;}Vec3d direction=new Vec3d(delta.x,0,delta.z).normalize();double reach=Math.min(Math.hypot(delta.x,delta.z),Math.max(6,Math.hypot(c.vehicle.motionX,c.vehicle.motionZ)*20+c.description.turnRadius()));
        BlockPos goalCell=new BlockPos(goal.x,surface-Math.max(.2,depth),goal.z);boolean dry=c.level().isBlockLoaded(goalCell,false)&&c.level().getBlockState(goalCell).getMaterial()!=net.minecraft.block.material.Material.WATER;
        if(dry&&config.choice("shore").equals("NEVER")){status="SHORE_APPROACH_DISABLED";return null;}
        if(dry){Vec3d last=pos;for(double distance=.5;distance<=Math.min(Math.hypot(delta.x,delta.z),32);distance+=.5){Vec3d point=pos.add(direction.scale(distance));point=new Vec3d(point.x,surface-depth,point.z);if(!sweep(c,pos,point,true,false))break;last=point;}if(config.choice("shore").equals("DISTANCE")){double travel=Math.max(0,horizontalDistance(pos,last)-2);last=new Vec3d(c.vehicle.posX+direction.x*travel,surface-depth,c.vehicle.posZ+direction.z*travel);}arrival=last;status="SHORE_APPROACH";return last;}
        double[] angles={0,30,-30,60,-60,90,-90,120,-120};for(double angle:angles){Vec3d point=pos.add(rotateYaw(direction,Math.toRadians(angle)).scale(reach));point=new Vec3d(point.x,targetY,point.z);if(sweep(c,pos,point,true,false)){status="WATER_ROUTE";return point;}if(config.choice("obstacle").equals("WAIT"))break;}
        status="SHORE_OR_WATER_OBSTACLE";return null;
    }
    boolean driveClear(Context c,boolean reverse,Vec3d waypoint){
        double heading=Math.toRadians(c.adapter.heading(c.vehicle)),speed=Math.max(Math.hypot(c.vehicle.motionX,c.vehicle.motionZ),Math.hypot(c.vehicle.posX-c.vehicle.prevPosX,c.vehicle.posZ-c.vehicle.prevPosZ));
        double distance=Math.max(2,speed*2+speed*speed/.04)*(reverse?-1:1);Vec3d from=c.vehicle.getPositionVector(),to=from.add(-Math.sin(heading)*distance,0,Math.cos(heading)*distance);
        double angle=reverse?0:MathHelper.clamp(MathHelper.wrapDegrees(Math.toDegrees(Math.atan2(c.vehicle.posX-waypoint.x,waypoint.z-c.vehicle.posZ))-Math.toDegrees(heading)),-60,60);
        if(c.description.turnRadius()>0&&Math.abs(angle)>2){angle=MathHelper.clamp(angle,-Math.toDegrees(Math.abs(distance)/c.description.turnRadius()),Math.toDegrees(Math.abs(distance)/c.description.turnRadius()));to=backwardPoint(c,-distance,angle);}
        else angle=0;
        if(sweep(c,from,to,false,true,false,angle))return true;
        status="GROUND_OBSTACLE";reason="NATIVE_HEADING_CLEARANCE";blockedWaypoint=waypoint;if(detourGoal==null)detourGoal=waypoint;route=Collections.emptyList();PureTasks.cancel(planning);planning=null;capture=null;nextPlan=c.level().getTotalWorldTime();return false;
    }
    private static Vec3d backwardPoint(Context c,double distance,double angle){
        double radians=Math.toRadians(angle),heading=Math.toRadians(c.adapter.heading(c.vehicle))+radians*.5,chord=Math.abs(radians)<.001?distance:distance*Math.sin(radians*.5)/(radians*.5);
        return c.vehicle.getPositionVector().add(Math.sin(heading)*chord,0,-Math.cos(heading)*chord);
    }
    private static boolean sweep(Context c,Vec3d from,Vec3d to,boolean water,boolean ground){
        return sweep(c,from,to,water,ground,false);
    }
    private static boolean sweep(Context c,Vec3d from,Vec3d to,boolean water,boolean ground,boolean retreat){
        return sweep(c,from,to,water,ground,retreat,0);
    }
    private static boolean sweep(Context c,Vec3d from,Vec3d to,boolean water,boolean ground,boolean retreat,double rotation){
        AxisAlignedBB hull=c.description.bounds();double radians=Math.toRadians(rotation);int samples=Math.max(1,(int)Math.ceil(from.distanceTo(to)*2+Math.abs(radians)*Math.hypot(hull.maxX-hull.minX,hull.maxZ-hull.minZ)*2));
        Set<AxisAlignedBB> leaving=retreat?new HashSet<>():Collections.emptySet();
        if(retreat){
            AxisAlignedBB initial=hull.grow(-.02),end=initial.offset(to.subtract(from));
            for(AxisAlignedBB box:c.level().getCollisionBoxes(null,initial))if(box.maxY>initial.minY+c.description.stepHeight()+.05){
                // A stopped vehicle may already touch a wall. Only leave that contact on its near side.
                if(box.getCenter().subtract(initial.getCenter()).dotProduct(to.subtract(from))>=0||box.intersects(end))return false;
                leaving.add(box);
            }
        }
        for(int i=1;i<=samples;i++){
            double part=i/(double)samples;Vec3d delta=to.subtract(from),point=from.add(rotation==0?delta.scale(part):rotateYaw(delta,radians*(1-part)*.5).scale(Math.sin(radians*part*.5)/Math.sin(radians*.5)));
            AxisAlignedBB body=hull;
            if(rotation!=0){
                double minX=Double.POSITIVE_INFINITY,minZ=Double.POSITIVE_INFINITY,maxX=Double.NEGATIVE_INFINITY,maxZ=Double.NEGATIVE_INFINITY;
                for(double x:new double[]{hull.minX,hull.maxX})for(double z:new double[]{hull.minZ,hull.maxZ}){Vec3d corner=rotateYaw(new Vec3d(x-c.vehicle.posX,0,z-c.vehicle.posZ),-radians*part);minX=Math.min(minX,corner.x);maxX=Math.max(maxX,corner.x);minZ=Math.min(minZ,corner.z);maxZ=Math.max(maxZ,corner.z);}
                body=new AxisAlignedBB(c.vehicle.posX+minX,hull.minY,c.vehicle.posZ+minZ,c.vehicle.posX+maxX,hull.maxY,c.vehicle.posZ+maxZ);
            }
            body=body.offset(point.x-c.vehicle.posX,point.y-c.vehicle.posY,point.z-c.vehicle.posZ).grow(-.02);
            if(i==samples)for(AxisAlignedBB box:leaving)if(box.intersects(body))return false;
            if(body.minY<0||body.maxY>=c.level().getHeight())return false;
            int minX=MathHelper.floor(body.minX),maxX=MathHelper.floor(body.maxX),minZ=MathHelper.floor(body.minZ),maxZ=MathHelper.floor(body.maxZ);
            for(int x=minX;x<=maxX;x++)for(int z=minZ;z<=maxZ;z++){
                BlockPos feet=new BlockPos(x,body.minY-.1,z);if(!c.level().isBlockLoaded(feet,false))return false;
                if(water&&c.level().getBlockState(feet).getMaterial()!=net.minecraft.block.material.Material.WATER)return false;
                if(ground){boolean support=false;for(int dy=0;dy<=Math.ceil(c.description.stepHeight())+1;dy++){BlockPos p=new BlockPos(x,body.minY+c.description.stepHeight()-dy,z);if(!c.level().isBlockLoaded(p,false))return false;AxisAlignedBB collision=c.level().getBlockState(p).getCollisionBoundingBox(c.level(),p);if(collision!=null){double top=p.getY()+collision.maxY;if(top<=body.minY+c.description.stepHeight()+.05&&top>=body.minY-1.05){support=true;break;}}}if(!support)return false;}
            }
            if(!c.level().isAreaLoaded(new BlockPos(body.minX,body.minY,body.minZ),new BlockPos(body.maxX,body.maxY+Math.max(0,c.description.stepHeight())+.02,body.maxZ),false))return false;
            double rise=0;
            for(AxisAlignedBB box:c.level().getCollisionBoxes(null,body))if(box.intersects(body)&&!leaving.contains(box))rise=Math.max(rise,box.maxY-body.minY);
            if(rise>0){
                if(!ground||rise>c.description.stepHeight()+.05)return false;
                // Only raise the clearance probe. Native vehicle physics performs the step.
                body=body.offset(0,rise+.01,0);
                if(c.level().getCollisionBoxes(null,body).stream().anyMatch(box->!leaving.contains(box)))return false;
            }
            if(c.level().getEntitiesWithinAABBExcludingEntity(c.vehicle,body).stream().anyMatch(e->obstacle(c,e)))return false;
        }return true;
    }
    private static boolean obstacle(Context c,Entity e){return e.canBeCollidedWith()&&!c.adapter.ownsProjectile(c.vehicle,e)&&VehicleRegistry.root(e)!=c.vehicle&&e!=c.target&&c.stations.values().stream().noneMatch(s->e.getUniqueID().equals(s.target));}
    public static double horizontalDistance(Vec3d a,Vec3d b){return Math.hypot(a.x-b.x,a.z-b.z);}
    private static Vec3d rotateYaw(Vec3d v,double angle){double c=Math.cos(angle),s=Math.sin(angle);return new Vec3d(v.x*c+v.z*s,v.y,v.z*c-v.x*s);}
    private static double clamp(double v,double min,double max){return Math.max(min,Math.min(max,v));}
    private static byte[] supportedFootprint(byte[] blocks,int sx,int sy,int sz,int radius){
        // The pedestrian planner checks centre support. Vehicles require the whole turning footprint.
        byte[] safe=blocks.clone();
        for(int y=0;y<sy;y++)for(int z=0;z<sz;z++)for(int x=0;x<sx;x++){
            int cell=(y*sz+z)*sx+x;if((blocks[cell]&TerrainSnapshot.SUPPORT)==0)continue;
            boolean supported=x>=radius&&x+radius<sx&&z>=radius&&z+radius<sz;
            for(int dz=-radius;supported&&dz<=radius;dz++)for(int dx=-radius;dx<=radius;dx++){
                int neighbor=(y*sz+z+dz)*sx+x+dx;
                if((blocks[neighbor]&TerrainSnapshot.SUPPORT)==0){supported=false;break;}
            }
            if(!supported)safe[cell]&=~TerrainSnapshot.SUPPORT;
        }
        return safe;
    }
    private static final class Capture {
        final GridPos minimum,start,goal;final int sx,sy,sz,height,radius;final double width,actualHeight;final byte[] blocks,sight;final short[] support;
        final UUID npc;final String seat;final int dimension;final long generation,revision,created;final Vec3d origin;int cursor;
        final List<AxisAlignedBB> obstacles=new ArrayList<>();
        Capture(Context c,EntityNPCInterface operator,Vec3d destination,VehicleConfig config){
            npc=operator.getUniqueID();seat=VehicleCore.data(operator).seat;revision=VehicleCore.data(operator).revision;generation=c.generation;created=c.level().getTotalWorldTime();origin=c.vehicle.getPositionVector();dimension=c.vehicle.dimension;
            // Reserve the corners swept while turning, including off-centre native wheel/extra boxes.
            AxisAlignedBB hull=c.description.bounds();width=2*Math.hypot(Math.max(c.vehicle.posX-hull.minX,hull.maxX-c.vehicle.posX),Math.max(c.vehicle.posZ-hull.minZ,hull.maxZ-c.vehicle.posZ))+.2;actualHeight=hull.maxY-hull.minY;height=Math.max(1,MathHelper.ceil(actualHeight));radius=Math.max(0,MathHelper.ceil((width-1)/2));
            start=new GridPos(MathHelper.floor(c.vehicle.posX),MathHelper.ceil(hull.minY-.05),MathHelper.floor(c.vehicle.posZ));GridPos wanted=new GridPos(MathHelper.floor(destination.x),MathHelper.floor(destination.y),MathHelper.floor(destination.z));int padding=Math.max(6,radius*2+6);
            int minX=Math.max(start.x()-48,Math.min(start.x(),wanted.x())-padding),maxX=Math.min(start.x()+48,Math.max(start.x(),wanted.x())+padding),minZ=Math.max(start.z()-48,Math.min(start.z(),wanted.z())-padding),maxZ=Math.min(start.z()+48,Math.max(start.z(),wanted.z())+padding);
            int minY=Math.max(0,start.y()-6),maxY=Math.min(c.level().getHeight()-1,start.y()+8+height);minimum=new GridPos(minX,minY,minZ);sx=maxX-minX+1;sy=maxY-minY+1;sz=maxZ-minZ+1;
            goal=new GridPos(clamp(wanted.x(),minX+radius+1,maxX-radius-1),clamp(c.driverControl.followingTask()&&!config.bool("alignPathY")?start.y():wanted.y(),minY+1,maxY-height),clamp(wanted.z(),minZ+radius+1,maxZ-radius-1));
            blocks=new byte[sx*sy*sz];sight=new byte[blocks.length];Arrays.fill(sight,(byte)1);support=new short[blocks.length];
            // Snapshot the same entity obstacles that the live sweep rejects, on the server thread.
            for(Entity e:c.level().getEntitiesWithinAABBExcludingEntity(c.vehicle,new AxisAlignedBB(minX,minY,minZ,maxX+1,maxY+1,maxZ+1)))if(obstacle(c,e))obstacles.add(e.getEntityBoundingBox());
        }
        void sample(Context c,int count){int end=Math.min(blocks.length,cursor+count);for(;cursor<end;cursor++){
            BlockPos pos=new BlockPos(minimum.x()+cursor%sx,minimum.y()+cursor/(sx*sz),minimum.z()+cursor/sx%sz);if(!c.level().isBlockLoaded(pos,false))continue;
            AxisAlignedBB cell=new AxisAlignedBB(pos);if(obstacles.stream().anyMatch(box->box.intersects(cell)))continue;IBlockState state=c.level().getBlockState(pos);
            if(state.getMaterial().isLiquid()||state.getBlock()==Blocks.FIRE||state.getBlock()==Blocks.FLOWING_LAVA||state.getBlock()==Blocks.LAVA||state.getBlock()==Blocks.MAGMA||state.getBlock()==Blocks.CACTUS)continue;
            AxisAlignedBB box=state.getCollisionBoundingBox(c.level(),pos);if(box==null){blocks[cursor]=TerrainSnapshot.BODY;sight[cursor]=0;}else if(box.maxY<=1.01){blocks[cursor]=TerrainSnapshot.SUPPORT;support[cursor]=(short)Math.round(box.maxY*1000);}
        }}
        boolean complete(){return cursor==blocks.length;}
        TerrainSnapshot freeze(){return new TerrainSnapshot(minimum,sx,sy,sz,height,radius,false,supportedFootprint(blocks,sx,sy,sz,radius),width,actualHeight,sight,support);}
        double standY(GridPos feet){int x=feet.x()-minimum.x(),y=feet.y()-1-minimum.y(),z=feet.z()-minimum.z();return y>=0&&y<sy&&x>=0&&x<sx&&z>=0&&z<sz?feet.y()-1+support[(y*sz+z)*sx+x]/1000.0:feet.y();}
        static int clamp(int value,int min,int max){return max<min?min:Math.max(min,Math.min(max,value));}
    }
}
