package bin.cnpccar.mixin.superb;

import bin.cnpccar.adapter.superb.SuperbNativeFire;
import com.atsuishio.superbwarfare.data.gun.ShootParameters;
import com.atsuishio.superbwarfare.data.gun.value.IntValue;
import com.atsuishio.superbwarfare.item.gun.GunItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = GunItem.class, remap = false)
public abstract class SuperbGunMixin {
    @Inject(method = "shoot(Lcom/atsuishio/superbwarfare/data/gun/ShootParameters;)V", at = @At("HEAD"), cancellable = true)
    private void cnpccar$validated(ShootParameters parameters, CallbackInfo ci) {
        if (!SuperbNativeFire.permitted(parameters)) ci.cancel();
    }
    @ModifyVariable(method = "shoot(Lcom/atsuishio/superbwarfare/data/gun/ShootParameters;)V", at = @At("HEAD"), argsOnly = true)
    private ShootParameters cnpccar$spread(ShootParameters parameters) { return SuperbNativeFire.parameters(parameters); }
    @Redirect(method = "afterShoot(Lcom/atsuishio/superbwarfare/data/gun/ShootParameters;)V",
        at = @At(value = "INVOKE", target = "Lcom/atsuishio/superbwarfare/data/gun/value/IntValue;set(I)V"))
    private void cnpccar$loadedAmmo(IntValue value, int amount, ShootParameters parameters) {
        if (value != parameters.data.ammo || !SuperbNativeFire.noConsume(parameters.data)) value.set(amount);
    }
}
