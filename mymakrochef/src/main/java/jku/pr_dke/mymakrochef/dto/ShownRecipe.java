package jku.pr_dke.mymakrochef.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Ein Rezept, das in einer früheren Antwort als Karte gezeigt wurde. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ShownRecipe(Long id, String name) {}
