package ru.mirea.autopartsstore.telegram.handler;

import org.junit.jupiter.api.Test;
import ru.mirea.autopartsstore.finder.dto.*;
import ru.mirea.autopartsstore.finder.service.PartFinderService;
import ru.mirea.autopartsstore.ocr.service.VinPhotoService;
import ru.mirea.autopartsstore.telegram.client.TelegramClient;
import ru.mirea.autopartsstore.telegram.session.ConversationStore;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TelegramMessageHandlerTest {
    private final PartFinderService finder = mock(PartFinderService.class);
    private final TelegramClient client = mock(TelegramClient.class);
    private final ConversationStore sessions = new ConversationStore();
    private final TelegramMessageHandler handler = new TelegramMessageHandler(
            finder, mock(VinPhotoService.class), client, sessions);

    @Test
    void selectedModificationSurvivesUnsuccessfulPartSearch() {
        when(finder.identify(new SearchRequest("Volvo XC90 2008 D5", "", null)))
                .thenReturn(new SearchResponse("VEHICLE_IDENTIFIED", "Volvo", "Демо",
                        List.of(), List.of(), 109449L));
        when(finder.search(any())).thenReturn(SearchResponse.info("NO_PARTS", "Volvo", "Нет товаров")
                .withSelected(109449L));

        handler.onMessage(1, "Volvo XC90 2008 D5");
        handler.onMessage(1, "рычаг");
        handler.onMessage(1, "форсунка");

        verify(finder).search(new SearchRequest("Volvo XC90 2008 D5", "форсунка", 109449L));
        assertEquals(109449L, sessions.get(1).modificationId());
        assertNull(sessions.get(2));
        handler.onMessage(1, "/new");
        assertNull(sessions.get(1));
    }

    @Test
    void choosingModificationContinuesPendingSearch() {
        when(finder.search(new SearchRequest("Skoda Octavia", "фильтр", null)))
                .thenReturn(SearchResponse.choose("Skoda", List.of(
                        new Modification(101, "Octavia 1.6"), new Modification(102, "Octavia 2.0"))));
        when(finder.search(new SearchRequest("Octavia 2.0", "фильтр", 102L)))
                .thenReturn(SearchResponse.info("NO_PARTS", "Octavia 2.0", "Нет товаров").withSelected(102L));

        handler.onMessage(1, "Skoda Octavia | фильтр");
        handler.onMessage(1, "2");

        verify(finder).search(new SearchRequest("Octavia 2.0", "фильтр", 102L));
        assertEquals(102L, sessions.get(1).modificationId());
    }
}
