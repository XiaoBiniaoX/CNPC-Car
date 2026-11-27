package bin.cnpccar.mixin.flan;

import bin.cnpccar.adapter.FlanHooks;
import bin.cnpccar.adapter.NativeAccess;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumHand;
import noppes.npcs.entity.EntityNPCInterface;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.flansmod.common.guns.EntityMG", remap = false)
public abstract class MixinMG {
    @Inject(method={"processInitialInteract", "func_184230_a"},at=@At("HEAD"),cancellable=true,require=1)
    private void cnpccar$interaction(EntityPlayer player,EnumHand hand,CallbackInfoReturnable<Boolean> cir) { if(FlanHooks.rider((Entity)(Object)this) instanceof EntityNPCInterface)cir.setReturnValue(true); }
    @Inject(method="mountGun",at=@At("HEAD"),cancellable=true,require=1)
    private void cnpccar$occupied(EntityPlayer player,boolean mounting,CallbackInfo ci) { if(mounting && FlanHooks.rider((Entity)(Object)this) instanceof EntityNPCInterface)ci.cancel(); }
    @Inject(method = "lambda$fire$0", at = @At("HEAD"), cancellable = true, require = 1)
    private void cnpccar$debit(Boolean extra, CallbackInfo ci) {
        if (FlanHooks.shooter() != null) { FlanHooks.mgDebit((ItemStack) NativeAccess.get(this, "ammo"), (Entity) (Object) this); ci.cancel(); }
    }
    @Inject(method = {"onUpdate()V", "func_70071_h_()V"}, at = @At("HEAD"), require = 1)
    private void cnpccar$held(CallbackInfo ci) {
        if(FlanHooks.rider((Entity)(Object)this) instanceof EntityNPCInterface) {
            NativeAccess.set(this,"ticksSinceUsed",0); NativeAccess.set(this,"isShooting",false);
        }
    }
    @Inject(method = {"onUpdate()V", "func_70071_h_()V"}, at = @At("RETURN"), require = 1)
    private void cnpccar$seat(CallbackInfo ci) {
        Entity e = (Entity) (Object) this; Entity passenger = FlanHooks.rider(e);
        if (passenger instanceof EntityNPCInterface) { NativeAccess.set(e, "ticksSinceUsed", 0); if (!e.world.isRemote) e.rotationPitch = passenger.rotationPitch; }
    }
}
