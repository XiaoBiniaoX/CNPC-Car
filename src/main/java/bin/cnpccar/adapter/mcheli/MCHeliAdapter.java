package bin.cnpccar.adapter.mcheli;

import bin.cnpccar.adapter.NativeAccess;
import bin.cnpccar.api.VehicleAdapter;
import bin.cnpccar.api.VehicleResult;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.entity.Entity;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import noppes.npcs.entity.EntityNPCInterface;

/** Native MCHeli CE 1.5.1 aircraft, ground vehicles, ships, and GLTD. */
public final class MCHeliAdapter implements VehicleAdapter {
    private static final String BASE = "com.norwood.mcheli.";
    @Override public String id() { return "mcheli"; }
    @Override public Entity root(Entity e) {
        if (NativeAccess.is(e, BASE + "aircraft.MCH_EntitySeat")) return (Entity) NativeAccess.call(e, "getParent");
        if (NativeAccess.is(e, BASE + "aircraft.MCH_EntityHitBox")) return (Entity) NativeAccess.get(e, "parent");
        return e;
    }
    private static boolean gltd(Entity e) { return NativeAccess.is(e, BASE + "gltd.MCH_EntityGLTD"); }
    @Override public boolean supports(Entity e) { e = root(e); return NativeAccess.is(e, BASE + "aircraft.MCH_EntityAircraft") || gltd(e); }
    @Override public boolean valid(Entity entity) {
        Entity e = root(entity);
        return e != null && !e.isDead && supports(e) && (gltd(e) || NativeAccess.call(e, "getAcInfo") != null && !(Boolean) NativeAccess.call(e, "isDestroyed"));
    }
    @Override public double heading(Entity entity) { Entity e=root(entity); return gltd(e)?e.rotationYaw:NativeAccess.result(e,"getYaw"); }
    private static Object info(Entity e) { return NativeAccess.call(e, "getAcInfo"); }
    private static int index(String id, String prefix) { return id.startsWith(prefix) ? Integer.parseInt(id.substring(prefix.length())) : -1; }
    private static Object weapon(Entity e, Station s) { return NativeAccess.call(e, "getWeapon", index(s.id(), "weapon:")); }
    private static Object mountInfo(Entity e, int id) { return NativeAccess.call(info(e), "getWeaponById", id); }
    private static int weaponSeat(Entity e, int id) { return (int) NativeAccess.result(e, "getWeaponSeatID", NativeAccess.call(e, "getWeaponInfoById", id), mountInfo(e, id)); }
    private static Entity seat(Entity e, int id) { return id == 0 ? e : (Entity) NativeAccess.call(e, "getSeat", id - 1); }
    private static Entity occupant(Entity e, int id) { return gltd(e) ? MCHeliHooks.rider(e) : (Entity) NativeAccess.call(e, "getEntityBySeatId", id); }
    private static boolean humanSeat(Object seatInfo) { return seatInfo != null && !NativeAccess.is(seatInfo, BASE + "aircraft.MCH_SeatRackInfo"); }
    private static boolean fixed(Entity e, Object t) { return NativeAccess.is(e, BASE + "vehicle.MCH_EntityVehicle") && !NativeAccess.flag(t, "isEnableMove"); }
    @Override public Description describe(Entity entity) {
        Entity e = root(entity);
        if (gltd(e)) return new Description(new ResourceLocation("mcheli", "gltd"), Category.FIXED, EnumSet.of(Capability.WEAPONS, Capability.TURRET),
            Collections.singletonList(new Seat("seat:0", "Designator", false, true, true, occupant(e,0) == null ? null : occupant(e,0).getUniqueID(), Collections.singleton("cas"))),
            Collections.singletonList(new Station("cas", "Close air support", Collections.singleton("seat:0"), false, false, "a10", 0, true)), e.getEntityBoundingBox(), 0, 0, 0);
        Object t = info(e); Category category;
        if (NativeAccess.is(e, BASE + "helicopter.MCH_EntityHeli")) category = Category.HELICOPTER;
        else if (NativeAccess.is(e, BASE + "plane.MCH_EntityPlane")) category = Category.AIRPLANE;
        else if (NativeAccess.is(e, BASE + "ship.MCH_EntityShip")) category = Category.BOAT;
        else if (NativeAccess.is(e, BASE + "tank.MCH_EntityTank")) category = Category.TANK;
        else category = fixed(e,t) ? Category.FIXED : Category.CAR;
        boolean moving = category != Category.FIXED;
        EnumSet<Capability> caps = EnumSet.noneOf(Capability.class);
        if (moving) caps.add(Capability.DRIVER);
        if ((int) NativeAccess.result(e, "getMaxFuel") > 0) caps.add(Capability.FUEL);
        if (category == Category.HELICOPTER || category == Category.AIRPLANE) caps.addAll(Arrays.asList(Capability.AIR, Capability.TAKE_OFF, Capability.LAND));
        if (category == Category.HELICOPTER) caps.add(Capability.HOVER);
        if (category == Category.TANK || category == Category.CAR) caps.add(Capability.GROUND);
        if (category == Category.BOAT || NativeAccess.flag(t, "isFloat")) caps.add(Capability.WATER);
        if (NativeAccess.flag(t, "enableBack")) caps.add(Capability.REVERSE);
        if (NativeAccess.get(e, "partLandingGear") != null) caps.add(Capability.GEAR);
        List<Station> stations = new ArrayList<>(); int count = (int) NativeAccess.result(e, "getWeaponNum");
        for (int i = 0; i < count; i++) {
            Object w = NativeAccess.call(e, "getWeapon", i), wi = mountInfo(e, i); if (wi == null) continue;
            int sid = weaponSeat(e,i); Set<String> seats = new LinkedHashSet<>();
            if (sid >= 0 && sid < ((List<?>) NativeAccess.get(t, "seatList")).size()) seats.add("seat:" + sid);
            if (NativeAccess.flag(wi, "canUsePilot") && MCHeliHooks.weaponUser(e,wi,i) == occupant(e,0)) seats.add("seat:0");
            boolean free = (int) NativeAccess.result(w, "getMagSize") <= 0;
            stations.add(new Station("weapon:" + i, String.valueOf(NativeAccess.call(w, "getDisplayName")), seats, seats.contains("seat:0"), false,
                String.valueOf(NativeAccess.call(w, "getName")), free ? 0 : Math.max(0,(int) NativeAccess.result(w, "getMaxAmmo")), true));
            if (!free) caps.add(Capability.AMMUNITION);
            if ((Boolean) NativeAccess.staticCall(e.getClass().getClassLoader(), BASE + "aircraft.MCH_EntityAircraft", "hasWeaponYawControl", wi)) caps.add(Capability.TURRET);
        }
        if (!stations.isEmpty()) caps.add(Capability.WEAPONS);
        List<Seat> seats = new ArrayList<>(); List<?> nativeSeats = (List<?>) NativeAccess.get(t, "seatList");
        AxisAlignedBB bounds = e.getEntityBoundingBox();
        for (int i = 0; i < nativeSeats.size(); i++) {
            Entity occupied = occupant(e,i), mount = seat(e,i); Set<String> ids = new LinkedHashSet<>();
            for (Station s : stations) if (s.seats().contains("seat:" + i)) ids.add(s.id());
            boolean allowed = humanSeat(nativeSeats.get(i));
            if (i == 0 && (!(Boolean) NativeAccess.call(e, "isUAV") && NativeAccess.flag(t, "canRide")) || i > 0 && allowed) {
                // Existence and exclusions are checked again by enter; previews retain real occupancy.
            } else allowed = false;
            seats.add(new Seat("seat:" + i, i == 0 && moving ? "Pilot / Driver" : "Seat " + i, i == 0 && moving, allowed && mount != null, allowed, occupied == null ? null : occupied.getUniqueID(), ids));
            if (mount != null) bounds = bounds.union(mount.getEntityBoundingBox());
        }
        if (seats.size() > 1) caps.add(Capability.PASSENGER);
        if (caps.contains(Capability.GROUND)) {
            // Native box subclasses test live extra boxes without including them in their numeric bounds.
            bounds = new AxisAlignedBB(bounds.minX,bounds.minY,bounds.minZ,bounds.maxX,bounds.maxY,bounds.maxZ);
            for (Object box : (Object[]) NativeAccess.get(e,"extraBoundingBox")) if (!NativeAccess.flag(box,"isERA") || NativeAccess.flag(box,"eraActive")) bounds = bounds.union((AxisAlignedBB)NativeAccess.call(box,"getBoundingBox"));
            if (category == Category.TANK) {
                Object[] wheels = (Object[]) NativeAccess.get(NativeAccess.get(e,"WheelMng"),"wheels");
                if (wheels != null) for (Object wheel : wheels) if (wheel != null) bounds = bounds.union(((Entity)wheel).getEntityBoundingBox());
            }
        }
        double turnRadius = category == Category.TANK || category == Category.FIXED ? 0 : Math.max(e.width,1);
        if (category == Category.AIRPLANE) {
            double yawRate=NativeAccess.result(e,"getAddRotationYawLimit")*NativeAccess.result(e,"getYawFactor")*.05;
            if(yawRate>0)turnRadius=Math.max(turnRadius,Math.hypot(e.motionX,e.motionZ)/Math.toRadians(yawRate));
        }
        // CE's non-pivot tank yaw is 12 * mobilityYawOnGround * displacement radians/second.
        if (category == Category.TANK && NativeAccess.number(t,"pivotTurnThrottle") > 0 && NativeAccess.integer(t,"weightType") != 1 && NativeAccess.number(t,"mobilityYawOnGround") > 0)
            turnRadius = 1 / Math.toRadians(12 * NativeAccess.number(t,"mobilityYawOnGround") * .05);
        return new Description(new ResourceLocation("mcheli", String.valueOf(NativeAccess.get(t, "name")).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9/._-]", "_")), category, caps, seats, stations, bounds,
            moving ? NativeAccess.number(t, "speed") : 0, NativeAccess.number(t, "stepHeight"), turnRadius);
    }
    @Override public boolean enter(Entity entity, EntityNPCInterface npc, String seatId) {
        Entity e = root(entity); if (!valid(e) || e.world.isRemote) return false;
        int sid = index(seatId, "seat:"); Description d = describe(e);
        if (sid < 0 || sid >= d.seats().size() || !d.seats().get(sid).npcAllowed()) return false;
        Entity actual = occupant(e,sid); if (actual == npc) return true; if (actual != null) return false;
        if (!gltd(e) && !(Boolean) NativeAccess.call(e, "canRideSeatOrRack", sid, npc)) return false;
        Entity mount = seat(e,sid); if (mount == null || !npc.startRiding(mount, true)) return false;
        if (!gltd(e)) NativeAccess.call(e, "initCurrentWeapon", npc);
        return true;
    }
    @Override public void control(Entity e, EntityNPCInterface npc, Control input, boolean free) { e=root(e); if (!gltd(e) && valid(e) && !e.world.isRemote) MCHeliHooks.control(e,npc,input,free); }
    @Override public void stop(Entity entity) { Entity e=root(entity); if (!gltd(e) && MCHeliHooks.rider(e) instanceof EntityNPCInterface) MCHeliHooks.control(e,(EntityNPCInterface)MCHeliHooks.rider(e),Control.STOP,false); }
    @Override public void releaseDriver(Entity entity, EntityNPCInterface npc) { Entity e=root(entity); if (e!=null && !gltd(e)) MCHeliHooks.releaseDriver(e,npc); }
    @Override public void release(Entity entity) { Entity e=root(entity); if (e!=null) MCHeliHooks.release(e); }
    @Override public void releaseAim(Entity entity, Station s, EntityNPCInterface npc) { MCHeliHooks.releaseAim(root(entity),npc,index(s.id(),"weapon:")); }
    @Override public int ammunition(Entity entity, Station s) { Entity e=root(entity); if (gltd(e)) return 0; Object w=weapon(e,s); return (int)NativeAccess.result(w,"getAmmo")+(int)NativeAccess.result(w,"getRestAllAmmoNum"); }
    @Override public int shotCost(Entity e, Station s) { e=root(e); return gltd(e)||(int)NativeAccess.result(weapon(e,s),"getMagSize")<=0?0:1; }
    @Override public VehicleResult replenish(Entity entity, Station s, int amount, int limit) {
        Entity e=root(entity); if (gltd(e) || (int)NativeAccess.result(weapon(e,s),"getMagSize")<=0) return VehicleResult.fail("NO_NATIVE_AMMO_STORE");
        Object w=weapon(e,s); int before=ammunition(e,s); int maximum=Math.min(limit,(int)NativeAccess.result(w,"getMaxAmmo")); int add=Math.min(amount,maximum-before);
        if (add<=0) return VehicleResult.fail("AMMO_LIMIT");
        NativeAccess.call(w,"setReserveAmmo",(int)NativeAccess.result(w,"getRestAllAmmoNum")+add);
        return ammunition(e,s)>before ? VehicleResult.ok() : VehicleResult.fail("NATIVE_REFILL_REJECTED");
    }
    @Override public Vec3d shotOrigin(Entity entity, Station s) {
        Entity e=root(entity); if (gltd(e)) { Object camera=NativeAccess.get(e,"camera"); return new Vec3d(NativeAccess.number(camera,"posX"),NativeAccess.number(camera,"posY"),NativeAccess.number(camera,"posZ")); }
        return ((Vec3d)NativeAccess.call(NativeAccess.call(weapon(e,s),"getCurrentWeapon"),"getShotPos",e)).add(e.getPositionVector());
    }
    private static float[] angles(Vec3d delta) { return new float[]{(float)Math.toDegrees(Math.atan2(-delta.x,delta.z)),(float)-Math.toDegrees(Math.atan2(delta.y,Math.sqrt(delta.x*delta.x+delta.z*delta.z)))}; }
    private static boolean owns(Entity e, Station s, EntityNPCInterface npc) {
        int sid=(int)NativeAccess.result(e,"getSeatIdByEntity",npc); if (sid<0 || !s.seats().contains("seat:"+sid)) return false;
        int id=index(s.id(),"weapon:");
        return MCHeliHooks.weaponUser(e,mountInfo(e,id),id)==npc;
    }
    @Override public double pitchToward(Entity entity, Station s, Vec3d point) {
        Entity e=root(entity);double error=MathHelper.wrapDegrees(angles(point.subtract(shotOrigin(e,s)))[1]-fixedAngles(e,s)[1]);
        return MathHelper.clamp(-(NativeAccess.result(e,"getPitch")+error)/60,-.5,.5);
    }
    @Override public double turnResponseDistance(Entity entity) {
        Entity e=root(entity);double thrust=NativeAccess.result(e,"getCurrentThrottle")*.1*Math.cos(Math.toRadians(NativeAccess.result(e,"getPitch")));
        return thrust>0?(e.motionX*e.motionX+e.motionZ*e.motionZ)/thrust:0;
    }
    @Override public boolean ownsProjectile(Entity entity,Entity projectile) {
        return NativeAccess.is(projectile,BASE+"weapon.MCH_EntityBaseBullet")&&NativeAccess.get(projectile,"shootingAircraft")==root(entity);
    }
    private static float[] fixedAngles(Entity e,Station s) {
        Object w=weapon(e,s),current=NativeAccess.call(w,"getCurrentWeapon");
        float yaw=(float)NativeAccess.result(e,"getYaw"),pitch=(float)NativeAccess.result(e,"getPitch");
        float ry=(float)(NativeAccess.result(w,"getYaw")+NativeAccess.number(current,"fixRotationYaw")),rp=(float)(NativeAccess.result(w,"getPitch")+NativeAccess.number(current,"fixRotationPitch"));
        return NativeAccess.flag(NativeAccess.staticGet(e.getClass().getClassLoader(),BASE+"MCH_Config","ExperimentalQuaternionRotation"),"prmBool")
            ?(float[])NativeAccess.staticCall(e.getClass().getClassLoader(),BASE+"MCH_Lib","worldAimYawPitch",yaw,pitch,(float)NativeAccess.result(e,"getRoll"),ry,rp):new float[]{yaw+ry,pitch+rp};
    }
    @Override public boolean canAimAt(Entity entity, Station s, EntityNPCInterface npc, Vec3d point) {
        Entity e=root(entity); if (gltd(e)) return true;
        Object wi=mountInfo(e,index(s.id(),"weapon:")); float[] a=angles(point.subtract(shotOrigin(e,s)));
        float yaw=(float)NativeAccess.result(e,"getYaw"), pitch=(float)NativeAccess.result(e,"getPitch");
        float ty=NativeAccess.flag(wi,"turret")?MathHelper.wrapDegrees((float)NativeAccess.result(e,"getLastRiderYaw"))-yaw:0;
        float relative=MathHelper.wrapDegrees(a[0]-yaw-(float)NativeAccess.number(wi,"defaultYaw")-ty);
        boolean limited=Math.abs(NativeAccess.number(wi,"minYaw"))<360 && Math.abs(NativeAccess.number(wi,"maxYaw"))<360;
        boolean yawControl=(Boolean)NativeAccess.staticCall(e.getClass().getClassLoader(),BASE+"aircraft.MCH_EntityAircraft","hasWeaponYawControl",wi);
        if (!yawControl && NativeAccess.result(e,"getWeaponMinPitch",wi)==NativeAccess.result(e,"getWeaponMaxPitch",wi)) {
            // Zero travel fixes the barrel; use the same aiming tolerance as fixed yaw, including installation angles.
            float[] direction=fixedAngles(e,s);
            return Math.abs(MathHelper.wrapDegrees(a[0]-direction[0]))<=3 && Math.abs(MathHelper.wrapDegrees(a[1]-direction[1]))<=3;
        }
        if (yawControl && limited && (relative<NativeAccess.number(wi,"minYaw") || relative>NativeAccess.number(wi,"maxYaw"))) return false;
        if (!yawControl && Math.abs(relative)>3) return false;
        float p=MathHelper.wrapDegrees(a[1]-pitch);
        return p>=NativeAccess.result(e,"getWeaponMinPitch",wi) && p<=NativeAccess.result(e,"getWeaponMaxPitch",wi);
    }
    @Override public void aim(Entity entity, Station s, EntityNPCInterface npc, Vec3d point, double precision) {
        Entity e=root(entity); float[] a=angles(point.subtract(shotOrigin(e,s)));
        if (gltd(e)) { if (occupant(e,0)==npc) { npc.rotationYaw=a[0]; npc.rotationYawHead=a[0]; npc.rotationPitch=a[1]; } return; }
        if (!owns(e,s,npc)) return; int id=index(s.id(),"weapon:");
        if (!MCHeliHooks.aim(e,npc,id,a[0],a[1])) return;
        if ((int)NativeAccess.result(e,"getCurrentWeaponID",npc)!=id) NativeAccess.call(e,"switchWeapon",npc,id);
        npc.rotationYaw=a[0]; npc.rotationYawHead=a[0]; npc.rotationPitch=a[1];
    }
    @Override public boolean ready(Entity entity, Station s) { Entity e=root(entity); return gltd(e)?NativeAccess.integer(e,"countWait")==0:MCHeliHooks.selected(e,index(s.id(),"weapon:")) && (Boolean)NativeAccess.call(weapon(e,s),"canFire"); }
    @Override public void reload(Entity entity, Station s) { Entity e=root(entity); if (!gltd(e) && (int)NativeAccess.result(weapon(e,s),"getMagSize")>0) NativeAccess.call(weapon(e,s),"manualReload"); }
    @Override public FireResult fire(Entity entity, Station s, Shot shot, Consumer<FireResult> completion) {
        Entity e=root(entity); if (!valid(e) || e.world.isRemote || !shot.valid().getAsBoolean()) return FireResult.rejected("INVALID_SHOT");
        if (gltd(e)?occupant(e,0)!=shot.npc():!owns(e,s,shot.npc())) return FireResult.rejected("WRONG_SEAT");
        if (!ready(e,s)) return FireResult.rejected("NATIVE_COOLDOWN");
        if (!gltd(e)) MCHeliHooks.attempted(shot.npc());
        if (!canAimAt(e,s,shot.npc(),shot.aim())) return FireResult.rejected("OUTSIDE_ARC");
        aim(e,s,shot.npc(),shot.aim(),shot.spread());
        if(gltd(e))return MCHeliHooks.submitCas(e,shot,completion);
        int before=ammunition(e,s); boolean fired; int emitted;
        Object w=weapon(e,s), current=NativeAccess.call(w,"getCurrentWeapon"); boolean free=shot.noConsume();
        if(NativeAccess.is(current,BASE+"weapon.MCH_WeaponTargetingPod"))return FireResult.rejected("NATIVE_TARGETING_POD_NOT_A_COMBAT_WEAPON");
        boolean cas=NativeAccess.is(current,BASE+"weapon.MCH_WeaponCAS");
        if(cas && MCHeliHooks.pendingCas(current))return FireResult.rejected("NATIVE_SHOT_PENDING");
        boolean seeker=NativeAccess.is(current,BASE+"weapon.MCH_WeaponEntitySeeker");
        Object guidance=seeker?NativeAccess.call(current,"getGuidanceSystem"):null;
        if(seeker) {
            // Match CE's native NPC gunner filtering; do not run client-only lock input.
            if(shot.target()==null || !(Boolean)NativeAccess.call(guidance,"canLockEntity",shot.target()))return FireResult.rejected("NATIVE_CANNOT_LOCK_TARGET");
        }
        try(MCHeliHooks.Scope scope=new MCHeliHooks.Scope(w,free,guidance,shot.target())) {
            Object prm=NativeAccess.create(e.getClass().getClassLoader(),BASE+"weapon.MCH_WeaponParam");
            NativeAccess.set(prm,"entity",e); NativeAccess.set(prm,"user",shot.npc());
            NativeAccess.call(prm,"setPosition",e.posX,e.posY,e.posZ);
            int mode=(int)NativeAccess.result(current,"getCurrentMode");
            NativeAccess.set(prm,"option1",seeker?shot.target().getEntityId():mode);
            NativeAccess.set(prm,"option2",NativeAccess.is(current,BASE+"weapon.MCH_WeaponATMissile")?mode:0);
            fired=(Boolean)NativeAccess.call(e,"useCurrentWeapon",prm);
            emitted=scope.emitted;
        }
        if (!fired) return FireResult.rejected("NATIVE_DID_NOT_FIRE");
        int consumed=Math.max(0,before-ammunition(e,s));
        if(cas)return MCHeliHooks.deferCas(current,e,shot,completion,consumed);
        // Laser shot() synchronously runs its native raytrace and beam packet on the server.
        if(emitted==0 && !NativeAccess.is(current,BASE+"weapon.MCH_WeaponLaser"))return FireResult.rejected("NATIVE_PROJECTILE_NOT_SPAWNED");
        completion.accept(new FireResult(true,consumed,"FIRED"));
        return new FireResult(true,0,"SUBMITTED");
    }
}
