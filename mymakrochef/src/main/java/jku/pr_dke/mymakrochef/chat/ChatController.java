package jku.pr_dke.mymakrochef.chat;

import jakarta.servlet.http.HttpServletRequest;
import jku.pr_dke.mymakrochef.auth.AuthService;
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
    private final AuthService authService;

    public ChatController(ChatHarness harness, AuthService authService) {
        this.harness = harness;
        this.authService = authService;
    }

    @PostMapping("/chat")
    public ChatResponse chat(@RequestBody ChatRequest request, HttpServletRequest httpRequest) {
        return harness.handle(request, authService.userIdOrNull(httpRequest));
    }
}
