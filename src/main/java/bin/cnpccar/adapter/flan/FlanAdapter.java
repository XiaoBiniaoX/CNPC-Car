package bin.cnpccar.adapter.flan;

import bin.cnpccar.adapter.FlanHooks;
import bin.cnpccar.adapter.NativeAccess;
import bin.cnpccar.api.VehicleAdapter;
import bin.cnpccar.api.VehicleResult;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.entity.Entity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.inventory.IInventory;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import noppes.npcs.entity.EntityNPCInterface;

/** Flan 5.10.0; optional classes are resolved only after supports matched. */
public final class FlanAdapter implements VehicleAdapter {
    private static final String D = "com.flansmod.common.driveables.";
    private static final String G = "com.flansmod.common.guns.";
    @Override public String id() { return "flansmod"; }
    @Override public Entity root(Entity e) {
        if (NativeAccess.is(e, D + "EntitySeat")) return (Entity) NativeAccess.get(e, "driveable");
        if (NativeAccess.is(e, D + "EntityWheel")) return (Entity) NativeAccess.get(e, "vehicle");
        return e;
    }
    @Override public boolean supports(Entity e) {
        e = root(e);
        return NativeAccess.is(e, D + "EntityVehicle") || NativeAccess.is(e, D + "EntityPlane")
            || mecha(e)
            || NativeAccess.is(e, G + "EntityMG") || NativeAccess.is(e, G + "EntityAAGun");
    }
    @Override public boolean valid(Entity e) {
        e = root(e); return e != null && !e.isDead && supports(e) && type(e) != null;
    }
    @Override public double heading(Entity entity) {
        Entity e=root(entity);
        return mobile(e)?MathHelper.wrapDegrees(NativeAccess.result(NativeAccess.get(e,"axes"),"getYaw")-90):e.rotationYaw;
    }
    private static boolean mobile(Entity e) { return NativeAccess.is(e, D + "EntityDriveable"); }
    private static boolean mecha(Entity e) { return NativeAccess.is(e, D + "mechas.EntityMecha"); }
    private static boolean arm(Station s) { return s.id().startsWith("arm:"); }
    private static Object armSlot(Entity e, Station s) { return NativeAccess.staticGet(e.getClass().getClassLoader(),D+"mechas.EnumMechaSlotType",s.id().equals("arm:left")?"leftTool":"rightTool"); }
    private static ItemStack held(Entity e, Station s) { return (ItemStack)NativeAccess.call(NativeAccess.get(e,"inventory"),"getStackInSlot",armSlot(e,s)); }
    private static Object armType(Entity e, Station s) {
        ItemStack stack=held(e,s);
        return stack==null || stack.isEmpty() || !NativeAccess.is(stack.getItem(),G+"ItemGun")?null:NativeAccess.get(stack.getItem(),"type");
    }
    private static boolean mg(Entity e) { return NativeAccess.is(e, G + "EntityMG"); }
    private static Object type(Entity e) { return mobile(e) ? NativeAccess.call(e, "getDriveableType") : NativeAccess.get(e, "type"); }
    private static Entity rider(Entity e) { return FlanHooks.rider(e); }
    private static Entity seat(Entity e, int id) { return mobile(e) ? (Entity) NativeAccess.call(e, "getSeat", id) : id == 0 ? e : null; }
    private static Set<String> one(String s) { return Collections.singleton(s); }
    private static int index(String s, String prefix) { return s.startsWith(prefix) ? Integer.parseInt(s.substring(prefix.length())) : -1; }
    private static boolean secondary(Station s) { return s.id().equals("secondary"); }
    private static boolean pilot(Station s) { return s.id().equals("primary") || secondary(s); }
    private static String weapon(Entity e, Station s) { return NativeAccess.call(type(e), "weaponType", secondary(s)).toString(); }

    @Override public Description describe(Entity entity) {
        Entity e = root(entity); Object t = type(e); boolean drive = mobile(e);
        Category category = Category.FIXED;
        if (NativeAccess.is(e, D + "EntityPlane"))
            category = NativeAccess.get(e, "mode").toString().equals("HELI") ? Category.HELICOPTER : Category.AIRPLANE;
        else if (drive) category = NativeAccess.flag(t, "floatOnWater") && !NativeAccess.flag(t, "placeableOnLand")
            ? Category.BOAT : NativeAccess.is(e,D+"EntityVehicle") && NativeAccess.flag(t, "tank") ? Category.TANK : Category.CAR;
        EnumSet<Capability> caps = EnumSet.noneOf(Capability.class);
        if (drive) {
            caps.add(Capability.DRIVER); caps.add(Capability.FUEL);
            if (category == Category.AIRPLANE || category == Category.HELICOPTER) {
                caps.addAll(Arrays.asList(Capability.AIR, Capability.TAKE_OFF, Capability.LAND));
                if (category == Category.HELICOPTER) caps.add(Capability.HOVER);
                if (NativeAccess.flag(t, "hasGear")) caps.add(Capability.GEAR);
            } else if (category != Category.BOAT) caps.add(Capability.GROUND);
            if (NativeAccess.flag(t, "floatOnWater") || mecha(e) && (Boolean)NativeAccess.call(e,"shouldFloat")) caps.add(Capability.WATER);
            if (mecha(e) || NativeAccess.number(t, "maxNegativeThrottle") > 0) caps.add(Capability.REVERSE);
        }
        List<Station> stations = new ArrayList<>();
        List<Seat> seats = new ArrayList<>();
        if (drive) {
            if(mecha(e)) for(String side:new String[]{"left","right"}) {
                Station probe=new Station("arm:"+side,side,one("seat:0"),true,false,"",0,true);
                ItemStack stack=held(e,probe);
                if(stack!=null && !stack.isEmpty() && NativeAccess.is(stack.getItem(),G+"ItemGun")) {
                    Object gun=NativeAccess.get(stack.getItem(),"type");
                    stations.add(new Station(probe.id(),String.valueOf(NativeAccess.get(gun,"name")),one("seat:0"),true,false,
                        String.valueOf(NativeAccess.get(gun,"shortName")),nativeCapacity(gun,false)*NativeAccess.integer(gun,"numAmmoItemsInGun"),true));
                }
            }
            else for (boolean second : new boolean[]{false, true}) {
                List<?> points = (List<?>) NativeAccess.call(t, "shootPoints", second);
                String w = NativeAccess.call(t, "weaponType", second).toString();
                if (!points.isEmpty() && !w.equals("NONE")) {
                    String id = second ? "secondary" : "primary";
                    stations.add(new Station(id, id, one("seat:0"), true, false, w, capacity(e, second), true));
                }
            }
            Object[] infos = (Object[]) NativeAccess.get(t, "seats");
            for (int i = 0; i < infos.length; i++) {
                Set<String> ids = new LinkedHashSet<>();
                if (i == 0) for (Station s : stations) ids.add(s.id());
                Object gun = NativeAccess.get(infos[i], "gunType");
                if (i != 0 && gun != null) {
                    String id = "gun:" + i; ids.add(id);
                    stations.add(new Station(id, String.valueOf(NativeAccess.get(gun, "name")), one("seat:" + i), false, false,
                        String.valueOf(NativeAccess.get(gun, "shortName")), nativeCapacity(gun,true), true));
                }
                Entity actual = seat(e, i), occupant = actual == null ? null : rider(actual);
                seats.add(new Seat("seat:" + i, i == 0 ? "Driver" : "Seat " + i, i == 0, actual != null, true,
                    occupant == null ? null : occupant.getUniqueID(), ids));
            }
        } else {
            stations.add(new Station("fixed", String.valueOf(NativeAccess.get(t, "name")), one("seat:0"), false, false,
                String.valueOf(NativeAccess.get(t, "shortName")), nativeCapacity(t,false) * (mg(e) || NativeAccess.flag(t,"shareAmmo") ? 1 : NativeAccess.integer(t,"numBarrels")), true));
            Entity occupant = rider(e);
            seats.add(new Seat("seat:0", "Gunner", false, true, true, occupant == null ? null : occupant.getUniqueID(), one("fixed")));
        }
        if (seats.size() > 1) caps.add(Capability.PASSENGER);
        if (!stations.isEmpty()) caps.addAll(Arrays.asList(Capability.WEAPONS, Capability.AMMUNITION, Capability.TURRET));
        AxisAlignedBB bounds = e.getEntityBoundingBox();
        if (drive) for (Object child : (Object[]) NativeAccess.call(e, "getSeats")) if (child != null) bounds = bounds.union(((Entity) child).getEntityBoundingBox());
        // Ground motion collides through the native wheels, beyond the root and seat boxes.
        if (caps.contains(Capability.GROUND)) for (Object wheel : (Object[]) NativeAccess.get(e, "wheels")) if (wheel != null) bounds = bounds.union(((Entity) wheel).getEntityBoundingBox());
        // Flan exposes throttle/engine parameters, not a content-defined terminal speed.
        double turnRadius=0;
        if(category==Category.AIRPLANE){
            double throttle=NativeAccess.number(e,"throttle"),sensitivity=MathHelper.clamp(2.006771-Math.exp(-2*throttle)/(4.5*(throttle+.1)),0,1)*.125;
            double yawRate=18*sensitivity*Math.min(NativeAccess.number(t,"turnLeftModifier"),NativeAccess.number(t,"turnRightModifier"));
            if(yawRate>0)turnRadius=Math.hypot(e.motionX,e.motionZ)/Math.toRadians(yawRate);
        }
        return new Description(new ResourceLocation("flansmod", String.valueOf(NativeAccess.get(t, "shortName")).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9/._-]", "_")),
            category, caps, seats, stations, bounds, 0, mecha(e)?NativeAccess.number(t,"stepHeight"):drive ? NativeAccess.number(t, "wheelStepHeight") : 0, turnRadius);
    }
    private static int nativeCapacity(Object gun, boolean stacked) {
        int cap = 0;
        for (Object bullet : (List<?>) NativeAccess.get(gun, "ammo")) {
            Item item = (Item) NativeAccess.get(bullet, "item");
            if (item != null) cap = Math.max(cap, Math.max(1, new ItemStack(item).getMaxDamage()) * (stacked ? Math.min(64,item.getItemStackLimit()) : 1));
        }
        return cap;
    }
    private static int capacity(Entity e, boolean secondary) {
        Object t = type(e); Object w = NativeAccess.call(t, "weaponType", secondary);
        if (w.toString().equals("GUN")) {
            int cap=0;
            for(Object point:(List<?>)NativeAccess.call(t,"shootPoints",secondary)) {
                Object pos=NativeAccess.get(point,"rootPos");
                if(NativeAccess.is(pos,D+"PilotGun"))cap+=nativeCapacity(NativeAccess.get(pos,"type"),true);
            }
            return cap;
        }
        int largest=0;
        for(Object bullet:(List<?>)NativeAccess.staticGet(e.getClass().getClassLoader(),G+"BulletType","bullets")) {
            if(!(Boolean)NativeAccess.call(t,"isValidAmmo",bullet,w))continue;
            Item item=(Item)NativeAccess.get(bullet,"item");
            if(item!=null)largest=Math.max(largest,Math.max(1,new ItemStack(item).getMaxDamage())*Math.min(64,item.getItemStackLimit()));
        }
        return largest*NativeAccess.integer(t,w.toString().equals("BOMB")?"numBombSlots":"numMissileSlots");
    }
    @Override public boolean enter(Entity entity, EntityNPCInterface npc, String id) {
        Entity e = root(entity); if (!valid(e) || e.world.isRemote) return false;
        int i = index(id, "seat:");
        if (i < 0 || i >= describe(e).seats().size()) return false;
        Entity mount = seat(e, i); if (mount == null) return false;
        Entity occupant = rider(mount); if (occupant != null && occupant != npc) return false;
        boolean entered=npc.getRidingEntity() == mount || npc.startRiding(mount, true);
        if(entered && i==0 && mecha(e))FlanHooks.control(e,npc,Control.STOP,false);
        return entered;
    }
    @Override public void control(Entity e, EntityNPCInterface npc, Control c, boolean free) { e=root(e); if(mobile(e))FlanHooks.control(e, npc, c, free); }
    @Override public void stop(Entity entity) {
        Entity e = root(entity); if (!mobile(e) || FlanHooks.driver(e) == null) return;
        FlanHooks.control(e, FlanHooks.driver(e), Control.STOP, false);
    }
    @Override public void releaseDriver(Entity entity, EntityNPCInterface npc) {
        Entity e = root(entity); if (mobile(e)) FlanHooks.releaseDriver(e,npc);
    }
    @Override public void release(Entity entity) { Entity e = root(entity); if (e != null) { stop(e); FlanHooks.release(e); } }
    @Override public void releaseAim(Entity e, Station station, EntityNPCInterface npc) { FlanHooks.cancelShot(root(e),station.id(),npc); }

    /** Actual native inventory cells used by this station, not a parallel ammunition ledger. */
    private static List<Integer> slots(Entity e, Station s) {
        List<Integer> result = new ArrayList<>();
        if(arm(s)) {
            Object gun=armType(e,s);
            if(gun!=null)for(int i=0;i<NativeAccess.integer(gun,"numAmmoItemsInGun");i++)result.add(i);
            return result;
        }
        Object t = type(e), data = NativeAccess.call(e, "getDriveableData");
        int gunSeat = index(s.id(), "gun:");
        if (gunSeat >= 0) { Object info = NativeAccess.get(seat(e, gunSeat), "seatInfo"); result.add(NativeAccess.integer(info, "gunnerID")); return result; }
        String w = weapon(e, s);
        if (w.equals("GUN")) {
            List<?> points = (List<?>) NativeAccess.call(t, "shootPoints", secondary(s));
            int start = NativeAccess.integer(t, "numPassengerGunners");
            for (int i = 0; i < points.size(); i++) if (NativeAccess.is(NativeAccess.get(points.get(i), "rootPos"), D + "PilotGun")) result.add(start + i);
        } else {
            int start = ((Number) NativeAccess.call(data, w.equals("BOMB") ? "getBombInventoryStart" : "getMissileInventoryStart")).intValue();
            int count = NativeAccess.integer(t, w.equals("BOMB") ? "numBombSlots" : "numMissileSlots");
            for (int i = 0; i < count; i++) result.add(start + i);
        }
        return result;
    }
    private static ItemStack stack(Entity e, int slot) {
        if (mobile(e)) return ((IInventory) NativeAccess.call(e, "getDriveableData")).getStackInSlot(slot);
        return mg(e) ? (ItemStack) NativeAccess.get(e, "ammo") : ((ItemStack[]) NativeAccess.get(e, "ammo"))[slot];
    }
    private static void stack(Entity e, int slot, ItemStack stack) {
        if (mobile(e)) ((IInventory) NativeAccess.call(e, "getDriveableData")).setInventorySlotContents(slot, stack);
        else if (mg(e)) NativeAccess.set(e, "ammo", stack);
        else ((ItemStack[]) NativeAccess.get(e, "ammo"))[slot] = stack;
    }
    private static int rounds(ItemStack s) { return s == null || s.isEmpty() ? 0 : Math.max(0, s.getCount() * Math.max(1, s.getMaxDamage()) - s.getItemDamage()); }
    private static ItemStack armAmmo(Entity e,Station s,int cell) {
        ItemStack gun=held(e,s); return (ItemStack)NativeAccess.call(gun.getItem(),"getBulletItemStack",gun,cell);
    }
    /** Snapshot native cells for exactly one free shot, including delayed AA shots. */
    public static final class ShotAmmo implements AutoCloseable {
        private final Entity vehicle;
        private final Map<Integer,ItemStack> originals = new LinkedHashMap<>();
        private final Station station;
        private ItemStack originalGun;
        public ShotAmmo(Entity vehicle, Station station) {
            this.vehicle=vehicle; this.station=station;
            if(arm(station)) {
                ItemStack gun=held(vehicle,station); originalGun=gun.copy();
                for(int cell:slots(vehicle,station)) {
                    if(rounds(armAmmo(vehicle,station,cell))>0)return;
                }
                Item item=supplyItem(vehicle,station,0);
                if(item!=null)NativeAccess.call(gun.getItem(),"setBulletItemStack",gun,new ItemStack(item),0);
                return;
            }
            List<Integer> cells=mobile(vehicle)?slots(vehicle,station):new ArrayList<>();
            if (!mobile(vehicle)) for(int i=0;i<(mg(vehicle)?1:NativeAccess.flag(type(vehicle),"shareAmmo")?1:((ItemStack[])NativeAccess.get(vehicle,"ammo")).length);i++) cells.add(i);
            for(int cell:cells) {
                ItemStack old=stack(vehicle,cell);
                originals.put(cell,old==null?null:old.copy());
                if(rounds(old)>0)continue;
                Item item=supplyItem(vehicle,station,cell); if(item==null)continue;
                stack(vehicle,cell,new ItemStack(item));
            }
        }
        @Override public void close() {
            if(originalGun!=null)NativeAccess.call(NativeAccess.get(vehicle,"inventory"),"setInventorySlotContents",armSlot(vehicle,station),originalGun);
            else for(Map.Entry<Integer,ItemStack> cell:originals.entrySet())stack(vehicle,cell.getKey(),cell.getValue());
        }
    }
    @Override public int ammunition(Entity entity, Station station) {
        Entity e = root(entity); int total = 0;
        if(arm(station)) { for(int cell:slots(e,station))total+=rounds(armAmmo(e,station,cell)); return total; }
        List<Integer> slots = mobile(e) ? slots(e, station) : new ArrayList<>();
        if (!mobile(e)) for (int i = 0; i < (mg(e) ? 1 : NativeAccess.flag(type(e), "shareAmmo") ? 1 : ((ItemStack[]) NativeAccess.get(e, "ammo")).length); i++) slots.add(i);
        for (int slot : slots) total += rounds(stack(e, slot));
        return total;
    }
    @Override public int shotCost(Entity entity, Station s) {
        Entity e = root(entity);
        if(arm(s))return 1;
        if(mg(e))return gunCost(type(e),stack(e,0),supplyItem(e,s,0));
        if(!mobile(e))return NativeAccess.flag(type(e),"fireAlternately")||NativeAccess.integer(type(e),"shootDelay")>0?1:NativeAccess.integer(type(e),"numBarrels");
        if (!pilot(s)) return 1;
        Object t = type(e); List<?> points=(List<?>)NativeAccess.call(t,"shootPoints",secondary(s));
        boolean alternate=(Boolean)NativeAccess.call(t,"alternate",secondary(s)); int next=alternate?((int)NativeAccess.result(e,"getCurrentShootPointIndex",secondary(s))+1)%points.size():-1;
        if(weapon(e,s).equals("GUN")) {
            int cost=0;
            for(int i=0;i<points.size();i++) {
                if(alternate && i!=next)continue;
                Object pos=NativeAccess.get(points.get(i),"rootPos"); if(!NativeAccess.is(pos,D+"PilotGun"))continue;
                int slot=NativeAccess.integer(t,"numPassengerGunners")+i;
                cost+=gunCost(NativeAccess.get(pos,"type"),stack(e,slot),supplyItem(e,s,slot));
            }
            return cost;
        }
        int pellets=1;
        for(int slot:slots(e,s)) {
            ItemStack ammo=stack(e,slot); Item item=ammo==null||ammo.isEmpty()?supplyItem(e,s,slot):ammo.getItem();
            if(!NativeAccess.is(item,G+"ItemBullet"))continue;
            Object bullet=NativeAccess.get(item,"type");
            if((Boolean)NativeAccess.call(t,"isValidAmmo",bullet,NativeAccess.call(t,"weaponType",secondary(s)))) { pellets=NativeAccess.integer(bullet,"numBullets"); break; }
        }
        return pellets*(alternate?1:points.size());
    }
    private static int gunCost(Object gun,ItemStack ammo,Item fallback) {
        Item item=ammo==null||ammo.isEmpty()?fallback:ammo.getItem();
        return NativeAccess.is(item,G+"ItemShootable")?NativeAccess.integer(gun,"numBullets")*NativeAccess.integer(NativeAccess.get(item,"type"),"numBullets"):1;
    }
    @Override public VehicleResult replenish(Entity entity, Station s, int amount, int limit) {
        Entity e = root(entity); int remaining = Math.min(amount, Math.max(0, limit - ammunition(e, s)));
        if (remaining <= 0) return VehicleResult.fail("AMMO_LIMIT");
        if(arm(s)) {
            ItemStack gun=held(e,s); int added=0;
            for(int cell:slots(e,s)) {
                ItemStack current=armAmmo(e,s,cell); Item item=rounds(current)>0?current.getItem():supplyItem(e,s,cell);
                if(item==null || remaining<=0)continue;
                ItemStack next=rounds(current)>0?current.copy():new ItemStack(item);
                int unit=Math.max(1,next.getMaxDamage()), add=Math.min(remaining,unit-rounds(current));
                if(add<=0)continue;
                next.setCount(1); next.setItemDamage(unit-rounds(current)-add);
                NativeAccess.call(gun.getItem(),"setBulletItemStack",gun,next,cell); remaining-=add; added+=add;
            }
            return added>0?VehicleResult.ok():VehicleResult.fail("NO_NATIVE_AMMO_TYPE");
        }
        List<Integer> cells = mobile(e) ? slots(e, s) : new ArrayList<>();
        if (!mobile(e)) for (int i = 0; i < (mg(e) ? 1 : NativeAccess.flag(type(e), "shareAmmo") ? 1 : ((ItemStack[]) NativeAccess.get(e, "ammo")).length); i++) cells.add(i);
        int added = 0;
        for (int cell : cells) {
            ItemStack current = stack(e, cell); Item item = current == null || current.isEmpty() ? supplyItem(e, s, cell) : current.getItem();
            if (item == null || remaining <= 0) continue;
            ItemStack next = current == null || current.isEmpty() ? new ItemStack(item) : current.copy();
            int unit = Math.max(1, next.getMaxDamage());
            int available = Math.min(remaining, (mobile(e) ? next.getMaxStackSize() : 1) * unit - rounds(current));
            if (available <= 0) continue;
            int total = rounds(current) + available; next.setCount((total + unit - 1) / unit); next.setItemDamage(next.getCount() * unit - total);
            stack(e, cell, next); remaining -= available; added += available;
        }
        if (added == 0) return VehicleResult.fail("NO_NATIVE_AMMO_TYPE");
        if (!mobile(e)) NativeAccess.set(e, "reloadTimer", NativeAccess.integer(type(e), "reloadTime"));
        return VehicleResult.ok();
    }
    private static Item supplyItem(Entity e, Station s, int slot) {
        Object gun = arm(s)?armType(e,s):type(e);
        if(arm(s)) {
            for(Object bullet:(List<?>)NativeAccess.get(gun,"ammo")) {
                Item item=(Item)NativeAccess.get(bullet,"item"); if(item!=null)return item;
            }
            return null;
        }
        if (mobile(e)) {
            if (!pilot(s)) gun = NativeAccess.get(NativeAccess.get(seat(e, index(s.id(), "gun:")), "seatInfo"), "gunType");
            else if (weapon(e, s).equals("GUN")) {
                int i = slot - NativeAccess.integer(type(e), "numPassengerGunners");
                Object point = ((List<?>) NativeAccess.call(type(e), "shootPoints", secondary(s))).get(i);
                gun = NativeAccess.get(NativeAccess.get(point, "rootPos"), "type");
            } else {
                List<?> bullets = (List<?>) NativeAccess.staticGet(e.getClass().getClassLoader(), G + "BulletType", "bullets");
                Object w = NativeAccess.call(type(e), "weaponType", secondary(s));
                for (Object bullet : bullets) if ((Boolean) NativeAccess.call(type(e), "isValidAmmo", bullet, w)) return (Item) NativeAccess.get(bullet, "item");
                return null;
            }
        }
        for (Object bullet : (List<?>) NativeAccess.get(gun, "ammo")) if (NativeAccess.is(bullet, G + "BulletType")) {
            Item item = (Item) NativeAccess.get(bullet, "item"); if (item != null) return item;
        }
        return null;
    }
    @Override public Vec3d shotOrigin(Entity entity, Station s) {
        Entity e = root(entity);
        if(arm(s)) {
            Object t=type(e), mount=seat(e,0), axes=NativeAccess.create(e.getClass().getClassLoader(),"com.flansmod.common.RotatedAxes");
            NativeAccess.call(axes,"rotateGlobalYaw",(float)NativeAccess.result(NativeAccess.get(e,"axes"),"getYaw"));
            Vec3d origin=vector(NativeAccess.call(axes,"findLocalVectorGlobally",NativeAccess.get(t,s.id().equals("arm:left")?"leftArmOrigin":"rightArmOrigin")));
            NativeAccess.call(axes,"rotateLocalPitch",(float)-NativeAccess.result(NativeAccess.get(mount,"looking"),"getPitch"));
            double scale=NativeAccess.number(t,"heldItemScale");
            Object offset=NativeAccess.create(e.getClass().getClassLoader(),"com.flansmod.common.vector.Vector3f",NativeAccess.number(t,"armLength")+1.2*scale,0.5*scale,0.0);
            return origin.add(vector(NativeAccess.call(axes,"findLocalVectorGlobally",offset))).add(e.getPositionVector());
        }
        if (!mobile(e)) {
            if(mg(e))return new Vec3d(e.posX,e.posY+NativeAccess.number(type(e),"pivotHeight"),e.posZ);
            Object t=type(e); int i=NativeAccess.integer(e,"currentBarrel");
            int x=((int[])NativeAccess.get(t,"barrelX"))[i],y=((int[])NativeAccess.get(t,"barrelY"))[i],z=((int[])NativeAccess.get(t,"barrelZ"))[i];
            return ((Vec3d)NativeAccess.call(e,"rotate",(x-z)/16.0,y/16.0,(x+z)/16.0)).add(e.getPositionVector());
        }
        if (pilot(s)) {
            List<?> points = (List<?>) NativeAccess.call(type(e), "shootPoints", secondary(s));
            if (!points.isEmpty()) return vector(NativeAccess.call(e, "getOrigin", points.get(0))).add(e.getPositionVector());
        } else {
            Entity mount=seat(e,index(s.id(),"gun:")); Object info = NativeAccess.get(mount, "seatInfo"), axes=NativeAccess.get(e,"axes");
            Entity user=rider(mount); Object offset=NativeAccess.create(e.getClass().getClassLoader(),"com.flansmod.common.vector.Vector3f",0.0,user==null?0.0:user.getMountedYOffset(),0.0);
            return vector(NativeAccess.call(axes, "findLocalVectorGlobally", NativeAccess.get(info, "gunOrigin"))).add(e.getPositionVector()).add(vector(NativeAccess.call(axes,"findLocalVectorGlobally",offset)));
        }
        return e.getEntityBoundingBox().getCenter();
    }
    private static Vec3d vector(Object v) { return new Vec3d(NativeAccess.number(v, "x"), NativeAccess.number(v, "y"), NativeAccess.number(v, "z")); }
    private static double[] localAngles(Entity e, Vec3d delta) {
        Object v = NativeAccess.create(e.getClass().getClassLoader(), "com.flansmod.common.vector.Vector3f", delta.x, delta.y, delta.z);
        Vec3d d = vector(NativeAccess.call(NativeAccess.get(e, "axes"), "findGlobalVectorLocally", v));
        // RotatedAxes derives yaw from m20/m00 and pitch from -m10, unlike MC's -Z yaw convention.
        return new double[]{Math.toDegrees(Math.atan2(d.z, d.x)), Math.toDegrees(Math.atan2(-d.y, Math.sqrt(d.x * d.x + d.z * d.z)))};
    }
    @Override public double pitchToward(Entity entity, Station s, Vec3d point) {
        Entity e=root(entity);return MathHelper.clamp(-localAngles(e,point.subtract(shotOrigin(e,s)))[1]/10,-1,1);
    }
    @Override public double levelRoll(Entity entity) { return MathHelper.clamp(NativeAccess.result(NativeAccess.get(root(entity),"axes"),"getRoll")/10,-1,1); }
    @Override public double altitudeTrim(Entity entity) {
        Entity e=root(entity);if(!NativeAccess.is(e,D+"EntityPlane")||!NativeAccess.get(e,"mode").toString().equals("HELI"))return 0;
        double up=NativeAccess.number(NativeAccess.call(NativeAccess.get(e,"axes"),"getYAxis"),"y");if(up<=.5)return 0;
        Object t=type(e),engine=NativeAccess.get(NativeAccess.call(e,"getDriveableData"),"engine");List<?> props=(List<?>)NativeAccess.get(t,"heliPropellers");int working=0;
        for(Object prop:props)if((Boolean)NativeAccess.call(e,"isPartIntact",NativeAccess.get(prop,"planePart")))working++;
        double thrust=.02*(NativeAccess.number(t,"maxThrottle")+(engine==null?0:NativeAccess.number(engine,"engineSpeed")))*(props.isEmpty()?0:working/(double)props.size());
        // Invert Flan's native upward-axis projection and .99 collective return, without changing its physics.
        return thrust>0?.098000005*(1/up-1)*2/(thrust*.99):0;
    }
    @Override public boolean canAimAt(Entity entity, Station s, EntityNPCInterface npc, Vec3d point) {
        Entity e = root(entity); Vec3d d = point.subtract(shotOrigin(e, s));
        if (!mobile(e)) {
            double pitch = -Math.toDegrees(Math.atan2(d.y, Math.sqrt(d.x*d.x+d.z*d.z)));
            return pitch >= -NativeAccess.number(type(e), "topViewLimit") && pitch <= NativeAccess.number(type(e), "bottomViewLimit")
                && (!mg(e) || Math.abs(MathHelper.wrapDegrees(Math.toDegrees(Math.atan2(-d.x,d.z)) - NativeAccess.integer(e, "direction")*90)) <= NativeAccess.number(type(e), "sideViewLimit"));
        }
        Entity mount = seat(e, pilot(s) || arm(s) ? 0 : index(s.id(), "gun:"));
        Object info = NativeAccess.get(mount, "seatInfo"); double[] a = localAngles(e, d);
        if(pilot(s) && NativeAccess.is(e,D+"EntityPlane"))return Math.abs(a[0])<=3 && Math.abs(a[1])<=3;
        return a[0] >= NativeAccess.number(info, "minYaw") && a[0] <= NativeAccess.number(info, "maxYaw")
            && a[1] >= -NativeAccess.number(info, "maxPitch") && a[1] <= -NativeAccess.number(info, "minPitch");
    }
    @Override public void aim(Entity entity, Station s, EntityNPCInterface npc, Vec3d point, double precision) {
        Entity e = root(entity); Vec3d d = point.subtract(shotOrigin(e, s));
        npc.rotationYaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
        npc.rotationPitch = (float) -Math.toDegrees(Math.atan2(d.y, Math.sqrt(d.x*d.x+d.z*d.z)));
        npc.rotationYawHead = npc.rotationYaw;
        if (!mobile(e)) {
            if (mg(e)) { e.rotationYaw = MathHelper.clamp(MathHelper.wrapDegrees(npc.rotationYaw - NativeAccess.integer(e, "direction")*90), (float)-NativeAccess.number(type(e), "sideViewLimit"), (float) NativeAccess.number(type(e), "sideViewLimit")); e.rotationPitch = npc.rotationPitch; }
            else { NativeAccess.set(e, "gunYaw", npc.rotationYaw - 90); NativeAccess.set(e, "gunPitch", npc.rotationPitch); }
            return;
        }
        Entity mount = seat(e, pilot(s) || arm(s) ? 0 : index(s.id(), "gun:")); if (rider(mount) != npc) return;
        Object info = NativeAccess.get(mount, "seatInfo"), axes = NativeAccess.get(mount, "looking"); double[] a = localAngles(e, d);
        Object speed = NativeAccess.get(info, "aimingSpeed");
        double dy=MathHelper.wrapDegrees(a[0]-NativeAccess.result(axes,"getYaw")),dp=a[1]-NativeAccess.result(axes,"getPitch");
        boolean legacy=NativeAccess.flag(info,"legacyAiming");
        float yaw = (float) (NativeAccess.result(axes, "getYaw") + (legacy?dy:MathHelper.clamp(dy, -NativeAccess.number(speed, "x"), NativeAccess.number(speed, "x"))));
        boolean yawFirst=NativeAccess.flag(info,"yawBeforePitch");
        boolean pitchAllowed=legacy || (yawFirst?Math.abs(dy)<=NativeAccess.number(speed,"x")/2:!NativeAccess.flag(info,"latePitch") || Math.abs(dy)<Math.abs(dp/NativeAccess.number(speed,"y"))*NativeAccess.number(speed,"x"));
        float pitch = (float) (NativeAccess.result(axes, "getPitch") + (pitchAllowed?(legacy?dp:MathHelper.clamp(dp, -NativeAccess.number(speed, "y"), NativeAccess.number(speed, "y"))):0));
        NativeAccess.set(mount, "prevLooking", NativeAccess.call(axes, "clone"));
        NativeAccess.call(axes, "setAngles", MathHelper.clamp(yaw,(float)NativeAccess.number(info,"minYaw"),(float)NativeAccess.number(info,"maxYaw")), MathHelper.clamp(pitch,(float)-NativeAccess.number(info,"maxPitch"),(float)-NativeAccess.number(info,"minPitch")), 0.0F);
        NativeAccess.set(mount, "playerLooking", NativeAccess.call(axes, "clone"));
        FlanHooks.broadcast(e, NativeAccess.create(e.getClass().getClassLoader(), "com.flansmod.common.network.PacketSeatUpdates", mount));
    }
    @Override public boolean ready(Entity entity, Station s) {
        Entity e = root(entity);
        if(arm(s))return armType(e,s)!=null && NativeAccess.number(e,s.id().equals("arm:left")?"shootDelayLeft":"shootDelayRight")<=0;
        if (!mobile(e)) return NativeAccess.number(e, "shootDelay") <= 0 && NativeAccess.integer(e, "reloadTimer") <= 0;
        return pilot(s) ? NativeAccess.result(e, "getShootDelay", secondary(s)) <= 0 : NativeAccess.number(seat(e, index(s.id(), "gun:")), "gunDelay") <= 0;
    }
    @Override public void reload(Entity e, Station s) {
        // Driveable cells are live magazines. Fixed guns retain their native reloadTimer.
        e = root(e);
        if(arm(s)) {
            if(armType(e,s)!=null && ammunition(e,s)==0) {
                ItemStack gun=held(e,s);
                NativeAccess.call(gun.getItem(),"Reload",gun,e.world,e,NativeAccess.call(e,"getDriveableData"),
                    s.id().equals("arm:left")?net.minecraft.util.EnumHand.MAIN_HAND:net.minecraft.util.EnumHand.OFF_HAND,true,true,NativeAccess.call(e,"infiniteAmmo"));
            }
            return;
        }
        if (!mobile(e) && ammunition(e,s)>0 && NativeAccess.integer(e,"reloadTimer")<=0) NativeAccess.set(e,"reloadTimer",NativeAccess.integer(type(e),"reloadTime"));
    }
    @Override public FireResult fire(Entity entity, Station s, Shot shot, Consumer<FireResult> completion) {
        Entity e = root(entity);
        if (!valid(e) || e.world.isRemote || !shot.valid().getAsBoolean()) return FireResult.rejected("INVALID_SHOT");
        Entity mount = seat(e, mobile(e) ? pilot(s) || arm(s) ? 0 : index(s.id(), "gun:") : 0);
        if (mount == null || rider(mount) != shot.npc()) return FireResult.rejected("WRONG_SEAT");
        if (!ready(e,s)) return FireResult.rejected("NATIVE_COOLDOWN");
        if(mobile(e) && pilot(s) && weapon(e,s).equals("MINE"))return FireResult.rejected("NATIVE_MINE_NOT_IMPLEMENTED");
        if (!shot.noConsume() && ammunition(e,s)<=0) return FireResult.rejected("NO_AMMO");
        if (!canAimAt(e,s,shot.npc(),shot.aim())) return FireResult.rejected("OUTSIDE_ARC");
        if(arm(s) && Math.abs(localAngles(e,shot.aim().subtract(shotOrigin(e,s)))[0])>3)return FireResult.rejected("NATIVE_HEAD_TRAVERSING");
        return FlanHooks.fire(e, s, shot, completion);
    }
}
