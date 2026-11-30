package jku.pr_dke.mymakrochef.ingestion.allergen;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Lädt die Allergen-Antworten der LLMs in die Datenbank.
 * <ul>
 *   <li>check: prüft nur die Antwortdateien und zählt Übereinstimmungen. Keine Datenbank.</li>
 *   <li>llm: Zutaten, bei denen alle Modelle gleich antworten, werden mit source='llm' gespeichert.
 *       Die übrigen kommen nach disagreements.csv, dort trägt man in der Spalte final die Entscheidung ein.</li>
 *   <li>manual: speichert die ausgefüllten final-Werte aus disagreements.csv mit source='manual'.
 *       Danach werden diese Zeilen an manual_checked.csv angehängt, in disagreements.csv bleiben nur die offenen.</li>
 * </ul>
 * Schon geprüfte Zutaten (allergens_checked_at gesetzt) werden übersprungen, jeder Modus darf mehrmals laufen.
 * <p>
 * Programmargumente: {@code check|llm|manual <Datenordner>}, Umgebungsvariablen: DB_URL, DB_USER, DB_PASSWORD
 */
public class AllergenImporter {

    private static final List<String> MODELS = List.of("chatgpt", "claude", "gemini");
    private static final Set<String> CODES = Set.of("gluten", "crustaceans", "eggs", "fish", "peanuts", "soy",
            "milk", "tree_nuts", "celery", "mustard", "sesame", "sulphites", "lupin", "molluscs");
    private static final String DISAGREEMENTS = "disagreements.csv";
    private static final String MANUAL_DONE = "manual_checked.csv";
    private static final String DISAGREEMENTS_HEADER = "ingredient_id;name;chatgpt;claude;gemini;final";
    private static final String NONE = "none";

    private record Ingredient(int id, String name) {}

    public static void main(String[] args) throws IOException, SQLException {
        if (args.length != 2) {
            System.err.println("Aufruf: AllergenImporter check|llm|manual <Datenordner>");
            System.exit(1);
        }
        Path dir = Path.of(args[1]);
        switch (args[0]) {
            case "check" -> runLlm(dir, false);
            case "llm" -> runLlm(dir, true);
            case "manual" -> runManual(dir);
            default -> {
                System.err.println("Unbekannter Modus '" + args[0] + "'. Erlaubt sind: check, llm oder manual");
                System.exit(1);
            }
        }
    }

    /** Modus check und llm: alle Antwortdateien lesen, vergleichen, bei llm speichern. */
    private static void runLlm(Path dir, boolean write) throws IOException, SQLException {
        Path disagreementsFile = dir.resolve(DISAGREEMENTS);
        if (write && Files.exists(disagreementsFile)) {
            throw new IllegalStateException(disagreementsFile + " gibt es schon. Damit eingetragene"
                    + " Entscheidungen nicht verloren gehen, die Datei zuerst umbenennen");
        }

        // Erst alles lesen und prüfen. Ist eine Datei fehlerhaft, wird nichts gespeichert.
        List<Ingredient> ingredients = new ArrayList<>();
        Map<String, Map<Integer, Set<String>>> answers = new HashMap<>();
        for (String model : MODELS) {
            answers.put(model, new HashMap<>());
        }
        for (int part = 1; Files.exists(dir.resolve("ingredients_part" + part + ".csv")); part++) {
            List<Ingredient> input = readInput(dir.resolve("ingredients_part" + part + ".csv"));
            ingredients.addAll(input);
            for (String model : MODELS) {
                answers.get(model).putAll(readAnswer(dir.resolve(model + "_part" + part + ".csv"), input));
            }
        }
        if (ingredients.isEmpty()) {
            throw new IllegalStateException("Keine ingredients_part1.csv in " + dir);
        }

        // Vergleich als Menge: "milk,eggs" und "eggs,milk" sind gleich.
        Map<Integer, Set<String>> agreed = new LinkedHashMap<>();
        List<Ingredient> disagreed = new ArrayList<>();
        for (Ingredient ingredient : ingredients) {
            Set<String> first = answers.get(MODELS.getFirst()).get(ingredient.id());
            boolean allSame = MODELS.stream().allMatch(m -> answers.get(m).get(ingredient.id()).equals(first));
            if (allSame) {
                agreed.put(ingredient.id(), first);
            } else {
                disagreed.add(ingredient);
            }
        }
        long agreedNone = agreed.values().stream().filter(Set::isEmpty).count();
        System.out.println(ingredients.size() + " Zutaten gelesen, alle Dateien gültig");
        System.out.println("einig: " + agreed.size() + " (davon ohne Allergen: " + agreedNone
                + "), uneinig: " + disagreed.size());
        if (!write) {
            System.out.println("Modus check: nichts gespeichert");
            return;
        }

        try (Connection connection = connect()) {
            connection.setAutoCommit(false);
            try {
                Set<Integer> unchecked = loadUncheckedIds(connection);
                agreed.keySet().retainAll(unchecked);
                disagreed.removeIf(ingredient -> !unchecked.contains(ingredient.id()));
                saveAll(connection, agreed, "llm");
                connection.commit();
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            }
        }
        writeDisagreements(disagreementsFile, disagreed, answers);
        System.out.println(agreed.size() + " Zutaten mit source='llm' gespeichert");
        System.out.println(disagreed.size() + " Zutaten nach " + disagreementsFile + " geschrieben");
    }

    /** Modus manual: ausgefüllte final-Werte speichern, leere überspringen. */
    private static void runManual(Path dir) throws IOException, SQLException {
        Path file = dir.resolve(DISAGREEMENTS);
        List<String> lines = readLines(file);
        if (lines.isEmpty() || !lines.getFirst().equals(DISAGREEMENTS_HEADER)) {
            throw new IllegalStateException(file + ": Kopfzeile muss " + DISAGREEMENTS_HEADER + " sein");
        }
        Map<Integer, Set<String>> decisions = new LinkedHashMap<>();
        int open = 0;
        List<String> doneLines = new ArrayList<>();
        List<String> openLines = new ArrayList<>();
        for (int n = 1; n < lines.size(); n++) {
            String[] fields = lines.get(n).split(";", -1);
            if (fields.length != 6) {
                throw new IllegalStateException(file + " Zeile " + (n + 1) + ": erwartet 6 Spalten, gefunden "
                        + fields.length);
            }
            String decision = fields[5].trim();
            if (decision.isEmpty()) {
                open++;
                openLines.add(lines.get(n));
                continue;
            }
            doneLines.add(lines.get(n));
            Set<String> codes = decision.equals(NONE) ? Set.of() : parseCodes(decision, file, n + 1);
            decisions.put(Integer.parseInt(fields[0].trim()), codes);
        }

        int filledIn = decisions.size();
        try (Connection connection = connect()) {
            connection.setAutoCommit(false);
            try {
                decisions.keySet().retainAll(loadUncheckedIds(connection));
                saveAll(connection, decisions, "manual");
                connection.commit();
            } catch (SQLException | RuntimeException e) {
                connection.rollback();
                throw e;
            }
        }
        moveDone(dir.resolve(MANUAL_DONE), file, doneLines, openLines);
        System.out.println(decisions.size() + " Zutaten mit source='manual' gespeichert, "
                + (filledIn - decisions.size()) + " waren schon gespeichert, " + open + " noch ohne final");
        System.out.println(doneLines.size() + " Zeilen nach " + MANUAL_DONE + " verschoben");
    }

    /** Hängt die erledigten Zeilen an manual_checked.csv an und lässt in disagreements.csv nur die offenen. */
    private static void moveDone(Path doneFile, Path disagreementsFile, List<String> doneLines,
                                 List<String> openLines) throws IOException {
        if (doneLines.isEmpty()) {
            return;
        }
        List<String> append = new ArrayList<>();
        if (!Files.exists(doneFile)) {
            append.add(DISAGREEMENTS_HEADER);
        }
        append.addAll(doneLines);
        Files.write(doneFile, append, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);

        List<String> remaining = new ArrayList<>();
        remaining.add(DISAGREEMENTS_HEADER);
        remaining.addAll(openLines);
        Files.write(disagreementsFile, remaining, StandardCharsets.UTF_8);
    }

    /** Liest eine Exportdatei ingredients_partN.csv. */
    private static List<Ingredient> readInput(Path file) throws IOException {
        List<String> lines = readLines(file);
        if (lines.isEmpty() || !lines.getFirst().equals("ingredient_id;name")) {
            throw new IllegalStateException(file + ": falsche Kopfzeile");
        }
        List<Ingredient> result = new ArrayList<>();
        for (String line : lines.subList(1, lines.size())) {
            String[] fields = line.split(";", 2);
            result.add(new Ingredient(Integer.parseInt(fields[0]), fields[1]));
        }
        return result;
    }

    /** Liest eine Antwortdatei. Sie muss genau die Zutaten der Eingabedatei enthalten, in derselben Reihenfolge. */
    private static Map<Integer, Set<String>> readAnswer(Path file, List<Ingredient> input) throws IOException {
        if (!Files.exists(file)) {
            throw new IllegalStateException(file + " fehlt");
        }
        List<String> lines = readLines(file);
        if (lines.isEmpty() || !lines.getFirst().equals("ingredient_id;name;allergens")) {
            throw new IllegalStateException(file + ": falsche Kopfzeile");
        }
        if (lines.size() - 1 != input.size()) {
            throw new IllegalStateException(file + ": " + (lines.size() - 1) + " Zeilen statt " + input.size());
        }
        Map<Integer, Set<String>> result = new HashMap<>();
        for (int n = 1; n < lines.size(); n++) {
            String line = lines.get(n);
            Ingredient expected = input.get(n - 1);
            int cut = line.lastIndexOf(';');
            if (cut < 0 || !line.substring(0, cut).equals(expected.id() + ";" + expected.name())) {
                throw new IllegalStateException(file + " Zeile " + (n + 1) + ": erwartet "
                        + expected.id() + ";" + expected.name() + ", gefunden " + line);
            }
            result.put(expected.id(), parseCodes(line.substring(cut + 1), file, n + 1));
        }
        return result;
    }

    /** "milk,eggs" wird zu {eggs, milk}. Leer heißt kein Allergen. Unbekannte Codes sind ein Fehler. */
    private static Set<String> parseCodes(String text, Path file, int lineNo) {
        Set<String> codes = new TreeSet<>();
        for (String code : text.split(",")) {
            String trimmed = code.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (!CODES.contains(trimmed)) {
                throw new IllegalStateException(file + " Zeile " + lineNo + ": unbekannter Code " + trimmed);
            }
            codes.add(trimmed);
        }
        return codes;
    }

    /** Liest eine Textdatei. BOM, Windows-Zeilenenden und Leerzeilen am Ende werden entfernt. */
    private static List<String> readLines(Path file) throws IOException {
        String text = Files.readString(file, StandardCharsets.UTF_8).replace("﻿", "").replace("\r", "");
        List<String> lines = new ArrayList<>(List.of(text.split("\n")));
        while (!lines.isEmpty() && lines.getLast().isBlank()) {
            lines.removeLast();
        }
        return lines;
    }

    /** Schreibt disagreements.csv. "none" heißt: dieses Modell hat kein Allergen gefunden. final bleibt leer. */
    private static void writeDisagreements(Path file, List<Ingredient> disagreed,
                                           Map<String, Map<Integer, Set<String>>> answers) throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add(DISAGREEMENTS_HEADER);
        for (Ingredient ingredient : disagreed) {
            StringBuilder line = new StringBuilder(ingredient.id() + ";" + ingredient.name());
            for (String model : MODELS) {
                Set<String> codes = answers.get(model).get(ingredient.id());
                line.append(';').append(codes.isEmpty() ? NONE : String.join(",", codes));
            }
            lines.add(line.append(';').toString());
        }
        Files.write(file, lines, StandardCharsets.UTF_8);
    }

    /** Alle Zutaten, deren Allergene noch nicht geprüft sind. */
    private static Set<Integer> loadUncheckedIds(Connection connection) throws SQLException {
        Set<Integer> ids = new HashSet<>();
        try (PreparedStatement select = connection.prepareStatement(
                     "select ingredient_id from rezeptplaner.ingredient where allergens_checked_at is null");
             ResultSet result = select.executeQuery()) {
            while (result.next()) {
                ids.add(result.getInt("ingredient_id"));
            }
        }
        return ids;
    }

    /** Speichert die Allergene je Zutat und setzt allergens_checked_at, auch bei Zutaten ohne Allergen. */
    private static void saveAll(Connection connection, Map<Integer, Set<String>> decisions, String source)
            throws SQLException {
        Map<String, Integer> allergenIds = new HashMap<>();
        try (PreparedStatement select = connection.prepareStatement(
                     "select code, allergen_id from rezeptplaner.allergen");
             ResultSet result = select.executeQuery()) {
            while (result.next()) {
                allergenIds.put(result.getString("code"), result.getInt("allergen_id"));
            }
        }
        if (!allergenIds.keySet().equals(CODES)) {
            throw new IllegalStateException("Tabelle allergen passt nicht zu den 14 Codes: " + allergenIds.keySet());
        }

        // Als Batch, damit nicht jede Zeile einzeln zu Supabase geschickt wird.
        try (PreparedStatement insert = connection.prepareStatement(
                     "insert into rezeptplaner.ingredient_allergen (ingredient_id, allergen_id, source) values (?, ?, ?)");
             PreparedStatement update = connection.prepareStatement(
                     "update rezeptplaner.ingredient set allergens_checked_at = now() where ingredient_id = ?")) {
            for (Map.Entry<Integer, Set<String>> entry : decisions.entrySet()) {
                for (String code : entry.getValue()) {
                    insert.setInt(1, entry.getKey());
                    insert.setInt(2, allergenIds.get(code));
                    insert.setString(3, source);
                    insert.addBatch();
                }
                update.setInt(1, entry.getKey());
                update.addBatch();
            }
            insert.executeBatch();
            update.executeBatch();
        }
    }

    private static Connection connect() throws SQLException {
        return DriverManager.getConnection(requireEnv("DB_URL"), requireEnv("DB_USER"), requireEnv("DB_PASSWORD"));
    }

    private static String requireEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Umgebungsvariable " + name + " fehlt");
        }
        return value;
    }
}
