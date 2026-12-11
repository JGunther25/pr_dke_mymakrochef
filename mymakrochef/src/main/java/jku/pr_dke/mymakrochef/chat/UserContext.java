package jku.pr_dke.mymakrochef.chat;

import jku.pr_dke.mymakrochef.nutrition.Nutrition;
import jku.pr_dke.mymakrochef.recipe.RecipeFilters;

import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Was der Harness für eine Anfrage über den Nutzer weiß.
 *
 * @param remaining Restbudget des Tages, das calculate_remaining_nutrition zuletzt berechnet hat
 *                  (leer, solange das Tool nicht aufgerufen wurde). search_recipes nutzt es fürs Reranking.
 *                  Der Wert kommt aus der Berechnung des Servers, nicht direkt vom Modell.
 */
record UserContext(
        Set<String> pantry,
        RecipeFilters filters,
        Nutrition goals,
        AtomicReference<Nutrition> remaining
) {
    UserContext(Set<String> pantry, RecipeFilters filters, Nutrition goals) {
        this(pantry, filters, goals, new AtomicReference<>());
    }
}
