package bin.cnpccar.mixin.mcheli;

import bin.cnpccar.adapter.mcheli.MCHeliHooks;
import net.minecraft.entity.Entity;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** CE weapon return values do not check whether spawnEntity succeeded. */
@Pseudo
@Mixin(targets = {
    "com.norwood.mcheli.weapon.MCH_WeaponAAMissile",
    "com.norwood.mcheli.weapon.MCH_WeaponASMissile",
    "com.norwood.mcheli.weapon.MCH_WeaponATMissile",
    "com.norwood.mcheli.weapon.MCH_WeaponBomb",
    "com.norwood.mcheli.weapon.MCH_WeaponBuckshot",
    "com.norwood.mcheli.weapon.MCH_WeaponDispenser",
    "com.norwood.mcheli.weapon.MCH_WeaponMachineGun1",
    "com.norwood.mcheli.weapon.MCH_WeaponMachineGun2",
    "com.norwood.mcheli.weapon.MCH_WeaponMarkerRocket",
    "com.norwood.mcheli.weapon.MCH_WeaponRailgun",
    "com.norwood.mcheli.weapon.MCH_WeaponRocket",
    "com.norwood.mcheli.weapon.MCH_WeaponTorpedo",
    "com.norwood.mcheli.weapon.MCH_WeaponTvMissile"
}, remap = false)
public abstract class MixinWeaponEmission {
    @Inject(method="shot",at=@At("RETURN"),cancellable=true,require=1)
    private void cnpccar$confirmed(CallbackInfoReturnable<Boolean> cir) {
        if(MCHeliHooks.failedEmission())cir.setReturnValue(false);
    }
    @Redirect(method = {"shot", "handleServerShot", "railGunShot", "shotNoGuided", "shotGuided", "shotServer"},
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/World;spawnEntity(Lnet/minecraft/entity/Entity;)Z", remap = true), require = 1)
    private boolean cnpccar$emitted(World world, Entity projectile) {
        return MCHeliHooks.emitted(world,projectile);
    }
}
