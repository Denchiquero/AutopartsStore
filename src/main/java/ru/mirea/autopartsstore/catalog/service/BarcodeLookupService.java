package ru.mirea.autopartsstore.catalog.service;

import org.springframework.stereotype.Service;
import ru.mirea.autopartsstore.integration.fapi.client.FapiClient;
import tools.jackson.databind.JsonNode;

import java.util.*;

/** Resolves a scanned GTIN to the FAPI manufacturer and article number. */
@Service
public class BarcodeLookupService {
    private final FapiClient client;
    public BarcodeLookupService(FapiClient client) { this.client = client; }

    public record BarcodeProduct(String manufacturer, Long fapiManufacturerId,
                                 String article, String description) { }

    public List<BarcodeProduct> lookup(String barcode) {
        if (barcode == null || !barcode.matches("\\d{8}|\\d{12,14}"))
            throw new IllegalArgumentException("Штрихкод должен содержать 8, 12, 13 или 14 цифр");
        JsonNode body = client.barcode(barcode);
        Map<Long,BarcodeProduct> brands = new HashMap<>();
        JsonNode manufacturerList = body.path("manufacturerList").path("mf");
        if (manufacturerList.isArray()) for (JsonNode m: manufacturerList) {
            brands.put(m.path("i").asLong(-1), new BarcodeProduct(
                    m.path("ds").asText(""), m.path("dbi").asLong(0), "", ""));
        }
        List<BarcodeProduct> result = new ArrayList<>();
        JsonNode products = body.path("productList").path("p");
        if (products.isArray()) for (JsonNode p: products) {
            BarcodeProduct m = brands.get(p.path("mfi").asLong(-1));
            if (m == null || m.fapiManufacturerId() == null || m.fapiManufacturerId() <= 0) continue;
            String article = p.path("n").asText("");
            if (article.isBlank()) article = p.path("ns").asText("");
            if (article.isBlank()) continue;
            result.add(new BarcodeProduct(m.manufacturer(), m.fapiManufacturerId(),
                    article, p.path("d").asText("")));
        }
        return result.stream().distinct().toList();
    }
}
