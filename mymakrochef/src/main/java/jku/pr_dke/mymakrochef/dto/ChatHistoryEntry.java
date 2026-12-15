package jku.pr_dke.mymakrochef.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * Eine frühere Nachricht des Chats, damit das Modell Rückfragen wie "wie lange kocht das?" versteht.
 *
 * @param role    "user" oder "assistant"; andere Werte werden ignoriert
 * @param recipes die Rezepte, die zu dieser Antwort als Karten gezeigt wurden (nur bei "assistant")
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ChatHistoryEntry(String role, String text, List<ShownRecipe> recipes) {}
