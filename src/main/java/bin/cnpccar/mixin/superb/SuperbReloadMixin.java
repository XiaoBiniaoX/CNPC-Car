package bin.cnpccar.mixin.superb;

import bin.cnpccar.adapter.superb.SuperbAdapter;
import com.atsuishio.superbwarfare.data.gun.GunData;
import com.atsuishio.superbwarfare.event.GunEventHandler;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Skip only automatic empty-magazine initiation, never the ongoing native reload/tick. */
@Mixin(value = GunEventHandler.class, remap = false)
public abstract class SuperbReloadMixin {
    @Inject(method = "autoReload", at = @At("HEAD"), cancellable = true)
    private void cnpccar$emptyReload(Entity supplier, GunData gun, boolean inMainHand, CallbackInfo ci) {
        if (SuperbAdapter.bypassAutoReload(supplier, gun)) ci.cancel();
    }
}
