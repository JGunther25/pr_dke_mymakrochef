package jku.pr_dke.mymakrochef.chat;

import jku.pr_dke.mymakrochef.nutrition.Nutrition;
import jku.pr_dke.mymakrochef.recipe.RecipeFilters;

import java.util.Set;

record UserContext(
        Set<String> pantry,
        RecipeFilters filters,
        Nutrition goals
) {
}
