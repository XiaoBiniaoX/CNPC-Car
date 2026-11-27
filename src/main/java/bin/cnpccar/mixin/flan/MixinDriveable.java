package bin.cnpccar.mixin.flan;

import bin.cnpccar.adapter.FlanHooks;
import bin.cnpccar.adapter.NativeAccess;
import com.flansmod.common.driveables.EntityDriveable;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.ItemStack;
import net.minecraft.network.datasync.DataParameter;
import net.minecraft.network.datasync.DataSerializers;
import net.minecraft.network.datasync.EntityDataManager;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Slice;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.flansmod.common.driveables.EntityDriveable", remap = false)
public abstract class MixinDriveable {
    @Unique private static final DataParameter<Boolean> cnpccar$npcDriven = EntityDataManager.createKey(EntityDriveable.class, DataSerializers.BOOLEAN);
    @Inject(method = {"func_70088_a", "entityInit"}, at = @At("TAIL"), require = 1)
    private void cnpccar$initDriverState(CallbackInfo ci) {
        ((Entity)(Object)this).getDataManager().register(cnpccar$npcDriven, false);
    }
    @Unique public boolean cnpccar$isNpcDriven() { return ((Entity)(Object)this).getDataManager().get(cnpccar$npcDriven); }

    @Unique private Vec3d cnpccar$oldPosition;
    @Unique private Object cnpccar$oldAxes;
    @Inject(method = "moveTowardServerPosition", at = @At("HEAD"), require = 1)
    private void cnpccar$frameBefore(CallbackInfo ci) {
        Entity e = (Entity) (Object) this;
        if (e.world.isRemote && cnpccar$isNpcDriven()) { cnpccar$oldPosition = e.getPositionVector(); cnpccar$oldAxes = NativeAccess.call(NativeAccess.get(e, "axes"), "clone"); }
    }
    @Inject(method = "moveTowardServerPosition", at = @At("RETURN"), require = 1)
    private void cnpccar$frameAfter(CallbackInfo ci) {
        if (cnpccar$oldPosition != null) { FlanHooks.moveWheelFrame((Entity) (Object) this, cnpccar$oldPosition, cnpccar$oldAxes); cnpccar$oldPosition = null; cnpccar$oldAxes = null; }
    }

    @Inject(method = {"onUpdate()V", "func_70071_h_()V"}, at = @At("HEAD"), require = 1)
    private void cnpccar$before(CallbackInfo ci) {
        Entity e = (Entity)(Object)this;
        // The vehicle stays tracked after its distant NPC pilot stops being visible.
        if (!e.world.isRemote) e.getDataManager().set(cnpccar$npcDriven, FlanHooks.driver(e) != null);
        FlanHooks.beforeTick(e);
    }

    @Inject(method = {"onUpdate()V", "func_70071_h_()V"}, at = @At("RETURN"), require = 1)
    private void cnpccar$control(CallbackInfo ci) { FlanHooks.apply((Entity) (Object) this); }

    @Inject(method = "hasFuel", at = @At("HEAD"), cancellable = true, require = 1)
    private void cnpccar$fuel(CallbackInfoReturnable<Boolean> cir) {
        Boolean value = FlanHooks.fuel((Entity) (Object) this, false); if (value != null) cir.setReturnValue(value);
    }
    @Inject(method = "hasEnoughFuel", at = @At("HEAD"), cancellable = true, require = 1)
    private void cnpccar$enough(CallbackInfoReturnable<Boolean> cir) {
        Boolean value = FlanHooks.fuel((Entity) (Object) this, true); if (value != null) cir.setReturnValue(value);
    }
    @Inject(method = "driverIsCreative", at = @At("HEAD"), cancellable = true, require = 1)
    private void cnpccar$ammo(CallbackInfoReturnable<Boolean> cir) { if (FlanHooks.noConsume()) cir.setReturnValue(true); }

    @Inject(method = "shoot", at = @At("HEAD"), cancellable = true, require = 1)
    private void cnpccar$authorizedShot(boolean secondary, CallbackInfo ci) {
        if (!FlanHooks.beforeShoot((Entity)(Object)this,secondary)) ci.cancel();
    }
    @Inject(method = "shoot", at = @At("RETURN"), require = 1)
    private void cnpccar$completedShot(boolean secondary, CallbackInfo ci) { FlanHooks.afterShoot((Entity)(Object)this,secondary); }

    @Inject(method={"onUpdate()V","func_70071_h_()V"},at=@At(value="FIELD",target="Lcom/flansmod/common/driveables/EntityDriveable;minigunSpeedPrimary:F",opcode=180,ordinal=0),require=1)
    private void cnpccar$spinHeld(CallbackInfo ci) { FlanHooks.minigunHeld((Entity)(Object)this); }

    @ModifyConstant(method={"onUpdate()V","func_70071_h_()V"},constant=@Constant(floatValue=1.0F),
        slice=@Slice(from=@At(value="FIELD",target="Lcom/flansmod/common/driveables/EntityDriveable;minigunSpeedPrimary:F",opcode=180,ordinal=2),
            to=@At(value="INVOKE",target="Lcom/flansmod/common/driveables/EntityDriveable;shoot(Z)V",ordinal=2)),require=1,allow=1)
    private float cnpccar$primarySpinThreshold(float value) { return FlanHooks.minigunThreshold((Entity)(Object)this,false,value); }

    @ModifyConstant(method={"onUpdate()V","func_70071_h_()V"},constant=@Constant(floatValue=1.0F),
        slice=@Slice(from=@At(value="FIELD",target="Lcom/flansmod/common/driveables/EntityDriveable;minigunSpeedSecondary:F",opcode=180,ordinal=2),
            to=@At(value="INVOKE",target="Lcom/flansmod/common/driveables/EntityDriveable;shoot(Z)V",ordinal=3)),require=1,allow=1)
    private float cnpccar$secondarySpinThreshold(float value) { return FlanHooks.minigunThreshold((Entity)(Object)this,true,value); }

    @Inject(method = "lambda$fireGun$0", at = @At("HEAD"), cancellable = true, require = 1)
    private void cnpccar$free(ItemStack stack, int point, Boolean extra, CallbackInfo ci) { if (FlanHooks.noConsume()) ci.cancel(); }

    @Redirect(method = "lambda$fireGun$0", at = @At(value = "INVOKE", target = "Lnet/minecraft/item/ItemStack;damageItem(ILnet/minecraft/entity/EntityLivingBase;)V", remap = true), require = 1)
    private void cnpccar$damage(ItemStack stack, int amount, EntityLivingBase driver) { FlanHooks.damage(stack, amount, driver); }
}
