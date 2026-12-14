package jku.pr_dke.mymakrochef.retrieval;

import jku.pr_dke.mymakrochef.recipe.RecipeFilters;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Set;

/** Die beiden Datenbankabfragen der hybriden Suche, als Interface, damit die Fusion ohne Datenbank testbar ist. */
public interface HybridQueries {

    /** Volltextsuche (AC-10.1): Rezept-IDs nach Rang, beste zuerst. */
    List<Long> lexical(Set<String> terms, RecipeFilters filters, int limit);

    /** Vektorsuche (AC-10.2): Rezept-ID → Kosinus-Abstand, kleinster Abstand zuerst. */
    LinkedHashMap<Long, Double> vector(float[] queryEmbedding, RecipeFilters filters, int limit);
}
