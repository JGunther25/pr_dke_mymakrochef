package jku.pr_dke.mymakrochef.retrieval;

import jku.pr_dke.mymakrochef.recipe.Recipe;
import jku.pr_dke.mymakrochef.recipe.RecipeFilters;
import jku.pr_dke.mymakrochef.recipe.RecipeRepository;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Hybride Kandidatensuche (#11 / US-10):
 * <ol>
 *   <li>Volltextsuche auf {@code search_tsv} und Vektorsuche auf {@code embedding}, je höchstens 50 Treffer,
 *       beide schon mit den harten Filtern im SQL (AC-10.6),</li>
 *   <li>Fusion mit RRF, k = 60, Duplikate zusammengeführt (AC-10.3, AC-10.4),</li>
 *   <li>die besten 50 Rezepte mit Zutaten laden und in dieser Reihenfolge zurückgeben (AC-10.5).</li>
 * </ol>
 * Gibt es kein Embedding der Anfrage (kein Schlüssel, Gemini nicht erreichbar), läuft nur die Volltextsuche.
 */
@Component
public class HybridRecipeSearch implements RecipeCandidateSource {

    static final int PER_QUERY = 50;
    static final int CANDIDATES = 50;

    private final HybridQueries queries;
    private final QueryEmbedder embedder;
    private final RecipeRepository repository;

    public HybridRecipeSearch(HybridQueries queries, QueryEmbedder embedder, RecipeRepository repository) {
        this.queries = queries;
        this.embedder = embedder;
        this.repository = repository;
    }

    @Override
    public List<RecipeCandidate> candidates(Set<String> terms, RecipeFilters filters) {
        List<Long> lexical = queries.lexical(terms, filters, PER_QUERY);
        Optional<float[]> embedding = embedder.embed(String.join(", ", terms));
        Map<Long, Double> distances = embedding
                .<Map<Long, Double>>map(vector -> queries.vector(vector, filters, PER_QUERY))
                .orElseGet(LinkedHashMap::new);

        List<Long> ids = RrfFusion.fuse(List.of(lexical, new ArrayList<>(distances.keySet())),
                RrfFusion.K, CANDIDATES);
        if (ids.isEmpty()) {
            return List.of();
        }
        Map<Long, Recipe> byId = repository.findByIdIn(ids).stream()
                .collect(Collectors.toMap(Recipe::getId, Function.identity(), (a, b) -> a));
        return ids.stream()
                .filter(byId::containsKey)
                .map(id -> new RecipeCandidate(byId.get(id), distances.get(id)))
                .toList();
    }
}
