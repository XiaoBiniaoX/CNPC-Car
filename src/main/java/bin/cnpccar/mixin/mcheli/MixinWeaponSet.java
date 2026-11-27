package bin.cnpccar.mixin.mcheli;

import bin.cnpccar.adapter.mcheli.MCHeliHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Redirect;

@Pseudo
@Mixin(targets = "com.norwood.mcheli.weapon.MCH_WeaponSet", remap = false)
public abstract class MixinWeaponSet {
    @Redirect(method = {"use", "handlePostFire"}, at = @At(value = "INVOKE", target = "Lcom/norwood/mcheli/weapon/MCH_WeaponSet;getAmmo()I"), require = 1)
    private int cnpccar$ammo(@Coerce Object set) { return MCHeliHooks.nativeAmmo(set); }
    @Redirect(method = "handlePostFire", at = @At(value = "INVOKE", target = "Lcom/norwood/mcheli/weapon/MCH_WeaponSet;setAmmo(I)V"), require = 1)
    private void cnpccar$debit(@Coerce Object set, int ammo) { MCHeliHooks.debit(set, ammo); }
}
