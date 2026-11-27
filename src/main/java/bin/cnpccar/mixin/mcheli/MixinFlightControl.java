package bin.cnpccar.mixin.mcheli;

import bin.cnpccar.adapter.mcheli.MCHeliHooks;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = {"com.norwood.mcheli.helicopter.MCH_EntityHeli", "com.norwood.mcheli.plane.MCH_EntityPlane"}, remap = false)
public abstract class MixinFlightControl {
    @Inject(method = "getControlRotYaw", at = @At("HEAD"), cancellable = true, require = 1)
    private void cnpccar$yaw(float x, float y, float tick, CallbackInfoReturnable<Float> cir) { Float f = MCHeliHooks.rotation((Entity)(Object)this, 0); if (f != null) cir.setReturnValue(f); }
    @Inject(method = "getControlRotPitch", at = @At("HEAD"), cancellable = true, require = 1)
    private void cnpccar$pitch(float x, float y, float tick, CallbackInfoReturnable<Float> cir) { Float f = MCHeliHooks.rotation((Entity)(Object)this, 1); if (f != null) cir.setReturnValue(f); }
    @Inject(method = "getControlRotRoll", at = @At("HEAD"), cancellable = true, require = 1)
    private void cnpccar$roll(float x, float y, float tick, CallbackInfoReturnable<Float> cir) { Float f = MCHeliHooks.rotation((Entity)(Object)this, 2); if (f != null) cir.setReturnValue(f); }
}
