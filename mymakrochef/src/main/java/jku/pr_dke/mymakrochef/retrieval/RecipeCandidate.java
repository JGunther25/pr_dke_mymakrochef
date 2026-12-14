package jku.pr_dke.mymakrochef.retrieval;

import jku.pr_dke.mymakrochef.recipe.Recipe;

/**
 * Ein Kandidat aus der Kandidatensuche, bevor Relevanzschwelle, Filter und Reranking greifen.
 *
 * @param recipe   das Rezept mit Zutaten
 * @param distance Kosinus-Abstand zur Anfrage aus der Vektorsuche (0 = gleich, 2 = entgegengesetzt);
 *                 {@code null}, wenn das Rezept nur lexikalisch gefunden wurde oder es keine Vektorsuche gab
 */
public record RecipeCandidate(Recipe recipe, Double distance) {
}
