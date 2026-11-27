package bin.cnpccar.mixin.superb;

import bin.cnpccar.adapter.superb.SuperbNativeFire;
import com.atsuishio.superbwarfare.data.gun.GunData;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(value = GunData.class, remap = false)
public abstract class SuperbAmmoMixin {
    @Inject(method = "hasEnoughAmmoToShoot", at = @At("HEAD"), cancellable = true)
    private void cnpccar$available(Entity supplier, CallbackInfoReturnable<Boolean> cir) {
        if (SuperbNativeFire.noConsume((GunData)(Object)this)) cir.setReturnValue(true);
    }
    @Inject(method = "consumeBackupAmmo(Lnet/minecraft/world/entity/Entity;I)V", at = @At("HEAD"), cancellable = true)
    private void cnpccar$consume(Entity supplier, int amount, CallbackInfo ci) {
        if (SuperbNativeFire.noConsume((GunData)(Object)this)) ci.cancel();
    }
}
