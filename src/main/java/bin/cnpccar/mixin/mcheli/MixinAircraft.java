package bin.cnpccar.mixin.mcheli;

import bin.cnpccar.adapter.mcheli.MCHeliHooks;
import bin.cnpccar.adapter.NativeAccess;
import com.norwood.mcheli.aircraft.MCH_EntityAircraft;
import net.minecraft.entity.Entity;
import net.minecraft.network.datasync.DataParameter;
import net.minecraft.network.datasync.DataSerializers;
import net.minecraft.network.datasync.EntityDataManager;
import noppes.npcs.entity.EntityNPCInterface;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.norwood.mcheli.aircraft.MCH_EntityAircraft", remap = false)
public abstract class MixinAircraft {
    @Unique private static final DataParameter<Boolean> cnpccar$npcDriven = EntityDataManager.createKey(MCH_EntityAircraft.class, DataSerializers.BOOLEAN);

    @Inject(method = {"func_70088_a", "entityInit"}, at = @At("TAIL"), require = 1)
    private void cnpccar$initDriverState(CallbackInfo ci) {
        ((Entity)(Object)this).getDataManager().register(cnpccar$npcDriven, false);
    }
    @Unique public boolean cnpccar$isNpcDriven() { return ((Entity)(Object)this).getDataManager().get(cnpccar$npcDriven); }

    @Inject(method = "getCurrentWeaponID", at = @At("HEAD"), cancellable = true, require = 1)
    private void cnpccar$current(Entity user, CallbackInfoReturnable<Integer> cir) { Integer id = MCHeliHooks.currentWeapon((Entity)(Object)this, user); if (id != null) cir.setReturnValue(id); }
    @Inject(method = "getNextWeaponID", at = @At("HEAD"), cancellable = true, require = 1)
    private void cnpccar$next(Entity user, int step, CallbackInfoReturnable<Integer> cir) { Integer id = MCHeliHooks.nextWeapon((Entity)(Object)this, user, step); if (id != null) cir.setReturnValue(id); }
    @Inject(method = "initCurrentWeapon", at = @At("RETURN"), require = 1)
    private void cnpccar$init(Entity user, CallbackInfo ci) { MCHeliHooks.initWeapon((Entity)(Object)this, user); }
    @Inject(method = "updateControl", at = @At("HEAD"), require = 1)
    private void cnpccar$control(CallbackInfo ci) {
        Entity vehicle = (Entity)(Object)this;
        // A distant vehicle can be tracked while its NPC pilot is outside CNPC's tracking range.
        if (!vehicle.world.isRemote) vehicle.getDataManager().set(cnpccar$npcDriven, MCHeliHooks.rider(vehicle) instanceof EntityNPCInterface);
        MCHeliHooks.apply(vehicle);
    }
    @Inject(method = "isInfinityFuel", at = @At("HEAD"), cancellable = true, require = 1)
    private void cnpccar$fuel(Entity user, boolean other, CallbackInfoReturnable<Boolean> cir) { if (MCHeliHooks.freeFuel((Entity)(Object)this)) cir.setReturnValue(true); }
    @Redirect(method = "updateFuel", at = @At(value = "INVOKE", target = "Lcom/norwood/mcheli/aircraft/MCH_EntityAircraft;setFuel(I)V", ordinal = 0), require = 1)
    private void cnpccar$debitFuel(@Coerce Object aircraft, int fuel) { if (!MCHeliHooks.freeFuel((Entity)aircraft)) NativeAccess.call(aircraft, "setFuel", fuel); }
    @Inject(method = "getWeaponUserYaw(Lnet/minecraft/entity/Entity;)F", at = @At("HEAD"), cancellable = true, require = 1)
    private void cnpccar$yaw(Entity user, CallbackInfoReturnable<Float> cir) { Float f = MCHeliHooks.userAngle((Entity)(Object)this, user, false); if (f != null) cir.setReturnValue(f); }
    @Inject(method = "getWeaponUserYaw(Lnet/minecraft/entity/Entity;F)F", at = @At("HEAD"), cancellable = true, require = 1)
    private void cnpccar$yawPartial(Entity user, float partial, CallbackInfoReturnable<Float> cir) { Float f = MCHeliHooks.userAngle((Entity)(Object)this, user, false); if (f != null) cir.setReturnValue(f); }
    @Inject(method = "getWeaponUserPitch(Lnet/minecraft/entity/Entity;)F", at = @At("HEAD"), cancellable = true, require = 1)
    private void cnpccar$pitch(Entity user, CallbackInfoReturnable<Float> cir) { Float f = MCHeliHooks.userAngle((Entity)(Object)this, user, true); if (f != null) cir.setReturnValue(f); }
    @Inject(method = "getWeaponUserPitch(Lnet/minecraft/entity/Entity;F)F", at = @At("HEAD"), cancellable = true, require = 1)
    private void cnpccar$pitchPartial(Entity user, float partial, CallbackInfoReturnable<Float> cir) { Float f = MCHeliHooks.userAngle((Entity)(Object)this, user, true); if (f != null) cir.setReturnValue(f); }
    @Inject(method = {"updateWeapons", "updateWeaponsRotation"}, at = @At("HEAD"), require = 1)
    private void cnpccar$beforeWeapons(CallbackInfo ci) { MCHeliHooks.beforeWeapons((Entity)(Object)this); }
    @Inject(method = "updateWeapons", at = @At("RETURN"), require = 1)
    private void cnpccar$weapons(CallbackInfo ci) { MCHeliHooks.afterWeapons((Entity)(Object)this, false); }
    @Inject(method = "updateWeaponsRotation", at = @At("RETURN"), require = 1)
    private void cnpccar$rotation(CallbackInfo ci) { MCHeliHooks.afterWeapons((Entity)(Object)this, true); }
}
