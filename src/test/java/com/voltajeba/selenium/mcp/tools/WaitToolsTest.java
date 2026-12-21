package com.voltajeba.selenium.mcp.tools;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WaitToolsTest {

    @TempDir
    Path temp;

    private final BrowserSessions sessions = new BrowserSessions(5);

    @Test
    void aWaitSaysHowLongItTookAndSuggestsATimeout() {
        assertEquals(" (waited 3.2s). In the test, a timeout of 10s leaves headroom. Time before this call, such as the "
                + "previous step's own wait, isn't counted: add it if the test won't wait there.",
                WaitTools.waitedNote(Duration.ofMillis(3200)));
    }

    @Test
    void aWaitMetOnTheFirstCheckDoesNotReadAsNotNeeded() {
        String note = WaitTools.waitedNote(Duration.ofMillis(40));

        assertTrue(note.startsWith(" (waited 40ms, met on the first check). Keep the wait in the test if"), note);
        assertFalse(note.contains("headroom"), note);
    }

    @Test
    void theSuggestedTimeoutIsTwiceTheWaitRoundedUpAndAtLeastTheDefault() {
        assertEquals(10, WaitTools.suggestedTimeoutSeconds(Duration.ofMillis(500)));
        assertEquals(10, WaitTools.suggestedTimeoutSeconds(Duration.ofSeconds(5)));
        assertEquals(15, WaitTools.suggestedTimeoutSeconds(Duration.ofMillis(5001)));
        assertEquals(60, WaitTools.suggestedTimeoutSeconds(Duration.ofSeconds(29)));
    }

    @Test
    void theHelperClassGoesToWaitsJavaAndTheRestStaysInline() throws Exception {
        String result = new WaitTools(sessions, new PageSnapshotFiles("file", temp.toString())).getWaitCodeSnippets();

        Path file = temp.resolve("Waits.java");
        String saved = Files.readString(file);
        assertTrue(saved.startsWith(WaitTools.HELPER_HEADER), saved);
        assertTrue(saved.contains("public final class Waits {"), saved);
        assertTrue(result.contains("Waits helper class saved to " + file + " ("), result);
        assertTrue(result.contains("keep the file name Waits.java"), result);
        assertFalse(result.contains("public final class Waits"), "the class must not be in the result: " + result);
        // the usage rules and setup lines are short and read once, so they stay in the result
        assertTrue(result.contains("Using these waits without making tests flaky:"), result);
        assertTrue(result.contains("Setup, right after creating the driver:\n```java\n"), result);
    }

    @Test
    void everyCallRewritesTheSameFile() throws Exception {
        WaitTools tools = new WaitTools(sessions, new PageSnapshotFiles("file", temp.toString()));
        tools.getWaitCodeSnippets();
        Files.writeString(temp.resolve("Waits.java"), "stale");

        tools.getWaitCodeSnippets();

        assertTrue(Files.readString(temp.resolve("Waits.java")).contains("public final class Waits {"));
        try (Stream<Path> list = Files.list(temp)) {
            assertEquals(1, list.filter(p -> p.toString().endsWith(".java")).count());
        }
    }

    @Test
    void theSavedFileCompilesAsItIs() throws Exception {
        new WaitTools(sessions, new PageSnapshotFiles("file", temp.toString())).getWaitCodeSnippets();

        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        int status = compiler.run(null, null, null, "-classpath", System.getProperty("java.class.path"),
                "-d", temp.resolve("classes").toString(), temp.resolve("Waits.java").toString());
        assertEquals(0, status, "the saved Waits.java did not compile");
    }

    @Test
    void inlineModeReturnsTheHelperClassInTheResult() throws Exception {
        String result = new WaitTools(sessions, new PageSnapshotFiles("inline", temp.toString())).getWaitCodeSnippets();

        assertTrue(result.contains("Helper class (add your package line):\n```java\n"), result);
        assertTrue(result.contains("public final class Waits {"), result);
        try (Stream<Path> list = Files.list(temp)) {
            assertEquals(0, list.count());
        }
    }

    @Test
    void aFolderThatCannotBeWrittenStillGetsTheHelperInline() throws Exception {
        Path notADirectory = Files.writeString(temp.resolve("taken"), "a file, not a folder");

        String result = new WaitTools(sessions, new PageSnapshotFiles("file", notADirectory.toString()))
                .getWaitCodeSnippets();

        assertTrue(result.contains("public final class Waits {"), result);
        assertFalse(result.contains("saved to"), result);
    }
}
