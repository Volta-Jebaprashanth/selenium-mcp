package com.voltajeba.selenium.mcp.tools;

import org.junit.jupiter.api.Test;
import org.springframework.ai.mcp.annotation.McpTool;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every tool is tagged with exactly one toolset, and every tag names a real tool. A new tool fails
 * here until it is added to {@link Toolsets}.
 */
class ToolsetsTest {

    private static final List<Class<?>> TOOL_CLASSES = List.of(
            ActionsTools.class, AlertTools.class, ApiTools.class, BrowserTools.class, CookieTools.class,
            ElementQueryTools.class, FileTools.class, FrameTools.class, NetworkTools.class, PageSourceTools.class,
            ScreenshotTools.class, ScriptTools.class, SelectTools.class, SystemTools.class, WaitTools.class,
            WindowTools.class);

    static List<String> toolNames(Class<?> type) {
        return Arrays.stream(type.getDeclaredMethods())
                .filter(m -> m.isAnnotationPresent(McpTool.class))
                .map(ToolsetsTest::toolName)
                .toList();
    }

    private static String toolName(Method method) {
        String name = method.getAnnotation(McpTool.class).name();
        return name == null || name.isEmpty() ? method.getName() : name;
    }

    @Test
    void everyToolIsInExactlyOneToolset() {
        List<String> tools = new ArrayList<>();
        TOOL_CLASSES.forEach(c -> tools.addAll(toolNames(c)));
        assertEquals(122, tools.size(), "tool count");
        assertEquals(tools.size(), new HashSet<>(tools).size(), "duplicate tool names");

        List<String> untagged = tools.stream().filter(t -> Toolsets.toolsetOf(t) == null).toList();
        assertTrue(untagged.isEmpty(), "tools with no toolset in Toolsets: " + untagged);

        Set<String> stale = new HashSet<>(Toolsets.taggedTools());
        tools.forEach(stale::remove);
        assertTrue(stale.isEmpty(), "Toolsets names tools that don't exist: " + stale);
    }

    @Test
    void toolsetSizesMatchTheDesign() {
        assertEquals(List.of("core", "navigation", "inspect", "actions", "network", "waits", "select", "scripts",
                "http", "frames", "alerts", "cookies", "output"), List.copyOf(Toolsets.names()));
        assertEquals(List.of(22, 15, 14, 12, 12, 12, 6, 6, 6, 5, 5, 5, 2), Toolsets.names().stream()
                .map(n -> Toolsets.toolset(n).tools().size()).toList());
    }

    @Test
    void gatewayToolsAreTheGatewayClassesMethodsAndInNoToolset() {
        assertEquals(Set.copyOf(Toolsets.GATEWAY_TOOLS), Set.copyOf(toolNames(GatewayTools.class)));
        Toolsets.GATEWAY_TOOLS.forEach(t -> assertEquals(null, Toolsets.toolsetOf(t)));
        Set<String> all = TOOL_CLASSES.stream().flatMap(c -> toolNames(c).stream()).collect(Collectors.toSet());
        Toolsets.GATEWAY_TOOLS.forEach(t -> assertFalse(all.contains(t), t + " clashes with a tool"));
    }
}
