package jku.pr_dke.mymakrochef.dto;

import java.util.List;

/**
 * Ein Rezept, so wie das Modell es als Ergebnis des Tools search_recipes bekommt.
 * Wird als JSON in den Kontext gehängt, damit das Modell Nährwerte und Dauer nicht erfinden muss.
 * {@code score} (0 bis 1) und {@code reason} kommen aus dem Reranking (AC-11.6), damit das Modell
 * die Empfehlung begründen kann.
 */
public record RecipeToolResult(Long id, String name, Integer minutes, Double calories, Double protein,
                               Double carbs, Double fat, List<String> ingredients, Double score, String reason) {

    /** Ohne Reranking-Angaben. */
    public RecipeToolResult(Long id, String name, Integer minutes, Double calories, Double protein,
                            Double carbs, Double fat, List<String> ingredients) {
        this(id, name, minutes, calories, protein, carbs, fat, ingredients, null, null);
    }
}
