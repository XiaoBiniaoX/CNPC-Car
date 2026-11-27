package bin.cnpccar.mixin.eternal;

import bin.cnpccar.adapter.eternal.EternalAdapter;
import org.ywzj.vehicle.entity.vehicle.FixedWingVehicle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** FixedWing overrides the engine depletion method, including its throttle multiplier. */
@Mixin(value = FixedWingVehicle.class, remap = false)
public abstract class EternalPlaneEnergyMixin {
    @Inject(method = "tickEnergy", at = @At("HEAD"), cancellable = true)
    private void cnpccar$drivingFuel(CallbackInfo ci) {
        if (EternalAdapter.freeDriving((FixedWingVehicle)(Object)this)) ci.cancel();
    }
}
