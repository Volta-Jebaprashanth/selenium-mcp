package com.voltajeba.selenium.mcp.tools;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.ImageContent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.openqa.selenium.By;
import org.openqa.selenium.ElementClickInterceptedException;
import org.openqa.selenium.ScriptTimeoutException;
import com.voltajeba.selenium.mcp.webdriver.BrowserOptions;
import com.voltajeba.selenium.mcp.webdriver.ConsoleLogMonitor;
import com.voltajeba.selenium.mcp.webdriver.LocatorSuggester;
import com.voltajeba.selenium.mcp.webdriver.NetworkMonitor;
import com.voltajeba.selenium.mcp.webdriver.Tools;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Drives a real headless Chrome against a local HTTP server. Opt-in, since it needs Chrome
 * installed: {@code mvn test -Dselenium.it=true}.
 */
@EnabledIfSystemProperty(named = "selenium.it", matches = "true")
class ChromeIntegrationTest {

    // Every page carries an inline icon so Chrome never requests /favicon.ico. Once a network test arms
    // the interceptor it stays armed for the shared browser, and on Linux Chrome never answers Selenium's
    // Fetch.getResponseBody for that browser-initiated request: each page load then stalls on 30s CDP timeouts.
    private static final String PAGE = """
            <!doctype html><html><head><link rel="icon" href="data:,"><title>it</title></head>
            <body style="margin:0">
              <button id="hidden" class="b" style="display:none" onclick="window.clicked='hidden'">h</button>
              <button id="first" class="b" onclick="window.clicked='first'">1</button>
              <button id="second" class="b" onclick="window.clicked='second'">2</button>
              <div style="height:3000px;background:linear-gradient(red,blue)"></div>
            </body></html>
            """;

    private static final String CONTROLS_PAGE = """
            <!doctype html><html><head><link rel="icon" href="data:,"><title>Create Put</title></head><body>
              <button id="save" disabled><span>Create Put</span></button>
              <button id="go"><span class="icon"></span> Go   now </button>
              <input id="nosave" type="submit" value="Don't save">
              <div id="plain">Just text</div>
            </body></html>
            """;

    private static final String OVERLAY_PAGE = """
            <!doctype html><html><head><link rel="icon" href="data:,"><title>overlay</title></head><body>
              <button id="under" onclick="window.clicked='under'">Under</button>
              <div id="overlay" class="loading backdrop" style="position:fixed;inset:0;background:rgba(0,0,0,.3)"></div>
            </body></html>
            """;

    // A trap seen in a real app: a "Saved Successfully" toast over the popup's save icon. A modal backdrop is not transient.
    private static final String TOAST_PAGE = """
            <!doctype html><html><head><link rel="icon" href="data:,"><title>toast</title></head><body>
              <img id="save-button" title="Save" src="data:," onclick="window.clicked='save'"
                   style="position:absolute;top:10px;left:10px;width:40px;height:40px">
              <div class="Toastify__toast" role="alert"
                   style="position:fixed;top:0;left:0;width:300px;height:80px;background:#efe">
                <div class="Toastify__toast-body" style="height:100%">Saved Successfully</div>
              </div>
              <div class="alert" style="position:absolute;top:100px;left:10px">
                <button id="inAlert">Dismiss</button>
              </div>
              <button id="behind" style="position:absolute;top:200px;left:10px">Behind</button>
              <div class="modal-backdrop show"
                   style="position:fixed;top:180px;left:0;right:0;height:80px;background:rgba(0,0,0,.5)"></div>
            </body></html>
            """;

    // A trap seen in a real app: a search panel and a popup both have #jobCode, and By.id finds the one behind first.
    private static final String MODAL_PAGE = """
            <!doctype html><html><head><link rel="icon" href="data:,"><title>modal</title></head><body>
              <div class="card"><input id="jobCode" class="search"></div>
              <div class="modal" role="dialog" style="display:none"><input id="closedField"></div>
              <div id="batch" class="modal fade show" role="dialog" aria-modal="true"
                   style="display:block;position:fixed;inset:0;background:rgba(0,0,0,.5)">
                <div class="modal-dialog" role="document" style="margin:100px auto;width:300px;background:#fff">
                  <div class="modal-header">Batch</div>
                  <input id="jobCode" class="popup">
                </div>
              </div>
            </body></html>
            """;

    // Run 2's traps for getPageElements: an icon whose src is kilobytes of base64, and a menu whose hidden
    // dropdown items come before the visible ones.
    private static final String LONG_ID = "id-" + "x".repeat(250);
    private static final String INSPECT_PAGE = """
            <!doctype html><html><head><link rel="icon" href="data:,"><title>inspect</title></head><body>
              <img id="addNew" title="Add New" alt="Add Button" src="data:image/png;base64,%s">
              <a id="%s" href="/report?%s" title="%s">long</a>
              <ul>
                <li class="item" id="h1" style="display:none">hidden 1</li>
                <li class="item" id="h2" style="visibility:hidden">hidden 2</li>
                <li class="item" id="h3" style="opacity:0">hidden 3</li>
                <li class="item" id="v1">visible 1</li>
                <li class="item" id="v2">visible 2</li>
              </ul>
              <select id="status"><option>F - FUTURE</option><option>A - ACTIVE</option></select>
            </body></html>
            """.formatted("A".repeat(6000), LONG_ID, "q=" + "y".repeat(300), "t".repeat(250));

    // Run 2's toolbar: icons with React-style handlers (no onclick attribute) next to look-alikes that aren't
    // clickable, and a span that only inherits the pointer from its link.
    private static final String ICONS_PAGE = """
            <!doctype html><html><head><link rel="icon" href="data:,"><title>icons</title></head><body>
              <div id="toolbar">
                <img id="save-button" title="Save" src="data:," width="16" height="16" style="cursor:pointer">
                <img id="logo" src="data:," width="16" height="16">
                <span class="fa fa-close" title="Close" style="cursor:pointer">x</span>
                <span class="unnamed" style="cursor:pointer">plain</span>
                <svg aria-label="Delete" width="10" height="10" style="cursor:pointer"></svg>
                <a href="#x"><span title="In link">y</span></a>
              </div>
            </body></html>
            """;

    // Run 1's hand-written locators: icons known only by title/alt, fields by their <label> or placeholder,
    // nav links by text, React-generated ids and classes, and an id repeated in the popup.
    private static final String LOCATE_PAGE = """
            <!doctype html><html><head><link rel="icon" href="data:,"><title>locate</title></head><body>
              <nav><a class="nav-link" href="#l">Labor</a><a class="nav-link" href="#s">Supervisor</a></nav>
              <img class="icon" role="presentation" title="Add New" alt="Add Button" src="data:,">
              <label for="prefix">Batch prefix</label><input id="prefix">
              <label>Job   code <input class="css-1x2y3z" name="job"></label>
              <input placeholder="Search batch" class="form-control">
              <button aria-label="Close dialog" class="x">x</button>
              <input id=":r1:" name="q">
              <button class="btn btn-primary active">Search</button>
              <div id="panel"><button class="btn">Go</button></div>
              <div><button class="btn">Go</button></div>
              <div class="card"><input id="batchNumber"></div>
              <div id="batch" class="modal fade show" role="dialog"
                   style="display:block;position:fixed;top:300px;left:0;width:300px;height:100px;background:#fff">
                <input id="batchNumber">
              </div>
            </body></html>
            """;

    // The benchmark's traps for suggested locators: an id shared with menu buttons, in and outside a dialog, a
    // results grid whose rows have no id or class, and menus whose whole text is their items' run together.
    private static final String REPEATED_PAGE = """
            <!doctype html><html><head><link rel="icon" href="data:,"><title>repeated</title></head><body>
              <div class="filter"><button id="batchNumber" class="opt">C1</button><button id="batchNumber" class="opt">C2</button>
                <input id="batchNumber" class="opt"></div>
              <input id="jobCode" class="opt">
              <table><thead><tr><th>Batch</th><th>Status</th><th>Date</th></tr></thead><tbody>
                <tr><td><button>C104312</button></td><td><a href="#v">View &amp; Edit</a><a href="#d">Delete</a></td><td>F</td></tr>
                <tr><td><button>C104313</button></td><td><a href="#v">View &amp; Edit</a><a href="#d">Delete</a></td><td>F</td></tr>
                <tr><td>Total</td><td>2</td><td>F</td></tr>
                <tr><td>F</td><td>F</td><td>F</td></tr>
              </tbody></table>
              <ul><li>A - ACTIVE</li><li><i></i><span>F - FUTURE</span></li></ul>
              <button><span>Create</span> <span>Put</span></button>
              <select><option>One</option><option>Two</option></select>
              <div onclick="1"><span>Left</span><span>Right</span></div>
              <div class="modal show" role="dialog"
                   style="display:block;position:fixed;top:400px;left:0;width:300px;height:100px;background:#fff">
                <button id="jobCode" class="opt">J1</button><button id="jobCode" class="opt">J2</button>
                <input id="jobCode" class="opt">
              </div>
            </body></html>
            """;

    // What the outline must keep (icons with no role or text, a field's value, a wrapper's controls) and
    // leave out (hidden elements, a tooltip span, a password, a hidden input, landmarks with nothing to act on).
    private static final String OUTLINE_PAGE = """
            <!doctype html><html><head><link rel="icon" href="data:,"><title>outline</title></head><body>
              <nav class="navbar"><a class="nav-link" href="#l">Labor</a><a class="nav-link" href="#s">Supervisor</a>
                <a class="nav-link" href="#x" style="display:none">Gone</a></nav>
              <main>
                <h2>Current   Batches</h2>
                <img id="addNew" role="presentation" title="Add New" alt="Add Button" src="data:," width="16" height="16">
                <span class="fa fa-close" title="Close" style="cursor:pointer">x</span>
                <span title="Just a tooltip">info</span>
                <form id="search" aria-label="Find batch">
                  <label for="batchNo">Batch number</label><input id="batchNo" value="123">
                  <label>Status <select id="status"><option>F - FUTURE</option><option selected>A - ACTIVE</option></select></label>
                  <input type="password" id="pw" value="secret">
                  <input type="checkbox" id="mine" checked>
                  <button class="btn" disabled>Search</button>
                  <input type="hidden" name="csrf" value="token">
                </form>
                <div id="card" class="card" onclick="1"><button id="inner">Inner</button></div>
                <section><p>nothing to act on</p></section>
              </main>
              <footer><p>no controls</p></footer>
            </body></html>
            """;

    private static HttpServer server;
    private static BrowserSessions sessions;
    private static Tools tools;
    private static String baseUrl;

    @BeforeAll
    static void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            boolean api = path.startsWith("/api");
            String page = switch (path) {
                case "/controls" -> CONTROLS_PAGE;
                case "/overlay" -> OVERLAY_PAGE;
                case "/toast" -> TOAST_PAGE;
                case "/modal" -> MODAL_PAGE;
                case "/inspect" -> INSPECT_PAGE;
                case "/locate" -> LOCATE_PAGE;
                case "/outline" -> OUTLINE_PAGE;
                case "/repeated" -> REPEATED_PAGE;
                case "/icons" -> ICONS_PAGE;
                default -> PAGE;
            };
            byte[] body = (api ? "{\"ok\":true}" : page).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", api ? "application/json" : "text/html");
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
        tools.navigateTo(baseUrl + "/");
    }

    @Test
    void scriptErrorsAreOneLine() {
        String result = new ScriptTools(sessions).executeScript("return undefined.click()", null);
        assertTrue(result.startsWith("Script error: javascript error:"), result);
        assertTrue(result.contains("reading 'click'"), result);
        assertFalse(result.contains("Build info") || result.contains("Capabilities") || result.contains("\n"), result);
    }

    @Test
    void scriptResultsComeBackAsJson() {
        assertEquals("{\"a\":1,\"b\":[\"x\"]}", new ScriptTools(sessions).executeScript("return {a: 1, b: ['x']}", null));
    }

    @Test
    void scriptTimeoutIsConfigurableAndRestored() {
        String slow = "return new Promise(r => setTimeout(() => r('done'), 1500))";
        assertThrows(ScriptTimeoutException.class, () -> tools.executeScript(slow, Duration.ofMillis(300)));
        assertEquals("done", tools.executeScript(slow, Duration.ofSeconds(10)));
        assertEquals(Duration.ofSeconds(30), tools.getDriver().manage().timeouts().getScriptTimeout());
    }

    @Test
    void fullPageScreenshotCoversTheWholeDocument() throws Exception {
        BufferedImage viewport = decode(tools.takeScreenshotBase64());
        BufferedImage full = decode(tools.takeFullPageScreenshotBase64());
        assertTrue(viewport.getHeight() < 1000, "viewport height " + viewport.getHeight());
        assertTrue(full.getHeight() >= 3000, "full-page height " + full.getHeight());
    }

    @Test
    void indexAndVisibleOnlyPickTheRightMatch() {
        tools.click(tools.locator("css", ".b", 1, true));
        assertEquals("second", tools.executeScript("return window.clicked"));
        assertEquals("1", tools.getText(tools.locator("css", ".b", 0, true)));
        assertThrows(org.openqa.selenium.NoSuchElementException.class,
                () -> tools.click(tools.locator("css", ".b", 5, false)));
    }

    @Test
    void initScriptsSurviveNavigation() {
        String id = tools.addInitScript("window.__helper = 42;", true);
        try {
            assertEquals(42L, tools.executeScript("return window.__helper"));
            tools.refresh();
            assertEquals(42L, tools.executeScript("return window.__helper"));
        } finally {
            tools.removeInitScript(id);
        }
        tools.refresh();
        assertEquals(null, tools.executeScript("return window.__helper"));
    }

    @Test
    void consoleCaptureWorksOnTheInstalledChrome() throws Exception {
        tools.startConsoleCapture();
        tools.executeScript("console.error('boom-from-test')");
        List<ConsoleLogMonitor.ConsoleLogEntry> entries = List.of();
        for (int i = 0; i < 50 && entries.isEmpty(); i++) {
            Thread.sleep(100);
            entries = tools.getConsoleLogs(null, 100).stream()
                    .filter(e -> e.message().contains("boom-from-test")).toList();
        }
        assertFalse(entries.isEmpty(), "console.error was not captured");
    }

    @Test
    void networkCaptureWorksOnTheInstalledChrome() throws Exception {
        tools.startNetworkCapture("/api");
        tools.executeScript("return fetch('/api/ping').then(r => r.text())");
        List<NetworkMonitor.NetworkEntry> entries = List.of();
        for (int i = 0; i < 50 && entries.isEmpty(); i++) {
            Thread.sleep(100);
            entries = tools.getNetworkLog("/api/ping", null, 10);
        }
        assertFalse(entries.isEmpty(), "fetch was not captured");
        assertEquals(200, entries.get(0).status());
        tools.stopNetworkCapture();
    }

    /** Capture starts with the session, tags requests with the step before them, and its log outlives the browser. */
    @Test
    void aNewSessionLogsItsRequestsToAFileThatOutlivesIt(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir)
            throws Exception {
        PageSnapshotFiles files = new PageSnapshotFiles("file", dir.toString());
        NetworkLogFiles logs = new NetworkLogFiles(files, true, false, true, NetworkLogFiles.DEFAULT_LIMIT_BYTES);
        BrowserTools browser = new BrowserTools(sessions, files, logs);
        NetworkTools network = new NetworkTools(sessions, logs);

        String opened = browser.openBrowser("chrome", true, false, "800x600", null, null, null, null, "netlog");
        assertTrue(opened.matches("(?s).*chrome \\d+(\\.\\d+)+ browser opened.*"), opened);
        try {
            assertTrue(opened.contains("Network capture is on: requests are logged to " + dir), opened);
            browser.navigate(baseUrl + "/api/orders");

            String summary = "";
            for (int i = 0; i < 50 && !summary.contains("/api/orders"); i++) {
                Thread.sleep(100);
                summary = network.getNetworkLog("/api/orders", null, null, null, 1, null);
            }
            assertTrue(summary.contains("step 1  GET 200") && summary.contains("1 = navigate " + baseUrl + "/api/orders"),
                    summary);
            String entry = network.getNetworkEntry(1L);
            assertTrue(entry.contains("\"responseBody\" : \"{\\\"ok\\\":true}\""), entry);
        } finally {
            browser.closeBrowser("netlog", null);
        }

        java.nio.file.Path file;
        try (java.util.stream.Stream<java.nio.file.Path> listing = java.nio.file.Files.list(dir.resolve("network"))) {
            file = listing.findFirst().orElseThrow();
        }
        String logged = java.nio.file.Files.readString(file);
        assertTrue(file.getFileName().toString().endsWith("_netlog.001.jsonl"), file.toString());
        assertTrue(logged.contains("\"step\":1,\"action\":\"navigate " + baseUrl + "/api/orders\""), logged);
    }

    @Test
    void networkMocksAndBlocksApplyToPageRequests() {
        tools.mockResponse("/api/mocked", "GET", 418, "application/json", "{\"mocked\":true}", null);
        tools.blockRequests("/api/blocked");
        try {
            assertEquals("418 {\"mocked\":true}", tools.executeScript(
                    "return fetch('/api/mocked').then(r => r.text().then(t => r.status + ' ' + t))"));
            String blocked = (String) tools.executeScript(
                    "return fetch('/api/blocked').then(r => r.text().then(t => r.status + ' ' + t))");
            assertTrue(blocked.startsWith("403 Blocked by selenium-mcp"), blocked);
            assertEquals("{\"ok\":true}", tools.executeScript("return fetch('/api/ping').then(r => r.text())"));
        } finally {
            tools.clearMockResponses();
            tools.clearBlockedRequests();
        }
    }

    @Test
    void pageElementsDescribeTheLivePage() throws Exception {
        ObjectMapper json = new ObjectMapper();
        assertTrue(tools.getPageElements(20).contains("\"first\""));

        JsonNode filtered = json.readTree(tools.getPageElements("css", ".b", true, false, false, 20, 2));
        assertEquals(3, filtered.get("totalMatches").asInt());
        assertEquals(2, filtered.get("returnedMatches").asInt());
        assertTrue(filtered.get("truncated").asBoolean());
        assertFalse(filtered.has("openModal") || filtered.toString().contains("Modal"), filtered.toString());
    }

    @Test
    void pageElementsShortenLongAttributeValuesButNotLocatorOnes() throws Exception {
        tools.navigateTo(baseUrl + "/inspect");
        ObjectMapper json = new ObjectMapper();

        JsonNode icon = json.readTree(tools.getPageElements(By.id("addNew"), false, false, false, 20, 5))
                .get("matches").get(0);
        assertEquals("data:image/png;base64,...(6022 chars)", icon.get("src").asText());
        assertEquals("Add New", icon.get("title").asText());

        JsonNode link = json.readTree(tools.getPageElements(By.tagName("a"), false, false, false, 20, 5))
                .get("matches").get(0);
        assertEquals(LONG_ID, link.get("id").asText());
        assertEquals("t".repeat(200) + "...(+50 chars)", link.get("title").asText());
        assertTrue(link.get("href").asText().endsWith("...(+110 chars)"), link.toString());

        // The whole page, ancestors and siblings go through the same shortening.
        String page = tools.getPageElements(20);
        assertTrue(page.length() < 6000, page);
        assertTrue(page.contains("data:image/png;base64,...(6022 chars)"), page);
    }

    @Test
    void pageElementTreesFlagPointerCursorIconsAsInteractive() throws Exception {
        tools.navigateTo(baseUrl + "/icons");
        JsonNode toolbar = new ObjectMapper().readTree(tools.getPageElements(By.id("toolbar"), false, true, false, 20, 5))
                .get("matches").get(0);
        java.util.Map<String, JsonNode> nodes = new java.util.HashMap<>();
        collectNodes(toolbar, nodes);

        for (String icon : List.of("img#save-button", "span.Close", "svg.Delete")) {
            JsonNode node = nodes.get(icon);
            assertTrue(node.path("pointerIcon").asBoolean(), icon + ": " + node);
            assertTrue(node.path("clickable").asBoolean(), icon + ": " + node);
        }
        // No pointer, no name, or the pointer inherited from a link: no flags. The link itself keeps its own.
        for (String plain : List.of("img#logo", "span.unnamed", "span.In link")) {
            JsonNode node = nodes.get(plain);
            assertFalse(node.has("pointerIcon") || node.has("clickable"), plain + ": " + node);
        }
        assertTrue(nodes.get("a.").has("clickable") && !nodes.get("a.").has("pointerIcon"), nodes.get("a.").toString());
    }

    // Keys a match and its descendants by tag plus id, else tag plus title/aria-label/class.
    private static void collectNodes(JsonNode node, java.util.Map<String, JsonNode> into) {
        String tag = node.get("tag").asText();
        String key = node.has("id") ? tag + "#" + node.get("id").asText()
                : tag + "." + node.path("title").asText(node.path("aria-label").asText(node.path("class").asText()));
        into.put(key, node);
        for (JsonNode child : node.path("descendants")) collectNodes(child, into);
        for (JsonNode child : node.path("children")) collectNodes(child, into);
    }

    @Test
    void pageElementsVisibleOnlyFiltersBeforeTheLimitAndKeepsTheTotal() throws Exception {
        tools.navigateTo(baseUrl + "/inspect");
        ObjectMapper json = new ObjectMapper();

        JsonNode all = json.readTree(tools.getPageElements(By.className("item"), false, false, false, 20, 1));
        assertFalse(all.has("visibleMatches"), all.toString());
        assertEquals("h1", all.get("matches").get(0).get("id").asText());

        JsonNode visible = json.readTree(tools.getPageElements(By.className("item"), false, false, false, 20, 1, true));
        assertEquals(5, visible.get("totalMatches").asInt());
        assertEquals(2, visible.get("visibleMatches").asInt());
        assertEquals(1, visible.get("returnedMatches").asInt());
        assertTrue(visible.get("truncated").asBoolean());
        JsonNode first = visible.get("matches").get(0);
        assertEquals("v1", first.get("id").asText());
        assertTrue(first.get("visible").asBoolean(), first.toString());

        // The documented difference from the action tools' visibleOnly: Selenium calls a closed <select>'s
        // options displayed, while they have no box of their own.
        JsonNode options = json.readTree(tools.getPageElements("tagName", "option", false, false, false, 20, 5, true));
        assertEquals(2, options.get("totalMatches").asInt());
        assertEquals(0, options.get("visibleMatches").asInt());
        assertTrue(tools.getDriver().findElement(By.tagName("option")).isDisplayed());

        PageSourceTools pageTools = new PageSourceTools(sessions, new PageSnapshotFiles("inline", ""));
        String noLocator = pageTools.getPageElements(null, null, null, null, null, null, null, true);
        assertTrue(noLocator.startsWith("visibleOnly filters the matches of a locator"), noLocator);
        assertTrue(noLocator.contains("call getPageOutline instead"), noLocator);
        assertTrue(noLocator.contains("run it with callTool"), noLocator);
        assertTrue(pageTools.getPageElements("className", "item", null, null, null, null, null, true)
                .contains("\"visibleMatches\":2"));
    }

    @Test
    void pageElementsMarkMatchesInsideAndBehindTheOpenModal() throws Exception {
        tools.navigateTo(baseUrl + "/modal");
        ObjectMapper json = new ObjectMapper();

        JsonNode result = json.readTree(tools.getPageElements(By.id("jobCode"), false, false, false, 20, 5));
        assertEquals("div#batch.modal.fade.show", result.get("openModal").asText());
        JsonNode behind = result.get("matches").get(0);
        assertEquals("search", behind.get("class").asText());
        assertTrue(behind.get("behindModal").asBoolean(), behind.toString());
        assertFalse(behind.has("inModal"), behind.toString());
        assertFalse(behind.get("clickable").asBoolean(), behind.toString());
        JsonNode inside = result.get("matches").get(1);
        assertEquals("popup", inside.get("class").asText());
        assertTrue(inside.get("inModal").asBoolean(), inside.toString());
        assertFalse(inside.has("behindModal"), inside.toString());
        assertTrue(inside.get("clickable").asBoolean(), inside.toString());

        // A modal <dialog> sits in the top layer, above the Bootstrap modal, even when it comes first in the DOM.
        tools.executeScript("var d = document.createElement('dialog'); d.id = 'confirm';"
                + "d.innerHTML = '<button id=ok>OK</button>'; document.body.prepend(d); d.showModal();");
        JsonNode stacked = json.readTree(tools.getPageElements(By.cssSelector("#jobCode, #ok"), false, false, false,
                20, 5));
        assertEquals("dialog#confirm", stacked.get("openModal").asText());
        assertTrue(stacked.get("matches").get(0).get("inModal").asBoolean(), stacked.toString());
        assertTrue(stacked.get("matches").get(1).get("behindModal").asBoolean(), stacked.toString());
        assertTrue(stacked.get("matches").get(2).get("behindModal").asBoolean(), stacked.toString());
    }

    /** Run 2's S#30: the click goes to the #jobCode behind the popup, as a test's would, and the result says why. */
    @Test
    void aDuplicateIdIsExplainedWithoutChangingWhichMatchTheStepUses() {
        tools.navigateTo(baseUrl + "/modal");
        tools.executeScript("document.querySelectorAll('#jobCode').forEach(function (el) {"
                + " el.addEventListener('click', function () { window.clicked = el.className; }); });");
        BrowserTools browser = new BrowserTools(sessions);
        Object scrollBefore = tools.executeScript("return window.scrollY");

        String failed = browser.click("id", "jobCode", null, null, 0);
        assertTrue(failed.startsWith("Failed to click element"), failed);
        assertTrue(failed.contains("\n[matches] id=jobCode matches 2 elements (an id should be unique); this step used #0. "
                + "#0: covered by div#batch.modal.fade.show, behind the open dialog div#batch.modal.fade.show; "
                + "#1: clickable, inside the open dialog. In the test, By.id: jobCode finds #0. To reach #1, use "
                + "By.cssSelector(\"input.popup\"), which matches only it; in this session, pass index=1."), failed);
        assertEquals(null, tools.executeScript("return window.clicked || null"));
        assertEquals(scrollBefore, tools.executeScript("return window.scrollY"));

        String timedOut = new WaitTools(sessions).waitForClickable("id", "jobCode", 1, null, null);
        assertTrue(timedOut.contains("[matches] id=jobCode matches 2 elements"), timedOut);

        String clicked = browser.click("id", "jobCode", 1, null, 0);
        assertEquals("Clicked element located by id=jobCode\n[java] driver.findElement(By.cssSelector(\"input.popup\")).click();",
                clicked);
        assertEquals("popup", tools.executeScript("return window.clicked"));

        String scoped = browser.click("css", "#batch #jobCode", null, null, 0);
        assertEquals("Clicked element located by css=#batch #jobCode\n[java] driver.findElement(By.cssSelector(\"#batch #jobCode\")).click();",
                scoped);
    }

    /** Run 1's close-button: the first match is hidden, so a test acting on it fails or reads nothing. */
    @Test
    void aHiddenFirstMatchIsExplainedOnFailureAndOnSuccess() {
        String failed = new BrowserTools(sessions).click("css", ".b", null, null, 0);
        assertTrue(failed.contains("\n[matches] css=.b matches 3 elements; this step used #0. #0: hidden; "
                + "#1: clickable; #2: clickable. In the test, By.cssSelector: .b finds #0. To reach #1, use "
                + "By.id(\"first\"), which matches only it; in this session, pass index=1 or visibleOnly=true."), failed);
        assertEquals(null, tools.executeScript("return window.clicked || null"));

        ElementQueryTools query = new ElementQueryTools(sessions);
        String displayed = query.isDisplayed("css", ".b", null, null);
        assertTrue(displayed.startsWith("false\n[matches] css=.b matches 3 elements"), displayed);
        assertEquals("true", query.isDisplayed("css", ".b", null, true));
        assertEquals("true", query.isDisplayed("css", ".b", 1, null));
        assertEquals("1", query.getText("id", "first", null, null));
    }

    /** Page source, scripts and styles go to a file, and the tool result says only where it is. */
    @Test
    void wholePageToolsSaveToAFile(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) {
        PageSnapshotFiles files = new PageSnapshotFiles("file", dir.toString());
        PageSourceTools pageTools = new PageSourceTools(sessions, files);
        for (String result : List.of(new BrowserTools(sessions, files).getPageSource(), pageTools.getPageScripts(),
                pageTools.getPageStyles())) {
            assertTrue(result.contains(" saved to " + dir) && result.contains("\"it\" (" + baseUrl + "/)"), result);
            assertFalse(result.contains("\"first\""), "page content leaked into the result: " + result);
        }
    }

    /** One tool for both: no locator is the whole page, and only a result over the limit goes to a file. */
    @Test
    void pageElementsWithoutALocatorIsTheWholePage(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir)
            throws Exception {
        PageSourceTools direct = new PageSourceTools(sessions, new PageSnapshotFiles("file", dir.toString()));
        JsonNode page = new ObjectMapper().readTree(direct.getPageElements(null, null, null, null, null, null, null, null));
        JsonNode body = page.get("matches").get(0);
        assertEquals("body", body.get("tag").asText());
        assertFalse(body.has("siblingIndex") || body.has("clickable"), body.toString());
        assertTrue(body.get("descendants").toString().contains("\"first\""), body.toString());

        assertEquals("Give both locatorType and locatorValue, or neither for the whole page.",
                direct.getPageElements("css", null, null, null, null, null, null, null));

        PageSourceTools spilling = new PageSourceTools(sessions, new PageSnapshotFiles("file", dir.toString(), 100));
        String saved = spilling.getPageElements(null, null, null, null, null, null, null, null);
        assertTrue(saved.startsWith("Page elements: ") && saved.contains("Saved to " + dir), saved);
        assertFalse(saved.contains("\"first\""), saved);
        java.nio.file.Path file = java.nio.file.Path.of(
                saved.substring(saved.indexOf(dir.toString()), saved.indexOf(".json") + 5));
        assertTrue(java.nio.file.Files.readAllLines(file).stream().anyMatch(l -> l.strip().equals("\"id\" : \"first\",")));
    }

    @Test
    void textLocatorsFindElementsByWhatTheySay() {
        tools.navigateTo(baseUrl + "/controls");

        assertEquals("save", tools.getAttribute(tools.locator("text", "Create Put", null, false), "id"));
        assertEquals("false", new ElementQueryTools(sessions).isEnabled("text", "Create Put", null, null));
        assertEquals("go", tools.getAttribute(tools.locator("text", "Go now", null, false), "id"));
        assertEquals("go", tools.getAttribute(tools.locator("partialText", "Go", null, false), "id"));
        assertEquals("nosave", tools.getAttribute(tools.locator("text", "Don't save", null, false), "id"));
        assertEquals("plain", tools.getAttribute(tools.locator("text", "Just text", null, false), "id"));
        assertEquals(1, tools.countElements(tools.locator("text", "Create Put", null, false)));

        String missing = new ElementQueryTools(sessions).getText("text", "Nope", null, null);
        assertTrue(missing.contains("By.text: Nope"), missing);
    }

    @Test
    void labelLocatorsFindWhatHasNoTextOfItsOwn() {
        tools.navigateTo(baseUrl + "/locate");

        assertEquals("prefix", tools.getAttribute(tools.locator("label", "Batch prefix", null, false), "id"));
        assertEquals("job", tools.getAttribute(tools.locator("label", "Job code", null, false), "name"));
        assertEquals("icon", tools.getAttribute(tools.locator("label", "Add New", null, false), "class"));
        assertEquals("icon", tools.getAttribute(tools.locator("label", "Add Button", null, false), "class"));
        assertEquals("form-control", tools.getAttribute(tools.locator("label", "Search batch", null, false), "class"));
        assertEquals("x", tools.getAttribute(tools.locator("label", "Close dialog", null, false), "class"));
        assertEquals(1, tools.countElements(tools.locator("label", "Add New", null, false)));

        String missing = new ElementQueryTools(sessions).getText("label", "Nope", null, null);
        assertTrue(missing.contains("By.label: Nope"), missing);
    }

    /**
     * Run 1: every action result carries the Java for the step. Text and label locators, which have no short
     * By, get a suggested one that finds the same element first; typed text is never echoed.
     */
    @Test
    void actionsShowTheJavaLineForTheStep() {
        tools.navigateTo(baseUrl + "/locate");
        BrowserTools browser = new BrowserTools(sessions);

        assertJavaLine("driver.findElement(By.xpath(\"//a[normalize-space()='Supervisor']\")).click();",
                browser.click("text", "Supervisor", null, null, 0));
        assertJavaLine("driver.findElement(By.cssSelector(\"img[title='Add New']\")).click();",
                browser.click("label", "Add New", null, null, 0));
        // two "Go" buttons: the first is scoped by its parent's id; the second has no locator that finds it first
        assertJavaLine("driver.findElement(By.cssSelector(\"#panel button.btn\")).click();",
                browser.click("text", "Go", null, null, 0));
        assertJavaLine(StepCode.NO_SHORT_LOCATOR, browser.click("text", "Go", 1, null, 0));

        String typed = browser.sendKeys("label", "Batch prefix", "s3cret-token", true, null, null);
        assertJavaLine("WebElement field = driver.findElement(By.id(\"prefix\")); field.clear(); field.sendKeys(<text>);",
                typed);
        assertFalse(typed.contains("s3cret-token"), typed);
        assertEquals("s3cret-token", tools.getAttribute(By.id("prefix"), "value"));

        assertJavaLine("driver.findElement(By.name(\"q\")).sendKeys(<text>);",
                browser.sendKeys("name", "q", "batch 42", null, null, null));
        assertJavaLine("new Actions(driver).moveToElement(driver.findElement(By.cssSelector(\"button[aria-label='Close dialog']\"))).perform();",
                new ActionsTools(sessions).hover("label", "Close dialog", null, null));
        assertJavaLine("new Actions(driver).sendKeys(Keys.TAB).perform();", new ActionsTools(sessions).pressKey("tab"));
        assertJavaLine("driver.navigate().back();", browser.back());
    }

    private static void assertJavaLine(String expected, String result) {
        String line = result.lines().filter(l -> l.startsWith("[java] ")).findFirst().orElse(null);
        assertEquals("[java] " + expected, line, result);
    }

    @Test
    void pageElementsGiveEachMatchALocatorForTheTest() throws Exception {
        tools.navigateTo(baseUrl + "/locate");
        ObjectMapper json = new ObjectMapper();

        JsonNode nav = json.readTree(tools.getPageElements("css", "a.nav-link", false, false, false, 20, 5))
                .get("matches");
        assertEquals("By.xpath(\"//a[normalize-space()='Labor']\")", nav.get(0).get("by").asText());
        assertEquals("By.xpath(\"//a[normalize-space()='Supervisor']\")", nav.get(1).get("by").asText());

        assertEquals("By.cssSelector(\"img[title='Add New']\")", by(json, "label", "Add Button"));
        assertEquals("By.id(\"prefix\")", by(json, "label", "Batch prefix"));
        assertEquals("By.name(\"job\")", by(json, "label", "Job code"));
        assertEquals("By.cssSelector(\"input[placeholder='Search batch']\")", by(json, "label", "Search batch"));
        assertEquals("By.name(\"q\")", by(json, "name", "q"));
        assertEquals("By.cssSelector(\"button.btn.btn-primary\")", by(json, "text", "Search"));

        // Neither the text nor the class is unique: scoped to the ancestor with an id, or left ambiguous.
        JsonNode go = json.readTree(tools.getPageElements("text", "Go", false, false, false, 20, 5)).get("matches");
        assertEquals("By.cssSelector(\"#panel button.btn\")", go.get(0).get("by").asText());
        assertFalse(go.get(0).has("byMatches"), go.toString());
        // The fewest matches wins: the text finds 2, button.btn finds 3 (Search is a .btn too).
        assertEquals("By.xpath(\"//button[normalize-space()='Go']\")", go.get(1).get("by").asText());
        assertEquals(2, go.get(1).get("byMatches").asInt(), go.toString());
        assertEquals(1, go.get(1).get("byIndex").asInt(), go.toString());

        // The popup's copy of a repeated id is reached through the dialog; the one behind it can't be told apart.
        JsonNode batch = json.readTree(tools.getPageElements("id", "batchNumber", false, false, false, 20, 5))
                .get("matches");
        assertEquals("By.id(\"batchNumber\")", batch.get(0).get("by").asText());
        assertEquals(2, batch.get(0).get("byMatches").asInt(), batch.toString());
        assertFalse(batch.get(0).has("byIndex"), batch.toString());
        assertEquals("By.cssSelector(\"#batch #batchNumber\")", batch.get(1).get("by").asText());
        assertFalse(batch.get(1).has("byMatches"), batch.toString());

        // Every suggestion finds the element it was given for, through the server's own strategies too.
        for (JsonNode match : List.of(nav.get(1), go.get(0), batch.get(1))) {
            LocatorSuggester.Suggestion s = new LocatorSuggester(tools.getDriver())
                    .suggest(tools.getDriver().findElement(tools.locator(
                            match.get("by").asText().startsWith("By.xpath") ? "xpath" : "css",
                            unquote(match.get("by").asText()), null, false)));
            assertEquals(match.get("by").asText(), s.by());
            assertTrue(s.unique(), s.toString());
        }

        // The whole page's <body> entry gets none; nor does a tree node.
        JsonNode page = json.readTree(tools.getPageElements(20)).get("matches").get(0);
        assertFalse(page.has("by") || page.get("descendants").toString().contains("\"by\""), page.toString());
    }

    /** The benchmark's S#20 and S#36: only the input's tag tells it from the buttons that repeat its id. */
    @Test
    void aRepeatedIdIsSuggestedWithItsTagAndDialog() {
        tools.navigateTo(baseUrl + "/repeated");

        assertSuggests("By.cssSelector(\"input#batchNumber\")", "input#batchNumber");
        assertSuggests("By.cssSelector(\".modal.show input#jobCode\")", ".modal input");

        // Behind the dialog, neither the tag nor a scope tells it apart: the fewest matches, with its position.
        LocatorSuggester.Suggestion behind = suggest("body > input");
        assertEquals("By.cssSelector(\"input#jobCode\")", behind.by());
        assertEquals(2, behind.matches());
        assertEquals(0, behind.index());

        String clicked = new BrowserTools(sessions).click("id", "jobCode", 3, null, 0);
        assertJavaLine("driver.findElement(By.cssSelector(\".modal.show input#jobCode\")).click();", clicked);
    }

    /** The benchmark's S#42 and S#23: a row's or a menu's whole text breaks when any cell or item changes. */
    @Test
    void aContainerIsNotSuggestedByItsWholeText() throws Exception {
        tools.navigateTo(baseUrl + "/repeated");

        assertSuggests("By.xpath(\"//tr[.//button[normalize-space()='C104312']]\")", "tbody tr:nth-child(1)");
        assertSuggests("By.xpath(\"//tr[.//button[normalize-space()='C104313']]\")", "tbody tr:nth-child(2)");
        assertSuggests("By.xpath(\"//tr[td[normalize-space()='Total']]\")", "tbody tr:nth-child(3)");
        assertSuggests("By.xpath(\"//tr[th[normalize-space()='Batch']]\")", "thead tr");
        LocatorSuggester.Suggestion ambiguous = suggest("tbody tr:nth-child(4)");
        assertEquals("By.xpath(\"//tr[td[normalize-space()='F']]\")", ambiguous.by());
        assertEquals(4, ambiguous.matches());
        assertEquals(3, ambiguous.index());

        // One piece of text is the element's own, even inside a child; so is a button's split label.
        assertSuggests("By.xpath(\"//li[normalize-space()='A - ACTIVE']\")", "li:nth-child(1)");
        assertSuggests("By.xpath(\"//li[normalize-space()='F - FUTURE']\")", "li:nth-child(2)");
        assertSuggests("By.xpath(\"//button[normalize-space()='Create Put']\")", "body > button");

        assertNull(suggest("ul"));
        assertNull(suggest("select"));
        JsonNode menu = new ObjectMapper().readTree(tools.getPageElements("css", "ul", false, false, false, 20, 5))
                .get("matches").get(0);
        assertFalse(menu.has("by") || menu.has("byMatches") || menu.has("byIndex"), menu.toString());
        String outline = new PageSourceTools(sessions, new PageSnapshotFiles("inline", ""))
                .getPageOutline("tagName", "body", null);
        assertTrue(outline.contains("div \"LeftRight\" (no locator found; getPageElements describes it)"), outline);
        tools.executeScript("document.querySelector('.modal').remove()");
        assertJavaLine(StepCode.NO_SHORT_LOCATOR,
                new BrowserTools(sessions).click("css", "table, ul", 1, null, 0));
    }

    private static LocatorSuggester.Suggestion suggest(String css) {
        return new LocatorSuggester(tools.getDriver()).suggest(tools.getDriver().findElement(By.cssSelector(css)));
    }

    /** The suggestion is {@code expected}, and finds the element at {@code css} and nothing else. */
    private static void assertSuggests(String expected, String css) {
        LocatorSuggester.Suggestion s = suggest(css);
        assertEquals(expected, s.by());
        assertEquals(List.of(tools.getDriver().findElement(By.cssSelector(css))),
                tools.getDriver().findElements("xpath".equals(s.type()) ? By.xpath(s.value()) : By.cssSelector(s.value())));
    }

    @Test
    void theOutlineListsWhatATestActsOnWithALocatorEach() {
        tools.navigateTo(baseUrl + "/outline");
        PageSourceTools pageTools = new PageSourceTools(sessions, new PageSnapshotFiles("inline", ""));

        String outline = pageTools.getPageOutline(null, null, null);

        assertTrue(outline.startsWith("Outline of the page: 11 elements, each with a By for the test. "
                + "1 hidden one left out.\n\n"), outline);
        assertTrue(outline.contains("""
                nav.navbar:
                  link "Labor" By.xpath("//a[normalize-space()='Labor']")
                  link "Supervisor" By.xpath("//a[normalize-space()='Supervisor']")
                main:
                  h2 "Current Batches"
                  img "Add Button" By.id("addNew")
                  icon "Close" By.cssSelector("span[title='Close']")
                  form#search "Find batch":
                    input "Batch number" = "123" By.id("batchNo")
                    select "Status" = "A - ACTIVE" By.id("status")
                    input[type=password] By.id("pw") [filled]
                    checkbox By.id("mine") [checked]
                    button "Search" By.cssSelector("button.btn") [disabled]
                  div "Inner" By.id("card")
                    button "Inner" By.id("inner")
                """.stripTrailing()), outline);
        for (String left : List.of("Gone", "tooltip", "secret", "csrf", "footer", "section", "nothing to act on")) {
            assertFalse(outline.contains(left), left + " in " + outline);
        }

        String form = pageTools.getPageOutline("css", "form", 2);
        assertTrue(form.startsWith("Outline of css=form: 2 elements, each with a By for the test.\n\n"
                + "form#search \"Find batch\":\n"), form);
        assertTrue(form.contains("3 more visible elements are not listed (limit 2)"), form);
        assertEquals("Give both locatorType and locatorValue, or neither for the page.",
                pageTools.getPageOutline("css", null, null));
        assertTrue(pageTools.getPageOutline("id", "missing", null).startsWith("Failed to outline the page: "));
    }

    @Test
    void theOutlineOfAPageWithAnOpenDialogIsTheDialog() {
        tools.navigateTo(baseUrl + "/modal");
        PageSourceTools pageTools = new PageSourceTools(sessions, new PageSnapshotFiles("inline", ""));

        String dialog = pageTools.getPageOutline(null, null, null);
        assertTrue(dialog.startsWith("Outline of the open dialog div#batch.modal.fade.show: 1 element, each with a By "
                + "for the test. 1 visible element is behind the dialog, not listed"), dialog);
        assertTrue(dialog.contains("""
                dialog div#batch.modal.fade.show:
                  input By.cssSelector("input.popup")
                """.stripTrailing()), dialog);
        assertFalse(dialog.contains("search"), dialog);

        String page = pageTools.getPageOutline("tagName", "body", null);
        assertTrue(page.contains("Open dialog: div#batch.modal.fade.show"), page);
        assertTrue(page.contains("\ninput By.cssSelector(\"input.search\") "
                + "[covered by div#batch.modal.fade.show, behind dialog]\n"), page);
        assertTrue(page.endsWith("\ndialog div#batch.modal.fade.show:\n  input By.cssSelector(\"input.popup\")"), page);
    }

    private static String by(ObjectMapper json, String type, String value) throws Exception {
        JsonNode matches = json.readTree(tools.getPageElements(type, value, false, false, false, 20, 5)).get("matches");
        assertEquals(1, matches.size(), matches.toString());
        assertFalse(matches.get(0).has("byMatches"), matches.toString());
        return matches.get(0).get("by").asText();
    }

    /** {@code By.cssSelector("a")} → {@code a}; the suggestions in this test hold no escaped quotes. */
    private static String unquote(String by) {
        return by.substring(by.indexOf('"') + 1, by.lastIndexOf('"'));
    }

    @Test
    void anOverlayMakesAButtonUnclickableUntilItGoes() throws Exception {
        tools.navigateTo(baseUrl + "/overlay");
        By under = tools.locator("id", "under", null, false);

        assertEquals("false: covered by div#overlay.loading.backdrop (a loading indicator, likely transient: wait until "
                + "invisibilityOfElementLocated(By.cssSelector(\"#overlay\")) first)", tools.checkClickable(under).describe());
        String waited = new WaitTools(sessions).waitForClickable("id", "under", 1, null, null);
        assertTrue(waited.contains("(last check: covered by div#overlay.loading.backdrop (a loading indicator, likely transient"),
                waited);
        JsonNode match = new ObjectMapper().readTree(tools.getPageElements(under, false, false, false, 20, 5))
                .get("matches").get(0);
        assertTrue(match.get("visible").asBoolean());
        assertTrue(match.get("enabled").asBoolean());
        assertFalse(match.get("clickable").asBoolean());
        assertEquals("div#overlay.loading.backdrop", match.get("coveredBy").asText());
        assertThrows(ElementClickInterceptedException.class, () -> tools.click(under, Duration.ZERO));

        tools.executeScript("setTimeout(() => document.getElementById('overlay').remove(), 700)");
        String clicked = new BrowserTools(sessions).click("id", "under", null, null, 5);
        assertTrue(clicked.startsWith("Clicked element located by id=under\n[java] Waits.clickable(driver, By.id(\"under\")).click();"
                + "\n[auto-wait] The target was covered by "
                + "div#overlay.loading.backdrop when the click was attempted"), clicked);
        assertTrue(clicked.contains("Waits.clickable(driver, <locator>)"), clicked);
        assertEquals("under", tools.executeScript("return window.clicked"));
        assertEquals("true", tools.checkClickable(under).describe());
    }

    @Test
    void aClickableTimeoutSaysWhyTheLastCheckFailed() {
        tools.navigateTo(baseUrl + "/controls");
        WaitTools waits = new WaitTools(sessions);

        String disabled = waits.waitForClickable("id", "save", 1, null, null);
        assertTrue(disabled.contains("(last check: displayed but disabled)"), disabled);
        String missing = waits.waitForClickable("id", "nothing-here", 1, null, null);
        assertTrue(missing.contains("(last check: no element matched)"), missing);

        tools.executeScript("document.getElementById('go').style.display = 'none'");
        String hidden = waits.waitForClickable("id", "go", 1, null, null);
        assertTrue(hidden.contains("(last check: found but not displayed)"), hidden);
    }

    @Test
    void anElementWaitSaysHowLongItTook() {
        tools.navigateTo(baseUrl + "/controls");
        WaitTools waits = new WaitTools(sessions);

        String already = waits.waitForVisible("id", "go", 5, null, null);
        assertTrue(already.matches("(?s)Element is now visible \\(waited \\d+ms, met on the first check\\)\\. .*"), already);

        String slow = "(?s) \\(waited [1-4](\\.\\d)?s\\)\\. In the test, a timeout of 10s leaves headroom\\. .*";
        tools.executeScript("setTimeout(() => document.body.insertAdjacentHTML('beforeend', "
                + "'<button id=late>Late</button>'), 1500)");
        String present = waits.waitForPresent("id", "late", 10, null, null);
        assertTrue(present.matches("Element is now present in the DOM" + slow), present);

        tools.executeScript("const b = document.getElementById('late'); b.style.display = 'none';"
                + "setTimeout(() => b.style.display = '', 1500)");
        String visible = waits.waitForVisible("id", "late", 10, null, null);
        assertTrue(visible.matches("Element is now visible" + slow), visible);

        tools.executeScript("setTimeout(() => document.getElementById('save').disabled = false, 1500)");
        String clickable = waits.waitForClickable("id", "save", 10, null, null);
        assertTrue(clickable.matches("Element is now clickable" + slow), clickable);

        tools.executeScript("setTimeout(() => document.getElementById('late').remove(), 1500)");
        String invisible = waits.waitForInvisible("id", "late", 10, null, null);
        assertTrue(invisible.matches("Element is now invisible" + slow), invisible);
    }

    @Test
    void aToastOverATargetIsNamedWithTheWaitForItToGo() {
        tools.navigateTo(baseUrl + "/toast");
        ElementQueryTools query = new ElementQueryTools(sessions);

        String toast = "false: covered by div.Toastify__toast-body (inside toast div.Toastify__toast, likely transient: "
                + "wait until invisibilityOfElementLocated(By.cssSelector(\".Toastify__toast\")) first)";
        assertTrue(query.isClickable("id", "save-button", null, null).startsWith(toast),
                query.isClickable("id", "save-button", null, null));
        String waited = new WaitTools(sessions).waitForClickable("id", "save-button", 1, null, null);
        assertTrue(waited.contains("(last check: covered by div.Toastify__toast-body (inside toast div.Toastify__toast"), waited);

        // a target inside an .alert isn't covered by it; a modal backdrop isn't named as transient
        assertEquals("true", tools.checkClickable(By.id("inAlert")).describe());
        assertEquals("false: covered by div.modal-backdrop.show", tools.checkClickable(By.id("behind")).describe());

        tools.executeScript("document.querySelector('.Toastify__toast').remove()");
        assertEquals("true", tools.checkClickable(By.id("save-button")).describe());
    }

    @Test
    void screenshotsComeBackAsImages() {
        CallToolResult result = new ScreenshotTools(sessions).takeScreenshot(null, false);

        assertNotEquals(Boolean.TRUE, result.isError());
        assertEquals("image/png", assertInstanceOf(ImageContent.class, result.content().getFirst()).mimeType());
    }

    @Test
    void browserToolsReportFailuresInsteadOfThrowing() {
        String result = new BrowserTools(sessions).navigate("not a url");
        assertTrue(result.startsWith("Failed to navigate: "), result);
        assertFalse(result.contains("Build info"), result);
    }

    private static BufferedImage decode(String base64) throws Exception {
        return ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(base64)));
    }
}
