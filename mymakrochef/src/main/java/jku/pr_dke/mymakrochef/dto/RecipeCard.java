package jku.pr_dke.mymakrochef.dto;

import java.util.List;

/** Eine Rezeptkarte, so wie das Frontend sie anzeigt. */
public record RecipeCard(Long id, String name, Double calories, Double protein, Double carbs, Double fat,
                         List<String> ingredients, List<String> steps, List<String> missingIngredients,
                         String sourceUrl) {}
