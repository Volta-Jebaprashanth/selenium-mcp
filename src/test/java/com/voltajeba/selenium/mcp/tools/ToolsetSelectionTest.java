package com.voltajeba.selenium.mcp.tools;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ToolsetSelectionTest {

    @Test
    void missingBlankOrAllMeansAll() {
        assertTrue(ToolsetSelection.parse(null).isAll());
        assertTrue(ToolsetSelection.parse("  ").isAll());
        assertTrue(ToolsetSelection.parse("all").isAll());
        assertTrue(ToolsetSelection.parse("core,ALL").isAll());
        assertTrue(ToolsetSelection.parse(" , ").isAll());
    }

    @Test
    void namingEveryToolsetIsAll() {
        assertTrue(ToolsetSelection.parse(String.join(",", Toolsets.names())).isAll());
    }

    @Test
    void parsesCaseAndSpacingInRegistryOrder() {
        ToolsetSelection selection = ToolsetSelection.parse(" Frames, core ,alerts");
        assertFalse(selection.isAll());
        assertEquals(List.of("core", "frames", "alerts"), List.copyOf(selection.enabled()));
    }

    @Test
    void unknownToolsetFailsWithTheValidNames() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> ToolsetSelection.parse("core,frame"));
        assertTrue(e.getMessage().contains("Unknown toolset frame"), e.getMessage());
        assertTrue(e.getMessage().contains("Valid toolsets: all, core, navigation"), e.getMessage());
    }

    @Test
    void listsEnabledToolsetsAndGatewayToolsOnly() {
        ToolsetSelection core = ToolsetSelection.parse("core");
        assertTrue(core.isListed("click"));
        assertTrue(core.isListed("callTool"));
        assertFalse(core.isListed("switchToFrame"));
        assertTrue(core.isListed("someUntaggedTool"), "an untagged tool is listed rather than lost");
        assertTrue(ToolsetSelection.all().isListed("switchToFrame"));
    }

    @Test
    void instructionsNameTheEnabledToolsetsAndTheGateway() {
        String sentence = ToolsetSelection.parse("core").instructionsSentence();
        assertTrue(sentence.startsWith("Only the core toolset is in the tool list"), sentence);
        assertTrue(sentence.contains("(navigation, inspect, actions,"), sentence);
        assertTrue(sentence.contains("listTools"), sentence);
        assertTrue(ToolsetSelection.parse("core,frames").instructionsSentence()
                .startsWith("Only the core, frames toolsets are"));
    }
}
