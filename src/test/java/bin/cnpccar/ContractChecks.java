package bin.cnpccar;

import bin.cnpccar.api.VehicleAdapter;
import bin.cnpccar.api.VehicleAdapter.*;
import bin.cnpccar.api.VehicleResult;
import bin.cnpccar.combat.AmmunitionSystem;
import bin.cnpccar.combat.TargetAcquisition;
import bin.cnpccar.combat.VehicleCombat;
import bin.cnpccar.config.VehicleConfig;
import bin.cnpccar.core.NpcVehicleData;
import bin.cnpccar.core.PureTasks;
import bin.cnpccar.core.VehicleCore;
import bin.cnpccar.core.VehicleRegistry;
import bin.cnpccar.driver.DriverController;
import bin.cnpccar.passenger.PassengerSystem;
import bincnpc.gun.common.api.SafeJson;
import bincnpc.gun.common.config.Parameter;
import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.text.*;
import noppes.npcs.entity.data.DataAI;
import top.npcpathfindinglegacy.pathfinding.*;

/** Run with assertions enabled only after the integrator supplies real dependency artifacts. */
public final class ContractChecks {
    public static void main(String[] args) throws Exception {
        if (!ContractChecks.class.desiredAssertionStatus()) throw new IllegalStateException("Run contract checks with -ea");
        configuration(); permissionsAndSeats(); navigation(); persistence(); rankingAndWorkers(); sourceContracts();
        System.out.println("Car 1.12.2 core contracts passed; no game or native adapter behavior verified");
    }
    private static void configuration() {
        VehicleConfig config = new VehicleConfig();
        assert Category.values().length == 6;
        assert !config.bool("infinite") && !config.bool("attackAllies");
        assert config.number("minRange") == 0 && config.speedFraction() == .5;
        assert config.bool("freeEnergy") && !config.bool("alignPathY");
        assert !config.bool("groundHeightHold") && config.number("groundHeight") == 24;
        assert !config.bool("ejectable") && config.bool("driverSeatRequired") && !config.bool("hostilePlayers");
        assert config.choice("source").equals("NATIVE");
        assert !VehicleConfig.SCHEMA.containsKey("safeDistance");
        assert VehicleConfig.read(config.write()).write().equals(config.write());
        JsonObject legacy = config.write(); legacy.getAsJsonObject("values").addProperty("safeDistance", 128);
        assert VehicleConfig.read(legacy).write().equals(config.write());
        JsonObject explicit = config.write(); explicit.getAsJsonObject("values").addProperty("freeEnergy", false);
        explicit.getAsJsonObject("values").addProperty("alignPathY", true);
        assert !VehicleConfig.read(explicit).bool("freeEnergy") && VehicleConfig.read(explicit).bool("alignPathY");
        assert VehicleConfig.read(new JsonObject()).bool("freeEnergy");
        for (Map.Entry<String,VehicleConfig.Field> entry : VehicleConfig.SCHEMA.entrySet()) {
            Parameter p = entry.getValue().parameter();
            assert p.validate(config.write().getAsJsonObject("values").get(entry.getKey())) != null;
            JsonObject bad = config.write();
            bad.getAsJsonObject("values").add(entry.getKey(), p.min != null ? new JsonPrimitive(p.min - 1)
                : new JsonPrimitive(p.type.equals("boolean") ? "true" : "unknown"));
            rejects(bad);
        }
        JsonObject bad = config.write(); bad.getAsJsonObject("values").addProperty("unknown", true); rejects(bad);
        bad = config.write(); bad.getAsJsonObject("values").addProperty("fireInterval", 1.5); rejects(bad);
        bad = config.write(); bad.getAsJsonObject("values").addProperty("minRange", 101); rejects(bad);
        bad = config.write(); bad.getAsJsonObject("values").addProperty("minAltitude", 101); rejects(bad);
        bad = config.write(); bad.getAsJsonObject("values").addProperty("depth", 33); rejects(bad);
        bad = config.write(); bad.getAsJsonObject("values").addProperty("groundHeightHold", true);
        bad.getAsJsonObject("values").addProperty("groundHeight", 101); rejects(bad);
        bad.getAsJsonObject("values").addProperty("groundHeight", 3);
        assert VehicleConfig.read(bad).number("groundHeight") == 3;
        bad.getAsJsonObject("values").addProperty("groundHeight", 2.99); rejects(bad);
        String[] speeds = {"SLOW", "MEDIUM", "FAST", "HIGH"}; double[] fractions = {.2,.5,.8,1};
        for (int i=0;i<speeds.length;i++) {
            JsonObject data=config.write(); data.getAsJsonObject("values").addProperty("speed",speeds[i]);
            assert VehicleConfig.read(data).speedFraction()==fractions[i];
        }
        for (String mode : Arrays.asList("NATIVE","POOL","DIRECT")) {
            JsonObject data=config.write(); data.getAsJsonObject("values").addProperty("source",mode);
            assert AmmunitionSystem.bypass(VehicleConfig.read(data)) != mode.equals("NATIVE");
        }
        JsonObject input=config.write(),station=new JsonObject();
        station.addProperty("enabled",false); station.addProperty("minRange",10);
        input.getAsJsonObject("stations").add("addon:vehicle/cannon",station);
        VehicleConfig overridden=VehicleConfig.read(input);
        assert !overridden.stationEnabled("addon:vehicle/cannon") && overridden.stationEnabled("other");
        assert overridden.stationNumber("addon:vehicle/cannon","maxRange")==100;
        assert TargetAcquisition.inRange(config,"gun",0,true) && TargetAcquisition.inRange(config,"gun",4.99,true);
        assert TargetAcquisition.inRange(overridden,"addon:vehicle/cannon",2,false);
        assert !TargetAcquisition.inRange(overridden,"addon:vehicle/cannon",9.99,true);
        assert TargetAcquisition.inRange(overridden,"addon:vehicle/cannon",10,true);
        assert TargetAcquisition.inRange(overridden,"addon:vehicle/cannon",100,true);
        assert TargetAcquisition.inRange(overridden,"addon:vehicle/cannon",128,false);
        assert !TargetAcquisition.inRange(overridden,"addon:vehicle/cannon",128,true);
        assert !TargetAcquisition.inRange(overridden,"addon:vehicle/cannon",128.01,false);
        station.addProperty("minRange",4); assert overridden.stationNumber("addon:vehicle/cannon","minRange")==10;
        station.addProperty("minRange",-1); rejects(input);
        station.addProperty("minRange",101); rejects(input);
        JsonObject detached=config.write(); detached.getAsJsonObject("values").addProperty("infinite",true);
        assert !config.bool("infinite");
        for (double value : new double[]{Double.NaN,Double.POSITIVE_INFINITY,-1.01,1.01}) {
            boolean rejected=false; try { new Control(value,0,0,0,0,0,.5,false,false,false); }
            catch (IllegalArgumentException expected) { rejected=true; } assert rejected;
        }
        assert Control.STOP.brake() && Control.STOP.throttle()==0;
        assert VehicleResult.ok().success() && !VehicleResult.fail("EXPECTED").success();
        assert !VehicleCore.managed(null,null) && VehicleRegistry.resolve(null)==null && VehicleRegistry.root(null)==null;
    }
    private static void permissionsAndSeats() {
        VehicleConfig config=new VehicleConfig(); Set<String> empty=Collections.emptySet();
        for(int mask=0;mask<128;mask++) {
            boolean driving=(mask&1)!=0,weapons=(mask&2)!=0,enabled=(mask&4)!=0,driverWeapons=(mask&8)!=0;
            boolean remote=(mask&16)!=0,nativeDriver=(mask&32)!=0,nativeRemote=(mask&64)!=0;
            JsonObject data=config.write(),values=data.getAsJsonObject("values"),override=new JsonObject();
            values.addProperty("weapons",weapons); values.addProperty("driverWeapons",driverWeapons); values.addProperty("remoteWeapons",remote);
            override.addProperty("enabled",enabled); data.getAsJsonObject("stations").add("gun",override);
            Seat operator=new Seat("0","Operator",driving,true,true,null,empty);
            Station gun=new Station("gun","Gun",Collections.singleton("1"),nativeDriver,nativeRemote,"addon:gun",10,true);
            boolean expected=weapons&&enabled&&(!driving||driverWeapons)&&remote&&nativeRemote;
            assert VehicleCombat.permitted(operator,gun,VehicleConfig.read(data))==expected : mask;
            gun=new Station("gun","Gun",Collections.singleton("0"),nativeDriver,nativeRemote,"addon:gun",10,true);
            expected=weapons&&enabled&&(!driving||driverWeapons)&&(!driving||nativeDriver||remote&&nativeRemote);
            assert VehicleCombat.permitted(operator,gun,VehicleConfig.read(data))==expected : mask;
            assert !VehicleCombat.permitted(null,gun,config);
        }
        UUID npc=new UUID(0,1),other=new UUID(0,2);
        Seat driver=new Seat("driver","Driver",true,true,true,null,empty);
        Seat passenger=new Seat("passenger","Passenger",false,true,true,null,empty);
        Seat occupied=new Seat("occupied","Occupied",false,true,true,other,empty);
        Seat forbidden=new Seat("forbidden","Forbidden",false,false,true,null,empty);
        List<Seat> seats=Arrays.asList(driver,occupied,forbidden,passenger);
        assert PassengerSystem.chooseSeat(seats,npc,"",false)==passenger;
        assert PassengerSystem.chooseSeat(seats,npc,null,true)==driver;
        assert PassengerSystem.chooseSeat(seats,npc,"driver",false)==driver;
        assert PassengerSystem.chooseSeat(Arrays.asList(occupied,forbidden,driver),npc,"",false)==driver;
        assert PassengerSystem.chooseSeat(seats,npc,"occupied",false)==null;
        assert PassengerSystem.chooseSeat(seats,npc,"forbidden",false)==null;
        Seat current=new Seat("current","Current",true,true,true,npc,empty);
        assert PassengerSystem.chooseSeat(Arrays.asList(passenger,current),npc,"",false)==current;
        assert PassengerSystem.chooseSeat(Arrays.asList(passenger,current),npc,"passenger",false)==passenger;
        assert PassengerSystem.chooseSeat(Collections.singletonList(passenger),npc,"",true)==null;
        ITextComponent translated=new TextComponentTranslation("cnpccar.gui.seatNumber",2);
        translated.getStyle().setColor(TextFormatting.GOLD); translated.appendSibling(new TextComponentString(" addon"));
        Set<String> mutable=new LinkedHashSet<>(Collections.singleton("gun"));
        Seat named=new Seat("named",translated,false,true,true,npc,mutable); mutable.clear();
        assert named.stations().equals(Collections.singleton("gun")) && named.occupant().equals(npc);
        assert ITextComponent.Serializer.componentToJson(named.displayName()).equals(named.nameJson());
        Station namedGun=new Station("gun",translated,Collections.singleton("named"),false,false,"addon:gun",10,true);
        assert ITextComponent.Serializer.componentToJson(namedGun.displayName()).equals(named.nameJson());
        Seat restored=SafeJson.GSON.fromJson(SafeJson.GSON.toJson(named),Seat.class);
        assert restored.nameJson().equals(named.nameJson()) && restored.displayName().equals(named.displayName());
        List<Seat> mutableSeats=new ArrayList<>(Collections.singletonList(named));
        Description description=new Description(new ResourceLocation("test","vehicle"),Category.CAR,
            EnumSet.of(Capability.GROUND),mutableSeats,Collections.<Station>emptyList(),new AxisAlignedBB(0,0,0,1,1,1),1,1,2);
        mutableSeats.clear(); assert description.seats().size()==1 && description.seats().get(0).occupant().equals(npc);
    }
    private static void navigation() throws Exception {
        Vec3d forward=new Vec3d(0,0,1),away=new Vec3d(0,0,5);
        double clear=DriverController.flyClearDistance(away,forward,60,150,0);
        assert clear>62 && clear<63;
        assert Math.abs(Math.hypot(5+clear,60)+60-150)<1e-9 : "a CE fly-clear and native turn must fit the actual station range instead of adding a turning diameter to the straight leg";
        clear=DriverController.flyClearDistance(new Vec3d(10,0,5),forward,60,150,0);
        assert Math.hypot(5+clear,70)+60<=150.000000001 : "off-centre overruns must leave room on either native turn side";
        clear=DriverController.flyClearDistance(away,forward,60,150,13);
        assert Math.abs(Math.hypot(5+clear+13,60)+60-150)<1e-9 : "the unchanged smooth steering ramp needs its own travel budget before the native turn";
        clear=DriverController.flyClearDistance(away,forward,60,150,25);
        assert Math.abs(Math.hypot(5+clear+25,60)+60-150)<1e-9 : "native velocity response and input smoothing consume the same finite straight-leg budget";
        assert DriverController.flyClearDistance(away,forward,80,100,13)==0 : "an exhausted range budget must turn immediately instead of rebuilding a completed four-block leg";
        assert Math.abs(DriverController.bearingTurn(new Vec3d(0,0,100),new Vec3d(1,0,0),1,50)+.5)<1e-9 : "a target moving right needs native negative yaw feed-forward";
        assert DriverController.bearingTurn(new Vec3d(0,0,100),new Vec3d(0,0,-1),1,50)==0;
        assert DriverController.bearingTurn(Vec3d.ZERO,Vec3d.ZERO,0,0)==0;
        Vec3d enemy=new Vec3d(0,60,0);
        assert DriverController.standoff(new Vec3d(1,70,0),enemy,new Vec3d(0,0,1),10).equals(new Vec3d(10,70,0));
        assert DriverController.standoff(new Vec3d(0,70,0),enemy,Vec3d.ZERO,10).equals(new Vec3d(0,70,-10));
        AxisAlignedBB hull=new AxisAlignedBB(-3,70,-6,3,73,6);
        assert DriverController.horizontalExtent(new AxisAlignedBB(-1,0,-2,1,3,8),Vec3d.ZERO,new Vec3d(0,0,1))==8 : "off-centre native body must reserve its full forward extent";
        assert DriverController.horizontalExtent(new AxisAlignedBB(-1,0,-2,1,3,8),Vec3d.ZERO,new Vec3d(0,0,-1))==2;
        assert DriverController.reached(hull,70,new Vec3d(3,-60,6),false);
        assert DriverController.reached(hull,70,new Vec3d(3.0001,70,6),false) : "native control resolution must not stall a waypoint at a sub-milliblock hull gap";
        assert !DriverController.reached(hull,70,new Vec3d(3.002,70,6),false);
        assert DriverController.reached(hull,70,new Vec3d(0,71.5,0),true);
        assert !DriverController.reached(hull,70,new Vec3d(0,71.501,0),true);
        assert DriverController.horizontalGap(hull,new Vec3d(6,0,10))==5;
        AxisAlignedBB passed=new AxisAlignedBB(475.20273306829296,3.5200000298023224,-2099.509773648412,485.13705538732376,7.279999952316285,-2092.6633700877737);
        Vec3d sidePoint=new Vec3d(480.5,4.499999970197678,-2099.5);
        assert new Vec3d(479.25394583684766,4,-2096.4878672916007).distanceTo(sidePoint)>3;
        assert DriverController.reached(passed,4,sidePoint,true) : "the recorded Centauro hull passed its intermediate point without the centre entering .6 blocks";
        assert DriverController.engage(true,false,5) && !DriverController.engage(true,false,5.001);
        assert DriverController.engage(true,true,50) && DriverController.engage(false,false,50);
        assert DriverController.flightPitch(true,28,8,0,.5)<0;
        assert DriverController.flightPitch(true,8,8,0,.5)==0 && DriverController.flightPitch(true,28,8,1,.5)==0;
        assert DriverController.flightPitch(false,28,8,0,.5)==.5;
        assert DriverController.rotorCombatPitch(-4,0,0)>0 && DriverController.rotorCombatPitch(4,0,0)<0 : "rotors must retreat without turning away from their target";
        assert DriverController.rotorCombatPitch(0,-.2,0)<0 && DriverController.rotorCombatPitch(0,.2,0)>0 : "horizontal inertia must be damped in the target frame";
        assert DriverController.rotorCombatPitch(0,0,0)==0;
        assert DriverController.rotorCombatPitch(0,0,-.2)>0 : "matching a closing target still needs backward pitch to sustain native drag";
        assert DriverController.rotorCombatPitch(12,.79,0)>0 : "rotors must brake native forward inertia before covering the next waypoint";
        Vec3d approaching=new Vec3d(0,0,-10);
        Vec3d retreat=DriverController.standoff(approaching,Vec3d.ZERO,new Vec3d(0,0,1),Math.max(8,approaching.length()+4));
        assert retreat.z<approaching.z : "an early retreat must not place its waypoint ahead of the moving vehicle";
        DataAI path=new DataAI(null); for(int i=0;i<4;i++)path.appendMovingPath(new int[]{i,70+i,i*10});
        for(int expected:new int[]{0,1,2,3,0,1}) { assert path.getCurrentMovingPath()[0]==expected; path.incrementMovingPath(); }
        path.movingPattern=1; path.setMovingPos(0);
        for(int expected:new int[]{0,1,2,3,3,2,1,0}) { assert path.getCurrentMovingPath()[0]==expected; path.incrementMovingPath(); }
        path=new DataAI(null); for(int i=0;i<13;i++)path.appendMovingPath(new int[]{i*20,i*10-60,i*30});
        for(int visit=0;visit<39;visit++) { assert path.getCurrentMovingPath()[0]==visit%13*20; path.incrementMovingPath(); }
        byte[] cells=new byte[15*4*15];Arrays.fill(cells,(byte)TerrainSnapshot.BODY);
        for(int i=0;i<225;i++)cells[i]=TerrainSnapshot.SUPPORT;
        cells[7*15+7]=TerrainSnapshot.BODY;
        java.lang.reflect.Method footprint=bin.cnpccar.driver.Navigation.class.getDeclaredMethod("supportedFootprint",byte[].class,int.class,int.class,int.class,int.class);footprint.setAccessible(true);
        byte[] safe=(byte[])footprint.invoke(null,cells,15,4,15,1);
        TerrainSnapshot terrain=new TerrainSnapshot(new GridPos(0,0,0),15,4,15,2,1,false,safe,2.4,1.8);
        assert cells[7*15+6]==TerrainSnapshot.SUPPORT : "input snapshot was mutated";
        assert !terrain.standable(new GridPos(6,1,7),false) : "supported centre must not hide an unsupported vehicle edge";
        GridPos start=new GridPos(7,1,3),goal=new GridPos(7,1,11);
        assert !terrain.groundLineClear(start,goal);
        PlannedRoute around=new RoutePlanner(terrain,new RoutePlanner.Settings(5,100,0,0,0,4096),Collections.<PlannedRoute.Edge>emptySet()).search(start,goal,0);
        assert around!=null&&around.reached() : "a pit must produce a detour rather than reject all routing";
        for(int i=1;i<around.steps().size();i++)assert terrain.groundLineClear(around.steps().get(i-1).position(),around.steps().get(i).position());
    }
    private static void persistence() {
        NpcVehicleData data=new NpcVehicleData(); data.vehicle=UUID.randomUUID(); data.dimension="0"; data.seat="seat0";
        data.invalidData=new NBTTagCompound(); data.invalidData.setString("Profiles","broken-json");
        data.pools.put("addon:vehicle/cannon",20); data.nextSupply=999;
        NpcVehicleData restored=new NpcVehicleData(); restored.read(data.write());
        assert restored.vehicle.equals(data.vehicle) && restored.seat.equals(data.seat) && restored.dimension.equals("0");
        assert restored.invalidData.equals(data.invalidData) && restored.pools.equals(data.pools);
        assert restored.profiles.size()==Category.values().length && restored.nextSupply==0;
        NBTTagCompound future=data.write(); future.setInteger("Version",2); boolean rejected=false;
        try { new NpcVehicleData().read(future); } catch(IllegalArgumentException expected) { rejected=true; } assert rejected;
        restored.unbind(); assert restored.vehicle==null && restored.nextSupply==0 && restored.pools.equals(data.pools);
    }
    private static void rankingAndWorkers() throws Exception {
        UUID nearest=new UUID(0,3),threat=new UUID(0,4),designated=new UUID(0,5);
        List<TargetAcquisition.Candidate> candidates=Arrays.asList(new TargetAcquisition.Candidate(nearest,25,false,false,false),
            new TargetAcquisition.Candidate(threat,100,true,true,false),new TargetAcquisition.Candidate(designated,400,false,false,true));
        assert TargetAcquisition.rank(candidates,"NEAREST").equals(Arrays.asList(nearest,threat,designated));
        assert TargetAcquisition.rank(candidates,"THREAT").equals(Arrays.asList(threat,nearest,designated));
        assert TargetAcquisition.rank(candidates,"DESIGNATED").equals(Arrays.asList(designated,nearest,threat));
        assert TargetAcquisition.rank(Collections.<TargetAcquisition.Candidate>emptyList(),"NEAREST").isEmpty();
        assert candidates.get(0).id().equals(nearest);
        byte[] blocks=new byte[9*4*9],sight=new byte[blocks.length]; short[] support=new short[blocks.length];
        Arrays.fill(blocks,(byte)TerrainSnapshot.BODY);
        for(int i=0;i<81;i++){blocks[i]=TerrainSnapshot.SUPPORT; sight[i]=1; support[i]=1000;}
        TerrainSnapshot terrain=new TerrainSnapshot(new GridPos(0,0,0),9,4,9,2,0,false,blocks,.6,1.8,sight,support);
        Arrays.fill(blocks,(byte)0); Arrays.fill(sight,(byte)1); Arrays.fill(support,(short)0);
        GridPos start=new GridPos(2,1,2),end=new GridPos(6,1,6); assert terrain.fullSupport(start) && terrain.groundLineClear(start,end);
        CountDownLatch release=new CountDownLatch(1),stoppingRelease=new CountDownLatch(1); PureTasks.start();
        try {
            Future<PlannedRoute> route=PureTasks.submit(()->new RoutePlanner(terrain,new RoutePlanner.Settings(5,100,0,0,1,4096),Collections.<PlannedRoute.Edge>emptySet()).search(start,end,0));
            PlannedRoute planned=route.get(5,TimeUnit.SECONDS); // Bounded harness wait, never server-tick code.
            assert planned.reached() && planned.steps().get(planned.steps().size()-1).position().equals(end);
            GridPos nearby=start.offset(1,0,0);
            PlannedRoute shortRoute=new RoutePlanner(terrain,new RoutePlanner.Settings(5,100,0,0,1,4096),Collections.<PlannedRoute.Edge>emptySet()).search(start,nearby,0);
            assert shortRoute.reached() && shortRoute.steps().get(shortRoute.steps().size()-1).position().equals(nearby);
            assert PureTasks.result(route,null,"contract route")==planned;
            Thread owner=Thread.currentThread(); CountDownLatch entered=new CountDownLatch(2); List<Future<Thread>> running=new ArrayList<>();
            for(int i=0;i<2;i++)running.add(PureTasks.submit(()->{entered.countDown();release.await();return Thread.currentThread();}));
            assert entered.await(5,TimeUnit.SECONDS); List<Future<Integer>> queued=new ArrayList<>();
            for(int i=0;i<32;i++){final int value=i;queued.add(PureTasks.submit(()->value));}
            assert queued.stream().allMatch(Objects::nonNull) && PureTasks.submit(()->33)==null;
            assert PureTasks.result(running.get(0),owner,"pending")==owner;
            PureTasks.cancel(queued.get(0)); assert queued.get(0).isCancelled();
            Future<Integer> replacement=PureTasks.submit(()->99); assert replacement!=null; release.countDown();
            for(Future<Thread> worker:running)assert worker.get(5,TimeUnit.SECONDS)!=owner;
            for(int i=1;i<queued.size();i++)assert queued.get(i).get(5,TimeUnit.SECONDS)==i;
            assert replacement.get(5,TimeUnit.SECONDS)==99; CountDownLatch stoppingEntered=new CountDownLatch(2);
            for(int i=0;i<2;i++)PureTasks.submit(()->{stoppingEntered.countDown();stoppingRelease.await();return 0;});
            assert stoppingEntered.await(5,TimeUnit.SECONDS); Future<Integer> abandoned=PureTasks.submit(()->1);
            PureTasks.stop(); assert abandoned.isCancelled() && PureTasks.submit(()->1)==null;
        } finally {release.countDown();stoppingRelease.countDown();PureTasks.stop();}
    }
    private static void sourceContracts() throws Exception {
        Path root=Paths.get("src/main/java/bin/cnpccar");
        for(String part:Arrays.asList("api","core","config","driver","combat","passenger","script","persistence")) {
            try(Stream<Path> files=Files.walk(root.resolve(part))) {
                for(Path file:files.filter(p->p.toString().endsWith(".java")).collect(Collectors.toList())) {
                    String source=source(file);
                    assert !source.matches("(?s).*\\b(record|var)\\s+\\w+.*") : file;
                    assert !source.contains("List.of(") && !source.contains("Set.of(") && !source.contains("Map.of(") : file;
                    assert !source.contains("JsonParser.parseString") && !source.contains("Thread.sleep") : file;
                    assert !source.contains("net.minecraft.world.entity.") && !source.contains("net.minecraftforge.eventbus.") : file;
                }
            }
        }
        String registry=source(root.resolve("core/VehicleRegistry.java"));
        assert source(root.resolve("api/VehicleAdapter.java")).contains("default double heading(Entity vehicle)");
        String driver=source(root.resolve("driver/DriverController.java"));
        assert driver.contains("if(retreatTarget!=target)retreatGoal=null;") && !driver.contains("retreatAnchor.squareDistanceTo(targetPosition)>9") : "a moving target must not cancel a fixed-wing fly-clear leg before it finishes";
        assert driver.contains("!goal.equals(retreatGoal)&&Math.abs(MathHelper.wrapDegrees(wanted-heading))<3") && driver.contains("(c.vehicle.posY-c.vehicle.prevPosY)*20)<1.5") && driver.contains("!combatTarget.getUniqueID().equals(state.target)") && driver.contains("pitch=c.adapter.pitchToward(c.vehicle,station,TargetAcquisition.aim(combatTarget))") : "fixed-wing attack pitch requires its assigned target, a settled approach and native altitude recovery priority";
        assert driver.contains("(c.vehicle.posY-c.vehicle.prevPosY)*2") && !driver.contains("c.vehicle.motionY") : "altitude damping must observe native displacement including wheel constraints";
        assert driver.contains("*2+c.adapter.altitudeTrim(c.vehicle),-config.number(\"descend\"),config.number(\"climb\")") && source(root.resolve("api/VehicleAdapter.java")).contains("default double altitudeTrim(Entity vehicle) { return 0; }") : "native collective trim belongs only to autonomous altitude control and retains configured stick limits";
        String flanAdapter=source(root.resolve("adapter/flan/FlanAdapter.java"));
        assert flanAdapter.contains("NativeAccess.call(e,\"isPartIntact\",NativeAccess.get(prop,\"planePart\"))") && flanAdapter.contains("NativeAccess.number(engine,\"engineSpeed\")") && flanAdapter.contains(".098000005*(1/up-1)*2/(thrust*.99)") : "Flan autonomous collective trim must invert the real attitude, engine and intact-rotor native force";
        assert driver.contains("c.adapter.heading(c.vehicle)") && !driver.contains("c.vehicle.rotationYaw");
        assert driver.contains("if(task&&c.description.has(Capability.HOVER))") && driver.contains("subtract(new Vec3d(c.vehicle.motionX,0,c.vehicle.motionZ).scale(24))") : "rotor task steering must include lateral native velocity feedback";
        assert driver.contains("c.description.category()==Category.AIRPLANE?c.adapter.levelRoll(c.vehicle):0") && driver.contains("c.adapter.control(c.vehicle,npc,requestedControl,config.bool(\"freeEnergy\"))") : "only autonomous fixed-wing flight may translate wings-level into native aileron intent";
        assert registry.contains("adapter.root(current)") && registry.contains("current.getRidingEntity()");
        String core=source(root.resolve("core/VehicleCore.java"));
        assert core.contains("VehicleRegistry.root(custom.getRidingEntity())");
        assert core.indexOf("PassengerSystem.tick(c)")<core.indexOf("c.combat.tick(c)") && core.indexOf("c.combat.tick(c)")<core.indexOf("c.driverControl.tick(c)");
        assert driver.contains("npc.ais.incrementMovingPath()") && driver.contains("npc.ais.getCurrentMovingPath()");
        assert driver.contains("acquired.contains(combatTarget)") && driver.contains("config.bool(\"alignPathY\")");
        assert driver.contains("double radius=c.description.has(Capability.HOVER)?Math.max(combatDistance+stopping,") && driver.contains("goal.equals(retreatGoal)?c.description.has(Capability.HOVER)?0:1:") : "rotors must continuously track a native-aimable boundary with relative closing lookahead and no ground arrival deadband";
        assert driver.contains("navigation.altitudeHold(c,config)") && !driver.contains("goal=holdingGoal=c.vehicle.getPositionVector()");
        String nav=source(root.resolve("driver/Navigation.java"));
        assert nav.contains("getTickCounter()") && nav.contains("samplesLeft=16384") && nav.contains("Math.min(samplesLeft,4096)");
        assert nav.contains("body.offset(0,rise+.01,0)") && nav.contains("standY(p)+offset") && nav.contains("retryAt=now+100");
        assert nav.contains("surfaceHeight(world,below)") && nav.contains("surfaceHeight(world,aheadPos)");
        assert nav.contains("new Vec3d(c.vehicle.posX-c.vehicle.prevPosX,0,c.vehicle.posZ-c.vehicle.prevPosZ)") && nav.contains("Math.min(12,travel.length()*20)") && nav.contains("!world.isBlockLoaded(travelPos,false)") && nav.contains("surfaceHeight(world,travelPos)") : "air terrain clearance must also observe actual native travel when retreating away from its goal";
        assert nav.contains("double reach=Math.max(8,travel.length()*40);Vec3d preview=travel.normalize().scale(reach)") && nav.contains("c.description.has(Capability.HOVER)?new Vec3d[]{preview,toward.normalize().scale(Math.min(toward.length(),reach))}:new Vec3d[]{preview}") && nav.contains("corridor.scale(i/(double)samples)") && nav.contains("trackLow=Math.min(trackLow,surface)") && nav.contains("trackHigh=Math.max(trackHigh,surface)") && nav.contains("hold?(trackLow+trackHigh)/2+offset+config.number(\"groundHeight\")") && nav.contains("terrain=Math.max(terrain,surface)") : "height hold must retain native travel preview and rotor intended terrain through a reversal, sampling whole corridors while retaining the highest terrain for collision clearance";
        assert source(root.resolve("adapter/mcheli/MCHeliAdapter.java")).contains("NativeAccess.result(e,\"getAddRotationYawLimit\")*NativeAccess.result(e,\"getYawFactor\")*.05") : "CE's native per-tick yaw includes its aircraft factor before turn-radius and LOS feed-forward geometry";
        assert driver.contains("c.adapter.turnResponseDistance(c.vehicle)") && source(root.resolve("adapter/mcheli/MCHeliAdapter.java")).contains("NativeAccess.result(e,\"getCurrentThrottle\")*.1*Math.cos") : "CE turn clearance must budget its native thrust response without changing native yaw or physics";
        assert nav.contains("anyMatch(e->obstacle(c,e))") && nav.contains("if(obstacle(c,e))obstacles.add(e.getEntityBoundingBox())");
        assert nav.contains("!c.adapter.ownsProjectile(c.vehicle,e)") && source(root.resolve("adapter/mcheli/MCHeliAdapter.java")).contains("NativeAccess.get(projectile,\"shootingAircraft\")==root(entity)") : "only this aircraft's outgoing native projectiles may be omitted from navigation obstacles";
        assert nav.contains("obstacles.stream().anyMatch(box->box.intersects(cell))");
        assert source(root.resolve("adapter/flan/FlanAdapter.java")).contains("NativeAccess.get(e, \"wheels\")");
        String ceAdapter=source(root.resolve("adapter/mcheli/MCHeliAdapter.java"));
        assert ceAdapter.contains("new AxisAlignedBB(bounds.minX,bounds.minY,bounds.minZ,bounds.maxX,bounds.maxY,bounds.maxZ)") && ceAdapter.contains("NativeAccess.get(e,\"extraBoundingBox\")");
        assert nav.contains("sweep(c,c.vehicle.getPositionVector(),back,false,true,true,angle)") && nav.contains("sweep(c,c.vehicle.getPositionVector(),back,false,true,true,rotation)");
        assert nav.contains("Math.max(2,distance*.5)") && nav.contains("new double[]{angle,-angle,0}");
        assert nav.contains("Math.min(48,direct.length())") && nav.contains("sweep(c,c.vehicle.getPositionVector(),lookahead,false,true)") : "a short clear prefix must not shortcut a known detour after reversing";
        assert nav.contains("if(detourGoal==null)detourGoal=waypoint") && nav.contains("else goal=detourGoal") : "replanning after a steering shunt must retain the selected side waypoint";
        assert nav.contains("index+1<route.size()&&(DriverController.reached(c.description.bounds(),c.vehicle.posY,route.get(index),true)") && nav.contains("&&sweep(c,c.vehicle.getPositionVector(),route.get(index+1),false,true)") : "covered intermediate points require a safe onward leg";
        assert nav.contains("c.description.has(Capability.REVERSE)&&!config.choice(\"obstacle\").equals(\"WAIT\")");
        assert driver.contains("boolean recovering=navigation.status.equals(\"GROUND_RECOVERY\")") && driver.contains("reverse?(recovering?-.3:-1):1");
        assert nav.contains("width=2*Math.hypot(") && nav.contains("radius*2+6") && nav.contains("start.x()+48") && nav.contains("MathHelper.ceil(hull.minY-.05)");
        assert nav.contains("dotProduct(to.subtract(from))>=0||box.intersects(end)") && nav.contains("!leaving.contains(box)");
        assert nav.contains("speed*2+speed*speed/.04") && driver.contains("!navigation.driveClear(c,reverse,waypoint)") && driver.contains("!c.vehicle.isInWater()");
        assert nav.contains("if(sweep(c,from,to,false,true,false,angle))return true;") && !nav.contains("TURN_RADIUS_CLEARANCE") : "a clear native forward arc must not request obstacle recovery solely because of waypoint angle";
        assert nav.contains("recovery==null&&(index<route.size()||c.driverControl.followingTask())") && nav.contains("Vec3d point=routed?route.get(index):goal") && nav.contains("if(routed&&gap>0&&c.description.turnRadius()>0") && nav.contains("gap<closestGap-.5") && nav.contains("gap>0&&now-approachTick>=100") && nav.contains("reason=turnBlocked?\"ROUTE_TURN_TOO_TIGHT\":noApproach?\"ROUTE_NO_APPROACH\":\"NO_PROGRESS\"") : "direct task and detour orbits must recover after measured non-approach; turn-radius rejection remains scoped to planned route points";
        assert nav.contains("safe[cell]&=~TerrainSnapshot.SUPPORT") && nav.contains("blocks[neighbor]&TerrainSnapshot.SUPPORT");
        assert nav.contains("recoveryHeading") && driver.contains("navigation.recoveryHeading-heading");
        assert ceAdapter.contains("NativeAccess.get(e,\"WheelMng\")") && ceAdapter.contains("Math.toRadians(12 * NativeAccess.number(t,\"mobilityYawOnGround\") * .05)");
        String ceHooks=source(root.resolve("adapter/mcheli/MCHeliHooks.java"));
        assert ceHooks.contains("axis == 2 && NativeAccess.is(vehicle, \"com.norwood.mcheli.plane.MCH_EntityPlane\")") && ceHooks.contains("value * 30 - NativeAccess.result(vehicle, \"getRoll\")") : "CE fixed-wing native roll input must correct the requested bank instead of accumulating local-yaw bank";
        assert ceHooks.contains("Scope s=world.isRemote?null:SHOT.get();") && ceHooks.contains("if(s!=null)projectile.setPosition(projectile.posX,projectile.posY,projectile.posZ);") && ceHooks.indexOf("projectile.setPosition(")<ceHooks.indexOf("world.spawnEntity(projectile)") : "only an authorized native shot may synchronize its projectile box to its unchanged native position before spawning";
        assert ceAdapter.contains("MCHeliHooks.weaponUser(e,wi,i) == occupant(e,0)") && ceAdapter.contains("return MCHeliHooks.weaponUser(e,mountInfo(e,id),id)==npc;") : "station assignment and native firing must agree on the occupied gunner seat";
        assert ceHooks.contains("c.throttle() >= 0 && current > target") && ceHooks.contains("!brake && (c.throttle() < 0 || current > target)") && ceHooks.contains("\"setBrake\", brake") : "tank forward deceleration must not select reverse steering";
        assert nav.contains("new Vec3d(c.vehicle.posX,clamp(terrain+offset+config.number(\"groundHeight\")");
        assert nav.contains("blocksMovement()||state.getMaterial().isLiquid()") && nav.contains("isLeaves(state,world,pos)");
        assert !nav.contains("setPosition(") && !nav.contains("setVelocity(");
        String passengers=source(root.resolve("passenger/PassengerSystem.java"));
        assert passengers.contains("seat.occupant()") && passengers.contains("roleInterface");
        assert !passengers.contains("getPassengers()");
        String storage=source(root.resolve("persistence/VehiclePersistence.java"));
        assert storage.contains("new ExternalStoreBridge(\"cnpcgun\",ID,STATE,KEY)") && storage.contains("store.load(npc,tag)");
        assert storage.contains("store.save(npc,tag)") && storage.contains("store.portable(tag,ID,STATE,KEY)");
        assert !storage.contains("import bin.cnpcplus.api.NbtSeparationApi");
        String combat=source(root.resolve("combat/VehicleCombat.java"));
        assert driver.contains("minimum*minimum-vertical*vertical") && driver.contains("combatDistance=Math.max(combatDistance,firingDistance)") : "retreat must allow an assigned weapon to reach its actual minimum firing range";
        assert driver.contains("config.bool(\"groundHeightHold\")&&delta.y*(arrival.y-c.vehicle.posY)>0") : "terrain height hold must track the altitude destination while preserving a rising avoidance waypoint";
        assert nav.contains("index+1<route.size()&&(DriverController.reached") && nav.contains("route.get(index).x-route.get(index-1).x") && nav.contains("&&sweep(c,c.vehicle.getPositionVector(),route.get(index+1),false,true)") : "only passed internal corners with a safe complete next leg may be skipped";
        assert combat.indexOf("c.adapter.aim(c.vehicle,station,npc,target,config.stationNumber(station.id(),\"precision\"))")<combat.indexOf("now<state.nextFire){state.status=\"CAR_INTERVAL\"") : "moving-target aim must continue between shots";
        assert combat.contains("state.request!=request") && combat.contains("revision==VehicleCore.data(npc).revision");
        assert combat.contains("ammunition.fired(c,npc,station,actualTarget)") && combat.contains("VehicleEvents.AfterFire");
        assert combat.contains("if(!retain||!selection.pending()&&selection.target()!=null)target=selection.target();");
        String script=source(root.resolve("script/CNPCScriptAPI.java"));
        assert script.contains("ScriptContainer.Current") && !script.contains("ScriptContainer.Data");
    }
    private static String source(Path path) throws Exception { return new String(Files.readAllBytes(path),StandardCharsets.UTF_8); }
    private static void rejects(JsonObject input) {
        boolean rejected=false; try {VehicleConfig.read(input);} catch(IllegalArgumentException|IllegalStateException expected) {rejected=true;}
        assert rejected : input;
    }
}
