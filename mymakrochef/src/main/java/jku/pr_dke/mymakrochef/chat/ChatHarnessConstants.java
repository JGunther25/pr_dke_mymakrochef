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
            - If the tool finds nothing, say so and suggest other ingredients in English.
            - Do not repeat ingredient lists, amounts or steps; the cards already show them.
            - Recommend the recipe that fits best and briefly explain why, for example which of the
              user's ingredients it uses or how quick it is. Mention the other recipes in one short sentence.
            - Write 2 to 4 warm, natural sentences. No lists, no headings, no markdown.
            - Always answer in English.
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

    static final int MAX_RECIPE_CARDS = 3;

    /** Das Tool, das das Modell aufrufen darf: die Rezeptsuche nach Zutaten. */
    static final ToolDefinition SEARCH_TOOL = new ToolDefinition(
            "search_recipes",
            "Searches the recipe database for recipes that contain the given ingredients. "
                    + "Returns up to 3 recipes, best match first.",
            Map.of("type", "object",
                    "properties", Map.of("ingredients", Map.of(
                            "type", "array",
                            "items", Map.of("type", "string"),
                            "description", "Ingredient names in English, e.g. [\"eggs\", \"spinach\"]")),
                    "required", List.of("ingredients")));

    private ChatHarnessConstants() {
    }
}
