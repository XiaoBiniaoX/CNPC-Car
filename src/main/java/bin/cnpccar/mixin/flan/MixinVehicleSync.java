package bin.cnpccar.mixin.flan;

import bin.cnpccar.adapter.FlanHooks;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = {"com.flansmod.common.driveables.EntityVehicle", "com.flansmod.common.driveables.EntityPlane", "com.flansmod.common.driveables.mechas.EntityMecha"}, remap = false)
public abstract class MixinVehicleSync {
    @Inject(method = {"onUpdate()V", "func_70071_h_()V"}, at = @At("RETURN"), require = 1)
    private void cnpccar$sync(CallbackInfo ci) { FlanHooks.afterTick((Entity) (Object) this); }
}
