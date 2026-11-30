package jku.pr_dke.mymakrochef.ingestion.allergen;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

/**
 * Schreibt alle Zutaten, deren Allergene noch nicht geprüft sind (allergens_checked_at is null),
 * in CSV-Dateien mit ";" als Trennzeichen. Diese Dateien werden von Hand an mehrere LLMs gegeben.
 * <p>
 * Pro Datei höchstens PART_SIZE Zutaten, weil Chat-Fenster lange Antworten kürzen oder Zeilen auslassen.
 * Das Programm liest nur, es ändert nichts in der Datenbank.
 * <p>
 * Programmargument: {@code <Ausgabeordner>}, Umgebungsvariablen: DB_URL, DB_USER, DB_PASSWORD
 */
public class AllergenExporter {

    private static final int PART_SIZE = 300;

    /** Eine Zutat, so wie sie in die Datei geschrieben wird. */
    private record Ingredient(int id, String name) {}

    public static void main(String[] args) throws SQLException, IOException {
        if (args.length != 1) {
            System.err.println("Aufruf: AllergenExporter <Ausgabeordner>");
            System.exit(1);
        }
        Path outputDir = Path.of(args[0]);

        List<Ingredient> ingredients = loadUncheckedIngredients();
        if (ingredients.isEmpty()) {
            System.out.println("Keine ungeprüften Zutaten, nichts exportiert");
            return;
        }

        // Ein ";" im Namen würde die Zeile in eine Spalte zu viel teilen. Vor dem Schreiben prüfen,
        // damit bei einem Fehler keine halbfertigen Dateien entstehen.
        for (Ingredient ingredient : ingredients) {
            if (ingredient.name().contains(";")) {
                throw new IllegalStateException(
                        "Zutat " + ingredient.id() + " enthält ein ';': " + ingredient.name());
            }
        }

        Files.createDirectories(outputDir);
        int partNo = 0;
        for (int start = 0; start < ingredients.size(); start += PART_SIZE) {
            partNo++;
            int end = Math.min(start + PART_SIZE, ingredients.size());
            writePart(outputDir.resolve("ingredients_part" + partNo + ".csv"), ingredients.subList(start, end));
        }
        System.out.println(ingredients.size() + " ungeprüfte Zutaten in " + partNo
                + " Dateien nach " + outputDir + " geschrieben");
    }

    /** Holt alle Zutaten ohne Allergenprüfung, sortiert nach id. */
    private static List<Ingredient> loadUncheckedIngredients() throws SQLException {
        List<Ingredient> ingredients = new ArrayList<>();
        try (Connection connection = DriverManager.getConnection(
                     requireEnv("DB_URL"), requireEnv("DB_USER"), requireEnv("DB_PASSWORD"));
             PreparedStatement select = connection.prepareStatement("""
                     select ingredient_id, name from rezeptplaner.ingredient
                     where allergens_checked_at is null
                     order by ingredient_id
                     """);
             ResultSet result = select.executeQuery()) {
            while (result.next()) {
                ingredients.add(new Ingredient(result.getInt("ingredient_id"), result.getString("name")));
            }
        }
        return ingredients;
    }

    /** Schreibt eine Teildatei: Kopfzeile, dann eine Zeile pro Zutat. Eine vorhandene Datei wird überschrieben. */
    private static void writePart(Path file, List<Ingredient> part) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add("ingredient_id;name");
        for (Ingredient ingredient : part) {
            lines.add(ingredient.id() + ";" + ingredient.name());
        }
        Files.write(file, lines, StandardCharsets.UTF_8);
    }

    private static String requireEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Umgebungsvariable " + name + " fehlt");
        }
        return value;
    }
}
