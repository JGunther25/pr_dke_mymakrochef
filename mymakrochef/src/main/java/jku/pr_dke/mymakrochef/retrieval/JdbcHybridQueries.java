package jku.pr_dke.mymakrochef.retrieval;

import jku.pr_dke.mymakrochef.recipe.RecipeFilters;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Volltext- und Vektorsuche in Supabase. Beide Abfragen haben dieselben harten Filter im WHERE, damit die
 * Filter vor dem Limit von 50 greifen (AC-10.6, AC-09.5). Der {@link RetrievalService} prüft sie danach
 * zusätzlich in Java (z. B. die Zutatenprüfung bei vegetarisch/vegan, die nur dort möglich ist).
 */
@Repository
public class JdbcHybridQueries implements HybridQueries {

    // Volltext: search_tsv ist eine generierte Spalte to_tsvector('english', search_text) mit GIN-Index (#6)
    private static final String LEXICAL = """
            select r.recipe_id
            from rezeptplaner.recipe r, to_tsquery('english', :query) q
            where r.search_tsv @@ q
            %s
            order by ts_rank_cd(r.search_tsv, q) desc, r.recipe_id
            limit :limit
            """;

    // Vektor: Kosinus-Abstand (<=>) zum Embedding der Anfrage; pgvector liegt im Schema extensions
    private static final String VECTOR = """
            select r.recipe_id,
                   r.embedding operator(extensions.<=>) cast(:embedding as extensions.vector) as distance
            from rezeptplaner.recipe r
            where r.embedding is not null
            %s
            order by distance, r.recipe_id
            limit :limit
            """;

    // Gleiche Regel wie JdbcAllergenData (AC-09.7): ungeprüfte Zutat oder Zutat mit dem Allergen → ausschließen
    private static final String ALLERGEN_FILTER = """
            and r.recipe_id not in (
                select ri.recipe_id
                from rezeptplaner.recipe_ingredient ri
                join rezeptplaner.ingredient i on i.ingredient_id = ri.ingredient_id
                where i.allergens_checked_at is null
                   or exists (select 1
                              from rezeptplaner.ingredient_allergen ia
                              join rezeptplaner.allergen a on a.allergen_id = ia.allergen_id
                              where ia.ingredient_id = i.ingredient_id
                                and a.code in (:allergens)))
            """;

    private static final String DIET_FILTER = """
            and exists (select 1
                        from rezeptplaner.recipe_tag rt
                        join rezeptplaner.tag t on t.tag_id = rt.tag_id
                        where rt.recipe_id = r.recipe_id
                          and t.name in (:dietTags))
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcHybridQueries(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<Long> lexical(Set<String> terms, RecipeFilters filters, int limit) {
        String query = toTsQuery(terms);
        if (query == null) {
            return List.of();
        }
        MapSqlParameterSource params = new MapSqlParameterSource("query", query).addValue("limit", limit);
        return jdbc.queryForList(LEXICAL.formatted(filterSql(filters, params)), params, Long.class);
    }

    /**
     * Der HNSW-Index liefert ohne Einstellung höchstens {@code hnsw.ef_search} = 40 Nachbarn und filtert erst
     * danach. Mit harten Filtern (z. B. vegan: 88 von 2.000 Rezepten) blieben so oft nur wenige Treffer übrig.
     * Deshalb für diese Abfrage: ef_search mindestens so groß wie das Limit, und iterative Suche
     * (pgvector ab 0.8), die so lange weitersucht, bis das Limit nach den Filtern erreicht ist.
     * {@code set local} gilt nur in der Transaktion, verändert also nichts für andere Abfragen.
     */
    @Override
    @Transactional(readOnly = true)
    public LinkedHashMap<Long, Double> vector(float[] queryEmbedding, RecipeFilters filters, int limit) {
        jdbc.getJdbcOperations().execute("set local hnsw.ef_search = " + Math.max(40, limit));
        jdbc.getJdbcOperations().execute("set local hnsw.iterative_scan = strict_order");
        MapSqlParameterSource params = new MapSqlParameterSource("embedding", toVectorText(queryEmbedding))
                .addValue("limit", limit);
        LinkedHashMap<Long, Double> result = new LinkedHashMap<>();
        jdbc.query(VECTOR.formatted(filterSql(filters, params)), params,
                row -> { result.put(row.getLong("recipe_id"), row.getDouble("distance")); });
        return result;
    }

    /**
     * Die Suchbegriffe als ODER-Abfrage, Wortgruppen als Phrase: ["chicken breast", "rice"] →
     * {@code (chicken <-> breast) | (rice)}. Nur Buchstaben und Ziffern bleiben übrig, damit kein Begriff
     * die tsquery-Syntax verändert. {@code null}, wenn kein Wort übrig bleibt.
     * ODER statt UND, weil die Relevanzschwelle (60 % der Begriffe) erst danach geprüft wird.
     */
    static String toTsQuery(Set<String> terms) {
        if (terms == null) {
            return null;
        }
        List<String> parts = new ArrayList<>();
        for (String term : terms) {
            if (term == null) {
                continue;
            }
            List<String> words = Arrays.stream(term.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+"))
                    .filter(word -> !word.isEmpty())
                    .toList();
            if (!words.isEmpty()) {
                parts.add("(" + String.join(" <-> ", words) + ")");
            }
        }
        return parts.isEmpty() ? null : String.join(" | ", parts);
    }

    /** Die harten Filter als zusätzliche WHERE-Bedingungen; die Parameter kommen in {@code params}. */
    static String filterSql(RecipeFilters filters, MapSqlParameterSource params) {
        if (filters == null) {
            return "";
        }
        StringBuilder sql = new StringBuilder();
        if (filters.maxMinutes() != null) {
            sql.append("and r.minutes <= :maxMinutes\n");
            params.addValue("maxMinutes", filters.maxMinutes());
        }
        range(sql, params, "r.calories", "calories", filters.calories());
        range(sql, params, "r.protein_g", "protein", filters.protein());
        range(sql, params, "r.carbohydrates_g", "carbs", filters.carbs());
        range(sql, params, "r.fat_g", "fat", filters.fat());
        if (filters.diet() != null) {
            sql.append(DIET_FILTER);
            // vegan erfüllt beide Anforderungen, vegetarian nur die vegetarische (wie RecipeHardFilter)
            params.addValue("dietTags", filters.diet() == RecipeFilters.Diet.VEGAN
                    ? List.of("vegan") : List.of("vegan", "vegetarian"));
        }
        if (filters.allergens() != null && !filters.allergens().isEmpty()) {
            sql.append(ALLERGEN_FILTER);
            params.addValue("allergens", filters.allergens());
        }
        return sql.toString();
    }

    private static void range(StringBuilder sql, MapSqlParameterSource params, String column, String name,
                              RecipeFilters.Range range) {
        if (range == null) {
            return;
        }
        if (range.min() != null) {
            sql.append("and ").append(column).append(" >= :").append(name).append("Min\n");
            params.addValue(name + "Min", range.min());
        }
        if (range.max() != null) {
            sql.append("and ").append(column).append(" <= :").append(name).append("Max\n");
            params.addValue(name + "Max", range.max());
        }
    }

    static String toVectorText(float[] vector) {
        StringBuilder text = new StringBuilder("[");
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) {
                text.append(',');
            }
            text.append(vector[i]);
        }
        return text.append(']').toString();
    }
}
