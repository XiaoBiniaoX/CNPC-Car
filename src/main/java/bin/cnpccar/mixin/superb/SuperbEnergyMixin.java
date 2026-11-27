package bin.cnpccar.mixin.superb;

import bin.cnpccar.adapter.superb.SuperbAdapter;
import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.atsuishio.superbwarfare.entity.vehicle.utils.VehicleEngineUtils;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;

/** Engine-local reads only: real fuel, seats, weapon ownership and physics remain native. */
@Mixin(value = VehicleEngineUtils.class, remap = false)
public abstract class SuperbEnergyMixin {
    @Redirect(method = {"wheelEngine", "trackEngine", "wheelChairEngine", "shipEngine", "helicopterEngine", "aircraftEngine", "airShipEngine"},
        at = @At(value = "INVOKE", target = "Lcom/atsuishio/superbwarfare/entity/vehicle/base/VehicleEntity;consumeEnergy(I)V"))
    private static void cnpccar$engineEnergy(VehicleEntity vehicle, int amount) {
        if (!SuperbAdapter.freeDriving(vehicle)) vehicle.consumeEnergy(amount);
    }
    @Redirect(method = {"wheelEngine", "trackEngine", "wheelChairEngine", "shipEngine", "helicopterEngine", "aircraftEngine", "airShipEngine"},
        at = @At(value = "INVOKE", target = "Lcom/atsuishio/superbwarfare/entity/vehicle/base/VehicleEntity;getEnergy()I"))
    private static int cnpccar$engineAvailable(VehicleEntity vehicle) {
        return SuperbAdapter.freeDriving(vehicle) ? Integer.MAX_VALUE : vehicle.getEnergy();
    }
    @Group(name = "cnpccar$engineDriver", min = 1)
    @Redirect(method = {"wheelEngine", "trackEngine", "wheelChairEngine", "shipEngine", "helicopterEngine", "aircraftEngine", "airShipEngine"},
        at = @At(value = "INVOKE", target = "Lcom/atsuishio/superbwarfare/entity/vehicle/base/VehicleEntity;m_146895_()Lnet/minecraft/world/entity/Entity;"), require = 0)
    private static Entity cnpccar$engineDriver(VehicleEntity vehicle) {
        Entity npc = SuperbAdapter.controlledDriver(vehicle);
        return npc == null ? vehicle.getFirstPassenger() : npc;
    }
    @Group(name = "cnpccar$engineDriver", min = 1)
    @Redirect(method = {"wheelEngine", "trackEngine", "wheelChairEngine", "shipEngine", "helicopterEngine", "aircraftEngine", "airShipEngine"},
        at = @At(value = "INVOKE", target = "Lcom/atsuishio/superbwarfare/entity/vehicle/base/VehicleEntity;getFirstPassenger()Lnet/minecraft/world/entity/Entity;"), require = 0)
    private static Entity cnpccar$engineDriverDev(VehicleEntity vehicle) {
        Entity npc = SuperbAdapter.controlledDriver(vehicle);
        return npc == null ? vehicle.getFirstPassenger() : npc;
    }
}
