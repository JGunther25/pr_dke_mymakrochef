package jku.pr_dke.mymakrochef.retrieval;

import jku.pr_dke.mymakrochef.recipe.Ingredient;
import jku.pr_dke.mymakrochef.recipe.Recipe;
import jku.pr_dke.mymakrochef.recipe.RecipeFilters;
import jku.pr_dke.mymakrochef.recipe.RecipeIngredient;
import jku.pr_dke.mymakrochef.recipe.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * RetrievalService mit einer Kandidatenquelle, die wie die hybride Suche schon im SQL filtert:
 * Relevanzschwelle mit Vektorabstand, Grund bei leerem Ergebnis, keine Lockerung.
 */
class HybridRetrievalServiceTest {

    private final List<RecipeFilters> calls = new ArrayList<>();

    /** Quelle, die mit Filtern nichts liefert (alles schon im SQL ausgeschlossen) und ohne Filter die Rezepte. */
    private RecipeCandidateSource filteringSource(RecipeCandidate... withoutFilters) {
        return (terms, filters) -> {
            calls.add(filters);
            return filters == null ? List.of(withoutFilters) : List.of();
        };
    }

    @Test
    void semanticHitPassesOnlyWhenTheThresholdIsSwitchedOn() {
        // "pasta" kommt in den Zutaten nicht vor, die Vektorsuche hält das Rezept aber für nah (0,2)
        RecipeCandidate spaghetti = new RecipeCandidate(recipe(1, "vegan", "spaghetti", "tomato"), 0.2);
        RecipeCandidateSource source = (terms, filters) -> List.of(spaghetti);

        RetrievalResult off = new RetrievalService(source, codes -> Set.of(), null)
                .searchTerms(Set.of("pasta"), Set.of(), null, null);
        RetrievalResult on = new RetrievalService(source, codes -> Set.of(), 0.3)
                .searchTerms(Set.of("pasta"), Set.of(), null, null);
        RetrievalResult tooStrict = new RetrievalService(source, codes -> Set.of(), 0.1)
                .searchTerms(Set.of("pasta"), Set.of(), null, null);

        assertThat(off.outcome()).isEqualTo(RetrievalOutcome.NOT_RELEVANT);
        assertThat(on.hits()).extracting(RetrievalHit::recipeId).containsExactly(1L);
        assertThat(tooStrict.outcome()).isEqualTo(RetrievalOutcome.NOT_RELEVANT);
    }

    @Test
    void recipesFilteredInSqlAreReportedAsExcludedByFiltersButNeverReturned() {
        RetrievalService service = new RetrievalService(
                filteringSource(new RecipeCandidate(recipe(1, "vegetarian", "rice", "milk"), null)),
                codes -> Set.of(), null);
        RecipeFilters vegan = new RecipeFilters(RecipeFilters.Diet.VEGAN, null, null, null, null, null);

        RetrievalResult result = service.searchTerms(Set.of("rice"), Set.of(), vegan, null);

        assertThat(result.outcome()).isEqualTo(RetrievalOutcome.FILTERS_EXCLUDED_ALL);
        assertThat(result.hits()).isEmpty();
        assertThat(calls).containsExactly(vegan, null);
    }

    @Test
    void withoutRelevantRecipesEvenWithoutFiltersTheReasonIsNotRelevant() {
        RetrievalService service = new RetrievalService(
                filteringSource(new RecipeCandidate(recipe(1, "vegan", "flour"), null)), codes -> Set.of(), null);
        RecipeFilters vegan = new RecipeFilters(RecipeFilters.Diet.VEGAN, null, null, null, null, null);

        assertThat(service.searchTerms(Set.of("rice"), Set.of(), vegan, null).outcome())
                .isEqualTo(RetrievalOutcome.NOT_RELEVANT);
    }

    @Test
    void emptyFiltersDoNotTriggerASecondSearch() {
        RetrievalService service = new RetrievalService(filteringSource(), codes -> Set.of(), null);
        RecipeFilters none = new RecipeFilters(null, null, null, null, null, null);

        assertThat(service.searchTerms(Set.of("rice"), Set.of(), none, null).outcome())
                .isEqualTo(RetrievalOutcome.NOT_RELEVANT);
        assertThat(calls).containsExactly(none);
    }

    @Test
    void javaFiltersStillApplyToCandidatesFromTheSource() {
        // Die Quelle "vergisst" die Allergene: Die zweite Prüfung im RetrievalService fängt das ab (AC-09.1)
        RecipeCandidateSource leaky = (terms, filters) -> List.of(new RecipeCandidate(recipe(7, "vegan", "rice"), null));
        RetrievalService service = new RetrievalService(leaky, codes -> Set.of(7L), null);
        RecipeFilters milk = new RecipeFilters(null, null, null, null, null, null, Set.of("milk"));

        RetrievalResult result = service.searchTerms(Set.of("rice"), Set.of(), milk, null);

        assertThat(result.hits()).isEmpty();
        assertThat(result.outcome()).isEqualTo(RetrievalOutcome.FILTERS_EXCLUDED_ALL);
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
