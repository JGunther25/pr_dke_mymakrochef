package jku.pr_dke.mymakrochef.chat;

import jku.pr_dke.mymakrochef.dto.RecipeCard;
import jku.pr_dke.mymakrochef.dto.RecipeToolResult;
import jku.pr_dke.mymakrochef.dto.ScoredRecipe;
import jku.pr_dke.mymakrochef.dto.SearchResult;
import jku.pr_dke.mymakrochef.recipe.RecipeFilters;
import jku.pr_dke.mymakrochef.recipe.Recipe;
import jku.pr_dke.mymakrochef.recipe.RecipeIngredient;
import jku.pr_dke.mymakrochef.recipe.RecipeRelevance;
import jku.pr_dke.mymakrochef.recipe.RecipeStep;
import jku.pr_dke.mymakrochef.retrieval.RetrievalResult;
import jku.pr_dke.mymakrochef.retrieval.RetrievalService;
import org.springframework.stereotype.Service;

import java.util.Arrays;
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

    static final int MAX_RECIPES = 3;

    // Wörter aus der Nachricht, die bei der Suche ignoriert werden
    private static final Set<String> STOP_WORDS = Set.of(
            "with", "something", "what", "can", "make", "cook", "have", "some", "the", "and",
            "for", "recipe", "recipes", "want", "please", "need", "dish", "meal", "using", "from",
            "that", "this", "about", "any", "give", "show", "find", "like", "would", "could");

    private final RetrievalService retrievalService;

    public RecipeSearchService(RetrievalService retrievalService) {
        this.retrievalService = retrievalService;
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

    /**
     * Sucht Rezepte zu den Zutaten, die das Modell übergibt, und liefert die besten, bester zuerst.
     * Rezepte unter der Mindestabdeckung der Suchbegriffe kommen nicht in das Ergebnis.
     * Die Punktzahl ist die Anzahl der getroffenen Suchbegriffe (für den Trace); sortiert wird nach dem
     * Score des Rerankers.
     */
    public SearchResult search(Set<String> searchWords, Set<String> pantry, RecipeFilters filters) {
        RetrievalResult result = retrievalService.searchTerms(searchWords, pantry, filters, null);
        List<ScoredRecipe> hits = result.hits().stream()
                .limit(MAX_RECIPES)
                .map(hit -> new ScoredRecipe(hit.recipe(), hit.matchedTerms()))
                .toList();
        return new SearchResult(hits, result.outcome());
    }

    /**
     * Das Rezept so, wie das Modell es als Tool-Ergebnis bekommt. Ändert sich das Datenmodell,
     * muss nur diese Methode angepasst werden.
     */
    public RecipeToolResult toToolResult(Recipe recipe) {
        List<String> ingredients = recipe.getIngredients().stream()
                .map(RecipeIngredient::getRawText)
                .toList();
        return new RecipeToolResult(recipe.getId(), recipe.getName(), recipe.getMinutes(),
                recipe.getCalories(), recipe.getProtein(), recipe.getCarbs(), recipe.getFat(), ingredients);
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
