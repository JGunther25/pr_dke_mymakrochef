package jku.pr_dke.mymakrochef.dto;

import jku.pr_dke.mymakrochef.retrieval.RetrievalOutcome;

import java.util.List;

public record SearchResult(
        List<ScoredRecipe> hits,
        RetrievalOutcome outcome
) {
}
