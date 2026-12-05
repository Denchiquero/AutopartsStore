package ru.mirea.autopartsstore.finder.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import ru.mirea.autopartsstore.catalog.entity.Manufacturer;
import ru.mirea.autopartsstore.catalog.entity.Part;
import ru.mirea.autopartsstore.catalog.repository.PartRepository;
import ru.mirea.autopartsstore.finder.dto.Modification;
import ru.mirea.autopartsstore.finder.dto.SearchRequest;
import ru.mirea.autopartsstore.fitment.service.FapiFitmentService;
import ru.mirea.autopartsstore.vin.service.VehicleCatalogService;
import ru.mirea.autopartsstore.inventory.entity.Stock;
import ru.mirea.autopartsstore.inventory.repository.StockRepository;
import ru.mirea.autopartsstore.vin.dto.VinResponse;
import ru.mirea.autopartsstore.vin.service.VinService;
import ru.mirea.autopartsstore.integration.fapi.client.FapiClient;

import java.math.BigDecimal;
import java.util.List;
import java.util.stream.LongStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PartFinderServiceTest {
    private final VinService vin = mock(VinService.class);
    private final VehicleCatalogService catalog = mock(VehicleCatalogService.class);
    private final FapiFitmentService fapiFitment = mock(FapiFitmentService.class);
    private final PartRepository parts = mock(PartRepository.class);
    private final StockRepository stocks = mock(StockRepository.class);

    private PartFinderService service() { return new PartFinderService(vin,catalog,fapiFitment,parts,stocks); }

    @Test
    void vehicleIsDeterminedWithoutOwnStoreProducts() {
        when(catalog.findModifications("Skoda Octavia 2008"))
                .thenReturn(List.of(new Modification(101,"Octavia 1.6 MPI"),new Modification(102,"Octavia 1.9 TDI")));
        var result = service().identify(new SearchRequest("Skoda Octavia 2008",null,null));
        assertEquals("CHOOSE_MODIFICATION",result.status());
        assertEquals(2,result.modifications().size());
        verifyNoInteractions(parts, fapiFitment, stocks);
    }

    @Test
    void onlyPartsValidatedByFapiAreShown() {
        Part bosch = product(12,"BOSCH","0 445 110 251","Форсунка топливная");
        Part unrelated = product(13,"BOSCH","ABC","Форсунка топливная");
        when(parts.findAllWithManufacturer(any())).thenReturn(new PageImpl<>(List.of(bosch,unrelated)));
        when(fapiFitment.matches(bosch,109449L)).thenReturn(new FapiFitmentService.Match(true,false));
        when(fapiFitment.matches(unrelated,109449L)).thenReturn(new FapiFitmentService.Match(false,false));
        Stock stock = new Stock(); stock.setPartId(12L); stock.setQuantity(3);
        when(stocks.findByPartIdIn(List.of(12L))).thenReturn(List.of(stock));
        var result = service().search(new SearchRequest("Volvo XC90", "форсунка",109449L));
        assertEquals("FOUND",result.status());
        assertEquals(1,result.parts().size());
        assertEquals(12L,result.parts().getFirst().localPartId());
        assertEquals(3,result.parts().getFirst().stockQuantity());
    }

    @Test
    void fapiErrorDoesNotBecomeFalseNoParts() {
        Part p = product(1,"BOSCH","123","Рычаг передний левый");
        when(parts.findAllWithManufacturer(any())).thenReturn(new PageImpl<>(List.of(p)));
        when(fapiFitment.matches(p,123L)).thenThrow(new FapiClient.FapiException("HTTP 402"));
        var r = service().search(new SearchRequest("Audi A3", "рычаг передний левый",123L));
        assertEquals("FAPI_UNAVAILABLE",r.status());
        assertTrue(r.message().contains("402"));
    }

    @Test
    void resolvesVinThroughVinServiceOnly() {
        when(vin.decodeWithVehicle("YV1CM713691510241")).thenReturn(new VinResponse(
                null,"YV1CM713691510241","VOLVO","XC90","I (275)",2008,
                null,null,null,null,null,null,null,109449L,"DEMO","Проверка ограничена"));
        var r = service().identify(new SearchRequest("YV1CM713691510241",null,null));
        assertEquals("VEHICLE_IDENTIFIED",r.status());
        assertEquals(109449L,r.selectedModificationId());
        verifyNoInteractions(catalog,parts,fapiFitment);
    }

    @Test
    void separateArticleFromBarcodeAndSidePosition() {
        assertTrue(PartFinderService.matchesStorePart("Диск тормозной передний","тормозной диск передний"));
        assertFalse(PartFinderService.matchesStorePart("Диск тормозной задний","тормозной диск передний"));
        assertFalse(PartFinderService.matchesStorePart("Кронштейн форсунки","форсунка топливная"));
        assertTrue(PartFinderService.matchesStorePart("Форсунка топливная","топливная форсунка"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "форсунка"})
    void searchesBeyondFirstDatabasePage(String query) {
        List<Part> firstPage = LongStream.rangeClosed(1, 100)
                .mapToObj(id -> product(id, "BOSCH", "FILTER-" + id, "Фильтр масляный"))
                .toList();
        Part injector = product(101, "BOSCH", "123", "Форсунка топливная");
        when(parts.findAllWithManufacturer(PageRequest.of(0, 100)))
                .thenReturn(new PageImpl<>(firstPage, PageRequest.of(0, 100), 101));
        when(parts.findAllWithManufacturer(PageRequest.of(1, 100)))
                .thenReturn(new PageImpl<>(List.of(injector), PageRequest.of(1, 100), 101));
        when(fapiFitment.matches(any(), eq(123L))).thenReturn(new FapiFitmentService.Match(false, false));
        when(fapiFitment.matches(injector, 123L)).thenReturn(new FapiFitmentService.Match(true, false));
        when(stocks.findByPartIdIn(List.of(101L))).thenReturn(List.of());

        var result = service().search(new SearchRequest("Skoda Octavia", query, 123L));

        assertEquals("FOUND", result.status());
        assertEquals(List.of(101L), result.parts().stream().map(p -> p.localPartId()).toList());
        assertFalse(result.message().contains("первые 50"));
        if (!query.isBlank()) verify(fapiFitment, times(1)).matches(any(), anyLong());
    }

    @Test
    void preservesVolvoOfflineDemonstration() {
        Part injector = product(1, "BOSCH", "0445110251", "Форсунка топливная");
        when(catalog.findModifications("Volvo XC90 2008 D5"))
                .thenThrow(new FapiClient.FapiException("Subscription unavailable"));
        when(parts.findAllWithManufacturer(any())).thenReturn(new PageImpl<>(List.of(injector)));
        when(fapiFitment.matches(injector, 109449L)).thenThrow(new FapiClient.FapiException("Subscription unavailable"));
        when(fapiFitment.demoMatch(injector, 109449L)).thenReturn(new FapiFitmentService.Match(true, true));
        when(stocks.findByPartIdIn(List.of(1L))).thenReturn(List.of());

        var result = service().search(new SearchRequest("Volvo XC90 2008 D5", "форсунка", null));

        assertEquals("FOUND", result.status());
        assertEquals(109449L, result.selectedModificationId());
        assertTrue(result.message().contains("ДЕМО"));
        assertEquals(1L, result.parts().getFirst().localPartId());
    }

    private static Part product(long id, String brand, String article, String name) {
        Part p = new Part(); p.setId(id);p.setName(name);p.setArticle(article);
        p.setPrice(new BigDecimal("12900.00"));
        Manufacturer m = new Manufacturer();m.setName(brand);p.setManufacturer(m);
        return p;
    }
}
