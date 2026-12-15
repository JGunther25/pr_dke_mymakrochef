package jku.pr_dke.mymakrochef.dto;

/** Eine Mahlzeit im Essensplan fürs Frontend, z. B. meal = "breakfast". */
public record MealPlanEntry(String meal, RecipeCard recipe) {}
