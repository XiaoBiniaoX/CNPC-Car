package bin.cnpccar.mixin.flan;

import bin.cnpccar.adapter.FlanHooks;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import noppes.npcs.entity.EntityNPCInterface;
import bin.cnpccar.adapter.NativeAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="com.flansmod.common.guns.EntityAAGun",remap=false)
public abstract class MixinAAGun {
    @Inject(method={"onUpdate()V","func_70071_h_()V"},at=@At("HEAD"),require=1)
    private void cnpccar$operator(CallbackInfo ci) {
        Entity e=(Entity)(Object)this, npc=FlanHooks.rider(e);
        if(npc instanceof EntityNPCInterface) {
            NativeAccess.set(this,"target",null); NativeAccess.set(this,"ticksSinceUsed",0);
            NativeAccess.set(this,"gunYaw",npc.rotationYaw-90); NativeAccess.set(this,"gunPitch",npc.rotationPitch);
        }
    }
    @Inject(method="isSentry",at=@At("HEAD"),cancellable=true,require=1)
    private void cnpccar$sentry(CallbackInfoReturnable<Boolean> cir) { if(FlanHooks.rider((Entity)(Object)this) instanceof EntityNPCInterface)cir.setReturnValue(false); }
    @Inject(method={"onUpdate()V","func_70071_h_()V"},at=@At(value="FIELD",target="Lcom/flansmod/common/guns/EntityAAGun;mouseHeld:Z",opcode=180),require=1)
    private void cnpccar$shot(CallbackInfo ci) { FlanHooks.beforeAA((Entity)(Object)this); }
    @Inject(method={"onUpdate()V","func_70071_h_()V"},at=@At("RETURN"),require=1)
    private void cnpccar$complete(CallbackInfo ci) { FlanHooks.afterAA((Entity)(Object)this); }
    @Redirect(method={"onUpdate()V","func_70071_h_()V"},at=@At(value="INVOKE",target="Lnet/minecraft/item/ItemStack;setItemDamage(I)V",remap=true),require=1)
    private void cnpccar$debit(ItemStack stack,int damage) { if(!FlanHooks.noConsume())stack.setItemDamage(damage); }
}
