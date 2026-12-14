package jku.pr_dke.mymakrochef.chat;

import jku.pr_dke.mymakrochef.dto.RecipeCard;
import jku.pr_dke.mymakrochef.dto.RecipeToolResult;
import jku.pr_dke.mymakrochef.dto.ScoredRecipe;
import jku.pr_dke.mymakrochef.dto.SearchResult;
import jku.pr_dke.mymakrochef.nutrition.Nutrition;
import jku.pr_dke.mymakrochef.recipe.RecipeFilters;
import jku.pr_dke.mymakrochef.recipe.Recipe;
import jku.pr_dke.mymakrochef.recipe.RecipeIngredient;
import jku.pr_dke.mymakrochef.recipe.RecipeRelevance;
import jku.pr_dke.mymakrochef.recipe.RecipeStep;
import jku.pr_dke.mymakrochef.retrieval.MacroBudget;
import jku.pr_dke.mymakrochef.retrieval.RetrievalResult;
import jku.pr_dke.mymakrochef.retrieval.RetrievalService;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Rezeptsuche für das Tool search_recipes (AC-13.2) und Aufbereitung der Rezepte als Karten.
 * Die Suche selbst macht der {@link RetrievalService} (Relevanzschwelle, harte Filter, Reranking);
 * diese Klasse übersetzt nur zwischen Tool und Retrieval.
 */
@Service
public class RecipeSearchService {

    /** So viele Rezepte liefert die Suche, wenn der Nutzer keine Anzahl nennt. */
    static final int DEFAULT_RECIPES = 3;

    /** Höchstens so viele Rezepte darf das Modell anfordern (so viele liefert auch das Retrieval). */
    static final int MAX_RECIPES = 5;

    // Wörter aus der Nachricht, die bei der Suche ignoriert werden
    private static final Set<String> STOP_WORDS = Set.of(
            "with", "something", "what", "can", "make", "cook", "have", "some", "the", "and",
            "for", "recipe", "recipes", "want", "please", "need", "dish", "meal", "using", "from",
            "that", "this", "about", "any", "give", "show", "find", "like", "would", "could");

    private final RetrievalService retrievalService;

    public RecipeSearchService(RetrievalService retrievalService) {
        this.retrievalService = retrievalService;
    }

    /** Die Rezepte mit diesen ids, z. B. aus früheren Antworten des Chats. */
    public List<Recipe> recipesByIds(Collection<Long> ids) {
        return retrievalService.recipesByIds(ids);
    }

    /** Die Wörter der Nachricht ohne Füllwörter und ohne Wörter mit weniger als 3 Buchstaben. */
    public Set<String> keywords(String message) {
        if (message == null) {
            return Set.of();
        }
        return Arrays.stream(message.toLowerCase().split("[^\\p{L}]+"))
                .filter(word -> word.length() >= 3)
                .filter(word -> !STOP_WORDS.contains(word))
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /** Suche ohne Restbudget. */
    public SearchResult search(Set<String> searchWords, Set<String> pantry, RecipeFilters filters) {
        return search(searchWords, pantry, filters, null, DEFAULT_RECIPES);
    }

    /** Suche mit der Standardanzahl an Rezepten. */
    public SearchResult search(Set<String> searchWords, Set<String> pantry, RecipeFilters filters,
                               Nutrition remaining) {
        return search(searchWords, pantry, filters, remaining, DEFAULT_RECIPES);
    }

    /**
     * Sucht Rezepte zu den Zutaten, die das Modell übergibt, und liefert die besten, bester zuerst.
     * Rezepte unter der Mindestabdeckung der Suchbegriffe kommen nicht in das Ergebnis.
     * Sortiert wird nach dem Score des Rerankers; jeder Treffer trägt Score und Begründung (AC-11.6).
     *
     * @param remaining Restbudget des Tages oder {@code null}; beeinflusst nur die Reihenfolge (AC-11.3)
     * @param count     wie viele Rezepte der Nutzer möchte; wird auf 1 bis {@link #MAX_RECIPES} begrenzt
     */
    public SearchResult search(Set<String> searchWords, Set<String> pantry, RecipeFilters filters,
                               Nutrition remaining, int count) {
        RetrievalResult result = retrievalService.searchTerms(searchWords, pantry, filters, toBudget(remaining));
        List<ScoredRecipe> hits = result.hits().stream()
                .limit(clampCount(count))
                .map(hit -> new ScoredRecipe(hit.recipe(), hit.matchedTerms(), hit.score(), hit.reason()))
                .toList();
        return new SearchResult(hits, result.outcome());
    }

    /** Begrenzt die gewünschte Anzahl auf 1 bis {@link #MAX_RECIPES}. */
    static int clampCount(int count) {
        return Math.clamp(count, 1, MAX_RECIPES);
    }

    /** Restbudget als {@link MacroBudget}; ohne einen einzigen Wert gibt es kein Budget. */
    static MacroBudget toBudget(Nutrition remaining) {
        if (remaining == null || (remaining.calories() == null && remaining.protein() == null
                && remaining.carbs() == null && remaining.fat() == null)) {
            return null;
        }
        return new MacroBudget(remaining.calories(), remaining.protein(), remaining.carbs(), remaining.fat());
    }

    /**
     * Das Rezept so, wie das Modell es als Tool-Ergebnis bekommt. Ändert sich das Datenmodell,
     * muss nur diese Methode angepasst werden.
     */
    public RecipeToolResult toToolResult(Recipe recipe) {
        return toToolResult(new ScoredRecipe(recipe, 0));
    }

    /** Wie {@link #toToolResult(Recipe)}, zusätzlich mit Score (auf 2 Stellen gerundet) und Begründung. */
    public RecipeToolResult toToolResult(ScoredRecipe hit) {
        Recipe recipe = hit.recipe();
        List<String> ingredients = recipe.getIngredients().stream()
                .map(RecipeIngredient::getRawText)
                .toList();
        Double score = hit.reason() == null ? null : Math.round(hit.rank() * 100) / 100.0;
        return new RecipeToolResult(recipe.getId(), recipe.getName(), recipe.getMinutes(),
                recipe.getCalories(), recipe.getProtein(), recipe.getCarbs(), recipe.getFat(), ingredients,
                score, hit.reason());
    }

    /** Baut die Karte fürs Frontend; fehlende Zutaten sind die, die im angehakten Vorrat nicht vorkommen. */
    public RecipeCard toCard(Recipe recipe, Set<String> pantryWords) {
        List<String> ingredients = recipe.getIngredients().stream()
                .map(RecipeIngredient::getRawText)
                .toList();
        // Die Reihenfolge stimmt bereits, weil Recipe die Schritte nach stepNo sortiert lädt
        List<String> steps = recipe.getSteps().stream()
                .map(RecipeStep::getInstruction)
                .toList();
        List<String> missing = recipe.getIngredients().stream()
                .filter(ingredient -> ingredient.getIngredient() != null)
                .map(ingredient -> ingredient.getIngredient().getName())
                .filter(name -> !matchesAny(name, pantryWords))
                .distinct()
                .toList();
        return new RecipeCard(recipe.getId(), recipe.getName(), recipe.getCalories(), recipe.getProtein(),
                recipe.getCarbs(), recipe.getFat(), ingredients, steps, missing, null);
    }

    /** Gleiche Wortregel wie in der Suche: "ham" trifft nicht auf "graham flour", "egg" trifft "eggs". */
    private static boolean matchesAny(String ingredientName, Set<String> words) {
        return words.stream().anyMatch(word -> RecipeRelevance.matches(ingredientName, word));
    }
}
