package bin.cnpccar.mixin.superb;

import bin.cnpccar.adapter.superb.SuperbAdapter;
import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.atsuishio.superbwarfare.network.message.send.MouseMoveMessage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

/** Passenger mouse packets must not overwrite the current managed NPC driver's attitude. */
@Mixin(value = MouseMoveMessage.class, remap = false)
public abstract class SuperbMouseMixin {
    @Redirect(method = "handler", at = @At(value = "INVOKE", target = "Lcom/atsuishio/superbwarfare/entity/vehicle/base/VehicleEntity;mouseInput(DD)V"))
    private void cnpccar$passengerMouse(VehicleEntity vehicle, double x, double y) {
        if (SuperbAdapter.controlledDriver(vehicle) == null) vehicle.mouseInput(x, y);
    }
}
