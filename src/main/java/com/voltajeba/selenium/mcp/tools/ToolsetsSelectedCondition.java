package com.voltajeba.selenium.mcp.tools;

import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;

/**
 * Matches when {@code --toolsets} is anything but {@code all}: the gateway tools and the instructions
 * sentence exist only then, so with the default the server is exactly what it was without toolsets.
 * An invalid value also matches; the {@link ToolsetSelection} bean then fails startup with the list of
 * valid names.
 */
class ToolsetsSelectedCondition implements Condition {

    @Override
    public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
        try {
            return !ToolsetSelection.parse(context.getEnvironment().getProperty(ToolsetSelection.PROPERTY)).isAll();
        } catch (IllegalArgumentException e) {
            return true;
        }
    }
}
