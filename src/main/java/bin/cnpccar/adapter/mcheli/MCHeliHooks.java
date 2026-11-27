package bin.cnpccar.adapter.mcheli;

import bin.cnpccar.adapter.NativeAccess;
import bin.cnpccar.api.VehicleAdapter.Control;
import bin.cnpccar.api.VehicleAdapter.Shot;
import bin.cnpccar.api.VehicleAdapter.FireResult;
import java.util.function.Consumer;
import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;
import noppes.npcs.entity.EntityNPCInterface;

/** CE 1.5.1 hooks: no optional or client classes in the shared class signature. */
public final class MCHeliHooks {
    private MCHeliHooks() {}
    private static final Map<Entity, Driver> DRIVERS = new WeakHashMap<>();
    private static final Map<Entity, Aim> AIMS = new WeakHashMap<>();
    private static final Map<Entity, float[][]> ROTATIONS = new WeakHashMap<>();
    private static final ThreadLocal<Scope> SHOT = new ThreadLocal<>();
    private static final Map<Object, Cas> CAS = new WeakHashMap<>();
    private static final class Cas {
        final WeakReference<Entity> vehicle; final Shot shot; final Consumer<FireResult> completion;
        final int consumed;
        Cas(Entity vehicle,Shot shot,Consumer<FireResult> completion,int consumed) { this.vehicle=new WeakReference<>(vehicle); this.shot=shot; this.completion=completion; this.consumed=consumed; }
    }
    private static final class Driver {
        final WeakReference<EntityNPCInterface> npc;
        Control input; boolean free; int rotatedTick = -1;
        Driver(EntityNPCInterface npc) { this.npc = new WeakReference<>(npc); }
    }
    private static final class Aim {
        final WeakReference<Entity> vehicle;
        final int weapon; final float yaw, pitch;
        final long tick; boolean attempted;
        Aim(Entity vehicle, int weapon, float yaw, float pitch) { this.vehicle = new WeakReference<>(vehicle); this.weapon = weapon; this.yaw = yaw; this.pitch = pitch; this.tick = vehicle.world.getTotalWorldTime(); }
    }
    static final class Scope implements AutoCloseable {
        final Object weapon; final boolean free;
        final Object guidance; final Entity previousTarget;
        int emitted;
        Scope(Object weapon, boolean free, Object guidance, Entity target) {
            if (SHOT.get() != null) throw new IllegalStateException("Nested CE shot");
            this.guidance=guidance;
            previousTarget=guidance==null?null:(Entity)NativeAccess.call(guidance,"getTarget");
            if(guidance!=null)NativeAccess.call(guidance,"setTarget",target);
            this.weapon = weapon; this.free = free; SHOT.set(this);
        }
        @Override public void close() { if(guidance!=null)NativeAccess.call(guidance,"setTarget",previousTarget); SHOT.remove(); }
    }
    public static boolean freeShot(Object weapon) { Scope s = SHOT.get(); return s != null && s.free && s.weapon == weapon; }
    public static boolean emitted(World world, Entity projectile) {
        Scope s=world.isRemote?null:SHOT.get();
        // CE advances some muzzle positions through raw fields, leaving their collision boxes behind.
        if(s!=null)projectile.setPosition(projectile.posX,projectile.posY,projectile.posZ);
        boolean spawned=world.spawnEntity(projectile);
        if(spawned&&s!=null)s.emitted++;
        return spawned;
    }
    public static boolean failedEmission() { Scope s=SHOT.get(); return s!=null && s.emitted==0; }
    public static int nativeAmmo(Object weapon) {
        int ammo = (int) NativeAccess.result(weapon, "getAmmo");
        return freeShot(weapon) ? Math.max(1, ammo) : ammo;
    }
    public static void debit(Object weapon, int amount) { if (!freeShot(weapon)) NativeAccess.call(weapon, "setAmmo", amount); }
    public static Entity rider(Entity vehicle) { return (Entity) NativeAccess.call(vehicle, "getRiddenByEntity"); }
    public static boolean freeFuel(Entity vehicle) {
        if (vehicle.world.isRemote) return false;
        Driver d = DRIVERS.get(vehicle); return d != null && d.free && d.npc.get() != null && d.npc.get() == rider(vehicle);
    }
    static void control(Entity vehicle, EntityNPCInterface npc, Control input, boolean free) {
        if (rider(vehicle) != npc) return;
        Driver d = DRIVERS.get(vehicle);
        if (d == null || d.npc.get() != npc) { d = new Driver(npc); DRIVERS.put(vehicle, d); }
        d.input = input; d.free = free; apply(vehicle);
    }
    public static void apply(Entity vehicle) {
        if (vehicle.world.isRemote) return;
        Driver d = DRIVERS.get(vehicle); if (d == null) return;
        EntityNPCInterface npc = d.npc.get();
        if (npc == null || rider(vehicle) != npc || vehicle.isDead) { releaseDriver(vehicle, npc); return; }
        Control c = d.input;
        double target = Math.abs(c.throttle()) * c.speedFraction();
        if (NativeAccess.is(vehicle, "com.norwood.mcheli.helicopter.MCH_EntityHeli")) {
            // CE applies gravity + .055 * collective. Half throttle cannot hold altitude.
            double hover = MathHelper.clamp(-NativeAccess.number(NativeAccess.call(vehicle, "getAcInfo"), "gravity") / .055, 0, 1);
            target = c.brake() ? 0 : MathHelper.clamp(hover + c.lift() * (c.lift() >= 0 ? 1 - hover : hover), 0, 1);
        }
        // CE blocks pitch near the runway; full native throttle must lift the nose clear first.
        if (NativeAccess.is(vehicle, "com.norwood.mcheli.plane.MCH_EntityPlane") && !c.brake() && c.throttle() > 0 && c.lift() > 0 && !(Boolean) NativeAccess.call(vehicle, "canUpdatePitch", npc)) target = 1;
        double current = NativeAccess.result(vehicle, "getCurrentThrottle");
        // Tank throttleDown also reverses its steering. Use the native brake to slow forward travel.
        boolean brake = c.brake() || NativeAccess.is(vehicle, "com.norwood.mcheli.tank.MCH_EntityTank") && c.throttle() >= 0 && current > target;
        NativeAccess.set(vehicle, "throttleUp", !brake && c.throttle() >= 0 && current < target);
        NativeAccess.set(vehicle, "throttleDown", !brake && (c.throttle() < 0 || current > target));
        if (NativeAccess.is(vehicle, "com.norwood.mcheli.vehicle.MCH_EntityVehicle")) {
            // This native category accelerates directly from the flags, not currentThrottle.
            NativeAccess.set(vehicle, "throttleUp", !c.brake() && c.throttle() > 0 && c.speedFraction() > 0);
            NativeAccess.set(vehicle, "throttleDown", !c.brake() && c.throttle() < 0 && c.speedFraction() > 0);
        }
        NativeAccess.set(vehicle, "moveLeft", c.steering() < 0);
        NativeAccess.set(vehicle, "moveRight", c.steering() > 0);
        if ((Boolean) NativeAccess.call(vehicle, "hasBrake")) NativeAccess.call(vehicle, "setBrake", brake);
        if (c.gearDown()) {
            if ((Boolean) NativeAccess.call(vehicle, "canUnfoldLandingGear")) NativeAccess.call(vehicle, "unfoldLandingGear");
        } else if ((Boolean) NativeAccess.call(vehicle, "canFoldLandingGear")) NativeAccess.call(vehicle, "foldLandingGear");
        boolean heli = NativeAccess.is(vehicle, "com.norwood.mcheli.helicopter.MCH_EntityHeli");
        // CE's native hovering physics injects random horizontal drift; collective alone holds NPC altitude.
        if ((Boolean) NativeAccess.call(vehicle, "canSwitchHoveringMode")) NativeAccess.call(vehicle, "switchHoveringMode", c.hover() && !heli);
        if (heli && (Boolean) NativeAccess.call(vehicle, "isHovering")) {
            // In CE hover mode these keys translate horizontally, not collective up/down.
            NativeAccess.set(vehicle, "throttleUp", false); NativeAccess.set(vehicle, "throttleDown", false);
        }
        if (d.rotatedTick != vehicle.ticksExisted) {
            d.rotatedTick = vehicle.ticksExisted;
            if (NativeAccess.is(vehicle, "com.norwood.mcheli.helicopter.MCH_EntityHeli") || NativeAccess.is(vehicle, "com.norwood.mcheli.plane.MCH_EntityPlane"))
                NativeAccess.call(vehicle, "setAngles", npc, false, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.05F);
            else NativeAccess.call(vehicle, "onUpdateAngles", 0.05F);
        }
    }
    /** Native setAngles still clamps mobility, quaternion integration, and content limits. */
    public static Float rotation(Entity vehicle, int axis) {
        if (vehicle.world.isRemote) return null;
        Driver d = DRIVERS.get(vehicle);
        if (d == null || d.npc.get() == null || d.npc.get() != rider(vehicle)) return null;
        double value = axis == 0 ? d.input.yaw() : axis == 1 ? d.input.pitch() : d.input.roll();
        String limit = axis == 0 ? "getAddRotationYawLimit" : axis == 1 ? "getAddRotationPitchLimit" : "getAddRotationRollLimit";
        if (axis == 1 && (NativeAccess.is(vehicle, "com.norwood.mcheli.helicopter.MCH_EntityHeli") || NativeAccess.is(vehicle, "com.norwood.mcheli.plane.MCH_EntityPlane"))) {
            double desired = MathHelper.clamp(-value * 60, -30, 30);
            double maximum = NativeAccess.result(vehicle, limit);
            return (float) MathHelper.clamp(-(desired - NativeAccess.result(vehicle, "getPitch")), -maximum, maximum);
        }
        if (axis == 2 && NativeAccess.is(vehicle, "com.norwood.mcheli.plane.MCH_EntityPlane")) {
            double maximum = NativeAccess.result(vehicle, limit);
            return (float) MathHelper.clamp(value * 30 - NativeAccess.result(vehicle, "getRoll"), -maximum, maximum);
        }
        return (float) (value * NativeAccess.result(vehicle, limit));
    }
    static void releaseDriver(Entity vehicle, EntityNPCInterface npc) {
        Driver d = DRIVERS.get(vehicle); if (d == null || npc != null && d.npc.get() != npc) return;
        DRIVERS.remove(vehicle);
        Entity actual = rider(vehicle);
        if (actual != null && actual != d.npc.get()) return;
        NativeAccess.set(vehicle, "throttleUp", false); NativeAccess.set(vehicle, "throttleDown", false);
        NativeAccess.set(vehicle, "moveLeft", false); NativeAccess.set(vehicle, "moveRight", false);
        if ((Boolean) NativeAccess.call(vehicle, "hasBrake")) NativeAccess.call(vehicle, "setBrake", false);
    }
    static void release(Entity vehicle) {
        releaseDriver(vehicle, null); ROTATIONS.remove(vehicle);
        AIMS.entrySet().removeIf(e -> e.getValue().vehicle.get() == null || e.getValue().vehicle.get() == vehicle);
        cancelCas(vehicle,null);
    }
    static boolean aim(Entity vehicle, EntityNPCInterface npc, int weapon, float yaw, float pitch) {
        Aim old = AIMS.get(npc);
        // A seat has one native selection. Repeated switching resets CE's switch cooldown.
        if (old != null && old.vehicle.get() == vehicle && old.weapon != weapon && !old.attempted && old.tick >= vehicle.world.getTotalWorldTime() - 1) return false;
        Aim next = new Aim(vehicle, weapon, yaw, pitch);
        next.attempted = old != null && old.vehicle.get() == vehicle && old.weapon == weapon && old.attempted;
        AIMS.put(npc, next); return true;
    }
    static void attempted(EntityNPCInterface npc) { AIMS.get(npc).attempted = true; }
    static boolean selected(Entity vehicle, int weapon) {
        Entity user = weaponUser(vehicle, NativeAccess.call(NativeAccess.call(vehicle, "getAcInfo"), "getWeaponById", weapon), weapon);
        return user instanceof EntityNPCInterface && (int) NativeAccess.result(vehicle, "getCurrentWeaponID", user) == weapon;
    }
    static void releaseAim(Entity vehicle, EntityNPCInterface npc, int weapon) {
        Aim a = AIMS.get(npc); if (a != null && a.vehicle.get() == vehicle && a.weapon == weapon) AIMS.remove(npc);
        cancelCas(vehicle,npc);
    }
    static FireResult submitCas(Entity vehicle,Shot shot,Consumer<FireResult> completion) {
        Object weapon=NativeAccess.get(vehicle,"weaponCAS");
        if(pendingCas(weapon))return FireResult.rejected("NATIVE_SHOT_PENDING");
        if(!(Boolean)NativeAccess.call(vehicle,"useCurrentWeapon",0,0))return FireResult.rejected("NATIVE_DID_NOT_FIRE");
        return deferCas(weapon,vehicle,shot,completion,0);
    }
    static boolean pendingCas(Object weapon) { return CAS.containsKey(weapon); }
    static FireResult deferCas(Object weapon,Entity vehicle,Shot shot,Consumer<FireResult> completion,int consumed) {
        CAS.put(weapon,new Cas(vehicle,shot,completion,consumed));
        return new FireResult(true,0,"SUBMITTED");
    }
    private static void cancelCas(Entity vehicle,EntityNPCInterface npc) {
        for(Object weapon:new java.util.ArrayList<>(CAS.keySet())) {
            Cas c=CAS.get(weapon);
            if(c.vehicle.get()!=vehicle || npc!=null && c.shot.npc()!=npc)continue;
            CAS.remove(weapon); NativeAccess.set(weapon,"attackCount",3); c.completion.accept(FireResult.rejected("CANCELLED"));
        }
    }
    public static void beforeCas(Object weapon) {
        Cas c=CAS.get(weapon); if(c==null)return;
        Entity vehicle=c.vehicle.get();
        if(vehicle==null || vehicle.isDead || !c.shot.valid().getAsBoolean()) {
            CAS.remove(weapon); NativeAccess.set(weapon,"attackCount",3); c.completion.accept(FireResult.rejected("CANCELLED"));
        }
    }
    public static void casSpawned(Object weapon,boolean spawned) {
        if(!spawned)return; Cas c=CAS.remove(weapon); if(c!=null)c.completion.accept(new FireResult(true,c.consumed,"FIRED"));
    }
    public static void afterCas(Object weapon) {
        Cas c=CAS.get(weapon);
        if(c!=null && NativeAccess.integer(weapon,"attackCount")>=3) { CAS.remove(weapon); c.completion.accept(FireResult.rejected("NATIVE_DID_NOT_FIRE")); }
    }
    public static Float userAngle(Entity vehicle, Entity user, boolean pitch) {
        if (vehicle.world.isRemote) return null;
        Aim a = AIMS.get(user); if (a == null || a.vehicle.get() != vehicle) return null;
        if ((int) NativeAccess.result(vehicle, "getSeatIdByEntity", user) < 0) { AIMS.remove(user); return null; }
        return pitch ? a.pitch : a.yaw;
    }
    public static Integer currentWeapon(Entity vehicle, Entity user) {
        if (!(user instanceof EntityNPCInterface)) return null;
        int seat = (int) NativeAccess.result(vehicle, "getSeatIdByEntity", user);
        int[] ids = (int[]) NativeAccess.get(vehicle, "currentWeaponID");
        return seat >= 0 && seat < ids.length ? ids[seat] : -1;
    }
    private static boolean operator(Entity entity) {
        return entity instanceof net.minecraft.entity.player.EntityPlayer || entity instanceof EntityNPCInterface || NativeAccess.is(entity, "com.norwood.mcheli.mob.MCH_EntityGunner");
    }
    public static Integer nextWeapon(Entity vehicle, Entity user, int step) {
        boolean npcPresent = user instanceof EntityNPCInterface;
        for (Entity p : vehicle.getPassengers()) npcPresent |= p instanceof EntityNPCInterface;
        for (Object seat : (Object[]) NativeAccess.call(vehicle, "getSeats")) if (seat != null) npcPresent |= ((Entity) seat).getControllingPassenger() instanceof EntityNPCInterface;
        if (!npcPresent) return null;
        int sid = (int) NativeAccess.result(vehicle, "getSeatIdByEntity", user);
        int count = (int) NativeAccess.result(vehicle, "getWeaponNum");
        Object info = NativeAccess.call(vehicle, "getAcInfo");
        if (sid < 0 || count == 0 || info == null) return -1;
        int id = (int) NativeAccess.result(vehicle, "getCurrentWeaponID", user);
        for (int i = 0; i < count; i++) {
            id = step >= 0 ? (id + 1) % count : id > 0 ? id - 1 : count - 1;
            Object w = NativeAccess.call(info, "getWeaponById", id); if (w == null) continue;
            int seat = (int) NativeAccess.result(vehicle, "getWeaponSeatID", NativeAccess.call(vehicle, "getWeaponInfoById", id), w);
            Entity occupant = (Entity) NativeAccess.call(vehicle, "getEntityBySeatId", seat);
            if (seat == sid || sid == 0 && NativeAccess.flag(w, "canUsePilot") && !operator(occupant)) return id;
        }
        return -1;
    }
    public static void initWeapon(Entity vehicle, Entity user) {
        if (!(user instanceof EntityNPCInterface)) return;
        Integer id = nextWeapon(vehicle, user, 1); if (id != null && id >= 0) NativeAccess.call(vehicle, "switchWeapon", user, id);
    }
    /** Capture only NPC-controlled turrets; vanilla player rotation remains untouched. */
    public static void beforeWeapons(Entity vehicle) {
        if (vehicle.world.isRemote) return;
        Object info = NativeAccess.call(vehicle, "getAcInfo"); if (info == null) return;
        Object[] weapons = (Object[]) NativeAccess.call(vehicle, "getWeapons");
        float[][] old = new float[weapons.length][]; boolean any = false;
        for (int i = 0; i < weapons.length; i++) {
            Object wi = NativeAccess.call(info, "getWeaponById", i);
            if (wi != null && weaponUser(vehicle, wi, i) instanceof EntityNPCInterface) {
                Object w = weapons[i]; old[i] = new float[]{(float) NativeAccess.result(w, "getYaw"), (float) NativeAccess.result(w, "getPitch")}; any = true;
            }
        }
        if (any) ROTATIONS.put(vehicle, old);
    }
    static Entity weaponUser(Entity vehicle, Object wi, int id) {
        int sid = (int) NativeAccess.result(vehicle, "getWeaponSeatID", NativeAccess.call(vehicle, "getWeaponInfoById", id), wi);
        Entity user = (Entity) NativeAccess.call(vehicle, "getEntityBySeatId", sid);
        return NativeAccess.flag(wi, "canUsePilot") && !operator(user) ? rider(vehicle) : user;
    }
    public static void afterWeapons(Entity vehicle, boolean updatePrev) {
        if (vehicle.world.isRemote) return;
        float[][] old = ROTATIONS.remove(vehicle); if (old == null) return;
        Object info = NativeAccess.call(vehicle, "getAcInfo");
        if (info == null || (Boolean) NativeAccess.call(vehicle, "isDestroyed")) return;
        Object[] weapons = (Object[]) NativeAccess.call(vehicle, "getWeapons");
        float yaw = (float) NativeAccess.result(vehicle, "getYaw"), pitch = (float) NativeAccess.result(vehicle, "getPitch");
        for (int i = 0; i < old.length; i++) if (old[i] != null) {
            Object wi = NativeAccess.call(info, "getWeaponById", i); Entity user = weaponUser(vehicle, wi, i);
            if (!(user instanceof EntityNPCInterface)) continue;
            Object w = weapons[i]; float step = (float) NativeAccess.result(vehicle, "getWeaponRotationStep", w);
            float targetYaw = (float) NativeAccess.result(vehicle, "getWeaponUserYaw", user);
            float ty = NativeAccess.flag(wi, "turret") ? MathHelper.wrapDegrees((float) NativeAccess.result(vehicle, "getLastRiderYaw")) - yaw : 0;
            float defaultYaw = (float) NativeAccess.number(wi, "defaultYaw");
            float ey = MathHelper.wrapDegrees(targetYaw - yaw - defaultYaw - ty);
            boolean limited = Math.abs(NativeAccess.number(wi, "minYaw")) < 360 && Math.abs(NativeAccess.number(wi, "maxYaw")) < 360;
            float nextYaw = old[i][0];
            if ((Boolean) NativeAccess.staticCall(vehicle.getClass().getClassLoader(), "com.norwood.mcheli.aircraft.MCH_EntityAircraft", "hasWeaponYawControl", wi)) {
                float desired = limited ? MathHelper.clamp(ey, (float) NativeAccess.number(wi, "minYaw"), (float) NativeAccess.number(wi, "maxYaw")) + defaultYaw + ty : ey + ty;
                nextYaw += MathHelper.clamp(MathHelper.wrapDegrees(desired - nextYaw), -step, step);
            }
            float ep = MathHelper.wrapDegrees((float) NativeAccess.result(vehicle, "getWeaponUserPitch", user) - pitch);
            float targetPitch = MathHelper.clamp(ep, (float) NativeAccess.result(vehicle, "getWeaponMinPitch", wi), (float) NativeAccess.result(vehicle, "getWeaponMaxPitch", wi));
            NativeAccess.call(w, "setYaw", nextYaw); NativeAccess.call(w, "setPitch", old[i][1] + MathHelper.clamp(targetPitch - old[i][1], -step, step)); NativeAccess.call(w, "setTurretYaw", 0.0F);
            if (updatePrev) NativeAccess.call(w, "setPrevYaw", nextYaw);
        }
    }
}
