package jku.pr_dke.mymakrochef.retrieval;

import jku.pr_dke.mymakrochef.recipe.RecipeFilters;
import jku.pr_dke.mymakrochef.user.UserProfile;
import jku.pr_dke.mymakrochef.user.UserProfileRepository;
import org.junit.jupiter.api.Test;
import org.mockito.MockMakers;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Filter aus dem Nutzerprofil: Ernährungsform und Allergene, aber keine Tagesziele als Grenzen. */
class ProfileFiltersTest {

    private final UUID user = UUID.randomUUID();
    private final UserProfileRepository profiles = mock(UserProfileRepository.class,
            withSettings().mockMaker(MockMakers.SUBCLASS));
    private final JdbcAllergenData allergens = mock(JdbcAllergenData.class,
            withSettings().mockMaker(MockMakers.SUBCLASS));
    private final ProfileFilters profileFilters = new ProfileFilters(profiles, allergens);

    @Test
    void dietAndAllergensComeFromTheProfile() {
        UserProfile profile = new UserProfile();
        profile.setDiet("vegan");
        profile.setCalories(BigDecimal.valueOf(2000));
        when(profiles.findById(user)).thenReturn(Optional.of(profile));
        when(allergens.allergenCodesOfUser(user)).thenReturn(Set.of("peanuts", "milk"));

        RecipeFilters filters = profileFilters.forUser(user);

        assertEquals(RecipeFilters.Diet.VEGAN, filters.diet());
        assertEquals(Set.of("milk", "peanuts"), filters.allergens());
        // Das Tagesziel von 2000 kcal ist keine Grenze pro Rezept
        assertNull(filters.calories());
    }

    @Test
    void withoutProfileOnlyAllergensApply() {
        when(profiles.findById(user)).thenReturn(Optional.empty());
        when(allergens.allergenCodesOfUser(user)).thenReturn(Set.of("fish"));

        RecipeFilters filters = profileFilters.forUser(user);

        assertNull(filters.diet());
        assertEquals(Set.of("fish"), filters.allergens());
    }

    @Test
    void dietValuesFromTheFrontendAreMapped() {
        assertNull(ProfileFilters.toDiet(null));
        assertNull(ProfileFilters.toDiet("none"));
        assertNull(ProfileFilters.toDiet(""));
        assertEquals(RecipeFilters.Diet.VEGETARIAN, ProfileFilters.toDiet("Vegetarian"));
        assertEquals(RecipeFilters.Diet.VEGAN, ProfileFilters.toDiet(" vegan "));
        assertThrows(IllegalStateException.class, () -> ProfileFilters.toDiet("pescatarian"));
    }
}
