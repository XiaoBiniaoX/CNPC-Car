package bin.cnpccar.mixin.superb;

import bin.cnpccar.core.VehicleCore;
import bin.cnpccar.adapter.superb.SuperbAdapter;
import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

/** Only native Mob automation is suppressed; Car still uses GunData.canShoot and vector aim. */
@Mixin(value = VehicleEntity.class, remap = false)
public abstract class SuperbCombatMixin {
    @Inject(method = "adjustTurretAngle", at = @At("HEAD"), cancellable = true)
    private void cnpccar$driverLook(CallbackInfo ci) {
        VehicleEntity vehicle = (VehicleEntity)(Object)this;
        var context = VehicleCore.INSTANCE.context(vehicle);
        if (VehicleCore.managed(vehicle.getNthEntity(vehicle.getTurretControllerIndex()), vehicle)
            || context != null && context.adapter instanceof SuperbAdapter adapter && adapter.controlsAim(vehicle, 1)) ci.cancel();
    }
    @Inject(method = "adjustWeaponControllerAngle", at = @At("HEAD"), cancellable = true)
    private void cnpccar$passengerLook(CallbackInfo ci) {
        VehicleEntity vehicle = (VehicleEntity)(Object)this;
        var context = VehicleCore.INSTANCE.context(vehicle);
        if (VehicleCore.managed(vehicle.getNthEntity(vehicle.getPassengerWeaponStationControllerIndex()), vehicle)
            || context != null && context.adapter instanceof SuperbAdapter adapter && adapter.controlsAim(vehicle, 2)) ci.cancel();
    }
    @Inject(method = "canShoot(Lnet/minecraft/world/entity/LivingEntity;)Z", at = @At("HEAD"), cancellable = true)
    private void cnpccar$mobFire(LivingEntity operator, CallbackInfoReturnable<Boolean> cir) {
        if (VehicleCore.managed(operator, (VehicleEntity)(Object)this)) cir.setReturnValue(false);
    }
    @Inject(method = {"turretAutoAimFromUuid", "passengerWeaponAutoAimFormUuid"}, at = @At("HEAD"), cancellable = true)
    private void cnpccar$mobAim(String uuid, LivingEntity operator, CallbackInfo ci) {
        if (VehicleCore.managed(operator, (VehicleEntity)(Object)this)) ci.cancel();
    }
}
