package jku.pr_dke.mymakrochef.dto;

import java.util.List;

/**
 * Ein Rezept, so wie das Modell es als Ergebnis des Tools search_recipes bekommt.
 * Wird als JSON in den Kontext gehängt, damit das Modell Nährwerte und Dauer nicht erfinden muss.
 */
public record RecipeToolResult(Long id, String name, Integer minutes, Double calories, Double protein,
                               Double carbs, Double fat, List<String> ingredients) {
}
