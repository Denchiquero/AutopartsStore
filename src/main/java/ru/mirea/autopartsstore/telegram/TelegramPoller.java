package ru.mirea.autopartsstore.telegram;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import ru.mirea.autopartsstore.telegram.client.TelegramClient;
import ru.mirea.autopartsstore.telegram.handler.TelegramMessageHandler;
import tools.jackson.databind.JsonNode;

/** Receives Telegram updates and dispatches them to the dialog handler. */
@Component
public class TelegramPoller {
    private static final Logger log = LoggerFactory.getLogger(TelegramPoller.class);
    private final TelegramClient client;
    private final TelegramMessageHandler handler;
    private long nextOffset;

    public TelegramPoller(TelegramClient client, TelegramMessageHandler handler) {
        this.client = client;
        this.handler = handler;
    }

    @Scheduled(fixedDelay = 1700)
    public void poll() {
        if (!client.isConfigured()) return;
        try {
            for (JsonNode update : client.getUpdates(nextOffset)) {
                JsonNode message = update.path("message");
                if (!message.isMissingNode() && message.has("chat")) {
                    long chatId = message.path("chat").path("id").asLong();
                    String text = message.path("text").asText("").strip();
                    if (!text.isBlank()) handler.onMessage(chatId, text);
                    else if (message.has("photo")) handler.onPhoto(chatId, message.path("photo"));
                }
                nextOffset = Math.max(nextOffset, update.path("update_id").asLong() + 1);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (Exception ex) {
            log.warn("Telegram polling: {}", ex.getClass().getSimpleName());
        }
    }
}
