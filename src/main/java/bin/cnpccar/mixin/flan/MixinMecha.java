package bin.cnpccar.mixin.flan;

import bin.cnpccar.adapter.FlanHooks;
import bin.cnpccar.adapter.NativeAccess;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.world.World;
import noppes.npcs.entity.EntityNPCInterface;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="com.flansmod.common.driveables.mechas.EntityMecha",remap=false)
public abstract class MixinMecha {
    /** Remote NPCs follow PacketMechaControl interpolation, not the native NPC strafe prediction. */
    @Inject(method={"onUpdate()V","func_70071_h_()V"},at=@At(value="FIELD",target="Lcom/flansmod/common/driveables/mechas/EntityMecha;moveX:F",opcode=180,ordinal=0),require=1)
    private void cnpccar$remoteMotion(CallbackInfo ci) {
        Entity e=(Entity)(Object)this;
        if(e.world.isRemote && FlanHooks.driver(e)!=null) {
            NativeAccess.set(this,"moveX",0.0F); NativeAccess.set(this,"moveZ",0.0F);
        }
    }
    @Redirect(method={"onUpdate()V","func_70071_h_()V"},at=@At(value="FIELD",target="Lcom/flansmod/common/driveables/mechas/EntityMecha;moveX:F",opcode=180),require=1)
    private float cnpccar$forward(@Coerce Object mecha) {
        Float value=FlanHooks.mechaInput((Entity)mecha,false); return value==null?(float)NativeAccess.number(mecha,"moveX"):value;
    }
    @Redirect(method={"onUpdate()V","func_70071_h_()V"},at=@At(value="FIELD",target="Lcom/flansmod/common/driveables/mechas/EntityMecha;moveZ:F",opcode=180),require=1)
    private float cnpccar$strafe(@Coerce Object mecha) {
        Float value=FlanHooks.mechaInput((Entity)mecha,true); return value==null?(float)NativeAccess.number(mecha,"moveZ"):value;
    }
    @Inject(method="speedMultiplier",at=@At("RETURN"),cancellable=true,require=1)
    private void cnpccar$speed(CallbackInfoReturnable<Float> cir) { cir.setReturnValue(FlanHooks.mechaSpeed((Entity)(Object)this,cir.getReturnValue())); }
    @Inject(method="updateHeadPosition",at=@At("HEAD"),cancellable=true,require=1)
    private void cnpccar$head(@Coerce Object seat,EntityLivingBase living,EntityPlayer player,@Coerce Object type,CallbackInfo ci) {
        Entity e=(Entity)(Object)this;
        if(e.world.isRemote && living instanceof EntityNPCInterface || FlanHooks.mechaHead(e,seat,type))ci.cancel();
    }
    @Inject(method="useItem",at=@At("HEAD"),cancellable=true,require=1)
    private void cnpccar$authorized(boolean left,CallbackInfoReturnable<Boolean> cir) { if(!FlanHooks.mechaUseAllowed((Entity)(Object)this,left))cir.setReturnValue(false); }
    @Inject(method="creative",at=@At("HEAD"),cancellable=true,require=1)
    private void cnpccar$creative(CallbackInfoReturnable<Boolean> cir) {
        Entity e=(Entity)(Object)this;
        if(!e.world.isRemote && FlanHooks.driver(e)!=null)cir.setReturnValue(FlanHooks.noConsume());
    }
    @Redirect(method="shoot(Lnet/minecraft/item/ItemStack;Lcom/flansmod/common/guns/GunType;Lnet/minecraft/item/ItemStack;ZZ)V",at=@At(value="INVOKE",target="Lnet/minecraft/world/World;spawnEntity(Lnet/minecraft/entity/Entity;)Z",remap=true),require=1)
    private boolean cnpccar$grenade(World world,Entity grenade) {
        boolean spawned=world.spawnEntity(grenade); if(spawned && !world.isRemote)FlanHooks.emitted(); return spawned;
    }
}
