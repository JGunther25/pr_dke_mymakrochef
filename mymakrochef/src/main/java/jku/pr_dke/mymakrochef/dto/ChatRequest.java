package jku.pr_dke.mymakrochef.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jku.pr_dke.mymakrochef.nutrition.Nutrition;

import java.util.List;

/**
 * Was das Frontend schickt: die Nachricht, den ganzen Vorrat, die Tagesziele und die letzten Nachrichten
 * des Chats (älteste zuerst, ohne die aktuelle Nachricht). {@code history} darf fehlen.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ChatRequest(String message, List<PantryItem> pantry, Nutrition goals, List<ChatHistoryEntry> history) {

    /** Ohne Verlauf. */
    public ChatRequest(String message, List<PantryItem> pantry, Nutrition goals) {
        this(message, pantry, goals, null);
    }
}
