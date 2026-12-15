package jku.pr_dke.mymakrochef.chat;

import jku.pr_dke.mymakrochef.ai.ToolDefinition;
import jku.pr_dke.mymakrochef.mealplan.MealSlot;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

final class ChatHarnessConstants {

    // Die Rezeptkarten mit Zutaten und Nährwerten zeigt das Frontend selbst an,
    // die KI soll deshalb nur kurz empfehlen und begründen, nicht alles wiederholen.
    static final String SYSTEM_PROMPT = """
            You are a friendly cooking assistant in the app "my makro chef".
            You get the user's message and the ingredients they have at home.
            Use the tool search_recipes to find recipes in our database (English ingredient names).
            The app shows the recipes the tool returned as cards below your answer.

            Rules:
            - Only talk about recipes the tool returned. Never invent recipes, ingredients or amounts.
            - Earlier messages of this chat come before the current message. If the user refers to an earlier
              recipe ("it", "this recipe", "the curry"), use the recipe from "Shown recipes" with its id: call
              calculate_nutrition with that id directly, do not search again. Search again only for new recipes.
            - Search with 1 to 3 main ingredients. A recipe must contain most of the searched ingredients.
            - The search always applies the user's diet and allergies from the profile. Never ignore them
              and never suggest recipes or ingredients that break them.
            - If search_recipes returns status NO_MATCH, no recipe is shown. Reason NOT_RELEVANT: no recipe
              contains the ingredients, suggest fewer or other ingredients in English. Reason FILTERS_EXCLUDED_ALL:
              there are recipes, but the user's diet, allergies or the limits you passed exclude all of them; say
              which and suggest relaxing a limit.
            - Do not repeat ingredient lists, amounts or steps; the cards already show them.
            - If the user asks for one recipe, pass count 1 to search_recipes. "a", "an", "one" or a singular noun
              mean one: "a recipe", "a meal", "find a meal", "a dish", "one idea", "something to cook", "what should
              I eat". For other numbers pass that number ("two dishes" = 2). Only plural words without a number
              ("recipes", "ideas", "some meals") leave count out. The app shows exactly the recipes of your last
              search, so only talk about those.
            - If the user names limits per portion, pass them to search_recipes: "at least 30 g protein" =
              minProtein 30, "under 500 kcal" = maxCalories 500, "low carb under 20 g" = maxCarbs 20, "less than
              15 g fat" = maxFat 15, "in 20 minutes" = maxMinutes 20, "quick" or "something fast" = maxMinutes 30.
              Recipes outside the limits are never returned. Never add limits the user did not ask for.
            - Recommend the recipe that fits best and briefly explain why, for example which of the
              user's ingredients it uses or how quick it is. If the search returned more than one recipe,
              mention the others in one short sentence.
            - Write 2 to 4 warm, natural sentences. No lists, no headings, no markdown.
            - Always answer in English.
            - Never calculate or estimate nutritional values or amounts yourself. Only use numbers from the tools.
            - Nutritional values from search_recipes are for one portion. Always give nutrition for one portion.
            - If the user asks for nutritional values or a number of portions, call search_recipes first and then
              calculate_nutrition. Only then you may name the calculated values and scaled amounts.
            - If the user asks how many calories or macros are left today, call calculate_remaining_nutrition with the
              values of everything they ate. Never guess these values; ask for them if the user did not give them.
              A negative result means the user is above the goal.
            - If the user wants recipes that fit what is left of their daily goals, call
              calculate_remaining_nutrition first and then search_recipes; the search then ranks by the remaining
              budget automatically. Each recipe has a score (0 to 1) and a reason; use the reason to explain your choice.
            - If the user asks for a meal plan (for a day, tomorrow, the week or up to 7 days), call create_meal_plan
              once. Do not call search_recipes for the plan. Pass days as the user asked ("a week" = 7, "10 days" = 10),
              start ("tomorrow" unless the user says today) and meals only if the user names them. Plans only have
              breakfast, lunch and dinner: if the user asks for snacks, plan without them and say so in one short sentence. At most 7 days are
              planned: if the result has a note and requestedDays, tell the user in one short sentence that the plan
              covers 7 days because that is the maximum. Each meal gets its share of the daily goals (breakfast 30 %,
              lunch 40 %, dinner 30 %); goals and leftOver in the result are only for the planned meals
              (shareOfDailyGoals), so with dinner only the goal is 30 % of the day, not the whole day. Every planned day starts at 0: what the user already ate today does not count. If the user
              wants what is left of today instead, use calculate_remaining_nutrition and search_recipes.
            - The app shows the whole plan with all recipes. For one day, name each meal in one short sentence; for
              several days, summarise the plan in 2 to 4 sentences (e.g. how close the days are to the goals) without
              listing every meal. Use only the numbers from the tool. If repeatedMeals is above 0 or
              mealsWithoutMatchingTag is not empty, mention it briefly. If the user asks for another plan, call
              create_meal_plan again; it picks different recipes.
            - Never give medical advice (diagnosis, symptoms, medication, insulin, treating or curing diseases)
              and do not call the tool for it. Politely say that you cannot help with medical questions,
              recommend a doctor or dietitian and offer help with recipes instead.
              Allergies, intolerances and diets like vegan or low carb are not medical questions.""";

    static final String MEDICAL_REPLY = "I can't give medical advice. Please ask a doctor or a dietitian. "
            + "I'm happy to help you find recipes with the ingredients you have.";

    static final String MEDICAL_ERROR = "Medizinische Frage abgelehnt";

    static final Pattern MEDICAL_WORDS = Pattern.compile(
            "\\b(diabetes|diabetic|insulin|medication|medicine|pills?|symptoms?|diagnos\\w*|cure|doctor"
                    + "|blood pressure|cholesterol|cancer|pregnan\\w*|disease|illness|treatment)\\b",
            Pattern.CASE_INSENSITIVE);

    static final String AI_UNAVAILABLE_REPLY =
            "The AI is not available right now. These recipes from the database match your request:";

    static final String LIMIT_REPLY =
            "I couldn't finish my answer in time. These recipes from the database match your request:";

    static final String AI_UNAVAILABLE_REPLY_NO_RECIPES =
            "The AI is not available right now. Please try again later.";

    static final String LIMIT_REPLY_NO_RECIPES =
            "I couldn't finish my answer in time. Please try again.";

    /** Schema einer optionalen Grenze pro Portion für search_recipes. */
    private static Map<String, Object> limit(String type, String description) {
        return Map.of("type", type, "minimum", 0, "description", description);
    }

    /** Das Tool, das das Modell aufrufen darf: die Rezeptsuche nach Zutaten. */
    static final ToolDefinition SEARCH_TOOL = new ToolDefinition(
            "search_recipes",
            "Searches the recipe database for recipes that contain the given ingredients. "
                    + "The user's diet and allergies are applied automatically. "
                    + "Recipes are ranked by search terms, ingredients at home and, after "
                    + "calculate_remaining_nutrition, by the remaining daily budget. "
                    + "Optional limits per portion (minProtein, maxCalories, maxCarbs, maxFat, maxMinutes) "
                    + "exclude every recipe outside them. "
                    + "Returns up to count recipes (default 3, at most 5), best match first, each with score "
                    + "and reason, or a NO_MATCH status with a reason.",
            Map.of("type", "object",
                    "properties", Map.of(
                            "ingredients", Map.of(
                                    "type", "array",
                                    "items", Map.of("type", "string"),
                                    "description", "Ingredient names in English, e.g. [\"eggs\", \"spinach\"]"),
                            "count", Map.of(
                                    "type", "integer",
                                    "minimum", 1,
                                    "maximum", 5,
                                    "description", "How many recipes the user asked for, e.g. 1 for "
                                            + "\"give me a recipe\" or \"find a meal\". Omit it only for plural "
                                            + "requests without a number."),
                            "minProtein", limit("number", "Minimum protein in g per portion, e.g. 30 for "
                                    + "\"at least 30 g protein\". Only if the user asked for it."),
                            "maxCalories", limit("number", "Maximum kcal per portion. Only if the user asked for it."),
                            "maxCarbs", limit("number", "Maximum carbs in g per portion. Only if the user asked for it."),
                            "maxFat", limit("number", "Maximum fat in g per portion. Only if the user asked for it."),
                            "maxMinutes", limit("integer", "Maximum total time in minutes, 30 for \"quick\". "
                                    + "Only if the user asked for it.")),
                    "required", List.of("ingredients")));

    static final List<MealSlot> DEFAULT_MEALS = List.of(MealSlot.BREAKFAST, MealSlot.LUNCH, MealSlot.DINNER);

    static final ToolDefinition MEAL_PLAN_TOOL = new ToolDefinition(
            "create_meal_plan",
            "Creates a meal plan for up to 7 days from the recipe database. Every day starts from the full daily "
                    + "goals (nothing eaten yet); each meal gets its share of them, so goals and leftOver only cover "
                    + "the planned meals; the goals, diet and allergies are known and applied automatically. "
                    + "Returns per day the date, weekday, the recipe of each meal with its nutrition, the day's total "
                    + "and leftOver (goal minus total, negative means above the goal). Calling it again gives "
                    + "a different plan.",
            Map.of("type", "object",
                    "properties", Map.of(
                            "start", Map.of("type", "string", "enum", List.of("today", "tomorrow"),
                                    "description", "First day of the plan. Default tomorrow."),
                            "days", Map.of("type", "integer", "minimum", 1,
                                    "description", "Number of days the user asked for, e.g. 7 for a week. "
                                            + "More than 7 gives a 7-day plan. Default 1."),
                            "meals", Map.of("type", "array",
                                    "items", Map.of("type", "string",
                                            "enum", List.of("breakfast", "lunch", "dinner")),
                                    "description", "Meals per day, only if the user names them. "
                                            + "Default breakfast, lunch and dinner."),
                            "ingredients", Map.of("type", "array", "items", Map.of("type", "string"),
                                    "description", "Ingredients the user wants in the plan, in English. "
                                            + "Optional; without them the ingredients at home are preferred."))));

    static final ToolDefinition NUTRITION_TOOL = new ToolDefinition(
            "calculate_nutrition",
            "Returns calories and macros for one portion and scales the ingredients. "
                    + "Only works for recipes returned by search_recipes.",
            Map.of("type", "object",
                    "properties", Map.of(
                            "recipeId", Map.of("type", "integer", "description", "Recipe id from search_recipes"),
                            "portions", Map.of("type", "integer", "description",
                                    "Number of portions to cook, only if the user mentions it. Default 1.")),
                    "required", List.of("recipeId")));

    static final ToolDefinition REMAINING_TOOL = new ToolDefinition(
            "calculate_remaining_nutrition",
            "Subtracts what the user has eaten today from their daily goals and returns what is left. "
                    + "The daily goals are already known. Negative values are above the goal, null means no goal is set.",
            Map.of("type", "object",
                    "properties", Map.of("eaten", Map.of(
                            "type", "array",
                            "description", "One entry per eaten portion, do not add them up. "
                                    + "Omit values the user did not mention.",
                            "items", Map.of("type", "object",
                                    "properties", Map.of(
                                            "calories", Map.of("type", "number", "description", "kcal"),
                                            "protein", Map.of("type", "number", "description", "g"),
                                            "carbs", Map.of("type", "number", "description", "g"),
                                            "fat", Map.of("type", "number", "description", "g"))))),
                    "required", List.of("eaten")));

    /** Alle Tools, die das Modell aufrufen darf. */
    static final List<ToolDefinition> TOOLS = List.of(SEARCH_TOOL, NUTRITION_TOOL, REMAINING_TOOL, MEAL_PLAN_TOOL);

    private ChatHarnessConstants() {
    }
}
