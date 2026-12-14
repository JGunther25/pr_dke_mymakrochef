package jku.pr_dke.mymakrochef.dto;

import jku.pr_dke.mymakrochef.nutrition.Nutrition;

import java.util.List;

/** Der Essensplan, wie ihn das Frontend anzeigt: Tage mit Mahlzeiten und die Tagesziele. */
public record MealPlanView(List<MealPlanDay> days, Nutrition goals) {}
