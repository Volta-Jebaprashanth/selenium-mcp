package com.voltajeba.selenium.mcp.tools;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.stereotype.Component;
import com.voltajeba.selenium.mcp.webdriver.ConsoleLogMonitor;
import com.voltajeba.selenium.mcp.webdriver.NetworkMonitor;
import com.voltajeba.selenium.mcp.webdriver.Tools;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * MCP-facing wrapper around {@link Tools} for Selenium 4's Chrome DevTools Protocol
 * capabilities: passive network capture, request mocking/blocking, simulated network
 * conditions, HTTP Basic auth injection, browser console log capture, and the
 * network-idle wait that the plain {@code WaitTools} explicit waits can't express.
 * <p>
 * Everything here requires Chrome or Edge; on Firefox every method returns a message
 * explaining that CDP is unavailable rather than throwing.
 */
@Component
@ToolGroup("network")
public class NetworkTools {

    private static final int DEFAULT_LOG_LIMIT = 50;
    private static final long DEFAULT_IDLE_MILLIS = 500;
    private static final int DEFAULT_TIMEOUT_SECONDS = 30;
    private static final int MAX_SUMMARY_URL = 200;

    private final BrowserSessions sessions;
    private final NetworkLogFiles networkLogs;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ObjectMapper prettyMapper = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    public NetworkTools(BrowserSessions sessions, NetworkLogFiles networkLogs) {
        this.sessions = sessions;
        this.networkLogs = networkLogs;
    }

    @McpTool(description = "Start or restart network capture (method, URL, headers, bodies, status, timing) with an "
            + "optional URL filter. Capture usually starts by itself when a Chrome/Edge browser opens; call this to "
            + "narrow it, to resume after stopNetworkCapture, or for an attached browser. Requests are logged to a "
            + "file in .selenium-mcp/network; getNetworkLog summarizes them. Requires Chrome or Edge.")
    public String startNetworkCapture(
            @McpToolParam(description = "Only capture requests whose URL matches this regex. Omit to capture everything.", required = false)
            String urlPattern) {
        synchronized (sessions) {
            Tools tools = sessions.active();
            if (!tools.isBrowserOpen()) return "No browser is open. Call openBrowser first.";
            try {
                Path file = networkLogs.start(sessions.activeName(), tools, urlPattern);
                return "Network capture started" + (urlPattern != null && !urlPattern.isBlank()
                        ? " for URLs matching: " + urlPattern : "") + ". Requests are logged to " + file + ".";
            } catch (UnsupportedOperationException e) {
                return sessions.label() + ErrorMessages.of(e);
            } catch (Exception e) {
                return sessions.label() + "Failed to start network capture: " + ErrorMessages.of(e);
            }
        }
    }

    @McpTool(description = "Pause network capture: new requests are not logged until startNetworkCapture. "
            + "Already-captured entries stay available via getNetworkLog and the log file.")
    public String stopNetworkCapture() {
        synchronized (sessions) {
            Tools tools = sessions.active();
            if (!tools.isBrowserOpen()) return "No browser is open. Call openBrowser first.";
            try {
                tools.stopNetworkCapture();
                return "Network capture stopped. Mocked and blocked requests are still logged.";
            } catch (Exception e) {
                return sessions.label() + "Failed to stop network capture: " + ErrorMessages.of(e);
            }
        }
    }

    @McpTool(description = "Summarize captured requests, one line each: id, the step before it (as numbered in "
            + "getWaitReport), method, status, duration and URL - no headers or bodies. Use it to find which requests "
            + "an action set off, then getNetworkEntry for one request's headers and bodies. Returns the most recent "
            + "matches in the order they happened, and the path of the session's full log file (JSON lines).")
    public String getNetworkLog(
            @McpToolParam(description = "Only return entries whose URL matches this regex. Omit for all.", required = false)
            String urlPattern,
            @McpToolParam(description = "Only return entries with this HTTP method (e.g. GET, POST). Omit for all.", required = false)
            String method,
            @McpToolParam(description = "Max number of entries to return, most recent. Defaults to 50.", required = false)
            Integer limit,
            @McpToolParam(description = "Only return entries with this HTTP status, e.g. 500.", required = false)
            Integer status,
            @McpToolParam(description = "Only return requests that started during or after this step and before the next one.", required = false)
            Integer step,
            @McpToolParam(description = "Only return requests that started during or after this step, up to now.", required = false)
            Integer sinceStep) {
        synchronized (sessions) {
            Tools tools = sessions.active();
            if (!tools.isBrowserOpen()) return "No browser is open. Call openBrowser first.";
            try {
                List<NetworkMonitor.NetworkEntry> matching = tools.getNetworkLog(
                        new NetworkMonitor.NetworkFilter(urlPattern, method, status, step, sinceStep));
                List<NetworkMonitor.NetworkEntry> shown =
                        NetworkMonitor.newest(matching, limit == null ? DEFAULT_LOG_LIMIT : limit);
                return summarize(tools, matching.size(), shown);
            } catch (UnsupportedOperationException e) {
                return sessions.label() + ErrorMessages.of(e);
            } catch (Exception e) {
                return sessions.label() + "Failed to read network log: " + ErrorMessages.of(e);
            }
        }
    }

    @McpTool(description = "Get one captured request in full, by the id getNetworkLog shows: request and response "
            + "headers and bodies (bodies over ~20,000 characters are truncated; credential headers are masked).")
    public String getNetworkEntry(
            @McpToolParam(description = "The request's id, as shown by getNetworkLog (e.g. 17 for #17).", required = true)
            Long id) {
        synchronized (sessions) {
            Tools tools = sessions.active();
            if (!tools.isBrowserOpen()) return "No browser is open. Call openBrowser first.";
            if (id == null) return "Give the request's id, as shown by getNetworkLog.";
            try {
                NetworkMonitor.NetworkEntry entry = tools.getNetworkEntry(id);
                if (entry == null) {
                    Path file = networkLogs.logFile(tools);
                    return sessions.label() + "No request #" + id + " in memory (the newest 500 are kept)."
                            + (file == null ? "" : " Search the log files next to " + file + " for \"id\":" + id + ",");
                }
                return prettyMapper.writeValueAsString(entry.toMap());
            } catch (Exception e) {
                return sessions.label() + "Failed to read network entry: " + ErrorMessages.of(e);
            }
        }
    }

    @McpTool(description = "Clear the captured requests kept in memory, without stopping capture. The log file keeps them.")
    public String clearNetworkLog() {
        synchronized (sessions) {
            Tools tools = sessions.active();
            if (!tools.isBrowserOpen()) return "No browser is open. Call openBrowser first.";
            try {
                tools.clearNetworkLog();
                return "Network log cleared.";
            } catch (Exception e) {
                return sessions.label() + "Failed to clear network log: " + ErrorMessages.of(e);
            }
        }
    }

    /**
     * {@code #17 step 4 +3.2s  POST 201 182ms https://...}: one line per request, after a header that says
     * how many matched and where the full log is.
     */
    private String summarize(Tools tools, int matching, List<NetworkMonitor.NetworkEntry> shown) {
        StringBuilder sb = new StringBuilder(sessions.label());
        if (matching == 0) {
            sb.append("No captured requests match.");
            if (!tools.isNetworkCapturing()) {
                sb.append(" Network capture is off; call startNetworkCapture.");
            }
        } else {
            sb.append(shown.size() == matching ? matching + " request(s)"
                    : "The last " + shown.size() + " of " + matching + " matching requests");
            sb.append(" (step = the last action started before the request; +time = how long after that action "
                    + "finished it started; getNetworkEntry(id) gives headers and bodies):\n");
            for (NetworkMonitor.NetworkEntry e : shown) {
                sb.append('#').append(e.id()).append(' ').append(stepLabel(e)).append("  ")
                        .append(e.method()).append(' ').append(e.status()).append(' ')
                        .append(e.durationMillis()).append("ms ").append(shorten(e.url()))
                        .append(e.mocked() ? " (mocked/blocked)" : "").append('\n');
            }
            int lastStep = -1;
            for (NetworkMonitor.NetworkEntry e : shown) {
                if (e.step() != lastStep && e.action() != null) {
                    sb.append(lastStep == -1 ? "Steps: " : "; ").append(e.step()).append(" = ").append(e.action());
                    lastStep = e.step();
                }
            }
            if (lastStep != -1) {
                sb.append('\n');
            }
        }
        Path file = networkLogs.logFile(tools);
        if (file != null) {
            sb.append(matching == 0 ? " " : "").append("Full log of this session: ").append(file).append('.');
        }
        return sb.toString().stripTrailing();
    }

    private static String stepLabel(NetworkMonitor.NetworkEntry e) {
        if (e.step() == 0) {
            return "before step 1";
        }
        if (e.msAfterStep() == null) {
            return "step " + e.step();
        }
        return "step " + e.step() + String.format(Locale.ROOT, " +%.1fs", e.msAfterStep() / 1000.0);
    }

    private static String shorten(String url) {
        return url.length() <= MAX_SUMMARY_URL ? url : url.substring(0, MAX_SUMMARY_URL) + "...";
    }

    @McpTool(description = "Wait until there have been no in-flight HTTP requests for a continuous idle period, "
            + "e.g. after clicking a button that triggers one or more XHR/fetch calls. Requires Chrome or Edge. "
            + "Useful in place of a fixed sleep before asserting on the resulting DOM state.")
    public String waitForNetworkIdle(
            @McpToolParam(description = "How many milliseconds of continuous silence count as idle. Defaults to 500.", required = false)
            Long idleMillis,
            @McpToolParam(description = "Max seconds to wait overall. Defaults to 30.", required = false)
            Integer timeoutSeconds) {
        synchronized (sessions) {
            Tools tools = sessions.active();
            if (!tools.isBrowserOpen()) return "No browser is open. Call openBrowser first.";
            try {
                tools.waitForNetworkIdle(idleMillis == null ? DEFAULT_IDLE_MILLIS : idleMillis,
                        timeoutSeconds == null ? DEFAULT_TIMEOUT_SECONDS : timeoutSeconds);
                return "Network is idle.";
            } catch (UnsupportedOperationException e) {
                return sessions.label() + ErrorMessages.of(e);
            } catch (Exception e) {
                return sessions.label() + "Timed out waiting for network idle: " + ErrorMessages.of(e);
            }
        }
    }

    @McpTool(description = "Get the number of HTTP requests currently in flight. Requires Chrome or Edge; "
            + "arms passive network tracking as a side effect if it wasn't already active.")
    public String getPendingRequestCount() {
        synchronized (sessions) {
            Tools tools = sessions.active();
            if (!tools.isBrowserOpen()) return "No browser is open. Call openBrowser first.";
            try {
                tools.armNetworkTracking();
                return String.valueOf(tools.getPendingRequestCount());
            } catch (UnsupportedOperationException e) {
                return sessions.label() + ErrorMessages.of(e);
            } catch (Exception e) {
                return sessions.label() + "Failed to read pending request count: " + ErrorMessages.of(e);
            }
        }
    }

    @McpTool(description = "Stub out responses for requests whose URL matches a regex, e.g. to fake a backend "
            + "response in a UI test without a real server. Requires Chrome or Edge. Matching requests never "
            + "hit the network. Rules are checked in the order added; the first match wins.")
    public String mockResponse(
            @McpToolParam(description = "Regex matched against the full request URL.", required = true)
            String urlPattern,
            @McpToolParam(description = "Only mock this HTTP method (e.g. GET, POST). Omit to match any method.", required = false)
            String method,
            @McpToolParam(description = "HTTP status code to return, e.g. 200 or 404.", required = true)
            Integer status,
            @McpToolParam(description = "Content-Type header of the mocked response, e.g. application/json.", required = false)
            String contentType,
            @McpToolParam(description = "Response body to return.", required = false)
            String body,
            @McpToolParam(description = "Extra response headers as a JSON object, e.g. {\"X-Test\": \"1\"}. Omit for none.", required = false)
            String headersJson) {
        synchronized (sessions) {
            Tools tools = sessions.active();
            if (!tools.isBrowserOpen()) return "No browser is open. Call openBrowser first.";
            try {
                tools.mockResponse(urlPattern, method, status, contentType, body, parseHeaders(headersJson));
                return "Mock registered for requests matching: " + urlPattern;
            } catch (UnsupportedOperationException e) {
                return sessions.label() + ErrorMessages.of(e);
            } catch (Exception e) {
                return sessions.label() + "Failed to register mock: " + ErrorMessages.of(e);
            }
        }
    }

    @McpTool(description = "Remove all registered response mocks.")
    public String clearMockResponses() {
        synchronized (sessions) {
            Tools tools = sessions.active();
            if (!tools.isBrowserOpen()) return "No browser is open. Call openBrowser first.";
            try {
                tools.clearMockResponses();
                return "All mocks cleared.";
            } catch (Exception e) {
                return sessions.label() + "Failed to clear mocks: " + ErrorMessages.of(e);
            }
        }
    }

    @McpTool(description = "Block requests whose URL matches a regex; matching requests get an immediate 403 "
            + "response instead of reaching the network. Requires Chrome or Edge. Useful for blocking ads, "
            + "trackers, or third-party calls that would otherwise slow down or flake a test.")
    public String blockRequests(
            @McpToolParam(description = "Regex matched against the full request URL.", required = true)
            String urlPattern) {
        synchronized (sessions) {
            Tools tools = sessions.active();
            if (!tools.isBrowserOpen()) return "No browser is open. Call openBrowser first.";
            try {
                tools.blockRequests(urlPattern);
                return "Blocking requests matching: " + urlPattern;
            } catch (UnsupportedOperationException e) {
                return sessions.label() + ErrorMessages.of(e);
            } catch (Exception e) {
                return sessions.label() + "Failed to block requests: " + ErrorMessages.of(e);
            }
        }
    }

    @McpTool(description = "Remove all URL blocking rules.")
    public String clearBlockedRequests() {
        synchronized (sessions) {
            Tools tools = sessions.active();
            if (!tools.isBrowserOpen()) return "No browser is open. Call openBrowser first.";
            try {
                tools.clearBlockedRequests();
                return "All blocking rules cleared.";
            } catch (Exception e) {
                return sessions.label() + "Failed to clear blocking rules: " + ErrorMessages.of(e);
            }
        }
    }

    @McpTool(description = "Simulate network conditions (offline mode, latency, throughput) via Chrome DevTools "
            + "Protocol. Requires Chrome or Edge.")
    public String setNetworkConditions(
            @McpToolParam(description = "Simulate the browser being offline. Defaults to false.", required = false)
            Boolean offline,
            @McpToolParam(description = "Simulated round-trip latency in milliseconds. Defaults to 0.", required = false)
            Long latencyMillis,
            @McpToolParam(description = "Simulated download throughput in kb/s. Use -1 for no limit. Defaults to -1.", required = false)
            Integer downloadThroughputKbps,
            @McpToolParam(description = "Simulated upload throughput in kb/s. Use -1 for no limit. Defaults to -1.", required = false)
            Integer uploadThroughputKbps) {
        synchronized (sessions) {
            Tools tools = sessions.active();
            if (!tools.isBrowserOpen()) return "No browser is open. Call openBrowser first.";
            try {
                tools.setNetworkConditions(Boolean.TRUE.equals(offline), latencyMillis == null ? 0 : latencyMillis,
                        downloadThroughputKbps == null ? -1 : downloadThroughputKbps,
                        uploadThroughputKbps == null ? -1 : uploadThroughputKbps);
                return "Network conditions applied.";
            } catch (UnsupportedOperationException e) {
                return sessions.label() + ErrorMessages.of(e);
            } catch (Exception e) {
                return sessions.label() + "Failed to set network conditions: " + ErrorMessages.of(e);
            }
        }
    }

    @McpTool(description = "Get the currently simulated network conditions.")
    public String getNetworkConditions() {
        synchronized (sessions) {
            Tools tools = sessions.active();
            if (!tools.isBrowserOpen()) return "No browser is open. Call openBrowser first.";
            try {
                return tools.getNetworkConditions();
            } catch (UnsupportedOperationException e) {
                return sessions.label() + ErrorMessages.of(e);
            } catch (Exception e) {
                return sessions.label() + "Failed to read network conditions: " + ErrorMessages.of(e);
            }
        }
    }

    @McpTool(description = "Reset simulated network conditions back to normal (no throttling, online).")
    public String clearNetworkConditions() {
        synchronized (sessions) {
            Tools tools = sessions.active();
            if (!tools.isBrowserOpen()) return "No browser is open. Call openBrowser first.";
            try {
                tools.clearNetworkConditions();
                return "Network conditions reset to normal.";
            } catch (UnsupportedOperationException e) {
                return sessions.label() + ErrorMessages.of(e);
            } catch (Exception e) {
                return sessions.label() + "Failed to reset network conditions: " + ErrorMessages.of(e);
            }
        }
    }

    @McpTool(description = "Register HTTP Basic auth credentials so any auth challenge (a browser login popup) "
            + "is answered automatically instead of blocking navigation. Requires Chrome or Edge.")
    public String setBasicAuthCredentials(
            @McpToolParam(description = "Username to supply for HTTP Basic auth challenges.", required = true)
            String username,
            @McpToolParam(description = "Password to supply for HTTP Basic auth challenges.", required = true)
            String password) {
        synchronized (sessions) {
            Tools tools = sessions.active();
            if (!tools.isBrowserOpen()) return "No browser is open. Call openBrowser first.";
            try {
                tools.setBasicAuthCredentials(username, password);
                return "Basic auth credentials registered.";
            } catch (UnsupportedOperationException e) {
                return sessions.label() + ErrorMessages.of(e);
            } catch (Exception e) {
                return sessions.label() + "Failed to register basic auth credentials: " + ErrorMessages.of(e);
            }
        }
    }

    @McpTool(description = "Start capturing browser console output (console.log/warn/error and similar). Requires "
            + "Chrome or Edge. Call getConsoleLogs to read captured entries.")
    public String startConsoleCapture() {
        synchronized (sessions) {
            Tools tools = sessions.active();
            if (!tools.isBrowserOpen()) return "No browser is open. Call openBrowser first.";
            try {
                tools.startConsoleCapture();
                return "Console log capture started.";
            } catch (UnsupportedOperationException e) {
                return sessions.label() + ErrorMessages.of(e);
            } catch (Exception e) {
                return sessions.label() + "Failed to start console log capture: " + ErrorMessages.of(e);
            }
        }
    }

    @McpTool(description = "Get captured browser console log entries as a JSON array, most recent last. "
            + "Each entry has timestamp, type (e.g. log, warning, error), and message.")
    public String getConsoleLogs(
            @McpToolParam(description = "Only return entries of this console message type (e.g. error, warning, log). Omit for all.", required = false)
            String type,
            @McpToolParam(description = "Max number of entries to return, most recent. Defaults to 100.", required = false)
            Integer limit) {
        synchronized (sessions) {
            Tools tools = sessions.active();
            if (!tools.isBrowserOpen()) return "No browser is open. Call openBrowser first.";
            try {
                List<ConsoleLogMonitor.ConsoleLogEntry> entries =
                        tools.getConsoleLogs(type, limit == null ? DEFAULT_LOG_LIMIT : limit);
                return toJson(entries.stream().map(this::toMap).toList());
            } catch (UnsupportedOperationException e) {
                return sessions.label() + ErrorMessages.of(e);
            } catch (Exception e) {
                return sessions.label() + "Failed to read console logs: " + ErrorMessages.of(e);
            }
        }
    }

    @McpTool(description = "Clear captured console log entries without stopping capture.")
    public String clearConsoleLogs() {
        synchronized (sessions) {
            Tools tools = sessions.active();
            if (!tools.isBrowserOpen()) return "No browser is open. Call openBrowser first.";
            try {
                tools.clearConsoleLogs();
                return "Console log cleared.";
            } catch (Exception e) {
                return sessions.label() + "Failed to clear console log: " + ErrorMessages.of(e);
            }
        }
    }

    private Map<String, Object> toMap(ConsoleLogMonitor.ConsoleLogEntry entry) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("timestamp", entry.timestamp().toString());
        map.put("type", entry.type());
        map.put("message", entry.message());
        return map;
    }

    private Map<String, String> parseHeaders(String headersJson) throws Exception {
        if (headersJson == null || headersJson.isBlank()) {
            return Map.of();
        }
        return objectMapper.readValue(headersJson, objectMapper.getTypeFactory()
                .constructMapType(LinkedHashMap.class, String.class, String.class));
    }

    private String toJson(Object value) throws Exception {
        return objectMapper.writeValueAsString(value);
    }
}
