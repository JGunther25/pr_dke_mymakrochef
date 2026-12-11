# Retrieval: Aufgaben und erster Umsetzungsschritt

Petra (`petrahudkova`) ist für folgende GitHub-Issues zuständig:

| Issue | Aufgabe | Stand in diesem Branch |
| --- | --- | --- |
| #10 / US-09 | Harte Filter | Nährwertgrenzen, Ernährungsform, Zeitlimit und Allergene implementiert; Filter aus dem Profil vorbereitet, Anbindung an den Chat offen |
| #11 / US-10 | Hybride Suche | Offen; in Supabase gibt es bereits `search_tsv` (GIN-Index) und Embeddings (HNSW-Index) |
| #12 / US-11 | Reranking | Gesamtscore aus Anfrage, Vorrat und Budget umgesetzt; Budget wird vom Chat noch nicht übergeben |
| #13 / US-12 | Keine passenden Treffer | Mindestabdeckung, feste Antworten und Tests für leere bzw. ausgeschlossene Treffer umgesetzt |

## Anbindung an den Harness (Integration in `main`)

Seit #28 beantwortet der `ChatHarness` (GÜ) Chat-Nachrichten. Das Modell ruft das Tool
`search_recipes` mit einer Liste englischer Zutaten auf; der Harness führt es über den
`RecipeSearchService` aus. Der frühere `ChatService` ist entfallen.

`RecipeSearchService.search(...)` ruft jetzt `RetrievalService.searchTerms(...)` auf. Damit gelten
für das Tool dieselben Regeln wie zuvor im Chat: Mindestabdeckung von 60 %, ganze Wörter mit
einfachen Pluralen, harte Filter vor dem Limit, Reranking. Die Zutaten des Modells werden als
fertige Suchbegriffe übernommen und nicht in Einzelwörter zerlegt (`chicken breast` bleibt eine
Wortgruppe). Das Tool liefert weiterhin höchstens 3 Rezepte; die Punktzahl im Trace ist die
Anzahl getroffener Suchbegriffe. Die eigene Wortsuche des `RecipeSearchService` (Teilwort-Treffer
ab einer passenden Zutat) entfällt.

Seit #32 (GÜ) ist die Suche vollständig an den Chat angebunden:

- Filter: `ChatController` ermittelt die User-ID über `AuthService.userIdOrNull(...)` aus der
  serverseitigen Session. Der `ChatHarness` baut daraus mit `ProfileFilters.forUser(...)` Diät und
  Allergene und gibt sie an `RecipeSearchService.search(words, pantry, filters)` weiter. Das Modell
  kann die harten Filter deshalb nicht weglassen. Ohne Anmeldung gibt es keine Profilfilter.
- Vorrat: Der Vorrat aus dem `ChatRequest` geht in die Vorratsnote des Rerankings ein.
- Grund bei leerem Ergebnis: Das Tool liefert `{"status":"NO_MATCH","reason":"<RetrievalOutcome>"}`;
  der System-Prompt beschreibt, wie das Modell je Grund antwortet (AC-12.3). Die Filter stehen im Trace.

Restbudget und Begründung (US-11) sind ebenfalls angebunden, siehe "Reranking im Chat".

## Keine passenden Treffer (#13 / US-12)

Ziel: Wenn kein Rezept passt, empfiehlt der Chat nichts, nennt den Grund und lockert keine Einschränkung.

### Relevanzschwelle (AC-12.2)

Die aktuelle Wortsuche verlangt mindestens **60 % Suchbegriff-Abdeckung**:
Anzahl der unterschiedlichen passenden Suchbegriffe geteilt durch die Anzahl aller
Suchbegriffe. Jeder Begriff zählt nur einmal; mehrfach vorkommende Zutaten erhöhen
die Abdeckung nicht. Bei einer einzigen gesuchten Zutat reicht ein exakter Worttreffer.
Bei `rice chicken onion` reicht `rice` allein nicht, `rice` plus `chicken` hingegen schon.
Die Grenze ist eine vorläufige Heuristik und muss mit dem Golden Dataset evaluiert
und bei der Einführung der hybriden Suche neu abgestimmt werden.

Die Prüfung verwendet ganze Wörter bzw. zusammenhängende Wortgruppen in den
Zutatennamen. `ham` passt deshalb nicht auf `graham flour`. Groß-/Kleinschreibung wird
ignoriert. Einfache englische Plurale werden gleich behandelt (`egg` = `eggs`,
`tomato` = `tomatoes`, `berry` = `berries`): Zutat und Suchbegriff werden dazu in Wörter
zerlegt und auf eine gemeinsame Grundform gebracht. Unregelmäßige Plurale (`leaves`),
Übersetzungen und Synonyme werden nicht aufgelöst.
Die Nachricht wird wie bisher in Wörter zerlegt und um Füllwörter bereinigt.

Enthält die Nachricht Suchbegriffe, bestimmen diese die Relevanz. Vorratszutaten können
eine unpassende konkrete Anfrage nicht zu einem Treffer machen. Enthält die Nachricht
keine Suchbegriffe, dienen die ausgewählten Vorratszutaten als Suchbegriffe.

### Verhalten im Chat (AC-12.1, AC-12.3, AC-12.4)

Das Retrieval liefert bei leerem Ergebnis einen Grund (`RetrievalOutcome`). Das Tool `search_recipes`
gibt ihn dem Modell als festes JSON weiter:

| Fall | Tool-Ergebnis | Erwartete Antwort laut System-Prompt |
| --- | --- | --- |
| Keine Suchbegriffe | `Error: ingredients must not be empty` | nach Zutaten fragen |
| Kein Rezept relevant genug | `{"status":"NO_MATCH","reason":"NOT_RELEVANT"}` | weniger oder andere Zutaten vorschlagen |
| Relevante Rezepte, aber alle durch Diät/Allergene ausgeschlossen | `{"status":"NO_MATCH","reason":"FILTERS_EXCLUDED_ALL"}` | sagen, dass die Einschränkungen alles ausschließen |

Ohne Treffer gibt es keine Rezeptkarten. Das Modell formuliert die Antwort, darf aber nur Rezepte aus dem
Tool nennen. Die Filter kommen serverseitig aus dem Profil und werden nie gelockert: Es gibt keinen
zweiten Suchversuch ohne Filter. Der Trace enthält Suchbegriffe, Filter und leere Treffer.

Frühere Lösung (vor #28): feste Antworttexte ohne Modellaufruf im `ChatService`. Mit dem Harness von GÜ
entscheidet das Modell über die Tool-Aufrufe; deshalb ist der Grund jetzt ein strukturiertes Tool-Ergebnis.

### Stand der Akzeptanzkriterien US-12

| AC | Umsetzung | Test |
| --- | --- | --- |
| 12.1 Leeres Ergebnis → keine Empfehlung | keine Karten ohne Treffer | `NoMatchChatTest`, `ChatHarnessTest` |
| 12.2 Dokumentierte Relevanzschwelle | 60 % Suchbegriff-Abdeckung, ganze Wörter | `RetrievalServiceTest`, `RecipeSearchServiceTest` |
| 12.3 Strukturiertes Antwortformat | `{"status":"NO_MATCH","reason":...}` + Prompt-Regel | `NoMatchChatTest`, `ChatHarnessTest` |
| 12.4 Keine stille Lockerung | Filter vor dem Ranking, kein Suchversuch ohne Filter | `NoMatchChatTest.impossibleRequirementsGiveNoMatchAndAreNotRelaxed` |
| 12.5 Tests: leere Suche, unmögliche Anforderungen, irrelevante Anfrage | ganzer Weg Chat → Tool → Retrieval | `NoMatchChatTest` (4 Tests) |

Offen: Die Schwelle von 60 % ist eine Heuristik und wird mit dem Golden Dataset (US-17) überprüft und mit
der hybriden Suche (US-10) neu festgelegt.

## Paket `retrieval`

Die Suche liegt im Paket `jku.pr_dke.mymakrochef.retrieval` (Branch `feature/retrieval-service`).
Der `ChatService` ruft sie nur noch auf; das Verhalten ist unverändert. Andere Komponenten,
z. B. das Tool `rezept_suche` im Harness, können dieselbe Suche verwenden.

- `RetrievalService.search(RetrievalRequest)`: Suchbegriffe bestimmen, Mindestabdeckung prüfen,
  harte Filter anwenden, mit dem `RecipeReranker` bewerten, höchstens 5 Treffer.
- `RetrievalRequest`: `query` (Nachricht), `pantry` (Namen der ausgewählten Vorratszutaten),
  `filters` (`RecipeFilters`, optional), `budget` (`MacroBudget`, optional).
- `RetrievalResult`: `hits`, `outcome`, `searchTerms`.
- `RetrievalHit`: `recipe` (mit `recipeId()`), `score` (0 bis 1), `matchedTerms`, `reason`.
- `RetrievalOutcome`: `FOUND`, `NO_SEARCH_TERMS`, `NOT_RELEVANT`, `FILTERS_EXCLUDED_ALL`.

Die Suche liefert nur den Grund eines leeren Ergebnisses. Die englischen Antworttexte
wählt weiterhin der `ChatService`. Der Chat zeigt die besten 3 Treffer als Karten und schickt
nur diese an Gemini; der Trace enthält alle Treffer der Suche mit `matchedTerms` als Score.

## Reranking (#12 / US-11)

Rezepte, die Mindestabdeckung und harte Filter bestanden haben, bewertet der `RecipeReranker`.
Weil erst nach den Filtern bewertet wird, kann der Score keinen Filter aufheben (AC-11.4).

**Score = (0,5 × Anfrage + 0,3 × Vorrat + 0,2 × Budget) / Summe der verwendeten Gewichte**

| Teilnote | Berechnung (0 bis 1) |
| --- | --- |
| Anfrage | passende Suchbegriffe / alle Suchbegriffe |
| Vorrat | Rezeptzutaten im Vorrat / alle Rezeptzutaten; Zutaten nur aus Salz, Pfeffer, Wasser und beschreibenden Wörtern (`fresh ground black pepper`, `boiling water`) zählen nicht |
| Budget | Durchschnitt über die Werte mit Budget: 1, wenn das Rezept passt, sonst `1 − Überschreitung / Budget`, mindestens 0; fehlender Rezeptwert = 0 |

Ist kein Vorrat bzw. kein Budget angegeben oder hat ein Rezept nur Salz, Pfeffer und Wasser,
fällt die Teilnote weg und wird nicht als 0 gezählt. Bei gleichem Score bleibt die Reihenfolge
der Kandidaten erhalten. Beispiel: Anfrage 2/2, Vorrat 2 von 3, Budget passt
→ (0,5 × 1 + 0,3 × 2/3 + 0,2 × 1) / 1,0 = 0,9.

Jeder Treffer enthält eine Begründung, z. B.
`matches 2 of 2 search terms: rice, chicken; you have 2 of 3 ingredients; fits your remaining budget`.

Offene Punkte:

- Die Gewichte sind ein Startwert und werden mit dem Golden Dataset (US-17) überprüft.
- Der Vorrat kann eine vollständig passende Anfrage überholen, wenn ein anderes relevantes
  Rezept fast ganz aus dem Vorrat kochbar ist.
- Eiweiß wird wie die anderen Werte behandelt; eine Überschreitung senkt die Note, obwohl
  mehr Eiweiß oft unproblematisch ist.

### Reranking im Chat

- **Vorrat (AC-11.2):** Die angehakten Vorratszutaten aus dem `ChatRequest` gehen an die Suche.
- **Restbudget (AC-11.3):** Ruft das Modell `calculate_remaining_nutrition` auf, merkt sich der Harness das
  berechnete Restbudget (`UserContext.remaining`). Jede folgende `search_recipes`-Suche in derselben Anfrage
  gibt es als `MacroBudget` an den Reranker. Das Budget kommt also aus der Rechnung des Servers
  (Tagesziele aus dem Request minus Gegessenes), nicht als Zahl vom Modell. Ohne diesen Aufruf gibt es
  kein Budget, die Teilnote fällt weg. Das Budget ist weich: Es ändert nur die Reihenfolge und schließt
  nichts aus; ein negativer Restwert (Ziel schon überschritten) ergibt für diesen Wert die Note 0.
- **Score und Begründung (AC-11.6):** Jedes Rezept im Tool-Ergebnis hat `score` (0 bis 1, auf 2 Stellen
  gerundet) und `reason`. Der System-Prompt sagt dem Modell, die Begründung für die Empfehlung zu nutzen.
  Im Trace stehen pro Treffer `score` (getroffene Suchbegriffe), `rank` (Gesamtscore) und `reason`.

Warum das Restbudget nicht vom Modell als Tool-Argument kommt: Das Modell könnte sich Zahlen ausdenken.
So rechnet der Server, und das Modell entscheidet nur, ob das Budget für die Frage eine Rolle spielt.
Alternative wäre, immer das ganze Tagesziel als Budget zu nehmen; das passt aber für ein einzelnes
Rezept fast immer und würde die Reihenfolge kaum ändern.

### Stand der Akzeptanzkriterien US-11

| AC | Umsetzung | Test |
| --- | --- | --- |
| 11.1 Dokumentierter Endscore | `RecipeReranker`, Formel oben | `RecipeRerankerTest` |
| 11.2 Vorratsabdeckung | Vorrat aus dem Chat-Request → Reranker | `RecipeRerankerTest`, `ChatHarnessTest` |
| 11.3 Rest-Makrobudget | `calculate_remaining_nutrition` → `UserContext.remaining` → `MacroBudget` | `RecipeSearchServiceTest.remainingBudgetChangesTheOrderButExcludesNothing`, `ChatHarnessTest.searchAfterRemainingToolIsRankedByTheRemainingBudget` |
| 11.4 Filter nie überstimmt | Reranking erst nach den Filtern | `RetrievalServiceTest`, `AllergenFilterTest` |
| 11.5 Top 3 bis 5 | Retrieval 5, Tool 3 | `RecipeSearchServiceTest` |
| 11.6 ID, Score, Begründung | `RecipeToolResult.score/reason`, Trace `RecipeHit.rank/reason` | `RecipeSearchServiceTest.toolResultContainsScoreAndReason`, `ChatHarnessTest` |

## Strukturierte Filter

Hinweis: Seit der Umstellung auf den Harness nimmt `/api/chat` das Feld `filters` nicht mehr an.
`RecipeFilters` und `RecipeHardFilter` bleiben unverändert und werden über `RetrievalRequest`
bzw. `RetrievalService.searchTerms(...)` übergeben. Das folgende Format beschreibt die Filter
selbst (früherer API-Vertrag).

```json
{
  "message": "rice",
  "pantry": [],
  "filters": {
    "diet": "VEGAN",
    "calories": { "min": 200, "max": 500 },
    "protein": { "min": 20 },
    "carbs": { "max": 60 },
    "fat": { "max": 15 },
    "maxMinutes": 30
  }
}
```

Alle Filter und einzelne Grenzen sind optional. Bestehende Anfragen ohne `filters`
funktionieren weiter. Grenzen sind inklusive und werden mit UND kombiniert.
Nährwerte werden direkt mit den gespeicherten Werten verglichen: Kalorien in kcal,
Makronährstoffe in g. Die Werte gelten pro Portion (von Kerstin für den Import bestätigt);
der Filter rechnet sie nicht um.

`diet` erlaubt `VEGETARIAN` oder `VEGAN`. Die Prüfung verwendet vorhandene
Food.com-Tags: `vegan` erfüllt beide Anforderungen, `vegetarian` nur die vegetarische.
Fehlt ein passendes Tag, wird das Rezept ausgeschlossen.

Die Tags sind nicht immer richtig: In der Datenbank enthalten z. B. als `vegetarian`
getaggte Rezepte Hühnerbrühe und als `vegan` getaggte Rezepte Butter, Milch, Ei oder Honig.
Deshalb werden zusätzlich die Zutaten geprüft:

- Fleisch und Fisch (z. B. `chicken`, `beef`, `bacon`, `fish`, `anchovy`) schließen
  vegetarische und vegane Rezepte aus, außer der Zutatenname kennzeichnet Ersatz
  (`vegetarian bacon`, `soy chorizo`).
- Tierische Produkte (z. B. `egg`, `milk`, `butter`, `cheese`, `cream`, `honey`) schließen
  vegane Rezepte aus, außer der Name kennzeichnet ein Pflanzenprodukt (`coconut milk`,
  `peanut butter`, `cream of tartar`).

Die Wortlisten stehen in `RecipeHardFilter`. Die Prüfung ergänzt das Tag, ersetzt es aber
nicht: Ohne Tag bleibt ein Rezept ausgeschlossen. Versteckte tierische Bestandteile, etwa
Sardellen in `worcestershire sauce` oder Milch in Schokolade, erkennt sie nicht.

Fehlen Werte für einen aktiven Nährwert- oder Zeitfilter, wird das Rezept ausgeschlossen.
Negative oder nicht endliche Grenzwerte, vertauschte Unter-/Obergrenzen und negative
Zeitlimits werden mit HTTP 400 abgelehnt. Die Filter greifen vor Ranking und Ergebnislimit.
Wenn kein Treffer übrig bleibt, wird die bestehende Antwort ohne Rezeptkarten und ohne
Modellaufruf verwendet. Einschränkungen werden nicht gelockert.

Die Filter werden aktuell nur als strukturierte API-Felder ausgewertet. Eine Ableitung
aus Freitext und die Eingabe im Frontend sind noch nicht angebunden.

## Allergene (AC-09.1, AC-09.7)

Die Allergene hängen an den **Zutaten**, nicht an den Rezepten (Kerstins Import, #27):
`rezeptplaner.ingredient_allergen` (Zutat, Allergen, Quelle `llm` oder `manual`) und
`rezeptplaner.ingredient.allergens_checked_at` (wann die Zutat geprüft wurde). Die Codes der
14 EU-Allergene stehen in `rezeptplaner.allergen` und sind dieselben wie im Frontend.

Filter: `RecipeFilters.allergens` enthält Codes wie `"peanuts"`. Unbekannte Codes ergeben HTTP 400,
damit ein Tippfehler nicht still dazu führt, dass ein Allergen nicht geprüft wird.

**Regel (AC-09.7):** Ein Rezept wird ausgeschlossen, wenn mindestens eine seiner Zutaten

1. eines der ausgeschlossenen Allergene hat **oder**
2. noch nicht auf Allergene geprüft ist (`allergens_checked_at is null`).

"Kein Eintrag in `ingredient_allergen`" gilt also nur bei geprüften Zutaten als allergenfrei.
Die Abfrage steht in `JdbcAllergenData` (SQL, weil die JPA-Entities die Allergene nicht abbilden).
Der `RetrievalService` fragt sie einmal pro Suche ab, nur wenn es relevante Rezepte und Allergenfilter
gibt, und wendet sie wie alle harten Filter **vor** Reranking und Limit an (AC-09.5, AC-11.4).
Schließen die Allergene alle relevanten Rezepte aus, lautet das Ergebnis `FILTERS_EXCLUDED_ALL`
(AC-09.6, AC-12.1).

Datenstand am 9.12.2026 (Supabase, nur lesend geprüft): alle 2.612 Zutaten sind geprüft
(861 Zuordnungen aus der LLM-Übereinstimmung, 325 manuell). Ausgeschlossene Rezepte von 2.000
pro Allergen: milk 1.260, gluten 1.095, eggs 566, celery 379, sulphites 308, mustard 271,
soy 230, tree_nuts 190, fish 185, crustaceans 94, sesame 66, peanuts 57, molluscs 23, lupin 0.
Stichprobe: `butter` → milk, `soy sauce` → gluten + soy, `worcestershire sauce` → fish,
`white wine` → sulphites, `rice` und `water` ohne Allergen.

Grenzen: Die Zuordnung beruht auf Zutatennamen; was ein Produkt tatsächlich enthält, kann abweichen.
Die App darf deshalb keine Garantie für Allergiker geben (Hinweis im UI).

## Filter aus dem Nutzerprofil

`ProfileFilters.forUser(userId)` baut die harten Filter aus Luisas Tabellen (#29):

- `user_profile.diet`: `none` → kein Filter, `vegetarian`/`vegan` → `Diet`. Ein unbekannter Wert ist ein Fehler.
- `user_allergen` → Allergen-Codes.
- Kalorien und Makros im Profil sind **Tagesziele**, keine Grenze pro Rezept. Sie werden nicht als Filter
  übernommen, sondern gehören als Restbudget ins Reranking (US-11).

Angebunden seit #32: Der `ChatHarness` ruft `ProfileFilters.forUser(...)` mit der User-ID aus der Session
auf und gibt die Filter an das Tool `search_recipes` weiter (siehe "Anbindung an den Harness").

## Stand der Akzeptanzkriterien US-09

| AC | Umsetzung | Test |
| --- | --- | --- |
| 09.1 Allergene nie im Ergebnis | `JdbcAllergenData`, `RetrievalService` | `AllergenFilterTest` |
| 09.2 Vegetarisch/vegan | `RecipeHardFilter` (Tag + Zutatenprüfung) | `RecipeHardFilterTest` |
| 09.3 Kalorien/Makros | `RecipeFilters.Range`; Basis pro Portion (von Kerstin bestätigt, 10.12.2026) | `RecipeHardFilterTest` |
| 09.4 Zubereitungszeit | `RecipeHardFilter` | `RecipeHardFilterTest` |
| 09.5 Alle Filter zusammen, ohne Lockerung | `RetrievalService` vor dem Reranking | `AllergenFilterTest`, `RetrievalServiceTest` |
| 09.6 Kein Treffer → leere Menge | `RetrievalOutcome.FILTERS_EXCLUDED_ALL` | `AllergenFilterTest`, `RecipeHardFilterTest` |
| 09.7 Unsichere Daten konservativ | Regel oben (`allergens_checked_at is null` → ausgeschlossen) | `AllergenFilterTest` (SQL-Text), Datenprüfung oben |

Offen für den Abschluss von #10: ein Trace eines echten Chat-Laufs mit Profilfiltern
(`traces/chat.jsonl` enthält noch keinen Lauf mit `filters`).

## Offene Abhängigkeiten

- #5 / US-04 (Kerstin): normalisierte Allergendaten. Mit #27 vorhanden, siehe "Allergene".
- #6 / US-05 (Kerstin): Embeddings, pgvector und Volltextindex für #11.
- #7 / US-06 (Luisa): Profil und Vorrat als Quelle für strukturierte Filter.
- #8 / US-07 (Luisa): Suchoberfläche und Anbindung an den API-Vertrag.
- #17–#20: gemeinsame Aufgaben zu Golden Dataset, Evaluation, Tracing und Integration.

Die Suche lädt für den kleinen Prototyp weiterhin alle Rezepte. Die Verlagerung in
die Datenbanksuche folgt mit #11; die verbindlichen Filter müssen dort erhalten bleiben.

## Tests

Im Backend-Verzeichnis:

```sh
./mvnw -Dtest='RecipeHardFilterTest,RecipeRelevanceTest,RecipeRerankerTest,RetrievalServiceTest,RecipeSearchServiceTest,AllergenFilterTest,ProfileFiltersTest' test
```

Die Tests benötigen weder Datenbank noch Gemini.

- `RecipeHardFilterTest`: Grenzen, unbekannte Werte, Ernährungsformen, kombinierte Filter,
  JSON-Format der Filter, Filter vor dem Ergebnislimit, keine Lockerung bei leerem Ergebnis.
- `RecipeRelevanceTest`: 60-%-Grenze, ganze Wörter, Plurale, mehrfach vorkommende Zutaten.
- `RecipeRerankerTest`: Formel mit nachgerechneten Werten, weggelassene Teilnoten, Budget,
  Salz/Pfeffer/Wasser, Reihenfolge.
- `AllergenFilterTest`: Allergene ausgeschlossen, Kombination mit Diät und Zeit, leeres Ergebnis mit
  Grund, keine Abfrage ohne Allergenfilter, Validierung der Codes, SQL-Aufruf.
- `ProfileFiltersTest`: Diät und Allergene aus dem Profil, Tagesziele sind keine Grenzen.
- `RetrievalServiceTest`: alle vier Outcomes, Reihenfolge, Limit, Score und Begründung,
  Vorrats-Fallback, Einfluss von Vorrat und Budget; `searchTerms` mit Wortgruppen.
- `RecipeSearchServiceTest`: das Tool `search_recipes` nutzt die Retrieval-Regeln
  (Schwelle, ganze Wörter, Wortgruppen, höchstens 3 Rezepte), fehlende Zutaten auf der Karte,
  und ein Durchlauf Modell → Tool → Retrieval → Rezeptkarte mit gemocktem LLM.

Die früheren MockMvc-Tests (`ChatFilteringApiTest`) prüften den `ChatService` und das Feld
`filters` in `/api/chat`. Beides gibt es in `main` nicht mehr; die fachlichen Prüfungen sind in
den Tests oben enthalten. HTTP 400 bei ungültigen Filtern wird wieder getestet, sobald Filter
erneut über die API kommen.
