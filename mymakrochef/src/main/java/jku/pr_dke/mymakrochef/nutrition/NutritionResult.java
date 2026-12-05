package jku.pr_dke.mymakrochef.nutrition;

import java.util.List;

public record NutritionResult(
        Long recipeId,
        String name,
        int portions,
        Nutrition perPortion,
        List<String> ingredients
)
{}
