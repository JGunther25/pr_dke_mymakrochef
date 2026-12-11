package jku.pr_dke.mymakrochef.dto;

import jku.pr_dke.mymakrochef.recipe.Recipe;

/**
 * Ein gefundenes Rezept mit seiner Bewertung aus der Suche.
 *
 * @param recipe   das Rezept
 * @param score    Anzahl der getroffenen Suchbegriffe (wie bisher im Trace)
 * @param rank     Gesamtscore des Rerankers zwischen 0 und 1, danach ist sortiert (AC-11.1, AC-11.6)
 * @param reason   kurze Begründung des Rerankers, z. B. "matches 2 of 2 search terms: rice, chicken; ..."
 */
public record ScoredRecipe(Recipe recipe, int score, double rank, String reason) {

    /** Ohne Reranking-Angaben, z. B. für Tests des Harness. */
    public ScoredRecipe(Recipe recipe, int score) {
        this(recipe, score, 0, null);
    }
}
