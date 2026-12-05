package ru.mirea.autopartsstore.telegram.client;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import ru.mirea.autopartsstore.finder.dto.FoundPart;

import java.net.URI;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Telegram HTTP transport, file download and message delivery. */
@Component
public class TelegramClient {
    private static final Logger log = LoggerFactory.getLogger(TelegramClient.class);
    private final ObjectMapper json;
    private final String token;
    private final String publicStoreUrl;
    private final boolean hasPublicStoreUrl;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();

    public TelegramClient(ObjectMapper json,
                          @Value("${telegram.token:}") String token,
                          @Value("${store.public-url:}") String publicStoreUrl) {
        this.json = json;
        this.token = token == null ? "" : token.strip();
        this.publicStoreUrl = publicStoreUrl == null ? "" : publicStoreUrl.strip().replaceAll("/$", "");
        this.hasPublicStoreUrl = isPublicHttpUrl(this.publicStoreUrl);
        if (!this.publicStoreUrl.isBlank() && !this.hasPublicStoreUrl) {
            log.warn("STORE_PUBLIC_URL is not a public HTTP(S) URL; Telegram product buttons are disabled");
        }
    }

    public boolean isConfigured() { return !token.isEmpty(); }
    public boolean hasPublicStoreUrl() { return hasPublicStoreUrl; }

    public JsonNode getUpdates(long offset) throws IOException, InterruptedException {
        URI uri = URI.create(base() + "getUpdates?offset=" + offset + "&timeout=12&limit=20");
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(20)).GET().build();
        HttpResponse<String> reply = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (reply.statusCode() != 200) throw new IOException("Telegram getUpdates HTTP " + reply.statusCode());
        JsonNode response = json.readTree(reply.body());
        if (!response.path("ok").asBoolean()) throw new IOException("Telegram getUpdates failed");
        return response.path("result");
    }

    public record DownloadedPhoto(byte[] bytes, String mimeType) { }

    public DownloadedPhoto downloadPhoto(String fileId, int maxBytes) throws IOException, InterruptedException {
        if (fileId == null || fileId.isBlank()) throw new IllegalArgumentException("Telegram не передал file_id");
        String getFileUrl = base() + "getFile?file_id=" + java.net.URLEncoder.encode(fileId, StandardCharsets.UTF_8);
        HttpResponse<String> metadata = http.send(HttpRequest.newBuilder(URI.create(getFileUrl))
                .timeout(Duration.ofSeconds(16)).GET().build(), HttpResponse.BodyHandlers.ofString());
        if (metadata.statusCode() != 200) throw new IOException("getFile failed");
        JsonNode file = json.readTree(metadata.body()).path("result");
        if (file.path("file_size").asLong(0) > maxBytes) throw new IllegalArgumentException("Размер фото превышает 5 МБ");
        String path = file.path("file_path").asText("");
        if (path.isBlank() || path.contains("..") || path.startsWith("/")) throw new IOException("Unsafe Telegram file path");
        var reply = http.send(HttpRequest.newBuilder(
                        URI.create("https://api.telegram.org/file/bot" + token + "/" + path))
                .timeout(Duration.ofSeconds(20)).GET().build(), HttpResponse.BodyHandlers.ofInputStream());
        try (var stream = reply.body()) {
            if (reply.statusCode() != 200) throw new IOException("photo download failed");
            byte[] bytes = stream.readNBytes(maxBytes + 1);
            if (bytes.length > maxBytes) throw new IllegalArgumentException("Размер фото превышает 5 МБ");
            return new DownloadedPhoto(bytes, path.toLowerCase(Locale.ROOT).endsWith(".png") ? "image/png" : "image/jpeg");
        }
    }

    public void send(long chat, String text, List<FoundPart> products) {
        try {
            Map<String, Object> payload = new java.util.LinkedHashMap<>();
            payload.put("chat_id", chat);
            payload.put("text", text);
            payload.put("disable_web_page_preview", true);
            if (hasPublicStoreUrl && !products.isEmpty()) {
                // Each Telegram button opens exactly the corresponding product in OUR shop.
                List<List<Map<String, String>>> keyboard = products.stream().map(p ->
                        List.of(Map.of(
                                "text", "Открыть " + p.brand() + " " + p.number(),
                                "url", publicStoreUrl + "/parts/" + p.localPartId()
                        ))).toList();
                payload.put("reply_markup", Map.of("inline_keyboard", keyboard));
            }
            String body = json.writeValueAsString(payload);
            HttpRequest request = HttpRequest.newBuilder(URI.create(base() + "sendMessage"))
                    .timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/json; charset=utf-8")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> reply = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (reply.statusCode() == 400 && payload.containsKey("reply_markup")
                    && reply.body().contains("inline keyboard button URL")) {
                // Telegram can still reject a syntactically valid public URL. Do not lose search results.
                log.warn("Telegram rejected product links; retrying the same answer without buttons");
                payload.remove("reply_markup");
                HttpRequest withoutButtons = HttpRequest.newBuilder(URI.create(base() + "sendMessage"))
                        .timeout(Duration.ofSeconds(15))
                        .header("Content-Type", "application/json; charset=utf-8")
                        .POST(HttpRequest.BodyPublishers.ofString(
                                json.writeValueAsString(payload), StandardCharsets.UTF_8))
                        .build();
                reply = http.send(withoutButtons, HttpResponse.BodyHandlers.ofString());
            }
            if (reply.statusCode() != 200) log.warn("Telegram sendMessage HTTP {}: {}",
                    reply.statusCode(), reply.body().substring(0, Math.min(reply.body().length(), 200)));
        } catch (Exception ex) {
            log.warn("Telegram sendMessage error: {}", ex.getClass().getSimpleName());
        }
    }

    /** Telegram URL buttons cannot point to localhost or a private-network address. */
    static boolean isPublicHttpUrl(String url) {
        if (url == null || url.isBlank()) return false;
        try {
            URI uri = URI.create(url);
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (scheme == null || host == null
                    || !(scheme.equalsIgnoreCase("https") || scheme.equalsIgnoreCase("http"))
                    || uri.getUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null) {
                return false;
            }
            host = host.toLowerCase(Locale.ROOT);
            if (host.equals("localhost") || host.endsWith(".localhost")
                    || host.endsWith(".local") || host.endsWith(".lan")
                    || host.endsWith(".internal") || host.contains(":")) {
                return false;
            }
            if (host.matches("\\d{1,3}(?:\\.\\d{1,3}){3}")) {
                String[] octets = host.split("\\.");
                int first = Integer.parseInt(octets[0]);
                int second = Integer.parseInt(octets[1]);
                if (first == 0 || first == 10 || first == 127 || first >= 224
                        || (first == 169 && second == 254)
                        || (first == 172 && second >= 16 && second <= 31)
                        || (first == 192 && second == 168)
                        || (first == 100 && second >= 64 && second <= 127)) return false;
            } else if (!host.contains(".")) {
                return false;
            }
            return true;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private String base() { return "https://api.telegram.org/bot" + token + "/"; }
}
