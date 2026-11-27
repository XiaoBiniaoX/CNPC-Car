package bin.cnpccar.api;

import net.minecraft.world.entity.Entity;
import net.minecraftforge.eventbus.api.Cancelable;
import net.minecraftforge.eventbus.api.Event;
import noppes.npcs.entity.EntityNPCInterface;

/** All events are synchronous on the logical server. References are valid only during dispatch. */
public final class VehicleEvents {
    private VehicleEvents() {}
    public abstract static class NpcEvent extends Event {
        public final Entity vehicle;
        public final EntityNPCInterface npc;
        protected NpcEvent(Entity vehicle, EntityNPCInterface npc) { this.vehicle = vehicle; this.npc = npc; }
    }
    @Cancelable public static final class Enter extends NpcEvent {
        public final String seat;
        public Enter(Entity vehicle, EntityNPCInterface npc, String seat) { super(vehicle, npc); this.seat = seat; }
    }
    @Cancelable public static final class Exit extends NpcEvent {
        public Exit(Entity vehicle, EntityNPCInterface npc) { super(vehicle, npc); }
    }
    public static final class DriverChanged extends Event {
        public final Entity vehicle;
        public final Entity previous, current;
        public DriverChanged(Entity vehicle, Entity previous, Entity current) { this.vehicle = vehicle; this.previous = previous; this.current = current; }
    }
    public static final class TargetChanged extends NpcEvent {
        public final String station;
        public final Entity previous, current;
        public TargetChanged(Entity vehicle, EntityNPCInterface npc, String station, Entity previous, Entity current) {
            super(vehicle, npc); this.station = station; this.previous = previous; this.current = current;
        }
    }
    @Cancelable public static final class DriverControl extends NpcEvent {
        public final VehicleAdapter.Control input;
        public DriverControl(Entity vehicle, EntityNPCInterface npc, VehicleAdapter.Control input) { super(vehicle, npc); this.input = input; }
    }
    @Cancelable public static final class BeforeFire extends NpcEvent {
        public final String station;
        public final Entity target;
        public final boolean noConsume;
        public BeforeFire(Entity vehicle, EntityNPCInterface npc, String station, Entity target, boolean noConsume) {
            super(vehicle, npc); this.station = station; this.target = target; this.noConsume = noConsume;
        }
    }
    public static final class AfterFire extends NpcEvent {
        public final String station;
        public final int consumed;
        public AfterFire(Entity vehicle, EntityNPCInterface npc, String station, int consumed) {
            super(vehicle, npc); this.station = station; this.consumed = consumed;
        }
    }
    @Cancelable public static final class AmmoConsume extends NpcEvent {
        public final String station;
        public final int amount;
        public AmmoConsume(Entity vehicle, EntityNPCInterface npc, String station, int amount) {
            super(vehicle, npc); this.station = station; this.amount = amount;
        }
    }
}
