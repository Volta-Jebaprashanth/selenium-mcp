package com.voltajeba.selenium.mcp.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltajeba.selenium.mcp.webdriver.NetworkMonitor;
import com.voltajeba.selenium.mcp.webdriver.Tools;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NetworkLogFilesTest {

    @TempDir
    Path temp;

    private NetworkLogFiles logs(long limitBytes, long partBytes) {
        return new NetworkLogFiles(new PageSnapshotFiles("file", temp.toString()), true, false, true,
                limitBytes, partBytes);
    }

    @Test
    void eachRequestIsOneJsonLineWithTheShortFieldsFirst() throws IOException {
        NetworkLogFiles.SessionLog log = logs(1_000_000, 1_000_000).openLog("default");
        Path file = log.current();
        assertFalse(Files.exists(file), "no file until the first request");

        log.accept(entry(1, "https://app.example/api/orders", "{\"id\":7}"));
        log.accept(entry(2, "https://app.example/api/me", ""));
        log.close();

        List<String> lines = Files.readAllLines(file);
        assertEquals(2, lines.size());
        assertTrue(lines.get(0).startsWith("{\"id\":1,\"timestamp\":"), lines.get(0));
        JsonNode first = new ObjectMapper().readTree(lines.get(0));
        assertEquals(4, first.get("step").asInt());
        assertEquals("click By.id: buy", first.get("action").asText());
        assertEquals("{\"id\":7}", first.get("responseBody").asText());
        assertTrue(file.getFileName().toString().matches("\\d{8}-\\d{6}-\\d{3}_default\\.001\\.jsonl"),
                file.getFileName().toString());
        assertEquals(temp.resolve(NetworkLogFiles.SUBDIR), file.getParent());
    }

    @Test
    void aFullPartMovesOnToTheNext() throws IOException {
        NetworkLogFiles.SessionLog log = logs(1_000_000, 1_000).openLog("s1");

        for (int i = 1; i <= 3; i++) {
            log.accept(entry(i, "https://app.example/" + i, "x".repeat(500)));
        }
        log.close();

        assertEquals(List.of("s1.001.jsonl", "s1.002.jsonl", "s1.003.jsonl"), logNames().stream()
                .map(name -> name.substring(name.indexOf('_') + 1)).toList());
    }

    @Test
    void overTheLimitTheOldestPartsGoFirstButNeverTheOneBeingWritten() throws IOException {
        Path dir = Files.createDirectories(temp.resolve(NetworkLogFiles.SUBDIR));
        Files.writeString(dir.resolve("20200101-000000-000_old.001.jsonl"), "x".repeat(2_000));
        Files.writeString(dir.resolve("20200102-000000-000_old.001.jsonl"), "x".repeat(2_000));
        Files.writeString(dir.resolve("notes.txt"), "x".repeat(10_000));

        NetworkLogFiles logs = logs(3_000, 1_000);
        NetworkLogFiles.SessionLog log = logs.openLog("now");

        assertEquals(List.of("20200102-000000-000_old.001.jsonl"), logNames(), "the oldest log was deleted");
        assertTrue(Files.exists(dir.resolve("notes.txt")), "only network logs are counted and deleted");

        for (int i = 1; i <= 10; i++) {
            log.accept(entry(i, "https://app.example/" + i, "x".repeat(800)));
        }

        List<String> names = logNames();
        assertTrue(names.contains(log.current().getFileName().toString()), names.toString());
        assertFalse(names.contains("20200102-000000-000_old.001.jsonl"), names.toString());
        assertFalse(names.stream().anyMatch(n -> n.endsWith("_now.001.jsonl")), "the session's own old parts go too");
        long total = names.stream().mapToLong(n -> size(dir.resolve(n))).sum();
        assertTrue(total <= 3_000 + 1_000, "within the limit, plus at most the part being written: " + total);
    }

    @Test
    void debugBrowsersAreCapturedButConnectedOnesOnlyWhenAsked() {
        Tools attached = mock(Tools.class);
        when(attached.isAttached()).thenReturn(true);
        when(attached.isNetworkCaptureSupported()).thenReturn(true);

        String connected = logs(1_000_000, 1_000).onSessionOpened("mine", attached);
        String debug = logs(1_000_000, 1_000).onDebugBrowserOpened("debug", attached);
        String allowed = new NetworkLogFiles(new PageSnapshotFiles("file", temp.toString()), true, true, true,
                1_000_000, 1_000).onSessionOpened("mine", attached);
        String off = new NetworkLogFiles(new PageSnapshotFiles("file", temp.toString()), false, true, true,
                1_000_000, 1_000).onDebugBrowserOpened("debug", attached);

        assertTrue(connected.contains("Network capture is off for an attached browser"), connected);
        assertTrue(debug.contains("Network capture is on: requests are logged to " + temp), debug);
        assertTrue(debug.contains("_debug.001.jsonl"), debug);
        assertTrue(allowed.contains("Network capture is on"), allowed);
        assertEquals("", off);
        verify(attached, times(2)).startNetworkLog(any(), eq(true));
    }

    @Test
    void settingsAreChecked() {
        assertTrue(NetworkLogFiles.onOff("on"));
        assertFalse(NetworkLogFiles.onOff("OFF"));
        assertThrows(IllegalArgumentException.class, () -> NetworkLogFiles.onOff("sometimes"));
        assertEquals(500L * 1024 * 1024, NetworkLogFiles.parseLimit("500MB"));
        assertEquals(2L * 1024 * 1024 * 1024, NetworkLogFiles.parseLimit("2gb"));
        assertThrows(IllegalArgumentException.class, () -> NetworkLogFiles.parseLimit("lots"));
        assertThrows(IllegalArgumentException.class, () -> NetworkLogFiles.parseLimit("0MB"));
    }

    private List<String> logNames() throws IOException {
        try (Stream<Path> files = Files.list(temp.resolve(NetworkLogFiles.SUBDIR))) {
            return files.map(p -> p.getFileName().toString()).filter(n -> n.endsWith(".jsonl")).sorted().toList();
        }
    }

    private static long size(Path file) {
        try {
            return Files.size(file);
        } catch (IOException e) {
            return 0;
        }
    }

    private static NetworkMonitor.NetworkEntry entry(long id, String url, String body) {
        return new NetworkMonitor.NetworkEntry(id, Instant.parse("2026-12-16T10:00:00Z"), 4, "click By.id: buy", null,
                "GET", url, Map.of("Accept", "*/*"), "", 200, Map.of(), body, 12, false);
    }
}
