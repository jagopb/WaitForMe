package org.goofert.waitforme;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.logging.Logger;

/**
 * Sends optional Discord webhook notifications asynchronously using Java's built-in HttpClient.
 */
public final class DiscordWebhookService {

    private static final Duration TIMEOUT = Duration.ofSeconds(10);

    private final Logger logger;
    private final HttpClient httpClient;

    public DiscordWebhookService(Logger logger) {
        this.logger = logger;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(TIMEOUT)
                .build();
    }

    /**
     * Sends a plain-content Discord webhook message asynchronously.
     */
    public void sendAsync(String rawUrl, String content) {
        if (rawUrl == null || rawUrl.isBlank() || content == null || content.isBlank()) {
            return;
        }

        URI uri;
        try {
            uri = URI.create(rawUrl.trim());
            String scheme = uri.getScheme();
            if (scheme == null || (!scheme.equalsIgnoreCase("https") && !scheme.equalsIgnoreCase("http"))) {
                logger.warning("Invalid Discord webhook URL (must use http or https): " + rawUrl);
                return;
            }
        } catch (IllegalArgumentException ex) {
            logger.warning("Invalid Discord webhook URL: " + ex.getMessage());
            return;
        }

        String jsonPayload = "{\"content\":\"" + escapeJson(content) + "\"}";
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(TIMEOUT)
                .header("Content-Type", "application/json")
                .header("User-Agent", "WaitForMe-PaperPlugin")
                .POST(HttpRequest.BodyPublishers.ofString(jsonPayload))
                .build();

        httpClient.sendAsync(request, HttpResponse.BodyHandlers.discarding())
                .whenComplete((response, throwable) -> {
                    if (throwable != null) {
                        logger.warning("Failed to send Discord webhook: " + throwable.getMessage());
                    } else if (response.statusCode() < 200 || response.statusCode() >= 300) {
                        logger.warning("Discord webhook returned HTTP " + response.statusCode());
                    }
                });
    }

    private static String escapeJson(String input) {
        StringBuilder sb = new StringBuilder(input.length() + 16);
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.toString();
    }
}
