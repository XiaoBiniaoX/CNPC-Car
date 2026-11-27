package bin.cnpccar.mixin.superb;

import bin.cnpccar.adapter.superb.SuperbNativeFire;
import com.atsuishio.superbwarfare.data.gun.GunData;
import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.atsuishio.superbwarfare.item.gun.vehicle.VehicleGunItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

/** Vehicle guns have a separate ammo gate; cooling, reload, charging and bolt gates remain native. */
@Mixin(value = VehicleGunItem.class, remap = false)
public abstract class SuperbVehicleGunMixin {
    @Redirect(method = "canShoot", at = @At(value = "INVOKE", target = "Lcom/atsuishio/superbwarfare/entity/vehicle/base/VehicleEntity;getAmmo(Lcom/atsuishio/superbwarfare/data/gun/GunData;)I"))
    private int cnpccar$vehicleAmmo(VehicleEntity vehicle, GunData gun) {
        return SuperbNativeFire.noConsume(gun) ? Integer.MAX_VALUE : vehicle.getAmmo(gun);
    }
}
