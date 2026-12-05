package jku.pr_dke.mymakrochef.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jku.pr_dke.mymakrochef.nutrition.Nutrition;

import java.util.List;

/** Was das Frontend schickt: die Nachricht, den ganzen Vorrat und die Tagesziele. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ChatRequest(String message, List<PantryItem> pantry, Nutrition goals) {}
