package bin.cnpccar.mixin;

import bin.cnpccar.core.VehicleCore;
import noppes.npcs.ai.EntityAIMovingPath;
import noppes.npcs.entity.EntityNPCInterface;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

/** Car advances the native DataAI path only on vehicle arrival, never from the walking Goal. */
@Mixin(value = EntityAIMovingPath.class, remap = false)
public abstract class NpcMovingPathMixin {
    @Shadow private EntityNPCInterface npc;
    @Inject(method = {"m_8036_", "canUse", "m_8045_", "canContinueToUse"}, at = @At("HEAD"), cancellable = true, require = 2)
    private void cnpccar$walkingPath(CallbackInfoReturnable<Boolean> cir) {
        if (VehicleCore.managed(npc, npc.getVehicle())) cir.setReturnValue(false);
    }
    @Inject(method = {"m_8056_", "start"}, at = @At("HEAD"), cancellable = true, require = 1)
    private void cnpccar$startWalking(CallbackInfo ci) {
        if (VehicleCore.managed(npc, npc.getVehicle())) ci.cancel();
    }
}
