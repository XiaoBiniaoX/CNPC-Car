package bin.cnpccar.mixin.eternal;

import bin.cnpccar.adapter.eternal.EternalAdapter;
import java.util.List;
import org.ywzj.vehicle.vehicle.pojo.AimContext;
import org.ywzj.vehicle.vehicle.weapon.AbstractVehicleWeapon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = AbstractVehicleWeapon.class, remap = false)
public abstract class EternalAmmoMixin {
    @Inject(method = "hasAmmo", at = @At("HEAD"), cancellable = true)
    private void cnpccar$available(CallbackInfoReturnable<Boolean> cir) {
        if (EternalAdapter.noConsume((AbstractVehicleWeapon<?>)(Object)this)) cir.setReturnValue(true);
    }
    @Inject(method = "consumeAmmo", at = @At("HEAD"), cancellable = true)
    private void cnpccar$consume(List<AimContext> contexts, CallbackInfoReturnable<Boolean> cir) {
        Boolean result = EternalAdapter.consume((AbstractVehicleWeapon<?>)(Object)this, contexts);
        if (result != null) cir.setReturnValue(result);
    }
    @Redirect(method = "tick", at = @At(value = "INVOKE", target = "Lorg/ywzj/vehicle/vehicle/weapon/AbstractVehicleWeapon;startReload()V"))
    private void cnpccar$emptyReload(AbstractVehicleWeapon<?> weapon) {
        if (!EternalAdapter.bypassAutoReload(weapon)) weapon.startReload();
    }
}
