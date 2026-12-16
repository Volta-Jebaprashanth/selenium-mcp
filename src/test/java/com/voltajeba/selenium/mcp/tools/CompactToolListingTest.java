package com.voltajeba.selenium.mcp.tools;

import io.modelcontextprotocol.spec.McpSchema.Tool;
import io.modelcontextprotocol.spec.McpSchema.ToolAnnotations;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompactToolListingTest {

    private static final ToolAnnotations DEFAULTS = new ToolAnnotations("", false, true, false, true, null);

    private static Tool tool(String name, ToolAnnotations annotations) {
        Map<String, Object> schema = Map.of(
                "$schema", "https://json-schema.org/draft/2020-12/schema",
                "type", "object",
                "properties", Map.of(
                        "url", Map.of("type", "string", "description", "The URL to open. Must be absolute."),
                        "session", Map.of("type", "string", "description",
                                "Name for this browser session (1-32 letters, digits, '-' or '_'). Only needed for several.")),
                "required", List.of("url"));
        return new Tool(name, name, "Open a page. Then wait for it.", schema, null, annotations, null, null);
    }

    @Test
    @SuppressWarnings("unchecked")
    void shortensDescriptionsAndDropsDefaultMetadata() {
        Tool compact = CompactToolListing.compact(tool("navigate", DEFAULTS));
        assertEquals("Open a page.", compact.description());
        assertNull(compact.title());
        assertNull(compact.annotations());
        assertFalse(compact.inputSchema().containsKey("$schema"));
        assertEquals(List.of("url"), compact.inputSchema().get("required"));
        Map<String, Map<String, Object>> props = (Map<String, Map<String, Object>>) compact.inputSchema().get("properties");
        assertEquals("The URL to open.", props.get("url").get("description"));
        String session = (String) props.get("session").get("description");
        assertTrue(session.length() <= CompactToolListing.OPTIONAL_PARAMETER && session.endsWith("..."), session);
        assertEquals("string", props.get("session").get("type"));
    }

    @Test
    void keepsAnnotationsThatSaySomething() {
        ToolAnnotations readOnly = new ToolAnnotations("", true, false, true, true, null);
        assertSame(readOnly, CompactToolListing.compact(tool("getTitle", readOnly)).annotations());
    }

    @Test
    void gatewayToolsKeepTheirWholeText() {
        Tool compact = CompactToolListing.compact(tool("callTool", DEFAULTS));
        assertEquals("Open a page. Then wait for it.", compact.description());
        assertNull(compact.annotations());
    }

    @Test
    void theLocatorStrategyListSurvivesWhole() {
        assertEquals(ElementMatch.LOCATOR_TYPE_DESC, CompactToolListing.firstSentence(ElementMatch.LOCATOR_TYPE_DESC,
                CompactToolListing.REQUIRED_PARAMETER));
    }

    @Test
    void firstSentenceCutsAtWordsAndSkipsAbbreviations() {
        assertEquals("Size as WxH, e.g. 1920x1080.", CompactToolListing.firstSentence("Size as WxH, e.g. 1920x1080. More.", 160));
        assertEquals("Wait strategy: after each action...",
                CompactToolListing.firstSentence("Wait strategy: after each action, wait until idle.", 40));
    }
}
