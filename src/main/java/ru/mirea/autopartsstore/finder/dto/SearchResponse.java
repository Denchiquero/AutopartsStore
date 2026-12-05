package ru.mirea.autopartsstore.finder.dto;

import java.util.List;

public record SearchResponse(String status, String vehicle, String message,
                             List<Modification> modifications, List<FoundPart> parts,
                             Long selectedModificationId) {
    public static SearchResponse choose(String vehicle, List<Modification> options) {
        return new SearchResponse("CHOOSE_MODIFICATION", vehicle,
                "Уточните двигатель или модификацию автомобиля", options, List.of(), null);
    }

    public SearchResponse withSelected(long modificationId) {
        return new SearchResponse(status, vehicle, message, modifications, parts, modificationId);
    }

    public SearchResponse withNote(String note) {
        if (note == null || note.isBlank()) return this;
        return new SearchResponse(status, vehicle, message + "\n" + note,
                modifications, parts, selectedModificationId);
    }

    public static SearchResponse info(String status, String vehicle, String message) {
        return new SearchResponse(status, vehicle, message, List.of(), List.of(), null);
    }
}
