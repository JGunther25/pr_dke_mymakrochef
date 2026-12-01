package jku.pr_dke.mymakrochef.ai;

import java.util.Map;

/**
 * Ein Tool-Aufruf, den das Modell anfordert.
 *
 * @param id           verbindet den Aufruf mit seinem Ergebnis (tool_call_id)
 * @param name         der Name des Tools, z. B. "search_recipes"
 * @param arguments    die Argumente als JSON-Text, z. B. {"ingredients":["eggs"]}
 * @param extraContent anbieterspezifische Zusatzdaten (extra_content), die unverändert zurückgeschickt werden
 *                     müssen. Gemini legt dort die thought_signature ab und lehnt die nächste Runde ohne sie ab.
 *                     Bei anderen Anbietern null.
 */
public record ToolCall(String id, String name, String arguments, Map<String, Object> extraContent) {

    /** Tool-Aufruf ohne Zusatzdaten. */
    public ToolCall(String id, String name, String arguments) {
        this(id, name, arguments, null);
    }
}
