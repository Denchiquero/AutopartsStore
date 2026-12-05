package ru.mirea.autopartsstore.vin.service;

import org.springframework.stereotype.Service;
import ru.mirea.autopartsstore.finder.dto.Modification;
import ru.mirea.autopartsstore.integration.fapi.client.FapiClient;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Resolves human vehicle descriptions through FAPI, independent of shop stock. */
@Service
public class VehicleCatalogService {
    private final FapiClient fapi;
    private static final Pattern YEAR = Pattern.compile("\\b(19[5-9]\\d|20[0-4]\\d)\\b");
    private static final Map<String,String> ALIASES = Map.ofEntries(
            Map.entry("вольво", "volvo"), Map.entry("хс90", "xc90"), Map.entry("хс60", "xc60"),
            Map.entry("шкода", "skoda"), Map.entry("октавия", "octavia"), Map.entry("ауди", "audi"),
            Map.entry("тойота", "toyota"), Map.entry("фольксваген", "volkswagen"),
            Map.entry("бмв", "bmw"), Map.entry("киа", "kia"), Map.entry("лада", "lada"));

    public VehicleCatalogService(FapiClient fapi) { this.fapi = fapi; }

    public List<Modification> findModifications(String description) {
        String query = normalize(description);
        for (var alias : ALIASES.entrySet())
            query = query.replaceAll("(?<![a-zа-я0-9])" + Pattern.quote(alias.getKey())
                    + "(?![a-zа-я0-9])", alias.getValue());
        // Keep decimal separators for engine displacement before normalizing names.
        final String engineQuery = description.toLowerCase(Locale.ROOT).replace('ё', 'е');
        int year = 0;
        Matcher yearMatcher = YEAR.matcher(query);
        if (yearMatcher.find()) year = Integer.parseInt(yearMatcher.group());
        String[] tokens = query.split(" ");
        if (tokens.length < 2) return List.of();
        String brandText = tokens[0];
        JsonNode brands = fapi.brands();
        List<Modification> found = new ArrayList<>();
        for (JsonNode brand : brands) {
            if (!normalize(text(brand,"ds")).equals(brandText)) continue;
            long brandId = brand.path("dbi").asLong(0);
            if (brandId <= 0) continue;
            for (JsonNode model : fapi.models(brandId)) {
                String modelName = normalize(text(model, "d"));
                String fullName = normalize(text(model, "fd"));
                boolean matchingModel = false;
                // The user's model token must occur as a complete identifier, not a substring.
                for (int i=1; i<tokens.length; i++) {
                    String token = tokens[i];
                    if (token.matches("(?:19|20)\\d{2}") || token.length()<2) continue;
                    if (containsToken(modelName, token) || containsToken(fullName, token)) {
                        matchingModel = true; break;
                    }
                }
                if (!matchingModel || !fitsYear(model, year)) continue;
                long modelId = model.path("dbi").asLong(0);
                if (modelId <= 0) continue;
                for (JsonNode modification : fapi.modifications(modelId)) {
                    if (!fitsYear(modification, year) || !fitsEngine(engineQuery, modification)) continue;
                    long id = modification.path("dbi").asLong(0);
                    if (id <= 0) continue;
                    String title = text(modification, "fd");
                    if (title.isBlank()) title = text(model, "fd") + " " + text(modification,"d");
                    String engine = text(modification, "engineCode");
                    String power = text(modification, "power");
                    if (!engine.isBlank()) title += " · " + engine;
                    if (!power.isBlank()) title += " · " + power + " кВт";
                    found.add(new Modification(id, title));
                }
            }
        }
        return found.stream().distinct().sorted(Comparator.comparing(Modification::title)).limit(60).toList();
    }

    private static boolean fitsYear(JsonNode node, int year) {
        if (year == 0) return true;
        long begin = node.path("cb").asLong(0);
        long end = node.path("ce").asLong(0);
        // If catalog dates are absent, we cannot exclude a car on this basis.
        LocalDate start = begin > 0 ? Instant.ofEpochMilli(begin).atZone(ZoneOffset.UTC).toLocalDate() : null;
        LocalDate finish = end > 0 ? Instant.ofEpochMilli(end).atZone(ZoneOffset.UTC).toLocalDate() : null;
        return (start == null || year >= start.getYear()) && (finish == null || year <= finish.getYear());
    }

    private static boolean fitsEngine(String query, JsonNode mod) {
        String engine = normalize(text(mod,"engineCode")).replace(" ", "");
        // Exact engine code always wins over marketing designations (D5, T6...).
        Matcher exact = Pattern.compile("\\b([bd]\\s?\\d{4}\\s?[a-z]\\s?\\d+)\\b").matcher(query);
        if (exact.find() && !engine.equals(exact.group(1).replace(" ", ""))) return false;
        // FAPI's full description may contain the engine marketing name.
        Matcher hint = Pattern.compile("\\b(d3|d4|d5|t4|t5|t6|v8)\\b").matcher(query);
        if (hint.find()) {
            String h = hint.group();
            String label = normalize(text(mod,"fd") + " " + text(mod,"d"));
            if (!containsToken(label, h)) return false;
        }
        // If the customer supplied an engine displacement, narrow it where possible.
        Matcher displacement = Pattern.compile("\\b([1-6])\\s?[.,]\\s?([0-9])\\b").matcher(query);
        if (displacement.find()) {
            String cc = displacement.group(1) + "." + displacement.group(2);
            String desc = text(mod,"fd") + " " + text(mod,"d") + " " + text(mod,"capacity");
            if (!desc.contains(cc) && !desc.contains(cc.replace('.', ','))) return false;
        }
        return true;
    }

    private static boolean containsToken(String sentence, String token) {
        return (" " + sentence + " ").contains(" " + token + " ");
    }
    private static String text(JsonNode node, String field) { return node.path(field).asText("").trim(); }
    private static String normalize(String text) {
        return text == null ? "" : text.toLowerCase(Locale.ROOT).replace('ё','е')
                .replaceAll("[^a-zа-я0-9]+", " ").trim();
    }
}
