package com.voltajeba.selenium.mcp.tools;


import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
@ToolGroup("system")
public class SystemTools {

    private final String serverVersion;

    public SystemTools(@Value("${spring.ai.mcp.server.version}") String serverVersion) {
        this.serverVersion = serverVersion;
    }

    @McpTool(description = "Check that the Selenium MCP server process is running and responsive. Returns its version; does not report browser state.")
    public String getStatus() {
        return "Server is running. selenium-mcp version: " + serverVersion;
    }

}
