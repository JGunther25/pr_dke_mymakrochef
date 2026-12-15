package jku.pr_dke.mymakrochef.mealplan;

import jku.pr_dke.mymakrochef.nutrition.Nutrition;
import jku.pr_dke.mymakrochef.nutrition.NutritionService;
import jku.pr_dke.mymakrochef.recipe.Recipe;
import jku.pr_dke.mymakrochef.recipe.RecipeRelevance;
import jku.pr_dke.mymakrochef.recipe.Tag;
import jku.pr_dke.mymakrochef.retrieval.RetrievalService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.random.RandomGenerator;
import java.util.stream.Collectors;

/**
 * Erstellt einen Essensplan für 1 bis 7 Tage aus den Rezepten, die die Profilfilter erlauben.
 * <p>
 * Jeder Tag startet beim vollen Tagesziel der geplanten Mahlzeiten: Jede Mahlzeit bekommt ihren
 * {@link MealSlot#share()} am Tagesziel, auch wenn nicht alle Mahlzeiten geplant werden (nur Abendessen = 30 %
 * des Tagesziels, nicht das ganze). Pro Mahlzeit wird das Rezept gewählt, das dem Ziel der Mahlzeit am nächsten kommt; was übrig
 * bleibt (oder fehlt), wandert in die nächsten Mahlzeiten des Tages. Damit "noch ein Plan" einen anderen Plan
 * ergibt, wird zufällig unter den {@link #PICK_FROM} besten Kandidaten gewählt.
 * <p>
 * Rezepte wiederholen sich im Plan nicht, solange es genug Kandidaten gibt; sonst frühestens nach 2 Tagen.
 */
@Service
public class MealPlanService {

    public static final int MAX_DAYS = 7;

    /** Unter so vielen der besten Kandidaten wird zufällig gewählt. */
    static final int PICK_FROM = 3;

    /** Anteil der bevorzugten Zutaten am Score, wenn es welche gibt; der Rest ist die Nähe zum Ziel. */
    static final double PREFERENCE_WEIGHT = 0.2;

    /** Ist das Ziel einer Mahlzeit aufgebraucht, wird mit diesem Anteil ihres normalen Ziels weitergeplant. */
    static final double MIN_TARGET_SHARE = 0.1;

    /** Ein Wiederholung ist frühestens so viele Tage nach dem letzten Einsatz erlaubt. */
    static final int REPEAT_GAP_DAYS = 2;

    private final RetrievalService retrievalService;
    private final NutritionService nutritionService;
    private final RandomGenerator random;

    @Autowired
    public MealPlanService(RetrievalService retrievalService, NutritionService nutritionService) {
        this(retrievalService, nutritionService, new Random());
    }

    /** Mit festem Zufallsgenerator, damit Tests reproduzierbar sind. */
    MealPlanService(RetrievalService retrievalService, NutritionService nutritionService, RandomGenerator random) {
        this.retrievalService = retrievalService;
        this.nutritionService = nutritionService;
        this.random = random;
    }

    public MealPlan plan(MealPlanRequest request) {
        List<Recipe> allowed = retrievalService.allowedRecipes(request.filters());
        Nutrition goals = scale(request.goals(), shareOfDay(request.meals()));
        if (allowed.isEmpty()) {
            return new MealPlan(List.of(), goals, 0, Set.of());
        }

        Set<MealSlot> slotsWithoutTag = EnumSet.noneOf(MealSlot.class);
        Map<MealSlot, List<Recipe>> candidates = new HashMap<>();
        for (MealSlot slot : request.meals()) {
            List<Recipe> matching = allowed.stream().filter(recipe -> fits(recipe, slot)).toList();
            if (matching.isEmpty()) {
                // Kein erkennbares Rezept, z. B. weil die Filter alle Frühstücke ausschließen: dann alle,
                // die für diese Mahlzeit nicht ausdrücklich unpassend sind (keine Soße, kein Kuchen zum Abendessen)
                slotsWithoutTag.add(slot);
                matching = allowed.stream().filter(recipe -> !excluded(tagNames(recipe), slot)).toList();
            }
            if (matching.isEmpty()) {
                matching = allowed;
            }
            candidates.put(slot, matching);
        }

        Map<Long, Integer> lastUsedDay = new HashMap<>();
        int repeated = 0;
        List<PlannedDay> days = new ArrayList<>();
        for (int day = 0; day < request.days(); day++) {
            Nutrition remaining = goals;
            List<PlannedMeal> meals = new ArrayList<>();
            for (int i = 0; i < request.meals().size(); i++) {
                MealSlot slot = request.meals().get(i);
                Nutrition target = target(remaining, goals, request.meals(), i);
                PlannedMeal meal = pick(slot, candidates.get(slot), target, request.preferences(), lastUsedDay, day);
                if (meal.repeated()) {
                    repeated++;
                }
                lastUsedDay.put(meal.recipe().getId(), day);
                meals.add(meal);
                remaining = nutritionService.remaining(remaining, nutritionOf(meal.recipe()));
            }
            Nutrition total = meals.stream().map(meal -> nutritionOf(meal.recipe()))
                    .reduce(new Nutrition(0.0, 0.0, 0.0, 0.0), MealPlanService::add);
            total = new Nutrition(round(total.calories()), round(total.protein()), round(total.carbs()),
                    round(total.fat()));
            days.add(new PlannedDay(request.startDate().plusDays(day), meals, total,
                    nutritionService.remaining(goals, total)));
        }
        return new MealPlan(days, goals, repeated, slotsWithoutTag);
    }

    /**
     * Ziel der Mahlzeit {@code index}: der Rest des Tages, verteilt auf diese und die folgenden Mahlzeiten.
     * Ist der Rest aufgebraucht, gilt ein kleines Mindestziel, damit trotzdem leichte Rezepte gewinnen.
     */
    static Nutrition target(Nutrition remaining, Nutrition goals, List<MealSlot> meals, int index) {
        double totalShare = meals.stream().mapToDouble(MealSlot::share).sum();
        double restShare = meals.subList(index, meals.size()).stream().mapToDouble(MealSlot::share).sum();
        double share = meals.get(index).share();
        return new Nutrition(
                target(remaining.calories(), goals.calories(), share / restShare, share / totalShare),
                target(remaining.protein(), goals.protein(), share / restShare, share / totalShare),
                target(remaining.carbs(), goals.carbs(), share / restShare, share / totalShare),
                target(remaining.fat(), goals.fat(), share / restShare, share / totalShare));
    }

    private static Double target(Double remaining, Double goal, double ofRest, double ofGoal) {
        if (remaining == null || goal == null) {
            return null;
        }
        return Math.max(remaining * ofRest, goal * ofGoal * MIN_TARGET_SHARE);
    }

    private PlannedMeal pick(MealSlot slot, List<Recipe> candidates, Nutrition target, Set<String> preferences,
                             Map<Long, Integer> lastUsedDay, int day) {
        List<Recipe> fresh = candidates.stream().filter(r -> !lastUsedDay.containsKey(r.getId())).toList();
        boolean repeated = fresh.isEmpty();
        List<Recipe> pool = fresh;
        if (repeated) {
            pool = candidates.stream().filter(r -> day - lastUsedDay.get(r.getId()) >= REPEAT_GAP_DAYS).toList();
        }
        if (pool.isEmpty()) {
            pool = candidates;
        }

        record Scored(Recipe recipe, double fit, double score) {}
        List<Scored> best = pool.stream()
                .map(recipe -> {
                    double fit = closeness(recipe, target);
                    return new Scored(recipe, fit, score(recipe, fit, preferences));
                })
                .sorted(Comparator.comparingDouble(Scored::score).reversed()
                        .thenComparing(scored -> scored.recipe().getId()))
                .limit(PICK_FROM)
                .toList();
        Scored chosen = best.get(random.nextInt(best.size()));
        return new PlannedMeal(slot, chosen.recipe(), chosen.fit(), repeated);
    }

    private static double score(Recipe recipe, double fit, Set<String> preferences) {
        if (preferences == null || preferences.isEmpty()) {
            return fit;
        }
        double preference = (double) RecipeRelevance.matchedTerms(recipe, preferences) / preferences.size();
        return (1 - PREFERENCE_WEIGHT) * fit + PREFERENCE_WEIGHT * preference;
    }

    /**
     * Wie nah ein Rezept am Ziel liegt: pro Wert mit Ziel 1 minus die relative Abweichung (mindestens 0),
     * gemittelt. Anders als das Budget im Reranker wird auch Unterschreiten bestraft, sonst gewinnt der
     * kleinste Salat und der Tag bleibt weit unter dem Ziel. Fehlende Rezeptwerte ergeben 0.
     */
    static double closeness(Recipe recipe, Nutrition target) {
        List<Double> fits = new ArrayList<>();
        addCloseness(target.calories(), recipe.getCalories(), fits);
        addCloseness(target.protein(), recipe.getProtein(), fits);
        addCloseness(target.carbs(), recipe.getCarbs(), fits);
        addCloseness(target.fat(), recipe.getFat(), fits);
        return fits.isEmpty() ? 0 : fits.stream().mapToDouble(Double::doubleValue).average().orElse(0);
    }

    private static void addCloseness(Double target, Double value, List<Double> fits) {
        if (target == null) {
            return;
        }
        if (value == null || target <= 0) {
            fits.add(0.0);
            return;
        }
        fits.add(1 - Math.min(1, Math.abs(value - target) / target));
    }

    /**
     * Ob ein Rezept als diese Mahlzeit erkannt wird: passender Tag oder passendes Wort im Namen,
     * und kein ausschließender Tag (siehe {@link MealSlot}).
     */
    static boolean fits(Recipe recipe, MealSlot slot) {
        Set<String> tags = tagNames(recipe);
        if (excluded(tags, slot)) {
            return false;
        }
        return slot.tags().stream().anyMatch(tags::contains)
                || slot.nameWords().stream().anyMatch(word -> RecipeRelevance.matches(recipe.getName(), word));
    }

    private static boolean excluded(Set<String> tags, MealSlot slot) {
        return MealSlot.NEVER_A_MEAL.stream().anyMatch(tags::contains)
                || slot.excludedTags().stream().anyMatch(tags::contains);
    }

    private static Set<String> tagNames(Recipe recipe) {
        return recipe.getTags().stream()
                .map(Tag::getName)
                .filter(name -> name != null)
                .map(name -> name.strip().toLowerCase(Locale.ROOT))
                .collect(Collectors.toSet());
    }

    /** Nährwerte einer Portion; fehlende Werte zählen als 0. */
    static Nutrition nutritionOf(Recipe recipe) {
        return new Nutrition(orZero(recipe.getCalories()), orZero(recipe.getProtein()),
                orZero(recipe.getCarbs()), orZero(recipe.getFat()));
    }

    /** Summe der Anteile der Mahlzeiten am Tagesziel; 1.0, wenn alle Mahlzeiten geplant werden. */
    public static double shareOfDay(List<MealSlot> meals) {
        return meals.stream().mapToDouble(MealSlot::share).sum();
    }

    /** Die Ziele mal {@code factor}, gerundet; fehlende Ziele bleiben {@code null}. */
    static Nutrition scale(Nutrition goals, double factor) {
        return new Nutrition(scale(goals.calories(), factor), scale(goals.protein(), factor),
                scale(goals.carbs(), factor), scale(goals.fat(), factor));
    }

    private static Double scale(Double value, double factor) {
        return value == null ? null : round(value * factor);
    }

    private static Nutrition add(Nutrition a, Nutrition b) {
        return new Nutrition(a.calories() + b.calories(), a.protein() + b.protein(),
                a.carbs() + b.carbs(), a.fat() + b.fat());
    }

    private static double round(double value) {
        return Math.round(value * 10) / 10.0;
    }

    private static double orZero(Double value) {
        return value == null ? 0 : value;
    }
}
