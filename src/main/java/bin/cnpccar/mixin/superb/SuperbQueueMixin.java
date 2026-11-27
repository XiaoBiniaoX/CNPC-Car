package bin.cnpccar.mixin.superb;

import bin.cnpccar.adapter.superb.SuperbNativeFire;
import com.atsuishio.superbwarfare.Mod;
import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(value = VehicleEntity.class, remap = false)
public abstract class SuperbQueueMixin {
    @Redirect(method = "vehicleShoot(Lnet/minecraft/world/entity/LivingEntity;Ljava/lang/String;Ljava/util/UUID;Lnet/minecraft/world/phys/Vec3;)V",
        at = @At(value = "INVOKE", target = "Lcom/atsuishio/superbwarfare/Mod$Companion;queueServerWork(ILjava/lang/Runnable;)Z"))
    private boolean cnpccar$delayed(Mod.Companion companion, int delay, Runnable work) {
        return companion.queueServerWork(delay, SuperbNativeFire.delayed(work));
    }
}
