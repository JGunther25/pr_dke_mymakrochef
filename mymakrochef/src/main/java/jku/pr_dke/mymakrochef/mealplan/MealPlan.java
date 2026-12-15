package jku.pr_dke.mymakrochef.mealplan;

import jku.pr_dke.mymakrochef.nutrition.Nutrition;

import java.util.List;
import java.util.Set;

/**
 * Ein Essensplan über einen oder mehrere Tage.
 *
 * @param days              die Tage; leer, wenn die Filter alle Rezepte ausschließen
 * @param goals             die Ziele der geplanten Mahlzeiten: Tagesziel mal Summe ihrer Anteile
 *                          (alle Mahlzeiten = ganzes Tagesziel, nur Abendessen = 30 %)
 * @param repeatedMeals     wie viele Mahlzeiten ein schon verwendetes Rezept wiederholen
 * @param slotsWithoutTag   Mahlzeiten ohne erkennbares Rezept (weder Tag noch Name passt); für sie wurde aus
 *                          allen Rezepten gewählt, die für die Mahlzeit nicht ausdrücklich unpassend sind
 */
public record MealPlan(List<PlannedDay> days, Nutrition goals, int repeatedMeals, Set<MealSlot> slotsWithoutTag) {

    public boolean isEmpty() {
        return days.isEmpty();
    }
}
