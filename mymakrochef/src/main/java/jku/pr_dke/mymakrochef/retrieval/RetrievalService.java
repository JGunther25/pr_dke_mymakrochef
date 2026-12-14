package jku.pr_dke.mymakrochef.retrieval;

import jku.pr_dke.mymakrochef.recipe.Recipe;
import jku.pr_dke.mymakrochef.recipe.RecipeFilters;
import jku.pr_dke.mymakrochef.recipe.RecipeHardFilter;
import jku.pr_dke.mymakrochef.recipe.RecipeRelevance;
import jku.pr_dke.mymakrochef.recipe.RecipeRepository;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Sucht passende Rezepte in drei Schritten:
 * 1. Suchbegriffe bestimmen (aus der Nachricht, sonst aus dem Vorrat),
 * 2. Rezepte unter der Mindestabdeckung verwerfen und alle harten Filter anwenden,
 * 3. die übrigen mit dem {@link RecipeReranker} bewerten, sortieren und begrenzen.
 * Bewertet wird erst nach den Filtern, deshalb kann der Score keinen Filter aufheben.
 * Filter werden nie gelockert; ein leeres Ergebnis wird über {@link RetrievalOutcome} begründet.
 */
@Service
public class RetrievalService {

    static final int MAX_RESULTS = 5;

    // Wörter aus der Nachricht, die bei der Suche ignoriert werden
    private static final Set<String> STOP_WORDS = Set.of(
            "with", "something", "what", "can", "make", "cook", "have", "some", "the", "and",
            "for", "recipe", "recipes", "want", "please", "need", "dish", "meal", "using", "from",
            "that", "this", "about", "any", "give", "show", "find", "like", "would", "could",
            "how", "looking", "today", "tonight", "use", "recommend", "suggest", "suggestion");

    private final RecipeRepository recipeRepository;
    private final RecipeAllergenLookup allergenLookup;

    public RetrievalService(RecipeRepository recipeRepository, RecipeAllergenLookup allergenLookup) {
        this.recipeRepository = recipeRepository;
        this.allergenLookup = allergenLookup;
    }

    /**
     * Suche für eine Chat-Nachricht: Die Suchbegriffe kommen aus der Nachricht, sonst aus dem Vorrat.
     * Ein gefüllter Vorrat darf eine unpassende konkrete Suchanfrage nicht überstimmen.
     */
    public RetrievalResult search(RetrievalRequest request) {
        Set<String> messageTerms = messageTerms(request.query());
        Set<String> pantry = pantryTerms(request.pantry());
        Set<String> terms = messageTerms.isEmpty() ? pantry : messageTerms;
        return searchTerms(terms, pantry, request.filters(), request.budget());
    }

    /**
     * Suche mit fertigen Suchbegriffen, z. B. den Zutaten, die das Modell an das Tool search_recipes übergibt.
     * Die Begriffe werden nicht in Einzelwörter zerlegt: "chicken breast" bleibt eine Wortgruppe.
     * <p>
     * Lädt derzeit alle Rezepte (inzwischen rund 2.000) mit ihren Zutaten in einer Abfrage und prüft sie im
     * Speicher. Mit der hybriden Suche (#11) wandert die Suche in die Datenbank; Aufrufer merken davon nichts.
     *
     * @param terms   Suchbegriffe; leere Begriffe werden ignoriert
     * @param pantry  Vorratszutaten für die Bewertung; {@code null} oder leer heißt kein Vorrat
     * @param filters verbindliche Filter; {@code null} heißt keine Filter
     * @param budget  Restbudget für die Bewertung; {@code null} heißt kein Budget
     */
    public RetrievalResult searchTerms(Set<String> terms, Set<String> pantry, RecipeFilters filters,
                                       MacroBudget budget) {
        Set<String> searchTerms = pantryTerms(terms == null ? null : List.copyOf(terms));
        Set<String> pantryTerms = pantryTerms(pantry == null ? null : List.copyOf(pantry));
        if (searchTerms.isEmpty()) {
            return new RetrievalResult(List.of(), RetrievalOutcome.NO_SEARCH_TERMS, List.of());
        }

        List<Recipe> relevant = recipeRepository.findAllWithIngredients().stream()
                .filter(recipe -> RecipeRelevance.isRelevant(recipe, searchTerms))
                .toList();
        // Allergene werden nur abgefragt, wenn es relevante Rezepte und Allergenfilter gibt
        Set<Long> allergenExcluded = relevant.isEmpty() || filters == null
                ? Set.of()
                : allergenLookup.recipeIdsToExclude(filters.allergens());
        List<Recipe> allowed = relevant.stream()
                .filter(recipe -> !allergenExcluded.contains(recipe.getId()))
                .filter(recipe -> RecipeHardFilter.matches(recipe, filters))
                .toList();
        List<RetrievalHit> hits = RecipeReranker.rank(allowed, searchTerms, pantryTerms, budget).stream()
                .limit(MAX_RESULTS)
                .toList();

        RetrievalOutcome outcome;
        if (!hits.isEmpty()) {
            outcome = RetrievalOutcome.FOUND;
        } else if (relevant.isEmpty()) {
            outcome = RetrievalOutcome.NOT_RELEVANT;
        } else {
            outcome = RetrievalOutcome.FILTERS_EXCLUDED_ALL;
        }
        return new RetrievalResult(hits, outcome, List.copyOf(searchTerms));
    }

    /**
     * Alle Rezepte, die die verbindlichen Filter (Ernährungsform, Grenzwerte, Allergene) erfüllen,
     * ohne Suchbegriffe und ohne Bewertung. Grundlage für den Essensplan, der selbst auswählt.
     * Filtert wie {@link #searchTerms}; ändern sich dort die Filter, muss diese Methode mitgezogen werden.
     *
     * @param filters verbindliche Filter; {@code null} heißt keine Filter
     */
    public List<Recipe> allowedRecipes(RecipeFilters filters) {
        List<Recipe> recipes = recipeRepository.findAllWithIngredients();
        Set<Long> allergenExcluded = recipes.isEmpty() || filters == null
                ? Set.of()
                : allergenLookup.recipeIdsToExclude(filters.allergens());
        return recipes.stream()
                .filter(recipe -> !allergenExcluded.contains(recipe.getId()))
                .filter(recipe -> RecipeHardFilter.matches(recipe, filters))
                .toList();
    }

    /** Die Rezepte mit diesen ids, ohne Filter (sie wurden schon gefiltert, als sie gezeigt wurden). */
    public List<Recipe> recipesByIds(Collection<Long> ids) {
        return ids == null || ids.isEmpty() ? List.of() : recipeRepository.findByIdIn(ids);
    }

    /** Die Wörter der Nachricht ohne Füllwörter und ohne Wörter mit weniger als 3 Buchstaben. */
    static Set<String> messageTerms(String message) {
        if (message == null) {
            return Set.of();
        }
        return Arrays.stream(message.toLowerCase(Locale.ROOT).split("[^\\p{L}]+"))
                .filter(word -> word.length() >= 3)
                .filter(word -> !STOP_WORDS.contains(word))
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }

    /** Die Vorratszutaten als Suchbegriffe, klein geschrieben, ohne leere Namen und Doppelte. */
    static Set<String> pantryTerms(List<String> pantry) {
        if (pantry == null) {
            return Set.of();
        }
        return pantry.stream()
                .map(name -> name == null ? "" : name.strip().toLowerCase(Locale.ROOT))
                .filter(name -> !name.isEmpty())
                .collect(Collectors.toCollection(LinkedHashSet::new));
    }
}
