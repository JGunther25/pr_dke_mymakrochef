package jku.pr_dke.mymakrochef.dto;

import jku.pr_dke.mymakrochef.nutrition.Nutrition;

import java.time.LocalDate;
import java.util.List;

/**
 * Ein Tag im Essensplan fürs Frontend.
 *
 * @param total    Summe der Mahlzeiten
 * @param leftOver Tagesziel minus Summe; negativ heißt über dem Ziel
 */
public record MealPlanDay(LocalDate date, List<MealPlanEntry> meals, Nutrition total, Nutrition leftOver) {}
