package com.voltajeba.selenium.mcp;

import java.util.ArrayList;
import java.util.List;

/**
 * Short forms of launch arguments, rewritten to the Spring properties behind them before Spring reads
 * them. {@code --toolsets core,frames} and {@code --toolsets=core,frames} both become
 * {@code --selenium.mcp.toolsets=core,frames}; Spring alone would read the space-separated form as a flag
 * with no value. As a command-line property it overrides the {@code SELENIUM_MCP_TOOLSETS} environment
 * variable.
 */
final class LaunchArguments {

    private static final String TOOLSETS = "--toolsets";
    private static final String TOOLSETS_PROPERTY = "--selenium.mcp.toolsets=";

    private LaunchArguments() {
    }

    static String[] normalize(String[] args) {
        List<String> result = new ArrayList<>(args.length);
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (arg.startsWith(TOOLSETS + "=")) {
                result.add(TOOLSETS_PROPERTY + arg.substring(TOOLSETS.length() + 1));
            } else if (arg.equals(TOOLSETS)) {
                boolean hasValue = i + 1 < args.length && !args[i + 1].startsWith("--");
                result.add(TOOLSETS_PROPERTY + (hasValue ? args[++i] : ""));
            } else {
                result.add(arg);
            }
        }
        return result.toArray(String[]::new);
    }
}
