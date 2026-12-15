package jku.pr_dke.mymakrochef.retrieval;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** RRF mit Zahlen, die man von Hand nachrechnen kann (AC-10.3, AC-10.4). */
class RrfFusionTest {

    @Test
    void recipeInBothListsWins() {
        // k = 60: A = 1/61 (nur Volltext, Rang 1); B = 1/62 + 1/61 (Rang 2 und 1); C = 1/62 (nur Vektor, Rang 2)
        List<Long> fused = RrfFusion.fuse(List.of(List.of(1L, 2L), List.of(2L, 3L)), 60, 10);

        assertThat(fused).containsExactly(2L, 1L, 3L);
    }

    @Test
    void duplicatesAreMergedAndLimitApplies() {
        List<Long> fused = RrfFusion.fuse(List.of(List.of(1L, 2L, 3L), List.of(3L, 2L, 1L)), 60, 2);

        assertThat(fused).hasSize(2).doesNotHaveDuplicates();
    }

    @Test
    void tieKeepsTheOrderOfTheFirstList() {
        // 1 und 2 haben je einmal Rang 1: gleiche Summe, die Volltextsuche (erste Liste) entscheidet
        assertThat(RrfFusion.fuse(List.of(List.of(1L), List.of(2L)), 60, 10)).containsExactly(1L, 2L);
    }

    @Test
    void emptyListsGiveNothing() {
        assertThat(RrfFusion.fuse(List.of(List.of(), List.of()), 60, 10)).isEmpty();
    }
}
