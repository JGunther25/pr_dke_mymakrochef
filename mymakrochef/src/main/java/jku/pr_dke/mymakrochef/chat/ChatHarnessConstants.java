package jku.pr_dke.mymakrochef.chat;

import jku.pr_dke.mymakrochef.ai.ToolDefinition;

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
            - Search with 1 to 3 main ingredients. A recipe must contain most of the searched ingredients.
            - The search always applies the user's diet and allergies from the profile. Never ignore them
              and never suggest recipes or ingredients that break them.
            - If search_recipes returns status NO_MATCH, no recipe is shown. Reason NOT_RELEVANT: no recipe
              contains the ingredients, suggest fewer or other ingredients in English. Reason FILTERS_EXCLUDED_ALL:
              there are recipes, but the user's diet or allergies exclude all of them; say so.
            - Do not repeat ingredient lists, amounts or steps; the cards already show them.
            - If the user asks for a number of recipes ("a recipe", "one idea", "two dishes"), pass that number as
              count to search_recipes. Without a number, leave count out. The app shows exactly the recipes of
              your last search, so only talk about those.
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

    /** Das Tool, das das Modell aufrufen darf: die Rezeptsuche nach Zutaten. */
    static final ToolDefinition SEARCH_TOOL = new ToolDefinition(
            "search_recipes",
            "Searches the recipe database for recipes that contain the given ingredients. "
                    + "The user's diet and allergies are applied automatically. "
                    + "Recipes are ranked by search terms, ingredients at home and, after "
                    + "calculate_remaining_nutrition, by the remaining daily budget. "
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
                                            + "\"give me a recipe\". Omit it if the user named no number.")),
                    "required", List.of("ingredients")));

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

    private ChatHarnessConstants() {
    }
}
