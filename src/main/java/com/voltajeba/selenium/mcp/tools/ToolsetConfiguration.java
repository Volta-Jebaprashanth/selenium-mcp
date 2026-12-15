package com.voltajeba.selenium.mcp.tools;

import io.modelcontextprotocol.spec.McpServerTransportProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.mcp.customizer.McpSyncServerCustomizer;
import org.springframework.ai.mcp.server.common.autoconfigure.properties.McpServerProperties;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * Wires {@code --toolsets}: validates it at startup, filters {@code tools/list} down to the selected
 * toolsets plus the {@link GatewayTools}, and appends a sentence about them to the server instructions.
 * With {@code all} (the default) only the validation runs, and the server is unchanged.
 */
@Configuration(proxyBeanMethods = false)
public class ToolsetConfiguration {

    private static final Logger log = LoggerFactory.getLogger(ToolsetConfiguration.class);

    /** Fails startup on an unknown toolset name, rather than silently exposing fewer tools. */
    @Bean
    ToolsetSelection toolsetSelection(Environment environment) {
        ToolsetSelection selection = ToolsetSelection.parse(environment.getProperty(ToolsetSelection.PROPERTY));
        log.info("Toolsets listed: {}", selection);
        return selection;
    }

    /** Static, as a post-processor must be, so it reads the selection from the environment itself. */
    @Bean
    static BeanPostProcessor toolListFilter(Environment environment) {
        ToolsetSelection selection = ToolsetSelection.parse(environment.getProperty(ToolsetSelection.PROPERTY));
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (selection.isAll() || !(bean instanceof McpServerTransportProvider provider)) {
                    return bean;
                }
                return new ToolListFilteringTransportProvider(provider, selection::isListed);
            }
        };
    }

    @Bean
    @Conditional(ToolsetsSelectedCondition.class)
    McpSyncServerCustomizer toolsetInstructions(ToolsetSelection selection, McpServerProperties properties) {
        String base = properties.getInstructions();
        String sentence = selection.instructionsSentence();
        return builder -> builder.instructions(base == null || base.isBlank() ? sentence : base.strip() + " " + sentence);
    }
}
