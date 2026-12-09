package jku.pr_dke.mymakrochef.recipe;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

/**
 * Optionale, verbindliche Suchgrenzen. Nährwerte entsprechen den gespeicherten Rezeptwerten (pro Portion).
 *
 * @param allergens Codes der auszuschließenden Allergene (z. B. "peanuts"), wie in rezeptplaner.allergen.
 *                  Leer heißt keine Allergene. Geprüft werden sie nicht hier, sondern im
 *                  {@code RetrievalService} über die Datenbank, weil die Allergene an den Zutaten gespeichert sind.
 */
public record RecipeFilters(Diet diet, Range calories, Range protein, Range carbs, Range fat,
                            Integer maxMinutes, Set<String> allergens) {

    public enum Diet { VEGETARIAN, VEGAN }

    /** Die 14 EU-Allergene, gleiche Codes wie in der Tabelle rezeptplaner.allergen und im Frontend. */
    public static final Set<String> ALLERGEN_CODES = Set.of("gluten", "crustaceans", "eggs", "fish", "peanuts",
            "soy", "milk", "tree_nuts", "celery", "mustard", "sesame", "sulphites", "lupin", "molluscs");

    public RecipeFilters {
        if (maxMinutes != null && maxMinutes < 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "maxMinutes must be non-negative");
        }
        allergens = normalizeAllergens(allergens);
    }

    /** Filter ohne Allergene. */
    public RecipeFilters(Diet diet, Range calories, Range protein, Range carbs, Range fat, Integer maxMinutes) {
        this(diet, calories, protein, carbs, fat, maxMinutes, null);
    }

    /**
     * Klein geschrieben, ohne Leerzeichen und Doppelte. Ein unbekannter Code ist ein Fehler (HTTP 400):
     * Würde er still ignoriert, bekäme jemand mit dieser Allergie ungeprüfte Rezepte.
     */
    private static Set<String> normalizeAllergens(Set<String> allergens) {
        if (allergens == null) {
            return Set.of();
        }
        Set<String> codes = new TreeSet<>();
        for (String code : allergens) {
            String normalized = code == null ? "" : code.strip().toLowerCase(Locale.ROOT);
            if (!ALLERGEN_CODES.contains(normalized)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown allergen: " + code);
            }
            codes.add(normalized);
        }
        return Set.copyOf(codes);
    }

    /** Inklusive Grenzen; null bedeutet jeweils keine Unter- bzw. Obergrenze. */
    public record Range(Double min, Double max) {
        public Range {
            if (!valid(min) || !valid(max) || (min != null && max != null && min > max)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Nutrient limits must be finite, non-negative and min <= max");
            }
        }

        private static boolean valid(Double value) {
            return value == null || (Double.isFinite(value) && value >= 0);
        }

        public boolean includes(Double value) {
            if (min == null && max == null) {
                return true;
            }
            return value != null && Double.isFinite(value) && value >= 0
                    && (min == null || value >= min) && (max == null || value <= max);
        }
    }
}
