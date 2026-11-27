package bin.cnpccar.mixin.flan;

import bin.cnpccar.adapter.FlanHooks;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import noppes.npcs.entity.EntityNPCInterface;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="com.flansmod.common.driveables.EntitySeat",remap=false)
public abstract class MixinSeat {
    @Inject(method={"onUpdate()V","func_70071_h_()V"},at=@At("RETURN"),require=1)
    private void cnpccar$held(CallbackInfo ci) { FlanHooks.passengerTick((Entity)(Object)this); }

    @Inject(method="serverHandleKeyPress",at=@At("HEAD"),cancellable=true,require=1)
    private void cnpccar$authorizedKey(int key,EntityPlayer player,CallbackInfoReturnable<Boolean> cir) {
        Entity seat=(Entity)(Object)this;
        if (key==9 && FlanHooks.rider(seat) instanceof EntityNPCInterface && !FlanHooks.passengerKeyAllowed(seat)) cir.setReturnValue(true);
    }

    // Keep native +.15F; return before its player-only offset, shooter cast and debit.
    @Inject(method="serverHandleKeyPress",at=@At(value="FIELD",target="Lcom/flansmod/common/driveables/EntitySeat;minigunSpeed:F",opcode=181,ordinal=0,shift=At.Shift.AFTER),cancellable=true,require=1,allow=1)
    private void cnpccar$spin(int key,EntityPlayer player,CallbackInfoReturnable<Boolean> cir) {
        Entity seat=(Entity)(Object)this;
        if (!seat.world.isRemote && FlanHooks.rider(seat) instanceof EntityNPCInterface) {
            FlanHooks.afterPassengerSpin(seat); cir.setReturnValue(true);
        }
    }
}
