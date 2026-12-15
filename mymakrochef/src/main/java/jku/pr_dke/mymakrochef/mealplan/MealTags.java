package jku.pr_dke.mymakrochef.mealplan;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/** Tag-Gruppen aus rezeptplaner.tag, die {@link MealSlot} für mehrere Mahlzeiten ausschließt. */
final class MealTags {

    /** Süßes, das keine Hauptmahlzeit ist. */
    static final Set<String> SWEETS = Set.of("desserts", "cakes", "cupcakes", "cheesecake",
            "cookies-and-brownies", "bar-cookies", "drop-cookies", "hand-formed-cookies", "rolled-cookies",
            "brownies", "candy", "fudge", "frozen-desserts", "puddings-and-mousses", "cobblers-and-crisps");

    /** Getränke: passen zu Frühstück oder Snack, nicht zu Mittag- oder Abendessen. */
    static final Set<String> DRINKS = Set.of("beverages", "smoothies", "shakes");

    private MealTags() {
    }

    @SafeVarargs
    static Set<String> union(Set<String>... sets) {
        return Arrays.stream(sets).flatMap(Set::stream).collect(Collectors.toUnmodifiableSet());
    }
}
