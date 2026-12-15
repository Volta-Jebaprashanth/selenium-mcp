package com.voltajeba.selenium.mcp.tools;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The toolsets {@code tools/list} returns, read once at startup from {@code --toolsets} (or
 * {@code --selenium.mcp.toolsets}, or the {@code SELENIUM_MCP_TOOLSETS} environment variable). Fixed for
 * the life of the process, so the tool list never changes during a chat and the client's prompt cache
 * keeps working. {@code all}, the default, lists every tool and adds no gateway tools.
 */
public final class ToolsetSelection {

    /** Property behind {@code --toolsets}; relaxed binding maps {@code SELENIUM_MCP_TOOLSETS} to it. */
    public static final String PROPERTY = "selenium.mcp.toolsets";

    private static final ToolsetSelection ALL = new ToolsetSelection(Set.of());

    /** Empty means all. */
    private final Set<String> enabled;

    private ToolsetSelection(Set<String> enabled) {
        this.enabled = enabled;
    }

    public static ToolsetSelection all() {
        return ALL;
    }

    /**
     * @param value comma-separated toolset names, {@code all}, or null/blank for {@code all}
     * @throws IllegalArgumentException naming the valid toolsets, when a name is not one of them
     */
    public static ToolsetSelection parse(String value) {
        if (value == null || value.isBlank()) {
            return ALL;
        }
        List<String> names = Arrays.stream(value.split(","))
                .map(s -> s.strip().toLowerCase(Locale.ROOT))
                .filter(s -> !s.isEmpty())
                .toList();
        List<String> unknown = names.stream()
                .filter(n -> !n.equals(Toolsets.ALL) && !Toolsets.names().contains(n))
                .toList();
        if (!unknown.isEmpty()) {
            throw new IllegalArgumentException("Unknown toolset" + (unknown.size() == 1 ? " " : "s ")
                    + String.join(", ", unknown) + " in --toolsets " + value.strip() + ". Valid toolsets: "
                    + Toolsets.ALL + ", " + String.join(", ", Toolsets.names()) + ".");
        }
        if (names.isEmpty() || names.contains(Toolsets.ALL)) {
            return ALL;
        }
        // Keep the registry's order, whatever order they were given in.
        Set<String> enabled = Toolsets.names().stream()
                .filter(names::contains)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (enabled.size() == Toolsets.names().size()) {
            return ALL;
        }
        return new ToolsetSelection(Collections.unmodifiableSet(enabled));
    }

    public boolean isAll() {
        return enabled.isEmpty();
    }

    /** @return the enabled toolsets in registry order; every toolset when this is {@code all} */
    public Set<String> enabled() {
        return isAll() ? Toolsets.names() : enabled;
    }

    public boolean isEnabled(String toolset) {
        return isAll() || enabled.contains(toolset);
    }

    /**
     * Whether {@code tools/list} returns this tool. Gateway tools are listed whenever the selection is
     * not {@code all}, and a tool with no toolset tag is listed rather than silently lost.
     */
    public boolean isListed(String tool) {
        if (isAll() || Toolsets.GATEWAY_TOOLS.contains(tool)) {
            return true;
        }
        String toolset = Toolsets.toolsetOf(tool);
        return toolset == null || enabled.contains(toolset);
    }

    /** The sentence appended to the server instructions when the selection is not {@code all}. */
    public String instructionsSentence() {
        List<String> hidden = Toolsets.names().stream().filter(n -> !enabled.contains(n)).toList();
        return "Only the " + String.join(", ", enabled) + " toolset" + (enabled.size() == 1 ? " is" : "s are")
                + " in the tool list; tools in the other toolsets (" + String.join(", ", hidden)
                + ") are still available: find them with listTools, get a tool's schema with describeTool, and run "
                + "it with callTool; listed tools have shortened descriptions, and describeTool gives any tool's full one.";
    }

    @Override
    public String toString() {
        return isAll() ? Toolsets.ALL : String.join(",", enabled);
    }
}
