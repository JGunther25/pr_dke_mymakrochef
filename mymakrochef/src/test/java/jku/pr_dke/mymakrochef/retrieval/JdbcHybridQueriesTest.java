package jku.pr_dke.mymakrochef.retrieval;

import jku.pr_dke.mymakrochef.recipe.RecipeFilters;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Aufbau der SQL-Teile ohne Datenbank; die Abfragen selbst wurden in Supabase ausgeführt (siehe Doku). */
class JdbcHybridQueriesTest {

    @Test
    void termsBecomeAnOrQueryWithPhrases() {
        Set<String> terms = new LinkedHashSet<>(List.of("chicken breast", "rice"));

        assertThat(JdbcHybridQueries.toTsQuery(terms)).isEqualTo("(chicken <-> breast) | (rice)");
    }

    @Test
    void tsQuerySyntaxIsRemovedFromTerms() {
        // & | ! ( ) : * würden die Abfrage verändern, ' könnte SQL stören (läuft aber ohnehin als Parameter)
        assertThat(JdbcHybridQueries.toTsQuery(Set.of("egg') | !*:milk"))).isEqualTo("(egg <-> milk)");
        assertThat(JdbcHybridQueries.toTsQuery(Set.of("!!", " "))).isNull();
        assertThat(JdbcHybridQueries.toTsQuery(null)).isNull();
    }

    @Test
    void noFiltersAddNothing() {
        assertThat(JdbcHybridQueries.filterSql(null, new MapSqlParameterSource())).isEmpty();
        assertThat(JdbcHybridQueries.filterSql(new RecipeFilters(null, null, null, null, null, null),
                new MapSqlParameterSource())).isEmpty();
    }

    @Test
    void allFiltersBecomeWhereConditionsWithParameters() {
        MapSqlParameterSource params = new MapSqlParameterSource();
        RecipeFilters filters = new RecipeFilters(RecipeFilters.Diet.VEGETARIAN,
                new RecipeFilters.Range(null, 600.0), new RecipeFilters.Range(20.0, null), null, null, 30,
                Set.of("milk", "peanuts"));

        String sql = JdbcHybridQueries.filterSql(filters, params);

        assertThat(sql).contains("r.minutes <= :maxMinutes", "r.calories <= :caloriesMax",
                "r.protein_g >= :proteinMin", "t.name in (:dietTags)", "a.code in (:allergens)",
                "i.allergens_checked_at is null");
        assertThat(sql).doesNotContain("caloriesMin", "carbohydrates_g", "fat_g");
        assertThat(params.getValue("maxMinutes")).isEqualTo(30);
        assertThat(params.getValue("dietTags")).isEqualTo(List.of("vegan", "vegetarian"));
        assertThat(params.getValue("allergens")).isEqualTo(Set.of("milk", "peanuts"));
    }

    @Test
    void veganAcceptsOnlyTheVeganTag() {
        MapSqlParameterSource params = new MapSqlParameterSource();
        JdbcHybridQueries.filterSql(new RecipeFilters(RecipeFilters.Diet.VEGAN, null, null, null, null, null), params);

        assertThat(params.getValue("dietTags")).isEqualTo(List.of("vegan"));
    }

    @Test
    void vectorIsWrittenInPgvectorFormat() {
        assertThat(JdbcHybridQueries.toVectorText(new float[] {0.5f, -1.25f, 0f})).isEqualTo("[0.5,-1.25,0.0]");
    }
}
