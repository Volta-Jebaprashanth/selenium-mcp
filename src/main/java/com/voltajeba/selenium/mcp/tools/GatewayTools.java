package com.voltajeba.selenium.mcp.tools;

import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.schema.JsonSchemaValidator;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.server.McpSyncServerExchange;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import io.modelcontextprotocol.util.ToolInputValidator;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * {@code listTools}, {@code describeTool} and {@code callTool}: reach every tool that {@code --toolsets}
 * keeps out of {@code tools/list}, without the tool list changing, so the client's prompt cache survives.
 * Registered only when the selection is not {@code all}.
 * <p>
 * {@code callTool} runs the same specification {@code tools/call} would, after the same input validation,
 * so auto-waits, the covered-click retry and {@code getWaitReport} entries are those of the real tool.
 * Unlike every other tool class this one carries no {@link ToolGroup}: it is governed by
 * {@code --toolsets} instead.
 */
@Component
@Conditional(ToolsetsSelectedCondition.class)
public class GatewayTools {

    private static final int MAX_SUGGESTIONS = 3;

    private final ToolRegistry registry;
    private final ToolsetSelection selection;
    private final JsonMapper jsonMapper;
    private final JsonSchemaValidator validator = McpJsonDefaults.getSchemaValidator();

    public GatewayTools(ToolRegistry registry, ToolsetSelection selection,
                        @Qualifier("mcpServerJsonMapper") JsonMapper jsonMapper) {
        this.registry = registry;
        this.selection = selection;
        this.jsonMapper = jsonMapper;
    }

    @McpTool(description = "Find tools not in your tool list; this server lists only some toolsets. No toolset: the "
            + "toolsets, what each covers and their tool counts. A toolset, or all: its tools, one line each. "
            + "Then use describeTool and callTool.")
    public String listTools(
            @McpToolParam(description = "Toolset, e.g. frames, alerts, network; or all. Omit for the toolsets.",
                    required = false) String toolset) {
        if (toolset == null || toolset.isBlank()) {
            return toolsetOverview();
        }
        String name = toolset.strip().toLowerCase(Locale.ROOT);
        if (name.equals(Toolsets.ALL)) {
            return allHiddenTools();
        }
        Toolsets.Toolset set = Toolsets.toolset(name);
        if (set == null) {
            String owner = Toolsets.toolsetOf(toolset.strip());
            if (owner != null) {
                return "'" + toolset.strip() + "' is a tool in the " + owner + " toolset, not a toolset. Call describeTool(\""
                        + toolset.strip() + "\") for its schema.";
            }
            return "Unknown toolset '" + toolset.strip() + "'. Toolsets: " + String.join(", ", Toolsets.names()) + ".";
        }
        List<Tool> tools = registered(set.tools());
        StringBuilder sb = new StringBuilder("Toolset ").append(set.name()).append(" (").append(tools.size())
                .append(tools.size() == 1 ? " tool" : " tools").append("): ").append(set.summary()).append('.');
        if (tools.size() < set.tools().size()) {
            sb.append(' ').append(set.tools().size() - tools.size())
                    .append(" more are switched off on this server by --selenium.mcp.tool-groups / exclude-tool-groups.");
        }
        sb.append(selection.isEnabled(set.name())
                ? "\nThese are in your tool list: call them directly."
                : "\nNot in your tool list: call describeTool(name) for a tool's schema, then callTool(name, arguments).");
        for (Tool tool : tools) {
            sb.append("\n- ").append(tool.name()).append(": ").append(summary(tool.description()));
        }
        return sb.toString();
    }

    @McpTool(description = "Full description and input schema of any tool: call it before first using a tool not in "
            + "your tool list, or for the full text of a listed tool, whose descriptions are shortened.")
    public String describeTool(
            @McpToolParam(description = "Tool name, or several separated by commas.", required = true) String name) {
        List<String> names = Arrays.stream(name == null ? new String[0] : name.split(","))
                .map(String::strip).filter(s -> !s.isEmpty()).distinct().toList();
        if (names.isEmpty()) {
            return "Give a tool name. Call listTools to find one.";
        }
        List<Tool> tools = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        for (String n : names) {
            SyncToolSpecification spec = registry.find(n);
            if (spec == null) {
                errors.add(unknownTool(n));
            } else {
                tools.add(spec.tool());
            }
        }
        if (!errors.isEmpty()) {
            return String.join("\n", errors);
        }
        return tools.size() == 1 ? jsonMapper.writeValueAsString(tools.get(0)) : jsonMapper.writeValueAsString(tools);
    }

    @McpTool(description = "Run any tool by name, with the same result as a direct call, waits and wait report "
            + "included. Arguments are checked against its schema; a mismatch returns the expected schema.")
    public CallToolResult callTool(
            @McpToolParam(description = "Tool to run.", required = true) String name,
            @McpToolParam(description = "Its arguments as an object, e.g. {\"nameOrId\": \"editor\"}.", required = false)
            Map<String, Object> arguments,
            McpSyncServerExchange exchange) {
        String toolName = name == null ? "" : name.strip();
        if (Toolsets.GATEWAY_TOOLS.contains(toolName)) {
            return error(toolName + " is in your tool list: call it directly, not through callTool.");
        }
        SyncToolSpecification spec = registry.find(toolName);
        if (spec == null) {
            return error(unknownTool(toolName));
        }
        Map<String, Object> args = arguments == null ? Map.of() : arguments;
        // The same check tools/call makes before dispatching, which the client could not make here.
        CallToolResult invalid = ToolInputValidator.validate(spec.tool(), args, true, validator);
        if (invalid != null) {
            return error(text(invalid) + "\nExpected input schema for " + toolName + ": "
                    + jsonMapper.writeValueAsString(spec.tool().inputSchema()));
        }
        try {
            return spec.callHandler().apply(exchange, new CallToolRequest(toolName, args, null));
        } catch (RuntimeException e) {
            return error("Failed to run " + toolName + ": " + ErrorMessages.of(e));
        }
    }

    private String toolsetOverview() {
        StringBuilder sb = new StringBuilder("Toolsets. Listed ones are in your tool list; reach the tools of the others "
                + "with listTools(toolset), describeTool(name) and callTool(name, arguments).");
        for (String name : Toolsets.names()) {
            Toolsets.Toolset set = Toolsets.toolset(name);
            sb.append("\n- ").append(name).append(" (").append(registered(set.tools()).size()).append(
                    selection.isEnabled(name) ? ", listed" : "").append("): ").append(set.summary());
        }
        return sb.toString();
    }

    private String allHiddenTools() {
        StringBuilder sb = new StringBuilder("Tools not in your tool list: call describeTool(name) for a tool's schema, "
                + "then callTool(name, arguments).");
        int count = 0;
        for (String name : Toolsets.names()) {
            if (selection.isEnabled(name)) {
                continue;
            }
            for (Tool tool : registered(Toolsets.toolset(name).tools())) {
                sb.append("\n- ").append(tool.name()).append(" (").append(name).append("): ")
                        .append(summary(tool.description()));
                count++;
            }
        }
        return count == 0 ? "Every tool of this server is in your tool list." : sb.toString();
    }

    private List<Tool> registered(List<String> names) {
        return names.stream().map(registry::find).filter(s -> s != null).map(SyncToolSpecification::tool).toList();
    }

    private String unknownTool(String name) {
        if (Toolsets.toolsetOf(name) != null) {
            return "Tool '" + name + "' is switched off on this server by --selenium.mcp.tool-groups / "
                    + "--selenium.mcp.exclude-tool-groups.";
        }
        List<String> close = closestNames(name);
        if (close.isEmpty()) {
            return "Unknown tool '" + name + "'. Call listTools() to see the toolsets.";
        }
        Set<String> toolsets = close.stream().map(Toolsets::toolsetOf).filter(t -> t != null)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        String suggestions = close.stream()
                .map(n -> Toolsets.toolsetOf(n) == null ? n : n + " (" + Toolsets.toolsetOf(n) + ")")
                .collect(Collectors.joining(", "));
        return "Unknown tool '" + name + "'. Did you mean: " + suggestions + "?"
                + (toolsets.isEmpty() ? "" : " Call listTools(\"" + toolsets.iterator().next() + "\") to see that toolset.");
    }

    List<String> closestNames(String name) {
        String query = name.toLowerCase(Locale.ROOT);
        int threshold = Math.max(2, query.length() / 3);
        record Candidate(String name, int distance) {
        }
        return registry.tools().keySet().stream()
                .filter(n -> !Toolsets.GATEWAY_TOOLS.contains(n))
                .map(n -> {
                    String lower = n.toLowerCase(Locale.ROOT);
                    int distance = editDistance(query, lower);
                    // A fragment of a name ("frame", "cookie") is as good a hint as a typo.
                    if (query.length() >= 4 && lower.contains(query)) {
                        distance = Math.min(distance, 1);
                    }
                    return new Candidate(n, distance);
                })
                .filter(c -> c.distance() <= threshold)
                .sorted(Comparator.comparingInt(Candidate::distance).thenComparing(Candidate::name))
                .limit(MAX_SUGGESTIONS)
                .map(Candidate::name)
                .toList();
    }

    static int editDistance(String a, String b) {
        int[] previous = new int[b.length() + 1];
        int[] current = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            previous[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            current[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                current[j] = Math.min(Math.min(current[j - 1] + 1, previous[j] + 1), previous[j - 1] + cost);
            }
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        return previous[b.length()];
    }

    /** The first sentence of a description, for one line of listTools. */
    static String summary(String description) {
        String sentence = CompactToolListing.firstSentence(description, CompactToolListing.TOOL_DESCRIPTION);
        return sentence == null ? "" : sentence;
    }

    private static String text(CallToolResult result) {
        return result.content().stream()
                .filter(TextContent.class::isInstance)
                .map(c -> ((TextContent) c).text())
                .collect(Collectors.joining("\n"));
    }

    private static CallToolResult error(String message) {
        return CallToolResult.builder().addTextContent(message).isError(true).build();
    }
}
