package jku.pr_dke.mymakrochef.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.UUID;

@Service
public class AuthService {

    private final RestClient restClient;

    public AuthService(
            @Value("${supabase.url}") String url,
            @Value("${supabase.publishable-key}") String key) {

        this.restClient = RestClient.builder()
                .baseUrl(url + "/auth/v1")
                .defaultHeader("apikey", key)
                .build();
    }

    public UUID userId(HttpServletRequest request) {

        HttpSession session = request.getSession(false);

        if (session == null) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED);
        }

        synchronized (session) {

            String accessToken = (String)
                    session.getAttribute("accessToken");

            String refreshToken = (String)
                    session.getAttribute("refreshToken");

            if (accessToken == null || refreshToken == null) {
                throw new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED);
            }

            try {
                return getUserId(accessToken);

            } catch (RestClientResponseException e) {

                if (e.getStatusCode().value() != 401) {
                    throw new ResponseStatusException(
                            HttpStatus.BAD_GATEWAY,
                            "Authentication service unavailable.");
                }

                try {
                    Map<?, ?> data =
                            refreshSession(refreshToken);

                    if (data == null ||
                            data.get("access_token") == null ||
                            data.get("refresh_token") == null) {

                        session.invalidate();

                        throw new ResponseStatusException(
                                HttpStatus.UNAUTHORIZED);
                    }

                    String newAccessToken =
                            data.get("access_token").toString();

                    session.setAttribute(
                            "accessToken", newAccessToken);

                    session.setAttribute(
                            "refreshToken", data.get("refresh_token"));

                    return getUserId(newAccessToken);

                } catch (RestClientResponseException refreshError) {

                    if (refreshError.getStatusCode().is4xxClientError()) {
                        session.invalidate();

                        throw new ResponseStatusException(
                                HttpStatus.UNAUTHORIZED,
                                "Session expired.");
                    }

                    throw new ResponseStatusException(
                            HttpStatus.BAD_GATEWAY,
                            "Authentication service unavailable.");
                }
            }
        }
    }

    public UUID userIdOrNull(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null || session.getAttribute("accessToken") == null) {
            return null;
        }
        return userId(request);
    }

    public void register(String email, String password) {

        restClient.post()
                .uri("/signup")
                .body(Map.of(
                        "email", email,
                        "password", password
                ))
                .retrieve()
                .toBodilessEntity();
    }

    public Map login(String email, String password) {

        return restClient.post()
                .uri("/token?grant_type=password")
                .body(Map.of(
                        "email", email,
                        "password", password
                ))
                .retrieve()
                .body(Map.class);
    }

    public java.util.UUID getUserId(String accessToken) {

        Map<?, ?> user = restClient.get()
                .uri("/user")
                .header("Authorization", "Bearer " + accessToken)
                .retrieve()
                .body(Map.class);

        if (user == null || user.get("id") == null) {
            throw new IllegalStateException(
                    "User could not be authenticated."
            );
        }

        return java.util.UUID.fromString(
                user.get("id").toString()
        );
    }

    public Map refreshSession(String refreshToken) {

        return restClient.post()
                .uri("/token?grant_type=refresh_token")
                .body(Map.of(
                        "refresh_token", refreshToken
                ))
                .retrieve()
                .body(Map.class);
    }

    public void logout(String accessToken) {

        restClient.post()
                .uri("/logout?scope=local")
                .header("Authorization", "Bearer " + accessToken)
                .retrieve()
                .toBodilessEntity();
    }
}