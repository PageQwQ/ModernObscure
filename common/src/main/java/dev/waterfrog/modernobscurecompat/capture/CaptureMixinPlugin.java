package dev.waterfrog.modernobscurecompat.capture;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * Keeps the capture-only mixins inert in normal gameplay.
 *
 * <p>The layer-isolation mixins exist for the promo-video capture rig. Applying
 * them unconditionally would add eight extra class transformations (and a
 * target-resolution failure mode) to every player's game for a feature they
 * never use. They are therefore only applied when the JVM is started with
 * {@code -Dmodernobscure.capture=true}.
 */
public final class CaptureMixinPlugin implements IMixinConfigPlugin {

    private static final boolean ENABLED = Boolean.getBoolean("modernobscure.capture");

    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        return ENABLED || !mixinClassName.contains("Isolate");
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}
