package jku.pr_dke.mymakrochef.mealplan;

import jku.pr_dke.mymakrochef.nutrition.Nutrition;
import jku.pr_dke.mymakrochef.nutrition.NutritionService;
import jku.pr_dke.mymakrochef.recipe.Ingredient;
import jku.pr_dke.mymakrochef.recipe.Recipe;
import jku.pr_dke.mymakrochef.recipe.RecipeIngredient;
import jku.pr_dke.mymakrochef.recipe.Tag;
import jku.pr_dke.mymakrochef.retrieval.RetrievalService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.random.RandomGenerator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Prüft den Essensplan ohne Datenbank. */
class MealPlanServiceTest {

    private static final LocalDate START = LocalDate.of(2026, 12, 15);
    private static final Nutrition GOALS = new Nutrition(2000.0, null, null, null);
    private static final List<MealSlot> THREE_MEALS = List.of(MealSlot.BREAKFAST, MealSlot.LUNCH, MealSlot.DINNER);

    /** Liefert immer 0, also immer den besten Kandidaten. */
    private static final RandomGenerator ALWAYS_BEST = () -> 0L;

    private final RetrievalService retrieval = mock(RetrievalService.class);

    private MealPlanService service(RandomGenerator random, Recipe... recipes) {
        when(retrieval.allowedRecipes(any())).thenReturn(List.of(recipes));
        return new MealPlanService(retrieval, new NutritionService(), random);
    }

    private static MealPlanRequest request(int days, List<MealSlot> meals) {
        return new MealPlanRequest(START, days, meals, Set.of(), null, GOALS);
    }

    private static Recipe recipe(long id, double calories, String tag, String... ingredientNames) {
        Recipe recipe = new Recipe();
        ReflectionTestUtils.setField(recipe, "id", id);
        ReflectionTestUtils.setField(recipe, "name", "Recipe " + id);
        ReflectionTestUtils.setField(recipe, "calories", calories);
        if (tag != null) {
            Tag t = new Tag();
            ReflectionTestUtils.setField(t, "name", tag);
            recipe.getTags().add(t);
        }
        for (String name : ingredientNames) {
            Ingredient ingredient = new Ingredient();
            ReflectionTestUtils.setField(ingredient, "name", name);
            RecipeIngredient line = new RecipeIngredient();
            ReflectionTestUtils.setField(line, "ingredient", ingredient);
            recipe.getIngredients().add(line);
        }
        return recipe;
    }

    private static Recipe named(long id, String name, double calories, String... tags) {
        Recipe recipe = recipe(id, calories, null);
        ReflectionTestUtils.setField(recipe, "name", name);
        for (String tag : tags) {
            Tag t = new Tag();
            ReflectionTestUtils.setField(t, "name", tag);
            recipe.getTags().add(t);
        }
        return recipe;
    }

    /** Je {@code perSlot} Rezepte pro Mahlzeit mit leicht unterschiedlichen Kalorien. */
    private static Recipe[] manyRecipes(int perSlot) {
        List<Recipe> recipes = new ArrayList<>();
        long id = 1;
        for (int i = 0; i < perSlot; i++) {
            recipes.add(recipe(id++, 500 + i * 10, "breakfast"));
            recipes.add(recipe(id++, 700 + i * 10, "lunch"));
            recipes.add(recipe(id++, 600 + i * 10, "main-dish"));
        }
        return recipes.toArray(Recipe[]::new);
    }

    private static List<Long> ids(MealPlan plan) {
        return plan.days().stream().flatMap(day -> day.meals().stream()).map(meal -> meal.recipe().getId()).toList();
    }

    @Test
    void eachMealUsesRecipesWithItsTag() {
        MealPlan plan = service(ALWAYS_BEST, manyRecipes(3)).plan(request(1, THREE_MEALS));

        List<PlannedMeal> meals = plan.days().getFirst().meals();
        assertThat(meals).extracting(PlannedMeal::slot).containsExactlyElementsOf(THREE_MEALS);
        assertThat(meals.get(0).recipe().getTags()).extracting(Tag::getName).containsExactly("breakfast");
        assertThat(meals.get(1).recipe().getTags()).extracting(Tag::getName).containsExactly("lunch");
        assertThat(meals.get(2).recipe().getTags()).extracting(Tag::getName).containsExactly("main-dish");
        assertThat(plan.slotsWithoutTag()).isEmpty();
    }

    @Test
    void dinnerOnlyAimsAtItsShareOfTheDayNotTheWholeDay() {
        // Nur Abendessen: 30 % von 2000 kcal = 600 kcal, nicht 2000 kcal
        Recipe normal = recipe(1, 620, "main-dish");
        Recipe huge = recipe(2, 1900, "main-dish");

        MealPlan plan = service(ALWAYS_BEST, normal, huge).plan(request(3, List.of(MealSlot.DINNER)));

        assertThat(plan.goals().calories()).isEqualTo(600.0);
        assertThat(plan.days().getFirst().meals().getFirst().recipe()).isSameAs(normal);
        assertThat(plan.days().getFirst().leftOver().calories()).isEqualTo(-20.0);
    }

    @Test
    void goalsCoverTheShareOfThePlannedMeals() {
        Nutrition goals = new Nutrition(2000.0, 150.0, null, 70.0);

        assertThat(MealPlanService.shareOfDay(THREE_MEALS)).isCloseTo(1.0, org.assertj.core.data.Offset.offset(1e-9));
        assertThat(MealPlanService.scale(goals, MealPlanService.shareOfDay(List.of(MealSlot.LUNCH, MealSlot.DINNER))))
                .isEqualTo(new Nutrition(1400.0, 105.0, null, 49.0));
    }

    @Test
    void closestRecipeToTheMealTargetWins() {
        // Frühstück bekommt 30 % von 2000 kcal = 600 kcal; zu wenig wird genauso bestraft wie zu viel
        Recipe tiny = recipe(1, 100, "breakfast");
        Recipe close = recipe(2, 560, "breakfast");
        Recipe huge = recipe(3, 1500, "breakfast");

        MealPlan plan = service(ALWAYS_BEST, tiny, close, huge).plan(request(1, List.of(MealSlot.BREAKFAST,
                MealSlot.LUNCH, MealSlot.DINNER)));

        assertThat(plan.days().getFirst().meals().getFirst().recipe()).isSameAs(close);
    }

    @Test
    void everyDayStartsFromTheFullGoals() {
        MealPlan plan = service(ALWAYS_BEST, manyRecipes(10)).plan(request(3, THREE_MEALS));

        assertThat(plan.days()).extracting(PlannedDay::date)
                .containsExactly(START, START.plusDays(1), START.plusDays(2));
        for (PlannedDay day : plan.days()) {
            double total = day.meals().stream().mapToDouble(meal -> meal.recipe().getCalories()).sum();
            assertThat(day.total().calories()).isEqualTo(total);
            assertThat(day.leftOver().calories()).isEqualTo(2000 - total);
            // Ziel 2000 kcal; mit passenden Rezepten landet jeder Tag nah dran
            assertThat(total).isBetween(1700.0, 2300.0);
        }
    }

    @Test
    void leftoverOfEarlierMealsMovesToLaterMeals() {
        Nutrition afterBigBreakfast = new Nutrition(1000.0, null, null, null);

        Nutrition lunch = MealPlanService.target(afterBigBreakfast, GOALS, THREE_MEALS, 1);

        // 1000 kcal übrig, verteilt auf Mittag (40) und Abend (30)
        assertThat(lunch.calories()).isCloseTo(1000 * 40 / 70.0, org.assertj.core.data.Offset.offset(0.01));
        assertThat(lunch.protein()).isNull();
    }

    @Test
    void usedUpBudgetStillGivesASmallTarget() {
        Nutrition nothingLeft = new Nutrition(-200.0, null, null, null);

        Nutrition dinner = MealPlanService.target(nothingLeft, GOALS, THREE_MEALS, 2);

        assertThat(dinner.calories()).isGreaterThan(0);
    }

    @Test
    void noRecipeRepeatsInAWeekIfThereAreEnough() {
        MealPlan plan = service(new Random(1), manyRecipes(10)).plan(request(7, THREE_MEALS));

        assertThat(plan.days()).hasSize(7);
        assertThat(ids(plan)).hasSize(21).doesNotHaveDuplicates();
        assertThat(plan.repeatedMeals()).isZero();
    }

    @Test
    void recipesRepeatWhenThereAreTooFewAndAreCounted() {
        MealPlan plan = service(ALWAYS_BEST, recipe(1, 500, "breakfast")).plan(request(3, List.of(MealSlot.BREAKFAST)));

        assertThat(ids(plan)).containsExactly(1L, 1L, 1L);
        assertThat(plan.repeatedMeals()).isEqualTo(2);
    }

    @Test
    void repeatsWaitAtLeastTwoDaysIfPossible() {
        // Zwei Frühstücke für 4 Tage: Tag 3 darf das von Tag 1 nehmen, nicht das von Tag 2
        MealPlan plan = service(ALWAYS_BEST, recipe(1, 500, "breakfast"), recipe(2, 520, "breakfast"))
                .plan(request(4, List.of(MealSlot.BREAKFAST)));

        List<Long> ids = ids(plan);
        for (int day = 1; day < ids.size(); day++) {
            assertThat(ids.get(day)).isNotEqualTo(ids.get(day - 1));
        }
    }

    @Test
    void sameSeedGivesSamePlanOtherSeedsGiveOtherPlans() {
        Recipe[] recipes = manyRecipes(10);
        List<Long> first = ids(service(new Random(42), recipes).plan(request(3, THREE_MEALS)));
        List<Long> again = ids(service(new Random(42), recipes).plan(request(3, THREE_MEALS)));
        assertThat(again).isEqualTo(first);

        boolean anyDifferent = false;
        for (long seed = 0; seed < 10 && !anyDifferent; seed++) {
            anyDifferent = !ids(service(new Random(seed), recipes).plan(request(3, THREE_MEALS))).equals(first);
        }
        assertThat(anyDifferent).isTrue();
    }

    @Test
    void preferredIngredientsWinBetweenSimilarRecipes() {
        Recipe plain = recipe(1, 556, "breakfast", "flour");
        Recipe withEggs = recipe(2, 556, "breakfast", "eggs");

        MealPlan plan = service(ALWAYS_BEST, plain, withEggs).plan(new MealPlanRequest(START, 1,
                THREE_MEALS, Set.of("egg"), null, GOALS));

        assertThat(plan.days().getFirst().meals().getFirst().recipe()).isSameAs(withEggs);
    }

    @Test
    void mealWithoutTaggedRecipesFallsBackToAllRecipes() {
        MealPlan plan = service(ALWAYS_BEST, recipe(1, 500, "breakfast"), recipe(2, 200, null))
                .plan(request(1, List.of(MealSlot.BREAKFAST, MealSlot.LUNCH)));

        assertThat(plan.slotsWithoutTag()).containsExactly(MealSlot.LUNCH);
        assertThat(plan.days().getFirst().meals()).hasSize(2);
    }

    @Test
    void filtersThatExcludeEverythingGiveAnEmptyPlan() {
        MealPlan plan = service(ALWAYS_BEST).plan(request(2, THREE_MEALS));

        assertThat(plan.isEmpty()).isTrue();
    }

    @Test
    void missingNutritionCountsAsZeroAndScoresWorst() {
        Recipe unknown = new Recipe();
        ReflectionTestUtils.setField(unknown, "id", 9L);

        assertThat(MealPlanService.closeness(unknown, GOALS)).isZero();
        assertThat(MealPlanService.nutritionOf(unknown)).isEqualTo(new Nutrition(0.0, 0.0, 0.0, 0.0));
    }

    // ---- Welche Rezepte zu welcher Mahlzeit passen ----

    @Test
    void breakfastIsRecognisedByTagOrName() {
        assertThat(MealPlanService.fits(named(1, "Ham and Eggs", 400, "breakfast"), MealSlot.BREAKFAST)).isTrue();
        assertThat(MealPlanService.fits(named(2, "Buttermilk Stack", 400, "pancakes-and-waffles"),
                MealSlot.BREAKFAST)).isTrue();
        assertThat(MealPlanService.fits(named(3, "Banana Nut Muffin", 400, "muffins"), MealSlot.BREAKFAST)).isTrue();
        // Ohne passenden Tag hilft der Name
        assertThat(MealPlanService.fits(named(4, "Blueberry Pancakes", 400), MealSlot.BREAKFAST)).isTrue();
        assertThat(MealPlanService.fits(named(5, "Grilled Chicken", 400), MealSlot.BREAKFAST)).isFalse();
    }

    @Test
    void excludedTagsWinOverMatchingTagsAndNames() {
        assertThat(MealPlanService.fits(named(1, "Breakfast Cookies", 300, "breakfast", "cookies-and-brownies"),
                MealSlot.BREAKFAST)).isFalse();
        assertThat(MealPlanService.fits(named(2, "Pasta Bake", 600, "main-dish", "desserts"),
                MealSlot.DINNER)).isFalse();
        // Ein Frühstücksauflauf ist auch Hauptgericht, aber kein Abendessen
        assertThat(MealPlanService.fits(named(3, "Egg Casserole", 500, "main-dish", "breakfast"),
                MealSlot.DINNER)).isFalse();
        assertThat(MealPlanService.fits(named(3, "Egg Casserole", 500, "main-dish", "breakfast"),
                MealSlot.BREAKFAST)).isTrue();
        // Beilagensalat ist kein Mittagessen
        assertThat(MealPlanService.fits(named(4, "Side Salad", 150, "salads", "side-dishes"),
                MealSlot.LUNCH)).isFalse();
    }

    @Test
    void lunchAndDinnerUseTheirTagsAndNames() {
        assertThat(MealPlanService.fits(named(1, "Tuna Melt", 500, "sandwiches"), MealSlot.LUNCH)).isTrue();
        assertThat(MealPlanService.fits(named(2, "Turkey Club Sandwich", 500), MealSlot.LUNCH)).isTrue();
        assertThat(MealPlanService.fits(named(3, "Lentil Soup", 400, "soups-stews"), MealSlot.LUNCH)).isTrue();
        assertThat(MealPlanService.fits(named(4, "Green Curry", 700, "curries"), MealSlot.DINNER)).isTrue();
        assertThat(MealPlanService.fits(named(5, "Beef Stew", 700), MealSlot.DINNER)).isTrue();
        assertThat(MealPlanService.fits(named(7, "Mini Quiches", 200, "appetizers"), MealSlot.DINNER)).isFalse();
    }

    @Test
    void drinksFitBreakfastButNotLunchOrDinner() {
        Recipe smoothie = named(1, "Berry Smoothie", 250, "smoothies", "beverages");

        assertThat(MealPlanService.fits(smoothie, MealSlot.BREAKFAST)).isTrue();
        assertThat(MealPlanService.fits(smoothie, MealSlot.LUNCH)).isFalse();
        assertThat(MealPlanService.fits(smoothie, MealSlot.DINNER)).isFalse();
    }

    @Test
    void saucesDressingsAndCocktailsAreNeverAMeal() {
        for (String tag : List.of("sauces", "salsas", "salad-dressings", "cocktails", "jams-and-preserves")) {
            Recipe recipe = named(1, "Breakfast Sandwich Something", 50, tag, "breakfast", "sandwiches");
            for (MealSlot slot : MealSlot.values()) {
                assertThat(MealPlanService.fits(recipe, slot)).as(tag + " for " + slot).isFalse();
            }
        }
    }

    @Test
    void fallbackSkipsRecipesThatDoNotSuitTheMeal() {
        // Kein Rezept ist als Abendessen erkennbar: gewählt wird trotzdem keine Soße und kein Dessert
        Recipe sauce = named(1, "Garlic Sauce", 600, "sauces");
        Recipe dessert = named(2, "Lemon Cake", 600, "desserts", "cakes");
        Recipe plain = named(3, "Something Else", 600);

        MealPlan plan = service(ALWAYS_BEST, sauce, dessert, plain).plan(request(1, List.of(MealSlot.DINNER)));

        assertThat(plan.slotsWithoutTag()).containsExactly(MealSlot.DINNER);
        assertThat(plan.days().getFirst().meals().getFirst().recipe()).isSameAs(plain);
    }
}
