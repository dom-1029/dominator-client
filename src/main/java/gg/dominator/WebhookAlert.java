package gg.dominator;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

public final class WebhookAlert {
    private static final HttpClient CLIENT = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(5))
        .build();

    private WebhookAlert() {}

    public static void sendFind(Scan.Find f) {
        String url = DominatorConfig.discordWebhookUrl;
        if (url == null || !url.startsWith("https://discord.com")) return;

        String title = escapeJson("[" + f.source + "] " + f.score + " pts (" + f.dim + ")");
        String desc = escapeJson(
            "**Coords:** `" + f.x + ", " + f.y + ", " + f.z + "`\n" +
            "**Parts:** " + (f.parts.isEmpty() ? "N/A" : f.parts)
        );
        int color = "STASIS".equals(f.source) ? 15485081 : ("BYPASS".equals(f.source) ? 3718648 : 16498468);

        String payload = "{\"embeds\":[{\"title\":\"" + title + "\",\"description\":\"" + desc + "\",\"color\":" + color + "}]}";

        HttpRequest req = HttpRequest.newBuilder()
            .uri(URI.create(url.trim()))
            .timeout(Duration.ofSeconds(5))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(payload))
            .build();

        CLIENT.sendAsync(req, HttpResponse.BodyHandlers.discarding());
    }

    private static String escapeJson(String s) {
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n");
    }
}
