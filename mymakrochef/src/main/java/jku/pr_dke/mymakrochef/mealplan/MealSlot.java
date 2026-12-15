package jku.pr_dke.mymakrochef.mealplan;

import java.util.Locale;
import java.util.Set;

/**
 * Eine Mahlzeit im Tagesplan und woran passende Rezepte erkannt werden.
 * <p>
 * Ein Rezept passt, wenn es einen der {@link #tags()} hat <b>oder</b> eines der {@link #nameWords()} im Namen trägt,
 * und keinen der {@link #excludedTags()} und keinen aus {@link #NEVER_A_MEAL} hat. Die Tags kommen aus Food.com
 * (Tabelle rezeptplaner.tag); die Namenswörter helfen nur bei Rezepten ohne passenden Tag. Namen werden wie bei der
 * Zutatensuche verglichen: ganze Wörter, einfache Plurale ("pancake" = "pancakes").
 *
 * @param share        Anteil am Tagesziel; wird auf die gewählten Mahlzeiten hochgerechnet
 * @param tags         Tags, die das Rezept als diese Mahlzeit ausweisen
 * @param nameWords    Wörter im Rezeptnamen, die das Rezept als diese Mahlzeit ausweisen
 * @param excludedTags Tags, mit denen ein Rezept für diese Mahlzeit nicht in Frage kommt
 */
public enum MealSlot {

    BREAKFAST(0.25,
            Set.of("breakfast", "brunch", "pancakes-and-waffles", "omelets-and-frittatas", "granola-and-porridge",
                    "smoothies", "scones", "muffins", "quiche"),
            Set.of("breakfast", "brunch", "pancake", "waffle", "omelet", "omelette", "frittata", "oatmeal",
                    "porridge", "granola", "french toast", "smoothie"),
            MealTags.SWEETS),

    LUNCH(0.35,
            Set.of("lunch", "sandwiches", "brown-bag", "salads", "soups-stews", "burgers", "pizza"),
            Set.of("sandwich", "wrap", "panini", "soup"),
            MealTags.union(MealTags.SWEETS, MealTags.DRINKS, Set.of("side-dishes"))),

    DINNER(0.30,
            Set.of("main-dish", "one-dish-meal", "casseroles", "stir-fry", "curries", "lasagna", "meatloaf",
                    "pot-pie", "savory-pies", "steaks", "chili", "stews", "gumbo", "macaroni-and-cheese"),
            Set.of("casserole", "curry", "stew", "lasagna"),
            MealTags.union(MealTags.SWEETS, MealTags.DRINKS, Set.of("breakfast", "brunch", "pancakes-and-waffles",
                    "granola-and-porridge", "appetizers"))),

    SNACK(0.10,
            Set.of("snacks", "appetizers", "finger-food", "dips", "smoothies", "shakes"),
            Set.of("snack", "dip"),
            Set.of("main-dish", "one-dish-meal", "casseroles"));

    /**
     * Kein ganzes Gericht, sondern Zutat, Beilage zum Würzen oder Getränk mit Alkohol: passt zu keiner Mahlzeit.
     */
    static final Set<String> NEVER_A_MEAL = Set.of("sauces", "savory-sauces", "sweet-sauces", "condiments-etc",
            "salad-dressings", "marinades-and-rubs", "salsas", "spreads", "jams-and-preserves", "jellies",
            "garnishes", "chutneys", "stocks", "cake-fillings-and-frostings", "fillings-and-frostings-chocolate",
            "cocktails", "punch", "canning");

    private final double share;
    private final Set<String> tags;
    private final Set<String> nameWords;
    private final Set<String> excludedTags;

    MealSlot(double share, Set<String> tags, Set<String> nameWords, Set<String> excludedTags) {
        this.share = share;
        this.tags = tags;
        this.nameWords = nameWords;
        this.excludedTags = excludedTags;
    }

    public double share() {
        return share;
    }

    public Set<String> tags() {
        return tags;
    }

    public Set<String> nameWords() {
        return nameWords;
    }

    public Set<String> excludedTags() {
        return excludedTags;
    }

    /** Der Name, wie ihn das Modell und das Frontend sehen, z. B. "breakfast". */
    public String label() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** Liest einen Namen wie "Breakfast"; {@code null}, wenn es die Mahlzeit nicht gibt. */
    public static MealSlot fromLabel(String label) {
        if (label == null) {
            return null;
        }
        for (MealSlot slot : values()) {
            if (slot.label().equals(label.strip().toLowerCase(Locale.ROOT))) {
                return slot;
            }
        }
        return null;
    }
}
