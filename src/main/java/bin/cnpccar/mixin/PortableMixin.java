package bin.cnpccar.mixin;

import bin.cnpccar.persistence.VehiclePersistence;
import bin.cnpcplus.data.NpcExternalData;
import net.minecraft.nbt.NBTTagCompound;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Actual CNPCplus 4.1.0 legacy clone/export entry, not the modern class name. */
@Mixin(value = NpcExternalData.class, remap = false)
public abstract class PortableMixin {
    @Inject(method = "makePortable", at = @At("RETURN"), cancellable = true, require = 1)
    private static void cnpccar$portable(NBTTagCompound tag, CallbackInfoReturnable<Boolean> cir) {
        cir.setReturnValue(VehiclePersistence.portable(tag) & cir.getReturnValueZ());
    }
}
