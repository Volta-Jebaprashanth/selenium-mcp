package com.voltajeba.selenium.mcp.tools;

import com.sun.net.httpserver.HttpServer;
import com.voltajeba.selenium.mcp.webdriver.AutoWaitSettings;
import com.voltajeba.selenium.mcp.webdriver.BrowserOptions;
import com.voltajeba.selenium.mcp.webdriver.FieldObserver.Change;
import com.voltajeba.selenium.mcp.webdriver.FieldObserver.StepFields;
import com.voltajeba.selenium.mcp.webdriver.Tools;
import com.voltajeba.selenium.mcp.webdriver.WaitRecord;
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
import java.util.List;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The form fields {@code FieldObserver} reports the page changed around each action, against a real headless
 * Chrome. Opt-in like {@link ChromeIntegrationTest}: {@code mvn test -Dselenium.it=true}.
 */
@EnabledIfSystemProperty(named = "selenium.it", matches = "true")
class ChromeFieldsIntegrationTest {

    private static final By BATCH_NO = By.id("batchNo");

    private static final String PAGE = """
            <!doctype html><html><head><link rel="icon" href="data:,"><title>fields</title>
            <script>
              function $(id) { return document.getElementById(id); }
              function set(values) { for (var id in values) $(id).value = values[id]; }
              function rerender(id, value) {
                var fresh = $(id).cloneNode();
                fresh.value = value;
                $(id).replaceWith(fresh);
              }
            </script></head><body>
              <input id="prefix" onblur="if (this.value) fetch('/api/next').then(function () { set({batchNo: 'C104312'}); })">
              <input id="batchNo">
              <select id="status" onchange="set({note: 'Status set'})">
                <option value="">Choose</option><option id="active" value="A">Active</option><option value="F">Future</option>
              </select>
              <textarea id="note"></textarea>
              <input id="amount" value="10">
              <input id="live" oninput="rerender('live', this.value)">
              <input type="password" id="pin">
              <input id="copy">
              <input id="apiToken">
              <div id="popup" style="display:none"><input id="popupField"></div>
              <div id="many"><input id="m1"><input id="m2"><input id="m3"><input id="m4"><input id="m5"><input id="m6"><input id="m7"></div>
              <button id="other">Other</button>
              <button id="secrets" onclick="set({pin: 's3cret-pin', copy: 's3cret-pin', apiToken: 'tok-abc'})">Secrets</button>
              <button id="reveal" onclick="$('pin').type = 'text'; set({pin: 'other-pin'})">Reveal</button>
              <button id="pickActive" onclick="set({status: 'A', amount: '20'})">Pick</button>
              <button id="clear" onclick="set({amount: ''})">Clear</button>
              <button id="replace" onclick="rerender('batchNo', 'R1')">Replace</button>
              <button id="open" onclick="set({popupField: 'Loaded'}); $('popup').style.display = 'block'">Open</button>
              <button id="fillMany" onclick="for (var i = 1; i <= 7; i++) $('m' + i).value = i">Many</button>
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
            boolean api = exchange.getRequestURI().getPath().startsWith("/api");
            if (api) {
                try {
                    Thread.sleep(300);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            byte[] body = (api ? "ok" : PAGE).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", api ? "text/plain" : "text/html");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        sessions = new BrowserSessions(5);
        tools = sessions.open(BrowserSessions.DEFAULT_SESSION,
                t -> t.openBrowser("chrome", new BrowserOptions(true, false, "1000x800", null)));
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
        tools.clearWaitRecords();
    }

    @Test
    void aFieldFilledAfterARequestIsReportedWithItsWaitAndInTheReport() {
        tools.setAutoWait(settings(400));
        tools.sendKeys(By.id("prefix"), "C");

        String result = new BrowserTools(sessions).click("id", "other", null, null, null);

        assertTrue(result.contains("[fields] During this step the page itself filled in By.id(\"batchNo\") (was empty, "
                + "now \"C104312\")."), result);
        assertTrue(result.contains("ExpectedConditions.attributeToBeNotEmpty(driver.findElement(By.id(\"batchNo\")), "
                + "\"value\")"), result);
        assertTrue(AutoWaitMessages.report(tools).contains("the page itself filled in By.id(\"batchNo\") -> "));
        new WebDriverWait(tools.getDriver(), Duration.ofSeconds(1))
                .until(ExpectedConditions.attributeToBeNotEmpty(tools.getDriver().findElement(BATCH_NO), "value"));
    }

    @Test
    void withNoWaitItIsReportedWithTheNextStepAndPutDownToTheOneBefore() {
        tools.sendKeys(By.id("prefix"), "C");
        tools.click(By.id("other"));
        assertTrue(fields().during().isEmpty());
        new WebDriverWait(tools.getDriver(), Duration.ofSeconds(5))
                .until(ExpectedConditions.attributeToBe(BATCH_NO, "value", "C104312"));

        String result = new BrowserTools(sessions).click("id", "other", null, null, null);

        assertTrue(result.contains("After step 2 (click By.id: other) returned, the page itself filled in "
                + "By.id(\"batchNo\")"), result);
        List<WaitRecord> changing = tools.getWaitRecords().stream().filter(WaitRecord::changesFields).toList();
        assertEquals(List.of(2), changing.stream().map(WaitRecord::step).toList());
    }

    @Test
    void theFieldAStepActedOnIsLeftOut() {
        tools.sendKeys(By.id("amount"), "5", true);
        assertNothingReported();
        tools.pressKey("BACK_SPACE");
        assertEquals("", tools.getAttribute(By.id("amount"), "value"));
        assertNothingReported();

        tools.selectByValue(By.id("status"), "F");
        assertEquals(List.of(new Change("By.id(\"note\")", true, false, "Status set")), fields().during().listed());
        tools.click(By.id("active"));
        assertEquals("A", tools.getAttribute(By.id("status"), "value"));
        assertNothingReported();
    }

    @Test
    void textTypedIntoAFieldThePageReplacesIsNotReported() {
        tools.sendKeys(By.id("live"), "x");

        assertEquals("x", tools.getAttribute(By.id("live"), "value"));
        assertNothingReported();
    }

    @Test
    void aFieldThePageReplacedIsComparedByItsId() {
        tools.click(By.id("replace"));

        assertEquals(List.of(new Change("By.id(\"batchNo\")", true, false, "R1")), fields().during().listed());
    }

    @Test
    void passwordsAreNeverReportedAndSensitiveValuesNotShown() {
        String result = new BrowserTools(sessions).click("id", "secrets", null, null, null);

        assertTrue(result.contains("filled in By.id(\"copy\") (was empty, value not shown)"), result);
        assertTrue(result.contains("filled in By.id(\"apiToken\") (was empty, value not shown)"), result);
        assertFalse(result.contains("s3cret-pin") || result.contains("tok-abc") || result.contains("By.id(\"pin\")"), result);

        tools.click(By.id("reveal"));
        assertNothingReported();
    }

    @Test
    void changedAndClearedFieldsAreToldApart() {
        tools.click(By.id("pickActive"));
        assertEquals(List.of(new Change("By.id(\"status\")", true, false, "Active"),
                new Change("By.id(\"amount\")", false, false, "20")), fields().during().listed());

        tools.click(By.id("clear"));
        assertEquals(List.of(new Change("By.id(\"amount\")", false, true, "")), fields().during().listed());
    }

    @Test
    void atMostFiveAreListed() {
        tools.click(By.id("fillMany"));

        assertEquals(5, fields().during().listed().size());
        assertEquals(2, fields().during().more());
    }

    @Test
    void whatOnlyBecameVisibleOrAScriptChangedIsNotReported() {
        tools.click(By.id("open"));
        assertNothingReported();

        tools.executeScript("document.getElementById('note').value = 'by the agent'");
        tools.click(By.id("other"));
        assertNothingReported();

        tools.navigateTo(baseUrl + "/?again");
        assertNothingReported();
    }

    private static void assertNothingReported() {
        assertEquals("", FieldNotes.of(fields()));
    }

    private static StepFields fields() {
        return tools.getLastFieldChanges();
    }

    private static AutoWaitSettings settings(long networkIdleMillis) {
        return new AutoWaitSettings(Duration.ZERO, Duration.ofMillis(networkIdleMillis), AutoWaitSettings.DEFAULT_TIMEOUT,
                Duration.ZERO, AutoWaitSettings.DEFAULT_TIMEOUT, List.of());
    }
}
