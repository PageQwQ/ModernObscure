package dev.waterfrog.modernobscurecompat.mixin;

import dev.obscuria.tooltips.client.TooltipState;
import dev.obscuria.tooltips.client.tooltip.element.effect.InwardParticleEffect;
import dev.waterfrog.modernobscurecompat.capture.IsolateMode;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Capture pipeline: keep inward particles out of the other layers. */
@Mixin(InwardParticleEffect.class)
public class MixinInwardParticleEffectIsolate {

    @Inject(method = "renderBack", at = @At("HEAD"), cancellable = true)
    private void mocap$isolate(TooltipState state, GuiGraphics graphics,
                               int x, int y, int width, int height,
                               CallbackInfo ci) {
        if (!IsolateMode.drawParticles()) {
            ci.cancel();
        }
    }
}
