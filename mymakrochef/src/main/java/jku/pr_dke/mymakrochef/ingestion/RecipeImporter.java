package jku.pr_dke.mymakrochef.ingestion;

import jku.pr_dke.mymakrochef.ingestion.RecipePreparer.Recipe;
import jku.pr_dke.mymakrochef.ingestion.embedding.RecipeEmbedder;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

import java.io.File;
import java.sql.Connection;
import java.sql.Date;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Lädt die aufbereiteten Rezepte aus der JSON-Datei von RecipePreparer in Supabase (Schema rezeptplaner).
 * <ul>
 *   <li>new: nur Rezepte, die es noch nicht gibt. Vorhandene Rezepte bleiben unverändert,
 *       mit allem, was an ihnen hängt (Suchtext, Embedding). Der normale Fall, z. B. zum Aufstocken.</li>
 *   <li>overwrite: ein Rezept, das es schon gibt, wird zuerst gelöscht und dann neu geschrieben,
 *       z. B. nach geänderten Regeln in RecipePreparer. Suchtext und Embedding müssen danach neu entstehen.</li>
 * </ul>
 * Beide Modi dürfen beliebig oft laufen. Alles passiert in einer Transaktion: Geht etwas schief,
 * wird nichts gespeichert. Am Ende wird für alle Rezepte ohne Suchtext der Suchtext geschrieben.
 * Nach dem Speichern erzeugt RecipeEmbedder die fehlenden Embeddings.
 * <p>
 * Programmargumente: {@code new|overwrite <recipes.json>},
 * Umgebungsvariablen: DB_URL, DB_USER, DB_PASSWORD, GEMINI_API_KEY
 */
public class RecipeImporter {

    // Liest recipe_id aus dem JSON in das Feld recipeId usw.
    private static final JsonMapper JSON = JsonMapper.builder()
            .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
            .build();

    // Schon bekannte ids, damit die Datenbank nicht für jeden Namen erneut gefragt wird
    private static final Map<String, Integer> ingredientIds = new HashMap<>();
    private static final Map<String, Integer> tagIds = new HashMap<>();

    // Fasst Name, Beschreibung, Zutaten und Tags pro Rezept zu einem Suchtext zusammen
    // (für Volltextsuche und Embeddings). Nur leere Suchtexte, also neu importierte Rezepte.
    // search_tsv und der Index aktualisieren sich danach von selbst.
    private static final String FILL_SEARCH_TEXT = """
            update rezeptplaner.recipe r
            set search_text = concat_ws(E'\\n',
              r.name || '.',
              nullif(trim(r.description), ''),
              'Ingredients: ' || (
                select string_agg(i.name, ', ' order by ri.position)
                from rezeptplaner.recipe_ingredient ri
                join rezeptplaner.ingredient i on i.ingredient_id = ri.ingredient_id
                where ri.recipe_id = r.recipe_id) || '.',
              'Tags: ' || (
                select string_agg(replace(t.name, '-', ' '), ', ' order by t.name)
                from rezeptplaner.recipe_tag rt
                join rezeptplaner.tag t on t.tag_id = rt.tag_id
                where rt.recipe_id = r.recipe_id
                  and t.name not in ('preparation', 'time-to-make', 'course', 'main-ingredient',
                                     'dietary', 'occasion', 'cuisine', 'low-in-something',
                                     'equipment', 'taste-mood', 'number-of-servings', 'presentation',
                                     'free-of-something', 'high-in-something', 'technique')) || '.'
            )
            where r.search_text is null
            """;

    public static void main(String[] args) throws SQLException, InterruptedException {
        if (args.length != 2) {
            System.err.println("Aufruf: RecipeImporter new|overwrite <recipes.json>");
            System.exit(1);
        }
        boolean overwrite = switch (args[0]) {
            case "new" -> false;
            case "overwrite" -> true;
            default -> {
                System.err.println("Unbekannter Modus '" + args[0] + "'. Erlaubt sind: new oder overwrite");
                System.exit(1);
                yield false;
            }
        };
        List<Recipe> recipes = JSON.readValue(new File(args[1]), new TypeReference<List<Recipe>>() {});
        System.out.println(recipes.size() + " Rezepte aus der JSON-Datei gelesen");

        int imported = 0;
        int skipped = 0;
        try (Connection connection = DriverManager.getConnection(
                requireEnv("DB_URL"), requireEnv("DB_USER"), requireEnv("DB_PASSWORD"))) {
            connection.setAutoCommit(false);
            try {
                // Bei overwrite wird nichts übersprungen, deshalb eine leere Menge
                Set<Long> existing = overwrite ? Set.of() : existingRecipeIds(connection);
                for (int i = 0; i < recipes.size(); i++) {
                    Recipe recipe = recipes.get(i);
                    if (existing.contains(recipe.recipeId())) {
                        skipped++;
                        continue;
                    }
                    importRecipe(connection, recipe);
                    imported++;
                    if ((i + 1) % 100 == 0) {
                        System.out.println((i + 1) + " von " + recipes.size() + " Rezepten bearbeitet");
                    }
                }
                try (Statement statement = connection.createStatement()) {
                    int filled = statement.executeUpdate(FILL_SEARCH_TEXT);
                    System.out.println(filled + " Suchtexte geschrieben");
                }
                connection.commit();
            } catch (SQLException e) {
                connection.rollback();
                throw e;
            }

            // Embeddings erst nach dem commit: Die Rezepte sind dann sicher gespeichert,
            // auch wenn Gemini nicht erreichbar ist. Dann einfach RecipeEmbedder allein starten.
            connection.setAutoCommit(true);
            RecipeEmbedder.fillMissingEmbeddings(connection, requireEnv("GEMINI_API_KEY"));
        }
        System.out.println(imported + " Rezepte gespeichert, " + skipped + " schon vorhanden und übersprungen");
    }

    /** Die recipe_ids, die schon in der Datenbank stehen. */
    private static Set<Long> existingRecipeIds(Connection connection) throws SQLException {
        Set<Long> ids = new HashSet<>();
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("select recipe_id from rezeptplaner.recipe")) {
            while (result.next()) {
                ids.add(result.getLong(1));
            }
        }
        return ids;
    }

    /** Schreibt ein Rezept mit Schritten, Zutaten und Tags in die Datenbank. */
    private static void importRecipe(Connection connection, Recipe recipe) throws SQLException {
        long id = recipe.recipeId();

        // Vorhandenes Rezept löschen, Schritte und Verbindungen verschwinden per on delete cascade mit
        try (PreparedStatement delete = connection.prepareStatement(
                "delete from rezeptplaner.recipe where recipe_id = ?")) {
            delete.setLong(1, id);
            delete.executeUpdate();
        }

        try (PreparedStatement insert = connection.prepareStatement("""
                insert into rezeptplaner.recipe (recipe_id, name, description, minutes, servings, serving_size,
                    calories, fat_g, saturated_fat_g, carbohydrates_g, protein_g, sodium_mg, sugar_g,
                    source, contributor_id, submitted)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            insert.setLong(1, id);
            insert.setString(2, recipe.name());
            insert.setString(3, recipe.description());
            insert.setInt(4, recipe.minutes());
            insert.setInt(5, recipe.servings());
            insert.setString(6, recipe.servingSize());
            insert.setDouble(7, recipe.calories());
            insert.setDouble(8, recipe.fatG());
            insert.setDouble(9, recipe.saturatedFatG());
            insert.setDouble(10, recipe.carbohydratesG());
            insert.setDouble(11, recipe.proteinG());
            insert.setDouble(12, recipe.sodiumMg());
            insert.setDouble(13, recipe.sugarG());
            insert.setString(14, recipe.source());
            insert.setLong(15, recipe.contributorId());
            insert.setDate(16, Date.valueOf(recipe.submitted()));
            insert.executeUpdate();
        }

        try (PreparedStatement insert = connection.prepareStatement(
                "insert into rezeptplaner.recipe_step (recipe_id, step_no, instruction) values (?, ?, ?)")) {
            for (int i = 0; i < recipe.steps().size(); i++) {
                insert.setLong(1, id);
                insert.setInt(2, i + 1);
                insert.setString(3, recipe.steps().get(i));
                insert.addBatch();
            }
            // Alle gesammelten Schritte gehen gemeinsam an die Datenbank statt einzeln
            insert.executeBatch();
        }

        // Zutatenname und Originalzeile mit Menge gehören über die Position zusammen
        try (PreparedStatement insert = connection.prepareStatement(
                "insert into rezeptplaner.recipe_ingredient (recipe_id, position, ingredient_id, raw_text) values (?, ?, ?, ?)")) {
            for (int i = 0; i < recipe.ingredients().size(); i++) {
                insert.setLong(1, id);
                insert.setInt(2, i + 1);
                insert.setInt(3, findOrCreate(connection, "ingredient", recipe.ingredients().get(i), ingredientIds));
                insert.setString(4, recipe.ingredientsRaw().get(i));
                insert.addBatch();
            }
            insert.executeBatch();
        }

        // on conflict do nothing: falls ein Tag im Rezept doppelt vorkommt
        try (PreparedStatement insert = connection.prepareStatement(
                "insert into rezeptplaner.recipe_tag (recipe_id, tag_id) values (?, ?) on conflict do nothing")) {
            for (String tag : recipe.tags()) {
                insert.setLong(1, id);
                insert.setInt(2, findOrCreate(connection, "tag", tag, tagIds));
                insert.addBatch();
            }
            insert.executeBatch();
        }
    }

    /**
     * Legt einen Namen in ingredient oder tag an, falls es ihn noch nicht gibt, und liefert seine id.
     * {@code table} kommt nur aus diesem Code ("ingredient" oder "tag"), nie von außen,
     * deshalb darf er direkt ins SQL.
     * <p>
     * Schon bekannte Namen stehen in {@code knownIds}, dann wird die Datenbank gar nicht erst gefragt.
     */
    private static int findOrCreate(Connection connection, String table, String name,
                                    Map<String, Integer> knownIds) throws SQLException {
        Integer known = knownIds.get(name);
        if (known != null) {
            return known;
        }
        try (PreparedStatement insert = connection.prepareStatement(
                "insert into rezeptplaner." + table + " (name) values (?) on conflict (name) do nothing")) {
            insert.setString(1, name);
            insert.executeUpdate();
        }
        try (PreparedStatement select = connection.prepareStatement(
                "select " + table + "_id from rezeptplaner." + table + " where name = ?")) {
            select.setString(1, name);
            try (ResultSet result = select.executeQuery()) {
                result.next();
                int id = result.getInt(1);
                knownIds.put(name, id);
                return id;
            }
        }
    }

    private static String requireEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Umgebungsvariable " + name + " fehlt");
        }
        return value;
    }
}