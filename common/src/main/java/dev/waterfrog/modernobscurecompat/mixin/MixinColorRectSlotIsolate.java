package dev.waterfrog.modernobscurecompat.mixin;

import dev.obscuria.tooltips.client.tooltip.element.slot.ColorRectSlot;
import dev.waterfrog.modernobscurecompat.capture.IsolateMode;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;


/** Capture pipeline: give this layer of the tooltip its own capture. */
@Mixin(ColorRectSlot.class)
public class MixinColorRectSlotIsolate {

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void mocap$isolate(GuiGraphics g, int x, int y, int w, int h, CallbackInfo ci) {
        if (!IsolateMode.drawSlot()) {
            ci.cancel();
        }
    }
}
