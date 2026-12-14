package jku.pr_dke.mymakrochef.retrieval;

import jku.pr_dke.mymakrochef.recipe.RecipeFilters;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Prüft die hybride Suche (#11) gegen die echte Supabase-Datenbank und das echte Gemini-Embedding.
 * Liest nur, schreibt nichts. Läuft nur mit {@code RETRIEVAL_LIVE=true} (und DB_PASSWORD, GEMINI_API_KEY),
 * damit der normale Testlauf ohne Netz und ohne Schlüssel grün bleibt:
 * <pre>RETRIEVAL_LIVE=true ./mvnw test -Dtest=HybridSearchLiveTest</pre>
 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "RETRIEVAL_LIVE", matches = "true")
class HybridSearchLiveTest {

    @Autowired
    private QueryEmbedder embedder;
    @Autowired
    private HybridQueries queries;
    @Autowired
    private RetrievalService retrieval;
    @Autowired
    private RecipeAllergenLookup allergenLookup;
    @Autowired
    private NamedParameterJdbcTemplate jdbc;

    @Test
    void queryEmbeddingHasSameLengthAsRecipeEmbeddings() {
        float[] vector = embedder.embed("spaghetti, tomato").orElseThrow();

        assertThat(vector).hasSize(768);
    }

    @Test
    void bothQueriesReturnRankedCandidates() {
        List<Long> lexical = queries.lexical(Set.of("spaghetti", "tomato"), null, 50);
        Map<Long, Double> vector = queries.vector(embedder.embed("spaghetti, tomato").orElseThrow(), null, 50);

        // AC-10.1 und AC-10.2: beide Suchen liefern eine Rangliste, höchstens 50 Einträge
        assertThat(lexical).isNotEmpty().hasSizeLessThanOrEqualTo(50);
        assertThat(vector).hasSize(50);
        // nach Abstand aufsteigend sortiert
        assertThat(List.copyOf(vector.values())).isSorted();
        print("lexical", lexical.subList(0, Math.min(5, lexical.size())));
        print("vector", List.copyOf(vector.keySet()).subList(0, 5));
    }

    @Test
    void filteredVectorSearchStillFillsTheLimit() {
        // 88 vegane Rezepte: ohne iterative HNSW-Suche kämen hier nur die veganen unter den 40 nächsten zurück
        RecipeFilters vegan = new RecipeFilters(RecipeFilters.Diet.VEGAN, null, null, null, null, null);

        Map<Long, Double> vector = queries.vector(embedder.embed("spaghetti, tomato").orElseThrow(), vegan, 50);

        assertThat(vector).hasSize(50);
    }

    @Test
    void hybridSearchFindsRecipes() {
        RetrievalResult result = retrieval.searchTerms(Set.of("spaghetti", "tomato"), null, null, null);

        assertThat(result.outcome()).isEqualTo(RetrievalOutcome.FOUND);
        assertThat(result.hits()).hasSizeBetween(1, 5);
        printHits("spaghetti, tomato", result);
    }

    @Test
    void vegetarianWithoutMilkKeepsAllHardFilters() {
        RecipeFilters filters = new RecipeFilters(RecipeFilters.Diet.VEGETARIAN, null, null, null, null, null,
                Set.of("milk"));

        RetrievalResult result = retrieval.searchTerms(Set.of("chickpeas"), null, filters, null);

        printHits("chickpeas, vegetarisch, ohne Milch", result);
        assertThat(result.outcome()).isEqualTo(RetrievalOutcome.FOUND);
        Set<Long> withMilk = allergenLookup.recipeIdsToExclude(Set.of("milk"));
        for (RetrievalHit hit : result.hits()) {
            // AC-09.1/09.7: kein Treffer mit Milch oder ungeprüfter Zutat
            assertThat(withMilk).doesNotContain(hit.recipeId());
            // AC-09.2: Tag vegetarian oder vegan
            assertThat(dietTags(hit.recipeId())).containsAnyOf("vegetarian", "vegan");
        }
    }

    @Test
    void filtersAreNotRelaxedWhenTheyExcludeEverything() {
        // In der DB: 73 Rezepte mit Pasta, 11 davon vegetarisch, alle 11 mit einer Milch-Zutat
        RecipeFilters filters = new RecipeFilters(RecipeFilters.Diet.VEGETARIAN, null, null, null, null, null,
                Set.of("milk"));

        RetrievalResult result = retrieval.searchTerms(Set.of("pasta"), null, filters, null);

        printHits("pasta, vegetarisch, ohne Milch", result);
        // AC-09.6, AC-12.1, AC-12.4: leer, mit Grund, nicht gelockert
        assertThat(result.hits()).isEmpty();
        assertThat(result.outcome()).isEqualTo(RetrievalOutcome.FILTERS_EXCLUDED_ALL);
    }

    @Test
    void irrelevantQueryGivesNoMatch() {
        RetrievalResult result = retrieval.searchTerms(Set.of("xylophone", "tractor"), null, null, null);

        // AC-12.2: die Vektorsuche liefert immer 50 nächste Nachbarn, die Schwelle muss sie verwerfen
        assertThat(result.hits()).isEmpty();
        assertThat(result.outcome()).isEqualTo(RetrievalOutcome.NOT_RELEVANT);
    }

    private List<String> dietTags(Long recipeId) {
        return jdbc.queryForList("""
                select t.name from rezeptplaner.recipe_tag rt
                join rezeptplaner.tag t on t.tag_id = rt.tag_id
                where rt.recipe_id = :id and t.name in ('vegetarian', 'vegan')
                """, Map.of("id", recipeId), String.class);
    }

    private static void print(String label, List<Long> ids) {
        System.out.println("[live] " + label + " top 5: " + ids);
    }

    private static void printHits(String query, RetrievalResult result) {
        System.out.println("[live] " + query + " -> " + result.outcome());
        for (RetrievalHit hit : result.hits()) {
            System.out.printf("[live]   %d  %.3f  %s  (%s)%n", hit.recipeId(), hit.score(),
                    hit.recipe().getName(), hit.reason());
        }
    }
}
