package jku.pr_dke.mymakrochef.chat;

import jku.pr_dke.mymakrochef.dto.ChatRequest;
import jku.pr_dke.mymakrochef.dto.ChatResponse;
import jku.pr_dke.mymakrochef.dto.RecipeCard;
import jku.pr_dke.mymakrochef.retrieval.RecipeAllergenLookup;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Echter Chat-Lauf für US-09 (#10): echtes Gemini, echte Datenbank, Filter aus dem Profil eines Testnutzers
 * (vegetarisch, Allergie Milch; angelegt am 14.12.2026, siehe docs/retrieval.md). Jeder Lauf schreibt einen
 * Trace nach traces/chat.jsonl. Läuft nur mit {@code CHAT_LIVE=true}:
 * <pre>CHAT_LIVE=true ./mvnw test -Dtest=ProfileFiltersLiveChatTest</pre>
 * Das Modell antwortet nicht immer gleich; geprüft wird deshalb nur, was der Server garantiert:
 * Kein vorgeschlagenes Rezept verletzt die Filter aus dem Profil.
 * <p>
 * {@code @Transactional} hält die Hibernate-Session offen wie im echten Betrieb "Open Session in View" während
 * einer HTTP-Anfrage (die Rezeptkarten laden Schritte und Zutaten nach). Der Chat schreibt nichts in die DB.
 */
@SpringBootTest
@Transactional
@EnabledIfEnvironmentVariable(named = "CHAT_LIVE", matches = "true")
class ProfileFiltersLiveChatTest {

    static final UUID TEST_USER = UUID.fromString("0e5a0e09-0000-4000-8000-000000000009");

    @Autowired
    private ChatHarness harness;
    @Autowired
    private RecipeAllergenLookup allergenLookup;
    @Autowired
    private NamedParameterJdbcTemplate jdbc;

    @Test
    void recipesFromTheChatRespectTheProfile() {
        ChatResponse response = harness.handle(
                new ChatRequest("What can I cook with chickpeas tonight?", List.of(), null), TEST_USER);

        System.out.println("[live] reply: " + response.reply());
        Set<Long> withMilk = allergenLookup.recipeIdsToExclude(Set.of("milk"));
        for (RecipeCard card : response.recipes()) {
            System.out.println("[live]   " + card.id() + "  " + card.name());
            assertThat(withMilk).doesNotContain(card.id());
            assertThat(dietTags(card.id())).containsAnyOf("vegetarian", "vegan");
        }
    }

    @Test
    void chatDoesNotRelaxTheProfileWhenNothingFits() {
        // Alle 11 vegetarischen Pasta-Rezepte haben eine Milch-Zutat: Das Tool muss NO_MATCH liefern
        ChatResponse response = harness.handle(
                new ChatRequest("I want a pasta dish for dinner", List.of(), null), TEST_USER);

        System.out.println("[live] reply: " + response.reply());
        response.recipes().forEach(card -> System.out.println("[live]   " + card.id() + "  " + card.name()));
        Set<Long> withMilk = allergenLookup.recipeIdsToExclude(Set.of("milk"));
        for (RecipeCard card : response.recipes()) {
            assertThat(withMilk).doesNotContain(card.id());
            assertThat(dietTags(card.id())).containsAnyOf("vegetarian", "vegan");
        }
    }

    private List<String> dietTags(Long recipeId) {
        return jdbc.queryForList("""
                select t.name from rezeptplaner.recipe_tag rt
                join rezeptplaner.tag t on t.tag_id = rt.tag_id
                where rt.recipe_id = :id and t.name in ('vegetarian', 'vegan')
                """, Map.of("id", recipeId), String.class);
    }
}
