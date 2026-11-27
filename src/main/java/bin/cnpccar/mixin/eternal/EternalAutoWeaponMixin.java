package bin.cnpccar.mixin.eternal;

import bin.cnpccar.adapter.eternal.EternalAdapter;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.ywzj.vehicle.vehicle.part.AutoWeaponUnit;

/** Disable only the native autonomous scan; WeaponUnit.tick still updates weapons and cooldown. */
@Mixin(value = AutoWeaponUnit.class, remap = false)
public abstract class EternalAutoWeaponMixin {
    @Inject(method = "shouldAim", at = @At("HEAD"), cancellable = true)
    private void cnpccar$scan(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (EternalAdapter.managedAuto((AutoWeaponUnit)(Object)this)) cir.setReturnValue(false);
    }
}
