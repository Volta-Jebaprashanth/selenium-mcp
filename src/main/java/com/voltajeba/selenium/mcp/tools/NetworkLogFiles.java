package com.voltajeba.selenium.mcp.tools;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.voltajeba.selenium.mcp.webdriver.NetworkMonitor;
import com.voltajeba.selenium.mcp.webdriver.Tools;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Network capture that starts with every browser session and writes each request to a log file, so an
 * agent can search the whole session's traffic with its file tools instead of pulling it into the chat.
 * <p>
 * Each session gets {@code <output-dir>/network/<started>_<session>.001.jsonl}: one JSON object per line,
 * short fields (id, step, action, method, url, status) first and bodies last. A log is split into parts of
 * at most {@link #partBytes} bytes, and the logs are kept after the browser closes, until all of them
 * together go over {@code --selenium.mcp.network-log-limit} (default 500MB): then the oldest parts are
 * deleted first, never the one being written.
 * <p>
 * {@code --selenium.mcp.network-capture=off} leaves capture to {@code startNetworkCapture}. Browsers reached
 * with {@code connectToBrowser} aren't captured automatically, since they may be someone's own browser, unless
 * {@code --selenium.mcp.network-capture-attached=true}; {@code launchDebugBrowser}'s debug browsers are.
 * Disconnecting removes the interceptor, so a debug browser left running isn't slowed by it afterwards.
 * Credential headers are masked unless
 * {@code --selenium.mcp.network-log-mask-secrets=false}.
 */
@Component
public class NetworkLogFiles {

    private static final Logger log = LoggerFactory.getLogger(NetworkLogFiles.class);

    static final String SUBDIR = "network";
    static final long MAX_PART_BYTES = 50L * 1024 * 1024;
    static final long DEFAULT_LIMIT_BYTES = 500L * 1024 * 1024;
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");
    private static final ObjectMapper JSON = new ObjectMapper();

    private final PageSnapshotFiles snapshots;
    private final boolean automatic;
    private final boolean captureAttached;
    private final boolean maskSecrets;
    private final long limitBytes;
    private final long partBytes;
    private final List<SessionLog> open = new ArrayList<>();

    @Autowired
    public NetworkLogFiles(PageSnapshotFiles snapshots,
                           @Value("${selenium.mcp.network-capture:on}") String capture,
                           @Value("${selenium.mcp.network-capture-attached:false}") boolean captureAttached,
                           @Value("${selenium.mcp.network-log-mask-secrets:true}") boolean maskSecrets,
                           @Value("${selenium.mcp.network-log-limit:500MB}") String limit) {
        this(snapshots, onOff(capture), captureAttached, maskSecrets, parseLimit(limit));
    }

    NetworkLogFiles(PageSnapshotFiles snapshots, boolean automatic, boolean captureAttached, boolean maskSecrets,
                    long limitBytes) {
        this(snapshots, automatic, captureAttached, maskSecrets, limitBytes,
                Math.max(1, Math.min(MAX_PART_BYTES, limitBytes / 4)));
    }

    NetworkLogFiles(PageSnapshotFiles snapshots, boolean automatic, boolean captureAttached, boolean maskSecrets,
                    long limitBytes, long partBytes) {
        this.snapshots = snapshots;
        this.automatic = automatic;
        this.captureAttached = captureAttached;
        this.maskSecrets = maskSecrets;
        this.limitBytes = limitBytes;
        this.partBytes = partBytes;
    }

    /**
     * Starts capture for a session that has just opened, as the settings say. Never throws: a browser
     * that can't be captured still opens.
     *
     * @return a sentence for the open result: where the log goes, or why there is none; may be empty
     */
    public String onSessionOpened(String session, Tools tools) {
        return onSessionOpened(session, tools, false);
    }

    /**
     * Like {@link #onSessionOpened(String, Tools)}, for a debug browser opened with {@code launchDebugBrowser}:
     * captured like a launched one, although it is attached over its debugging port.
     */
    public String onDebugBrowserOpened(String session, Tools tools) {
        return onSessionOpened(session, tools, true);
    }

    private String onSessionOpened(String session, Tools tools, boolean debugBrowser) {
        if (!automatic) {
            return "";
        }
        if (tools.isAttached() && !debugBrowser && !captureAttached) {
            return " Network capture is off for an attached browser; startNetworkCapture turns it on.";
        }
        if (!tools.isNetworkCaptureSupported()) {
            return " Network capture needs Chrome or Edge, so this " + tools.getBrowserName() + " session is not captured.";
        }
        try {
            return " Network capture is on: requests are logged to " + start(session, tools, null)
                    + " (one JSON object per line, tagged with the step before it; search it, or call getNetworkLog).";
        } catch (IOException | RuntimeException e) {
            log.warn("Could not start network capture for session {}", session, e);
            return " Network capture is unavailable: " + ErrorMessages.of(e);
        }
    }

    /**
     * Starts capture with a log file if the session has none yet; otherwise restarts capture on the same file
     * with the new URL filter.
     *
     * @return the file requests are logged to
     * @throws UnsupportedOperationException on a browser without Chrome DevTools (Firefox)
     * @throws IOException                   if the log directory can't be created
     */
    public Path start(String session, Tools tools, String urlPattern) throws IOException {
        if (tools.getNetworkLogSink() instanceof SessionLog existing && !existing.isClosed()) {
            tools.startNetworkCapture(urlPattern);
            return existing.current();
        }
        tools.startNetworkCapture(urlPattern);
        SessionLog sessionLog = newLog(session);
        tools.startNetworkLog(sessionLog, maskSecrets);
        if (urlPattern != null && !urlPattern.isBlank()) {
            tools.startNetworkCapture(urlPattern);
        }
        synchronized (this) {
            open.add(sessionLog);
        }
        return sessionLog.current();
    }

    /**
     * @return the file the session's requests are being written to, or {@code null} if none
     */
    public Path logFile(Tools tools) {
        return tools.getNetworkLogSink() instanceof SessionLog sessionLog ? sessionLog.current() : null;
    }

    /**
     * Deletes the oldest log parts, never one being written, until all logs together are within the limit.
     */
    synchronized void enforceLimit() {
        Path dir;
        try {
            dir = directory();
        } catch (IOException e) {
            return;
        }
        open.removeIf(SessionLog::isClosed);
        List<Path> writing = open.stream().map(SessionLog::current).toList();
        List<Path> files = new ArrayList<>();
        try (Stream<Path> listing = Files.list(dir)) {
            listing.filter(p -> p.getFileName().toString().endsWith(".jsonl")).forEach(files::add);
        } catch (IOException e) {
            log.warn("Could not list network logs in {}", dir, e);
            return;
        }
        files.sort(Comparator.comparing(p -> p.getFileName().toString()));
        long total = files.stream().mapToLong(NetworkLogFiles::sizeOf).sum();
        for (Path file : files) {
            if (total <= limitBytes) {
                break;
            }
            if (writing.contains(file)) {
                continue;
            }
            long size = sizeOf(file);
            try {
                Files.deleteIfExists(file);
                total -= size;
            } catch (IOException e) {
                log.warn("Could not delete old network log {}", file, e);
            }
        }
    }

    private SessionLog newLog(String session) throws IOException {
        enforceLimit();
        String base = LocalDateTime.now().format(STAMP) + "_" + session;
        return new SessionLog(directory(), base);
    }

    private Path directory() throws IOException {
        Path dir = snapshots.outputDirectory().resolve(SUBDIR);
        Files.createDirectories(dir);
        return dir;
    }

    private static long sizeOf(Path file) {
        try {
            return Files.size(file);
        } catch (IOException e) {
            return 0;
        }
    }

    static boolean onOff(String value) {
        String v = value == null ? "" : value.strip().toLowerCase(Locale.ROOT);
        return switch (v) {
            case "on", "true" -> true;
            case "off", "false" -> false;
            default -> throw new IllegalArgumentException("selenium.mcp.network-capture must be on or off, got " + value);
        };
    }

    static long parseLimit(String value) {
        long bytes;
        try {
            bytes = DataSize.parse(value.strip().toUpperCase(Locale.ROOT)).toBytes();
        } catch (RuntimeException e) {
            throw new IllegalArgumentException(
                    "selenium.mcp.network-log-limit must be a size such as 500MB or 2GB, got " + value, e);
        }
        if (bytes < 1) {
            throw new IllegalArgumentException("selenium.mcp.network-log-limit must be more than 0, got " + value);
        }
        return bytes;
    }

    /**
     * One session's log: appends a line per request, flushed so it can be read while the session runs,
     * and moves on to the next part when the current one is full. The file is created on the first request.
     * After a write fails it stops writing, rather than failing the browser's requests.
     */
    final class SessionLog implements NetworkMonitor.Sink {
        private final Path dir;
        private final String base;
        private int part = 1;
        private Path current;
        private BufferedWriter writer;
        private long written;
        private boolean closed;
        private boolean failed;

        SessionLog(Path dir, String base) {
            this.dir = dir;
            this.base = base;
            this.current = partPath(1);
        }

        synchronized Path current() {
            return current;
        }

        synchronized boolean isClosed() {
            return closed;
        }

        @Override
        public void accept(NetworkMonitor.NetworkEntry entry) {
            boolean rotated;
            synchronized (this) {
                if (closed || failed) {
                    return;
                }
                try {
                    byte[] line = (JSON.writeValueAsString(entry.toMap()) + "\n").getBytes(StandardCharsets.UTF_8);
                    rotated = written > 0 && written + line.length > partBytes;
                    if (rotated) {
                        closeWriter();
                        part++;
                        current = partPath(part);
                    }
                    if (writer == null) {
                        writer = Files.newBufferedWriter(current, StandardCharsets.UTF_8,
                                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                    }
                    writer.write(new String(line, StandardCharsets.UTF_8));
                    writer.flush();
                    written += line.length;
                } catch (IOException e) {
                    failed = true;
                    log.warn("Stopped writing network log {}", current, e);
                    closeWriter();
                    return;
                }
            }
            if (rotated) {
                enforceLimit();
            }
        }

        @Override
        public synchronized void close() {
            closed = true;
            closeWriter();
        }

        private void closeWriter() {
            if (writer == null) {
                return;
            }
            try {
                writer.close();
            } catch (IOException e) {
                log.warn("Could not close network log {}", current, e);
            } finally {
                writer = null;
                written = 0;
            }
        }

        private Path partPath(int n) {
            return dir.resolve(String.format(Locale.ROOT, "%s.%03d.jsonl", base, n));
        }
    }

    /** For tests: a log not tied to a browser. */
    SessionLog openLog(String session) {
        try {
            SessionLog sessionLog = newLog(session);
            synchronized (this) {
                open.add(sessionLog);
            }
            return sessionLog;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
