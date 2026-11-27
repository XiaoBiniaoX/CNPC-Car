package bin.cnpccar.adapter;

import bin.cnpccar.api.VehicleAdapter.Control;
import bin.cnpccar.api.VehicleAdapter.Station;
import bin.cnpccar.api.VehicleAdapter.Shot;
import bin.cnpccar.api.VehicleAdapter.FireResult;
import bin.cnpccar.adapter.flan.FlanAdapter;
import java.util.function.Consumer;
import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.MathHelper;
import noppes.npcs.entity.EntityNPCInterface;

/** Called only by the optional Flan 5.10 mixins; never references client classes. */
public final class FlanHooks {
    // Entity equality is entityId-only: client twins must never access these server maps.
    private static final Map<Entity, Driver> DRIVERS = new WeakHashMap<>();
    private static final ThreadLocal<ShotScope> SHOT = new ThreadLocal<>();
    private static final Map<Entity, Pending> PENDING = new WeakHashMap<>();
    private static final Map<Entity, Map<String, Pending>> SPINUP = new WeakHashMap<>();
    private static final float MINIGUN_THRESHOLD = 1.0F - 1.0e-6F;
    private static final class Pending {
        final Station station; final Shot shot; final Consumer<FireResult> completion; int before;
        Object oldTarget; ShotScope scope; boolean keyTick;
        Pending(Station station, Shot shot, Consumer<FireResult> completion, int before) { this.station=station; this.shot=shot; this.completion=completion; this.before=before; }
    }
    private FlanHooks() {}

    public static Entity rider(Entity entity) {
        if (NativeAccess.is(entity, "com.flansmod.common.guns.EntityMG")) {
            Entity gunner = (Entity) NativeAccess.get(entity, "gunner");
            if (gunner != null) return gunner;
        }
        return entity.getPassengers().isEmpty() ? null : entity.getPassengers().get(0);
    }

    private static final class Driver {
        final WeakReference<EntityNPCInterface> npc;
        Control input;
        boolean free;
        Float fuel;
        Driver(EntityNPCInterface npc) { this.npc = new WeakReference<>(npc); }
    }

    static final class ShotScope implements AutoCloseable {
        final Entity vehicle;
        final String station;
        final EntityNPCInterface npc;
        final boolean free;
        final FlanAdapter.ShotAmmo ammo;
        int volleys;
        ShotScope(Entity vehicle, Station station, EntityNPCInterface npc, boolean free) {
            if (SHOT.get() != null) throw new IllegalStateException("Nested native shot");
            this.vehicle = vehicle; this.station = station.id(); this.npc = npc; this.free = free;
            this.ammo=free?new FlanAdapter.ShotAmmo(vehicle,station):null; SHOT.set(this);
        }
        @Override public void close() { if(ammo!=null)ammo.close(); SHOT.remove(); }
    }

    public static EntityNPCInterface driver(Entity vehicle) {
        // Side-local seat/rider lookup, also used by client interpolation. No server state here.
        Object[] seats = (Object[]) NativeAccess.call(vehicle, "getSeats");
        if (seats == null || seats.length == 0 || seats[0] == null) return null;
        Entity rider = rider((Entity) seats[0]);
        return rider instanceof EntityNPCInterface ? (EntityNPCInterface) rider : null;
    }

    public static void control(Entity vehicle, EntityNPCInterface npc, Control input, boolean free) {
        if (vehicle.world.isRemote) return;
        if (driver(vehicle) != npc) return;
        Driver d = DRIVERS.get(vehicle);
        if (d == null || d.npc.get() != npc) { d = new Driver(npc); DRIVERS.put(vehicle, d); }
        d.input = input; d.free = free; apply(vehicle);
    }

    public static void beforeTick(Entity vehicle) {
        if (vehicle.world.isRemote) return;
        Driver d = DRIVERS.get(vehicle);
        if (d == null) return;
        if (d.npc.get() == null || d.npc.get() != driver(vehicle)) { release(vehicle); return; }
        if (d.free) {
            Object data = NativeAccess.call(vehicle, "getDriveableData");
            d.fuel = (float) NativeAccess.number(data, "fuelInTank");
            NativeAccess.set(data, "fuelInTank", Math.max(d.fuel, 1000000.0F));
        }
    }

    public static void apply(Entity vehicle) {
        if (vehicle.world.isRemote) return;
        Driver d = DRIVERS.get(vehicle);
        if (d == null || driver(vehicle) != d.npc.get()) return;
        Control c = d.input;
        Object type = NativeAccess.call(vehicle, "getDriveableType");
        double throttle = c.throttle();
        boolean heli = NativeAccess.is(vehicle, "com.flansmod.common.driveables.EntityPlane") && NativeAccess.get(vehicle, "mode").toString().equals("HELI");
        Object axes = heli ? NativeAccess.get(vehicle, "axes") : null;
        boolean recoverAttitude = heli && NativeAccess.number(NativeAccess.call(axes, "getYAxis"), "y") < 0.866;
        if (heli)
            throttle = recoverAttitude || c.hover() ? 0.5 : Math.max(0, Math.min(1, 0.5 + c.lift() * 0.5));
        if (throttle < 0 && NativeAccess.number(type, "maxNegativeThrottle") == 0) throttle = 0;
        NativeAccess.set(vehicle, "throttle", (float) (c.brake() ? 0 : throttle * (heli ? 1 : c.speedFraction())));
        if (NativeAccess.is(vehicle, "com.flansmod.common.driveables.EntityVehicle"))
            // Native tank steering is track differential, independent of travel direction.
            NativeAccess.set(vehicle, "wheelsYaw", (float) (c.steering() * (throttle < 0 && NativeAccess.flag(type, "tank") ? -20 : 20)));
        if (NativeAccess.is(vehicle, "com.flansmod.common.driveables.EntityPlane")) {
            NativeAccess.set(vehicle, "flapsYaw", (float) ((recoverAttitude ? 0 : c.yaw()) * 20));
            double pitch = c.pitch();
            double roll = c.roll();
            if (heli) {
                // Restore the rotor's upward axis before asking for lift or more turning.
                double desired = recoverAttitude ? 0 : MathHelper.clamp(-pitch * 60, -30, 30);
                pitch = MathHelper.clamp((NativeAccess.result(NativeAccess.get(vehicle, "axes"), "getPitch") - desired) / 10, -1, 1);
                roll = MathHelper.clamp(roll + MathHelper.clamp(NativeAccess.result(axes, "getRoll") / 10, -1, 1), -1, 1);
            }
            // Native roll is (right-left)/2 followed by rotateLocalRoll(-roll).
            NativeAccess.set(vehicle, "flapsPitchLeft", (float) ((pitch - roll) * 20));
            NativeAccess.set(vehicle, "flapsPitchRight", (float) ((pitch + roll) * 20));
            if (NativeAccess.flag(type, "hasGear")) NativeAccess.set(vehicle, "varGear", c.gearDown());
        }
    }

    public static void afterTick(Entity vehicle) {
        if (vehicle.world.isRemote) return;
        Driver d = DRIVERS.get(vehicle);
        if (d == null) return;
        restoreFuel(vehicle, d);
        if (d.npc.get() != driver(vehicle)) { DRIVERS.remove(vehicle); return; }
        // Vanilla position packets are ignored after spawn. Use Flan's actual interpolation packet.
        broadcast(vehicle, NativeAccess.create(vehicle.getClass().getClassLoader(),
            "com.flansmod.common.network." + (NativeAccess.is(vehicle, "com.flansmod.common.driveables.EntityPlane")
                ? "PacketPlaneControl" : NativeAccess.is(vehicle,"com.flansmod.common.driveables.mechas.EntityMecha") ? "PacketMechaControl" : "PacketVehicleControl"), vehicle));
    }

    /** Override the native NPC strafe default, not the walking physics. */
    public static Float mechaInput(Entity vehicle, boolean sideways) {
        if (vehicle.world.isRemote) return null;
        EntityNPCInterface npc=driver(vehicle); if(npc==null)return null;
        Driver d=DRIVERS.get(vehicle);
        if(d==null || d.npc.get()!=npc || sideways || d.input.brake())return 0.0F;
        return (float)Math.signum(d.input.throttle());
    }
    public static float mechaSpeed(Entity vehicle,float nativeSpeed) {
        if (vehicle.world.isRemote) return nativeSpeed;
        Driver d=DRIVERS.get(vehicle);
        return d==null || d.npc.get()!=driver(vehicle)?nativeSpeed:(float)(nativeSpeed*Math.abs(d.input.throttle())*d.input.speedFraction());
    }
    public static boolean mechaHead(Entity vehicle,Object seat,Object type) {
        if (vehicle.world.isRemote) return false;
        EntityNPCInterface npc=driver(vehicle); if(npc==null)return false;
        Object axes=NativeAccess.get(vehicle,"axes"), looking=NativeAccess.get(seat,"looking");
        Driver d=DRIVERS.get(vehicle);
        float yaw=(float)NativeAccess.result(looking,"getYaw");
        if(d!=null && d.npc.get()==npc)yaw+=(float)(d.input.steering()*NativeAccess.number(type,"rotateSpeed"));
        float body=(float)NativeAccess.result(axes,"getYaw");
        if(NativeAccess.flag(type,"limitHeadTurn")) {
            float legs=(float)NativeAccess.result(NativeAccess.get(vehicle,"legAxes"),"getYaw");
            float limit=(float)NativeAccess.number(type,"limitHeadTurnValue");
            yaw=legs+MathHelper.clamp(MathHelper.wrapDegrees(body+yaw-legs),-limit,limit)-body;
        }
        NativeAccess.call(axes,"rotateGlobalYaw",yaw);
        NativeAccess.call(looking,"rotateGlobalYaw",-yaw);
        NativeAccess.call(NativeAccess.get(seat,"playerLooking"),"rotateGlobalYaw",-yaw);
        return true;
    }
    public static boolean mechaUseAllowed(Entity vehicle,boolean left) {
        if (vehicle.world.isRemote) return true;
        EntityNPCInterface npc=driver(vehicle); if(npc==null)return true;
        ShotScope s=SHOT.get();
        return s!=null && s.vehicle==vehicle && s.npc==npc && s.station.equals(left?"arm:left":"arm:right");
    }

    private static void restoreFuel(Entity vehicle, Driver d) {
        if (d.fuel != null) { NativeAccess.set(NativeAccess.call(vehicle, "getDriveableData"), "fuelInTank", d.fuel); d.fuel = null; }
    }

    public static void release(Entity vehicle) {
        if (vehicle.world.isRemote) return;
        Driver d = DRIVERS.remove(vehicle);
        if (d != null) restoreFuel(vehicle, d);
        cancelShot(vehicle, null);
    }
    public static void releaseDriver(Entity vehicle, EntityNPCInterface npc) {
        if (vehicle.world.isRemote) return;
        cancelShot(vehicle,npc);
        Driver d=DRIVERS.get(vehicle); if(d==null || d.npc.get()!=npc)return;
        if(driver(vehicle)==npc) { d.input=Control.STOP; apply(vehicle); }
        DRIVERS.remove(vehicle); restoreFuel(vehicle,d);
    }

    public static void broadcast(Entity vehicle, Object packet) {
        if (vehicle.world.isRemote) return;
        Object handler = NativeAccess.staticCall(vehicle.getClass().getClassLoader(), "com.flansmod.common.FlansMod", "getPacketHandler");
        NativeAccess.call(handler, "sendToAllAround", packet, vehicle.posX, vehicle.posY, vehicle.posZ, 512.0F, vehicle.dimension);
    }

    public static Boolean fuel(Entity vehicle, boolean enough) {
        if (vehicle.world.isRemote) return null;
        if (driver(vehicle) == null) return null;
        Object data = NativeAccess.call(vehicle, "getDriveableData");
        boolean needs = (Boolean) NativeAccess.staticGet(vehicle.getClass().getClassLoader(), "com.flansmod.common.teams.TeamsManager", "vehiclesNeedFuel");
        if (!needs) return true;
        Object engine = NativeAccess.get(data, "engine");
        return engine != null && NativeAccess.number(data, "fuelInTank") >
            (enough ? NativeAccess.number(engine, "fuelConsumption") * Math.abs(NativeAccess.number(vehicle, "throttle")) : 0);
    }

    public static boolean noConsume() { ShotScope s = SHOT.get(); return s != null && s.free; }
    public static void emitted() { ShotScope s = SHOT.get(); if (s != null) s.volleys++; }
    public static EntityNPCInterface shooter() { ShotScope s = SHOT.get(); return s == null ? null : s.npc; }
    public static void damage(ItemStack stack, int amount, net.minecraft.entity.EntityLivingBase original) {
        if (!noConsume()) stack.damageItem(amount, shooter() != null ? shooter() : original);
    }

    public static FireResult fire(Entity vehicle, Station station, Shot shot, Consumer<FireResult> completion) {
        if (vehicle.world.isRemote) return FireResult.rejected("CLIENT_SIDE");
        FlanAdapter adapter = new FlanAdapter();
        int before = adapter.ammunition(vehicle, station);
        if (NativeAccess.is(vehicle, "com.flansmod.common.guns.EntityAAGun")) {
            if (PENDING.containsKey(vehicle)) return FireResult.rejected("NATIVE_SHOT_PENDING");
            PENDING.put(vehicle, new Pending(station,shot,completion,before));
            return new FireResult(true,0,"SUBMITTED");
        }
        boolean minigun=false;
        if (station.id().equals("primary") || station.id().equals("secondary"))
            minigun=NativeAccess.get(NativeAccess.call(vehicle,"getDriveableType"),station.id().equals("secondary")?"modeSecondary":"modePrimary").toString().equals("MINIGUN");
        else if (station.id().startsWith("gun:")) {
            Object seat=NativeAccess.call(vehicle,"getSeat",Integer.parseInt(station.id().substring(4)));
            minigun=NativeAccess.get(NativeAccess.get(NativeAccess.get(seat,"seatInfo"),"gunType"),"mode").toString().equals("MINIGUN");
        }
        if (minigun) {
            Map<String,Pending> stations = SPINUP.computeIfAbsent(vehicle,e -> new LinkedHashMap<>());
            if (stations.containsKey(station.id())) return FireResult.rejected("NATIVE_SHOT_PENDING");
            stations.put(station.id(),new Pending(station,shot,completion,before));
            return new FireResult(true,0,"SUBMITTED");
        }
        int volleys;
        try (ShotScope scope = new ShotScope(vehicle, station, shot.npc(), shot.noConsume())) {
            if (station.id().equals("primary") || station.id().equals("secondary"))
                NativeAccess.call(vehicle, "shoot", station.id().equals("secondary"));
            else if(station.id().startsWith("arm:"))NativeAccess.call(vehicle,"useItem",station.id().equals("arm:left"));
            else if (station.id().startsWith("gun:")) {
                Entity seat = (Entity) NativeAccess.call(vehicle, "getSeat", Integer.parseInt(station.id().substring(4)));
                passengerFire(seat);
            } else if (NativeAccess.is(vehicle, "com.flansmod.common.guns.EntityMG")) {
                // The private native fire() accepts null gunner and still fires; debit needs the NPC hook.
                NativeAccess.call(vehicle, "fire");
                NativeAccess.set(vehicle, "isShooting", false);
            }
            volleys = scope.volleys;
        }
        if (volleys == 0) return FireResult.rejected("NATIVE_DID_NOT_FIRE");
        FireResult result = new FireResult(true, Math.max(0, before - adapter.ammunition(vehicle, station)), "FIRED");
        completion.accept(result);
        return new FireResult(true, 0, "SUBMITTED");
    }

    private static Pending spinning(Entity vehicle, String station) {
        if (vehicle.world.isRemote) return null;
        Map<String,Pending> stations=SPINUP.get(vehicle);
        return stations==null?null:stations.get(station);
    }

    /** Runs after the player-only base tick has cleared held, before native spin integration. */
    public static void minigunHeld(Entity vehicle) {
        if (vehicle.world.isRemote) return;
        for (boolean secondary : new boolean[]{false,true}) {
            String id=secondary?"secondary":"primary";
            Pending p=spinning(vehicle,id);
            if (p==null) continue;
            if (vehicle.isDead || driver(vehicle)!=p.shot.npc() || !p.shot.valid().getAsBoolean()) {
                finishSpin(vehicle,p,FireResult.rejected("CANCELLED"));
            } else NativeAccess.call(vehicle,"updateKeyHeldState",secondary?8:9,true);
        }
    }

    /** Only the matching authorized NPC branch gets the float fixed-point tolerance. */
    public static float minigunThreshold(Entity vehicle, boolean secondary, float original) {
        if (vehicle.world.isRemote) return original;
        Pending p=spinning(vehicle,secondary?"secondary":"primary");
        return p!=null && driver(vehicle)==p.shot.npc()
            && NativeAccess.flag(vehicle,secondary?"secondaryShootHeld":"primaryShootHeld")
            && p.shot.valid().getAsBoolean() ? MINIGUN_THRESHOLD : original;
    }

    public static boolean beforeShoot(Entity vehicle, boolean secondary) {
        if (vehicle.world.isRemote) return true;
        EntityNPCInterface npc=driver(vehicle);
        if (npc==null) return true; // Do not change native player shooting.
        String id=secondary?"secondary":"primary";
        ShotScope active=SHOT.get();
        if (active!=null) return active.vehicle==vehicle && active.npc==npc && active.station.equals(id);
        Pending p=spinning(vehicle,id);
        if (p==null) return false;
        if (vehicle.isDead || npc!=p.shot.npc() || !p.shot.valid().getAsBoolean()) {
            finishSpin(vehicle,p,FireResult.rejected("CANCELLED")); return false;
        }
        if (!NativeAccess.flag(vehicle,secondary?"secondaryShootHeld":"primaryShootHeld")
            || NativeAccess.number(vehicle,secondary?"minigunSpeedSecondary":"minigunSpeedPrimary")<=MINIGUN_THRESHOLD
            || NativeAccess.result(vehicle,"getShootDelay",secondary)>0) return false;
        p.before=new FlanAdapter().ammunition(vehicle,p.station);
        p.scope=new ShotScope(vehicle,p.station,p.shot.npc(),p.shot.noConsume());
        return true;
    }

    public static void afterShoot(Entity vehicle, boolean secondary) {
        if (vehicle.world.isRemote) return;
        Pending p=spinning(vehicle,secondary?"secondary":"primary");
        if (p==null || p.scope==null) return;
        int fired=p.scope.volleys;
        p.scope.close(); p.scope=null;
        finishSpin(vehicle,p,fired>0?new FireResult(true,Math.max(0,p.before-new FlanAdapter().ammunition(vehicle,p.station)),"FIRED"):FireResult.rejected("NATIVE_DID_NOT_FIRE"));
    }

    private static void finishSpin(Entity vehicle, Pending p, FireResult result) {
        if (vehicle.world.isRemote) return;
        Map<String,Pending> stations=SPINUP.get(vehicle);
        stations.remove(p.station.id());
        if (stations.isEmpty()) SPINUP.remove(vehicle);
        // A player replacing the NPC retains their own native held state.
        if (p.station.id().startsWith("gun:")) {
            Entity seat=(Entity)NativeAccess.call(vehicle,"getSeat",Integer.parseInt(p.station.id().substring(4)));
            if (seat!=null && (rider(seat)==null || rider(seat) instanceof EntityNPCInterface))
                NativeAccess.call(seat,"updateKeyHeldState",9,false);
        } else if (NativeAccess.call(vehicle,"getDriver")==null)
            NativeAccess.call(vehicle,"updateKeyHeldState",p.station.id().equals("secondary")?8:9,false);
        p.completion.accept(result);
    }

    /** One native key tick after the seat's own .95F decay, never one key per fire retry. */
    public static void passengerTick(Entity seat) {
        if (seat.world.isRemote) return;
        Entity vehicle=(Entity)NativeAccess.get(seat,"driveable");
        if (vehicle==null) return;
        Pending p=spinning(vehicle,"gun:"+NativeAccess.integer(seat,"seatID"));
        if (p==null) return;
        if (seat.isDead || vehicle.isDead || rider(seat)!=p.shot.npc()) {
            finishSpin(vehicle,p,FireResult.rejected("CANCELLED")); return;
        }
        NativeAccess.call(seat,"updateKeyHeldState",9,true);
        // The seat mixin returns after native +.15F, before player-only casts/offsets.
        p.keyTick=true;
        NativeAccess.call(seat,"serverHandleKeyPress",9,null);
        p.keyTick=false;
    }

    public static boolean passengerKeyAllowed(Entity seat) {
        if (seat.world.isRemote) return true;
        Entity vehicle=(Entity)NativeAccess.get(seat,"driveable");
        if (vehicle==null) return false;
        Pending p=spinning(vehicle,"gun:"+NativeAccess.integer(seat,"seatID"));
        if (p==null) return false;
        if (vehicle.isDead || seat.isDead || rider(seat)!=p.shot.npc() || !p.shot.valid().getAsBoolean()) {
            finishSpin(vehicle,p,FireResult.rejected("CANCELLED")); return false;
        }
        return p.keyTick && NativeAccess.flag(seat,"shooting");
    }

    public static void afterPassengerSpin(Entity seat) {
        if (seat.world.isRemote) return;
        Entity vehicle=(Entity)NativeAccess.get(seat,"driveable");
        Pending p=spinning(vehicle,"gun:"+NativeAccess.integer(seat,"seatID"));
        if (p==null || NativeAccess.number(seat,"minigunSpeed")<=2 || NativeAccess.number(seat,"gunDelay")>0) return;
        p.before=new FlanAdapter().ammunition(vehicle,p.station);
        int fired;
        try (ShotScope scope=new ShotScope(vehicle,p.station,p.shot.npc(),p.shot.noConsume())) {
            passengerFire(seat); fired=scope.volleys;
        }
        finishSpin(vehicle,p,fired>0?new FireResult(true,Math.max(0,p.before-new FlanAdapter().ammunition(vehicle,p.station)),"FIRED"):FireResult.rejected("NATIVE_DID_NOT_FIRE"));
    }

    public static void passengerFire(Entity seat) {
        if (seat.world.isRemote) return;
        if (!(seat.getControllingPassenger() instanceof EntityNPCInterface)) return;
        Object info = NativeAccess.get(seat, "seatInfo"), gun = NativeAccess.get(info, "gunType");
        Entity vehicle = (Entity) NativeAccess.get(seat, "driveable");
        ShotScope scope=SHOT.get();
        if (scope==null || scope.vehicle!=vehicle || scope.npc!=rider(seat)
            || !scope.station.equals("gun:"+NativeAccess.integer(seat,"seatID"))) return;
        if (gun == null || NativeAccess.number(seat, "gunDelay") > 0) return;
        if (NativeAccess.get(gun, "mode").toString().equals("MINIGUN") && NativeAccess.number(seat,"minigunSpeed") <= 2) return;
        if (!(Boolean) NativeAccess.staticGet(vehicle.getClass().getClassLoader(), "com.flansmod.common.teams.TeamsManager", "bulletsEnabled")) return;
        ItemStack[] ammo = (ItemStack[]) NativeAccess.get(NativeAccess.call(vehicle, "getDriveableData"), "ammo");
        int slot = NativeAccess.integer(info, "gunnerID");
        if (slot < 0 || slot >= ammo.length) return;
        ItemStack stack = ammo[slot];
        if (stack == null || stack.isEmpty() || !NativeAccess.is(stack.getItem(), "com.flansmod.common.guns.ItemShootable")) return;
        Object bullet = NativeAccess.get(stack.getItem(), "type");
        if (!NativeAccess.is(bullet, "com.flansmod.common.guns.BulletType") || !(Boolean) NativeAccess.call(gun, "isCorrectAmmo", bullet)) return;
        Object axes = NativeAccess.get(vehicle, "axes");
        Object origin = NativeAccess.call(axes, "findLocalVectorGlobally", NativeAccess.get(info, "gunOrigin"));
        Object offset = vector(vehicle, 0, seat.getControllingPassenger().getMountedYOffset(), 0);
        offset = NativeAccess.call(axes, "findLocalVectorGlobally", offset);
        origin = vector(vehicle, vehicle.posX + NativeAccess.number(origin, "x") + NativeAccess.number(offset, "x"),
            vehicle.posY + NativeAccess.number(origin, "y") + NativeAccess.number(offset, "y"),
            vehicle.posZ + NativeAccess.number(origin, "z") + NativeAccess.number(offset, "z"));
        Object direction = NativeAccess.call(axes, "findLocalVectorGlobally", NativeAccess.call(NativeAccess.get(seat, "looking"), "getXAxis"));
        Object fireable = NativeAccess.create(vehicle.getClass().getClassLoader(), "com.flansmod.common.guns.FireableGun", gun,
            (float) NativeAccess.number(gun, "damage"), (float) NativeAccess.number(gun, "bulletSpread"),
            (float) NativeAccess.number(gun, "bulletSpeed"), NativeAccess.get(gun, "spreadPattern"));
        launch(vehicle, scope.npc, fireable, bullet, NativeAccess.integer(gun, "numBullets") * NativeAccess.integer(bullet, "numBullets"), origin, direction);
        if (!noConsume()) {
            int damage = stack.getItemDamage() + 1;
            if (damage >= stack.getMaxDamage()) { stack.setItemDamage(0); stack.shrink(1); } else stack.setItemDamage(damage);
            if (stack.isEmpty()) ammo[slot] = ItemStack.EMPTY;
        }
        NativeAccess.set(seat, "gunDelay", (float) NativeAccess.number(gun, "shootDelay"));
        if (NativeAccess.integer(seat, "soundDelay") <= 0) { sound(seat, gun, false); NativeAccess.set(seat, "soundDelay", NativeAccess.integer(gun, "shootSoundLength")); }
    }

    private static Object vector(Entity e, double x, double y, double z) {
        return NativeAccess.create(e.getClass().getClassLoader(), "com.flansmod.common.vector.Vector3f", x, y, z);
    }
    private static void launch(Entity vehicle, Entity source, Object gun, Object bullet, int count, Object origin, Object direction) {
        Object fired = NativeAccess.create(vehicle.getClass().getClassLoader(), "com.flansmod.common.guns.FiredShot", gun, bullet, source);
        NativeAccess.staticCall(vehicle.getClass().getClassLoader(), "com.flansmod.common.guns.ShotHandler", "fireGun", vehicle.world, fired, count, origin, direction);
    }
    private static void sound(Entity e, Object type, boolean distort) {
        NativeAccess.staticCall(e.getClass().getClassLoader(), "com.flansmod.common.network.PacketPlaySound", "sendSoundPacket",
            e.posX, e.posY, e.posZ, 50.0, e.dimension, NativeAccess.get(type, "shootSound"), distort);
    }
    public static void beforeAA(Entity e) {
        if (e.world.isRemote) return;
        Pending p=PENDING.get(e); if (p==null) return;
        if (e.isDead || !p.shot.valid().getAsBoolean() || rider(e)!=p.shot.npc()) { cancelShot(e,null); return; }
        p.oldTarget=NativeAccess.get(e,"target");
        p.scope=new ShotScope(e,p.station,p.shot.npc(),p.shot.noConsume());
        // Enter only the existing non-player firing branch, after sentry targeting has run.
        NativeAccess.set(e,"target",p.shot.npc());
    }
    public static void afterAA(Entity e) {
        if (e.world.isRemote) return;
        Pending p=PENDING.remove(e); if(p==null)return;
        int fired=p.scope==null?0:p.scope.volleys;
        if(p.scope!=null) { NativeAccess.set(e,"target",p.oldTarget); p.scope.close(); }
        p.completion.accept(fired>0?new FireResult(true,Math.max(0,p.before-new FlanAdapter().ammunition(e,p.station)),"FIRED"):FireResult.rejected("NATIVE_DID_NOT_FIRE"));
    }
    public static void cancelShot(Entity e, EntityNPCInterface npc) {
        cancelShot(e,null,npc);
    }
    public static void cancelShot(Entity e, String station, EntityNPCInterface npc) {
        if (e.world.isRemote) return;
        Pending p=PENDING.get(e);
        if(p!=null && (npc==null || p.shot.npc()==npc) && (station==null || p.station.id().equals(station))) {
            PENDING.remove(e);
            if(p.scope!=null) { NativeAccess.set(e,"target",p.oldTarget); p.scope.close(); }
            p.completion.accept(FireResult.rejected("CANCELLED"));
        }
        Map<String,Pending> stations=SPINUP.get(e);
        if(stations!=null) for(Pending pending:new ArrayList<>(stations.values()))
            if((npc==null || pending.shot.npc()==npc) && (station==null || pending.station.id().equals(station)))
                finishSpin(e,pending,FireResult.rejected("CANCELLED"));
    }

    public static void mgDebit(ItemStack stack, Entity e) { if (!noConsume() && shooter() != null) stack.damageItem(1, shooter()); }
    public static void initShot(Object shot) {
        ShotScope scope = SHOT.get();
        if (scope != null && !scope.vehicle.world.isRemote) SHOT_OWNERS.put(shot, new WeakReference<>(scope.npc));
    }
    private static final Map<Object, WeakReference<EntityNPCInterface>> SHOT_OWNERS = new WeakHashMap<>();
    public static net.minecraft.util.DamageSource damageSource(Object shot) {
        java.util.Optional<?> source = (java.util.Optional<?>) NativeAccess.call(shot, "getShooterOptional");
        if (!source.isPresent() || ((Entity)source.get()).world.isRemote) return null;
        WeakReference<EntityNPCInterface> ref = SHOT_OWNERS.get(shot);
        EntityNPCInterface npc = ref == null ? null : ref.get();
        if (npc == null) return null;
        Object gun = NativeAccess.call(shot, "getFireableGun");
        return new net.minecraft.util.EntityDamageSourceIndirect((String) NativeAccess.call(gun, "getShortName"), (Entity) source.get(), npc).setProjectile();
    }

    /** Translate the existing wheel state with the interpolated chassis, not a second physics engine. */
    public static void moveWheelFrame(Entity vehicle, Vec3d oldPosition, Object oldAxes) {
        if (!vehicle.world.isRemote) return;
        Object axes = NativeAccess.get(vehicle, "axes");
        for (Object object : (Object[]) NativeAccess.get(vehicle, "wheels")) {
            if (object == null) continue;
            Entity wheel = (Entity) object;
            Object v = NativeAccess.create(vehicle.getClass().getClassLoader(), "com.flansmod.common.vector.Vector3f",
                wheel.posX - oldPosition.x, wheel.posY - oldPosition.y, wheel.posZ - oldPosition.z);
            v = NativeAccess.call(axes, "findLocalVectorGlobally", NativeAccess.call(oldAxes, "findGlobalVectorLocally", v));
            double x = vehicle.posX + NativeAccess.number(v, "x"), y = vehicle.posY + NativeAccess.number(v, "y"), z = vehicle.posZ + NativeAccess.number(v, "z");
            wheel.prevPosX += x - wheel.posX; wheel.prevPosY += y - wheel.posY; wheel.prevPosZ += z - wheel.posZ;
            wheel.setPosition(x, y, z);
        }
    }
}
