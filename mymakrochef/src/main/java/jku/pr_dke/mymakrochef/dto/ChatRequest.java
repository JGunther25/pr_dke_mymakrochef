package jku.pr_dke.mymakrochef.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/** Was das Frontend schickt: die Nachricht und den ganzen Vorrat. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ChatRequest(String message, List<PantryItem> pantry) {}
