package com.zennbu.mineai;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

public final class ChatGPTWebsiteStatus {
    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    public CompletableFuture<Boolean> check() {
        return CompletableFuture.supplyAsync(() -> {
            try {
                HttpRequest request = HttpRequest.newBuilder(URI.create("https://chatgpt.com/"))
                        .timeout(Duration.ofSeconds(12))
                        .header("User-Agent", "MineAI-Website-Status/1.0")
                        .GET()
                        .build();
                HttpResponse<Void> response = client.send(request, HttpResponse.BodyHandlers.discarding());
                int code = response.statusCode();
                return code >= 200 && code < 500;
            } catch (Exception exception) {
                return false;
            }
        });
    }
}
