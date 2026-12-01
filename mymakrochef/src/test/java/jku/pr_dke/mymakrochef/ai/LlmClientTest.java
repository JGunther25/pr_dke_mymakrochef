package jku.pr_dke.mymakrochef.ai;

import com.sun.net.httpserver.HttpServer;
import jku.pr_dke.mymakrochef.config.LlmProperties;
import jku.pr_dke.mymakrochef.config.LlmProperties.Provider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Prüft LlmClient gegen einen kleinen lokalen HTTP-Server, der wie Gemini antwortet:
 * Die thought_signature eines Tool-Aufrufs muss in der nächsten Runde unverändert zurückgeschickt werden.
 */
class LlmClientTest {

    /** So liefert Gemini (OpenAI-kompatibel) einen Tool-Aufruf mit thought_signature. */
    private static final String GEMINI_TOOL_CALL = """
            {"choices":[{"message":{"role":"assistant","tool_calls":[{
              "id":"call_1","type":"function",
              "function":{"name":"search_recipes","arguments":"{\\"ingredients\\":[\\"eggs\\"]}"},
              "extra_content":{"google":{"thought_signature":"SIG_123"}}
            }]}}],"usage":{"prompt_tokens":50,"completion_tokens":10}}""";

    private static final String ANSWER = """
            {"choices":[{"message":{"role":"assistant","content":"Try the egg salad!"}}]}""";

    private HttpServer server;
    private final List<String> requestBodies = new ArrayList<>();
    private final List<String> responses = new ArrayList<>();

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/chat/completions", exchange -> {
            requestBodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] body = responses.remove(0).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private LlmClient client() {
        String baseUrl = "http://localhost:" + server.getAddress().getPort();
        Provider provider = new Provider("gemini", baseUrl, "test-key", "gemini-test", List.of(), Duration.ofSeconds(5));
        return new LlmClient(new LlmProperties(List.of(provider), Duration.ofSeconds(60)));
    }

    @Test
    void thoughtSignatureIsReadAndSentBackInTheNextRound() {
        responses.add(GEMINI_TOOL_CALL);
        responses.add(ANSWER);
        LlmClient client = client();
        ToolDefinition tool = new ToolDefinition("search_recipes", "search", Map.of("type", "object"));

        // Runde 1: Das Modell ruft das Tool auf, die Signatur wird mitgelesen
        List<LlmMessage> context = new ArrayList<>(List.of(LlmMessage.user("eggs?")));
        LlmResult first = client.chat(context, List.of(tool));
        assertThat(first.hasToolCalls()).isTrue();
        ToolCall call = first.toolCalls().get(0);
        assertThat(call.extraContent()).isEqualTo(Map.of("google", Map.of("thought_signature", "SIG_123")));

        // Runde 2: Tool-Aufruf und Ergebnis zurückschicken, die Signatur muss dabei sein
        context.add(LlmMessage.toolCalls(first.toolCalls()));
        context.add(LlmMessage.toolResult(call.id(), "- Egg Salad"));
        LlmResult second = client.chat(context, List.of(tool));

        assertThat(second.reply()).isEqualTo("Try the egg salad!");
        assertThat(requestBodies.get(1))
                .contains("\"extra_content\"")
                .contains("\"thought_signature\":\"SIG_123\"")
                .contains("\"tool_call_id\":\"call_1\"");
    }

    @Test
    void toolCallWithoutExtraContentSendsNoExtraField() {
        Map<String, Object> json = LlmClient.toApi(LlmMessage.toolCalls(List.of(new ToolCall("c1", "search_recipes", "{}"))));

        @SuppressWarnings("unchecked")
        Map<String, Object> call = ((List<Map<String, Object>>) json.get("tool_calls")).get(0);
        assertThat(call).containsKeys("id", "type", "function").doesNotContainKey("extra_content");
    }
}
