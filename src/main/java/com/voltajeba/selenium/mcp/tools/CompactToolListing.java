package com.voltajeba.selenium.mcp.tools;

import io.modelcontextprotocol.spec.McpSchema.Tool;
import io.modelcontextprotocol.spec.McpSchema.ToolAnnotations;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The shortened form of a tool that {@code tools/list} sends when {@code --toolsets} is not {@code all}:
 * the first sentence of the tool's description, short parameter descriptions, and none of the metadata
 * that only restates MCP defaults or Java integer widths. Names, types, enums and required parameters are
 * untouched, so the schema accepts exactly the arguments the full one does. {@code describeTool} gives the full form.
 * <p>
 * Required parameters keep more of their description than optional ones: the model has to fill them
 * in on every call, while an optional one it needs can be looked up.
 */
final class CompactToolListing {

    static final int TOOL_DESCRIPTION = 160;
    static final int REQUIRED_PARAMETER = 200;
    static final int OPTIONAL_PARAMETER = 60;

    private CompactToolListing() {
    }

    static Tool compact(Tool tool) {
        boolean gateway = Toolsets.GATEWAY_TOOLS.contains(tool.name());
        return new Tool(tool.name(),
                tool.title() == null || tool.title().equals(tool.name()) ? null : tool.title(),
                // Gateway descriptions are written to be short already, and the model needs all of them.
                gateway ? tool.description() : firstSentence(tool.description(), TOOL_DESCRIPTION),
                compactSchema(tool.inputSchema(), !gateway),
                tool.outputSchema(),
                onlyDefaults(tool.annotations()) ? null : tool.annotations(),
                tool.meta(),
                tool.icons());
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> compactSchema(Map<String, Object> schema, boolean shortenDescriptions) {
        Map<String, Object> result = new LinkedHashMap<>(schema);
        // 2020-12 is the dialect MCP assumes when $schema is absent.
        result.remove("$schema");
        if (!shortenDescriptions || !(schema.get("properties") instanceof Map<?, ?> properties)) {
            return result;
        }
        Set<?> required = schema.get("required") instanceof List<?> list ? Set.copyOf(list) : Set.of();
        Map<String, Object> shortened = new LinkedHashMap<>();
        properties.forEach((name, value) -> {
            if (!(value instanceof Map<?, ?> property)) {
                shortened.put((String) name, value);
                return;
            }
            Map<String, Object> copy = new LinkedHashMap<>((Map<String, Object>) property);
            if (property.get("description") instanceof String description) {
                copy.put("description", firstSentence(description,
                        required.contains(name) ? REQUIRED_PARAMETER : OPTIONAL_PARAMETER));
            }
            // Java's integer widths: an annotation in JSON Schema 2020-12, not a constraint, and no use to the model.
            if ("int32".equals(property.get("format")) || "int64".equals(property.get("format"))) {
                copy.remove("format");
            }
            shortened.put((String) name, copy);
        });
        result.put("properties", shortened);
        return result;
    }

    /** Annotations equal to the MCP defaults say nothing a client wouldn't assume without them. */
    static boolean onlyDefaults(ToolAnnotations a) {
        return a == null || ((a.title() == null || a.title().isEmpty())
                && !Boolean.TRUE.equals(a.readOnlyHint())
                && !Boolean.FALSE.equals(a.destructiveHint())
                && !Boolean.TRUE.equals(a.idempotentHint())
                && !Boolean.FALSE.equals(a.openWorldHint())
                && !Boolean.TRUE.equals(a.returnDirect()));
    }

    /** The first sentence of a description, cut at a word boundary if longer than {@code max}. */
    static String firstSentence(String description, int max) {
        if (description == null || description.isBlank()) {
            return description;
        }
        String text = description.strip().replaceAll("\\s+", " ");
        int end = -1;
        for (int i = 0; i < text.length() - 1; i++) {
            if (text.charAt(i) == '.' && text.charAt(i + 1) == ' ' && !endsWithAbbreviation(text, i)) {
                end = i + 1;
                break;
            }
        }
        String sentence = end < 0 ? text : text.substring(0, end);
        if (sentence.length() <= max) {
            return sentence;
        }
        int cut = sentence.lastIndexOf(' ', max - 3);
        String head = sentence.substring(0, cut > max / 2 ? cut : max - 3).strip();
        return head.replaceAll("[,;:(-]+$", "") + "...";
    }

    private static boolean endsWithAbbreviation(String text, int periodIndex) {
        String before = text.substring(0, periodIndex + 1).toLowerCase(Locale.ROOT);
        return before.endsWith("e.g.") || before.endsWith("i.e.") || before.endsWith("etc.") || before.endsWith("vs.");
    }
}
