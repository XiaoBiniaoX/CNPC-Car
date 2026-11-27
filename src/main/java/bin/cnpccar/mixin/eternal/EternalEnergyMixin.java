package bin.cnpccar.mixin.eternal;

import bin.cnpccar.adapter.eternal.EternalAdapter;
import org.ywzj.vehicle.entity.vehicle.AbstractVehicle;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** This native method only applies engine fuel depletion; weapon energy changes stay untouched. */
@Mixin(value = AbstractVehicle.class, remap = false)
public abstract class EternalEnergyMixin {
    @Inject(method = "tickEnergy", at = @At("HEAD"), cancellable = true)
    private void cnpccar$drivingFuel(CallbackInfo ci) {
        if (EternalAdapter.freeDriving((AbstractVehicle)(Object)this)) ci.cancel();
    }
    @Redirect(method = "tickPower", at = @At(value = "INVOKE", target = "Lorg/ywzj/vehicle/entity/vehicle/AbstractVehicle;getEnergy()F"))
    private float cnpccar$engineAvailable(AbstractVehicle vehicle) {
        return EternalAdapter.freeDriving(vehicle) ? 1F : vehicle.getEnergy();
    }
}
