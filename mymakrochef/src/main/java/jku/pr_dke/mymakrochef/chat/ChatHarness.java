package jku.pr_dke.mymakrochef.chat;

import jku.pr_dke.mymakrochef.ai.LlmClient;
import jku.pr_dke.mymakrochef.ai.LlmResult;
import jku.pr_dke.mymakrochef.ai.LlmMessage;
import jku.pr_dke.mymakrochef.ai.ToolCall;
import jku.pr_dke.mymakrochef.chat.trace.ChatTrace;
import jku.pr_dke.mymakrochef.chat.trace.TraceWriter;
import jku.pr_dke.mymakrochef.config.HarnessProperties;
import jku.pr_dke.mymakrochef.dto.*;
import jku.pr_dke.mymakrochef.nutrition.Nutrition;
import jku.pr_dke.mymakrochef.nutrition.NutritionArgs;
import jku.pr_dke.mymakrochef.nutrition.NutritionService;
import jku.pr_dke.mymakrochef.nutrition.RemainingArgs;
import jku.pr_dke.mymakrochef.recipe.RecipeFilters;
import jku.pr_dke.mymakrochef.retrieval.ProfileFilters;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static jku.pr_dke.mymakrochef.chat.ChatHarnessConstants.*;

/**
 * Der Harness verarbeitet eine Chat-Anfrage (AC-13.1, AC-13.2):
 * 1. Anfrage prüfen,
 * 2. den Kontext (Nachrichtenliste) aufbauen,
 * 3. die Modell-Schleife laufen lassen: Das Modell entscheidet selbst, ob es das Tool search_recipes aufruft.
 *    Der Harness führt das Tool aus, hängt das Ergebnis an den Kontext und fragt das Modell erneut,
 *    bis es eine fertige Antwort liefert oder das Limit erreicht ist,
 * 4. Trace schreiben und Antwort mit den Rezepten aus den Tool-Ergebnissen als Karten zurückgeben.
 */
@Service
public class ChatHarness {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static final Logger log = LoggerFactory.getLogger(ChatHarness.class);

    /**
     * Die Argumente, die das Modell an search_recipes schickt.
     *
     * @param count wie viele Rezepte der Nutzer möchte; {@code null} heißt Standardanzahl
     */
    record SearchArgs(List<String> ingredients, Integer count) {}

    private final RecipeSearchService recipeSearch;
    private final LlmClient llmClient;
    private final TraceWriter traceWriter;
    private final HarnessProperties properties;
    private final NutritionService nutritionService;
    private final ProfileFilters profileFilters;

    public ChatHarness(RecipeSearchService recipeSearch, LlmClient llmClient, TraceWriter traceWriter,
                       HarnessProperties properties, NutritionService nutritionService,
                       ProfileFilters profileFilters) {
        this.recipeSearch = recipeSearch;
        this.llmClient = llmClient;
        this.traceWriter = traceWriter;
        this.properties = properties;
        this.nutritionService = nutritionService;
        this.profileFilters = profileFilters;
    }

    public ChatResponse handle(ChatRequest request) {
        return handle(request, null);
    }

    public ChatResponse handle(ChatRequest request, UUID userId) {
        String message = validate(request);
        String timestamp = OffsetDateTime.now().toString();
        Set<String> pantryWords = selectedPantryNames(request.pantry());

        // Kontext aufbauen; welche Rezepte gesucht werden, entscheidet das Modell über das Tool
        String pantryText = pantryWords.isEmpty() ? "(none selected)" : String.join(", ", pantryWords);
        String userPrompt = "Message: " + message + "\nIngredients at home: " + pantryText;

        if (MEDICAL_WORDS.matcher(message).find()) {
            traceWriter.write(new ChatTrace(timestamp, message, new ArrayList<>(pantryWords), null, List.of(), List.of(),
                    false, 0, SYSTEM_PROMPT, userPrompt, null, MEDICAL_REPLY, MEDICAL_ERROR, 0, 0,
                    null, null, List.of()));
            return new ChatResponse(MEDICAL_REPLY, List.of());
        }
        RecipeFilters filters = userId == null ? null : profileFilters.forUser(userId);
        List<LlmMessage> context = new ArrayList<>();
        context.add(LlmMessage.system(SYSTEM_PROMPT));
        context.add(LlmMessage.user(userPrompt));

        // Werden von den Tool-Aufrufen gefüllt
        Set<String> searchWords = new LinkedHashSet<>();
        Map<Long, ScoredRecipe> found = new LinkedHashMap<>();
        // Die Rezepte der letzten Suchrunde: nur sie werden als Karten gezeigt
        List<ScoredRecipe> shown = new ArrayList<>();
        LoopResult loop = runLoop(context, searchWords, found, shown,
                new UserContext(pantryWords, filters, request.goals()));

        List<RecipeHit> hits = found.values().stream()
                .map(hit -> new RecipeHit(hit.recipe().getId(), hit.recipe().getName(), hit.score(), hit.rank(), hit.reason()))
                .toList();
        // searchMillis bleibt 0: die Suche läuft jetzt innerhalb der Schleife und zählt zu llmMillis
        traceWriter.write(new ChatTrace(timestamp, message, new ArrayList<>(pantryWords), filters,
                new ArrayList<>(searchWords), hits, true, loop.iterations(), SYSTEM_PROMPT, userPrompt,
                loop.model(), loop.reply(), loop.error(), 0, loop.millis(),
                loop.promptTokens(), loop.completionTokens(), context));

        List<RecipeCard> cards = shown.stream()
                .map(hit -> recipeSearch.toCard(hit.recipe(), pantryWords))
                .toList();
        String reply = loop.reply();
        if (cards.isEmpty() && LIMIT_REPLY.equals(reply)) {
            reply = LIMIT_REPLY_NO_RECIPES;
        }
        if (cards.isEmpty() && AI_UNAVAILABLE_REPLY.equals(reply)) {
            reply = AI_UNAVAILABLE_REPLY_NO_RECIPES;
        }
        return new ChatResponse(reply, cards);
    }

    /** Ergebnis der Modell-Schleife, für Antwort und Trace. */
    record LoopResult(String reply, int iterations, String model, String error, long millis,
                      Integer promptTokens, Integer completionTokens) {}

    /**
     * Modellaufruf mit der maximalen Anzahl an Iterations festgelegt in den HarnessProperties properties.maxIterations()
     * Jede Antwort des Modells wird an den Kontext angehängt, damit die nächste Runde sie sieht.
     * <p>
     * {@code shown} enthält danach die Rezepte der letzten Runde, in der eine Suche Treffer hatte.
     * Sucht das Modell später erneut (z. B. um die Suche einzugrenzen), ersetzt das die früheren Karten;
     * mehrere Suchen in derselben Runde (z. B. "ein Rezept mit Huhn und eins mit Reis") werden zusammengeführt.
     */
    LoopResult runLoop(List<LlmMessage> context, Set<String> searchWords, Map<Long, ScoredRecipe> found,
                       List<ScoredRecipe> shown, UserContext user) {
        long start = System.nanoTime();
        Instant deadline = Instant.now().plus(properties.maxDuration());
        int iterations = 0;
        String model = null;
        int promptTokens = 0;
        int completionTokens = 0;
        try {
            while (true) {
                String limit = limitReached(iterations, promptTokens, completionTokens, deadline);
                if (limit != null) {
                    return new LoopResult(LIMIT_REPLY, iterations, model, limit, millisSince(start),
                            promptTokens, completionTokens);
                }
                iterations++;
                LlmResult result = llmClient.chat(context, List.of(SEARCH_TOOL, NUTRITION_TOOL, REMAINING_TOOL));
                model = result.model();
                if (result.promptTokens() != null) {
                    promptTokens += result.promptTokens();
                }
                if (result.completionTokens() != null) {
                    completionTokens += result.completionTokens();
                }

                if (!result.hasToolCalls()) {
                    // fertige Antwort
                    context.add(LlmMessage.assistant(result.reply()));
                    return new LoopResult(result.reply(), iterations, model, null, millisSince(start),
                            promptTokens, completionTokens);
                }

                // Das Modell will suchen: erst seinen Aufruf in den Kontext, dann jedes Tool ausführen
                // und das Ergebnis anhängen. In der nächsten Runde sieht das Modell die Ergebnisse.
                context.add(LlmMessage.toolCalls(result.toolCalls()));
                Map<Long, ScoredRecipe> roundHits = new LinkedHashMap<>();
                for (ToolCall call : result.toolCalls()) {
                    String toolResult;
                    try {
                        toolResult = runTool(call, searchWords, found, roundHits, user);
                    } catch (JacksonException e) {
                        toolResult = "Error: arguments are not valid JSON";
                    } catch (RuntimeException e) {
                        log.warn("Tool {} fehlgeschlagen: {}", call.name(), e.getMessage());
                        toolResult = "Error: tool " + call.name() + " failed";
                    }
                    context.add(LlmMessage.toolResult(call.id(), toolResult));
                }
                if (!roundHits.isEmpty()) {
                    shown.clear();
                    shown.addAll(roundHits.values());
                }
            }
        } catch (RuntimeException e) {
            // Kein Anbieter erreichbar oder alle überlastet: die Rezepte werden trotzdem angezeigt
            return new LoopResult(AI_UNAVAILABLE_REPLY, iterations, model, e.getMessage(), millisSince(start),
                    promptTokens, completionTokens);
        }
    }

    /** Prüft die Anfrage und gibt die bereinigte Nachricht zurück; ungültige Anfragen ergeben HTTP 400. */
    private String validate(ChatRequest request) {
        if (request == null || request.message() == null || request.message().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "message must not be empty");
        }
        String message = request.message().strip();
        if (message.length() > properties.maxMessageLength()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "message must not be longer than " + properties.maxMessageLength() + " characters");
        }
        return message;
    }

    /** Die Namen der angehakten Vorratszutaten, klein geschrieben. */
    private static Set<String> selectedPantryNames(List<PantryItem> pantry) {
        if (pantry == null) {
            return Set.of();
        }
        return pantry.stream()
                .filter(item -> item != null && item.selected())
                .map(item -> item.name() == null ? "" : item.name().strip().toLowerCase())
                .filter(name -> !name.isEmpty())
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /**
     * Führt einen Tool-Aufruf des Modells aus und gibt das Ergebnis als Text für das Modell zurück.
     * Die Suchwörter und gefundenen Rezepte werden für Trace und Rezeptkarten gesammelt.
     */
    private String runTool(ToolCall call, Set<String> searchWords, Map<Long, ScoredRecipe> found,
                           Map<Long, ScoredRecipe> roundHits, UserContext user) {
        if (NUTRITION_TOOL.name().equals(call.name())) {
            return runNutritionTool(call, found);
        }
        if (REMAINING_TOOL.name().equals(call.name())) {
            return runRemainingTool(call, user);
        }
        if (!SEARCH_TOOL.name().equals(call.name())) {
            return "Error: unknown tool " + call.name();
        }
        SearchArgs args = JSON.readValue(call.arguments(), SearchArgs.class);
        Set<String> words = new LinkedHashSet<>();
        if (args.ingredients() != null) {
            args.ingredients().stream()
                    .filter(word -> word != null && !word.isBlank())
                    .forEach(word -> words.add(word.strip().toLowerCase()));
        }
        if (words.isEmpty()) {
            return "Error: ingredients must not be empty";
        }
        if (args.count() != null && args.count() < 1) {
            return "Error: count must be at least 1";
        }
        searchWords.addAll(words);

        int count = args.count() == null ? RecipeSearchService.DEFAULT_RECIPES : args.count();
        SearchResult result = recipeSearch.search(words, user.pantry(), user.filters(), user.remaining().get(), count);
        List<ScoredRecipe> hits = result.hits();
        hits.forEach(hit -> found.putIfAbsent(hit.recipe().getId(), hit));
        hits.forEach(hit -> roundHits.putIfAbsent(hit.recipe().getId(), hit));
        if (hits.isEmpty()) {
            return "{\"status\":\"NO_MATCH\",\"reason\":\"" + result.outcome() + "\"}";
        }
        // Das Modell bekommt die Rezepte als JSON-Liste, z. B. [{"id":1,"name":"Egg Salad","calories":300.0,...}]
        List<RecipeToolResult> results = hits.stream()
                .map(recipeSearch::toToolResult)
                .toList();
        return JSON.writeValueAsString(results);
    }

    private String runNutritionTool(ToolCall call, Map<Long, ScoredRecipe> found) {
        NutritionArgs args = JSON.readValue(call.arguments(), NutritionArgs.class);
        int portions = args.portions() == null ? 1 : args.portions();
        if (portions < 1) {
            return "Error: portions must be at least 1";
        }
        if (args.recipeId() == null || !found.containsKey(args.recipeId())) {
            return "Error: unknown recipeId, call search_recipes first";
        }
        return JSON.writeValueAsString(nutritionService.calculate(found.get(args.recipeId()).recipe(), portions));
    }

    private String runRemainingTool(ToolCall call, UserContext user) {
        Nutrition goals = user.goals();
        if (goals == null || goals.equals(new Nutrition(null, null, null, null))) {
            return "Error: no daily goals set, ask the user to enter them in the profile";
        }
        RemainingArgs args = JSON.readValue(call.arguments(), RemainingArgs.class);
        if (args.eaten() == null) {
            return "Error: eaten is missing";
        }
        Nutrition remaining = goals;
        for (Nutrition portion : args.eaten()) {
            remaining = nutritionService.remaining(remaining, portion);
        }
        // Für die nächste Suche merken: search_recipes reiht dann nach dem Restbudget (AC-11.3)
        user.remaining().set(remaining);
        return JSON.writeValueAsString(remaining);
    }

    private String limitReached(int iterations, int promptTokens, int completionTokens, Instant deadline) {
        if (iterations >= properties.maxIterations()) {
            return "Maximale Anzahl an Iterationen (" + properties.maxIterations() + ") erreicht";
        }
        if (promptTokens + completionTokens > properties.maxTokens()) {
            return "Token-Limit (" + properties.maxTokens() + ") erreicht";
        }
        if (!Instant.now().isBefore(deadline)) {
            return "Zeitlimit (" + properties.maxDuration() + ") überschritten";
        }
        return null;
    }


    private static long millisSince(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }
}
