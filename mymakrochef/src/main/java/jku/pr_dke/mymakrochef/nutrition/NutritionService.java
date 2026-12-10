package jku.pr_dke.mymakrochef.nutrition;

import jku.pr_dke.mymakrochef.recipe.Recipe;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Service
public class NutritionService {

    private static final String NUMBER = "\\d++( \\d+/\\d+|/\\d+|\\.\\d+)?+";
    private static final Pattern AMOUNT = Pattern.compile("^" + NUMBER + "( *- *" + NUMBER + ")?(?! *-)");

    public NutritionResult calculate(Recipe recipe) {
        return calculate(recipe, 1);
    }

    public NutritionResult calculate(Recipe recipe, int portions) {
        Nutrition perPortion = new Nutrition(
                recipe.getCalories(), recipe.getProtein(), recipe.getCarbs(), recipe.getFat());

        double factor = (double) portions / recipe.getServings();
        List<String> ingredients = recipe.getIngredients().stream()
                .map(ingredient -> scale(ingredient.getRawText(), factor))
                .toList();

        return new NutritionResult(recipe.getId(), recipe.getName(), portions, perPortion, ingredients);
    }

    public Nutrition remaining(Nutrition goals, Nutrition eaten) {
        return new Nutrition(
                subtract(goals.calories(), eaten.calories()), subtract(goals.protein(), eaten.protein()),
                subtract(goals.carbs(), eaten.carbs()), subtract(goals.fat(), eaten.fat()));
    }

    String scale(String text, double factor) {
        Matcher matcher = AMOUNT.matcher(text);
        if (!matcher.find()) {
            return text;
        }
        String scaled = Arrays.stream(matcher.group().split("-"))
                .map(number -> format(parse(number.strip()) * factor))
                .collect(Collectors.joining("-"));
        return scaled + text.substring(matcher.end());
    }

    private static double parse(String number) {
        double sum = 0;
        for (String part : number.split(" ")) {
            String[] fraction = part.split("/");
            double value = Double.parseDouble(fraction[0]);
            sum += fraction.length == 2 ? value / Double.parseDouble(fraction[1]) : value;
        }
        return sum;
    }

    private static String format(double value) {
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private static Double subtract(Double goal, Double eaten) {
        if (goal == null || eaten == null) {
            return goal;
        }
        return round(goal - eaten);
    }

    private static Double round(double value) {
        return Math.round(value * 10) / 10.0;
    }
}
