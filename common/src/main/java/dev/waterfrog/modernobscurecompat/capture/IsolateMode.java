package dev.waterfrog.modernobscurecompat.capture;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Per-layer capture switch for the promo-video asset pipeline.
 *
 * <p>Acquiring separated assets (panel / slot / item / content / rim / rays / particles) is impossible
 * from a normal screenshot, because obscure always draws the whole tooltip at once.  This switch lets a
 * single element be drawn on its own, on a transparent background, so the existing capture rig can grab
 * a clean sequence per layer.
 *
 * <p>The state comes from a tiny <b>key=value text file</b> - {@code <workdir>/capture/isolate.txt} or the
 * path in the {@code mocap.isolate} system property - re-read at most once per frame.  Anything missing,
 * unreadable or unknown means {@link Mode#ALL}: the shipped behaviour is untouched by default, and a bad
 * file can never break a player's game.
 *
 * <pre>
 * mode=item
 * transition=0
 * </pre>
 *
 * <p>Client-only by convention: the renderers that consult it only run on the client.
 */
public final class IsolateMode {

    public enum Mode {
        /** Draw everything: the normal, shipped behaviour. */
        ALL,
        /** Only ModernUI's rounded SDF background. */
        PANEL,
        /** Only the slot frame. */
        SLOT,
        /** Only the item icon and its own animation (obscure's entrance / flip / glint). */
        ITEM,
        /** Only the text components (name, rarity, attribute lines, ...). */
        CONTENT,
        /** Only the rarity halo (rim_light / shimmer). */
        RIM,
        /** Only the radiating light (ray_glow). */
        RAYS,
        /** Only the particles (icon_particles / inward particles). */
        PARTICLES;

        public boolean drawsAll() {
            return this == ALL;
        }
    }

    /**
     * The capture rig is a development tool, not a gameplay feature. Unless the
     * JVM is started with {@code -Dmodernobscure.capture=true}, every predicate
     * stays in {@link Mode#ALL} and no file is ever touched.
     */
    private static final boolean ENABLED = Boolean.getBoolean("modernobscure.capture");

    private static final long RECHECK_MS = 8L;      // at most one stat per 8 ms

    private static Mode mode = Mode.ALL;
    private static boolean transition = true;
    private static long lastCheck = 0L;
    private static long lastStamp = Long.MIN_VALUE;
    private static Path source = null;

    private IsolateMode() {
    }

    private static Path resolveSource() {
        if (source != null) {
            return source;
        }
        String prop = System.getProperty("mocap.isolate");
        if (prop != null && !prop.isBlank()) {
            source = Path.of(prop);
        } else {
            source = Path.of(System.getProperty("user.dir", "."), "capture", "isolate.txt");
        }
        return source;
    }

    private static void refresh() {
        if (!ENABLED) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastCheck < RECHECK_MS) {
            return;
        }
        lastCheck = now;
        try {
            Path p = resolveSource();
            if (!Files.isRegularFile(p)) {
                mode = Mode.ALL;
                transition = true;
                return;
            }
            long stamp = Files.getLastModifiedTime(p).toMillis();
            if (stamp == lastStamp) {
                return;                                  // unchanged since last read
            }
            lastStamp = stamp;
            Mode m = Mode.ALL;
            boolean tr = true;
            for (String raw : Files.readAllLines(p, StandardCharsets.UTF_8)) {
                String line = raw.trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                int eq = line.indexOf('=');
                if (eq <= 0) {
                    continue;
                }
                String key = line.substring(0, eq).trim().toLowerCase(Locale.ROOT);
                String val = line.substring(eq + 1).trim().toLowerCase(Locale.ROOT);
                if (key.equals("mode")) {
                    try {
                        m = Mode.valueOf(val.toUpperCase(Locale.ROOT));
                    } catch (IllegalArgumentException e) {
                        m = Mode.ALL;                    // unknown mode: fail safe
                    }
                } else if (key.equals("transition")) {
                    tr = !(val.equals("0") || val.equals("false") || val.equals("off"));
                }
            }
            mode = m;
            transition = tr;
        } catch (IOException | RuntimeException e) {
            mode = Mode.ALL;                             // never break a frame over this
            transition = true;
        }
    }

    /** True only when the JVM was started for the capture rig. */
    public static boolean isCaptureEnabled() {
        return ENABLED;
    }

    /** The layer selected for this frame. */
    public static Mode mode() {
        if (!ENABLED) {
            return Mode.ALL;
        }
        refresh();
        return mode;
    }

    /** True when compat's smooth size transition should run (off while capturing layers). */
    public static boolean transitionEnabled() {
        if (!ENABLED) {
            return true;
        }
        refresh();
        return transition;
    }

    /** Test hook: reset the cached file state between test cases. */
    static void resetForTests() {
        mode = Mode.ALL;
        transition = true;
        lastCheck = 0L;
        lastStamp = Long.MIN_VALUE;
        source = null;
    }

    // ---- per-layer predicates: every one is true in ALL mode -----------------

    public static boolean drawPanel() {
        Mode m = mode();
        return m.drawsAll() || m == Mode.PANEL;
    }

    public static boolean drawSlot() {
        Mode m = mode();
        return m.drawsAll() || m == Mode.SLOT;
    }

    public static boolean drawItem() {
        Mode m = mode();
        return m.drawsAll() || m == Mode.ITEM;
    }

    public static boolean drawContent() {
        Mode m = mode();
        return m.drawsAll() || m == Mode.CONTENT;
    }

    public static boolean drawRim() {
        Mode m = mode();
        return m.drawsAll() || m == Mode.RIM;
    }

    public static boolean drawRays() {
        Mode m = mode();
        return m.drawsAll() || m == Mode.RAYS;
    }

    public static boolean drawParticles() {
        Mode m = mode();
        return m.drawsAll() || m == Mode.PARTICLES;
    }

}
