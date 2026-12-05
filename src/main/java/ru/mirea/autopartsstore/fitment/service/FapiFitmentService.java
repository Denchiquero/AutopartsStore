package ru.mirea.autopartsstore.fitment.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import ru.mirea.autopartsstore.catalog.entity.Part;
import ru.mirea.autopartsstore.integration.fapi.client.FapiClient;
import tools.jackson.databind.JsonNode;

import java.util.*;

/** FAPI is the only production source of vehicle-to-part compatibility. */
@Service
public class FapiFitmentService {
    private final FapiClient fapi;
    private final boolean demoEnabled;

    // Snapshot of the Volvo response supplied during development; not a general fitment DB.
    // Intended solely for the explicitly labelled no-subscription demonstration.
    private static final Map<String,Set<String>> DEMO_109449 = Map.of(
            "BOSCH", Set.of("0445110251", "0986435125"),
            "ASYSUM", Set.of("0800200587", "0800201419"),
            "VOLVO", Set.of("30750283", "30637375", "30731567"));

    public FapiFitmentService(FapiClient fapi, @Value("${finder.demo-enabled:true}") boolean demoEnabled) {
        this.fapi = fapi;
        this.demoEnabled = demoEnabled;
    }

    public record Match(boolean matches, boolean demonstration) { }

    public Match matches(Part part, long modificationId) {
        long manufacturerId = part.getFapiManufacturerId() == null ? 0L : part.getFapiManufacturerId();
        if (manufacturerId == 0) manufacturerId = resolveManufacturer(part.getManufacturer().getName());
        if (manufacturerId <= 0) return new Match(false, false);
        JsonNode result = fapi.applicability(manufacturerId, part.getArticle());
        JsonNode mods = result.path("modificationList").path("m");
        if (mods.isArray()) for (JsonNode item : mods) {
            if (item.path("dbi").asLong(0) == modificationId) return new Match(true,false);
        }
        return new Match(false, false);
    }

    public Match demoMatch(Part part, long modificationId) {
        if (!demoEnabled || modificationId != 109449L) return new Match(false, false);
        String brand = normalize(part.getManufacturer().getName());
        String article = normalize(part.getArticle());
        return new Match(DEMO_109449.getOrDefault(brand, Set.of()).contains(article), true);
    }

    long resolveManufacturer(String name) {
        String normalized = normalize(name);
        JsonNode list = fapi.partManufacturers();
        for (JsonNode row : list) {
            if (normalize(row.path("ds").asText(" ")).equals(normalized))
                return row.path("dbi").asLong(0);
        }
        return 0;
    }

    static String normalize(String value) {
        return value == null ? "" : value.toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
    }
}
