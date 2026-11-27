package bin.cnpccar.mixin.superb;

import com.atsuishio.superbwarfare.entity.vehicle.base.VehicleEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import noppes.npcs.entity.EntityCustomNpc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "noppes.npcs.client.renderer.RenderCustomNpc", remap = false)
public abstract class SuperbNpcRenderMixin {
    @Inject(method = "render(Lnoppes/npcs/entity/EntityCustomNpc;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
        at = @At("HEAD"), cancellable = true, require = 1)
    private void cnpccar$hideNativeHiddenPassenger(EntityCustomNpc npc, float yaw, float partialTick,
            PoseStack poseStack, MultiBufferSource buffers, int packedLight, CallbackInfo ci) {
        if (npc.getVehicle() instanceof VehicleEntity vehicle && vehicle.hidePassenger(npc)) ci.cancel();
    }
}
