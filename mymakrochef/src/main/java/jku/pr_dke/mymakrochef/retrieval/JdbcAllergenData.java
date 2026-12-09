package jku.pr_dke.mymakrochef.retrieval;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/**
 * Liest Allergendaten direkt per SQL. Die Allergene hängen an den Zutaten (rezeptplaner.ingredient_allergen,
 * befüllt von Kerstins AllergenImporter), nicht an den Rezepten; die JPA-Entities bilden das nicht ab.
 * Eine SQL-Abfrage über alle Zutaten ist einfacher und schneller, als alle Zutaten mit Allergenen zu laden.
 */
@Repository
public class JdbcAllergenData implements RecipeAllergenLookup {

    // Ein Rezept fällt heraus, wenn eine seiner Zutaten ungeprüft ist (allergens_checked_at is null)
    // oder eines der gesuchten Allergene hat. "Keine Zeile in ingredient_allergen" heißt nur dann
    // allergenfrei, wenn die Zutat geprüft wurde.
    private static final String EXCLUDED_RECIPES = """
            select distinct ri.recipe_id
            from rezeptplaner.recipe_ingredient ri
            join rezeptplaner.ingredient i on i.ingredient_id = ri.ingredient_id
            where i.allergens_checked_at is null
               or exists (select 1
                          from rezeptplaner.ingredient_allergen ia
                          join rezeptplaner.allergen a on a.allergen_id = ia.allergen_id
                          where ia.ingredient_id = i.ingredient_id
                            and a.code in (:codes))
            """;

    private static final String USER_ALLERGENS = """
            select a.code
            from public.user_allergen ua
            join rezeptplaner.allergen a on a.allergen_id = ua.allergen_id
            where ua.user_id = :userId
            order by a.code
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public JdbcAllergenData(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Set<Long> recipeIdsToExclude(Set<String> allergenCodes) {
        if (allergenCodes == null || allergenCodes.isEmpty()) {
            return Set.of();
        }
        return new HashSet<>(jdbc.queryForList(EXCLUDED_RECIPES,
                new MapSqlParameterSource("codes", allergenCodes), Long.class));
    }

    /** Die Allergen-Codes, die der Nutzer im Profil angehakt hat. */
    public Set<String> allergenCodesOfUser(UUID userId) {
        return new LinkedHashSet<>(jdbc.queryForList(USER_ALLERGENS,
                new MapSqlParameterSource("userId", userId), String.class));
    }
}
