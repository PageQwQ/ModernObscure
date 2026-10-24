package dev.waterfrog.modernobscurecompat.mixin;

import dev.obscuria.tooltips.client.tooltip.element.icon.AccentBurstIcon;
import dev.waterfrog.modernobscurecompat.capture.IsolateMode;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import dev.obscuria.tooltips.client.TooltipState;

/** Capture pipeline: give this layer of the tooltip its own capture. */
@Mixin(AccentBurstIcon.class)
public class MixinAccentBurstIconIsolate {

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void mocap$isolate(TooltipState state, GuiGraphics g, int x, int y, CallbackInfo ci) {
        if (!IsolateMode.drawItem()) {
            ci.cancel();
        }
    }
}
