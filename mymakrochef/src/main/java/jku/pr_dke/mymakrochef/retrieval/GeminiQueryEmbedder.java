package jku.pr_dke.mymakrochef.retrieval;

import com.google.genai.Client;
import com.google.genai.types.ContentEmbedding;
import com.google.genai.types.EmbedContentConfig;
import jku.pr_dke.mymakrochef.ingestion.embedding.RecipeEmbedder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * Embedding der Anfrage mit Gemini: gleiches Modell und gleiche Länge wie Kerstins RecipeEmbedder (#6),
 * sonst wären die Abstände zu den Rezept-Embeddings bedeutungslos.
 * Bei einem Fehler gibt es kein Embedding; die Suche läuft dann nur lexikalisch weiter (AC-10, Fallback).
 */
@Component
public class GeminiQueryEmbedder implements QueryEmbedder {

    // dieselben Konstanten wie beim Einbetten der Rezepte, damit beide nie auseinanderlaufen
    static final String MODEL = RecipeEmbedder.MODEL;
    static final int DIMENSIONS = RecipeEmbedder.DIMENSIONS;

    private static final Logger log = LoggerFactory.getLogger(GeminiQueryEmbedder.class);

    private final String apiKey;
    private Client client;

    public GeminiQueryEmbedder(@Value("${spring.ai.google.genai.api-key:}") String apiKey) {
        this.apiKey = apiKey;
    }

    @Override
    public Optional<float[]> embed(String text) {
        if (apiKey == null || apiKey.isBlank() || text == null || text.isBlank()) {
            return Optional.empty();
        }
        try {
            EmbedContentConfig config = EmbedContentConfig.builder().outputDimensionality(DIMENSIONS).build();
            List<ContentEmbedding> embeddings = client().models.embedContent(MODEL, text, config)
                    .embeddings().orElseThrow();
            List<Float> values = embeddings.getFirst().values().orElseThrow();
            if (values.size() != DIMENSIONS) {
                log.warn("Query-Embedding hat {} statt {} Werte, Suche nur lexikalisch", values.size(), DIMENSIONS);
                return Optional.empty();
            }
            float[] vector = new float[values.size()];
            for (int i = 0; i < vector.length; i++) {
                vector[i] = values.get(i);
            }
            return Optional.of(vector);
        } catch (RuntimeException e) {
            log.warn("Query-Embedding fehlgeschlagen, Suche nur lexikalisch: {}", e.getMessage());
            return Optional.empty();
        }
    }

    private synchronized Client client() {
        if (client == null) {
            client = Client.builder().apiKey(apiKey).build();
        }
        return client;
    }
}
