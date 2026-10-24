package dev.waterfrog.modernobscurecompat.compat;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.obscuria.tooltips.client.TooltipState;
import dev.waterfrog.modernobscurecompat.capture.IsolateMode;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Renders ModernUI-style rounded SDF tooltip backgrounds.
 *
 * <p>All ModernUI access goes through reflection so this mod has no compile-time
 * dependency on it. ModernUI owns the shader uniforms, the colour cycling and
 * the corner radius; this class only calls its private
 * {@code drawRoundedBackground} with the compat's pose and disables the drop
 * shadow for that single draw.
 */
public final class ModernUIBackgroundRenderer {

    private static final Logger LOGGER = LoggerFactory.getLogger("ModernObscureCompat");

    private ModernUIBackgroundRenderer() {
    }

    private static boolean reflectionAttempted;
    private static boolean reflectionReady;
    private static boolean drawFailureLogged;

    private static Class<?> tooltipRendererClass;
    private static Class<?> uiManagerClass;

    private static Field shadowRadiusField;
    private static Field shadowAlphaField;
    private static Field borderColorCycleField;
    private static Field currTimeMillisField;
    private static Field tooltipRendererField;
    private static Field modelViewStackCurrentField;

    private static Method uiManagerGetInstanceMethod;
    private static Method drawRoundedBgMethod;
    private static Method computeWorkingColorMethod;
    private static Method updateBorderColorMethod;

    private static void initReflection() {
        if (reflectionAttempted) {
            return;
        }
        reflectionAttempted = true;
        try {
            tooltipRendererClass = Class.forName("icyllis.modernui.mc.TooltipRenderer");
        } catch (ClassNotFoundException absent) {
            // ModernUI is optional; the caller falls back to obscure's panel.
            return;
        }
        try {
            uiManagerClass = Class.forName("icyllis.modernui.mc.UIManager");

            // ModernUI's own TooltipRenderer reads these statics from
            // drawRoundedBackground(); we only toggle the shadow for our draw and
            // call computeWorkingColor()/updateBorderColor() first.
            shadowRadiusField = tooltipRendererClass.getDeclaredField("sShadowRadius");
            shadowAlphaField = tooltipRendererClass.getDeclaredField("sShadowAlpha");
            borderColorCycleField = tooltipRendererClass.getDeclaredField("sBorderColorCycle");
            currTimeMillisField = tooltipRendererClass.getDeclaredField("mCurrTimeMillis");
            currTimeMillisField.setAccessible(true);

            tooltipRendererField = uiManagerClass.getDeclaredField("mTooltipRenderer");
            tooltipRendererField.setAccessible(true);
            uiManagerGetInstanceMethod = uiManagerClass.getDeclaredMethod("getInstance");

            drawRoundedBgMethod = tooltipRendererClass.getDeclaredMethod(
                    "drawRoundedBackground",
                    GuiGraphics.class,
                    Matrix4f.class,
                    float.class, float.class, int.class, int.class,
                    boolean.class, int.class);
            drawRoundedBgMethod.setAccessible(true);

            computeWorkingColorMethod = tooltipRendererClass.getDeclaredMethod(
                    "computeWorkingColor", ItemStack.class);
            computeWorkingColorMethod.setAccessible(true);

            updateBorderColorMethod = tooltipRendererClass.getDeclaredMethod("updateBorderColor");
            updateBorderColorMethod.setAccessible(true);

            // For saving/restoring ModelViewStack depth. JOML 1.10.5/1.10.8
            // (the versions used by 1.21.1) name the depth field "curr";
            // "current" is kept as a fallback for other JOML builds.
            try {
                modelViewStackCurrentField = Matrix4fStack.class.getDeclaredField("curr");
            } catch (NoSuchFieldException missingCurr) {
                modelViewStackCurrentField = Matrix4fStack.class.getDeclaredField("current");
            }
            modelViewStackCurrentField.setAccessible(true);

            reflectionReady = true;
        } catch (Throwable t) {
            LOGGER.error("[ModernObscure] ModernUI tooltip internals unavailable; "
                    + "falling back to obscure-tooltips' own panel", t);
        }
    }

    /**
     * Draws ModernUI's rounded panel.
     *
     * @return {@code true} when the panel was actually drawn; {@code false} when
     *         ModernUI is absent/incompatible or anything threw, in which case
     *         the caller must fall back to {@link TooltipState#renderPanel}.
     */
    public static boolean drawRoundedBackground(
            GuiGraphics graphics, Matrix4f pose,
            float x, float y, int contentWidth, int contentHeight,
            TooltipState state) {
        // capture pipeline: draw this layer only when it is selected
        if (!IsolateMode.drawPanel()) {
            return false;
        }

        initReflection();
        if (!reflectionReady) {
            return false;
        }

        try {
            Object uiManager = uiManagerGetInstanceMethod.invoke(null);
            if (uiManager == null) {
                return false;
            }
            Object tooltipRenderer = tooltipRendererField.get(uiManager);
            if (tooltipRenderer == null) {
                return false;
            }

            computeWorkingColorMethod.invoke(tooltipRenderer, state.stack);
            // ModernUI's own handler updates the animation clock before drawing.
            // The compat bypasses that handler, and drawRoundedBackground() /
            // updateBorderColor() both read this field; without the update the
            // spectrum cycle freezes at the last frame ModernUI itself rendered.
            currTimeMillisField.setLong(tooltipRenderer, System.currentTimeMillis());
            if (borderColorCycleField.getInt(null) > 0) {
                updateBorderColorMethod.invoke(tooltipRenderer);
            }

            Matrix4fStack modelViewStack = RenderSystem.getModelViewStack();
            int originalDepth = modelViewStackCurrentField.getInt(modelViewStack);

            float oldShadowRadius = shadowRadiusField.getFloat(null);
            float oldShadowAlpha = shadowAlphaField.getFloat(null);
            try {
                // ModernUI inflates the shadow quad by shadowRadius * 1.2, which
                // writes depth across a rectangle larger than the tooltip and makes
                // later HUD geometry fail the depth test. Disable it for this one
                // draw only; drawRoundedBackground() reads the statics itself.
                shadowRadiusField.setFloat(null, 0.0F);
                shadowAlphaField.setFloat(null, 0.0F);
                drawRoundedBgMethod.invoke(tooltipRenderer,
                        graphics, pose, x, y, contentWidth, contentHeight, false, 0);
            } finally {
                shadowRadiusField.setFloat(null, oldShadowRadius);
                shadowAlphaField.setFloat(null, oldShadowAlpha);

                // If ModernUI threw mid-push, pop the matrices it left behind;
                // otherwise the "max stack size of 16" crash returns.
                int diff = modelViewStackCurrentField.getInt(modelViewStack) - originalDepth;
                if (diff > 0) {
                    for (int i = 0; i < diff; i++) {
                        modelViewStack.popMatrix();
                    }
                    RenderSystem.applyModelViewMatrix();
                }
            }
            return true;
        } catch (Throwable t) {
            if (!drawFailureLogged) {
                drawFailureLogged = true;
                LOGGER.error("[ModernObscure] ModernUI rounded background failed; "
                        + "falling back to the original panel", t);
            }
            return false;
        }
    }
}
