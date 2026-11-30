package jku.pr_dke.mymakrochef.ai;

import java.util.Map;

public record ToolDefinition (
    String name,
    String description,
    Map<String, Object> parameters
)
{
}
