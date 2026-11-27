package bin.cnpccar.mixin.eternal;

import bin.cnpccar.adapter.eternal.EternalAdapter;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.ywzj.vehicle.vehicle.weapon.AbstractVehicleWeapon;
import org.ywzj.vehicle.vehicle.weapon.VehicleThrower;

/** Only the ammunition gates change; native spawning, recoil and cooldown remain intact. */
@Mixin(value = VehicleThrower.class, remap = false)
public abstract class EternalThrowerMixin {
    @Redirect(method = "shoot", at = @At(value = "INVOKE", target = "Ljava/lang/Math;min(II)I"))
    private int cnpccar$count(int ammo, int requested) {
        return EternalAdapter.throwerCount((AbstractVehicleWeapon<?>)(Object)this, ammo, requested);
    }
    @Redirect(method = "shoot", at = @At(value = "FIELD", target = "Lorg/ywzj/vehicle/vehicle/weapon/VehicleThrower;remainAmmo:I", opcode = Opcodes.PUTFIELD))
    private void cnpccar$consume(VehicleThrower weapon, int remaining) {
        if (!EternalAdapter.noConsume(weapon)) weapon.setRemainAmmo(remaining);
    }
}
