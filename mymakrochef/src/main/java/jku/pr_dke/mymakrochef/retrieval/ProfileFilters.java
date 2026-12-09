package jku.pr_dke.mymakrochef.retrieval;

import jku.pr_dke.mymakrochef.recipe.RecipeFilters;
import jku.pr_dke.mymakrochef.user.UserProfile;
import jku.pr_dke.mymakrochef.user.UserProfileRepository;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Baut die harten Filter aus dem gespeicherten Nutzerprofil (Tabellen von Luisa, #29):
 * Ernährungsform aus user_profile.diet, Allergene aus user_allergen.
 * <p>
 * Kalorien und Makros im Profil sind <b>Tagesziele</b>, keine Grenze pro Rezept. Sie werden deshalb nicht
 * als Filter übernommen, sondern gehören als Restbudget ins Reranking (US-11, {@link MacroBudget}).
 */
@Service
public class ProfileFilters {

    private final UserProfileRepository profiles;
    private final JdbcAllergenData allergens;

    public ProfileFilters(UserProfileRepository profiles, JdbcAllergenData allergens) {
        this.profiles = profiles;
        this.allergens = allergens;
    }

    /** Die Filter für diesen Nutzer; ohne Profil nur die Allergene (falls vorhanden). */
    public RecipeFilters forUser(UUID userId) {
        RecipeFilters.Diet diet = profiles.findById(userId)
                .map(UserProfile::getDiet)
                .map(ProfileFilters::toDiet)
                .orElse(null);
        Set<String> codes = allergens.allergenCodesOfUser(userId);
        return new RecipeFilters(diet, null, null, null, null, null, codes);
    }

    /**
     * Werte wie im Frontend (Profile.jsx): "none", "vegetarian", "vegan".
     * Ein unbekannter Wert ist ein Fehler, damit eine neue Ernährungsform nicht still ignoriert wird.
     */
    static RecipeFilters.Diet toDiet(String diet) {
        if (diet == null) {
            return null;
        }
        return switch (diet.strip().toLowerCase(Locale.ROOT)) {
            case "", "none" -> null;
            case "vegetarian" -> RecipeFilters.Diet.VEGETARIAN;
            case "vegan" -> RecipeFilters.Diet.VEGAN;
            default -> throw new IllegalStateException("Unknown diet in user profile: " + diet);
        };
    }
}
