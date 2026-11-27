package bin.cnpccar.adapter.superb;

import bin.cnpccar.api.VehicleAdapter.*;
import bin.cnpccar.api.VehicleEvents;
import com.atsuishio.superbwarfare.api.event.ShootEvent;
import com.atsuishio.superbwarfare.data.gun.*;
import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import java.util.function.Consumer;
import net.minecraftforge.common.MinecraftForge;

/** Decorates the original delayed Runnable, preserving native muzzle, cooling and projectile code. */
public final class SuperbNativeFire {
    private static Request active;
    private static final class Request {
        final VehicleEntity vehicle;
        final Station station;
        final Shot shot;
        final Consumer<FireResult> completion;
        final GunData gun;
        boolean queued, fired;
        Request(VehicleEntity vehicle, Station station, Shot shot, Consumer<FireResult> completion) {
            this.vehicle = vehicle; this.station = station; this.shot = shot; this.completion = completion;
            gun = vehicle.getGunData(station.id());
        }
    }
    public static void register() { MinecraftForge.EVENT_BUS.addListener(SuperbNativeFire::completed); }
    public static FireResult fire(VehicleEntity vehicle, Station station, Shot shot, Consumer<FireResult> completion) {
        Request request = new Request(vehicle, station, shot, completion);
        Request previous = active; active = request;
        try {
            if (!request.gun.canShoot(vehicle.getAmmoSupplier())) {
                SuperbDiagnostics.rejected(vehicle, station, shot.npc(), shot.noConsume(), "NATIVE_WEAPON_REJECTED", request.gun);
                return FireResult.rejected("NATIVE_WEAPON_REJECTED");
            }
            vehicle.vehicleShoot(shot.npc(), station.id(), shot.target().getUUID(), shot.aim());
        } finally { active = previous; }
        return request.queued ? new FireResult(true, 0, "SUBMITTED") : FireResult.rejected("NATIVE_QUEUE_REJECTED");
    }
    /** Called at the sole queueServerWork call in the four-argument native vehicleShoot. */
    public static Runnable delayed(Runnable nativeWork) {
        Request request = active;
        if (request == null) return nativeWork;
        request.queued = true;
        return () -> {
            if (!request.shot.valid().getAsBoolean() || request.vehicle.getGunData(request.station.id()) != request.gun) {
                request.completion.accept(FireResult.rejected("STALE_REQUEST")); return;
            }
            var context = bin.cnpccar.core.VehicleCore.INSTANCE.context(request.vehicle);
            var config = bin.cnpccar.core.VehicleCore.data(request.shot.npc()).config(context.description.category());
            context.adapter.aim(request.vehicle, request.station, request.shot.npc(), request.shot.target(), config.stationNumber(request.station.id(), "precision"));
            if (!context.adapter.ready(request.vehicle, request.station)) {
                SuperbDiagnostics.rejected(request.vehicle, request.station, request.shot.npc(), request.shot.noConsume(), "NATIVE_NOT_READY", request.gun);
                request.completion.accept(FireResult.rejected("NATIVE_NOT_READY")); return;
            }
            int before = request.gun.currentAvailableAmmo(request.vehicle.getAmmoSupplier());
            Request previous = active; active = request;
            try { nativeWork.run(); } finally { active = previous; }
            int consumed = request.shot.noConsume() ? 0
                : Math.max(0, before - request.gun.currentAvailableAmmo(request.vehicle.getAmmoSupplier()));
            if (!request.fired) SuperbDiagnostics.rejected(request.vehicle, request.station, request.shot.npc(), request.shot.noConsume(), "NATIVE_WEAPON_NOT_FIRED", request.gun);
            request.completion.accept(request.fired ? new FireResult(true, consumed, "FIRED")
                : FireResult.rejected("NATIVE_WEAPON_NOT_FIRED"));
            if (request.fired) SuperbDiagnostics.fired(request.vehicle, request.station, request.shot);
        };
    }
    private static void completed(ShootEvent.Post event) {
        ShootParameters p = event.getParameters();
        if (active != null && p.data == active.gun && p.shooter == active.shot.npc()) active.fired = true;
    }
    public static boolean noConsume(GunData gun) { return active != null && active.gun == gun && active.shot.noConsume(); }
    public static boolean permitted(ShootParameters p) {
        if (active == null || p.data != active.gun || p.shooter != active.shot.npc()) return true;
        return active.shot.valid().getAsBoolean() && (active.shot.noConsume()
            || !MinecraftForge.EVENT_BUS.post(new VehicleEvents.AmmoConsume(active.vehicle, active.shot.npc(),
                active.station.id(), p.data.get(GunProp.AMMO_COST_PER_SHOOT))));
    }
    public static ShootParameters parameters(ShootParameters p) {
        if (active == null || p.data != active.gun || p.shooter != active.shot.npc()) return p;
        var context = bin.cnpccar.core.VehicleCore.INSTANCE.context(active.vehicle);
        var direction = ((SuperbAdapter)context.adapter).passengerDirection(active.vehicle, active.station);
        return p.copy(p.ammoSupplier, p.shooter, p.level, p.shootPosition, direction, p.data,
            p.spread + active.shot.spread(), p.zoom, p.targetEntityUUID, p.targetPos);
    }
    private SuperbNativeFire() {}
}
