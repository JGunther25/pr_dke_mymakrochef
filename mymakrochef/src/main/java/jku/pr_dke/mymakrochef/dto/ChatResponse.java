package jku.pr_dke.mymakrochef.dto;

import java.util.List;

/** Was das Backend zurückgibt: den Antworttext und die gefundenen Rezepte. */
public record ChatResponse(String reply, List<RecipeCard> recipes) {}
