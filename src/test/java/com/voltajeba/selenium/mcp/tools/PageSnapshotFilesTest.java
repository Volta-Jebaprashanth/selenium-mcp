package com.voltajeba.selenium.mcp.tools;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PageSnapshotFilesTest {

    @TempDir
    Path temp;

    @Test
    void savesToANewFileInAGitignoredDirectoryAndReturnsOnlyItsPath() throws Exception {
        Path dir = temp.resolve("out");
        PageSnapshotFiles files = new PageSnapshotFiles("file", dir.toString());

        String result = files.save(PageSnapshotFiles.Kind.PAGE_ELEMENTS,
                "{\"tag\":\"body\",\"children\":[{\"tag\":\"input\",\"id\":\"user\"}]}", "\"Login\" (http://app/login)");

        assertEquals("*", Files.readAllLines(dir.resolve(".gitignore")).get(1));
        List<Path> saved;
        try (Stream<Path> list = Files.list(dir)) {
            saved = list.filter(p -> p.getFileName().toString().startsWith("page-elements-")).toList();
        }
        assertEquals(1, saved.size());
        assertTrue(saved.get(0).toString().endsWith(".json"));
        assertTrue(result.contains(saved.get(0).toString()), result);
        assertTrue(result.contains("\"Login\" (http://app/login)"), result);
        assertFalse(result.contains("\"user\""), "the content must not be in the tool result: " + result);
        // Pretty-printed, so a grep for the id hits a line of its own.
        assertTrue(Files.readAllLines(saved.get(0)).stream().anyMatch(l -> l.strip().equals("\"id\" : \"user\"")));
    }

    @Test
    void snapshotsInTheSameMillisecondGetDifferentFiles() throws Exception {
        PageSnapshotFiles files = new PageSnapshotFiles("file", temp.toString());
        for (int i = 0; i < 5; i++) {
            files.save(PageSnapshotFiles.Kind.PAGE_SOURCE, "<html></html>", null);
        }
        try (Stream<Path> list = Files.list(temp)) {
            assertEquals(5, list.filter(p -> p.toString().endsWith(".html")).count());
        }
    }

    @Test
    void codeGoesToAFileNamedAfterItsClassThatEachSaveOverwrites() throws Exception {
        PageSnapshotFiles files = new PageSnapshotFiles("file", temp.toString());

        files.saveCode(PageSnapshotFiles.Kind.WAITS_HELPER, "class Old {}");
        String result = files.saveCode(PageSnapshotFiles.Kind.WAITS_HELPER, "public final class Waits {}");

        assertEquals("Waits helper class saved to " + temp.resolve("Waits.java") + " (27 characters, 1 lines).", result);
        assertEquals("public final class Waits {}", Files.readString(temp.resolve("Waits.java")));
    }

    @Test
    void smallFilteredResultsAreReturnedAsIs() {
        PageSnapshotFiles files = new PageSnapshotFiles("file", temp.toString(), 100);
        String small = "{\"totalMatches\":1,\"returnedMatches\":1,\"truncated\":false,\"matches\":[]}";
        assertEquals(small, files.deliverIfLarge(PageSnapshotFiles.Kind.MATCHING_ELEMENTS, small, null, "narrow"));
    }

    @Test
    void largeFilteredResultsGoToAFileWithTheirCounts() throws Exception {
        PageSnapshotFiles files = new PageSnapshotFiles("file", temp.toString(), 100);
        String large = "{\"totalMatches\":80,\"returnedMatches\":50,\"truncated\":true,\"matches\":[{\"tag\":\"input\","
                + "\"id\":\"" + "x".repeat(200) + "\"}]}";

        String result = files.deliverIfLarge(PageSnapshotFiles.Kind.MATCHING_ELEMENTS, large, null, "Narrow it.");

        assertTrue(result.contains("(totalMatches: 80, returnedMatches: 50, truncated: true)"), result);
        assertTrue(result.contains("Saved to " + temp) && result.endsWith("Narrow it."), result);
        assertFalse(result.contains("xxxx"), result);
        try (Stream<Path> list = Files.list(temp)) {
            assertEquals(1, list.filter(p -> p.getFileName().toString().startsWith("matching-elements-")).count());
        }
    }

    @Test
    void inlineModeNeverSpillsFilteredResults() {
        String large = "x".repeat(500);
        assertEquals(large, new PageSnapshotFiles("inline", temp.toString(), 100)
                .deliverIfLarge(PageSnapshotFiles.Kind.MATCHING_ELEMENTS, large, null, ""));
    }

    @Test
    void htmlGetsOneTagPerLine() {
        assertEquals("<html>\n<body>\n<p>hi</p>\n</body>\n</html>",
                PageSnapshotFiles.format(PageSnapshotFiles.Kind.PAGE_SOURCE, "<html><body>  <p>hi</p></body>\n</html>"));
    }

    @Test
    void anOutlineIsWrittenAsIs() {
        String outline = "form#search:\n  button \"Next > <b>\" By.id(\"next\")";
        assertEquals(outline, PageSnapshotFiles.format(PageSnapshotFiles.Kind.PAGE_OUTLINE, outline));
    }

    @Test
    void jsonThatDoesNotParseIsWrittenAsIs() {
        assertEquals("not json", PageSnapshotFiles.format(PageSnapshotFiles.Kind.PAGE_SCRIPTS, "not json"));
    }

    @Test
    void inlineModeReturnsTheContent() {
        assertTrue(new PageSnapshotFiles("inline", "").inline());
        assertFalse(new PageSnapshotFiles("FILE", "").inline());
        assertThrows(IllegalArgumentException.class, () -> new PageSnapshotFiles("disk", ""));
    }
}
