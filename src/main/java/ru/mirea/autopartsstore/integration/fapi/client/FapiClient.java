package ru.mirea.autopartsstore.integration.fapi.client;

import tools.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.http.client.SimpleClientHttpRequestFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Server-side FAPI access. Never exposes the API key to the browser or Telegram. */
@Component
public class FapiClient {
    private static final Logger log = LoggerFactory.getLogger(FapiClient.class);
    private static final String ROOT = "/catalogList/dt";
    private final RestClient client;
    private final boolean configured;
    private final Map<String, CacheValue> cache = new ConcurrentHashMap<>();
    private record CacheValue(JsonNode value, Instant expires) { }

    public FapiClient(@Value("${fapi.key:}") String key) {
        configured = key != null && !key.isBlank();
        log.info("FAPI client configured: {}", configured);
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofSeconds(7));
        factory.setReadTimeout(Duration.ofSeconds(30));
        client = RestClient.builder().baseUrl("https://fapi.iisis.ru/fapi/v2")
                .requestFactory(factory)
                .defaultHeader("Authorization", "Bearer " + (key == null ? "" : key))
                .build();
    }

    public JsonNode get(String endpoint, Map<String, ?> params, boolean useCache) {
        if (!configured) throw new FapiException("Не задан FAPI_KEY на сервере");
        String cacheKey = endpoint + ":" + new TreeMap<>(params).toString();
        if (useCache) {
            var item = cache.get(cacheKey);
            if (item != null && Instant.now().isBefore(item.expires)) return item.value;
        }
        try {
            log.info("FAPI request: {}", endpoint);
            JsonNode body = client.get().uri(builder -> {
                builder.path(endpoint);
                params.forEach((k, v) -> builder.queryParam(k, v));
                return builder.build();
            }).retrieve().body(JsonNode.class);
            if (body == null) throw new FapiException("FAPI вернул пустой ответ");
            log.info("FAPI request OK: {}", endpoint);
            // Keep only non-VIN public catalog data briefly to reduce paid requests.
            if (useCache) cache.put(cacheKey, new CacheValue(body, Instant.now().plus(Duration.ofMinutes(45))));
            return body;
        } catch (RestClientResponseException ex) {
            log.error("FAPI HTTP {} while requesting {}", ex.getStatusCode().value(), endpoint, ex);
            String msg = switch (ex.getStatusCode().value()) {
                case 401, 403 -> "FAPI не принял ключ или не разрешён доступ к этому методу";
                case 402 -> "FAPI вернул HTTP 402: недостаточно средств или кредитов для запрошенного метода";
                case 429 -> "FAPI ограничил число запросов";
                default -> "FAPI ответил HTTP " + ex.getStatusCode().value();
            };
            throw new FapiException(msg, ex);
        } catch (RestClientException ex) {
            log.error("FAPI transport/response error while requesting {}", endpoint, ex);
            throw new FapiException("Нет связи с FAPI", ex);
        }
    }

    public JsonNode brands() { return get(ROOT + "/manufacturerList", Map.of(), true).path("mf"); }
    public JsonNode models(long id) { return get(ROOT + "/modelList", Map.of("mfi", id), true).path("m"); }
    public JsonNode modifications(long id) { return get(ROOT + "/modificationList", Map.of("mi", id), true).path("m"); }
    public JsonNode nodes(long id) { return get(ROOT + "/treeList", Map.of("mi", id), true); }
    public JsonNode parts(long modification, long node) {
        return get(ROOT + "/productList", Map.of("modi", modification, "nodei", node), true);
    }
    public JsonNode originals(long modification, long node) {
        return get(ROOT + "/productListOEM", Map.of("modi", modification, "nodei", node, "strict", 1), true);
    }
    /** All parts manufacturers, distinct from vehicle-brand directory. */
    public JsonNode partManufacturers() { return get("/manufacturerList", Map.of(), true).path("mf"); }
    /** Factory barcode to FAPI part numbers. */
    public JsonNode barcode(String code) { return get("/barcodeList", Map.of("code", code), true); }
    /** Reverse lookup: the vehicles to which a specific brand/article fits. */
    public JsonNode applicability(long manufacturerId, String number) {
        return get("/productApplicabilityList", Map.of("mfi", manufacturerId, "n", number), true);
    }
    public JsonNode vin(String vin) { return get("/vin", Map.of("vin", vin, "lang", "ru"), false); }

    public static class FapiException extends RuntimeException {
        public FapiException(String message) { super(message); }
        public FapiException(String message, Throwable cause) { super(message, cause); }
    }
}
