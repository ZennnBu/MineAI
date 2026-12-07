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
import java.util.concurrent.CompletableFuture;

public final class AiClient {
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(12))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    public CompletableFuture<String> ask(String endpoint, String model, int timeoutSeconds,
                                         List<ConversationStore.Message> history) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                URI uri = URI.create(endpoint);
                String scheme = uri.getScheme();
                if (scheme == null || !(scheme.equalsIgnoreCase("https")
                        || (scheme.equalsIgnoreCase("http") && isLocal(uri.getHost())))) {
                    throw new IllegalArgumentException("Endpoint must use HTTPS. HTTP is allowed only for localhost.");
                }

                JsonObject body = new JsonObject();
                body.addProperty("model", model == null || model.isBlank() ? "default" : model);
                JsonArray messages = new JsonArray();
                JsonObject system = new JsonObject();
                system.addProperty("role", "system");
                system.addProperty("content", "You are MineAI, a helpful, clear, friendly Minecraft server assistant. Explain concepts accurately and keep responses appropriate for a general Minecraft community.");
                messages.add(system);
                for (ConversationStore.Message entry : history) {
                    JsonObject item = new JsonObject();
                    item.addProperty("role", entry.role());
                    item.addProperty("content", entry.content());
                    messages.add(item);
                }
                body.add("messages", messages);

                HttpRequest request = HttpRequest.newBuilder(uri)
                        .timeout(Duration.ofSeconds(Math.max(10, timeoutSeconds)))
                        .header("Content-Type", "application/json")
                        .header("Accept", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                        .build();

                HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() < 200 || response.statusCode() >= 300) {
                    throw new IllegalStateException("AI endpoint returned HTTP " + response.statusCode());
                }
                JsonObject json = JsonParser.parseString(response.body()).getAsJsonObject();
                String answer = json.getAsJsonArray("choices").get(0)
                        .getAsJsonObject().getAsJsonObject("message").get("content").getAsString();
                if (answer == null || answer.isBlank()) throw new IllegalStateException("AI returned an empty response.");
                return answer;
            } catch (Exception exception) {
                throw new RuntimeException(exception.getMessage() == null ? "AI connection failed." : exception.getMessage(), exception);
            }
        });
    }

    private boolean isLocal(String host) {
        return host != null && (host.equalsIgnoreCase("localhost")
                || host.equals("127.0.0.1") || host.equals("::1"));
    }
}