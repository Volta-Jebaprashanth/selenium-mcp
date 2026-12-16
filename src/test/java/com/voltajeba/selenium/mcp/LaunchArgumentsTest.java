package com.voltajeba.selenium.mcp;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

class LaunchArgumentsTest {

    @Test
    void spaceSeparatedToolsetsBecomesTheProperty() {
        assertArrayEquals(new String[]{"--selenium.mcp.toolsets=core,frames", "--other=1"},
                LaunchArguments.normalize(new String[]{"--toolsets", "core,frames", "--other=1"}));
    }

    @Test
    void equalsFormBecomesTheProperty() {
        assertArrayEquals(new String[]{"--selenium.mcp.toolsets=core"},
                LaunchArguments.normalize(new String[]{"--toolsets=core"}));
    }

    @Test
    void toolsetsWithoutValueMeansDefault() {
        assertArrayEquals(new String[]{"--selenium.mcp.toolsets=", "--logging.file.name=x"},
                LaunchArguments.normalize(new String[]{"--toolsets", "--logging.file.name=x"}));
    }

    @Test
    void otherArgumentsAreUntouched() {
        String[] args = {"--selenium.mcp.toolsets=all", "--selenium.mcp.max-sessions=3"};
        assertArrayEquals(args, LaunchArguments.normalize(args));
    }
}
