package com.voltajeba.selenium.mcp.tools;

import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Every tool registered with the MCP server, by name: the same specifications, and so the same call
 * handlers, that {@code tools/call} dispatches to. {@link GatewayTools} looks tools up here.
 * <p>
 * Resolved on first use rather than at construction, because the gateway's own {@code @McpTool} methods
 * are part of the specifications this reads.
 */
@Component
public class ToolRegistry {

    private static final Logger log = LoggerFactory.getLogger(ToolRegistry.class);

    private final ObjectProvider<List<SyncToolSpecification>> specifications;
    private volatile Map<String, SyncToolSpecification> byName;

    public ToolRegistry(ObjectProvider<List<SyncToolSpecification>> specifications) {
        this.specifications = specifications;
    }

    /** @return every registered tool by name, in registration order */
    public Map<String, SyncToolSpecification> tools() {
        Map<String, SyncToolSpecification> tools = byName;
        if (tools == null) {
            synchronized (this) {
                if (byName == null) {
                    Map<String, SyncToolSpecification> map = new LinkedHashMap<>();
                    specifications.stream().flatMap(List::stream).forEach(s -> map.putIfAbsent(s.tool().name(), s));
                    map.keySet().stream()
                            .filter(n -> Toolsets.toolsetOf(n) == null && !Toolsets.GATEWAY_TOOLS.contains(n))
                            .forEach(n -> log.warn("Tool {} has no toolset in Toolsets; it is always listed", n));
                    byName = Collections.unmodifiableMap(map);
                }
                tools = byName;
            }
        }
        return tools;
    }

    public SyncToolSpecification find(String name) {
        return tools().get(name);
    }
}
