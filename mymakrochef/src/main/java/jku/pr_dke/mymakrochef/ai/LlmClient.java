package jku.pr_dke.mymakrochef.ai;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jku.pr_dke.mymakrochef.config.LlmProperties;
import jku.pr_dke.mymakrochef.config.LlmProperties.Provider;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Schickt einen Prompt an die Anbieter aus llm.properties. Alle Anbieter sprechen die
 * OpenAI-kompatible Schnittstelle (POST {base-url}/chat/completions).
 * Schlägt ein Modell fehl, z. B. wegen 503 oder 429, wird es für die Cooldown-Zeit übersprungen
 * und das nächste Modell bzw. der nächste Anbieter probiert.
 */
@Component
public class LlmClient {

    private final LlmProperties properties;
    private final Map<String, RestClient> clients = new ConcurrentHashMap<>();
    private final Map<String, Instant> cooldownUntil = new ConcurrentHashMap<>();

    public LlmClient(LlmProperties properties) {
        this.properties = properties;
    }

    /** Kurzform für einen einzelnen Aufruf mit System- und Benutzer-Prompt. */
    public LlmResult ask(String systemPrompt, String userPrompt) {
        return chat(List.of(LlmMessage.system(systemPrompt), LlmMessage.user(userPrompt)));
    }

    /** Schickt den ganzen bisherigen Kontext (alle Nachrichten in Reihenfolge) an das erste verfügbare Modell. */
    public LlmResult chat(List<LlmMessage> messages) {
        return chat(messages, List.of());
    }

    /** Wie chat(messages), das Modell darf aber die übergebenen Tools aufrufen. */
    public LlmResult chat(List<LlmMessage> messages, List<ToolDefinition> tools) {
        if (messages == null || messages.isEmpty()) {
            throw new IllegalArgumentException("messages darf nicht leer sein");
        }
        if (properties.providers() == null || properties.providers().isEmpty()) {
            throw new IllegalStateException("llm.providers ist leer, ist llm.properties importiert?");
        }
        RuntimeException lastError = null;
        for (Provider provider : properties.providers()) {
            for (String model : modelsOf(provider)) {
                String key = provider.name() + "/" + model;
                Instant until = cooldownUntil.get(key);
                if (until != null && Instant.now().isBefore(until)) {
                    continue;
                }
                try {
                    LlmResult result = call(provider, model, messages, tools);
                    cooldownUntil.remove(key);
                    System.out.println("[LLM] Antwort von " + key + (result.toolCalls().isEmpty() ? ""
                            : ", Tools: " + result.toolCalls().stream()
                                    .map(call -> call.name() + call.arguments()).toList()));
                    return result;
                } catch (RuntimeException e) {
                    System.out.println("[LLM] " + key + " fehlgeschlagen: " + errorText(e));
                    cooldownUntil.put(key, Instant.now().plus(properties.defaultCooldown()));
                    lastError = e;
                }
            }
        }
        throw new IllegalStateException("Kein LLM-Anbieter verfügbar: "
                + (lastError == null ? "alle Modelle im Cooldown" : errorText(lastError)), lastError);
    }

    /**
     * Fehlermeldung mit der eigentlichen Ursache. Läuft z. B. das Timeout ab, während die Antwort
     * noch gelesen wird, meldet Spring nur "Error while extracting response", die Ursache ist "closed".
     */
    private static String errorText(RuntimeException e) {
        Throwable cause = NestedExceptionUtils.getMostSpecificCause(e);
        return cause == e ? e.getMessage() : e.getMessage() + " (Ursache: " + cause + ")";
    }

    /** Erst das Hauptmodell, danach die Fallback-Modelle des Anbieters. */
    private List<String> modelsOf(Provider provider) {
        List<String> models = new ArrayList<>();
        models.add(provider.model());
        if (provider.fallbackModels() != null) {
            models.addAll(provider.fallbackModels());
        }
        return models;
    }

    private LlmResult call(Provider provider, String model, List<LlmMessage> messages, List<ToolDefinition> tools) {
        RestClient client = clients.computeIfAbsent(provider.name(), name -> buildClient(provider));
        // HashMap statt Map.of, weil Map.of keine fehlenden Felder erlaubt
        Map<String, Object> body = new HashMap<>();
        body.put("model", model);
        body.put("messages", messages.stream().map(LlmClient::toApi).toList());
        if (tools != null && !tools.isEmpty()) {
            body.put("tools", tools.stream().map(LlmClient::toApi).toList());
        }
        ChatCompletion completion = client.post()
                .uri(provider.baseUrl() + "/chat/completions")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + provider.apiKey())
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(ChatCompletion.class);

        if (completion == null || completion.choices() == null || completion.choices().isEmpty()
                || completion.choices().get(0).message() == null) {
            throw new IllegalStateException("leere Antwort von " + provider.name() + "/" + model);
        }
        Message message = completion.choices().get(0).message();
        List<ToolCall> toolCalls = message.toolCalls() == null ? List.of() : message.toolCalls().stream()
                .map(call -> new ToolCall(call.id(), call.function().name(), call.function().arguments(),
                        call.extraContent()))
                .toList();
        // strip(): manche Modelle beginnen die Antwort mit Leerzeilen
        String content = message.content() == null ? null : message.content().strip();
        // Leer ist nur ein Fehler, wenn das Modell auch kein Tool aufrufen will
        if (toolCalls.isEmpty() && (content == null || content.isBlank())) {
            throw new IllegalStateException("leere Antwort von " + provider.name() + "/" + model);
        }
        Usage usage = completion.usage();
        return new LlmResult(content, provider.name() + "/" + model,
                usage == null ? null : usage.promptTokens(),
                usage == null ? null : usage.completionTokens(), toolCalls);
    }

    /** Eine Nachricht im JSON-Format der API. */
    static Map<String, Object> toApi(LlmMessage message) {
        Map<String, Object> json = new HashMap<>();
        json.put("role", message.role().apiName());
        if (message.content() != null) {
            json.put("content", message.content());
        }
        if (message.toolCallId() != null) {
            json.put("tool_call_id", message.toolCallId());
        }
        if (message.toolCalls() != null && !message.toolCalls().isEmpty()) {
            json.put("tool_calls", message.toolCalls().stream().map(LlmClient::toApi).toList());
        }
        return json;
    }

    /**
     * Ein Tool-Aufruf im JSON-Format der API. extra_content (bei Gemini die thought_signature)
     * wird unverändert zurückgeschickt, sonst lehnt Gemini die nächste Runde mit 400 ab.
     */
    private static Map<String, Object> toApi(ToolCall call) {
        Map<String, Object> json = new HashMap<>();
        json.put("id", call.id());
        json.put("type", "function");
        json.put("function", Map.of("name", call.name(), "arguments", call.arguments()));
        if (call.extraContent() != null && !call.extraContent().isEmpty()) {
            json.put("extra_content", call.extraContent());
        }
        return json;
    }

    /** Eine Tool-Beschreibung im JSON-Format der API. */
    private static Map<String, Object> toApi(ToolDefinition tool) {
        return Map.of("type", "function", "function", Map.of(
                "name", tool.name(),
                "description", tool.description(),
                "parameters", tool.parameters()));
    }

    /** Ein eigener Client pro Anbieter, damit jeder sein eigenes Timeout bekommt. */
    private RestClient buildClient(Provider provider) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(provider.timeout())
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(provider.timeout());
        return RestClient.builder().requestFactory(requestFactory).build();
    }

    // Nur die Felder der OpenAI-Antwort, die gebraucht werden

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record ChatCompletion(List<Choice> choices, Usage usage) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Choice(Message message) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Message(String content, @JsonProperty("tool_calls") List<RawToolCall> toolCalls) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record RawToolCall(String id, RawFunction function,
                               @JsonProperty("extra_content") Map<String, Object> extraContent) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record RawFunction(String name, String arguments) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Usage(@JsonProperty("prompt_tokens") Integer promptTokens,
                         @JsonProperty("completion_tokens") Integer completionTokens) {}
}