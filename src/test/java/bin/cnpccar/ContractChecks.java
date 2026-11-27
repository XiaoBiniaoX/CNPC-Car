package bin.cnpccar;

import bin.cnpccar.api.VehicleAdapter.Category;
import bin.cnpccar.api.VehicleAdapter.Control;
import bin.cnpccar.api.VehicleAdapter.Seat;
import bin.cnpccar.api.VehicleAdapter.Station;
import bin.cnpccar.combat.TargetAcquisition;
import bin.cnpccar.config.VehicleConfig;
import bin.cnpccar.core.NpcVehicleData;
import bin.cnpccar.core.PureTasks;
import bin.cnpccar.passenger.PassengerSystem;
import bin.cnpccar.driver.DriverController;
import bin.cnpccar.core.VehicleCore;
import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.ChatFormatting;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import noppes.npcs.entity.data.DataAI;
import top.npcpathfindinglegacy.pathfinding.*;

public final class ContractChecks {
    public static void main(String[] args) throws Exception {
        VehicleConfig config = new VehicleConfig();
        assert !config.bool("infinite") && !config.bool("attackAllies");
        assert config.number("minRange") == 0 && config.speedFraction() == .5;
        assert !VehicleConfig.SCHEMA.containsKey("safeDistance");
        JsonObject legacy = config.write(); legacy.getAsJsonObject("values").addProperty("safeDistance", 128);
        assert VehicleConfig.read(legacy).write().equals(config.write()) : "Retired safety field changed current behavior";
        assert TargetAcquisition.inRange(config, "gun", 0, true) && TargetAcquisition.inRange(config, "gun", 4.99, true);
        assert VehicleConfig.read(config.write()).write().equals(config.write());
        assert !config.bool("ejectable") && config.bool("driverSeatRequired") && !config.bool("hostilePlayers");
        assert config.choice("source").equals("NATIVE") && config.bool("freeEnergy");
        JsonObject explicitEnergy = config.write(); explicitEnergy.getAsJsonObject("values").addProperty("freeEnergy", false);
        assert !VehicleConfig.read(explicitEnergy).bool("freeEnergy") : "Explicit saved fuel consumption was overwritten";
        assert VehicleConfig.read(new JsonObject()).bool("freeEnergy");
        assert !config.bool("groundHeightHold") && config.number("groundHeight") == 24;
        assert !config.bool("alignPathY") && !VehicleConfig.read(new JsonObject()).bool("alignPathY");
        JsonObject aligned = config.write(); aligned.getAsJsonObject("values").addProperty("alignPathY", true);
        assert VehicleConfig.read(aligned).bool("alignPathY");
        JsonObject height = config.write(); height.getAsJsonObject("values").addProperty("groundHeightHold", true);
        height.getAsJsonObject("values").addProperty("groundHeight", 3);
        assert VehicleConfig.read(height).number("groundHeight") == 3;
        height.getAsJsonObject("values").addProperty("groundHeight", 2.99); rejects(height);
        height.getAsJsonObject("values").addProperty("groundHeight", 101); rejects(height);
        for (var entry : VehicleConfig.SCHEMA.entrySet()) {
            var parameter = entry.getValue().parameter();
            assert parameter.validate(config.write().getAsJsonObject("values").get(entry.getKey())) != null;
            JsonObject bad = config.write();
            bad.getAsJsonObject("values").add(entry.getKey(), parameter.min != null
                ? new JsonPrimitive(parameter.min - 1) : new JsonPrimitive(parameter.type.equals("boolean") ? "true" : "unknown"));
            rejects(bad);
        }
        JsonObject bad = config.write(); bad.getAsJsonObject("values").addProperty("unknown", true); rejects(bad);
        bad = config.write(); bad.getAsJsonObject("values").addProperty("fireInterval", 1.5); rejects(bad);
        bad = config.write(); bad.getAsJsonObject("values").addProperty("minRange", 101); rejects(bad);
        bad = config.write(); bad.getAsJsonObject("values").addProperty("minAltitude", 101); rejects(bad);
        bad = config.write(); bad.getAsJsonObject("values").addProperty("depth", 33); rejects(bad);
        String[] speeds = {"SLOW", "MEDIUM", "FAST", "HIGH"}; double[] fractions = {.2, .5, .8, 1};
        for (int i = 0; i < speeds.length; i++) {
            JsonObject input = config.write(); input.getAsJsonObject("values").addProperty("speed", speeds[i]);
            assert VehicleConfig.read(input).speedFraction() == fractions[i];
        }
        JsonObject input = config.write(), station = new JsonObject();
        station.addProperty("enabled", false); station.addProperty("minRange", 10);
        input.getAsJsonObject("stations").add("addon:vehicle/cannon", station);
        VehicleConfig overridden = VehicleConfig.read(input);
        assert !overridden.stationEnabled("addon:vehicle/cannon") && overridden.stationEnabled("other");
        assert overridden.stationNumber("addon:vehicle/cannon", "minRange") == 10;
        assert overridden.stationNumber("addon:vehicle/cannon", "maxRange") == 100;
        assert TargetAcquisition.inRange(overridden, "addon:vehicle/cannon", 2, false);
        assert !TargetAcquisition.inRange(overridden, "addon:vehicle/cannon", 2, true);
        assert !TargetAcquisition.inRange(overridden, "addon:vehicle/cannon", 9.99, true);
        assert TargetAcquisition.inRange(overridden, "addon:vehicle/cannon", 10, true);
        assert TargetAcquisition.inRange(overridden, "addon:vehicle/cannon", 100, true);
        assert TargetAcquisition.inRange(overridden, "addon:vehicle/cannon", 128, false);
        assert !TargetAcquisition.inRange(overridden, "addon:vehicle/cannon", 128, true);
        assert !TargetAcquisition.inRange(overridden, "addon:vehicle/cannon", 128.01, false);
        station.addProperty("minRange", 4); assert VehicleConfig.read(input).stationNumber("addon:vehicle/cannon", "minRange") == 4;
        station.addProperty("minRange", -1); rejects(input);
        station.addProperty("minRange", 101); rejects(input);
        JsonObject detached = config.write(); detached.getAsJsonObject("values").addProperty("infinite", true);
        assert !config.bool("infinite") : "Configuration export shares mutable state";
        for (double value : new double[]{Double.NaN, Double.POSITIVE_INFINITY, -1.01, 1.01}) {
            boolean rejected = false;
            try { new Control(value, 0, 0, 0, 0, 0, .5, false, false, false); }
            catch (IllegalArgumentException expected) { rejected = true; }
            assert rejected : "Invalid driving input accepted";
        }
        assert Control.STOP.brake() && Control.STOP.throttle() == 0;
        assert !VehicleCore.managed(null, null);
        assert bin.cnpccar.adapter.superb.SuperbAim.controller("Barrel") == 1;
        assert bin.cnpccar.adapter.superb.SuperbAim.controller("Turret") == 1;
        assert bin.cnpccar.adapter.superb.SuperbAim.controller("WeaponStationBarrel") == 2;
        assert bin.cnpccar.adapter.superb.SuperbAim.controller("WeaponStation") == 2;
        assert bin.cnpccar.adapter.superb.SuperbAim.controller("Passenger") == -1;
        assert bin.cnpccar.adapter.superb.SuperbAim.controller("Default") == 0;
        assert bin.cnpccar.adapter.superb.SuperbAim.controller("addon:custom_transform") == 0;
        var mechanism = new bin.cnpccar.adapter.superb.SuperbAim();
        List<String> mainWeapons = List.of("Cannon", "MachineGun");
        assert mechanism.select(1, mainWeapons, Set.of(), 0).equals("Cannon");
        assert mechanism.select(2, List.of("PassengerMachineGun"), Set.of(), 0).equals("PassengerMachineGun");
        assert mechanism.owns(1, "Cannon") && !mechanism.owns(1, "MachineGun");
        for (long tick = 1; tick < 20; tick++) assert mechanism.select(1, mainWeapons, Set.of(), tick).equals("Cannon") : "Shared turret stolen while aiming";
        assert mechanism.select(1, mainWeapons, Set.of("Cannon"), 20).equals("Cannon") : "Delayed shot lost its turret";
        mechanism.finish("Cannon");
        assert mechanism.select(1, mainWeapons, Set.of(), 20).equals("Cannon") : "Mechanism changed twice in one tick";
        assert mechanism.select(1, mainWeapons, Set.of(), 21).equals("MachineGun");
        mechanism.finish("MachineGun");
        assert mechanism.select(1, mainWeapons, Set.of(), 22).equals("Cannon");
        assert mechanism.select(1, mainWeapons, Set.of(), 42).equals("MachineGun") : "Unreachable cannon starved another weapon";
        assert mechanism.select(1, List.of(), Set.of(), 43) == null;
        assert mechanism.select(1, mainWeapons, Set.of(), 44).equals("Cannon");
        var threeWeapons = new bin.cnpccar.adapter.superb.SuperbAim();
        assert threeWeapons.select(1, List.of("A", "B", "C"), Set.of(), 0).equals("A");
        threeWeapons.finish("A");
        assert threeWeapons.select(1, List.of("B", "C"), Set.of(), 1).equals("B");
        threeWeapons.finish("B");
        assert threeWeapons.select(1, List.of("A", "C"), Set.of(), 2).equals("C") : "Cooling weapons reset round robin and starved an addon station";
        for (int mask = 0; mask < 128; mask++) {
            boolean driving = (mask & 1) != 0, weapons = (mask & 2) != 0, enabled = (mask & 4) != 0;
            boolean driverWeapons = (mask & 8) != 0, remote = (mask & 16) != 0, nativeDriver = (mask & 32) != 0, nativeRemote = (mask & 64) != 0;
            JsonObject permissionData = config.write(); JsonObject permissionValues = permissionData.getAsJsonObject("values");
            permissionValues.addProperty("weapons", weapons); permissionValues.addProperty("driverWeapons", driverWeapons); permissionValues.addProperty("remoteWeapons", remote);
            JsonObject enabledOverride = new JsonObject(); enabledOverride.addProperty("enabled", enabled);
            permissionData.getAsJsonObject("stations").add("RemoteGun", enabledOverride);
            VehicleConfig permissionConfig = VehicleConfig.read(permissionData);
            Seat operator = new Seat("0", "Operator", driving, true, true, null, Set.of());
            Station remoteGun = new Station("RemoteGun", "Remote gun", Set.of("1"), nativeDriver, nativeRemote, "addon:gun", 10, true);
            boolean expected = weapons && enabled && (!driving || driverWeapons) && remote && nativeRemote;
            assert bin.cnpccar.combat.VehicleCombat.permitted(operator, remoteGun, permissionConfig) == expected : "Remote permission mask=" + mask;
            Station nativeGun = new Station("RemoteGun", "Native gun", Set.of("0"), nativeDriver, nativeRemote, "addon:gun", 10, true);
            expected = weapons && enabled && (!driving || driverWeapons) && (!driving || nativeDriver || remote && nativeRemote);
            assert bin.cnpccar.combat.VehicleCombat.permitted(operator, nativeGun, permissionConfig) == expected : "Native permission mask=" + mask;
            assert !bin.cnpccar.combat.VehicleCombat.permitted(null, remoteGun, permissionConfig);
        }
        Vec3 position = new Vec3(1, 70, 0), enemy = new Vec3(0, 60, 0);
        Vec3 retreat = DriverController.standoff(position, enemy, new Vec3(0, 0, 1), 10);
        assert retreat.equals(new Vec3(10, 70, 0)) : "Retreat moved toward the enemy or changed height";
        assert DriverController.standoff(new Vec3(0, 70, 0), enemy, new Vec3(0, 0, 1), 10).equals(new Vec3(0, 70, -10));
        assert DriverController.standoff(new Vec3(0, 70, 0), enemy, Vec3.ZERO, 10).equals(new Vec3(0, 70, -10));
        AABB hull = new AABB(-3, 70, -6, 3, 73, 6);
        assert DriverController.reached(hull, 70, new Vec3(3, -60, 6), false) : "XZ hull arrival required task height";
        assert !DriverController.reached(hull, 70, new Vec3(3.001, 70, 6), false) : "Waypoint outside the hull was advanced";
        assert !DriverController.reached(hull, 70, new Vec3(0, 71.501, 0), true);
        assert DriverController.reached(hull, 70, new Vec3(0, 71.5, 0), true);
        assert DriverController.horizontalGap(hull, new Vec3(6, 0, 10)) == 5;
        assert DriverController.engage(true, false, 5) && !DriverController.engage(true, false, 5.001);
        assert DriverController.engage(true, true, 50) : "Retreating beyond five blocks abandoned the active enemy";
        assert DriverController.engage(false, false, 50) : "No-task combat could not chase a distant enemy";
        double rotorPitch = DriverController.flightPitch(true, 28, 8, 0, .5);
        assert rotorPitch < 0 && -rotorPitch * 30 > 0 : "Rotor thrust points backward";
        assert DriverController.flightPitch(true, 8, 8, 0, .5) == 0;
        assert DriverController.flightPitch(true, 28, 8, 1, .5) == 0;
        assert DriverController.flightPitch(false, 28, 8, 0, .5) == .5 : "Fixed-wing stick semantics changed";
        DataAI movingPath = new DataAI(null); // Native index methods below do not read an NPC/world.
        for (int i = 0; i < 4; i++) movingPath.appendMovingPath(new int[]{i, 70 + i, i * 10});
        for (int expected : new int[]{0, 1, 2, 3, 0, 1}) {
            assert movingPath.getCurrentMovingPath()[0] == expected : "Native loop skipped a waypoint";
            movingPath.incrementMovingPath();
        }
        movingPath.movingPattern = 1; movingPath.setMovingPos(0);
        for (int expected : new int[]{0, 1, 2, 3, 3, 2, 1, 0}) {
            assert movingPath.getCurrentMovingPath()[0] == expected : "Native back-and-forth order changed";
            movingPath.incrementMovingPath();
        }
        DataAI longPath = new DataAI(null);
        for (int i = 0; i < 13; i++) longPath.appendMovingPath(new int[]{i * 20, i * 10 - 60, i * 30});
        for (int visit = 0; visit < 39; visit++) {
            int[] point = longPath.getCurrentMovingPath();
            assert point[0] == visit % 13 * 20 : "Long loop skipped or reset a point";
            longPath.incrementMovingPath();
        }
        UUID npc = new UUID(0, 1), other = new UUID(0, 2);
        Seat driver = new Seat("driver", "Driver", true, true, true, null, Set.of());
        Seat passenger = new Seat("passenger", "Passenger", false, true, true, null, Set.of());
        Seat occupied = new Seat("occupied", "Occupied", false, true, true, other, Set.of());
        Seat forbidden = new Seat("forbidden", "Forbidden", false, false, true, null, Set.of());
        List<Seat> seats = List.of(driver, occupied, forbidden, passenger);
        assert PassengerSystem.chooseSeat(seats, npc, "", false) == passenger;
        assert PassengerSystem.chooseSeat(seats, npc, null, true) == driver;
        assert PassengerSystem.chooseSeat(seats, npc, "driver", false) == driver;
        assert PassengerSystem.chooseSeat(List.of(occupied, forbidden, driver), npc, "", false) == driver;
        assert PassengerSystem.chooseSeat(seats, npc, "occupied", false) == null;
        assert PassengerSystem.chooseSeat(seats, npc, "forbidden", false) == null;
        Seat current = new Seat("current", "Current", true, true, true, npc, Set.of());
        assert PassengerSystem.chooseSeat(List.of(passenger, current), npc, "", false) == current;
        assert PassengerSystem.chooseSeat(List.of(passenger, current), npc, "passenger", false) == passenger;
        assert PassengerSystem.chooseSeat(List.of(passenger), npc, "", true) == null;
        Component translated = Component.translatable("cnpccar.gui.seatNumber", 2).withStyle(ChatFormatting.GOLD)
            .append(Component.literal(" addon"));
        Seat named = new Seat("named", translated, false, true, true, null, Set.of("gun"));
        Station namedGun = new Station("gun", translated, Set.of("named"), false, false, "addon:gun", 10, true);
        assert Component.Serializer.toJson(named.displayName()).equals(Component.Serializer.toJson(translated));
        assert Component.Serializer.toJson(namedGun.displayName()).equals(named.nameJson());
        Seat roundTrip = bincnpc.gun.common.api.SafeJson.GSON.fromJson(bincnpc.gun.common.api.SafeJson.GSON.toJson(named), Seat.class);
        assert roundTrip.nameJson().equals(named.nameJson()) && roundTrip.displayName().equals(named.displayName());
        UUID nearest = new UUID(0, 3), threat = new UUID(0, 4), designated = new UUID(0, 5);
        List<TargetAcquisition.Candidate> candidates = List.of(
            new TargetAcquisition.Candidate(nearest, 25, false, false, false),
            new TargetAcquisition.Candidate(threat, 100, true, true, false),
            new TargetAcquisition.Candidate(designated, 400, false, false, true));
        assert TargetAcquisition.rank(candidates, "NEAREST").equals(List.of(nearest, threat, designated));
        assert TargetAcquisition.rank(candidates, "THREAT").equals(List.of(threat, nearest, designated));
        assert TargetAcquisition.rank(candidates, "DESIGNATED").equals(List.of(designated, nearest, threat));
        assert TargetAcquisition.rank(List.of(), "NEAREST").isEmpty();
        assert candidates.get(0).id().equals(nearest) : "Ranking mutated its input";
        byte[] blocks = new byte[9 * 4 * 9], sight = new byte[blocks.length]; short[] support = new short[blocks.length];
        Arrays.fill(blocks, (byte)TerrainSnapshot.BODY);
        for (int i = 0; i < 81; i++) { blocks[i] = TerrainSnapshot.SUPPORT; sight[i] = 1; support[i] = 1000; }
        TerrainSnapshot terrain = new TerrainSnapshot(new GridPos(0, 0, 0), 9, 4, 9, 2, 0, false, blocks, .6, 1.8, sight, support);
        Arrays.fill(blocks, (byte)0); Arrays.fill(sight, (byte)1); Arrays.fill(support, (short)0);
        GridPos start = new GridPos(2, 1, 2), end = new GridPos(6, 1, 6);
        assert terrain.fullSupport(start) && terrain.groundLineClear(start, end) : "Snapshot shares mutable capture arrays";
        PureTasks.start();
        try {
            Thread owner = Thread.currentThread();
            Future<PlannedRoute> route = PureTasks.submit(() -> new RoutePlanner(terrain, new RoutePlanner.Settings(5, 100, 0, 0, 1, 4096), Set.of()).search(start, end, 0));
            PlannedRoute planned = route.get(5, TimeUnit.SECONDS); // Bounded test harness wait, never server-tick code.
            assert planned.reached() && !planned.steps().isEmpty();
            assert planned.steps().get(planned.steps().size() - 1).position().equals(end) : "Route stopped outside the actual endpoint";
            GridPos nearby = start.offset(1, 0, 0);
            PlannedRoute shortRoute = new RoutePlanner(terrain, new RoutePlanner.Settings(5, 100, 0, 0, 1, 4096), Set.of()).search(start, nearby, 0);
            assert shortRoute != null && shortRoute.reached() && shortRoute.steps().get(shortRoute.steps().size() - 1).position().equals(nearby)
                : "Short final segment was swallowed by planner accuracy";
            assert PureTasks.result(route, null, "contract route") == planned;
            CountDownLatch entered = new CountDownLatch(2), release = new CountDownLatch(1);
            List<Future<Thread>> running = new ArrayList<>();
            for (int i = 0; i < 2; i++) running.add(PureTasks.submit(() -> { entered.countDown(); release.await(); return Thread.currentThread(); }));
            assert entered.await(5, TimeUnit.SECONDS) : "Two bounded workers did not start";
            List<Future<Integer>> queued = new ArrayList<>();
            for (int i = 0; i < 32; i++) { int value = i; queued.add(PureTasks.submit(() -> value)); }
            assert queued.stream().allMatch(Objects::nonNull);
            assert PureTasks.submit(() -> 33) == null : "Full queue ran on the submitting thread or grew unbounded";
            PureTasks.cancel(queued.get(0)); assert queued.get(0).isCancelled();
            Future<Integer> replacement = PureTasks.submit(() -> 99); assert replacement != null : "Canceled queued work kept its slot";
            release.countDown();
            for (Future<Thread> worker : running) assert worker.get(5, TimeUnit.SECONDS) != owner;
            for (int i = 1; i < queued.size(); i++) assert queued.get(i).get(5, TimeUnit.SECONDS) == i;
            assert replacement.get(5, TimeUnit.SECONDS) == 99;
            CountDownLatch stoppingEntered = new CountDownLatch(2), stoppingRelease = new CountDownLatch(1);
            for (int i = 0; i < 2; i++) PureTasks.submit(() -> { stoppingEntered.countDown(); stoppingRelease.await(); return 0; });
            assert stoppingEntered.await(5, TimeUnit.SECONDS);
            Future<Integer> abandoned = PureTasks.submit(() -> 1);
            PureTasks.stop(); assert abandoned.isCancelled() && PureTasks.submit(() -> 1) == null;
        } finally { PureTasks.stop(); }
        NpcVehicleData data = new NpcVehicleData();
        data.invalidData = new CompoundTag(); data.invalidData.putString("Profiles", "broken-json");
        data.vehicle = UUID.randomUUID(); data.dimension = "minecraft:overworld"; data.seat = "seat0";
        data.pools.put("addon:vehicle/cannon", 20); data.nextSupply = 999;
        NpcVehicleData restored = new NpcVehicleData(); restored.read(data.write());
        assert restored.invalidData.equals(data.invalidData) : "Invalid data backup lost during separated-store round trip";
        assert restored.vehicle.equals(data.vehicle) && restored.seat.equals(data.seat) && restored.pools.equals(data.pools);
        assert restored.profiles.size() == Category.values().length && restored.nextSupply == 0;
        CompoundTag future = data.write(); future.putInt("Version", 2);
        boolean rejected = false;
        try { new NpcVehicleData().read(future); } catch (IllegalArgumentException expected) { rejected = true; }
        assert rejected : "Future NBT data version accepted";
        restored.unbind(); assert restored.vehicle == null && restored.nextSupply == 0 && restored.pools.equals(data.pools);
        JsonObject en = JsonParser.parseString(Files.readString(Path.of("src/main/resources/assets/cnpccar/lang/en_us.json"))).getAsJsonObject();
        JsonObject zh = JsonParser.parseString(Files.readString(Path.of("src/main/resources/assets/cnpccar/lang/zh_cn.json"))).getAsJsonObject();
        assert en.keySet().equals(zh.keySet()) : "Language key mismatch";
        for (Category category : Category.values()) assert en.has("cnpccar.category." + category.name().toLowerCase(Locale.ROOT));
        for (var entry : VehicleConfig.SCHEMA.entrySet()) {
            assert en.has("cnpcgun.config.car." + entry.getKey()) : entry.getKey();
            for (String value : entry.getValue().parameter().values) assert en.has("cnpccar.value." + value.toLowerCase(Locale.ROOT)) : value;
        }
        Pattern codes = Pattern.compile("(?:VehicleResult\\.fail|FireResult\\.rejected)\\(\"([A-Z_]+)\"");
        try (var files = Files.walk(Path.of("src/main/java/bin/cnpccar"))) {
            for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                var match = codes.matcher(Files.readString(file));
                while (match.find()) assert en.has("cnpccar.result." + match.group(1).toLowerCase(Locale.ROOT)) : match.group(1);
            }
        }
        JsonObject mixins = JsonParser.parseString(Files.readString(Path.of("src/main/resources/mixins.cnpccar.json"))).getAsJsonObject();
        for (String group : List.of("mixins", "client")) for (JsonElement name : mixins.getAsJsonArray(group))
            assert Files.isRegularFile(Path.of("src/main/java/bin/cnpccar/mixin/" + name.getAsString().replace('.', '/') + ".java")) : name;
        // Source/API contracts below are static guards, not a replacement for input/Mixin game verification.
        String scroll = Files.readString(Path.of("src/main/java/bin/cnpccar/client/VehicleWandScroll.java"));
        assert scroll.contains("Screen.hasShiftDown() || Screen.hasControlDown()");
        String wand = Files.readString(Path.of("src/main/java/bin/cnpccar/wand/VehicleWand.java"));
        assert wand.contains("VehicleAPI.enter(npc, target, \"\", false)");
        assert wand.contains("public static final int RANGE = 50") && !wand.contains("> 1024") && !wand.contains("<= 256");
        String passengerSource = Files.readString(Path.of("src/main/java/bin/cnpccar/passenger/PassengerSystem.java"));
        assert passengerSource.contains("VehicleWand.RANGE * bin.cnpccar.wand.VehicleWand.RANGE")
            && passengerSource.contains("npc.distanceToSqr(context.vehicle) > 256");
        String wandUi = Files.readString(Path.of("src/main/java/bin/cnpccar/client/VehicleWandScreen.java"));
        assert wandUi.contains("npc.riding ? \"cnpccar.gui.exit\"") && wandUi.contains("if (npc.riding)") && wandUi.contains("+ 20;");
        int pendingReply = wandUi.indexOf("if (packet.sequence() == pendingRequest) pending = false;");
        assert pendingReply >= 0 && pendingReply < wandUi.indexOf("if (packet.sequence() < lastStatusResponse)")
            && wandUi.contains("{ selectionChanged(); return; }") : "Newer preview swallowed a failed operation reply";
        String moving = Files.readString(Path.of("src/main/java/bin/cnpccar/mixin/NpcMovingPathMixin.java"));
        assert moving.contains("\"m_8036_\", \"canUse\", \"m_8045_\", \"canContinueToUse\"") && moving.contains("require = 2")
            && moving.contains("VehicleCore.managed(npc, npc.getVehicle())") && !moving.contains("incrementMovingPath") && !moving.contains("decreaseMovingPath");
        assert mixins.getAsJsonArray("mixins").contains(new JsonPrimitive("NpcMovingPathMixin"));
        String client = Files.readString(Path.of("src/main/java/bin/cnpccar/client/CarClient.java"));
        assert client.contains("DrawerApi.registerPage(") && !client.contains("registerDialogPage(");
        String ui = Files.readString(Path.of("src/main/java/bin/cnpccar/client/VehicleConfigScreen.java"));
        assert ui.contains("extends Screen implements LeaveHandler") && ui.contains("context.closePage().run()");
        assert ui.contains("saveQueue.removeFirst()") && ui.contains("packet.code().equals(\"SUCCESS\")");
        assert bincnpc.gun.api.client.DrawerApi.VERSION == 2;
        assert bincnpc.gun.api.client.LeaveHandler.class.getMethod("requestLeave", Runnable.class).getReturnType() == void.class;
        String protect = Files.readString(Path.of("src/main/java/bin/cnpccar/mixin/superb/SuperbPassengerMixin.java"));
        String render = Files.readString(Path.of("src/main/java/bin/cnpccar/mixin/superb/SuperbNpcRenderMixin.java"));
        String mixinPlugin = Files.readString(Path.of("src/main/java/bin/cnpccar/mixin/CarMixinPlugin.java"));
        assert mixins.getAsJsonArray("client").contains(new JsonPrimitive("superb.SuperbNpcRenderMixin"));
        assert render.contains("vehicle.hidePassenger(npc)") && render.contains("ci.cancel()")
            && render.contains("RenderCustomNpc") && render.contains("render(Lnoppes/npcs/entity/EntityCustomNpc;")
            && mixinPlugin.contains("VehicleEntity.class")
            && mixinPlugin.contains("SuperbNpcRenderMixin");
        assert protect.contains("vehicle.getFirstPassenger()") && protect.contains("passenger instanceof EntityNPCInterface")
            && protect.contains("player.startRiding(vehicle)") && protect.contains("!PassengerSystem.mayEject(passenger)")
            && protect.contains("boarded ? InteractionResult.CONSUME : InteractionResult.FAIL");
        String network = Files.readString(Path.of("src/main/java/bin/cnpccar/network/VehicleNetwork.java"));
        assert network.contains("RATES.computeIfAbsent(player.getUUID()") && network.contains("context.enqueueWork(() -> accept(player, packet))");
        assert network.contains("opening && npc != NoppesUtilServer.getEditingNpc(player)") && network.contains("editing(player, session.npc, false)");
        assert network.contains("session.last = last") && network.contains("request.sequence <= session.last") && network.contains("session.expires = now + 1200");
        assert network.contains("EDITOR_WAND_REQUIRED") && network.contains("EDITOR_PERMISSION") && network.contains("EDITOR_DISTANCE") && network.contains("EDITOR_BINDING_LOST");
        for (String code : List.of("STALE_PAGE", "NPC_NOT_FOUND", "PLAYER_UNAVAILABLE", "EDITOR_DISTANCE", "EDITOR_WAND_REQUIRED", "EDITOR_PERMISSION", "EDITOR_BINDING_LOST"))
            assert en.has("cnpccar.result." + code.toLowerCase(Locale.ROOT));
        assert network.contains("() -> \"2\"") && network.contains("CLOSE, KEEP_ALIVE");
        assert network.contains("nearby(player, request.npc, VehicleWand.RANGE)") && network.contains("inflate(VehicleWand.RANGE)")
            && network.contains("item.addProperty(\"riding\", ride != null)") && !network.contains("nearby(player, request.npc, 32)");
        assert ui.contains("Operation.KEEP_ALIVE") && ui.contains("+ 200") && ui.contains("if (!sessionReady) { send(Operation.OPEN_CONFIG, new JsonObject()); return; }");
        String tooltip = Files.readString(Path.of("src/main/java/bin/cnpccar/mixin/client/GunCarValueMixin.java"));
        assert tooltip.contains("tr(Ljava/lang/String;[Ljava/lang/Object;)Ljava/lang/String;") && tooltip.contains("String key, Object[] args") && tooltip.contains("GuiSupport.tr(key, args)");
        String main = Files.readString(Path.of("src/main/java/bin/cnpccar/CNPCCar.java"));
        assert main.contains("npc.getVehicle().interact(event.getEntity(), event.getHand())") && main.contains("!event.getItemStack().is(noppes.npcs.CustomItems.wand)");
        String superb = Files.readString(Path.of("src/main/java/bin/cnpccar/adapter/superb/SuperbAdapter.java"));
        assert superb.contains("EngineInfo.WheelChair") && superb.contains("npc.setYHeadRot(") && superb.contains("vehicle.getRoll()") && !superb.contains("vehicle.getZRot()");
        assert superb.contains("gun.fireDirection()") && superb.contains("SuperbAim.controller(nativeDirection.isString() ?")
            && superb.contains("if (controller == 0)") && superb.contains("controller == 1") && superb.contains("controller == 2")
            && superb.contains("allowed.contains(\"0\")") : "Native transform mapping lost";
        assert superb.contains("RangeTool.calculateFiringSolution(") && superb.contains("getProjectileVelocity(station.id())")
            && superb.contains("previous.tick() == now") && superb.contains("direction.dot(aim.direction())")
            && superb.contains("mechanism.finish(station.id())") && superb.contains("aim.virtualOrigin()") : "Shared turret or native ballistic aim regressed";
        String diagnostics = Files.readString(Path.of("src/main/java/bin/cnpccar/adapter/superb/SuperbDiagnostics.java"));
        assert diagnostics.contains("now % 20 != 0") && diagnostics.contains("now - observation.printed >= 100")
            && diagnostics.contains("getOrderedPassengers()") && diagnostics.contains("lookupSame=") && diagnostics.contains("coreCompletedTick={}")
            && diagnostics.contains("VehicleCombat.permitted(") && diagnostics.contains("boltNeeded=")
            && diagnostics.contains("npc.getBoundingBox()") && diagnostics.contains("npc.ais.movementType")
            && diagnostics.contains("npc.ais.mountControl") && diagnostics.contains("npc.canFly()")
            && diagnostics.contains("npc.position()") && diagnostics.contains("npc.getDeltaMovement()")
            && diagnostics.contains("vehicle.getDeltaMovementO()") && diagnostics.contains("vehicle.getCombinedAABB()")
            && diagnostics.contains("vehicle.isInWater()") && diagnostics.contains("vehicle.computed().getGravity()")
            && diagnostics.contains("vehicle.downInputDown()") && diagnostics.contains("vehicle.sprintInputDown()")
            && diagnostics.contains("vehicle.computed().getEngineType()")
            && !diagnostics.contains(".canShoot(") && !diagnostics.contains(".startRiding(") && !diagnostics.contains(".stopRiding(")
            && !diagnostics.contains(".bind(") && !diagnostics.contains("modifyGunData(")
            && !diagnostics.contains(".setPos(") && !diagnostics.contains(".setDeltaMovement(")
            && !diagnostics.contains(".setPower(") && !diagnostics.contains(".changeSeat(")
            && !diagnostics.contains(".setForwardInputDown(") : "Diagnostics changed native state";
        assert network.contains("Car Superb wand snapshot") && network.contains("session.ridingSnapshots.put");
        String energy = Files.readString(Path.of("src/main/java/bin/cnpccar/mixin/superb/SuperbEnergyMixin.java"));
        assert energy.contains("\"wheelChairEngine\"") && energy.contains("getFirstPassenger") && energy.contains("getEnergy()I");
        String aim = Files.readString(Path.of("src/main/java/bin/cnpccar/mixin/superb/SuperbCombatMixin.java"));
        assert aim.contains("adjustTurretAngle") && aim.contains("adjustWeaponControllerAngle") && aim.contains("getTurretControllerIndex()");
        assert aim.contains("adapter.controlsAim(vehicle, 1)") && aim.contains("adapter.controlsAim(vehicle, 2)");
        String drive = Files.readString(Path.of("src/main/java/bin/cnpccar/driver/DriverController.java"));
        assert drive.contains("acquired.contains(combatTarget)") && drive.contains("engage(task != null, target == combatTarget")
            && drive.contains("if (task != null && combatTarget == null) { followingTask = true; return task; }")
            && drive.indexOf("if (task != null && combatTarget == null)") < drive.indexOf("return escape;");
        assert drive.contains("goal.equals(retreatGoal)") && !drive.contains("combatReady(") && !drive.contains("safeDistance") && !drive.contains("isInteracting()");
        assert drive.contains("wanted + 180") && drive.contains("reverse ? -.3 : 1") && !drive.contains("steering = -steering");
        String combat = Files.readString(Path.of("src/main/java/bin/cnpccar/combat/VehicleCombat.java"));
        assert combat.contains("permitted(seat, station, config)") && combat.contains("!seat.driver() || config.bool(\"driverWeapons\")")
            && combat.contains("config.bool(\"remoteWeapons\") && station.remoteAllowed()")
            && combat.contains("state.status = result.code()") : "Explicit remote permission was blocked again";
        String gunTarget = Files.readString(Path.of("src/main/java/bin/cnpccar/mixin/superb/SuperbGunTargetMixin.java"));
        assert gunTarget.contains("m_5448_()Lnet/minecraft/world/entity/LivingEntity;") && gunTarget.contains("getTarget()Lnet/minecraft/world/entity/LivingEntity;")
            && gunTarget.contains("VehicleCombat.gunTarget(npc, victim)") && !gunTarget.contains("setTarget(") && !gunTarget.contains("setReturnValue(false)");
        assert combat.contains("npc.getUUID().equals(state.operator)") && combat.contains("victim.getUUID().equals(state.target)")
            && combat.contains("context.adapter.id().equals(\"superbwarfare\")");
        String nativeFire = Files.readString(Path.of("src/main/java/bin/cnpccar/adapter/superb/SuperbNativeFire.java"));
        assert nativeFire.indexOf("context.adapter.ready(request.vehicle, request.station)") < nativeFire.indexOf("nativeWork.run()")
            && nativeFire.contains("request.gun.canShoot(vehicle.getAmmoSupplier())") && nativeFire.contains("ShootEvent.Post") && nativeFire.contains("p.shooter == active.shot.npc()");
        assert combat.contains("if (!state.pending && !config.bool(\"infinite\")")
            && superb.contains("if (!state.pending && !AmmunitionSystem.bypass(config)") : "Queued free shot lost its target or mechanism to a raw-ammo precheck";
        assert !combat.contains("combatReady(") && !combat.contains("safeDistance");
        assert drive.contains("boolean task = followingTask") && drive.contains("boolean movingPath = task && context.destination == null")
            && drive.contains("if (atGoal && task && context.destination != null)") && drive.contains("npc.ais.incrementMovingPath()")
            && drive.contains("config.bool(\"alignPathY\")") && !drive.contains("context.generation++") && !drive.contains("distanceTo(anchor)");
        assert drive.contains("private Vec3 goal(Context context, EntityNPCInterface npc)")
            && passengerSource.contains("context.driverControl.hasGoal(context, npc)") && !passengerSource.contains("context.driverControl.goal(")
            && !drive.contains("context.occupants.stream().anyMatch(npc -> goal.equals(taskGoal");
        assert !drive.contains("combat.hasTarget") && drive.contains("Math.ceil(braking * 10)") && drive.contains("lift += Mth.clamp(vertical - lift, -.03, .03)");
        String navigation = Files.readString(Path.of("src/main/java/bin/cnpccar/driver/Navigation.java"));
        assert navigation.contains("standY(pos) + originOffset") && navigation.contains("rise > context.description.stepHeight() + .05")
            && navigation.contains("body.move(0, rise + .01, 0)") && navigation.contains("holdHeight ? 3") && navigation.contains("aheadFloor")
            && navigation.contains("context.driverControl.absoluteGoal(context, goal) ? 0");
        assert !navigation.contains("setPos(") && !navigation.contains("setDeltaMovement(");
        assert navigation.contains("GROUND_DIRECT") && navigation.contains(".search(start, end, 0)") && navigation.contains("< .6")
            && !navigation.contains("safeDistance");
        assert navigation.indexOf("now - progressTick >= 100") < navigation.indexOf("status = \"GROUND_DIRECT\"")
            && navigation.contains("if (index >= route.size() && capture == null && failures == 0)")
            && navigation.contains("task ? vehicle.getY()") && navigation.contains("config.bool(\"alignPathY\")");
        assert ui.contains("\"obstacle\", \"alignPathY\" -> \"routeRules\"");
        assert superb.contains("name.startsWith(\"@\")") && superb.contains("if (controller == -1)")
            && superb.contains("seat.getMinYaw(), seat.getMaxYaw()") && superb.contains("-seat.getMaxPitch()")
            && superb.contains("passengerDirection(vehicle, station).normalize()")
            && !superb.contains("!mechanisms.get(vehicle).owns") && nativeFire.contains("passengerDirection(active.vehicle, active.station)");
        assert navigation.contains("retryAt = now + 100") && navigation.contains("failures = 0; retryAt = 0; nextPlan = now")
            && navigation.contains("reason.isEmpty() ? \"WAITING_FOR_ROUTE\" : \"NO_SAFE_GROUND_ROUTE\"");
        String eternal = Files.readString(Path.of("src/main/java/bin/cnpccar/adapter/eternal/EternalAdapter.java"));
        assert eternal.contains("unit.left = input.roll() < -.05; unit.right = input.roll() > .05;") && eternal.contains("helicopter.setCollectivePitch(")
            && !eternal.contains("toggleEngine(false)") && eternal.contains("weapon.check(contexts, shot.npc())") && eternal.contains(".shoot(unit.getIndex(), raw.getIndex(), contexts, shot.npc())");
        String vehicleGun = Files.readString(Path.of("src/main/java/bin/cnpccar/mixin/superb/SuperbVehicleGunMixin.java"));
        assert vehicleGun.contains(";getAmmo(Lcom/atsuishio/superbwarfare/data/gun/GunData;)I") && vehicleGun.contains("SuperbNativeFire.noConsume(gun)");
        String reload = Files.readString(Path.of("src/main/java/bin/cnpccar/mixin/superb/SuperbReloadMixin.java"));
        assert reload.contains("method = \"autoReload\"") && !reload.contains("method = \"gunTick\"") && !reload.contains("method = \"reloading\"");
        String eternalAmmo = Files.readString(Path.of("src/main/java/bin/cnpccar/mixin/eternal/EternalAmmoMixin.java"));
        assert eternalAmmo.contains(";startReload()V") && eternalAmmo.contains("weapon.startReload()") && !eternalAmmo.contains("method = \"isReloading\"");
        assert superb.contains("gun.reloading()") && eternal.contains("weapon.isReloading()");
        String mouse = Files.readString(Path.of("src/main/java/bin/cnpccar/mixin/superb/SuperbMouseMixin.java"));
        assert mouse.contains(";mouseInput(DD)V") && mouse.contains("SuperbAdapter.controlledDriver(vehicle) == null") && !mouse.contains("ci.cancel");
        System.out.println("Car remote/native permissions (256 cases), Passenger routing, mechanism fairness/pending/20-tick timeout, zero-range, retreat, hull XZ/optional Y arrival, five-block engagement, 13-point native loop, exact/short native routes, config/control/NBT/seat/ranking/async/language contracts and static authorization/UI/navigation/ballistics/Gun-target/native-chain guards passed (no game launched)");
    }
    private static void rejects(JsonObject input) {
        boolean rejected = false;
        try { VehicleConfig.read(input); } catch (IllegalArgumentException | IllegalStateException expected) { rejected = true; }
        assert rejected : "Invalid configuration accepted: " + input;
    }
}
