package jku.pr_dke.mymakrochef.chat;

import jku.pr_dke.mymakrochef.ai.LlmClient;
import jku.pr_dke.mymakrochef.ai.LlmResult;
import jku.pr_dke.mymakrochef.ai.LlmMessage;
import jku.pr_dke.mymakrochef.ai.ToolCall;
import jku.pr_dke.mymakrochef.chat.trace.ChatTrace;
import jku.pr_dke.mymakrochef.chat.trace.TraceWriter;
import jku.pr_dke.mymakrochef.config.HarnessProperties;
import jku.pr_dke.mymakrochef.dto.*;
import jku.pr_dke.mymakrochef.mealplan.MealPlan;
import jku.pr_dke.mymakrochef.mealplan.MealPlanRequest;
import jku.pr_dke.mymakrochef.mealplan.MealPlanService;
import jku.pr_dke.mymakrochef.mealplan.MealSlot;
import jku.pr_dke.mymakrochef.mealplan.PlannedDay;
import jku.pr_dke.mymakrochef.mealplan.PlannedMeal;
import jku.pr_dke.mymakrochef.nutrition.Nutrition;
import jku.pr_dke.mymakrochef.nutrition.NutritionArgs;
import jku.pr_dke.mymakrochef.nutrition.NutritionService;
import jku.pr_dke.mymakrochef.nutrition.RemainingArgs;
import jku.pr_dke.mymakrochef.recipe.RecipeFilters;
import jku.pr_dke.mymakrochef.retrieval.ProfileFilters;
import jku.pr_dke.mymakrochef.retrieval.RetrievalOutcome;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.TextStyle;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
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

    /** So viele frühere Nachrichten bekommt das Modell höchstens mit. */
    static final int MAX_HISTORY = 10;

    /** So viele gezeigte Rezepte pro früherer Antwort werden höchstens übernommen (ein Wochenplan hat bis zu 28). */
    static final int MAX_RECIPES_PER_ENTRY = 30;

    /**
     * Die Argumente, die das Modell an search_recipes schickt.
     *
     * minProtein bis maxMinutes sind Grenzen pro Portion aus der Nachricht, {@code null} heißt keine Grenze.
     *
     * @param count wie viele Rezepte der Nutzer möchte; {@code null} heißt Standardanzahl
     */
    record SearchArgs(List<String> ingredients, Integer count, Double minProtein, Double maxCalories,
                      Double maxCarbs, Double maxFat, Integer maxMinutes) {

        SearchLimits limits() {
            return new SearchLimits(minProtein, maxCalories, maxCarbs, maxFat, maxMinutes);
        }
    }

    /**
     * Die Argumente, die das Modell an create_meal_plan schickt.
     *
     * @param start "today" oder "tomorrow"; {@code null} heißt morgen
     * @param days  Anzahl der Tage; {@code null} heißt 1, mehr als 7 werden auf 7 begrenzt
     * @param meals Mahlzeiten pro Tag; {@code null} oder leer heißt Frühstück, Mittag- und Abendessen
     */
    record MealPlanArgs(String start, Integer days, List<String> meals, List<String> ingredients) {}

    private final RecipeSearchService recipeSearch;
    private final LlmClient llmClient;
    private final TraceWriter traceWriter;
    private final HarnessProperties properties;
    private final NutritionService nutritionService;
    private final ProfileFilters profileFilters;
    private final MealPlanService mealPlanService;

    public ChatHarness(RecipeSearchService recipeSearch, LlmClient llmClient, TraceWriter traceWriter,
                       HarnessProperties properties, NutritionService nutritionService,
                       ProfileFilters profileFilters, MealPlanService mealPlanService) {
        this.recipeSearch = recipeSearch;
        this.llmClient = llmClient;
        this.traceWriter = traceWriter;
        this.properties = properties;
        this.nutritionService = nutritionService;
        this.profileFilters = profileFilters;
        this.mealPlanService = mealPlanService;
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
        List<ChatHistoryEntry> history = recentHistory(request.history());
        history.forEach(entry -> context.add(toMessage(entry)));
        context.add(LlmMessage.user(userPrompt));

        // Wird von den Tool-Aufrufen gefüllt
        ToolState tools = new ToolState();
        recipeSearch.recipesByIds(shownRecipeIds(history))
                .forEach(recipe -> tools.earlier.put(recipe.getId(), new ScoredRecipe(recipe, 0)));
        LoopResult loop = runLoop(context, tools, new UserContext(pantryWords, filters, request.goals()));

        List<RecipeHit> hits = tools.found.values().stream()
                .map(hit -> new RecipeHit(hit.recipe().getId(), hit.recipe().getName(), hit.score(), hit.rank(), hit.reason()))
                .toList();
        // searchMillis bleibt 0: die Suche läuft jetzt innerhalb der Schleife und zählt zu llmMillis
        traceWriter.write(new ChatTrace(timestamp, message, new ArrayList<>(pantryWords), filters,
                new ArrayList<>(tools.searchWords), hits, true, loop.iterations(), SYSTEM_PROMPT, userPrompt,
                loop.model(), loop.reply(), loop.error(), 0, loop.millis(),
                loop.promptTokens(), loop.completionTokens(), context));

        MealPlanView mealPlan = tools.mealPlan == null ? null : toView(tools.mealPlan, pantryWords);
        // Mit Essensplan zeigt das Frontend die Rezepte im Plan, nicht zusätzlich als lose Karten
        List<RecipeCard> cards = mealPlan != null ? List.of() : tools.shown.stream()
                .map(hit -> recipeSearch.toCard(hit.recipe(), pantryWords))
                .toList();
        String reply = loop.reply();
        boolean nothingToShow = cards.isEmpty() && mealPlan == null;
        if (nothingToShow && LIMIT_REPLY.equals(reply)) {
            reply = LIMIT_REPLY_NO_RECIPES;
        }
        if (nothingToShow && AI_UNAVAILABLE_REPLY.equals(reply)) {
            reply = AI_UNAVAILABLE_REPLY_NO_RECIPES;
        }
        return new ChatResponse(reply, cards, mealPlan);
    }

    /** Ergebnis der Modell-Schleife, für Antwort und Trace. */
    record LoopResult(String reply, int iterations, String model, String error, long millis,
                      Integer promptTokens, Integer completionTokens) {}

    /**
     * Modellaufruf mit der maximalen Anzahl an Iterations festgelegt in den HarnessProperties properties.maxIterations()
     * Jede Antwort des Modells wird an den Kontext angehängt, damit die nächste Runde sie sieht.
     * Was die Tools liefern, sammelt {@code tools} (siehe {@link ToolState}).
     */
    LoopResult runLoop(List<LlmMessage> context, ToolState tools, UserContext user) {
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
                LlmResult result = llmClient.chat(context, TOOLS);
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
                        toolResult = runTool(call, tools, roundHits, user);
                    } catch (JacksonException e) {
                        toolResult = "Error: arguments are not valid JSON";
                    } catch (RuntimeException e) {
                        log.warn("Tool {} fehlgeschlagen: {}", call.name(), e.getMessage());
                        toolResult = "Error: tool " + call.name() + " failed";
                    }
                    context.add(LlmMessage.toolResult(call.id(), toolResult));
                }
                if (!roundHits.isEmpty()) {
                    tools.shown.clear();
                    tools.shown.addAll(roundHits.values());
                }
            }
        } catch (RuntimeException e) {
            // Kein Anbieter erreichbar oder alle überlastet: die Rezepte werden trotzdem angezeigt
            return new LoopResult(AI_UNAVAILABLE_REPLY, iterations, model, e.getMessage(), millisSince(start),
                    promptTokens, completionTokens);
        }
    }

    /**
     * Die letzten {@link #MAX_HISTORY} gültigen Nachrichten des Verlaufs: nur "user" und "assistant" mit Text,
     * jeder Text gekürzt auf die maximale Nachrichtenlänge. Der Verlauf kommt vom Client, darum darf er
     * keine System- oder Tool-Nachrichten einschleusen.
     */
    List<ChatHistoryEntry> recentHistory(List<ChatHistoryEntry> history) {
        if (history == null) {
            return List.of();
        }
        List<ChatHistoryEntry> valid = history.stream()
                .filter(entry -> entry != null && entry.text() != null && !entry.text().isBlank())
                .filter(entry -> "user".equals(entry.role()) || "assistant".equals(entry.role()))
                .map(entry -> new ChatHistoryEntry(entry.role(), shorten(entry.text().strip()),
                        "assistant".equals(entry.role()) && entry.recipes() != null
                                ? entry.recipes().stream()
                                        .filter(recipe -> recipe != null && recipe.id() != null)
                                        .limit(MAX_RECIPES_PER_ENTRY).toList()
                                : List.of()))
                .toList();
        return valid.subList(Math.max(0, valid.size() - MAX_HISTORY), valid.size());
    }

    private String shorten(String text) {
        return text.length() <= properties.maxMessageLength() ? text : text.substring(0, properties.maxMessageLength());
    }

    /**
     * Eine frühere Nachricht für das Modell. Bei Antworten stehen die gezeigten Rezepte mit id dabei,
     * z. B. "Shown recipes: Egg Salad (id 12)", damit das Modell sie für calculate_nutrition verwenden kann.
     */
    private static LlmMessage toMessage(ChatHistoryEntry entry) {
        if ("user".equals(entry.role())) {
            return LlmMessage.user(entry.text());
        }
        if (entry.recipes().isEmpty()) {
            return LlmMessage.assistant(entry.text());
        }
        String recipes = entry.recipes().stream()
                .map(recipe -> (recipe.name() == null ? "Recipe" : recipe.name()) + " (id " + recipe.id() + ")")
                .collect(Collectors.joining(", "));
        return LlmMessage.assistant(entry.text() + "\nShown recipes: " + recipes);
    }

    private static Set<Long> shownRecipeIds(List<ChatHistoryEntry> history) {
        return history.stream()
                .flatMap(entry -> entry.recipes().stream())
                .map(ShownRecipe::id)
                .collect(Collectors.toCollection(LinkedHashSet::new));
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
    private String runTool(ToolCall call, ToolState tools, Map<Long, ScoredRecipe> roundHits, UserContext user) {
        Map<Long, ScoredRecipe> found = tools.found;
        if (NUTRITION_TOOL.name().equals(call.name())) {
            return runNutritionTool(call, found, tools.earlier);
        }
        if (MEAL_PLAN_TOOL.name().equals(call.name())) {
            return runMealPlanTool(call, tools, user);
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
        SearchLimits limits = args.limits();
        Optional<String> invalid = limits.invalidField();
        if (invalid.isPresent()) {
            return "Error: " + invalid.get() + " must not be negative";
        }
        tools.searchWords.addAll(words);
        // Grenzen aus der Nachricht verschärfen die Profilfilter, Diät und Allergene bleiben immer
        Optional<RecipeFilters> filters = limits.isEmpty() ? Optional.ofNullable(user.filters())
                : limits.applyTo(user.filters());
        if (!limits.isEmpty() && filters.isEmpty()) {
            return "{\"status\":\"NO_MATCH\",\"reason\":\"" + RetrievalOutcome.FILTERS_EXCLUDED_ALL + "\"}";
        }

        int count = args.count() == null ? RecipeSearchService.DEFAULT_RECIPES : args.count();
        SearchResult result = recipeSearch.search(words, user.pantry(), filters.orElse(null),
                user.remaining().get(), count);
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

    /**
     * Erstellt einen Essensplan (1 bis 7 Tage). Jeder Tag startet beim vollen Tagesziel; was heute schon
     * gegessen wurde, zählt nicht. Das Datum rechnet der Server aus, nicht das Modell.
     */
    private String runMealPlanTool(ToolCall call, ToolState tools, UserContext user) {
        Nutrition goals = user.goals();
        if (goals == null || goals.equals(new Nutrition(null, null, null, null))) {
            return "Error: no daily goals set, ask the user to enter them in the profile";
        }
        MealPlanArgs args = JSON.readValue(call.arguments(), MealPlanArgs.class);
        int requestedDays = args.days() == null ? 1 : args.days();
        if (requestedDays < 1) {
            return "Error: days must be at least 1";
        }
        // Mehr als 7 Tage gibt es nicht: statt eines Fehlers wird der längste mögliche Plan erstellt
        int days = Math.min(requestedDays, MealPlanService.MAX_DAYS);
        String start = args.start() == null ? "tomorrow" : args.start().strip().toLowerCase(Locale.ROOT);
        LocalDate startDate;
        switch (start) {
            case "today" -> startDate = LocalDate.now();
            case "tomorrow" -> startDate = LocalDate.now().plusDays(1);
            default -> {
                return "Error: start must be today or tomorrow";
            }
        }
        List<MealSlot> meals = new ArrayList<>();
        if (args.meals() == null || args.meals().isEmpty()) {
            meals.addAll(DEFAULT_MEALS);
        } else {
            for (String label : args.meals()) {
                MealSlot slot = MealSlot.fromLabel(label);
                if (slot == null) {
                    return "Error: unknown meal " + label + ", use breakfast, lunch or dinner";
                }
                if (!meals.contains(slot)) {
                    meals.add(slot);
                }
            }
            // Immer in Tagesreihenfolge planen, egal in welcher Reihenfolge das Modell sie nennt
            meals.sort(null);
        }
        Set<String> preferences = new LinkedHashSet<>();
        if (args.ingredients() != null) {
            args.ingredients().stream()
                    .filter(word -> word != null && !word.isBlank())
                    .forEach(word -> preferences.add(word.strip().toLowerCase(Locale.ROOT)));
        }
        if (preferences.isEmpty()) {
            preferences.addAll(user.pantry());
        }

        MealPlan plan = mealPlanService.plan(new MealPlanRequest(startDate, days, meals, preferences,
                user.filters(), goals));
        if (plan.isEmpty()) {
            return "{\"status\":\"NO_MATCH\",\"reason\":\"FILTERS_EXCLUDED_ALL\"}";
        }
        tools.mealPlan = plan;
        // Die Rezepte im Plan darf calculate_nutrition danach auch verwenden
        plan.days().forEach(day -> day.meals().forEach(meal ->
                tools.found.putIfAbsent(meal.recipe().getId(), new ScoredRecipe(meal.recipe(), 0))));
        Map<String, Object> result = toToolResult(plan);
        if (requestedDays > days) {
            result.put("requestedDays", requestedDays);
            result.put("note", "Only " + MealPlanService.MAX_DAYS + " days can be planned, so the plan covers "
                    + MealPlanService.MAX_DAYS + " days.");
        }
        return JSON.writeValueAsString(result);
    }

    /**
     * Der Plan, wie ihn das Modell sieht: knapp, ohne Zutaten und Schritte, damit auch 7 Tage
     * ins Token-Budget passen. Die Karten zeigt das Frontend.
     */
    private static Map<String, Object> toToolResult(MealPlan plan) {
        List<Map<String, Object>> days = new ArrayList<>();
        for (PlannedDay day : plan.days()) {
            List<Map<String, Object>> meals = new ArrayList<>();
            for (PlannedMeal meal : day.meals()) {
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("meal", meal.slot().label());
                entry.put("recipeId", meal.recipe().getId());
                entry.put("name", meal.recipe().getName());
                entry.put("calories", meal.recipe().getCalories());
                entry.put("protein", meal.recipe().getProtein());
                entry.put("carbs", meal.recipe().getCarbs());
                entry.put("fat", meal.recipe().getFat());
                entry.put("minutes", meal.recipe().getMinutes());
                meals.add(entry);
            }
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("date", day.date().toString());
            entry.put("weekday", day.date().getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.ENGLISH));
            entry.put("meals", meals);
            entry.put("total", day.total());
            entry.put("leftOver", day.leftOver());
            days.add(entry);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("goals", plan.goals());
        result.put("shareOfDailyGoals", Math.round(MealPlanService.shareOfDay(meals(plan)) * 100) + "%");
        result.put("days", days);
        result.put("repeatedMeals", plan.repeatedMeals());
        result.put("mealsWithoutMatchingTag", plan.slotsWithoutTag().stream().map(MealSlot::label).toList());
        return result;
    }

    /** Die geplanten Mahlzeiten, wie sie an jedem Tag vorkommen. */
    private static List<MealSlot> meals(MealPlan plan) {
        return plan.days().getFirst().meals().stream().map(PlannedMeal::slot).toList();
    }

    /** Der Plan fürs Frontend, mit vollständigen Rezeptkarten. */
    private MealPlanView toView(MealPlan plan, Set<String> pantryWords) {
        List<MealPlanDay> days = plan.days().stream()
                .map(day -> new MealPlanDay(day.date(),
                        day.meals().stream()
                                .map(meal -> new MealPlanEntry(meal.slot().label(),
                                        recipeSearch.toCard(meal.recipe(), pantryWords)))
                                .toList(),
                        day.total(), day.leftOver()))
                .toList();
        return new MealPlanView(days, plan.goals());
    }

    private String runNutritionTool(ToolCall call, Map<Long, ScoredRecipe> found, Map<Long, ScoredRecipe> earlier) {
        NutritionArgs args = JSON.readValue(call.arguments(), NutritionArgs.class);
        int portions = args.portions() == null ? 1 : args.portions();
        if (portions < 1) {
            return "Error: portions must be at least 1";
        }
        ScoredRecipe hit = args.recipeId() == null ? null : found.getOrDefault(args.recipeId(), earlier.get(args.recipeId()));
        if (hit == null) {
            return "Error: unknown recipeId, call search_recipes first";
        }
        return JSON.writeValueAsString(nutritionService.calculate(hit.recipe(), portions));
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
