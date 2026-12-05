package ru.mirea.autopartsstore.telegram.session;

import ru.mirea.autopartsstore.finder.dto.Modification;
import java.util.List;

public record Conversation(String vehicle, String part, List<Modification> choices,
                           Long modificationId) { }
