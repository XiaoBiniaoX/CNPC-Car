package bin.cnpccar.mixin.flan;

import bin.cnpccar.adapter.FlanHooks;
import net.minecraft.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets={"com.flansmod.common.network.PacketDriveableControl",
    "com.flansmod.common.network.PacketVehicleControl","com.flansmod.common.network.PacketPlaneControl",
    "com.flansmod.common.network.PacketMechaControl"},remap=false)
public abstract class MixinDriveableControlPacket {
    @Inject(method="updateDriveable(Lcom/flansmod/common/driveables/EntityDriveable;Z)V",at=@At("HEAD"),cancellable=true,require=1)
    private void cnpccar$serverAuthority(@Coerce Object driveable,boolean client,CallbackInfo ci) {
        if (!client && FlanHooks.driver((Entity)driveable)!=null) ci.cancel();
    }
}
