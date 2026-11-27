package bin.cnpccar.mixin.mcheli;

import bin.cnpccar.adapter.mcheli.MCHeliHooks;
import net.minecraft.entity.Entity;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Confirm GLTD after the native delayed strike really enters the world. */
@Pseudo
@Mixin(targets="com.norwood.mcheli.weapon.MCH_WeaponCAS",remap=false)
public abstract class MixinCAS {
    @Inject(method="update(I)V",at=@At("HEAD"),require=1)
    private void cnpccar$valid(int wait,CallbackInfo ci) { MCHeliHooks.beforeCas(this); }
    @Inject(method="update(I)V",at=@At("RETURN"),require=1)
    private void cnpccar$complete(int wait,CallbackInfo ci) { MCHeliHooks.afterCas(this); }
    @Redirect(method="spawnA10",at=@At(value="INVOKE",target="Lnet/minecraft/world/World;spawnEntity(Lnet/minecraft/entity/Entity;)Z",remap=true),require=1)
    private boolean cnpccar$spawn(World world,Entity a10) { boolean spawned=world.spawnEntity(a10); if(!world.isRemote)MCHeliHooks.casSpawned(this,spawned); return spawned; }
}
