package jku.pr_dke.mymakrochef.retrieval;

import java.util.Set;

/**
 * Liefert die Rezepte, die bei bestimmten Allergenen ausgeschlossen werden müssen.
 * Als eigenes Interface, damit die Suche ohne Datenbank getestet werden kann.
 */
public interface RecipeAllergenLookup {

    /**
     * Rezept-IDs, die für die angegebenen Allergen-Codes nicht empfohlen werden dürfen.
     * Regel (AC-09.7): ausgeschlossen ist ein Rezept, wenn mindestens eine Zutat eines der Allergene hat
     * <b>oder</b> mindestens eine Zutat noch nicht auf Allergene geprüft ist.
     *
     * @param allergenCodes Codes wie "peanuts"; leer heißt nichts ausschließen
     */
    Set<Long> recipeIdsToExclude(Set<String> allergenCodes);
}
