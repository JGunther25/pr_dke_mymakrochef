package jku.pr_dke.mymakrochef.ai;

import java.util.List;

/**
 * Antwort des Modells mit dem tatsächlich verwendeten Anbieter/Modell, für Antwort und Trace.
 * Will das Modell Tools aufrufen, stehen sie in toolCalls und reply ist oft leer.
 */
public record LlmResult(String reply, String model, Integer promptTokens, Integer completionTokens,
                        List<ToolCall> toolCalls) {

    /** Antwort ohne Tool-Aufrufe. */
    public LlmResult(String reply, String model, Integer promptTokens, Integer completionTokens) {
        this(reply, model, promptTokens, completionTokens, List.of());
    }

    public boolean hasToolCalls() {
        return toolCalls != null && !toolCalls.isEmpty();
    }
}
