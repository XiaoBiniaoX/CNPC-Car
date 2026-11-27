package bin.cnpccar.api;

import net.minecraft.entity.Entity;
import net.minecraftforge.fml.common.eventhandler.Cancelable;
import net.minecraftforge.fml.common.eventhandler.Event;
import noppes.npcs.entity.EntityNPCInterface;

/** Synchronous logical-server events; entity references are scoped to dispatch. */
public final class VehicleEvents {
    private VehicleEvents() {}
    public abstract static class NpcEvent extends Event {
        public final Entity vehicle; public final EntityNPCInterface npc;
        protected NpcEvent(Entity vehicle, EntityNPCInterface npc) { this.vehicle=vehicle; this.npc=npc; }
    }
    @Cancelable public static final class Enter extends NpcEvent { public final String seat; public Enter(Entity v,EntityNPCInterface n,String s) { super(v,n); seat=s; } }
    @Cancelable public static final class Exit extends NpcEvent { public Exit(Entity v,EntityNPCInterface n) { super(v,n); } }
    public static final class DriverChanged extends Event { public final Entity vehicle,previous,current; public DriverChanged(Entity v,Entity p,Entity c) { vehicle=v; previous=p; current=c; } }
    public static final class TargetChanged extends NpcEvent { public final String station; public final Entity previous,current; public TargetChanged(Entity v,EntityNPCInterface n,String s,Entity p,Entity c) { super(v,n); station=s; previous=p; current=c; } }
    @Cancelable public static final class DriverControl extends NpcEvent { public final VehicleAdapter.Control input; public DriverControl(Entity v,EntityNPCInterface n,VehicleAdapter.Control c) { super(v,n); input=c; } }
    @Cancelable public static final class BeforeFire extends NpcEvent { public final String station; public final Entity target; public final boolean noConsume; public BeforeFire(Entity v,EntityNPCInterface n,String s,Entity t,boolean f) { super(v,n); station=s; target=t; noConsume=f; } }
    public static final class AfterFire extends NpcEvent { public final String station; public final int consumed; public AfterFire(Entity v,EntityNPCInterface n,String s,int c) { super(v,n); station=s; consumed=c; } }
    @Cancelable public static final class AmmoConsume extends NpcEvent { public final String station; public final int amount; public AmmoConsume(Entity v,EntityNPCInterface n,String s,int a) { super(v,n); station=s; amount=a; } }
}
