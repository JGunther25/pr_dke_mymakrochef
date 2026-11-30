package jku.pr_dke.mymakrochef.ai;

import java.util.List;

/**
 * Eine Nachricht im Kontext des Modells, wie sie die OpenAI-kompatible Schnittstelle erwartet.
 * Der Harness sammelt diese Nachrichten über mehrere Runden: Will das Modell ein Tool aufrufen,
 * kommt seine Nachricht mit den Tool-Aufrufen dazu und danach pro Aufruf eine TOOL-Nachricht mit dem Ergebnis.
 *
 * @param toolCalls  die Tool-Aufrufe des Modells (nur bei ASSISTANT, sonst leer)
 * @param toolCallId zu welchem Aufruf ein Tool-Ergebnis gehört (nur bei TOOL, sonst null)
 */
public record LlmMessage(Role role, String content, List<ToolCall> toolCalls, String toolCallId) {

    public static LlmMessage system(String content) {
        return new LlmMessage(Role.SYSTEM, content, List.of(), null);
    }

    public static LlmMessage user(String content) {
        return new LlmMessage(Role.USER, content, List.of(), null);
    }

    public static LlmMessage assistant(String content) {
        return new LlmMessage(Role.ASSISTANT, content, List.of(), null);
    }

    /** Die Antwort, in der das Modell Tools aufrufen will. Sie muss vor den Tool-Ergebnissen im Kontext stehen. */
    public static LlmMessage toolCalls(List<ToolCall> calls) {
        return new LlmMessage(Role.ASSISTANT, null, calls, null);
    }

    /** Das Ergebnis eines Tools, über die id mit dem Aufruf verbunden. */
    public static LlmMessage toolResult(String toolCallId, String content) {
        return new LlmMessage(Role.TOOL, content, List.of(), toolCallId);
    }
}
