package bin.cnpccar.mixin;

import bin.cnpccar.core.VehicleCore;
import noppes.npcs.ai.EntityAIMovingPath;
import noppes.npcs.entity.EntityNPCInterface;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Vehicle arrival owns DataAI path advancement, not the walking AI task. */
@Mixin(value = EntityAIMovingPath.class, remap = false)
public abstract class NpcMovingPathMixin {
    @Shadow private EntityNPCInterface npc;

    @Inject(method = {"func_75250_a", "shouldExecute", "func_75253_b", "shouldContinueExecuting"}, at = @At("HEAD"), cancellable = true, require = 2)
    private void cnpccar$walkingPath(CallbackInfoReturnable<Boolean> cir) {
        if (VehicleCore.managed(npc, npc.getRidingEntity())) cir.setReturnValue(false);
    }

    @Inject(method = {"func_75249_e", "startExecuting"}, at = @At("HEAD"), cancellable = true, require = 1)
    private void cnpccar$startWalking(CallbackInfo ci) {
        if (VehicleCore.managed(npc, npc.getRidingEntity())) ci.cancel();
    }
}
