package jku.pr_dke.mymakrochef.retrieval;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reciprocal Rank Fusion (Cormack et al. 2009): Jedes Rezept bekommt pro Liste 1 / (k + Rang),
 * Rang ab 1, und die Summe entscheidet. Duplikate werden über die Rezept-ID zusammengeführt (AC-10.4).
 * Vorteil gegenüber einer Mischung der Rohwerte: ts_rank und Kosinus-Abstand haben verschiedene Skalen,
 * die Ränge sind vergleichbar. k = 60 ist der übliche Wert aus dem Paper.
 */
public final class RrfFusion {

    public static final int K = 60;

    private RrfFusion() {}

    /** Die IDs aller Listen, nach RRF-Summe sortiert, höchstens {@code limit}. Gleichstand: erste Liste zuerst. */
    public static List<Long> fuse(List<List<Long>> rankings, int k, int limit) {
        Map<Long, Double> scores = new LinkedHashMap<>();
        for (List<Long> ranking : rankings) {
            for (int i = 0; i < ranking.size(); i++) {
                scores.merge(ranking.get(i), 1.0 / (k + i + 1), Double::sum);
            }
        }
        List<Map.Entry<Long, Double>> entries = new ArrayList<>(scores.entrySet());
        entries.sort(Map.Entry.<Long, Double>comparingByValue(Comparator.reverseOrder()));
        return entries.stream().limit(limit).map(Map.Entry::getKey).toList();
    }
}
