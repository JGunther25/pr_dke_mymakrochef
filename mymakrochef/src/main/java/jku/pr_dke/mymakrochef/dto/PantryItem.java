package jku.pr_dke.mymakrochef.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** Eine Zutat aus dem Vorrat im Frontend. Weitere Felder (z. B. id) werden ignoriert. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PantryItem(String name, Double amount, String unit, boolean selected) {}
