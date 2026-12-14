package jku.pr_dke.mymakrochef.mealplan;

import jku.pr_dke.mymakrochef.nutrition.Nutrition;

import java.time.LocalDate;
import java.util.List;

/**
 * Ein geplanter Tag.
 *
 * @param date     Datum
 * @param meals    die Mahlzeiten in der gewünschten Reihenfolge
 * @param total    Summe der Mahlzeiten (fehlende Rezeptwerte zählen als 0)
 * @param leftOver Tagesziel minus Summe; negativ heißt über dem Ziel, {@code null} heißt kein Ziel
 */
public record PlannedDay(LocalDate date, List<PlannedMeal> meals, Nutrition total, Nutrition leftOver) {
}
