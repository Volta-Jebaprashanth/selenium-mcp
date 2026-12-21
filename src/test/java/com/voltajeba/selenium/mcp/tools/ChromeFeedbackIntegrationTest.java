package com.voltajeba.selenium.mcp.tools;

import com.sun.net.httpserver.HttpServer;
import com.voltajeba.selenium.mcp.webdriver.AutoWaitSettings;
import com.voltajeba.selenium.mcp.webdriver.BrowserOptions;
import com.voltajeba.selenium.mcp.webdriver.FeedbackObserver.Message;
import com.voltajeba.selenium.mcp.webdriver.FeedbackObserver.StepFeedback;
import com.voltajeba.selenium.mcp.webdriver.Tools;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.openqa.selenium.By;
import org.openqa.selenium.support.ui.ExpectedConditions;
import org.openqa.selenium.support.ui.WebDriverWait;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The toasts and alerts {@code FeedbackObserver} reports around each action, against a real headless Chrome.
 * Opt-in like {@link ChromeIntegrationTest}: {@code mvn test -Dselenium.it=true}.
 */
@EnabledIfSystemProperty(named = "selenium.it", matches = "true")
class ChromeFeedbackIntegrationTest {

    private static final String PAGE = """
            <!doctype html><html><head><link rel="icon" href="data:,"><title>feedback</title>
            <style>
              .toast { display: none; }
              .toast.show { display: block; }
              .wrap { visibility: hidden; }
              .wrap.show { visibility: visible; }
              #faded { opacity: 0; transition: opacity 200ms, visibility 200ms 150ms; }
              #faded.show { opacity: 1; }
            </style>
            <script>
              function toast(text, millis, role) {
                var d = document.createElement('div');
                d.setAttribute('role', role || 'alert');
                d.textContent = text;
                document.body.appendChild(d);
                if (millis) setTimeout(function () { d.remove(); }, millis);
              }
              function spin(html, millis, text) {
                var region = document.getElementById('region');
                region.innerHTML = html;
                setTimeout(function () { region.innerHTML = ''; if (text) toast(text, 0); }, millis);
              }
              function reveal(id, millis) {
                var w = document.getElementById(id);
                w.classList.add('show');
                if (millis) setTimeout(function () { w.classList.remove('show'); }, millis);
              }
            </script></head><body>
              <button id="blink" onclick="toast('Saved Successfully', 300)">Blink</button>
              <button id="stay" onclick="toast('Record kept', 0, 'status')">Stay</button>
              <button id="later" onclick="fetch('/api/slow').then(function () { toast('Saved after request', 3000); })">Later</button>
              <button id="show" onclick="document.getElementById('batchToast').classList.add('show')">Show</button>
              <button id="pop" onclick="alert('Sure?')">Pop</button>
              <button id="nothing">Nothing</button>
              <button id="nested" onclick="reveal('plain')">Nested</button>
              <button id="container" onclick="reveal('unmatched')">Container</button>
              <button id="fade" onclick="reveal('faded')">Fade</button>
              <button id="fadeBlink" onclick="reveal('faded', 600)">Fade blink</button>
              <button id="modal" onclick="document.body.classList.toggle('modal-open')">Modal</button>
              <button id="plainSpin" onclick="spin('<div role=status>Loading...</div>', 200)">Plain spin</button>
              <button id="spinSave" onclick="spin('<div class=spinner-border role=status><span>Fetching</span></div>', 200, 'Saved Successfully')">Spin save</button>
              <button id="reuse" onclick="var l = document.getElementById('live'); l.textContent = 'Please wait'; setTimeout(function () { l.textContent = 'Batch saved'; }, 200)">Reuse</button>
              <button id="progress" onclick="spin('<div role=alert>Saved<div role=progressbar class=loader></div></div>', 5000)">Progress</button>
              <div id="region"></div>
              <div id="live" aria-live="polite"></div>
              <div class="alert" id="old">Read-only mode</div>
              <div class="notification wrap" id="plain"><div role="status">Nested saved</div></div>
              <div class="notification-container wrap" id="unmatched"><div role="status">Container saved</div></div>
              <div class="notification wrap" id="faded"><div role="status">Faded saved</div></div>
              <div class="toast" id="batchToast"><strong>Batch</strong><div>Batch 42 created</div></div>
            </body></html>
            """;

    private static HttpServer server;
    private static BrowserSessions sessions;
    private static Tools tools;
    private static String baseUrl;

    @BeforeAll
    static void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            if (path.equals("/api/slow")) {
                try {
                    Thread.sleep(600);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            byte[] body = (path.startsWith("/api") ? "ok" : PAGE).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", path.startsWith("/api") ? "text/plain" : "text/html");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        sessions = new BrowserSessions(5);
        tools = sessions.open(BrowserSessions.DEFAULT_SESSION,
                t -> t.openBrowser("chrome", new BrowserOptions(true, false, "800x600", null)));
    }

    @AfterAll
    static void stop() {
        if (sessions != null) sessions.closeAll();
        if (server != null) server.stop(0);
    }

    @BeforeEach
    void load() {
        tools.setAutoWait(AutoWaitSettings.NONE);
        tools.navigateTo(baseUrl + "/");
        tools.consumeStepFeedback();
    }

    @Test
    void aMessageShownDuringTheStepIsReportedStillShown() {
        tools.click(By.id("stay"));

        StepFeedback feedback = tools.consumeStepFeedback();
        Message message = only(feedback.during());
        assertEquals("Record kept", message.text());
        assertEquals("[role='status']", message.css());
        assertTrue(message.stillShown());
        assertTrue(feedback.afterPrevious().isEmpty());
        assertNull(tools.consumeStepFeedback(), "each step's feedback is handed over once");
    }

    @Test
    void aMessageGoneBeforeTheStepReturnedIsReportedGone() {
        tools.setAutoWait(settings(500));

        tools.click(By.id("blink"));

        Message message = only(tools.consumeStepFeedback().during());
        assertEquals("Saved Successfully", message.text());
        assertFalse(message.stillShown());
        assertTrue(message.shownMillis() >= 250 && message.shownMillis() < 1500, message.toString());
    }

    @Test
    void aMessageAfterTheStepReturnedIsReportedWithTheNextStep() {
        tools.click(By.id("later"));
        assertTrue(tools.consumeStepFeedback().isEmpty(), "with no wait strategy the step returns before the response");
        new WebDriverWait(tools.getDriver(), Duration.ofSeconds(5))
                .until(ExpectedConditions.textToBePresentInElementLocated(By.cssSelector("[role='alert']"), "Saved"));

        String result = new BrowserTools(sessions).click("id", "nothing", null, null, null);

        assertTrue(result.contains("(click By.id: later) returned, the page showed div \"Saved after request\""), result);
        assertTrue(result.contains("that step's feedback, not this one's"), result);
        assertTrue(result.contains("textToBePresentInElementLocated(By.cssSelector(\"[role='alert']\"), "
                + "\"Saved after request\")"), result);
    }

    @Test
    void aNetworkWaitBringsTheMessageIntoTheStepThatCausedIt() {
        tools.setAutoWait(settings(300));

        tools.click(By.id("later"));

        Message message = only(tools.consumeStepFeedback().during());
        assertEquals("Saved after request", message.text());
        assertTrue(message.afterMillis() >= 500, message.toString());
    }

    @Test
    void anExistingToastShownByAClassChangeIsReported() {
        tools.click(By.id("show"));

        Message message = only(tools.consumeStepFeedback().during());
        assertEquals("#batchToast", message.css());
        assertEquals("Batch Batch 42 created", message.text());
        assertEquals("Batch", message.firstLine());
    }

    @Test
    void aToastNestedInAWrapperRevealedLaterIsReported() {
        tools.click(By.id("nested"));

        Message message = only(tools.consumeStepFeedback().during());
        assertEquals("Nested saved", message.text());
        assertEquals("[role='status']", message.css(), "the innermost message, not its wrapper");

        tools.click(By.id("container"));

        assertEquals("Container saved", only(tools.consumeStepFeedback().during()).text(),
                "the wrapper needn't be a feedback element itself");
    }

    @Test
    void aNestedToastRevealedByATransitionIsReported() {
        tools.setAutoWait(settings(500));

        tools.click(By.id("fade"));

        Message message = only(tools.consumeStepFeedback().during());
        assertEquals("Faded saved", message.text());
        assertTrue(message.stillShown());
    }

    @Test
    void aTransitionedToastThatCameAndWentBetweenStepsIsReportedEachTime() throws InterruptedException {
        for (int i = 0; i < 2; i++) {
            tools.click(By.id("fadeBlink"));
            // usually still hidden here, but a slow step can catch it already
            List<Message> messages = new ArrayList<>(tools.consumeStepFeedback().during());
            Thread.sleep(1300);

            tools.click(By.id("nothing"));

            messages.addAll(tools.consumeStepFeedback().afterPrevious());
            assertEquals("Faded saved", only(messages).text());
        }
    }

    @Test
    void anOldAlertIsNotReportedWhenBodyChangesClass() {
        tools.click(By.id("modal"));
        assertTrue(tools.consumeStepFeedback().isEmpty(), "reported when the page loaded, not again");

        // as on Firefox or an attached browser: the observer arrives after the page has loaded
        tools.executeScript("delete window.__seleniumMcpFeedback;");
        tools.click(By.id("modal"));
        assertTrue(tools.consumeStepFeedback().isEmpty(), "it was on the page before the observer was");

        tools.click(By.id("nested"));
        assertEquals("Nested saved", only(tools.consumeStepFeedback().during()).text(), "new messages still are");
    }

    @Test
    void aSpinnerIsALoadingIndicatorAndTheToastAfterItIsNot() {
        tools.setAutoWait(settings(500));

        tools.click(By.id("plainSpin"));
        Message plain = only(tools.consumeStepFeedback().during());
        assertTrue(plain.isLoading(), "recognised by its text: " + plain);
        assertEquals("[role='status']", plain.css());

        tools.click(By.id("spinSave"));
        List<Message> messages = tools.consumeStepFeedback().during();
        assertEquals(2, messages.size(), messages.toString());
        assertTrue(messages.get(0).isLoading(), "recognised by its class: " + messages);
        assertEquals(".spinner-border", messages.get(0).css());
        assertFalse(messages.get(1).isLoading(), messages.toString());
        assertEquals("Saved Successfully", messages.get(1).text());
    }

    @Test
    void aLiveRegionThatGoesFromLoadingToItsResultReportsBoth() {
        tools.setAutoWait(settings(500));

        tools.click(By.id("reuse"));

        List<Message> messages = tools.consumeStepFeedback().during();
        assertEquals(2, messages.size(), messages.toString());
        assertTrue(messages.get(0).isLoading() && !messages.get(0).stillShown(), messages.toString());
        assertEquals("Batch saved", messages.get(1).text());
        assertFalse(messages.get(1).isLoading());
        assertTrue(messages.get(1).stillShown());
        assertTrue(messages.get(1).afterMillis() >= 150, "timed from the result, not the indicator: " + messages);
    }

    @Test
    void aToastWithAProgressBarIsNotALoadingIndicator() {
        tools.click(By.id("progress"));

        assertFalse(only(tools.consumeStepFeedback().during()).isLoading());
    }

    @Test
    void theSpinnerAdviceIsGivenOnceAndNeverAsksForItToAppear() {
        try (Session own = new Session()) {
            String first = own.browser.click("id", "plainSpin", null, null, null);
            assertTrue(first.contains("invisibilityOfElementLocated(By.cssSelector(\"[role='status']\"))"), first);
            assertFalse(first.contains("textToBePresent"), first);

            String again = own.browser.click("id", "plainSpin", null, null, null);
            assertFalse(again.contains("[feedback]"), again);

            String saved = own.browser.click("id", "spinSave", null, null, null);
            assertTrue(saved.contains("textToBePresentInElementLocated(By.cssSelector(\"[role='alert']\"), "
                    + "\"Saved Successfully\")"), saved);
            assertFalse(saved.contains("invisibilityOfElementLocated"), saved);
        }
    }

    /** A browser of its own, for what is said once per session. */
    private static final class Session implements AutoCloseable {
        private final BrowserSessions sessions = new BrowserSessions(1);
        private final BrowserTools browser = new BrowserTools(sessions);

        private Session() {
            Tools own = sessions.open(BrowserSessions.DEFAULT_SESSION,
                    t -> t.openBrowser("chrome", new BrowserOptions(true, false, "800x600", null)));
            own.setAutoWait(settings(500));
            own.navigateTo(baseUrl + "/");
            own.consumeStepFeedback();
        }

        @Override
        public void close() {
            sessions.closeAll();
        }
    }

    @Test
    void anAlertTheStepOpensIsLeftForTheTestToAnswer() {
        for (AutoWaitSettings settings : List.of(AutoWaitSettings.NONE, settings(300))) {
            tools.setAutoWait(settings);

            tools.click(By.id("pop"));

            assertEquals("Sure?", tools.getAlertText(), "checking the page would have dismissed the alert");
            tools.acceptAlert();
            assertEquals("Pop", tools.getText(By.id("pop")), "the page is usable again");
        }
    }

    private static Message only(List<Message> messages) {
        assertEquals(1, messages.size(), messages.toString());
        return messages.getFirst();
    }

    private static AutoWaitSettings settings(long networkIdleMillis) {
        return new AutoWaitSettings(Duration.ZERO, Duration.ofMillis(networkIdleMillis), AutoWaitSettings.DEFAULT_TIMEOUT,
                Duration.ZERO, AutoWaitSettings.DEFAULT_TIMEOUT, List.of());
    }
}
