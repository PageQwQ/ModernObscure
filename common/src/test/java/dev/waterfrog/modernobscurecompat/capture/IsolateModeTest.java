package dev.waterfrog.modernobscurecompat.capture;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Parser tests for the capture-rig switch. The class deliberately has no
 * Minecraft dependency, so it runs on a plain JVM.
 */
class IsolateModeTest {

    @TempDir
    Path dir;

    @BeforeAll
    static void enableCapture() {
        // Must be set before IsolateMode is first loaded: ENABLED is a static
        // final read of the system property.
        System.setProperty("modernobscure.capture", "true");
        IsolateMode.resetForTests();
    }

    @BeforeEach
    void reset() {
        System.setProperty("mocap.isolate", dir.resolve("isolate.txt").toString());
        IsolateMode.resetForTests();
    }

    @AfterAll
    static void clearProperties() {
        System.clearProperty("modernobscure.capture");
        System.clearProperty("mocap.isolate");
    }

    @Test
    void readsModeAndTransition() throws Exception {
        write("mode=rim\ntransition=0\n");

        assertEquals(IsolateMode.Mode.RIM, IsolateMode.mode());
        assertFalse(IsolateMode.transitionEnabled());
        assertTrue(IsolateMode.drawRim());
        assertFalse(IsolateMode.drawPanel());
        assertFalse(IsolateMode.drawContent());
    }

    @Test
    void unknownModeFallsBackToAll() throws Exception {
        write("mode=not-a-mode\n");

        assertEquals(IsolateMode.Mode.ALL, IsolateMode.mode());
        assertTrue(IsolateMode.drawPanel());
        assertTrue(IsolateMode.drawContent());
        assertTrue(IsolateMode.transitionEnabled());
    }

    @Test
    void missingFileMeansAll() {
        System.setProperty("mocap.isolate", dir.resolve("missing.txt").toString());
        IsolateMode.resetForTests();

        assertEquals(IsolateMode.Mode.ALL, IsolateMode.mode());
        assertTrue(IsolateMode.transitionEnabled());
    }

    private void write(String contents) throws Exception {
        Path file = Path.of(System.getProperty("mocap.isolate"));
        Files.writeString(file, contents);
        // Force a distinct mtime even on file systems with coarse timestamps.
        Files.setLastModifiedTime(file, FileTime.fromMillis(System.currentTimeMillis() + 1000L));
    }
}
