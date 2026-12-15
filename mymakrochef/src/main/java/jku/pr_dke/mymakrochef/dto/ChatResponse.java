package jku.pr_dke.mymakrochef.dto;

import java.util.List;

/**
 * Was das Backend zurückgibt: den Antworttext, die gefundenen Rezepte und, falls das Modell einen
 * erstellt hat, den Essensplan ({@code null} sonst).
 */
public record ChatResponse(String reply, List<RecipeCard> recipes, MealPlanView mealPlan) {

    public ChatResponse(String reply, List<RecipeCard> recipes) {
        this(reply, recipes, null);
    }
}
