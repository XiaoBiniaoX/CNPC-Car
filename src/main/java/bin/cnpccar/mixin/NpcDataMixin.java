package bin.cnpccar.mixin;

import bin.cnpccar.core.NpcVehicleData;
import bin.cnpccar.persistence.VehiclePersistence;
import net.minecraft.nbt.NBTTagCompound;
import noppes.npcs.entity.EntityNPCInterface;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Load before CNPC consumes its data; retain the same hook for scripts and clones. */
@Mixin(value = EntityNPCInterface.class, remap = false)
public abstract class NpcDataMixin implements NpcVehicleData.Access {
    @Unique private NpcVehicleData cnpccar$data;

    @Override public NpcVehicleData cnpccar$data() {
        if (cnpccar$data == null) cnpccar$data = new NpcVehicleData();
        return cnpccar$data;
    }

    @Inject(method = {"func_70037_a", "readEntityFromNBT"}, at = @At(value = "INVOKE",
        target = "Lnoppes/npcs/entity/data/DataDisplay;readToNBT(Lnet/minecraft/nbt/NBTTagCompound;)V"), require = 1)
    private void cnpccar$load(NBTTagCompound tag, CallbackInfo ci) {
        VehiclePersistence.load((EntityNPCInterface)(Object)this, tag);
    }

    @Inject(method = {"func_70014_b", "writeEntityToNBT"}, at = @At("TAIL"), require = 1)
    private void cnpccar$save(NBTTagCompound tag, CallbackInfo ci) {
        VehiclePersistence.save((EntityNPCInterface)(Object)this, tag);
    }
}
