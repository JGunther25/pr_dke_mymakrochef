package jku.pr_dke.mymakrochef.chat;

import jku.pr_dke.mymakrochef.ai.LlmClient;
import jku.pr_dke.mymakrochef.ai.LlmResult;
import jku.pr_dke.mymakrochef.ai.ToolCall;
import jku.pr_dke.mymakrochef.chat.trace.TraceWriter;
import jku.pr_dke.mymakrochef.config.HarnessProperties;
import jku.pr_dke.mymakrochef.dto.ChatRequest;
import jku.pr_dke.mymakrochef.dto.ChatResponse;
import jku.pr_dke.mymakrochef.dto.PantryItem;
import jku.pr_dke.mymakrochef.dto.RecipeCard;
import jku.pr_dke.mymakrochef.dto.RecipeToolResult;
import jku.pr_dke.mymakrochef.dto.ScoredRecipe;
import jku.pr_dke.mymakrochef.nutrition.Nutrition;
import jku.pr_dke.mymakrochef.nutrition.NutritionService;
import jku.pr_dke.mymakrochef.recipe.Ingredient;
import jku.pr_dke.mymakrochef.recipe.Recipe;
import jku.pr_dke.mymakrochef.recipe.RecipeIngredient;
import jku.pr_dke.mymakrochef.recipe.RecipeRepository;
import jku.pr_dke.mymakrochef.retrieval.ProfileFilters;
import jku.pr_dke.mymakrochef.retrieval.RetrievalService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import jku.pr_dke.mymakrochef.mealplan.MealPlanService;
import org.mockito.MockMakers;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

/**
 * Prüft, dass das Tool search_recipes die Retrieval-Logik nutzt: Relevanzschwelle, ganze Wörter,
 * Reranking und Begrenzung auf 3 Rezepte. Mit echtem RetrievalService, ohne Datenbank und ohne LLM.
 */
class RecipeSearchServiceTest {

    private RecipeRepository repository;
    private RecipeSearchService search;

    @BeforeEach
    void setUp() {
        repository = mock(RecipeRepository.class, withSettings().mockMaker(MockMakers.SUBCLASS));
        search = new RecipeSearchService(new RetrievalService(repository, codes -> Set.of()));
    }

    @Test
    void emptySearchDoesNotTouchTheDatabase() {
        assertThat(search.search(Set.of(), Set.of(), null).hits()).isEmpty();
        assertThat(search.search(null, Set.of(), null).hits()).isEmpty();
        verifyNoInteractions(repository);
    }

    @Test
    void recipesBelowTheMinimumCoverageAreNotReturned() {
        // 1 von 3 Suchbegriffen reicht nicht (Mindestabdeckung 60 %), 2 von 3 schon
        when(repository.findAllWithIngredients()).thenReturn(List.of(
                recipe(1, "rice"), recipe(2, "rice", "chicken")));

        List<ScoredRecipe> hits = search.search(Set.of("rice", "chicken", "onion"), Set.of(), null).hits();

        assertThat(hits).extracting(hit -> hit.recipe().getId()).containsExactly(2L);
        assertThat(hits.getFirst().score()).isEqualTo(2);
    }

    @Test
    void onlyWholeWordsMatch() {
        when(repository.findAllWithIngredients()).thenReturn(List.of(
                recipe(1, "graham flour"), recipe(2, "smoked ham")));

        assertThat(search.search(Set.of("ham"), Set.of(), null).hits())
                .extracting(hit -> hit.recipe().getId()).containsExactly(2L);
    }

    @Test
    void multiWordIngredientsFromTheModelStayTogether() {
        when(repository.findAllWithIngredients()).thenReturn(List.of(
                recipe(1, "chicken thighs", "breast of lamb"), recipe(2, "boneless chicken breasts")));

        assertThat(search.search(Set.of("Chicken Breast"), Set.of(), null).hits())
                .extracting(hit -> hit.recipe().getId()).containsExactly(2L);
    }

    @Test
    void bestRankedRecipesComeFirstAndAtMostThreeAreReturned() {
        when(repository.findAllWithIngredients()).thenReturn(List.of(
                recipe(1, "egg"), recipe(2, "eggs", "spinach"), recipe(3, "egg"),
                recipe(4, "egg"), recipe(5, "egg")));

        List<ScoredRecipe> hits = search.search(Set.of("egg", "spinach"), Set.of(), null).hits();

        // Rezept 2 trifft beide Begriffe, die übrigen nur einen (50 %, unter der Schwelle)
        assertThat(hits).extracting(hit -> hit.recipe().getId()).containsExactly(2L);

        List<ScoredRecipe> eggsOnly = search.search(Set.of("egg"), Set.of(), null).hits();
        assertThat(eggsOnly).hasSize(RecipeSearchService.DEFAULT_RECIPES);

        // Mit einer Anzahl kommen genau so viele, aber nie mehr als MAX_RECIPES
        assertThat(search.search(Set.of("egg"), Set.of(), null, null, 1).hits()).hasSize(1);
        assertThat(search.search(Set.of("egg"), Set.of(), null, null, 99).hits()).hasSize(RecipeSearchService.MAX_RECIPES);
    }

    @Test
    void remainingBudgetChangesTheOrderButExcludesNothing() {
        // AC-11.3: gleiche Anfrage- und Vorratsnote, nur das Budget entscheidet
        Recipe heavy = withCalories(recipe(1, "rice"), 900.0);
        Recipe light = withCalories(recipe(2, "rice"), 400.0);
        when(repository.findAllWithIngredients()).thenReturn(List.of(heavy, light));

        List<ScoredRecipe> withoutBudget = search.search(Set.of("rice"), Set.of(), null, null).hits();
        List<ScoredRecipe> withBudget = search.search(Set.of("rice"), Set.of(), null,
                new Nutrition(500.0, null, null, null)).hits();

        assertThat(withoutBudget).extracting(hit -> hit.recipe().getId()).containsExactly(1L, 2L);
        assertThat(withBudget).extracting(hit -> hit.recipe().getId()).containsExactly(2L, 1L);
        assertThat(withBudget.get(0).reason()).contains("fits your remaining budget");
        assertThat(withBudget.get(1).reason()).contains("exceeds your remaining calories");
        assertThat(withBudget.get(0).rank()).isGreaterThan(withBudget.get(1).rank());
    }

    @Test
    void remainingWithoutAnyValueIsNoBudget() {
        assertThat(RecipeSearchService.toBudget(null)).isNull();
        assertThat(RecipeSearchService.toBudget(new Nutrition(null, null, null, null))).isNull();
        assertThat(RecipeSearchService.toBudget(new Nutrition(-50.0, null, null, null)).calories()).isEqualTo(-50.0);
    }

    @Test
    void toolResultContainsScoreAndReason() {
        // AC-11.6: ID, Score und kurze Begründung pro Treffer
        when(repository.findAllWithIngredients()).thenReturn(List.of(recipe(1, "eggs", "spinach")));

        ScoredRecipe hit = search.search(Set.of("eggs"), Set.of("eggs"), null).hits().getFirst();
        RecipeToolResult result = search.toToolResult(hit);

        assertThat(result.id()).isEqualTo(1L);
        assertThat(result.score()).isBetween(0.0, 1.0);
        assertThat(result.reason()).contains("matches 1 of 1 search terms: eggs", "you have 1 of 2 ingredients");
    }

    @Test
    void cardListsMissingIngredientsByWholeWordsAndSkipsLinesWithoutIngredient() {
        Recipe recipe = recipe(1, "eggs", "ham");
        RecipeIngredient withoutIngredient = new RecipeIngredient();
        ReflectionTestUtils.setField(withoutIngredient, "rawText", "a pinch of love");
        recipe.getIngredients().add(withoutIngredient);

        RecipeCard card = search.toCard(recipe, Set.of("egg", "graham"));

        assertThat(card.missingIngredients()).containsExactly("ham");
    }

    @Test
    void toolCallFromTheModelReachesTheRetrievalAndReturnsCards() {
        when(repository.findAllWithIngredients()).thenReturn(List.of(recipe(1, "eggs"), recipe(2, "flour")));
        LlmClient llm = mock(LlmClient.class);
        when(llm.chat(anyList(), anyList())).thenReturn(
                new LlmResult(null, "gemini/test", 50, 10,
                        List.of(new ToolCall("call_1", "search_recipes", "{\"ingredients\":[\"eggs\"]}"))),
                new LlmResult("Try recipe 1!", "gemini/test", 80, 20));
        ChatHarness harness = new ChatHarness(search, llm, mock(TraceWriter.class),
                new HarnessProperties(6, 500, 100_000, Duration.ofSeconds(30)), new NutritionService(),
                mock(ProfileFilters.class), mock(MealPlanService.class));

        ChatResponse response = harness.handle(new ChatRequest("something with eggs",
                List.of(new PantryItem("Eggs", 2.0, "pcs", true)), null));

        assertThat(response.reply()).isEqualTo("Try recipe 1!");
        assertThat(response.recipes()).extracting(RecipeCard::id).containsExactly(1L);
    }

    private static Recipe recipe(long id, String... ingredientNames) {
        Recipe recipe = new Recipe();
        ReflectionTestUtils.setField(recipe, "id", id);
        ReflectionTestUtils.setField(recipe, "name", "Recipe " + id);
        for (String name : ingredientNames) {
            Ingredient ingredient = new Ingredient();
            ReflectionTestUtils.setField(ingredient, "name", name);
            RecipeIngredient line = new RecipeIngredient();
            ReflectionTestUtils.setField(line, "ingredient", ingredient);
            ReflectionTestUtils.setField(line, "rawText", "1 " + name);
            recipe.getIngredients().add(line);
        }
        return recipe;
    }

    private static Recipe withCalories(Recipe recipe, double calories) {
        ReflectionTestUtils.setField(recipe, "calories", calories);
        return recipe;
    }
}
