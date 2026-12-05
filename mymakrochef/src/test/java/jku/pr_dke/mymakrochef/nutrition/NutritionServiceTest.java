package jku.pr_dke.mymakrochef.nutrition;

import jku.pr_dke.mymakrochef.recipe.Recipe;
import jku.pr_dke.mymakrochef.recipe.RecipeIngredient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class NutritionServiceTest {

    private final NutritionService service = new NutritionService();

    @Test
    void nutritionStaysPerPortionAndIngredientsScale() {
        RecipeIngredient flour = mock(RecipeIngredient.class);
        when(flour.getRawText()).thenReturn("1 1/2 cups flour");
        Recipe recipe = mock(Recipe.class);
        when(recipe.getServings()).thenReturn(4);
        when(recipe.getCalories()).thenReturn(400.0);
        when(recipe.getProtein()).thenReturn(30.5);
        when(recipe.getCarbs()).thenReturn(20.0);
        when(recipe.getFat()).thenReturn(10.0);
        when(recipe.getIngredients()).thenReturn(List.of(flour));

        NutritionResult result = service.calculate(recipe, 2);

        assertThat(result.perPortion()).isEqualTo(new Nutrition(400.0, 30.5, 20.0, 10.0));
        assertThat(service.calculate(recipe).perPortion()).isEqualTo(result.perPortion());
        assertThat(service.calculate(recipe).portions()).isEqualTo(1);
        assertThat(service.calculate(recipe).ingredients()).containsExactly("0.38 cups flour");
        assertThat(result.ingredients()).containsExactly("0.75 cups flour");
    }

    @Test
    void remainingCanBeNegativeAndIgnoresMissingGoals() {
        Nutrition goals = new Nutrition(2000.0, 150.0, null, 70.0);
        Nutrition eaten = new Nutrition(1200.0, null, 100.0, 75.0);

        assertThat(service.remaining(goals, eaten)).isEqualTo(new Nutrition(800.0, 150.0, null, -5.0));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "2 eggs | 4 eggs",
            "3/4 lb butter, melted | 1.5 lb butter, melted",
            "1 1/2 cups flour | 3 cups flour",
            "0.5 cup milk | 1 cup milk",
            "6 -8 slices crisp bacon | 12-16 slices crisp bacon",
            "1 (8 ounce) can water chestnuts | 2 (8 ounce) can water chestnuts",
            "12-inch tortilla | 12-inch tortilla",
            "salt to taste | salt to taste"
    })
    void doublesQuantities(String text, String expected) {
        assertThat(service.scale(text, 2)).isEqualTo(expected);
    }
}
