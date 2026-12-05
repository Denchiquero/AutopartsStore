package ru.mirea.autopartsstore.vin.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import ru.mirea.autopartsstore.integration.fapi.client.FapiClient;
import ru.mirea.autopartsstore.fitment.repository.VehicleApplicationRepository;
import ru.mirea.autopartsstore.vin.dto.DecodedVin;
import ru.mirea.autopartsstore.vin.dto.VinResponse;
import tools.jackson.databind.JsonNode;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * VIN identification only. Does not search products and does not interpret VIN
 * characters as fictitious make/model/engine codes.
 *
 * Local fixtures are for the school demonstration, not a real VIN decoding
 * database. FAPI is used for any other VIN when access is available.
 */
@Service
public class VinService {
    private static final Pattern VIN_PATTERN = Pattern.compile("[A-HJ-NPR-Z0-9]{17}");

    private record DemoVehicle(String make, String model, String generation,
                               Integer year, Long exampleModificationId) { }

    // A user-provided example VIN. The assignment to FAPI 109449 is an explicitly
    // *unverified demonstration association*: do NOT claim VIN-specific fitment.
    // Add further verified fixtures here when their vehicle details are known.
    private static final Map<String, DemoVehicle> DEMO_VINS = Map.of(
            "YV1CM713691510241", new DemoVehicle("VOLVO", "XC90", "I (275)", 2008, 109449L)
    );

    private final FapiClient fapi;
    private final VehicleApplicationRepository vehicles;
    private final boolean demoEnabled;

    public VinService(FapiClient fapi, VehicleApplicationRepository vehicles,
                      @Value("${vin.demo-enabled:true}") boolean demoEnabled) {
        this.fapi = fapi;
        this.vehicles = vehicles;
        this.demoEnabled = demoEnabled;
    }

    public VinResponse decodeWithVehicle(String inputVin) {
        String vin = normalizeVin(inputVin);
        if (demoEnabled && DEMO_VINS.containsKey(vin)) {
            DemoVehicle demo = DEMO_VINS.get(vin);
            return new VinResponse(localVehicleId(demo.exampleModificationId()), vin,
                    demo.make(), demo.model(), demo.generation(), demo.year(),
                    null, null, null, null, null, null, null,
                    demo.exampleModificationId(), "DEMO",
                    "Демонстрационное сопоставление VIN с примерной модификацией. "
                    + "Двигатель и совместимость с конкретным автомобилем не подтверждены.");
        }
        try {
            JsonNode data = fapi.vin(vin);
            if (data == null || data.isNull() || data.isMissingNode()) {
                return unavailable(vin, "VIN API вернул пустой ответ");
            }
            String confidence = value(data, "confidence");
            Long decodedId = positiveLong(data.path("dt_type_id"));
            // Partial decoding may identify a family, but not a precise modification.
            Long trustedId = "exact".equalsIgnoreCase(confidence) ? decodedId : null;
            String make = first(data, "brand_name", "make");
            String model = first(data, "model_name", "model");
            String generation = first(data, "generation", "generation_name");
            Integer year = positiveInteger(data.path("model_year"));
            if (year == null) year = positiveInteger(data.path("year"));
            String engine = first(data, "engine_code", "engineCode");
            String msg = trustedId != null
                    ? "Модификация определена сервисом FAPI. Перед покупкой проверьте применяемость детали."
                    : "Модификация по VIN не подтверждена точно; уточните двигатель вручную.";
            return new VinResponse(localVehicleId(trustedId), vin, make, model, generation,
                    year, engine, decimal(data.path("engine_volume")),
                    positiveInteger(data.path("power")), first(data, "fuel_type", "fuel"),
                    first(data, "transmission", "gearbox"), first(data, "drive_type", "drive"),
                    first(data, "body_type", "body"), trustedId,
                    "FAPI", msg);
        } catch (FapiClient.FapiException ex) {
            return unavailable(vin, "VIN-декодер FAPI недоступен: " + ex.getMessage()
                    + ". Укажите автомобиль и двигатель вручную.");
        }
    }

    /** Preserves the old decode() entry point without relying on custom VIN positions. */
    public DecodedVin decode(String vin) {
        VinResponse r = decodeWithVehicle(vin);
        if ("UNAVAILABLE".equals(r.source())) {
            throw new IllegalStateException(r.message());
        }
        return new DecodedVin(r.vin(), r.make(), r.model(), r.generation(),
                r.modelYear(), r.engineCode(), r.engineVolume(), r.power(),
                r.fuelType(), r.transmission(), r.driveType(), r.bodyType());
    }

    private Long localVehicleId(Long modificationId) {
        if (modificationId == null) return null;
        return vehicles.findByFapiModificationId(modificationId)
                .map(v -> v.getId()).orElse(null);
    }

    private static String normalizeVin(String vin) {
        String result = vin == null ? "" : vin.strip().toUpperCase(Locale.ROOT);
        if (!VIN_PATTERN.matcher(result).matches()) {
            throw new IllegalArgumentException("VIN должен содержать 17 символов без I, O, Q");
        }
        return result;
    }

    private static VinResponse unavailable(String vin, String reason) {
        return new VinResponse(null, vin, null, null, null, null,
                null, null, null, null, null, null, null,
                null, "UNAVAILABLE", reason);
    }

    private static String value(JsonNode node, String key) {
        String result = node.path(key).asText("").strip();
        return result.isEmpty() ? null : result;
    }
    private static String first(JsonNode node, String... names) {
        for (String name : names) {
            String s = value(node, name);
            if (s != null) return s;
        }
        return null;
    }
    private static Long positiveLong(JsonNode node) {
        long result = node.asLong(0);
        return result > 0 ? result : null;
    }
    private static Integer positiveInteger(JsonNode node) {
        int result = node.asInt(0);
        return result > 0 ? result : null;
    }
    private static BigDecimal decimal(JsonNode node) {
        String value = node.asText("").replace(',', '.');
        if (value.isBlank()) return null;
        try { return new BigDecimal(value); }
        catch (NumberFormatException ex) { return null; }
    }
}
