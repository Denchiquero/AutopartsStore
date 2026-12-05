package ru.mirea.autopartsstore.finder.service;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import ru.mirea.autopartsstore.catalog.entity.Part;
import ru.mirea.autopartsstore.catalog.repository.PartRepository;
import ru.mirea.autopartsstore.finder.dto.*;
import ru.mirea.autopartsstore.fitment.service.FapiFitmentService;
import ru.mirea.autopartsstore.vin.service.VehicleCatalogService;
import ru.mirea.autopartsstore.inventory.entity.Stock;
import ru.mirea.autopartsstore.inventory.repository.StockRepository;
import ru.mirea.autopartsstore.integration.fapi.client.FapiClient;
import ru.mirea.autopartsstore.vin.dto.VinResponse;
import ru.mirea.autopartsstore.vin.service.VinService;

import java.util.*;
import java.util.regex.Pattern;

/** Identification -> selected modification -> FAPI compatibility -> OUR shop's stock. */
@Service
public class PartFinderService {
    private static final Pattern VIN = Pattern.compile("[A-HJ-NPR-Z0-9]{17}",Pattern.CASE_INSENSITIVE);
    private final VinService vinService;
    private final VehicleCatalogService catalog;
    private final FapiFitmentService fitment;
    private final PartRepository parts;
    private final StockRepository stocks;

    public PartFinderService(VinService vinService, VehicleCatalogService catalog,
                             FapiFitmentService fitment, PartRepository parts, StockRepository stocks) {
        this.vinService = vinService;
        this.catalog = catalog;
        this.fitment = fitment;
        this.parts = parts;
        this.stocks = stocks;
    }

    /** Called from Telegram after the first vehicle message: no paid part checks. */
    public SearchResponse identify(SearchRequest request) { return resolve(request, false); }
    /** Called from the website and Telegram when actual product search is requested. */
    public SearchResponse search(SearchRequest request) { return resolve(request, true); }

    private SearchResponse resolve(SearchRequest request, boolean searchParts) {
        if (request == null || request.vehicle() == null || request.vehicle().isBlank())
            return SearchResponse.info("INVALID", "", "Укажите автомобиль или VIN");
        String vehicle = request.vehicle().strip();
        String query = request.part() == null ? "" : request.part().strip();
        if (vehicle.length()>160 || query.length()>160)
            return SearchResponse.info("INVALID", vehicle, "Слишком длинный запрос");
        Long id = request.modificationId();
        String note = "";
        boolean vinDemo = false;
        if (id == null) {
            if (VIN.matcher(vehicle.toUpperCase(Locale.ROOT)).matches()) {
                VinResponse decoded;
                try { decoded = vinService.decodeWithVehicle(vehicle); }
                catch (IllegalArgumentException ex) {
                    return SearchResponse.info("INVALID", vehicle, ex.getMessage());
                }
                if ("UNAVAILABLE".equals(decoded.source()))
                    return SearchResponse.info("VIN_UNAVAILABLE", vehicle, decoded.message());
                vinDemo = "DEMO".equals(decoded.source());
                note = decoded.message();
                id = decoded.fapiModificationId();
                String detail = String.join(" ", nullSafe(decoded.make()), nullSafe(decoded.model()),
                        nullSafe(decoded.generation()), nullSafe(decoded.engineCode())).strip();
                if (!detail.isBlank()) vehicle = detail;
                if (id == null) {
                    if (decoded.make() == null || decoded.model() == null)
                        return SearchResponse.info("NO_VEHICLE", vehicle,
                                "Модель не определена. Введите марку, модель, год и двигатель вручную.");
                    vehicle = decoded.make() + " " + decoded.model()
                            + (decoded.modelYear()==null? "" : " " + decoded.modelYear())
                            + (decoded.engineCode()==null? "" : " " + decoded.engineCode());
                }
            }
            if (id == null) {
                List<Modification> choices;
                try { choices = catalog.findModifications(vehicle); }
                catch (FapiClient.FapiException ex) {
                    // The only offline fixture is the exact Volvo modification observed from FAPI.
                    if (isKnownVolvoDemo(vehicle)) {
                        choices = List.of(new Modification(109449L,
                                "VOLVO XC90 I (275) D5 AWD · D5244T5 · 120 кВт"));
                        note = "Подписка FAPI не активна: используется ограниченная демонстрационная выборка.";
                        vinDemo = true;
                    } else {
                        return SearchResponse.info("FAPI_UNAVAILABLE", vehicle,
                                "Справочник автомобилей FAPI недоступен: " + ex.getMessage()
                                + ". Для остальных автомобилей необходим доступ к API.");
                    }
                }
                if (choices.isEmpty()) return SearchResponse.info("NO_VEHICLE", vehicle,
                        "Автомобиль не найден в каталоге FAPI. Уточните марку, модель, год или двигатель.");
                if (choices.size() != 1) {
                    return SearchResponse.choose(vehicle, choices.stream().limit(20).toList())
                            .withNote(choices.size()>20
                                    ? "Показаны первые 20 модификаций. Уточните двигатель и кузов для сокращения списка."
                                    : note);
                }
                id = choices.getFirst().id();
                vehicle = choices.getFirst().title();
            }
        }
        if (id <= 0) return SearchResponse.info("INVALID",vehicle,"Неверный ID модификации");
        if (!searchParts) {
            return new SearchResponse("VEHICLE_IDENTIFIED",vehicle,
                    "Модификация автомобиля определена. Какую запчасть ищем? " + note,
                    List.of(),List.of(),id);
        }
        return findAvailable(id, vehicle, query, vinDemo).withNote(note);
    }

    private SearchResponse findAvailable(long modification, String vehicle, String query, boolean vinDemo) {
        List<Part> candidates = findCandidates(query);
        if (candidates.isEmpty()) return SearchResponse.info("NO_PARTS",vehicle,
                "В нашем магазине нет товаров с таким названием.").withSelected(modification);
        List<Part> compatible = new ArrayList<>();
        boolean demo = false;
        try {
            for (Part p : candidates) {
                FapiFitmentService.Match match = fitment.matches(p,modification);
                if (match.matches()) compatible.add(p);
            }
        } catch (FapiClient.FapiException ex) {
            // NEVER interpret API errors as proof of incompatibility.
            // A previous user-provided FAPI response is available only for the educational Volvo example.
            if (modification != 109449L) return SearchResponse.info("FAPI_UNAVAILABLE",vehicle,
                    "Проверка применяемости FAPI недоступна: " + ex.getMessage())
                    .withSelected(modification);
            compatible.clear();
            for (Part p: candidates) if (fitment.demoMatch(p, modification).matches()) compatible.add(p);
            demo = true;
        }
        if (compatible.isEmpty()) return SearchResponse.info("NO_PARTS",vehicle,
                "FAPI не подтвердил применяемость ни одного из имеющихся товаров."
                        + (demo? " (Проверена демонстрационная выборка.)" : ""))
                .withSelected(modification);
        List<Long> ids = compatible.stream().map(Part::getId).toList();
        Map<Long,Integer> quantities = new HashMap<>();
        for (Stock stock: stocks.findByPartIdIn(ids)) quantities.put(stock.getPartId(), stock.getQuantity());
        List<FoundPart> result = compatible.stream().sorted(Comparator.comparing(Part::getName))
                .map(p -> new FoundPart(p.getId(),p.getManufacturer().getName(),p.getArticle(),
                        p.getName(),p.getPrice(),quantities.getOrDefault(p.getId(),0))).toList();
        return new SearchResponse("FOUND",vehicle,
                "Подобраны товары нашего магазина по применяемости FAPI к модификации."
                        + (demo? " ДЕМО: использован ранее сохранённый ответ FAPI, а не текущая проверка." : "")
                        + " Комплектацию и сторону установки перед покупкой необходимо проверить.",
                List.of(),result,modification);
    }

    private List<Part> findCandidates(String query) {
        // Read the complete local catalog in pages. Only matching names reach FAPI;
        // a database page size must never become a limit on search completeness.
        List<Part> candidates = new ArrayList<>();
        var pageable = PageRequest.of(0, 100);
        while (true) {
            var page = parts.findAllWithManufacturer(pageable);
            page.getContent().stream()
                    .filter(p -> p.getArticle() != null && !p.getArticle().isBlank())
                    .filter(p -> query.isBlank() || matchesStorePart(p.getName(), query))
                    .forEach(candidates::add);
            if (!page.hasNext()) return candidates;
            pageable = pageable.next();
        }
    }

    private static boolean isKnownVolvoDemo(String value) {
        String normalized = value.toLowerCase(Locale.ROOT).replace('ё','е');
        return (normalized.contains("volvo") || normalized.contains("вольво"))
                && (normalized.contains("xc90") || normalized.contains("хс90"))
                && (normalized.contains("d5") || normalized.contains("d5244t5"))
                && normalized.contains("2008");
    }
    private static String nullSafe(String s) { return s == null ? "" : s; }

    /** Restrict local names; actual applicability is checked against FAPI. */
    static boolean matchesStorePart(String title, String query) {
        String t = normalize(title), q = normalize(query);
        if (q.isBlank()) return true;
        if (q.contains("лев") && (t.contains("прав") || !t.contains("лев"))) return false;
        if (q.contains("прав") && (t.contains("лев") || !t.contains("прав"))) return false;
        if (q.contains("передн") && (t.contains("задн") || !t.contains("передн"))) return false;
        if (q.contains("задн") && (t.contains("передн") || !t.contains("задн"))) return false;
        String type = kind(q);
        if (!type.isBlank()) {
            boolean typeMatches = switch (type) {
                case "injector" -> hasAny(t,"форсунк","инжектор");
                case "arm" -> hasAny(t,"рычаг","рычаж");
                case "disc" -> hasAny(t,"диск") && hasAny(t,"тормозн");
                case "filter" -> hasAny(t,"фильтр");
                case "pad" -> hasAny(t,"колод");
                default -> true;
            };
            if (!typeMatches) return false;
        } else {
            for (String word: q.split(" ")) if (word.length()>3 && !t.contains(word)) return false;
        }
        if (type.equals("filter")) {
            for (String modifier: List.of("маслян","масля","воздуш","салон","топлив")) {
                if (q.contains(modifier) && !t.contains(modifier)) return false;
            }
        }
        if (type.equals("disc") && hasAny(t,"сцеплен","колесн")) return false;
        if (!hasAny(q,"проклад","кронштейн","ремкомплект","болт","кабел")
                && hasAny(t,"проклад","кронштейн","ремкомплект","болт","кабел")) return false;
        return true;
    }
    private static String kind(String q) {
        if (hasAny(q,"диск") && hasAny(q,"тормоз")) return "disc";
        if (hasAny(q,"форсунк","инжектор")) return "injector";
        if (hasAny(q,"рычаг","рычаж")) return "arm";
        if (q.contains("фильтр")) return "filter";
        if (q.contains("колод")) return "pad";
        return "";
    }
    private static boolean hasAny(String s, String... roots) {
        for (String root: roots) if (s.contains(root)) return true;
        return false;
    }
    private static String normalize(String s) {
        return s==null? "":s.toLowerCase(Locale.ROOT).replace('ё','е')
                .replaceAll("[^a-zа-я0-9]+"," ").trim();
    }
}
