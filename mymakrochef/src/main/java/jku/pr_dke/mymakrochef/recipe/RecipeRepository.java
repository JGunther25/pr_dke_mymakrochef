package jku.pr_dke.mymakrochef.recipe;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Collection;
import java.util.List;

/**
 * Zugriff auf die Rezepte. Methoden wie findById und findAll liefert Spring Data JPA automatisch,
 * die id ist die Food.com-id (Long).
 */
public interface RecipeRepository extends JpaRepository<Recipe, Long> {

    @EntityGraph(attributePaths = "ingredients")
    @Query("select r from Recipe r")
    List<Recipe> findAllWithIngredients();

    /** Die Rezepte mit diesen ids samt Zutaten, z. B. die Rezepte aus früheren Chat-Antworten. */
    @EntityGraph(attributePaths = "ingredients")
    List<Recipe> findByIdIn(Collection<Long> ids);
}
