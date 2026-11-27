package bin.cnpccar.mixin;

import java.util.List;
import java.util.Set;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.*;

/** Detect optional classes without initializing them, before FML's runtime ModList is available. */
public final class CarMixinPlugin implements IMixinConfigPlugin {
    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String target, String mixin) {
        if (mixin.endsWith(".superb.SuperbNpcRenderMixin")
            && getClass().getClassLoader().getResource("com/atsuishio/superbwarfare/entity/vehicle/base/VehicleEntity.class") == null) return false;
        return (!mixin.contains(".eternal.") && !mixin.contains(".superb."))
            || getClass().getClassLoader().getResource(target.replace('.', '/') + ".class") != null;
    }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
    @Override public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
}
