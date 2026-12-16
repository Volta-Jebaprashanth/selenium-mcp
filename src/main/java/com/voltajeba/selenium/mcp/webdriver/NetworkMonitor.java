package com.voltajeba.selenium.mcp.webdriver;

import org.openqa.selenium.HasAuthentication;
import org.openqa.selenium.UsernameAndPassword;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.chromium.ChromiumNetworkConditions;
import org.openqa.selenium.chromium.HasNetworkConditions;
import org.openqa.selenium.devtools.HasDevTools;
import org.openqa.selenium.devtools.NetworkInterceptor;
import org.openqa.selenium.remote.http.Contents;
import org.openqa.selenium.remote.http.Filter;
import org.openqa.selenium.remote.http.HttpHandler;
import org.openqa.selenium.remote.http.HttpRequest;
import org.openqa.selenium.remote.http.HttpResponse;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Captures, mocks, and blocks HTTP traffic for the current browser session using Selenium 4's
 * {@link NetworkInterceptor}, and tracks in-flight request counts so callers can wait for the
 * network to go idle. A single {@link Filter} is armed lazily on first use and stays in place
 * for the lifetime of the session; it handles blocking, mocking, and passive capture in one pass
 * so all three features can be combined.
 * <p>
 * Each captured request is tagged with the step that came before it ({@link AutoWaiter.Step}), so a
 * request can be traced to the action that set it off. The newest {@value #MAX_ENTRIES} entries are
 * kept in memory; a {@link Sink} receives every one, e.g. to write a log file that keeps them all.
 * Credential headers are masked unless {@link #setMaskSecrets} turns that off, and binary bodies are
 * left out.
 * <p>
 * Only available for drivers that implement {@link HasDevTools} (Chrome and Edge, via CDP).
 * Firefox is not supported and every entry point throws {@link UnsupportedOperationException}.
 */
public class NetworkMonitor {

    private static final int MAX_ENTRIES = 500;
    private static final int MAX_BODY_CHARS = 20_000;
    static final String MASKED = "***";
    private static final Set<String> SECRET_HEADERS =
            Set.of("authorization", "proxy-authorization", "cookie", "set-cookie");
    private static final Pattern TEXT_TYPE =
            Pattern.compile("text/|json|xml|javascript|ecmascript|x-www-form-urlencoded|graphql|html");

    private final WebDriver driver;
    private final Deque<NetworkEntry> entries = new ArrayDeque<>();
    private final List<MockRule> mockRules = new CopyOnWriteArrayList<>();
    private final List<Pattern> blockedPatterns = new CopyOnWriteArrayList<>();
    private final AtomicInteger pendingRequests = new AtomicInteger();
    private final AtomicLong lastActivityMillis = new AtomicLong(System.currentTimeMillis());
    private final AtomicLong nextId = new AtomicLong(1);

    private final Function<Filter, ? extends AutoCloseable> interceptorFactory;
    private AutoCloseable interceptor;
    private volatile boolean capturing;
    private volatile Pattern captureFilter;
    private volatile boolean maskSecrets = true;
    private volatile Supplier<AutoWaiter.Step> stepSource = () -> AutoWaiter.Step.NONE;
    private volatile Sink sink;

    public NetworkMonitor(WebDriver driver) {
        this(driver, filter -> new NetworkInterceptor(driver, filter));
    }

    /**
     * @param interceptorFactory installs the filter on the browser; tests substitute one that keeps the
     *                           filter so they can drive it without a live DevTools connection
     */
    NetworkMonitor(WebDriver driver, Function<Filter, ? extends AutoCloseable> interceptorFactory) {
        this.driver = driver;
        this.interceptorFactory = interceptorFactory;
    }

    /**
     * One captured request.
     *
     * @param id          sequential within the session, starting at 1
     * @param step        the step started before the request, as numbered in the wait report; 0 if none
     * @param action      that step's action, or {@code null} if none
     * @param msAfterStep how long after that step finished the request started, or {@code null} if it
     *                    started while the step was still running (or before any step)
     */
    public record NetworkEntry(
            long id, Instant timestamp, int step, String action, Long msAfterStep,
            String method, String url,
            Map<String, String> requestHeaders, String requestBody,
            int status, Map<String, String> responseHeaders, String responseBody,
            long durationMillis, boolean mocked) {

        /** The entry as plain values, ordered so the short fields come before headers and bodies. */
        public Map<String, Object> toMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("id", id);
            map.put("timestamp", timestamp.toString());
            map.put("step", step);
            map.put("action", action);
            map.put("msAfterStep", msAfterStep);
            map.put("method", method);
            map.put("url", url);
            map.put("status", status);
            map.put("durationMillis", durationMillis);
            map.put("mocked", mocked);
            map.put("requestHeaders", requestHeaders);
            map.put("requestBody", requestBody);
            map.put("responseHeaders", responseHeaders);
            map.put("responseBody", responseBody);
            return map;
        }
    }

    /**
     * Which entries to return; every field is optional.
     *
     * @param sinceStep entries tagged with this step or a later one
     */
    public record NetworkFilter(String urlPattern, String method, Integer status, Integer step, Integer sinceStep) {
        public static final NetworkFilter ALL = new NetworkFilter(null, null, null, null, null);
    }

    /** Receives every recorded entry, on the thread that recorded it; closed with the monitor. */
    public interface Sink extends AutoCloseable {
        void accept(NetworkEntry entry);

        @Override
        void close();
    }

    private record MockRule(
            Pattern urlPattern, String method, int status,
            String contentType, String body, Map<String, String> headers) {
    }

    public boolean isSupported() {
        return driver instanceof HasDevTools;
    }

    // -- capture --

    public synchronized void startCapture(String urlPattern) {
        requireSupported();
        this.captureFilter = (urlPattern == null || urlPattern.isBlank()) ? null : Pattern.compile(urlPattern);
        this.capturing = true;
        ensureInterceptor();
    }

    public void stopCapture() {
        this.capturing = false;
    }

    public boolean isCapturing() {
        return capturing;
    }

    /** Whether {@code Authorization}, {@code Cookie} and similar headers are recorded as {@value #MASKED}. On by default. */
    public void setMaskSecrets(boolean maskSecrets) {
        this.maskSecrets = maskSecrets;
    }

    /** Where entries get the step they are tagged with; {@link Tools} wires in its {@link AutoWaiter}. */
    public void setStepSource(Supplier<AutoWaiter.Step> stepSource) {
        this.stepSource = stepSource;
    }

    /** Sends every entry recorded from now on to {@code sink} too, closing any previous one. */
    public void setSink(Sink sink) {
        Sink previous = this.sink;
        this.sink = sink;
        if (previous != null && previous != sink) {
            previous.close();
        }
    }

    public Sink getSink() {
        return sink;
    }

    public synchronized void clearLog() {
        entries.clear();
    }

    /**
     * @return the newest {@code limit} entries (all of them if {@code limit <= 0}) matching the pattern and
     * method, oldest first
     */
    public List<NetworkEntry> getEntries(String urlPattern, String method, int limit) {
        return newest(getEntries(new NetworkFilter(urlPattern, method, null, null, null)), limit);
    }

    /**
     * @return every entry still in memory that matches {@code filter}, oldest first
     */
    public synchronized List<NetworkEntry> getEntries(NetworkFilter filter) {
        Pattern p = (filter.urlPattern() == null || filter.urlPattern().isBlank())
                ? null : Pattern.compile(filter.urlPattern());
        String method = filter.method();
        return entries.stream()
                .filter(e -> p == null || p.matcher(e.url()).find())
                .filter(e -> method == null || method.isBlank() || e.method().equalsIgnoreCase(method))
                .filter(e -> filter.status() == null || e.status() == filter.status())
                .filter(e -> filter.step() == null || e.step() == filter.step())
                .filter(e -> filter.sinceStep() == null || e.step() >= filter.sinceStep())
                .collect(Collectors.toList());
    }

    /**
     * @return the entry with this id, or {@code null} if there is none or it has dropped out of memory
     */
    public synchronized NetworkEntry getEntry(long id) {
        return entries.stream().filter(e -> e.id() == id).findFirst().orElse(null);
    }

    /** The newest {@code limit} of {@code list} (all of it if {@code limit <= 0}), keeping their order. */
    public static <T> List<T> newest(List<T> list, int limit) {
        return limit <= 0 || list.size() <= limit ? list : list.subList(list.size() - limit, list.size());
    }

    // -- mocking / blocking --

    public void mockResponse(String urlPattern, String method, int status,
                              String contentType, String body, Map<String, String> headers) {
        requireSupported();
        mockRules.add(new MockRule(Pattern.compile(urlPattern), method, status, contentType, body,
                headers == null ? Map.of() : headers));
        ensureInterceptor();
    }

    public void clearMocks() {
        mockRules.clear();
    }

    public void blockRequests(String urlPattern) {
        requireSupported();
        blockedPatterns.add(Pattern.compile(urlPattern));
        ensureInterceptor();
    }

    public void clearBlocked() {
        blockedPatterns.clear();
    }

    // -- network idle wait --

    public int getPendingRequestCount() {
        return pendingRequests.get();
    }

    /**
     * Arms the interceptor (if not already armed) so pending-request tracking is active,
     * without enabling capture logging or any mock/block rules.
     */
    public void armTracking() {
        requireSupported();
        ensureInterceptor();
    }

    /**
     * Blocks until there have been no in-flight requests for {@code idleMillis} continuously,
     * or throws once {@code timeoutSeconds} elapses. Arms the interceptor if it isn't already,
     * so this can be called standalone without {@link #startCapture} first.
     */
    public void waitForNetworkIdle(long idleMillis, int timeoutSeconds) {
        requireSupported();
        ensureInterceptor();
        // Treat "now" as a baseline activity timestamp: a request triggered just before this
        // call (e.g. by a click) may not have reached the pending counter yet, since delivery of
        // the underlying CDP event is asynchronous. Without this, a call made in that gap could
        // see zero pending requests and a stale lastActivityMillis and declare idle immediately.
        lastActivityMillis.set(System.currentTimeMillis());
        long deadline = System.currentTimeMillis() + timeoutSeconds * 1000L;
        while (System.currentTimeMillis() < deadline) {
            long sinceActivity = System.currentTimeMillis() - lastActivityMillis.get();
            if (pendingRequests.get() == 0 && sinceActivity >= idleMillis) {
                return;
            }
            try {
                Thread.sleep(Math.max(20, Math.min(100, idleMillis)));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new RuntimeException("Interrupted while waiting for network idle", e);
            }
        }
        throw new RuntimeException("Timed out after " + timeoutSeconds + "s waiting for network idle ("
                + pendingRequests.get() + " request(s) still in flight)");
    }

    // -- network conditions (Chrome/Edge only) --

    public void setNetworkConditions(boolean offline, long latencyMillis, int downloadKbps, int uploadKbps) {
        ChromiumNetworkConditions conditions = new ChromiumNetworkConditions();
        conditions.setOffline(offline);
        conditions.setLatency(Duration.ofMillis(latencyMillis));
        conditions.setDownloadThroughput(downloadKbps);
        conditions.setUploadThroughput(uploadKbps);
        requireNetworkConditions().setNetworkConditions(conditions);
    }

    public String getNetworkConditions() {
        ChromiumNetworkConditions c = requireNetworkConditions().getNetworkConditions();
        return "offline=" + c.getOffline()
                + ", latency=" + c.getLatency().toMillis() + "ms"
                + ", downloadThroughput=" + c.getDownloadThroughput() + "kb/s"
                + ", uploadThroughput=" + c.getUploadThroughput() + "kb/s";
    }

    public void clearNetworkConditions() {
        requireNetworkConditions().deleteNetworkConditions();
    }

    // -- HTTP Basic auth (Chrome/Edge only) --

    /**
     * Registers credentials to be supplied automatically for any HTTP Basic/Digest auth
     * challenge, so a login prompt never blocks navigation.
     */
    public void setBasicAuthCredentials(String username, String password) {
        requireSupported();
        if (!(driver instanceof HasAuthentication)) {
            throw new UnsupportedOperationException("Basic auth credential injection requires Chrome or Edge.");
        }
        ((HasAuthentication) driver).register(() -> new UsernameAndPassword(username, password));
    }

    // -- teardown --

    public synchronized void close() {
        if (interceptor != null) {
            try {
                interceptor.close();
            } catch (Exception ignored) {
                // best-effort cleanup; the driver may already be gone
            } finally {
                interceptor = null;
            }
        }
        setSink(null);
        entries.clear();
        mockRules.clear();
        blockedPatterns.clear();
        capturing = false;
    }

    // -- internals --

    private void requireSupported() {
        if (!isSupported()) {
            throw new UnsupportedOperationException(
                    "Network capture/mocking/blocking requires Chrome or Edge (Chrome DevTools Protocol); "
                            + "not supported for this browser.");
        }
    }

    private HasNetworkConditions requireNetworkConditions() {
        requireSupported();
        if (!(driver instanceof HasNetworkConditions)) {
            throw new UnsupportedOperationException("Network condition simulation requires Chrome or Edge.");
        }
        return (HasNetworkConditions) driver;
    }

    private synchronized void ensureInterceptor() {
        if (interceptor != null) {
            return;
        }
        Filter filter = next -> req -> handle(req, next);
        interceptor = interceptorFactory.apply(filter);
    }

    private HttpResponse handle(HttpRequest req, HttpHandler next) {
        String url = req.getUri();
        AutoWaiter.Step step = stepSource.get();
        long start = System.currentTimeMillis();

        Pattern blocked = blockedPatterns.stream().filter(p -> p.matcher(url).find()).findFirst().orElse(null);
        if (blocked != null) {
            HttpResponse blockedResponse = new HttpResponse()
                    .setStatus(403)
                    .setContent(Contents.utf8String("Blocked by selenium-mcp (pattern: " + blocked.pattern() + ")"));
            lastActivityMillis.set(System.currentTimeMillis());
            record(req, blockedResponse, step, start, 0, true);
            return blockedResponse;
        }

        MockRule mock = mockRules.stream()
                .filter(r -> r.urlPattern().matcher(url).find())
                .filter(r -> r.method() == null || r.method().isBlank()
                        || r.method().equalsIgnoreCase(req.getMethod().name()))
                .findFirst().orElse(null);
        if (mock != null) {
            HttpResponse mockResponse = new HttpResponse().setStatus(mock.status());
            // not mockResponse::addHeader - the Eclipse compiler links that to the package-private HttpMessage
            // and it fails with IllegalAccessError at runtime
            mock.headers().forEach((name, value) -> mockResponse.addHeader(name, value));
            if (mock.contentType() != null && !mock.contentType().isBlank()) {
                mockResponse.setHeader("Content-Type", mock.contentType());
            }
            mockResponse.setContent(Contents.utf8String(mock.body() == null ? "" : mock.body()));
            lastActivityMillis.set(System.currentTimeMillis());
            record(req, mockResponse, step, start, 0, true);
            return mockResponse;
        }

        pendingRequests.incrementAndGet();
        lastActivityMillis.set(start);
        try {
            HttpResponse res = next.execute(req);
            long duration = System.currentTimeMillis() - start;
            if (capturing && (captureFilter == null || captureFilter.matcher(url).find())) {
                record(req, res, step, start, duration, false);
            }
            return res;
        } finally {
            pendingRequests.decrementAndGet();
            lastActivityMillis.set(System.currentTimeMillis());
        }
    }

    private void record(HttpRequest req, HttpResponse res, AutoWaiter.Step step, long startMillis,
                        long durationMillis, boolean mocked) {
        Map<String, String> reqHeaders = headerMap(req.getHeaderNames(), req::getHeader);
        Map<String, String> resHeaders = headerMap(res.getHeaderNames(), res::getHeader);
        String reqBody = body(req.getHeader("Content-Type"), req::contentAsString);
        String resBody = body(res.getHeader("Content-Type"), res::contentAsString);
        Long msAfterStep = step.number() == 0 || step.running() ? null : Math.max(0, startMillis - step.endedAtMillis());

        NetworkEntry entry = new NetworkEntry(nextId.getAndIncrement(), Instant.ofEpochMilli(startMillis),
                step.number(), step.action(), msAfterStep, req.getMethod().name(), req.getUri(),
                reqHeaders, reqBody, res.getStatus(), resHeaders, resBody, durationMillis, mocked);
        synchronized (this) {
            entries.addLast(entry);
            while (entries.size() > MAX_ENTRIES) {
                entries.removeFirst();
            }
        }
        Sink target = sink;
        if (target != null) {
            try {
                target.accept(entry);
            } catch (RuntimeException ignored) {
                // a failing log must never fail the browser's request
            }
        }
    }

    private Map<String, String> headerMap(Iterable<String> names, Function<String, String> getter) {
        Map<String, String> map = new LinkedHashMap<>();
        names.forEach(name -> map.put(name,
                maskSecrets && SECRET_HEADERS.contains(name.toLowerCase(Locale.ROOT)) ? MASKED : getter.apply(name)));
        return map;
    }

    /** The body as text, truncated; for a binary content type only a note, since its text would be noise. */
    static String body(String contentType, Supplier<String> content) {
        if (contentType != null && !contentType.isBlank()
                && !TEXT_TYPE.matcher(contentType.toLowerCase(Locale.ROOT)).find()) {
            return "[" + contentType.strip() + " body not recorded]";
        }
        String text;
        try {
            text = content.get();
        } catch (Exception e) {
            return "";
        }
        if (text == null) {
            return "";
        }
        return text.length() > MAX_BODY_CHARS ? text.substring(0, MAX_BODY_CHARS) + "...[truncated]" : text;
    }
}
