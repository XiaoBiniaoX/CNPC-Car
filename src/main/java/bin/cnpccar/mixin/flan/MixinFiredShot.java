package bin.cnpccar.mixin.flan;

import bin.cnpccar.adapter.FlanHooks;
import net.minecraft.util.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.flansmod.common.guns.FiredShot", remap = false)
public abstract class MixinFiredShot {
    @Inject(method = "<init>(Lcom/flansmod/common/guns/FireableGun;Lcom/flansmod/common/guns/BulletType;Lnet/minecraft/entity/Entity;Lnet/minecraft/entity/player/EntityPlayerMP;)V", at = @At("RETURN"), require = 1)
    private void cnpccar$owner(CallbackInfo ci) { FlanHooks.initShot(this); }
    @Inject(method = "getDamageSource(Ljava/lang/Boolean;)Lnet/minecraft/util/DamageSource;", at = @At("HEAD"), cancellable = true, require = 1)
    private void cnpccar$damage(Boolean head, CallbackInfoReturnable<DamageSource> cir) { DamageSource source = FlanHooks.damageSource(this); if (source != null) cir.setReturnValue(source); }
}
