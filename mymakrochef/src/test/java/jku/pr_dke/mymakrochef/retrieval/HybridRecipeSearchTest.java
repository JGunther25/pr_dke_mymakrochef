package jku.pr_dke.mymakrochef.retrieval;

import jku.pr_dke.mymakrochef.recipe.Recipe;
import jku.pr_dke.mymakrochef.recipe.RecipeFilters;
import jku.pr_dke.mymakrochef.recipe.RecipeRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockMakers;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.*;

/** Ablauf der hybriden Suche mit festen Ergebnissen statt Datenbank und Gemini. */
class HybridRecipeSearchTest {

    private RecipeRepository repository;
    private final List<RecipeFilters> filtersSeen = new ArrayList<>();
    private List<Long> lexical = List.of();
    private LinkedHashMap<Long, Double> vector = new LinkedHashMap<>();
    private boolean vectorCalled;

    private final HybridQueries queries = new HybridQueries() {
        @Override
        public List<Long> lexical(Set<String> terms, RecipeFilters filters, int limit) {
            filtersSeen.add(filters);
            return lexical;
        }

        @Override
        public LinkedHashMap<Long, Double> vector(float[] queryEmbedding, RecipeFilters filters, int limit) {
            vectorCalled = true;
            filtersSeen.add(filters);
            return vector;
        }
    };

    @BeforeEach
    void setUp() {
        repository = mock(RecipeRepository.class, withSettings().mockMaker(MockMakers.SUBCLASS));
        // Die Datenbank liefert in beliebiger Reihenfolge, hier absichtlich absteigend
        when(repository.findByIdIn(anyCollection())).thenAnswer(invocation -> {
            Collection<Long> ids = invocation.getArgument(0);
            return ids.stream().sorted((a, b) -> Long.compare(b, a)).map(HybridRecipeSearchTest::recipe).toList();
        });
    }

    private HybridRecipeSearch search(QueryEmbedder embedder) {
        return new HybridRecipeSearch(queries, embedder, repository);
    }

    @Test
    void bothSearchesAreFusedAndTheFusedOrderIsKept() {
        lexical = List.of(1L, 2L);
        vector.put(2L, 0.2);
        vector.put(3L, 0.3);

        List<RecipeCandidate> candidates = search(text -> Optional.of(new float[] {1f}))
                .candidates(Set.of("rice"), null);

        assertThat(candidates).extracting(c -> c.recipe().getId()).containsExactly(2L, 1L, 3L);
        assertThat(candidates).extracting(RecipeCandidate::distance).containsExactly(0.2, null, 0.3);
    }

    @Test
    void withoutEmbeddingOnlyTheFullTextSearchRuns() {
        lexical = List.of(5L, 4L);

        List<RecipeCandidate> candidates = search(text -> Optional.empty()).candidates(Set.of("rice"), null);

        assertThat(vectorCalled).isFalse();
        assertThat(candidates).extracting(c -> c.recipe().getId()).containsExactly(5L, 4L);
    }

    @Test
    void filtersGoToBothQueries() {
        RecipeFilters filters = new RecipeFilters(RecipeFilters.Diet.VEGAN, null, null, null, null, null);

        search(text -> Optional.of(new float[] {1f})).candidates(Set.of("rice"), filters);

        assertThat(filtersSeen).containsExactly(filters, filters);
    }

    @Test
    void nothingFoundDoesNotLoadRecipes() {
        assertThat(search(text -> Optional.empty()).candidates(Set.of("rice"), null)).isEmpty();
        verify(repository, never()).findByIdIn(anyCollection());
    }

    @Test
    void theQueryTextForTheEmbeddingIsTheTerms() {
        List<String> texts = new ArrayList<>();
        search(text -> { texts.add(text); return Optional.empty(); })
                .candidates(new java.util.LinkedHashSet<>(List.of("chicken", "rice")), null);

        assertThat(texts).containsExactly("chicken, rice");
    }

    private static Recipe recipe(long id) {
        Recipe recipe = new Recipe();
        ReflectionTestUtils.setField(recipe, "id", id);
        return recipe;
    }
}
