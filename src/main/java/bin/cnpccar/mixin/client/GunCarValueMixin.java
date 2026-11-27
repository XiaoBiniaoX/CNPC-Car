package bin.cnpccar.mixin.client;

import bincnpc.gun.client.gui.editor.EditorForm;
import bincnpc.gun.client.gui.GuiSupport;
import bincnpc.gun.client.gui.legacy.GuiCompat.Component;
import bincnpc.gun.common.config.Parameter;
import com.google.gson.JsonElement;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Only Car's parameters are localized; Gun's own form values remain untouched. */
@Mixin(value = EditorForm.class, remap = false)
public abstract class GunCarValueMixin {
    @Redirect(method = "segments", at = @At(value = "INVOKE",
        target = "Lbincnpc/gun/client/gui/GuiSupport;tr(Ljava/lang/String;[Ljava/lang/Object;)Ljava/lang/String;"), require = 1)
    private String cnpccar$tooltip(String key, Object[] args, Parameter parameter, JsonElement initial, BooleanSupplier available, String reason, Consumer<JsonElement> changed) {
        return parameter.id.startsWith("car.") ? Component.translatable(key.replace("cnpcgun.editor.option.", "cnpccar.value."), args).getString() : GuiSupport.tr(key, args);
    }
    @Inject(method = "valueLabel", at = @At("HEAD"), cancellable = true, require = 1)
    private static void cnpccar$value(Parameter parameter, JsonElement value, CallbackInfoReturnable<String> cir) {
        if (parameter.id.startsWith("car.") && parameter.type.equals("enum"))
            cir.setReturnValue(Component.translatable("cnpccar.value." + value.getAsString().toLowerCase(Locale.ROOT)).getString());
    }
}
