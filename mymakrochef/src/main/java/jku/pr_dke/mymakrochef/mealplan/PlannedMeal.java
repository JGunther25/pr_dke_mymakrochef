package jku.pr_dke.mymakrochef.mealplan;

import jku.pr_dke.mymakrochef.recipe.Recipe;

/**
 * Eine geplante Mahlzeit.
 *
 * @param slot     welche Mahlzeit
 * @param recipe   das gewählte Rezept (eine Portion)
 * @param fit      wie nah das Rezept am Ziel der Mahlzeit liegt, 0 bis 1
 * @param repeated {@code true}, wenn das Rezept im Plan schon vorkam, weil es zu wenige passende gab
 */
public record PlannedMeal(MealSlot slot, Recipe recipe, double fit, boolean repeated) {
}
