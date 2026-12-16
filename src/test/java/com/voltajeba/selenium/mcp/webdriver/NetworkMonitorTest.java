package com.voltajeba.selenium.mcp.webdriver;

import org.junit.jupiter.api.Test;
import org.openqa.selenium.WebDriver;
import org.openqa.selenium.devtools.HasDevTools;
import org.openqa.selenium.remote.http.Contents;
import org.openqa.selenium.remote.http.Filter;
import org.openqa.selenium.remote.http.HttpHandler;
import org.openqa.selenium.remote.http.HttpMethod;
import org.openqa.selenium.remote.http.HttpRequest;
import org.openqa.selenium.remote.http.HttpResponse;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.withSettings;

/**
 * Drives {@link NetworkMonitor}'s request filter directly, standing in for the {@code NetworkInterceptor}
 * that would install it on a real browser. The live-browser path is covered by {@code ChromeIntegrationTest}.
 */
class NetworkMonitorTest {

    private final WebDriver driver = mock(WebDriver.class, withSettings().extraInterfaces(HasDevTools.class));
    private final AtomicInteger interceptorsInstalled = new AtomicInteger();
    private final AtomicInteger interceptorsClosed = new AtomicInteger();
    private Filter filter;
    private final NetworkMonitor monitor = new NetworkMonitor(driver, installed -> {
        filter = installed;
        interceptorsInstalled.incrementAndGet();
        return interceptorsClosed::incrementAndGet;
    });

    @Test
    void everyCdpFeatureIsRefusedForABrowserWithoutDevTools() {
        NetworkMonitor firefox = new NetworkMonitor(mock(WebDriver.class), installed -> {
            throw new AssertionError("no interceptor should be installed");
        });

        assertFalse(firefox.isSupported());
        assertThrows(UnsupportedOperationException.class, () -> firefox.startCapture(null));
        assertThrows(UnsupportedOperationException.class, () -> firefox.mockResponse(".*", null, 200, null, "", null));
        assertThrows(UnsupportedOperationException.class, () -> firefox.blockRequests(".*"));
        assertThrows(UnsupportedOperationException.class, () -> firefox.waitForNetworkIdle(100, 1));
        assertThrows(UnsupportedOperationException.class, () -> firefox.setNetworkConditions(true, 0, 0, 0));
        assertThrows(UnsupportedOperationException.class, () -> firefox.setBasicAuthCredentials("u", "p"));
    }

    @Test
    void oneInterceptorServesCaptureMocksAndBlocksAndIsClosedWithTheMonitor() {
        monitor.startCapture(null);
        monitor.mockResponse("/api", null, 200, null, "{}", null);
        monitor.blockRequests("ads");

        monitor.close();

        assertEquals(1, interceptorsInstalled.get());
        assertEquals(1, interceptorsClosed.get());
    }

    @Test
    void aBlockedRequestNeverReachesTheNetworkAndWinsOverAMock() {
        monitor.mockResponse("ads", null, 200, null, "mocked", null);
        monitor.blockRequests("ads\\.example");

        HttpResponse response = send(HttpMethod.GET, "https://ads.example/pixel", req -> {
            throw new AssertionError("blocked request was sent");
        });

        assertEquals(403, response.getStatus());
        assertTrue(response.contentAsString().contains("ads\\.example"), response.contentAsString());
        NetworkMonitor.NetworkEntry entry = monitor.getEntries(null, null, 0).getFirst();
        assertTrue(entry.mocked());
        assertEquals(403, entry.status());
    }

    @Test
    void aMockAnswersOnlyTheMethodItWasRegisteredFor() {
        monitor.mockResponse("/api/user", "GET", 418, "application/json", "{\"name\":\"x\"}", Map.of("X-Mock", "1"));

        HttpResponse mocked = send(HttpMethod.GET, "https://app.example/api/user", req -> {
            throw new AssertionError("mocked request was sent");
        });
        HttpResponse passedThrough = send(HttpMethod.POST, "https://app.example/api/user", req -> ok("real"));

        assertEquals(418, mocked.getStatus());
        assertEquals("{\"name\":\"x\"}", mocked.contentAsString());
        assertEquals("application/json", mocked.getHeader("Content-Type"));
        assertEquals("1", mocked.getHeader("X-Mock"));
        assertEquals("real", passedThrough.contentAsString());
    }

    @Test
    void captureRecordsMatchingTrafficOnlyWhileOn() {
        monitor.startCapture("/api/");
        send(HttpMethod.POST, "https://app.example/api/login", req -> ok("token"), "{\"u\":\"a\"}");
        send(HttpMethod.GET, "https://app.example/logo.png", req -> ok("png"));
        send(HttpMethod.GET, "https://app.example/api/me", req -> ok("me"));
        monitor.stopCapture();
        send(HttpMethod.GET, "https://app.example/api/later", req -> ok("later"));

        List<NetworkMonitor.NetworkEntry> all = monitor.getEntries(null, null, 0);
        assertEquals(List.of("https://app.example/api/login", "https://app.example/api/me"),
                all.stream().map(NetworkMonitor.NetworkEntry::url).toList());
        NetworkMonitor.NetworkEntry login = all.getFirst();
        assertEquals("{\"u\":\"a\"}", login.requestBody());
        assertEquals("token", login.responseBody());
        assertFalse(login.mocked());

        assertEquals(1, monitor.getEntries("login", null, 0).size());
        assertEquals(1, monitor.getEntries(null, "post", 0).size());
        assertEquals(1, monitor.getEntries(null, null, 1).size());

        monitor.clearLog();
        assertEquals(List.of(), monitor.getEntries(null, null, 0));
    }

    @Test
    void longBodiesAreTruncatedAndTheLogKeepsOnlyTheNewestEntries() {
        monitor.startCapture(null);
        send(HttpMethod.GET, "https://app.example/big", req -> ok("x".repeat(20_001)));
        for (int i = 0; i < 500; i++) {
            send(HttpMethod.GET, "https://app.example/" + i, req -> ok(""));
        }

        List<NetworkMonitor.NetworkEntry> entries = monitor.getEntries(null, null, 0);
        assertEquals(500, entries.size());
        assertEquals("https://app.example/0", entries.getFirst().url());

        monitor.clearLog();
        send(HttpMethod.GET, "https://app.example/big", req -> ok("x".repeat(20_001)));
        String body = monitor.getEntries(null, null, 0).getFirst().responseBody();
        assertEquals("x".repeat(20_000) + "...[truncated]", body);
    }

    @Test
    void aLimitReturnsTheNewestEntriesInOrder() {
        monitor.startCapture(null);
        for (int i = 1; i <= 5; i++) {
            send(HttpMethod.GET, "https://app.example/" + i, req -> ok(""));
        }

        assertEquals(List.of("https://app.example/4", "https://app.example/5"),
                monitor.getEntries(null, null, 2).stream().map(NetworkMonitor.NetworkEntry::url).toList());
        assertEquals(List.of(1L, 2L, 3L, 4L, 5L),
                monitor.getEntries(null, null, 0).stream().map(NetworkMonitor.NetworkEntry::id).toList());
        assertEquals("https://app.example/3", monitor.getEntry(3).url());
        assertEquals(null, monitor.getEntry(99));
    }

    @Test
    void eachRequestIsTaggedWithTheStepBeforeItAndCanBeFilteredByIt() {
        AtomicReference<AutoWaiter.Step> step = new AtomicReference<>(AutoWaiter.Step.NONE);
        monitor.setStepSource(step::get);
        monitor.startCapture(null);

        send(HttpMethod.GET, "https://app.example/boot", req -> ok(""));
        step.set(new AutoWaiter.Step(1, "click By.id: save", -1));
        send(HttpMethod.POST, "https://app.example/api/save", req -> ok(""));
        step.set(new AutoWaiter.Step(1, "click By.id: save", System.currentTimeMillis() - 2_000));
        send(HttpMethod.GET, "https://app.example/api/poll", req -> ok(""));
        step.set(new AutoWaiter.Step(2, "navigate https://app.example/next", -1));
        send(HttpMethod.GET, "https://app.example/next", req -> new HttpResponse().setStatus(500));

        List<NetworkMonitor.NetworkEntry> all = monitor.getEntries(NetworkMonitor.NetworkFilter.ALL);
        NetworkMonitor.NetworkEntry boot = all.get(0);
        assertEquals(0, boot.step());
        assertEquals(null, boot.action());
        assertEquals(null, boot.msAfterStep());
        NetworkMonitor.NetworkEntry save = all.get(1);
        assertEquals(1, save.step());
        assertEquals("click By.id: save", save.action());
        assertEquals(null, save.msAfterStep(), "started while the step ran");
        assertTrue(all.get(2).msAfterStep() >= 2_000, String.valueOf(all.get(2).msAfterStep()));

        assertEquals(2, monitor.getEntries(new NetworkMonitor.NetworkFilter(null, null, null, 1, null)).size());
        assertEquals(3, monitor.getEntries(new NetworkMonitor.NetworkFilter(null, null, null, null, 1)).size());
        assertEquals("https://app.example/next",
                monitor.getEntries(new NetworkMonitor.NetworkFilter(null, null, 500, null, null)).getFirst().url());
    }

    @Test
    void credentialHeadersAreMaskedUnlessTurnedOff() {
        monitor.startCapture(null);
        sendWithHeaders("https://app.example/api/me", Map.of("Authorization", "Bearer abc", "Accept", "*/*"),
                new HttpResponse().setStatus(200).setHeader("Set-Cookie", "sid=1"));
        monitor.setMaskSecrets(false);
        sendWithHeaders("https://app.example/api/me", Map.of("Authorization", "Bearer abc"),
                new HttpResponse().setStatus(200));

        List<NetworkMonitor.NetworkEntry> entries = monitor.getEntries(NetworkMonitor.NetworkFilter.ALL);
        assertEquals(NetworkMonitor.MASKED, header(entries.get(0).requestHeaders(), "Authorization"));
        assertEquals("*/*", header(entries.get(0).requestHeaders(), "Accept"));
        assertEquals(NetworkMonitor.MASKED, header(entries.get(0).responseHeaders(), "Set-Cookie"));
        assertEquals("Bearer abc", header(entries.get(1).requestHeaders(), "Authorization"));
    }

    @Test
    void binaryBodiesAreNotRecorded() {
        assertEquals("[image/png body not recorded]", NetworkMonitor.body("image/png", () -> "\u0089PNG"));
        assertEquals("{\"a\":1}", NetworkMonitor.body("application/json; charset=utf-8", () -> "{\"a\":1}"));
        assertEquals("a=1", NetworkMonitor.body("application/x-www-form-urlencoded", () -> "a=1"));
        assertEquals("plain", NetworkMonitor.body(null, () -> "plain"));
    }

    @Test
    void theSinkGetsEveryEntryAndIsClosedWithTheMonitor() {
        List<NetworkMonitor.NetworkEntry> received = new ArrayList<>();
        AtomicInteger closed = new AtomicInteger();
        monitor.startCapture(null);
        monitor.setSink(new NetworkMonitor.Sink() {
            @Override
            public void accept(NetworkMonitor.NetworkEntry entry) {
                received.add(entry);
                throw new IllegalStateException("disk full");
            }

            @Override
            public void close() {
                closed.incrementAndGet();
            }
        });

        HttpResponse response = send(HttpMethod.GET, "https://app.example/a", req -> ok("a"));
        monitor.close();

        assertEquals("a", response.contentAsString(), "a failing sink doesn't fail the request");
        assertEquals(List.of("https://app.example/a"), received.stream().map(NetworkMonitor.NetworkEntry::url).toList());
        assertEquals(1, closed.get());
    }

    @Test
    void inFlightRequestsAreCountedEvenWhenTheyFail() {
        monitor.armTracking();
        AtomicInteger pendingDuringRequest = new AtomicInteger(-1);

        assertThrows(IllegalStateException.class, () -> send(HttpMethod.GET, "https://app.example/", req -> {
            pendingDuringRequest.set(monitor.getPendingRequestCount());
            throw new IllegalStateException("connection reset");
        }));

        assertEquals(1, pendingDuringRequest.get());
        assertEquals(0, monitor.getPendingRequestCount());
    }

    @Test
    void waitForNetworkIdleReturnsOnceQuietAndTimesOutWhileARequestHangs() throws Exception {
        monitor.waitForNetworkIdle(50, 5);

        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Thread request = new Thread(() -> send(HttpMethod.GET, "https://app.example/slow", req -> {
            started.countDown();
            await(release);
            return ok("done");
        }));
        request.start();
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS));

            RuntimeException e = assertThrows(RuntimeException.class, () -> monitor.waitForNetworkIdle(50, 1));

            assertTrue(e.getMessage().contains("1 request(s) still in flight"), e.getMessage());
        } finally {
            release.countDown();
            request.join(5_000);
        }
        monitor.waitForNetworkIdle(50, 5);
    }

    private HttpResponse send(HttpMethod method, String url, HttpHandler network) {
        return send(method, url, network, null);
    }

    private HttpResponse send(HttpMethod method, String url, HttpHandler network, String body) {
        HttpRequest request = new HttpRequest(method, url);
        if (body != null) {
            request.setContent(Contents.utf8String(body));
        }
        return filter.apply(network).execute(request);
    }

    private void sendWithHeaders(String url, Map<String, String> headers, HttpResponse response) {
        HttpRequest request = new HttpRequest(HttpMethod.GET, url);
        headers.forEach((name, value) -> request.addHeader(name, value));
        filter.apply(req -> response).execute(request);
    }

    private static String header(Map<String, String> headers, String name) {
        return headers.entrySet().stream().filter(e -> e.getKey().equalsIgnoreCase(name))
                .map(Map.Entry::getValue).findFirst().orElse(null);
    }

    private static HttpResponse ok(String body) {
        return new HttpResponse().setStatus(200).setContent(Contents.utf8String(body));
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
