package com.voltajeba.selenium.mcp.tools;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code --toolsets} and the gateway tools against the real server in-process (see {@link McpTestServer}):
 * the default lists every tool, {@code core} lists 26, and every tool runs through {@code callTool} with
 * the same result as a direct {@code tools/call}.
 */
class ToolsetsServerTest {

    /** Tools the registry walk can't call without launching or attaching to a real browser. */
    private static final Set<String> OPENS_A_BROWSER = Set.of("openBrowser", "launchDebugBrowser", "connectToBrowser");

    private static McpTestServer all;
    private static McpTestServer core;

    @BeforeAll
    static void start() {
        all = new McpTestServer();
        core = new McpTestServer("--selenium.mcp.toolsets=core");
    }

    @AfterAll
    static void stop() {
        if (all != null) all.close();
        if (core != null) core.close();
    }

    private static List<String> names(List<Map<String, Object>> tools) {
        return tools.stream().map(t -> (String) t.get("name")).toList();
    }

    @Test
    void defaultListsEveryToolWithoutGatewayOrFilter() {
        List<String> names = names(all.listTools());
        assertEquals(124, names.size());
        Toolsets.GATEWAY_TOOLS.forEach(g -> assertFalse(names.contains(g), g));
        assertInstanceOf(McpTestServer.TestTransportProvider.class, all.transportBean(), "default must not wrap the transport");
        assertTrue(all.context().getBeansOfType(GatewayTools.class).isEmpty());
        assertFalse(all.instructions().contains("toolset"), all.instructions());
    }

    @Test
    @SuppressWarnings("unchecked")
    void statusReportsTheVersionSentToClientsOnConnect() {
        Map<String, Object> serverInfo = (Map<String, Object>) all.initializeResult().get("serverInfo");
        String version = (String) serverInfo.get("version");
        assertFalse(version.contains("@"), "not filtered by the build: " + version);
        assertEquals("Server is running. selenium-mcp version: " + version,
                McpTestServer.text(all.requestMap("tools/call", Map.of("name", "getStatus", "arguments", Map.of()))));
    }

    @Test
    void coreListsItsToolsAndTheGateway() {
        List<String> names = names(core.listTools());
        assertEquals(26, names.size());
        List<String> expected = new ArrayList<>(Toolsets.toolset("core").tools());
        expected.addAll(Toolsets.GATEWAY_TOOLS);
        assertEquals(Set.copyOf(expected), Set.copyOf(names));
        assertTrue(core.instructions().endsWith(ToolsetSelection.parse("core").instructionsSentence()), core.instructions());
    }

    /** The outline is only used if the agent can see it: in the list, and named as the first step. */
    @Test
    void pageOutlineIsListedInCoreAndRecommendedFirst() {
        Map<String, Object> outline = core.listTools().stream()
                .filter(t -> "getPageOutline".equals(t.get("name"))).findFirst().orElseThrow();
        String description = (String) outline.get("description");
        assertTrue(description.startsWith("First look at a page"), description);
        assertFalse(description.endsWith("..."), description);
        for (McpTestServer server : List.of(all, core)) {
            String instructions = server.instructions();
            assertTrue(instructions.contains("call getPageOutline first"), instructions);
        }
    }

    @Test
    void coreToolListIsAFractionOfAll() {
        int allChars = all.request("tools/list", Map.of()).length();
        int coreChars = core.request("tools/list", Map.of()).length();
        // Acceptance criterion: at most 15% of the all list. Met by the compact listing; adding a core tool
        // or a long required parameter description to one can push it over.
        assertTrue(coreChars <= allChars * 0.15, coreChars + " of " + allChars);
    }

    @Test
    @SuppressWarnings("unchecked")
    void listedToolsAreCompactButAcceptTheSameArguments() {
        Map<String, Map<String, Object>> full = all.listTools().stream()
                .collect(java.util.stream.Collectors.toMap(t -> (String) t.get("name"), t -> t));
        for (Map<String, Object> tool : core.listTools()) {
            String name = (String) tool.get("name");
            assertFalse(tool.containsKey("annotations"), name);
            assertFalse(tool.containsKey("title"), name);
            Map<String, Object> schema = (Map<String, Object>) tool.get("inputSchema");
            assertFalse(schema.containsKey("$schema"), name);
            if (Toolsets.GATEWAY_TOOLS.contains(name)) {
                continue;
            }
            Map<String, Object> fullSchema = (Map<String, Object>) full.get(name).get("inputSchema");
            assertEquals(fullSchema.get("required"), schema.get("required"), name);
            Map<String, Map<String, Object>> props = (Map<String, Map<String, Object>>) schema.get("properties");
            Map<String, Map<String, Object>> fullProps = (Map<String, Map<String, Object>>) fullSchema.get("properties");
            assertEquals(fullProps.keySet(), props.keySet(), name);
            props.forEach((p, value) -> {
                Map<String, Object> withoutDescription = new LinkedHashMap<>(value);
                Map<String, Object> fullWithout = new LinkedHashMap<>(fullProps.get(p));
                for (String annotationOnly : List.of("description", "format")) {
                    withoutDescription.remove(annotationOnly);
                    fullWithout.remove(annotationOnly);
                }
                assertEquals(fullWithout, withoutDescription, name + "." + p);
            });
            String description = (String) tool.get("description");
            assertTrue(((String) full.get(name).get("description")).replaceAll("\\s+", " ")
                    .startsWith(description.replace("...", "")), name);
        }
    }

    @Test
    void hiddenToolsAreStillCallableDirectly() {
        Map<String, Object> result = core.requestMap("tools/call",
                Map.of("name", "switchToFrameByNameOrId", "arguments", Map.of("nameOrId", "editor")));
        assertEquals("No browser is open. Call openBrowser first.", McpTestServer.text(result));
    }

    @Test
    void describeToolMatchesToolsList() {
        for (Map<String, Object> tool : all.listTools()) {
            String name = (String) tool.get("name");
            Map<String, Object> result = core.requestMap("tools/call",
                    Map.of("name", "describeTool", "arguments", Map.of("name", name)));
            assertEquals(core.mapper().writeValueAsString(tool), McpTestServer.text(result), name);
        }
    }

    @Test
    void describeToolTakesSeveralNames() {
        String text = McpTestServer.text(core.requestMap("tools/call",
                Map.of("name", "describeTool", "arguments", Map.of("name", "acceptAlert, dismissAlert"))));
        List<?> tools = core.mapper().readValue(text, List.class);
        assertEquals(2, tools.size());
    }

    /** Every tool, through callTool and directly, gives the same result. */
    @Test
    @SuppressWarnings("unchecked")
    void everyToolRunsThroughCallToolLikeADirectCall() {
        ToolRegistry registry = core.context().getBean(ToolRegistry.class);
        int walked = 0;
        for (var spec : registry.tools().values()) {
            String name = spec.tool().name();
            if (Toolsets.GATEWAY_TOOLS.contains(name) || OPENS_A_BROWSER.contains(name)) {
                continue;
            }
            Map<String, Object> args = minimalArguments(spec.tool().inputSchema());
            String direct = core.callTool(name, args);
            String gateway = core.callTool("callTool", Map.of("name", name, "arguments", args));
            assertEquals(direct, gateway, name);
            Map<String, Object> result = core.mapper().readValue(direct, Map.class);
            assertFalse(McpTestServer.text(result).contains("input validation failed"), name + ": " + direct);
            walked++;
        }
        assertEquals(124 - OPENS_A_BROWSER.size(), walked);
    }

    @Test
    void badArgumentsReturnTheExpectedSchema() {
        Map<String, Object> result = core.requestMap("tools/call", Map.of("name", "callTool", "arguments",
                Map.of("name", "switchToFrameByNameOrId", "arguments", Map.of("frame", "editor"))));
        String text = McpTestServer.text(result);
        assertEquals(Boolean.TRUE, result.get("isError"));
        assertTrue(text.contains("required property 'nameOrId' not found"), text);
        assertTrue(text.contains("Expected input schema for switchToFrameByNameOrId: {"), text);
        assertTrue(text.contains("\"required\":[\"nameOrId\"]"), text);
    }

    @Test
    void unknownToolSuggestsCloseNamesAndTheirToolset() {
        String text = McpTestServer.text(core.requestMap("tools/call",
                Map.of("name", "callTool", "arguments", Map.of("name", "switchFrame"))));
        assertTrue(text.contains("Did you mean: switchToFrame (frames)"), text);
        assertTrue(text.contains("listTools(\"frames\")"), text);

        String fragment = McpTestServer.text(core.requestMap("tools/call",
                Map.of("name", "describeTool", "arguments", Map.of("name", "cookie"))));
        assertTrue(fragment.contains("(cookies)"), fragment);
    }

    @Test
    void callToolRefusesGatewayTools() {
        Map<String, Object> result = core.requestMap("tools/call",
                Map.of("name", "callTool", "arguments", Map.of("name", "callTool")));
        assertEquals(Boolean.TRUE, result.get("isError"));
    }

    @Test
    void listToolsShowsToolsetsAndTheirTools() {
        String overview = McpTestServer.text(core.requestMap("tools/call", Map.of("name", "listTools", "arguments", Map.of())));
        assertTrue(overview.contains("- core (23, listed)"), overview);
        assertTrue(overview.contains("- frames (5)"), overview);

        String frames = McpTestServer.text(core.requestMap("tools/call",
                Map.of("name", "listTools", "arguments", Map.of("toolset", "frames"))));
        assertTrue(frames.contains("- switchToFrameByNameOrId: Switch the driver's focus to a frame/iframe by its name or id attribute."), frames);

        String hidden = McpTestServer.text(core.requestMap("tools/call",
                Map.of("name", "listTools", "arguments", Map.of("toolset", "all"))));
        assertEquals(101, hidden.lines().filter(l -> l.startsWith("- ")).count(), hidden);
        assertFalse(hidden.contains("- click "), hidden);
    }

    @Test
    void unknownToolsetFailsStartupWithTheValidNames() {
        Exception e = assertThrows(Exception.class, () -> new McpTestServer("--selenium.mcp.toolsets=core,frame"));
        Throwable root = e;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        assertTrue(root.getMessage().contains("Unknown toolset frame"), root.getMessage());
        assertTrue(root.getMessage().contains("Valid toolsets: all, core,"), root.getMessage());
    }

    @Test
    void summaryIsTheFirstSentence() {
        assertEquals("Open a browser window.", GatewayTools.summary("Open a browser window. Must be called first."));
        assertEquals("Size as WxH, e.g. 1920x1080.", GatewayTools.summary("Size as WxH, e.g. 1920x1080. More."));
        assertEquals(1, GatewayTools.editDistance("switchframe", "switchfame"));
        assertEquals(3, GatewayTools.editDistance("kitten", "sitting"));
    }

    /**
     * Steps run through callTool are recorded in the wait report under the real action, exactly as
     * direct calls are. Opt-in like {@link ChromeIntegrationTest}: {@code mvn test -Dselenium.it=true}.
     */
    @Test
    @EnabledIfSystemProperty(named = "selenium.it", matches = "true")
    void waitReportShowsRealToolsForCallToolSteps() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String body = path.equals("/api/slow") ? slow() : path.equals("/frame")
                    ? "<!doctype html><p id='inner'>inside</p>"
                    : "<!doctype html><html><head><link rel='icon' href='data:,'></head><body>"
                    + "<button id='load' onclick=\"fetch('/api/slow').then(r => r.text())"
                    + ".then(t => document.getElementById('out').textContent = t)\">Load</button>"
                    + "<div id='out'></div><iframe name='editor' src='/frame'></iframe></body></html>";
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/html; charset=utf-8");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/";
        try {
            String opened = gateway("openBrowser", Map.of("headless", true, "networkIdleMillis", 500));
            assertTrue(opened.contains("browser opened"), opened);
            gateway("navigate", Map.of("url", url));
            String clicked = gateway("click", Map.of("locatorType", "id", "locatorValue", "load"));
            assertNotEquals("", clicked);

            String report = McpTestServer.text(core.requestMap("tools/call",
                    Map.of("name", "getWaitReport", "arguments", Map.of())));
            assertTrue(report.contains("click"), report);
            assertFalse(report.contains("callTool"), report);

            String frame = gateway("switchToFrameByNameOrId", Map.of("nameOrId", "editor"));
            assertEquals("Switched to frame editor", frame);
            assertEquals("inside", gateway("getText", Map.of("locatorType", "id", "locatorValue", "inner")));
        } finally {
            core.callTool("closeBrowser", Map.of("all", true));
            server.stop(0);
        }
    }

    private static String slow() {
        try {
            Thread.sleep(600);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return "loaded";
    }

    private static String gateway(String name, Map<String, Object> arguments) {
        return McpTestServer.text(core.requestMap("tools/call",
                Map.of("name", "callTool", "arguments", Map.of("name", name, "arguments", arguments))));
    }

    /** A value of the right type for each required parameter, enough to get past schema validation. */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> minimalArguments(Map<String, Object> schema) {
        Map<String, Object> args = new LinkedHashMap<>();
        Map<String, Object> properties = (Map<String, Object>) schema.getOrDefault("properties", Map.of());
        List<String> required = (List<String>) schema.getOrDefault("required", List.of());
        for (String name : required) {
            Map<String, Object> property = (Map<String, Object>) properties.get(name);
            Object type = property.get("type");
            List<?> values = (List<?>) property.get("enum");
            args.put(name, values != null && !values.isEmpty() ? values.get(0) : switch (String.valueOf(type)) {
                case "integer", "number" -> 1;
                case "boolean" -> false;
                case "object" -> Map.of();
                case "array" -> List.of();
                default -> "x";
            });
        }
        return args;
    }
}
