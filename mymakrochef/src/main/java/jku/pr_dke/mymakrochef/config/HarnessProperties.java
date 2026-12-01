package jku.pr_dke.mymakrochef.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

/**
 * Grenzen für den Chat-Harness.
 *
 * @param maxIterations    wie viele Modell-Aufrufe eine Anfrage höchstens auslösen darf
 * @param maxMessageLength wie lang die Nachricht des Benutzers höchstens sein darf (Zeichen)
 */
@ConfigurationProperties("harness")
public record HarnessProperties(
        @DefaultValue("6") int maxIterations,
        @DefaultValue("1000") int maxMessageLength,
        @DefaultValue("20000") int maxTokens,
        @DefaultValue("30s") Duration maxDuration) {
}
