package jku.pr_dke.mymakrochef.retrieval;

import java.util.Optional;

/** Wandelt die Suchanfrage in ein Embedding um, mit demselben Modell und derselben Länge wie die Rezepte. */
public interface QueryEmbedder {

    /** Das Embedding oder leer, wenn es keines gibt (kein Schlüssel, Gemini nicht erreichbar). Wirft nie. */
    Optional<float[]> embed(String text);
}
