package ru.mirea.autopartsstore.telegram.session;

import org.springframework.stereotype.Component;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** In-memory conversations; a restart starts a new dialog, as in the demo. */
@Component
public class ConversationStore {
    private final Map<Long, Conversation> conversations = new ConcurrentHashMap<>();

    public Conversation get(long chatId) { return conversations.get(chatId); }
    public void put(long chatId, Conversation conversation) { conversations.put(chatId, conversation); }
    public void remove(long chatId) { conversations.remove(chatId); }
}
