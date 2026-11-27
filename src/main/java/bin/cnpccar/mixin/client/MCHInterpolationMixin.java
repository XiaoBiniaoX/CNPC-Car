package bin.cnpccar.mixin.client;

import bin.cnpccar.adapter.NativeAccess;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keep native interpolation, but do not add player-prediction delay to server-driven NPCs. */
@Pseudo
@Mixin(targets = {"com.norwood.mcheli.tank.MCH_EntityTank", "com.norwood.mcheli.vehicle.MCH_EntityVehicle",
    "com.norwood.mcheli.ship.MCH_EntityShip", "com.norwood.mcheli.helicopter.MCH_EntityHeli",
    "com.norwood.mcheli.plane.MCH_EntityPlane"}, remap = false)
public abstract class MCHInterpolationMixin {
    @Inject(method = "onUpdate_Client", at = @At("HEAD"), require = 1)
    private void cnpccar$interpolation(CallbackInfo ci) {
        Entity vehicle = (Entity)(Object)this;
        // CE registers all five categories with a two-tick tracking interval.
        if ((Boolean)NativeAccess.call(vehicle, "cnpccar$isNpcDriven") && NativeAccess.integer(vehicle, "aircraftPosRotInc") > 2)
            NativeAccess.set(vehicle, "aircraftPosRotInc", 2);
    }
}
