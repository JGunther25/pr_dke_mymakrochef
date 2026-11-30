package jku.pr_dke.mymakrochef.dto;

import jku.pr_dke.mymakrochef.recipe.Recipe;

/** Ein gefundenes Rezept mit seiner Punktzahl aus der Suche. */
public record ScoredRecipe(Recipe recipe, int score) {}
