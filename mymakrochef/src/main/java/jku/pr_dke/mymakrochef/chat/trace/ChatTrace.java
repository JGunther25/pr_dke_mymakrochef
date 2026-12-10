package jku.pr_dke.mymakrochef.chat.trace;

import jku.pr_dke.mymakrochef.ai.LlmMessage;
import jku.pr_dke.mymakrochef.dto.RecipeHit;
import jku.pr_dke.mymakrochef.recipe.RecipeFilters;

import java.util.List;

/**
 * Protokoll einer Chat-Anfrage (Trace): was eingegeben, gesucht, gefunden und an das LLM geschickt wurde,
 * was zurückkam und wie lange es gedauert hat. Wird als eine Zeile in eine JSONL-Datei geschrieben.
 * context enthält alle Nachrichten, die das Modell gesehen hat, auch Tool-Aufrufe und Tool-Ergebnisse.
 */
public record ChatTrace(
        String timestamp,
        String message,
        List<String> pantry,
        RecipeFilters filters,
        List<String> searchWords,
        List<RecipeHit> hits,
        boolean llmCalled,
        int iterations,
        String systemPrompt,
        String userPrompt,
        String model,
        String reply,
        String error,
        long searchMillis,
        long llmMillis,
        Integer promptTokens,
        Integer completionTokens,
        List<LlmMessage> context) {
}
