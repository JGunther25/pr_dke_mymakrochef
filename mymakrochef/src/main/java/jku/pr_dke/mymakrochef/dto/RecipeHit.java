package jku.pr_dke.mymakrochef.dto;

/**
 * Ein gefundenes Rezept im Trace: id, Name, Anzahl getroffener Suchbegriffe sowie Gesamtscore und
 * Begründung des Rerankers (AC-11.6).
 */
public record RecipeHit(Long id, String name, int score, double rank, String reason) {}
