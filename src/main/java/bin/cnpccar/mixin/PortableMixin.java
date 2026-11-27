package bin.cnpccar.mixin;

import bin.cnpccar.persistence.VehiclePersistence;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(targets = "top.cnpcplus.persist.NpcDataExternalStore", remap = false)
public abstract class PortableMixin {
    @Inject(method = "makeAllPortable", at = @At("RETURN"), cancellable = true)
    private static void cnpccar$portable(CompoundTag tag, CallbackInfoReturnable<Boolean> cir) {
        cir.setReturnValue(VehiclePersistence.portable(tag) & cir.getReturnValueZ());
    }
}
