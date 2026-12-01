package jku.pr_dke.mymakrochef.chat;

import jku.pr_dke.mymakrochef.dto.RecipeCard;
import jku.pr_dke.mymakrochef.dto.RecipeToolResult;
import jku.pr_dke.mymakrochef.dto.ScoredRecipe;
import jku.pr_dke.mymakrochef.recipe.Recipe;
import jku.pr_dke.mymakrochef.recipe.RecipeIngredient;
import jku.pr_dke.mymakrochef.recipe.RecipeRepository;
import jku.pr_dke.mymakrochef.recipe.RecipeStep;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Einfache Rezeptsuche per Wortvergleich (keine KI) und Aufbereitung der Rezepte als Karten.
 * Wird mit AC-13.2 zur Grundlage des Such-Tools, das das Modell selbst aufruft.
 */
@Service
public class RecipeSearchService {

    static final int MAX_RECIPES = 3;

    // Wörter aus der Nachricht, die bei der Suche ignoriert werden
    private static final Set<String> STOP_WORDS = Set.of(
            "with", "something", "what", "can", "make", "cook", "have", "some", "the", "and",
            "for", "recipe", "recipes", "want", "please", "need", "dish", "meal", "using", "from",
            "that", "this", "about", "any", "give", "show", "find", "like", "would", "could");

    private final RecipeRepository recipeRepository;

    public RecipeSearchService(RecipeRepository recipeRepository) {
        this.recipeRepository = recipeRepository;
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
     * Gibt jedem Rezept einen Punkt pro Zutat, deren Name eines der Suchwörter enthält,
     * und liefert die besten Rezepte mit mindestens einem Punkt.
     * Für die Testrezepte werden alle Rezepte geladen; für viele Rezepte gehört die Suche in die Datenbank.
     */
    public List<ScoredRecipe> search(Set<String> searchWords) {
        if (searchWords.isEmpty()) {
            return List.of();
        }
        return recipeRepository.findAllWithIngredients().stream()
                .map(recipe -> new ScoredRecipe(recipe, score(recipe, searchWords)))
                .filter(hit -> hit.score() > 0)
                .sorted(Comparator.comparingInt(ScoredRecipe::score).reversed())
                .limit(MAX_RECIPES)
                .toList();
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
                .map(ingredient -> ingredient.getIngredient().getName())
                .filter(name -> !matchesAny(name, pantryWords))
                .distinct()
                .toList();
        return new RecipeCard(recipe.getId(), recipe.getName(), recipe.getCalories(), recipe.getProtein(),
                recipe.getCarbs(), recipe.getFat(), ingredients, steps, missing, null);
    }

    private int score(Recipe recipe, Set<String> searchWords) {
        int score = 0;
        for (RecipeIngredient ingredient : recipe.getIngredients()) {
            if (matchesAny(ingredient.getIngredient().getName(), searchWords)) {
                score++;
            }
        }
        return score;
    }

    private static boolean matchesAny(String ingredientName, Set<String> words) {
        String name = ingredientName.toLowerCase();
        return words.stream().anyMatch(name::contains);
    }
}
