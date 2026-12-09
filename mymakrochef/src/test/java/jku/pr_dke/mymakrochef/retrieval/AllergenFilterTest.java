package jku.pr_dke.mymakrochef.retrieval;

import jku.pr_dke.mymakrochef.recipe.Ingredient;
import jku.pr_dke.mymakrochef.recipe.Recipe;
import jku.pr_dke.mymakrochef.recipe.RecipeFilters;
import jku.pr_dke.mymakrochef.recipe.RecipeIngredient;
import jku.pr_dke.mymakrochef.recipe.RecipeRepository;
import jku.pr_dke.mymakrochef.recipe.Tag;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockMakers;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Allergenfilter (AC-09.1, AC-09.5, AC-09.6, AC-09.7) ohne Datenbank. */
class AllergenFilterTest {

    private RecipeRepository repository;
    /** Mit welchen Codes die Suche nachgefragt hat. */
    private final List<Set<String>> lookups = new ArrayList<>();

    @BeforeEach
    void setUp() {
        repository = mock(RecipeRepository.class, withSettings().mockMaker(MockMakers.SUBCLASS));
    }

    /** Suche, bei der die "Datenbank" für die Allergene die übergebenen Rezept-IDs ausschließt. */
    private RetrievalService serviceExcluding(Long... ids) {
        return new RetrievalService(repository, codes -> {
            lookups.add(codes);
            return Set.of(ids);
        });
    }

    private static RecipeFilters allergens(String... codes) {
        return new RecipeFilters(null, null, null, null, null, null, Set.of(codes));
    }

    @Test
    void recipesWithExcludedAllergenAreNeverReturned() {
        when(repository.findAllWithIngredients()).thenReturn(List.of(recipe(1, "vegan", 30), recipe(2, "vegan", 30)));

        RetrievalResult result = serviceExcluding(1L)
                .search(new RetrievalRequest("rice", List.of(), allergens("Peanuts ")));

        assertEquals(List.of(2L), result.hits().stream().map(RetrievalHit::recipeId).toList());
        assertEquals(List.of(Set.of("peanuts")), lookups);
    }

    @Test
    void allergensExcludingEverythingGiveAnEmptyResultWithReason() {
        when(repository.findAllWithIngredients()).thenReturn(List.of(recipe(1, "vegan", 30)));

        RetrievalResult result = serviceExcluding(1L)
                .search(new RetrievalRequest("rice", List.of(), allergens("milk")));

        assertTrue(result.hits().isEmpty());
        assertEquals(RetrievalOutcome.FILTERS_EXCLUDED_ALL, result.outcome());
    }

    @Test
    void allergensAreCombinedWithTheOtherFilters() {
        // 1: Allergen; 2: zu lange; 3: nicht vegan; 4: erfüllt alles
        when(repository.findAllWithIngredients()).thenReturn(List.of(
                recipe(1, "vegan", 20), recipe(2, "vegan", 90), recipe(3, "vegetarian", 20), recipe(4, "vegan", 20)));
        RecipeFilters filters = new RecipeFilters(RecipeFilters.Diet.VEGAN, null, null, null, null, 30,
                Set.of("soy"));

        RetrievalResult result = serviceExcluding(1L).search(new RetrievalRequest("rice", List.of(), filters));

        assertEquals(List.of(4L), result.hits().stream().map(RetrievalHit::recipeId).toList());
    }

    @Test
    void withoutAllergenFilterNothingIsLookedUp() {
        when(repository.findAllWithIngredients()).thenReturn(List.of(recipe(1, "vegan", 30)));

        // Ohne Filter wird nicht nachgefragt; mit leeren Allergenen bekommt die Abfrage eine leere Menge
        RetrievalResult noFilters = serviceExcluding(1L).search(new RetrievalRequest("rice", List.of(), null));

        assertEquals(1, noFilters.hits().size());
        assertTrue(lookups.isEmpty());
    }

    @Test
    void irrelevantSearchDoesNotQueryAllergens() {
        when(repository.findAllWithIngredients()).thenReturn(List.of(recipe(1, "vegan", 30)));

        RetrievalResult result = serviceExcluding().search(new RetrievalRequest("salmon", List.of(), allergens("fish")));

        assertEquals(RetrievalOutcome.NOT_RELEVANT, result.outcome());
        assertTrue(lookups.isEmpty());
    }

    @Test
    void allergenCodesAreNormalizedAndValidated() {
        assertEquals(Set.of("peanuts", "tree_nuts"), allergens(" PEANUTS", "tree_nuts").allergens());
        assertEquals(Set.of(), new RecipeFilters(null, null, null, null, null, null).allergens());
        assertEquals(Set.of(), new RecipeFilters(null, null, null, null, null, null, null).allergens());

        Set<String> withNull = new HashSet<>();
        withNull.add(null);
        for (Set<String> invalid : List.of(Set.of("nuts"), Set.of(""), withNull)) {
            ResponseStatusException e = assertThrows(ResponseStatusException.class,
                    () -> new RecipeFilters(null, null, null, null, null, null, invalid));
            assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
        }
    }

    @Test
    void allergenCodesMatchTheFourteenEuAllergens() {
        assertEquals(14, RecipeFilters.ALLERGEN_CODES.size());
    }

    @Test
    void allergensCanBeSentAsJson() {
        RecipeFilters filters = JsonMapper.builder().build()
                .readValue("{\"allergens\":[\"milk\",\"eggs\"]}", RecipeFilters.class);

        assertEquals(Set.of("milk", "eggs"), filters.allergens());
    }

    @Test
    void sqlLookupSkipsTheDatabaseForNoAllergensAndPassesTheCodes() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class,
                withSettings().mockMaker(MockMakers.SUBCLASS));
        when(jdbc.queryForList(anyString(), any(MapSqlParameterSource.class), eq(Long.class)))
                .thenReturn(List.of(7L, 7L, 9L));
        JdbcAllergenData data = new JdbcAllergenData(jdbc);

        assertEquals(Set.of(), data.recipeIdsToExclude(Set.of()));
        assertEquals(Set.of(), data.recipeIdsToExclude(null));
        verifyNoInteractions(jdbc);

        assertEquals(Set.of(7L, 9L), data.recipeIdsToExclude(Set.of("milk")));
        verify(jdbc).queryForList(contains("allergens_checked_at is null"),
                argThat((MapSqlParameterSource p) -> Set.of("milk").equals(p.getValue("codes"))), eq(Long.class));
    }

    private static Recipe recipe(long id, String diet, int minutes) {
        Recipe recipe = new Recipe();
        ReflectionTestUtils.setField(recipe, "id", id);
        ReflectionTestUtils.setField(recipe, "name", "Recipe " + id);
        ReflectionTestUtils.setField(recipe, "minutes", minutes);
        Tag tag = new Tag();
        ReflectionTestUtils.setField(tag, "name", diet);
        recipe.getTags().add(tag);
        Ingredient ingredient = new Ingredient();
        ReflectionTestUtils.setField(ingredient, "name", "rice");
        RecipeIngredient line = new RecipeIngredient();
        ReflectionTestUtils.setField(line, "ingredient", ingredient);
        recipe.getIngredients().add(line);
        return recipe;
    }
}
