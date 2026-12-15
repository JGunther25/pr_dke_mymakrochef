package jku.pr_dke.mymakrochef.chat;

import jku.pr_dke.mymakrochef.dto.ScoredRecipe;
import jku.pr_dke.mymakrochef.mealplan.MealPlan;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Was die Tool-Aufrufe einer Anfrage gesammelt haben, für Trace, Rezeptkarten und Essensplan.
 */
final class ToolState {

    /** Alle Suchbegriffe, für den Trace. */
    final Set<String> searchWords = new LinkedHashSet<>();

    /** Alle gefundenen Rezepte nach id; calculate_nutrition akzeptiert diese und die aus {@link #earlier}. */
    final Map<Long, ScoredRecipe> found = new LinkedHashMap<>();

    /**
     * Rezepte aus früheren Antworten des Chats nach id, damit Rückfragen ("wie viel Protein hat das?")
     * ohne neue Suche gehen. Sie zählen nicht als Treffer dieser Anfrage und werden nicht als Karten gezeigt.
     */
    final Map<Long, ScoredRecipe> earlier = new LinkedHashMap<>();

    /**
     * Die Rezepte der letzten Runde, in der eine Suche Treffer hatte: nur sie werden als Karten gezeigt.
     * Sucht das Modell später erneut (z. B. um die Suche einzugrenzen), ersetzt das die früheren Karten;
     * mehrere Suchen in derselben Runde (z. B. "ein Rezept mit Huhn und eins mit Reis") werden zusammengeführt.
     */
    final List<ScoredRecipe> shown = new ArrayList<>();

    /** Der zuletzt erstellte Essensplan oder {@code null}. */
    MealPlan mealPlan;
}
