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
import org.springframework.test.util.ReflectionTestUtils;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Prüft die Suche direkt, ohne Controller, Gemini oder Datenbank. */
class RetrievalServiceTest {
    private RecipeRepository repository;
    private RetrievalService service;

    @BeforeEach
    void setUp() {
        repository = mock(RecipeRepository.class, withSettings().mockMaker(MockMakers.SUBCLASS));
        service = new RetrievalService(repository, codes -> Set.of());
    }

    @Test
    void foundHitsCarryIdScoreAndReasonBestFirst() {
        when(repository.findAllWithIngredients()).thenReturn(List.of(
                recipe(1, "vegan", "rice", "onion"),
                recipe(2, "vegan", "rice", "chicken", "onion")));

        RetrievalResult result = service.search(new RetrievalRequest("rice chicken onion", List.of(), null));

        assertEquals(RetrievalOutcome.FOUND, result.outcome());
        assertEquals(List.of("rice", "chicken", "onion"), result.searchTerms());
        assertEquals(List.of(2L, 1L), result.hits().stream().map(RetrievalHit::recipeId).toList());
        assertEquals(3, result.hits().get(0).matchedTerms());
        assertEquals("matches 3 of 3 search terms: rice, chicken, onion", result.hits().get(0).reason());
        assertEquals("matches 2 of 3 search terms: rice, onion", result.hits().get(1).reason());
    }

    @Test
    void resultIsLimitedToMaxResults() {
        when(repository.findAllWithIngredients()).thenReturn(List.of(
                recipe(1, "vegan", "rice"), recipe(2, "vegan", "rice"), recipe(3, "vegan", "rice"),
                recipe(4, "vegan", "rice"), recipe(5, "vegan", "rice"), recipe(6, "vegan", "rice")));

        RetrievalResult result = service.search(new RetrievalRequest("rice", List.of(), null));

        assertEquals(5, RetrievalService.MAX_RESULTS);
        assertEquals(RetrievalService.MAX_RESULTS, result.hits().size());
    }

    @Test
    void pantryDecidesBetweenEquallyGoodQueryMatches() {
        when(repository.findAllWithIngredients()).thenReturn(List.of(
                recipe(1, "vegan", "rice", "beans", "corn"),
                recipe(2, "vegan", "rice", "onion")));

        RetrievalResult result = service.search(new RetrievalRequest("rice", List.of("rice", "onion"), null));

        assertEquals(List.of(2L, 1L), result.hits().stream().map(RetrievalHit::recipeId).toList());
        assertTrue(result.hits().get(0).reason().contains("you have 2 of 2 ingredients"));
    }

    @Test
    void budgetDecidesBetweenOtherwiseEqualRecipes() {
        Recipe heavy = recipe(1, "vegan", "rice");
        ReflectionTestUtils.setField(heavy, "calories", 1200.0);
        Recipe light = recipe(2, "vegan", "rice");
        ReflectionTestUtils.setField(light, "calories", 500.0);
        when(repository.findAllWithIngredients()).thenReturn(List.of(heavy, light));

        RetrievalResult result = service.search(new RetrievalRequest("rice", List.of(), null,
                new MacroBudget(600.0, null, null, null)));

        assertEquals(List.of(2L, 1L), result.hits().stream().map(RetrievalHit::recipeId).toList());
        assertTrue(result.hits().get(1).reason().contains("exceeds your remaining calories"));
    }

    @Test
    void bestScoredRecipeCannotPassAHardFilter() {
        // Rezept 1 hätte den besten Score (alle Zutaten im Vorrat), ist aber nur vegetarisch
        when(repository.findAllWithIngredients()).thenReturn(List.of(
                recipe(1, "vegetarian", "rice", "onion"),
                recipe(2, "vegan", "rice", "beans", "corn", "lime")));
        RecipeFilters vegan = new RecipeFilters(RecipeFilters.Diet.VEGAN, null, null, null, null, null);

        RetrievalResult result = service.search(new RetrievalRequest("rice", List.of("rice", "onion"), vegan));

        assertEquals(List.of(2L), result.hits().stream().map(RetrievalHit::recipeId).toList());
    }

    @Test
    void noSearchTermsDoesNotTouchTheDatabase() {
        RetrievalResult result = service.search(new RetrievalRequest("What can I cook?", List.of(), null));

        assertEquals(RetrievalOutcome.NO_SEARCH_TERMS, result.outcome());
        assertTrue(result.hits().isEmpty());
        assertTrue(result.searchTerms().isEmpty());
        verifyNoInteractions(repository);
    }

    @Test
    void weakMatchesAreNotRelevant() {
        when(repository.findAllWithIngredients()).thenReturn(List.of(recipe(1, "vegan", "rice")));

        RetrievalResult result = service.search(new RetrievalRequest("rice chicken onion", List.of(), null));

        assertEquals(RetrievalOutcome.NOT_RELEVANT, result.outcome());
        assertTrue(result.hits().isEmpty());
    }

    @Test
    void relevantRecipesExcludedByFiltersAreReportedAsSuch() {
        when(repository.findAllWithIngredients()).thenReturn(List.of(recipe(1, "vegetarian", "rice")));
        RecipeFilters vegan = new RecipeFilters(RecipeFilters.Diet.VEGAN, null, null, null, null, null);

        RetrievalResult result = service.search(new RetrievalRequest("rice", List.of(), vegan));

        assertEquals(RetrievalOutcome.FILTERS_EXCLUDED_ALL, result.outcome());
        assertTrue(result.hits().isEmpty());
    }

    @Test
    void pantryIsUsedOnlyWhenTheMessageHasNoSearchTerms() {
        when(repository.findAllWithIngredients()).thenReturn(List.of(recipe(1, "vegan", "rice")));

        RetrievalResult fromPantry = service.search(
                new RetrievalRequest("What can I cook?", List.of(" Rice ", "", "rice"), null));
        RetrievalResult fromMessage = service.search(
                new RetrievalRequest("salmon", List.of("rice"), null));

        assertEquals(RetrievalOutcome.FOUND, fromPantry.outcome());
        assertEquals(List.of("rice"), fromPantry.searchTerms());
        assertEquals(RetrievalOutcome.NOT_RELEVANT, fromMessage.outcome());
        assertEquals(List.of("salmon"), fromMessage.searchTerms());
    }

    @Test
    void searchTermsKeepsPhrasesAndNormalizesTerms() {
        when(repository.findAllWithIngredients()).thenReturn(List.of(
                recipe(1, "vegan", "brown rice"), recipe(2, "vegan", "rice", "brown sugar")));

        RetrievalResult result = service.searchTerms(
                new LinkedHashSet<>(List.of(" Brown Rice ", "", "brown rice")), null, null, null);

        assertEquals(List.of("brown rice"), result.searchTerms());
        assertEquals(List.of(1L), result.hits().stream().map(RetrievalHit::recipeId).toList());
    }

    @Test
    void searchTermsWithoutTermsDoesNotTouchTheDatabase() {
        RetrievalResult result = service.searchTerms(Set.of(" "), null, null, null);

        assertEquals(RetrievalOutcome.NO_SEARCH_TERMS, result.outcome());
        verifyNoInteractions(repository);
    }

    private static Recipe recipe(long id, String diet, String... names) {
        Recipe recipe = new Recipe();
        ReflectionTestUtils.setField(recipe, "id", id);
        ReflectionTestUtils.setField(recipe, "name", "Recipe " + id);
        Tag tag = new Tag();
        ReflectionTestUtils.setField(tag, "name", diet);
        recipe.getTags().add(tag);
        for (String name : names) {
            Ingredient ingredient = new Ingredient();
            ReflectionTestUtils.setField(ingredient, "name", name);
            RecipeIngredient line = new RecipeIngredient();
            ReflectionTestUtils.setField(line, "ingredient", ingredient);
            recipe.getIngredients().add(line);
        }
        return recipe;
    }
}
