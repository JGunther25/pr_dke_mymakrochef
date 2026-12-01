package jku.pr_dke.mymakrochef.chat;

import jku.pr_dke.mymakrochef.dto.ChatRequest;
import jku.pr_dke.mymakrochef.dto.ChatResponse;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Nimmt die Chat-Nachricht des Frontends an und gibt Antworttext und passende Rezepte zurück.
 * Die eigentliche Arbeit macht der ChatHarness.
 */
@RestController
@RequestMapping("/api")
public class ChatController {

    private final ChatHarness harness;

    public ChatController(ChatHarness harness) {
        this.harness = harness;
    }

    @PostMapping("/chat")
    public ChatResponse chat(@RequestBody ChatRequest request) {
        return harness.handle(request);
    }
}
