package bin.cnpccar.mixin.flan;

import bin.cnpccar.adapter.FlanHooks;
import net.minecraft.world.World;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "com.flansmod.common.guns.ShotHandler", remap = false)
public abstract class MixinShotHandler {
    @Redirect(method = "fireGun(Lnet/minecraft/world/World;Lcom/flansmod/common/guns/FiredShot;Ljava/lang/Integer;Lcom/flansmod/common/vector/Vector3f;Lcom/flansmod/common/vector/Vector3f;Lcom/flansmod/common/guns/ShootBulletHandler;)V", at = @At(value="INVOKE",target="Lnet/minecraft/world/World;spawnEntity(Lnet/minecraft/entity/Entity;)Z",remap=true), require = 1)
    private static boolean cnpccar$projectile(World world, Entity bullet) {
        boolean spawned=world.spawnEntity(bullet); if(spawned && !world.isRemote)FlanHooks.emitted(); return spawned;
    }
    @Inject(method="createShot",at=@At("RETURN"),require=1)
    private static void cnpccar$hitscan(World world,@Coerce Object shot,Float spread,@Coerce Object origin,@Coerce Object direction,CallbackInfo ci) { if(!world.isRemote)FlanHooks.emitted(); }
}
