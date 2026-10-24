package dev.waterfrog.modernobscurecompat.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.obscuria.tooltips.client.TooltipRenderer;
import dev.obscuria.tooltips.client.TooltipState;
import dev.obscuria.tooltips.client.component.HeaderComponent;
import dev.waterfrog.modernobscurecompat.capture.IsolateMode;
import dev.waterfrog.modernobscurecompat.compat.CompatState;
import dev.waterfrog.modernobscurecompat.compat.ModernUIBackgroundRenderer;
import dev.waterfrog.modernobscurecompat.compat.TooltipTransition;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipPositioner;
import net.minecraft.client.renderer.MultiBufferSource;
import org.joml.Matrix4f;
import org.joml.Vector2ic;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;

@Mixin(value = TooltipRenderer.class, remap = true)
public abstract class MixinObscureTooltipRenderer {

    /**
     * Lift applied to ALL tooltip content (text glyphs and images alike)
     * while the ModernUI SDF background is active. The SDF background is
     * drawn with GuiRenderType.tooltip(), whose state shards enable
     * LEQUAL depth test WITH depth writes at z≈400 across the whole panel;
     * content render types re-apply LEQUAL at draw time no matter what GL
     * state we set beforehand. Content vertices are CPU-transformed through
     * a different matrix path than the background quad, so equal-z fragments
     * can lose the LEQUAL test by floating-point rounding on some GPUs —
     * ModernUI's own TooltipRenderer works around this exact issue by
     * lifting its text by 0.1 ("text to be discarded by LEqual depth test
     * on some GPUs"). obscure-tooltips' component loop has no such lift,
     * so we add one here for every component it renders.
     */
    @Unique
    private static final float CONTENT_Z_LIFT = 0.1F;

    @Unique
    private static volatile Boolean modernUIAvailable;

    /**
     * Fog start/end before the compat pushed them out, so the exact previous
     * values can be restored when the tooltip is done. Null when this frame did
     * not replace the panel (no GL/fog state was touched).
     */
    @Unique
    private static final ThreadLocal<float[]> savedFog = new ThreadLocal<>();

    /**
     * True once this call reached the panel/effects/content part of render().
     * The RETURN injector must still flush buffered content when ModernUI is
     * absent and no fog/depth state was changed, so "no saved fog" is not a
     * valid "nothing was drawn" test.
     */
    @Unique
    private static final ThreadLocal<Boolean> rendered = ThreadLocal.withInitial(() -> false);

    /** True only when ModernUI's rounded panel replaced obscure's panel this frame. */
    @Unique
    private static final ThreadLocal<Boolean> roundedPanelDrawn = ThreadLocal.withInitial(() -> false);

    @Unique
    private static boolean isModernUIAvailable() {
        if (modernUIAvailable == null) {
            try {
                Class.forName("icyllis.modernui.mc.TooltipRenderer");
                modernUIAvailable = true;
            } catch (Throwable e) {
                modernUIAvailable = false;
            }
        }
        return modernUIAvailable;
    }

    /**
     * Bakes the content z-lift into the base pose right before obscure pushes
     * its frame pose (the second pushPose in render()). The frame translate
     * and pop that follow are unaffected, and every matrix the component loop
     * captures afterwards (renderText AND renderImage) includes the lift, so
     * text, item icons and any custom-drawn content from other mods all clear
     * the SDF background's depth writes. PoseStack.pushPose has different
     * runtime names per loader/environment; exactly one of these variants can
     * match in a given environment (require = 0 keeps the others silent).
     */
    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/PoseStack;pushPose()V", ordinal = 1, remap = false), require = 0)
    private static void liftContentMojmap(GuiGraphics graphics, Font font,
                                          List<ClientTooltipComponent> components,
                                          int mouseX, int mouseY,
                                          ClientTooltipPositioner positioner,
                                          CallbackInfoReturnable<Boolean> cir) {
        if (isModernUIAvailable()) {
            graphics.pose().translate(0.0F, 0.0F, CONTENT_Z_LIFT);
        }
    }

    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/class_4587;method_22903()V", ordinal = 1, remap = false), require = 0)
    private static void liftContentIntermediary(GuiGraphics graphics, Font font,
                                                List<ClientTooltipComponent> components,
                                                int mouseX, int mouseY,
                                                ClientTooltipPositioner positioner,
                                                CallbackInfoReturnable<Boolean> cir) {
        if (isModernUIAvailable()) {
            graphics.pose().translate(0.0F, 0.0F, CONTENT_Z_LIFT);
        }
    }

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private static void guardDoubleRender(GuiGraphics graphics, Font font,
                                          List<ClientTooltipComponent> components,
                                          int mouseX, int mouseY,
                                          ClientTooltipPositioner positioner,
                                          CallbackInfoReturnable<Boolean> cir) {
        if (CompatState.isRendering()) {
            cir.setReturnValue(false);
            return;
        }
        savedFog.remove();
        rendered.set(false);
        roundedPanelDrawn.set(false);
        CompatState.setRendering(true);
    }

    /**
     * Capture pipeline: text components are the content layer.
     */
    @Redirect(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/inventory/tooltip/ClientTooltipComponent;renderText(Lnet/minecraft/client/gui/Font;IILorg/joml/Matrix4f;Lnet/minecraft/client/renderer/MultiBufferSource$BufferSource;)V"))
    private static void gateContentText(ClientTooltipComponent component, Font font,
                                        int x, int y, Matrix4f matrix, MultiBufferSource.BufferSource buffer) {
        if (!IsolateMode.isCaptureEnabled() || IsolateMode.drawContent()) {
            component.renderText(font, x, y, matrix, buffer);
        }
    }

    /**
     * Capture pipeline: generic image components (item icon, armor preview,
     * custom images) belong to the item layer, never to the text layer. The
     * header component is also the thing that draws the slot, so SLOT capture
     * lets that one through and relies on {@code MixinColorRectSlotIsolate} to
     * suppress the icons inside it.
     */
    @Redirect(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/inventory/tooltip/ClientTooltipComponent;renderImage(Lnet/minecraft/client/gui/Font;IILnet/minecraft/client/gui/GuiGraphics;)V"))
    private static void gateContentImage(ClientTooltipComponent component, Font font,
                                         int x, int y, GuiGraphics graphics) {
        if (!IsolateMode.isCaptureEnabled()
                || IsolateMode.drawItem()
                || (IsolateMode.drawSlot() && component instanceof HeaderComponent)) {
            component.renderImage(font, x, y, graphics);
        }
    }

    @Redirect(method = "render", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/gui/screens/inventory/tooltip/ClientTooltipPositioner;positionTooltip(IIIIII)Lorg/joml/Vector2ic;"))
    private static Vector2ic glidePositionTooltip(ClientTooltipPositioner positioner,
                                                  int screenWidth, int screenHeight,
                                                  int mouseX, int mouseY,
                                                  int tooltipWidth, int tooltipHeight) {
        Vector2ic target = positioner.positionTooltip(
                screenWidth, screenHeight, mouseX, mouseY, tooltipWidth, tooltipHeight);
        return TooltipTransition.animate(target.x(), target.y(), tooltipWidth, tooltipHeight);
    }

    /**
     * Applies the size transition (pop-in / resize) to the whole tooltip.
     *
     * <p>Injected right after obscure-tooltips pushes its outer frame pose, so
     * the scale lands in the base matrix and covers the ModernUI SDF background,
     * the frame, effects and every content component alike. obscure-tooltips pops
     * that same pose at the end of {@code render()}, so the transform is removed
     * automatically and the pose stack can never go unbalanced.
     *
     * <p>{@code PoseStack.pushPose} is remapped to the correct runtime name for
     * each loader (intermediary / SRG / official) at build time, so a single
     * target covers Fabric, Forge and NeoForge alike.
     */
    @Inject(method = "render", at = @At(value = "INVOKE",
            target = "Lcom/mojang/blaze3d/vertex/PoseStack;pushPose()V",
            ordinal = 0, shift = At.Shift.AFTER), require = 0)
    private static void scaleContentOnFramePose(GuiGraphics graphics, Font font,
                                                List<ClientTooltipComponent> components,
                                                int mouseX, int mouseY,
                                                ClientTooltipPositioner positioner,
                                                CallbackInfoReturnable<Boolean> cir) {
        applySizeTransition(graphics, mouseX, mouseY);
    }

    @Unique
    private static void applySizeTransition(GuiGraphics graphics, int mouseX, int mouseY) {
        float sx = TooltipTransition.getScaleX();
        float sy = TooltipTransition.getScaleY();
        if (sx == 1.0f && sy == 1.0f) {
            return;
        }
        graphics.pose().translate(mouseX, mouseY, 0.0f);
        graphics.pose().scale(sx, sy, 1.0f);
        graphics.pose().translate(-mouseX, -mouseY, 0.0f);
    }

    @Inject(method = "render", at = @At("RETURN"))
    private static void afterRender(GuiGraphics graphics, Font font,
                                    List<ClientTooltipComponent> components,
                                    int mouseX, int mouseY,
                                    ClientTooltipPositioner positioner,
                                    CallbackInfoReturnable<Boolean> cir) {
        // TooltipRenderer.render() has several early `return false` paths
        // (config disabled, empty component list, perform() declined). Those
        // never touched the panel/fog state, so they must not trigger the
        // expensive flush/depth/fog cleanup either.
        float[] fog = savedFog.get();
        if (!rendered.get() && fog == null && !CompatState.isInContentWindow()) {
            return;
        }

        // Buffered slot/icon geometry is only drawn at this flush. Epic styles disable
        // blend (RayGlow), so re-enable it here or the semi-transparent item_slot
        // texture would be flushed opaque white.
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
        graphics.flush();

        // Restore the vanilla default depth state. The SDF background leaves
        // depth written across the panel, and subsequent HUD/screen geometry
        // draws with the current GL state — GL_LESS strict comparison fails at
        // equal depth (GUI sprites sit at far-plane depth) and whole banners
        // vanish.
        RenderSystem.enableDepthTest();
        RenderSystem.depthFunc(515); // GL_LEQUAL — vanilla default

        // Close the guard first so the fog setters below are not cancelled.
        CompatState.closeContentWindow();
        if (fog != null) {
            RenderSystem.setShaderFogStart(fog[0]);
            RenderSystem.setShaderFogEnd(fog[1]);
            savedFog.remove();
        }
        rendered.remove();
    }

    @Redirect(method = "render", at = @At(value = "INVOKE",
            target = "Ldev/obscuria/tooltips/client/TooltipState;renderPanel(Lnet/minecraft/client/gui/GuiGraphics;Lorg/joml/Vector2ic;II)V"))
    private static void redirectRenderPanel(TooltipState state, GuiGraphics graphics, Vector2ic pos, int width, int height) {
        rendered.set(true);

        // capture pipeline: obscure's own panel chrome is the panel layer.
        // RIM capture intentionally draws no panel, but still needs the rounded
        // effect replacement, which is gated on the content window.
        if (!IsolateMode.drawPanel()) {
            if (IsolateMode.drawRim()) {
                CompatState.openContentWindow();
            }
            return;
        }

        if (!isModernUIAvailable()) {
            state.renderPanel(graphics, pos, width, height);
            return;
        }
        try {
            // Flush pending screen geometry BEFORE ModernUI's drawRoundedBackground
            // rewrites the model-view matrix. Without this, the whole screen's buffered
            // content is re-drawn with that matrix applied — shifted by the tooltip
            // center and lifted to z=400 — writing near depth across the entire screen
            // (Simulated's banners then fail the LEQUAL test and vanish entirely).
            graphics.flush();

            Matrix4f pose = graphics.pose().last().pose();

            if (!ModernUIBackgroundRenderer.drawRoundedBackground(
                    graphics, pose, (float) pos.x(), (float) pos.y(), width, height, state)) {
                // Reflection/ModernUI failure: keep obscure's own panel instead
                // of leaving the tooltip without any background.
                state.renderPanel(graphics, pos, width, height);
                return;
            }

            roundedPanelDrawn.set(true);

            // Flush SDF background and reset render state.
            graphics.flush();
            RenderSystem.disableDepthTest();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.depthFunc(519); // GL_ALWAYS
            // Push fog out BEFORE any content is buffered (GUI text is drawn with
            // ModernUI's fogged glyph shaders), then freeze fog via MixinRenderSystem:
            // any mid-loop flush triggered by custom tooltip components draws
            // buffered glyphs with clean fog. Save the previous values so afterRender
            // can put the exact state back.
            if (savedFog.get() == null) {
                savedFog.set(new float[]{
                        RenderSystem.getShaderFogStart(),
                        RenderSystem.getShaderFogEnd()
                });
            }
            RenderSystem.setShaderFogStart(10000.0F);
            RenderSystem.setShaderFogEnd(20000.0F);
            CompatState.openContentWindow();
        } catch (Exception e) {
            float[] fog = savedFog.get();
            if (fog != null) {
                RenderSystem.setShaderFogStart(fog[0]);
                RenderSystem.setShaderFogEnd(fog[1]);
                savedFog.remove();
            }
            CompatState.closeContentWindow();
            state.renderPanel(graphics, pos, width, height);
        }
    }

    @Redirect(method = "render", at = @At(value = "INVOKE",
            target = "Ldev/obscuria/tooltips/client/TooltipState;renderFrame(Lnet/minecraft/client/gui/GuiGraphics;Lorg/joml/Vector2ic;II)V"))
    private static void redirectRenderFrame(TooltipState state, GuiGraphics graphics, Vector2ic pos, int width, int height) {
        // capture pipeline: obscure's own panel chrome is the panel layer
        if (IsolateMode.isCaptureEnabled() && !IsolateMode.drawPanel()) {
            return;
        }

        // Only skip obscure's frame when the SDF panel actually replaced it.
        // If ModernUI is absent or its reflection failed, the fallback panel has
        // no border of its own and must keep obscure's frame.
        if (!isModernUIAvailable() || !roundedPanelDrawn.get()) {
            state.renderFrame(graphics, pos, width, height);
        }
    }
}
