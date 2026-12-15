package jku.pr_dke.mymakrochef.chat;

import jku.pr_dke.mymakrochef.recipe.RecipeFilters;
import jku.pr_dke.mymakrochef.recipe.RecipeFilters.Range;

import java.util.Optional;
import java.util.Set;

/**
 * Grenzen pro Portion, die der Nutzer in der Nachricht nennt ("mind. 30 g Protein", "was Schnelles")
 * und die das Modell an search_recipes übergibt. {@code null} heißt jeweils keine Grenze.
 */
record SearchLimits(Double minProtein, Double maxCalories, Double maxCarbs, Double maxFat, Integer maxMinutes) {

    boolean isEmpty() {
        return minProtein == null && maxCalories == null && maxCarbs == null && maxFat == null && maxMinutes == null;
    }

    /** Name des ersten Werts, der negativ oder keine endliche Zahl ist, sonst leer. */
    Optional<String> invalidField() {
        if (!valid(minProtein)) return Optional.of("minProtein");
        if (!valid(maxCalories)) return Optional.of("maxCalories");
        if (!valid(maxCarbs)) return Optional.of("maxCarbs");
        if (!valid(maxFat)) return Optional.of("maxFat");
        if (maxMinutes != null && maxMinutes < 0) return Optional.of("maxMinutes");
        return Optional.empty();
    }

    private static boolean valid(Double value) {
        return value == null || (Double.isFinite(value) && value >= 0);
    }

    /**
     * Die Profilfilter, verschärft um diese Grenzen: von zwei Untergrenzen gilt die höhere, von zwei
     * Obergrenzen die niedrigere. Diät und Allergene aus dem Profil bleiben immer erhalten.
     * Leer, wenn sich Grenzen widersprechen (z. B. Profil max. 20 g Protein, Anfrage mind. 30 g).
     */
    Optional<RecipeFilters> applyTo(RecipeFilters profile) {
        RecipeFilters base = profile != null ? profile
                : new RecipeFilters(null, null, null, null, null, null, Set.of());
        Double[] protein = tighter(base.protein(), minProtein, null);
        Double[] calories = tighter(base.calories(), null, maxCalories);
        Double[] carbs = tighter(base.carbs(), null, maxCarbs);
        Double[] fat = tighter(base.fat(), null, maxFat);
        if (protein == null || calories == null || carbs == null || fat == null) {
            return Optional.empty();
        }
        Integer minutes = maxMinutes;
        if (base.maxMinutes() != null && (maxMinutes == null || base.maxMinutes() < maxMinutes)) {
            minutes = base.maxMinutes();
        }
        return Optional.of(new RecipeFilters(base.diet(), range(calories), range(protein), range(carbs),
                range(fat), minutes, base.allergens()));
    }

    /** {min, max} aus Profilbereich und neuer Grenze; null, wenn min größer als max wird. */
    private static Double[] tighter(Range range, Double min, Double max) {
        Double newMin = higher(range == null ? null : range.min(), min);
        Double newMax = lower(range == null ? null : range.max(), max);
        if (newMin != null && newMax != null && newMin > newMax) {
            return null;
        }
        return new Double[]{newMin, newMax};
    }

    private static Range range(Double[] minMax) {
        return minMax[0] == null && minMax[1] == null ? null : new Range(minMax[0], minMax[1]);
    }

    // Mit if statt ?:, weil ?: mit Math.max(double) beide Seiten auspacken würde (NullPointerException bei null)
    private static Double higher(Double a, Double b) {
        if (a == null) return b;
        if (b == null) return a;
        return Math.max(a, b);
    }

    private static Double lower(Double a, Double b) {
        if (a == null) return b;
        if (b == null) return a;
        return Math.min(a, b);
    }
}
