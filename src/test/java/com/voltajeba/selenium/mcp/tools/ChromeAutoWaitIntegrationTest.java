package com.voltajeba.selenium.mcp.tools;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.openqa.selenium.By;
import org.openqa.selenium.JavascriptExecutor;
import org.openqa.selenium.TimeoutException;
import org.openqa.selenium.WebDriver;
import com.voltajeba.selenium.mcp.webdriver.AutoWaitSettings;
import com.voltajeba.selenium.mcp.webdriver.BrowserOptions;
import com.voltajeba.selenium.mcp.webdriver.Tools;
import com.voltajeba.selenium.mcp.webdriver.WaitRecord;

import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.InetSocketAddress;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The session-wide auto-waits against a real headless Chrome, and the generated {@code Waits} helper
 * compiled and run against the same page. Opt-in like {@link ChromeIntegrationTest}:
 * {@code mvn test -Dselenium.it=true}.
 */
@EnabledIfSystemProperty(named = "selenium.it", matches = "true")
class ChromeAutoWaitIntegrationTest {

    private static final String PAGE = """
            <!doctype html><html><head><link rel="icon" href="data:,"><title>waits</title>
            <style>
              #box { opacity: 0; transition: opacity 400ms; }
              #box.on { opacity: 1; }
              #spinner { width: 10px; height: 10px; animation: spin 1s linear infinite; }
              @keyframes spin { to { transform: rotate(360deg); } }
              #field { border: 1px solid gray; transition: box-shadow 300ms, border-color 300ms; }
              #field.typed { box-shadow: 0 0 0 3px blue; border-color: blue; }
              #blip { opacity: 0; transition: opacity 100ms; }
              #blip.on { opacity: 1; }
            </style></head><body>
              <input id="field" oninput="this.classList.add('typed')">
              <button id="flash" onclick="document.getElementById('blip').classList.add('on')">Flash</button>
              <div id="blip">blip</div>
              <button id="load" onclick="setTimeout(() => fetch('/api/slow').then(r => r.text())
                  .then(t => document.getElementById('out').textContent = t), 50)">Load</button>
              <button id="hang" onclick="fetch('/api/hang?token=secret')">Hang</button>
              <button id="fade" onclick="document.getElementById('box').classList.add('on')">Fade</button>
              <input id="search" oninput="clearTimeout(window.debounce);
                  window.debounce = setTimeout(() => fetch('/api/suggest?q=' + this.value), 900)">
              <button id="alertLater" onclick="setTimeout(() => alert('late'), 900)">Alert later</button>
              <button id="nothing">Nothing</button>
              <button id="route" onclick="location.hash = '#/app/home'">Route</button>
              <button id="routeLater" onclick="fetch('/api/slow').then(() => location.hash = '#/later')">Later</button>
              <div id="box">box</div>
              <div id="spinner"></div>
              <div id="out"></div>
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
            try {
                if (path.equals("/api/slow")) {
                    Thread.sleep(600);
                } else if (path.equals("/api/hang")) {
                    Thread.sleep(2500);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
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
        tools.clearWaitRecords();
    }

    @Test
    void withoutAWaitStrategyNothingIsWaitedFor() {
        tools.click(By.id("load"));

        assertEquals("", tools.getText(By.id("out")));
        assertEquals(null, tools.getLastWaitRecord());
    }

    @Test
    void theNetworkWaitCoversARequestTheActionSetsOffAMomentLater() {
        tools.setAutoWait(settings(0, 300, 0, List.of()));

        tools.click(By.id("load"));

        assertEquals("ok", tools.getText(By.id("out")));
        WaitRecord record = tools.getLastWaitRecord();
        assertEquals(1, record.requests());
        assertTrue(record.networkWaited().toMillis() >= 600, record.toString());
        assertFalse(record.networkTimedOut());
        assertFalse(record.trackerLate());
    }

    @Test
    void theAnimationWaitLetsATransitionFinishButIgnoresSpinners() {
        tools.setAutoWait(settings(0, 0, 200, List.of()));

        tools.click(By.id("fade"));

        assertEquals("1", tools.getCssValue(By.id("box"), "opacity"));
        WaitRecord record = tools.getLastWaitRecord();
        assertTrue(record.animations() >= 1, record.toString());
        assertTrue(record.needsWait(), "a fade-in is what a click right after it would trip over");
        assertFalse(record.animationTimedOut(), "the infinite spinner should not keep the page busy");
    }

    @Test
    void aRestyleOnlyTransitionNeedsNoWait() {
        tools.setAutoWait(settings(0, 0, 200, List.of()));

        tools.sendKeys(By.id("field"), "abc");

        // the ring is mid-transition: the step no longer waits for it to finish
        assertFalse("none".equals(tools.getCssValue(By.id("field"), "box-shadow")), "the focus ring should have started");
        WaitRecord record = tools.getLastWaitRecord();
        assertEquals(0, record.animations(), record.toString());
        assertFalse(record.needsWait(), record.toString());
    }

    @Test
    void aTransitionShorterThanANextCallNeedsNoWait() {
        tools.setAutoWait(settings(0, 0, 200, List.of()));

        tools.click(By.id("flash"));

        WaitRecord record = tools.getLastWaitRecord();
        assertEquals(0, record.animations(), record.toString());
        assertFalse(record.needsWait(), record.toString());
    }

    @Test
    void theWaitsHelperIgnoresRestyleOnlyTransitionsToo(@TempDir Path dir) throws Exception {
        compileHelper(dir, settings(0, 300, 200, List.of()));
        Tools own = sessions.open("restyle", t -> t.openBrowser("chrome", new BrowserOptions(true, false, "800x600", null)));
        WebDriver driver = own.getDriver();
        driver.get(baseUrl + "/");
        try (URLClassLoader loader = new URLClassLoader(new URL[]{dir.toUri().toURL()}, getClass().getClassLoader())) {
            Class<?> waits = loader.loadClass("Waits");
            waits.getMethod("install", WebDriver.class).invoke(null, driver);
            driver.findElement(By.id("field")).sendKeys("abc");
            waits.getMethod("animationsIdle", WebDriver.class).invoke(null, driver);

            Object status = ((JavascriptExecutor) driver).executeScript("return window.__seleniumMcpWait.status(0, 0);");
            assertEquals(0L, ((Map<?, ?>) status).get("animations"), String.valueOf(status));
        } finally {
            sessions.close("restyle");
        }
    }

    private static void compileHelper(Path dir, AutoWaitSettings settings) throws Exception {
        Files.writeString(dir.resolve("Waits.java"), tools.generateWaitsHelper(settings));
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        int status = compiler.run(null, null, null, "-classpath", System.getProperty("java.class.path"),
                "-d", dir.toString(), dir.resolve("Waits.java").toString());
        assertEquals(0, status, "generated Waits helper did not compile");
    }

    @Test
    void anActionThatSetsOffNothingNeedsNoWait() {
        tools.setAutoWait(settings(0, 200, 200, List.of()));

        String result = new BrowserTools(sessions).click("id", "nothing", null, null, null);

        assertEquals("Clicked element located by id=nothing\n[java] driver.findElement(By.id(\"nothing\")).click();", result);
        assertFalse(tools.getLastWaitRecord().needsWait());
    }

    @Test
    void aRouteChangeIsReportedWithItsWait() {
        String result = new BrowserTools(sessions).click("id", "route", null, null, null);

        assertTrue(result.contains("\n[url] URL changed to " + baseUrl + "/#/app/home. To wait for it, or check "
                + "it, in the test: new WebDriverWait(driver, Duration.ofSeconds(10))"
                + ".until(ExpectedConditions.urlContains(\"#/app/home\"));"), result);
    }

    @Test
    void aRouteThatFollowsAResponseIsSeenOnlyOnceTheNetworkWaitCoversIt() {
        tools.click(By.id("routeLater"));
        assertEquals(null, tools.getLastUrlChange(), "under NONE the step returns before the route changes");

        tools.navigateTo(baseUrl + "/");
        tools.setAutoWait(settings(0, 300, 0, List.of()));
        tools.click(By.id("routeLater"));

        assertEquals(baseUrl + "/#/later", tools.getLastUrlChange().to());
    }

    @Test
    void aRouteThatChangesAfterTheStepReturnedIsReportedWithTheNextAction() throws Exception {
        BrowserTools browser = new BrowserTools(sessions);
        assertFalse(browser.click("id", "routeLater", null, null, null).contains("[url]"));
        Thread.sleep(900);

        String failed = browser.click("id", "missing", null, null, 0);
        assertTrue(failed.contains("\n[url] After step 1 (click By.id: routeLater) returned, the URL changed to "
                + baseUrl + "/#/later - that step's effect, not this one's."), failed);
        assertTrue(failed.contains("ExpectedConditions.urlContains(\"#/later\")"), failed);
        assertFalse(browser.click("id", "nothing", null, null, null).contains("[url]"), "reported once");
    }

    @Test
    void switchingToAnotherTabIsNotReportedAsAUrlChange() {
        String first = tools.getWindowHandle();
        tools.click(By.id("nothing"));
        tools.openNewTab();
        try {
            tools.navigateTo(baseUrl + "/other");
            tools.switchToWindow(first);

            String result = new BrowserTools(sessions).click("id", "nothing", null, null, null);

            assertFalse(result.contains("[url]"), result);
        } finally {
            tools.getWindowHandles().stream().filter(h -> !h.equals(first)).forEach(h -> {
                tools.switchToWindow(h);
                tools.closeCurrentWindow();
            });
            tools.switchToWindow(first);
        }
    }

    @Test
    void anAlertThatOpensWhileTheStepSettlesStaysOpen() {
        int kept = 0;
        for (int i = 0; i < 5; i++) {
            tools.setAutoWait(AutoWaitSettings.NONE);
            tools.navigateTo(baseUrl + "/");
            tools.setAutoWait(settings(0, 1500, 200, List.of()));

            String result = new BrowserTools(sessions).click("id", "alertLater", null, null, null);

            assertTrue(result.contains(".until(ExpectedConditions.alertIsPresent());"), result);
            assertFalse(result.contains("Waits.networkIdle(driver)"), result);
            // it can still open in the few ms between the check for one and the poll; the result then says so
            boolean open = tools.isAlertPresent();
            assertEquals(open, result.contains("alert is still open"), result);
            if (open) {
                kept++;
                assertEquals("late", tools.getAlertText());
                tools.acceptAlert();
            }
        }
        // how often depends on how busy the machine is; before the check was added, no alert survived
        assertTrue(kept > 0, "alerts kept: " + kept + " of 5");
    }

    @Test
    void aNavigateThatLandsWhereItWasSentHasNoUrlNote() {
        String result = new BrowserTools(sessions).navigate(baseUrl + "/other");

        assertFalse(result.contains("[url]"), result);
        assertEquals(baseUrl + "/other", tools.getLastUrlChange().to());
    }

    @Test
    void ignoredUrlsDoNotCountAsNetworkActivity() {
        tools.setAutoWait(settings(0, 200, 0, List.of("/api/slow")));

        tools.click(By.id("load"));

        WaitRecord record = tools.getLastWaitRecord();
        assertEquals(0, record.requests());
        assertTrue(record.networkWaited().toMillis() < 600, record.toString());
    }

    @Test
    void aNetworkTimeoutCarriesOnAndSaysWhatWasBusy() {
        tools.setAutoWait(new AutoWaitSettings(Duration.ZERO, Duration.ofMillis(200), Duration.ofSeconds(1),
                Duration.ZERO, AutoWaitSettings.DEFAULT_TIMEOUT, List.of()));

        String result = new BrowserTools(sessions).click("id", "hang", null, null, null);

        WaitRecord record = tools.getLastWaitRecord();
        assertTrue(record.networkTimedOut(), record.toString());
        assertEquals(1, record.pending());
        assertTrue(result.contains("still busy when the wait timed out after"), result);
        assertEquals(List.of("/api/hang"), record.pendingUrls());
        assertTrue(result.contains("(1 request(s) in flight: /api/hang)"), result);
        assertTrue(result.contains("ignoreUrls=\"/api/hang\""), result);
        assertFalse(result.contains("secret"), result);
        // the Waits helper's networkIdle would time out on /api/hang too, so it must not be prescribed
        assertFalse(result.contains("follow this step with:"), result);
        assertTrue(result.contains("Waits.clickable(driver, <locator>, Duration.ofSeconds(2))"), result);
        assertTrue(result.contains("\n[java] driver.findElement(By.id(\"hang\")).click(); // then wait for the element "
                + "the next step uses, see [auto-wait]\n"), result);
    }

    @Test
    void theImplicitWaitIsSeleniumsOwn() {
        tools.setAutoWait(settings(2, 0, 0, List.of()));
        tools.executeScript("setTimeout(() => { var b = document.createElement('button'); b.id = 'late';"
                + " document.body.appendChild(b); }, 500)");

        tools.click(By.id("late"));

        assertEquals(Duration.ofSeconds(2), tools.getDriver().manage().timeouts().getImplicitWaitTimeout());
    }

    @Test
    void theReportListsTheStepsThatNeedAWait() {
        tools.setAutoWait(settings(0, 300, 200, List.of()));
        tools.click(By.id("nothing"));
        tools.click(By.id("load"));
        tools.click(By.id("fade"));

        String report = new WaitTools(sessions).getWaitReport(true);

        assertTrue(report.contains("2 of 3 recorded action(s) need a wait"), report);
        assertTrue(report.contains("2. click By.id: load - set off 1 request(s)"), report);
        assertTrue(report.contains("3. click By.id: fade - set off"), report);
        assertTrue(tools.getWaitRecords().isEmpty());
    }

    @Test
    void aDebouncedRequestIsReportedWithTheStepThatSetItOff() throws Exception {
        tools.setAutoWait(settings(0, 200, 0, List.of()));

        tools.sendKeys(By.id("search"), "abc");
        assertFalse(tools.getLastWaitRecord().needsWait(), "the step returns before the debounce fires");
        Thread.sleep(1200);
        tools.click(By.id("nothing"));

        String report = new WaitTools(sessions).getWaitReport(false);
        assertTrue(report.contains("1 of 2 recorded action(s) need a wait"), report);
        assertTrue(report.contains("search - 1 request(s) started after it returned: /api/suggest ("), report);
        assertFalse(report.contains("q=abc"), report);
    }

    @Test
    void theLastStepsLateRequestIsReadWhenTheReportIsBuilt() throws Exception {
        tools.setAutoWait(settings(0, 200, 0, List.of()));
        tools.sendKeys(By.id("search"), "abc");
        Thread.sleep(1200);

        List<WaitRecord> records = tools.getWaitRecords();

        assertEquals("/api/suggest", records.getLast().lateRequests().getFirst().url());
        assertEquals(records, tools.getWaitRecords());
    }

    @Test
    void aPageLoadAfterTheStepLeavesNoLateRequests() throws Exception {
        tools.setAutoWait(settings(0, 200, 0, List.of()));
        tools.click(By.id("nothing"));

        tools.getDriver().navigate().refresh();
        tools.getDriver().findElement(By.id("search")).sendKeys("abc");
        Thread.sleep(1200);

        assertEquals(List.of(), tools.getWaitRecords().getLast().lateRequests());
    }

    @Test
    void buildingTheReportLeavesAnOpenAlertOpen() throws Exception {
        tools.setAutoWait(settings(0, 200, 0, List.of()));
        tools.click(By.id("alertLater"));
        Thread.sleep(1200);

        new WaitTools(sessions).getWaitReport(false);

        assertEquals("late", tools.getDriver().switchTo().alert().getText());
        tools.getDriver().switchTo().alert().accept();
    }

    @Test
    void closingPointsToAnUnchangedReportInsteadOfRepeatingIt() {
        Tools closing = sessions.open("closing",
                t -> t.openBrowser("chrome", new BrowserOptions(true, false, "800x600", null)));
        WaitTools waits = new WaitTools(sessions);
        try {
            closing.setAutoWait(settings(0, 300, 200, List.of()));
            closing.navigateTo(baseUrl + "/");
            closing.click(By.id("load"));
            String report = waits.getWaitReport(false);
            assertTrue(report.contains("click By.id: load - set off 1 request(s)"), report);

            String unchanged = BrowserTools.pendingReport(closing, sessions.lastWaitReport(closing));
            assertTrue(unchanged.contains("unchanged since getWaitReport returned it (1 of 2 recorded step(s)"),
                    unchanged);
            assertFalse(unchanged.contains("click By.id: load"), unchanged);

            closing.click(By.id("fade"));
            String changed = BrowserTools.pendingReport(closing, sessions.lastWaitReport(closing));
            assertTrue(changed.contains("which closing discards:\n"), changed);
            assertTrue(changed.contains("click By.id: fade - set off"), changed);

            waits.getWaitReport(false);
            String closed = new BrowserTools(sessions).closeBrowser("closing", null);
            assertTrue(closed.startsWith("Browser closed.\nThe session's wait report is unchanged since getWaitReport"),
                    closed);
            assertNull(sessions.lastWaitReport(closing));
        } finally {
            if (sessions.has("closing")) sessions.close("closing");
        }
    }

    @Test
    void theGeneratedWaitsHelperWaitsLikeTheSession(@TempDir Path dir) throws Exception {
        compileHelper(dir, settings(0, 300, 200, List.of()));

        // A browser of its own, so the helper's tracker registration doesn't outlive this test in the shared one.
        Tools own = sessions.open("helper", t -> t.openBrowser("chrome", new BrowserOptions(true, false, "800x600", null)));
        WebDriver driver = own.getDriver();
        driver.get(baseUrl + "/");
        try (URLClassLoader loader = new URLClassLoader(new URL[]{dir.toUri().toURL()}, getClass().getClassLoader())) {
            Class<?> waits = loader.loadClass("Waits");
            Method install = waits.getMethod("install", WebDriver.class);
            Method afterAction = waits.getMethod("afterAction", WebDriver.class);
            install.invoke(null, driver);

            driver.findElement(By.id("load")).click();
            afterAction.invoke(null, driver);
            assertEquals("ok", driver.findElement(By.id("out")).getText());

            driver.findElement(By.id("fade")).click();
            afterAction.invoke(null, driver);
            assertEquals("1", driver.findElement(By.id("box")).getCssValue("opacity"));

            driver.navigate().refresh();
            driver.findElement(By.id("load")).click();
            waits.getMethod("networkIdle", WebDriver.class).invoke(null, driver);
            assertEquals("ok", driver.findElement(By.id("out")).getText(), "the tracker should survive a reload");

            driver.findElement(By.id("hang")).click();
            Method networkIdle = waits.getMethod("networkIdle", WebDriver.class, long.class, Duration.class);
            InvocationTargetException failure = assertThrows(InvocationTargetException.class,
                    () -> networkIdle.invoke(null, driver, 200L, Duration.ofSeconds(1)));
            assertInstanceOf(TimeoutException.class, failure.getCause());
            String message = failure.getCause().getMessage();
            assertTrue(message.contains("still in flight: [/api/hang]"), message);
            assertFalse(message.contains("secret"), message);
        } finally {
            sessions.close("helper");
        }
    }

    private static AutoWaitSettings settings(int implicitSeconds, long networkIdleMillis, long animationIdleMillis,
                                             List<String> ignoredUrls) {
        return new AutoWaitSettings(Duration.ofSeconds(implicitSeconds), Duration.ofMillis(networkIdleMillis),
                AutoWaitSettings.DEFAULT_TIMEOUT, Duration.ofMillis(animationIdleMillis), AutoWaitSettings.DEFAULT_TIMEOUT,
                ignoredUrls);
    }
}
