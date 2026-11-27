package bin.cnpccar.mixin;

import bin.cnpccar.core.NpcVehicleData;
import bin.cnpccar.persistence.VehiclePersistence;
import net.minecraft.nbt.CompoundTag;
import noppes.npcs.entity.EntityNPCInterface;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Mixin(value = EntityNPCInterface.class, remap = false)
public abstract class NpcDataMixin implements NpcVehicleData.Access {
    @Unique private NpcVehicleData cnpccar$data;
    @Override public NpcVehicleData cnpccar$data() {
        if (cnpccar$data == null) cnpccar$data = new NpcVehicleData(); return cnpccar$data;
    }
    @Inject(method = {"m_7378_", "readAdditionalSaveData"}, at = @At(value = "INVOKE",
        target = "Lnoppes/npcs/entity/data/DataDisplay;readToNBT(Lnet/minecraft/nbt/CompoundTag;)V"), require = 1)
    private void cnpccar$load(CompoundTag tag, CallbackInfo ci) { VehiclePersistence.load((EntityNPCInterface)(Object)this, tag); }
    @Inject(method = {"m_7380_", "addAdditionalSaveData"}, at = @At("TAIL"), require = 1)
    private void cnpccar$save(CompoundTag tag, CallbackInfo ci) { VehiclePersistence.save((EntityNPCInterface)(Object)this, tag); }
}
