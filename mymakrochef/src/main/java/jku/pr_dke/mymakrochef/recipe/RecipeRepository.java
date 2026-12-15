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

    /**
     * Die Rezepte mit diesen IDs samt Zutatenzeilen und Zutaten, in beliebiger Reihenfolge: für die hybride Suche (#11)
     * und für die Rezepte aus früheren Chat-Antworten. "ingredients.ingredient" muss im Graph stehen, sonst behandelt
     * Hibernate die Zutat als lazy.
     */
    @EntityGraph(attributePaths = {"ingredients", "ingredients.ingredient"})
    List<Recipe> findByIdIn(Collection<Long> ids);
}
