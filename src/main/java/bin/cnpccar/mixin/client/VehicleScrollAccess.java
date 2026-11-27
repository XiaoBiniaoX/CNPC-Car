package bin.cnpccar.mixin.client;

import noppes.npcs.client.gui.util.GuiCustomScroll;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Native CNPC scroll position, not a replacement for the Plus/Gun drawer APIs. */
@Mixin(value = GuiCustomScroll.class, remap = false)
public interface VehicleScrollAccess {
    @Accessor("scrollY") int cnpccar$scrollY();
    @Accessor("scrollY") void cnpccar$scrollY(int value);
    @Accessor("maxScrollY") int cnpccar$maxScrollY();
}
