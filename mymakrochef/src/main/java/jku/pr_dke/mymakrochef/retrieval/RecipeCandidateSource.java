package jku.pr_dke.mymakrochef.retrieval;

import jku.pr_dke.mymakrochef.recipe.RecipeFilters;

import java.util.List;
import java.util.Set;

/**
 * Liefert die Kandidaten für eine Suche, beste zuerst. Ob die Filter schon hier (in SQL) angewendet werden,
 * ist der Quelle überlassen: Der {@link RetrievalService} prüft sie danach in jedem Fall noch einmal.
 */
public interface RecipeCandidateSource {

    /**
     * @param terms   Suchbegriffe, nicht leer
     * @param filters verbindliche Filter oder {@code null}
     */
    List<RecipeCandidate> candidates(Set<String> terms, RecipeFilters filters);
}
