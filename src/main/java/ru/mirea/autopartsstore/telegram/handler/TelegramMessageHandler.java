package ru.mirea.autopartsstore.telegram.handler;

import tools.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import ru.mirea.autopartsstore.finder.dto.*;
import ru.mirea.autopartsstore.finder.service.PartFinderService;
import ru.mirea.autopartsstore.ocr.service.VinPhotoService;
import ru.mirea.autopartsstore.telegram.client.TelegramClient;
import ru.mirea.autopartsstore.telegram.session.Conversation;
import ru.mirea.autopartsstore.telegram.session.ConversationStore;

import java.util.List;

/** Dialog workflow shared by text and photo Telegram updates. */
@Component
public class TelegramMessageHandler {
    private static final Logger log = LoggerFactory.getLogger(TelegramMessageHandler.class);
    private final PartFinderService finder;
    private final VinPhotoService photoService;
    private final TelegramClient client;
    private final ConversationStore dialogs;

    public TelegramMessageHandler(PartFinderService finder, VinPhotoService photoService,
                                  TelegramClient client, ConversationStore dialogs) {
        this.finder = finder;
        this.photoService = photoService;
        this.client = client;
        this.dialogs = dialogs;
    }

    public void onPhoto(long chatId, JsonNode photos) {
        if (!photos.isArray() || photos.isEmpty()) {
            send(chatId, "Не удалось получить фотографию");
            return;
        }
        try {
            JsonNode largest = photos.get(photos.size() - 1);
            if (largest.path("file_size").asLong(0) > VinPhotoService.MAX_BYTES) {
                send(chatId, "Размер фото превышает 5 МБ");
                return;
            }
            var photo = client.downloadPhoto(largest.path("file_id").asText(""), VinPhotoService.MAX_BYTES);
            String vin = photoService.recognizeVin(photo.bytes(), photo.mimeType());
            send(chatId, "Распознан VIN: " + vin + "\nСверьте номер с документом. Для исправления — /new.");
            performIdentification(chatId, new SearchRequest(vin, "", null));
        } catch (VinPhotoService.OcrException | IllegalArgumentException ex) {
            send(chatId, "Не удалось распознать VIN: " + ex.getMessage() + "\nОтправьте номер текстом.");
        } catch (Exception ex) {
            log.warn("Cannot process Telegram photo: {}", ex.getClass().getSimpleName());
            send(chatId, "Не удалось загрузить фотографию. Отправьте VIN текстом.");
        }
    }

    public void onMessage(long chatId, String text) {
        if (text.equalsIgnoreCase("/start") || text.equalsIgnoreCase("/new")) {
            dialogs.remove(chatId);
            send(chatId, "Напишите автомобиль или VIN, например:\nVolvo XC90 2008 D5\n\n"
                    + "Можете отправить фото СТС или выбитого VIN (распознавание экспериментальное).\n"
                    + "Затем напишите нужную деталь. Либо одним сообщением:\n"
                    + "Volvo XC90 2008 D5 | форсунка топливная\n\n"
                    + "Для нового автомобиля — /new");
            return;
        }
        if (text.length() > 400) {
            send(chatId, "Сообщение слишком длинное. Укажите автомобиль и деталь кратко.");
            return;
        }
        String vehicle, part;
        Conversation state = dialogs.get(chatId);
        if (state != null && state.choices() != null && text.matches("\\d{1,2}")) {
            int selected = Integer.parseInt(text) - 1;
            if (selected < 0 || selected >= state.choices().size()) {
                send(chatId, "Введите номер модификации из списка или /new");
                return;
            }
            Modification modification = state.choices().get(selected);
            SearchRequest next = new SearchRequest(modification.title(), state.part(), modification.id());
            if (state.part() == null || state.part().isBlank()) performIdentification(chatId, next);
            else perform(chatId, next);
            return;
        }
        String[] sections = text.split("\\s*\\|\\s*", 2);
        if (sections.length == 2 && !sections[0].isBlank() && !sections[1].isBlank()) {
            vehicle = sections[0]; part = sections[1];
        } else if (state == null || state.vehicle() == null || state.vehicle().isBlank()) {
            performIdentification(chatId, new SearchRequest(text, "", null));
            return;
        } else {
            vehicle = state.vehicle(); part = text;
        }
        // For a new vehicle|part request, start fresh. Otherwise reuse the modification
        // already selected for this vehicle, even if the previous part wasn't found.
        Long modificationId = sections.length == 2 || state == null ? null : state.modificationId();
        perform(chatId, new SearchRequest(vehicle, part, modificationId));
    }

    private void performIdentification(long chatId, SearchRequest request) {
        try {
            SearchResponse result = finder.identify(request);
            if ("CHOOSE_MODIFICATION".equals(result.status())) {
                List<Modification> mods = result.modifications();
                dialogs.put(chatId, new Conversation(request.vehicle(), null, mods, null));
                StringBuilder out = new StringBuilder("Уточните модификацию. Ответьте цифрой:\n");
                for (int i=0; i<mods.size(); i++) {
                    out.append(i+1).append(". ").append(mods.get(i).title()).append("\n");
                }
                if (result.message() != null && !result.message().isBlank())
                    out.append("\n").append(result.message());
                send(chatId, out.toString());
            } else if ("VEHICLE_IDENTIFIED".equals(result.status())) {
                dialogs.put(chatId, new Conversation(request.vehicle(), null, null, result.selectedModificationId()));
                send(chatId, "Автомобиль: " + result.vehicle()
                        + "\n" + result.message()
                        + "\nНапишите название запчасти, например: рычаг передний левый.");
            } else {
                send(chatId, result.message() + "\nДля другого автомобиля — /new.");
            }
        } catch (Exception ex) {
            log.error("Telegram vehicle identification failed", ex);
            send(chatId, "Не получилось определить автомобиль. Уточните данные или отправьте /new.");
        }
    }

    private void perform(long chatId, SearchRequest request) {
        try {
            SearchResponse result = finder.search(request);
            if ("CHOOSE_MODIFICATION".equals(result.status())) {
                List<Modification> mods = result.modifications();
                dialogs.put(chatId, new Conversation(request.vehicle(), request.part(), mods, null));
                StringBuilder out = new StringBuilder("Нужно уточнить модификацию. Ответьте цифрой:\n");
                int limit = Math.min(20, mods.size());
                for (int i = 0; i < limit; i++)
                    out.append(i + 1).append(". ").append(mods.get(i).title()).append("\n");
                if (mods.size() > limit) out.append("Показаны первые ").append(limit).append(" вариантов. Укажите двигатель точнее через /new.\n");
                send(chatId, out.toString());
                return;
            }
            Long selected = result.selectedModificationId() == null
                    ? request.modificationId() : result.selectedModificationId();
            dialogs.put(chatId, new Conversation(request.vehicle(), null, null, selected));
            if (!"FOUND".equals(result.status())) {
                String reminder = selected == null
                        ? "\nПопробуйте другое название детали. Для другого автомобиля — /new."
                        : "\nВыбранная модификация сохранена. Можно просто написать другую деталь. "
                        + "Для другого автомобиля — /new.";
                send(chatId, result.message() + reminder);
                return;
            }
            List<FoundPart> displayed = result.parts().stream().limit(7).toList();
            StringBuilder answer = new StringBuilder("Автомобиль: " + result.vehicle()
                    + "\nДеталь: " + request.part()
                    + "\nНайдено товаров в AutoPartsStore: " + result.parts().size());
            int number = 1;
            for (FoundPart p : displayed) {
                answer.append("\n\n").append(number++).append(". ").append(p.brand())
                        .append(" ").append(p.number())
                        .append("\n").append(p.title())
                        .append("\n").append(p.price()).append(" ₽ · ")
                        .append(p.stockQuantity() > 0
                                ? "На складе: " + p.stockQuantity() + " шт."
                                : "Нет в наличии");
            }
            if (result.parts().size() > displayed.size()) {
                answer.append("\n\nПоказаны первые ").append(displayed.size()).append(" товаров.");
            }
            if (!client.hasPublicStoreUrl()) {
                answer.append("\n\nКнопки товаров сейчас отключены: STORE_PUBLIC_URL должен быть "
                        + "публичным HTTP(S)-адресом магазина, а не localhost или адресом локальной сети.");
            }
            if (result.message().contains("Демонстрационное сопоставление")) {
                answer.append("\n\nВНИМАНИЕ: VIN сопоставлен с учебной модификацией; "
                        + "точная комплектация не подтверждена.");
            }
            answer.append("\n\nУчебный каталог: цены и остатки демонстрационные. "
                    + "Проверьте оригинальный артикул по VIN перед покупкой. "
                    + "Для следующего поиска просто напишите название детали.");
            send(chatId, answer.length() > 3900 ? answer.substring(0, 3900) : answer.toString(), displayed);
        } catch (Exception ex) {
            log.error("Search failed for Telegram chat", ex);
            send(chatId, "Не удалось обработать запрос. Попробуйте заново через /new.");
        }
    }

    private void send(long chatId, String text) {
        client.send(chatId, text, List.of());
    }

    private void send(long chatId, String text, List<FoundPart> products) {
        client.send(chatId, text, products);
    }
}
