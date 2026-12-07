package com.zennbu.mineai;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

public final class ChatBackendClient {
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    public CompletableFuture<String> ask(String baseUrl, String token, UUID playerId,
                                          List<ConversationStore.Message> history) {
        JsonObject body = new JsonObject();
        body.addProperty("playerId", playerId.toString());
        JsonArray messages = new JsonArray();
        for (ConversationStore.Message message : history) {
            JsonObject item = new JsonObject();
            item.addProperty("role", message.role());
            item.addProperty("content", message.content());
            messages.add(item);
        }
        body.add("messages", messages);

        HttpRequest request = HttpRequest.newBuilder(endpoint(baseUrl, "/v1/chat"))
                .timeout(Duration.ofSeconds(50))
                .header("Authorization", "Bearer " + token)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();

        return http.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .thenApply(response -> {
                    JsonObject json = parse(response.body());
                    if (response.statusCode() < 200 || response.statusCode() >= 300) {
                        String message = json.has("error") ? json.get("error").getAsString() : "Backend request failed";
                        throw new IllegalStateException(message);
                    }
                    if (!json.has("reply")) throw new IllegalStateException("Backend returned no reply");
                    return json.get("reply").getAsString();
                });
    }

    public CompletableFuture<String> check(String baseUrl) {
        HttpRequest request = HttpRequest.newBuilder(endpoint(baseUrl, "/health"))
                .timeout(Duration.ofSeconds(10))
                .GET()
                .build();
        return http.sendAsync(request, HttpResponse.BodyHandlers.ofString())
                .thenApply(response -> {
                    if (response.statusCode() != 200) return "UNAVAILABLE";
                    JsonObject json = parse(response.body());
                    if (!json.has("aiConfigured") || !json.get("aiConfigured").getAsBoolean()) {
                        return "ONLINE - API KEY MISSING";
                    }
                    return "ONLINE";
                }).exceptionally(error -> "UNAVAILABLE");
    }

    private URI endpoint(String baseUrl, String path) {
        String normalized = baseUrl == null ? "" : baseUrl.trim().replaceAll("/+$", "");
        if (normalized.isBlank()) throw new IllegalStateException("Backend URL is not configured");
        return URI.create(normalized + path);
    }

    private JsonObject parse(String body) {
        try {
            return JsonParser.parseString(body).getAsJsonObject();
        } catch (Exception exception) {
            throw new IllegalStateException("Invalid response from MineAI backend");
        }
    }
}
