package bin.cnpccar;

import java.util.List;
import java.util.Set;
import net.minecraftforge.fml.common.Loader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/** Do not resolve optional targets until their owning mod has been discovered. */
public final class CompatMixinPlugin implements IMixinConfigPlugin {
    @Override public void onLoad(String mixinPackage) {}
    @Override public String getRefMapperConfig() { return null; }
    @Override public boolean shouldApplyMixin(String target, String mixin) {
        if (target.startsWith("com.flansmod.")) return Loader.isModLoaded("flansmod");
        if (target.startsWith("com.norwood.mcheli.")) return Loader.isModLoaded("mcheli");
        if (target.startsWith("bin.cnpcplus.") || target.startsWith("top.cnpcplus.")) return Loader.isModLoaded("cnpcplus");
        return true;
    }
    @Override public void acceptTargets(Set<String> mine, Set<String> others) {}
    @Override public List<String> getMixins() { return null; }
    @Override public void preApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
    @Override public void postApply(String target, ClassNode node, String mixin, IMixinInfo info) {}
}
