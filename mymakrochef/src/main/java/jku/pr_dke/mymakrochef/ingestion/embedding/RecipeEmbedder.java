package jku.pr_dke.mymakrochef.ingestion.embedding;

import com.google.genai.Client;
import com.google.genai.types.ContentEmbedding;
import com.google.genai.types.EmbedContentConfig;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Wandelt den search_text jedes Rezepts mit Gemini in ein Embedding (768 Zahlen) um
 * und speichert es in rezeptplaner.recipe.embedding.
 * Nur Rezepte ohne Embedding, darf also beliebig oft laufen. Läuft automatisch am Ende des
 * RecipeImporter mit, kann aber auch allein gestartet werden (z. B. wenn Gemini beim Import nicht erreichbar war).
 * <p>
 * Wichtig: Die Frage des Users muss später mit demselben Modell und derselben Länge umgewandelt werden.
 * <p>
 * Umgebungsvariablen: GEMINI_API_KEY, DB_URL, DB_USER, DB_PASSWORD
 */
public class RecipeEmbedder {

    public static final String MODEL = "gemini-embedding-2";
    public static final int DIMENSIONS = 768;

    // So viele Rezepte gehen mit einer Anfrage an Gemini
    private static final int BATCH_SIZE = 50;

    public static void main(String[] args) throws SQLException, InterruptedException {
        try (Connection connection = DriverManager.getConnection(
                requireEnv("DB_URL"), requireEnv("DB_USER"), requireEnv("DB_PASSWORD"))) {
            fillMissingEmbeddings(connection, requireEnv("GEMINI_API_KEY"));
        }
    }

    /**
     * Füllt alle fehlenden Embeddings. Wird von main und vom RecipeImporter aufgerufen.
     * Jedes Paket wird sofort gespeichert (die Verbindung muss auf autoCommit stehen):
     * Bricht es ab, macht der nächste Lauf dort weiter.
     */
    public static void fillMissingEmbeddings(Connection connection, String apiKey)
            throws SQLException, InterruptedException {
        EmbedContentConfig config = EmbedContentConfig.builder()
                .outputDimensionality(DIMENSIONS)
                .build();

        // 1. Alle Rezepte holen, die noch kein Embedding haben
        List<Long> ids = new ArrayList<>();
        List<String> texts = new ArrayList<>();
        try (Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery("""
                     select recipe_id, search_text from rezeptplaner.recipe
                     where embedding is null and search_text is not null
                     order by recipe_id
                     """)) {
            while (result.next()) {
                ids.add(result.getLong(1));
                texts.add(result.getString(2));
            }
        }
        System.out.println(ids.size() + " Rezepte ohne Embedding");
        if (ids.isEmpty()) {
            return;
        }

        // 2. In Paketen an Gemini schicken und die Zahlen zurückschreiben
        try (Client gemini = Client.builder().apiKey(apiKey).build();
             PreparedStatement update = connection.prepareStatement(
                     "update rezeptplaner.recipe set embedding = ?::extensions.vector where recipe_id = ?")) {
            for (int start = 0; start < ids.size(); start += BATCH_SIZE) {
                int end = Math.min(start + BATCH_SIZE, ids.size());
                List<List<Float>> vectors = embed(gemini, texts.subList(start, end), config);
                for (int i = 0; i < vectors.size(); i++) {
                    update.setString(1, toVectorText(vectors.get(i)));
                    update.setLong(2, ids.get(start + i));
                    update.addBatch();
                }
                update.executeBatch();
                System.out.println(end + " von " + ids.size() + " Embeddings gespeichert");
            }
        }
    }

    /** Schickt mehrere Texte an Gemini, bei einem Fehler (z. B. zu viele Anfragen) bis zu 3 Versuche. */
    private static List<List<Float>> embed(Client gemini, List<String> texts, EmbedContentConfig config)
            throws InterruptedException {
        for (int attempt = 1; ; attempt++) {
            try {
                List<ContentEmbedding> embeddings = gemini.models.embedContent(MODEL, texts, config)
                        .embeddings().orElseThrow();
                if (embeddings.size() != texts.size()) {
                    throw new IllegalStateException(texts.size() + " Texte geschickt, aber "
                            + embeddings.size() + " Embeddings zurückbekommen");
                }
                List<List<Float>> vectors = embeddings.stream().map(e -> e.values().orElseThrow()).toList();
                for (List<Float> vector : vectors) {
                    if (vector.size() != DIMENSIONS) {
                        throw new IllegalStateException("Embedding hat " + vector.size()
                                + " statt " + DIMENSIONS + " Zahlen");
                    }
                }
                return vectors;
            } catch (IllegalStateException e) {
                throw e; // falsche Antwort, ein neuer Versuch hilft nicht
            } catch (RuntimeException e) {
                if (attempt == 3) {
                    throw e;
                }
                System.out.println("Fehler bei Gemini: " + e.getMessage() + " - neuer Versuch in 60 Sekunden");
                Thread.sleep(60_000);
            }
        }
    }

    /** Macht aus den Zahlen den Text, den pgvector versteht: [0.1,0.2,...] */
    private static String toVectorText(List<Float> vector) {
        return vector.stream().map(String::valueOf).collect(Collectors.joining(",", "[", "]"));
    }

    private static String requireEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Umgebungsvariable " + name + " fehlt");
        }
        return value;
    }
}
