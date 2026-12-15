package jku.pr_dke.mymakrochef.chat;

import jku.pr_dke.mymakrochef.ai.LlmClient;
import jku.pr_dke.mymakrochef.ai.LlmMessage;
import jku.pr_dke.mymakrochef.ai.LlmResult;
import jku.pr_dke.mymakrochef.ai.ToolCall;
import jku.pr_dke.mymakrochef.chat.trace.ChatTrace;
import jku.pr_dke.mymakrochef.chat.trace.TraceWriter;
import jku.pr_dke.mymakrochef.config.HarnessProperties;
import jku.pr_dke.mymakrochef.dto.ChatRequest;
import jku.pr_dke.mymakrochef.dto.ChatResponse;
import jku.pr_dke.mymakrochef.nutrition.NutritionService;
import jku.pr_dke.mymakrochef.recipe.Ingredient;
import jku.pr_dke.mymakrochef.recipe.Recipe;
import jku.pr_dke.mymakrochef.recipe.RecipeFilters;
import jku.pr_dke.mymakrochef.recipe.RecipeIngredient;
import jku.pr_dke.mymakrochef.recipe.RecipeRepository;
import jku.pr_dke.mymakrochef.retrieval.ProfileFilters;
import jku.pr_dke.mymakrochef.retrieval.RetrievalService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import jku.pr_dke.mymakrochef.mealplan.MealPlanService;
import org.mockito.ArgumentCaptor;
import org.mockito.MockMakers;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

/**
 * AC-12.5 über den ganzen Weg Chat → Tool → Retrieval, ohne Datenbank und ohne echtes LLM:
 * leere Suche, irrelevante Anfrage und unerfüllbare Anforderungen. In allen drei Fällen gibt es
 * keine Rezeptkarte (AC-12.1), das Modell bekommt einen strukturierten Grund (AC-12.3) und
 * kein Filter wird gelockert (AC-12.4).
 */
class NoMatchChatTest {

    private static final UUID USER = UUID.randomUUID();

    private RecipeRepository repository;
    private ProfileFilters profileFilters;
    private TraceWriter traceWriter;
    private LlmClient llm;
    private final List<List<LlmMessage>> sentContexts = new ArrayList<>();
    /** Rezept-IDs, die der Allergen-Lookup ausschließt. */
    private Set<Long> excludedByAllergens = Set.of();

    @BeforeEach
    void setUp() {
        repository = mock(RecipeRepository.class, withSettings().mockMaker(MockMakers.SUBCLASS));
        profileFilters = mock(ProfileFilters.class, withSettings().mockMaker(MockMakers.SUBCLASS));
        traceWriter = mock(TraceWriter.class, withSettings().mockMaker(MockMakers.SUBCLASS));
        llm = mock(LlmClient.class);
    }

    private ChatHarness harness() {
        RetrievalService retrieval = new RetrievalService(repository,
                codes -> codes.isEmpty() ? Set.of() : excludedByAllergens);
        return new ChatHarness(new RecipeSearchService(retrieval), llm, traceWriter,
                new HarnessProperties(6, 500, 100_000, Duration.ofSeconds(30)), new NutritionService(),
                profileFilters, mock(MealPlanService.class));
    }

    /** Das Modell sucht einmal mit den gegebenen Argumenten und antwortet dann. */
    private void modelSearches(String arguments) {
        when(llm.chat(anyList(), anyList())).thenAnswer(invocation -> {
            List<LlmMessage> context = invocation.getArgument(0);
            sentContexts.add(List.copyOf(context));
            return sentContexts.size() == 1
                    ? new LlmResult(null, "gemini/test", 50, 10,
                            List.of(new ToolCall("call_1", "search_recipes", arguments)))
                    : new LlmResult("Sorry, no recipe fits.", "gemini/test", 80, 20);
        });
    }

    /** Was das Modell als Ergebnis des Tools gesehen hat. */
    private String toolResult() {
        List<LlmMessage> second = sentContexts.get(1);
        return second.get(second.size() - 1).content();
    }

    private ChatTrace trace() {
        ArgumentCaptor<ChatTrace> captor = ArgumentCaptor.forClass(ChatTrace.class);
        verify(traceWriter).write(captor.capture());
        return captor.getValue();
    }

    @Test
    void emptySearchGivesNoRecipeAndDoesNotTouchTheDatabase() {
        modelSearches("{\"ingredients\":[]}");

        ChatResponse response = harness().handle(new ChatRequest("what can I cook?", List.of(), null));

        assertThat(response.recipes()).isEmpty();
        assertThat(toolResult()).startsWith("Error: ingredients must not be empty");
        verifyNoInteractions(repository);
    }

    @Test
    void irrelevantRequestGivesNoMatchNotRelevant() {
        when(repository.findAllWithIngredients()).thenReturn(List.of(recipe(1, "flour", "sugar")));
        modelSearches("{\"ingredients\":[\"dragon fruit\",\"tofu\"]}");

        ChatResponse response = harness().handle(new ChatRequest("dragon fruit and tofu", List.of(), null));

        assertThat(response.recipes()).isEmpty();
        assertThat(toolResult()).isEqualTo("{\"status\":\"NO_MATCH\",\"reason\":\"NOT_RELEVANT\"}");
        assertThat(trace().hits()).isEmpty();
    }

    @Test
    void impossibleRequirementsGiveNoMatchAndAreNotRelaxed() {
        // Das einzige passende Rezept enthält Milch, das Profil hat eine Milchallergie
        when(repository.findAllWithIngredients()).thenReturn(List.of(recipe(1, "rice", "milk")));
        when(profileFilters.forUser(USER)).thenReturn(
                new RecipeFilters(null, null, null, null, null, null, Set.of("milk")));
        excludedByAllergens = Set.of(1L);
        modelSearches("{\"ingredients\":[\"rice\",\"milk\"]}");

        ChatResponse response = harness().handle(new ChatRequest("rice pudding", List.of(), null), USER);

        assertThat(response.recipes()).isEmpty();
        assertThat(toolResult()).isEqualTo("{\"status\":\"NO_MATCH\",\"reason\":\"FILTERS_EXCLUDED_ALL\"}");
        assertThat(trace().hits()).isEmpty();
        assertThat(trace().filters().allergens()).containsExactly("milk");
    }

    @Test
    void sameRequestWithoutTheAllergyFindsTheRecipe() {
        // Gegenprobe: ohne Profilfilter ist das Rezept da, der leere Treffer oben kommt also vom Filter
        when(repository.findAllWithIngredients()).thenReturn(List.of(recipe(1, "rice", "milk")));
        modelSearches("{\"ingredients\":[\"rice\",\"milk\"]}");

        ChatResponse response = harness().handle(new ChatRequest("rice pudding", List.of(), null));

        assertThat(response.recipes()).hasSize(1);
        assertThat(toolResult()).startsWith("[{\"id\":1");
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
}
