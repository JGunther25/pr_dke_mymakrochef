package jku.pr_dke.mymakrochef.mealplan;

import jku.pr_dke.mymakrochef.nutrition.Nutrition;
import jku.pr_dke.mymakrochef.recipe.RecipeFilters;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/**
 * Was für einen Essensplan gebraucht wird. Jeder Tag startet bei 0: Es zählt nur das Tagesziel,
 * nicht was heute schon gegessen wurde.
 *
 * @param startDate   erster Tag des Plans
 * @param days        Anzahl der Tage (1 bis {@link MealPlanService#MAX_DAYS})
 * @param meals       Mahlzeiten pro Tag, in dieser Reihenfolge
 * @param preferences Zutaten, die bevorzugt werden (Wunsch des Nutzers oder sein Vorrat); leer heißt keine
 * @param filters     verbindliche Filter aus dem Profil; {@code null} heißt keine
 * @param goals       Tagesziele, mindestens ein Wert gesetzt
 */
public record MealPlanRequest(
        LocalDate startDate,
        int days,
        List<MealSlot> meals,
        Set<String> preferences,
        RecipeFilters filters,
        Nutrition goals
) {
}
