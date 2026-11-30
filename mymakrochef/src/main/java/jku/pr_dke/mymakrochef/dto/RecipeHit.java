package jku.pr_dke.mymakrochef.dto;

/** Ein gefundenes Rezept im Trace: id, Name und Punktzahl aus der Suche. */
public record RecipeHit(Long id, String name, int score) {}
