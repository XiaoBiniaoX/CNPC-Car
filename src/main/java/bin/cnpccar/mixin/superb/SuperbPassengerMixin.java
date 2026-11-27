package bin.cnpccar.mixin.superb;

import bin.cnpccar.passenger.PassengerSystem;
import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import noppes.npcs.entity.EntityNPCInterface;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = VehicleEntity.class, remap = false)
public abstract class SuperbPassengerMixin {
    @Inject(method = {"m_6096_", "interact"}, at = @At("HEAD"), cancellable = true, require = 1)
    private void cnpccar$player(Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
        Entity vehicle = (Entity)(Object)this;
        if (!vehicle.level().isClientSide && !PassengerSystem.playerAllowed(vehicle, player)) cir.setReturnValue(InteractionResult.FAIL);
    }
    // This call precedes startRiding and therefore precedes EntityMountEvent for the new player.
    @Inject(method = {"m_6096_", "interact"}, at = {
        @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;m_8127_()V"),
        @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;stopRiding()V")}, cancellable = true, require = 1)
    private void cnpccar$protectPassenger(Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
        VehicleEntity vehicle = (VehicleEntity)(Object)this;
        Entity passenger = vehicle.getFirstPassenger(); // Same receiver as the native stopRiding call.
        // Never predict NPC dismounts from an unsynchronized client configuration. The server decides.
        if (vehicle.level().isClientSide && passenger instanceof EntityNPCInterface) {
            cir.setReturnValue(InteractionResult.SUCCESS);
        } else if (!vehicle.level().isClientSide && !PassengerSystem.mayEject(passenger)) {
            // Already past native lock/tool/menu/team/FakePlayer checks. Native mounting picks an empty seat.
            boolean boarded = player.startRiding(vehicle);
            cir.setReturnValue(boarded ? InteractionResult.CONSUME : InteractionResult.FAIL);
            bin.cnpccar.CNPCCar.LOGGER.info("Car protected boarding vehicle={} player={} boarded={} playerSeat={} npc={} npcSeat={} npcRiding={} passengers={}",
                vehicle.getUUID(), player.getUUID(), boarded, vehicle.getSeatIndex(player), passenger.getUUID(), vehicle.getSeatIndex(passenger),
                passenger.getVehicle() == vehicle, vehicle.getPassengers().stream().map(Entity::getUUID).toList());
        }
    }
}
