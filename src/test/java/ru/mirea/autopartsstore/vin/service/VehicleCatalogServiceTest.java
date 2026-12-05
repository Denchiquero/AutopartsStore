package ru.mirea.autopartsstore.vin.service;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import ru.mirea.autopartsstore.integration.fapi.client.FapiClient;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class VehicleCatalogServiceTest {
    private final FapiClient fapi = mock(FapiClient.class);
    private final JsonMapper json = JsonMapper.builder().build();

    @ParameterizedTest
    @ValueSource(strings = {"1.6", "1,6"})
    void displacementExcludesOtherEngines(String displacement) {
        when(fapi.brands()).thenReturn(json.readTree("[{\"dbi\":1,\"ds\":\"SKODA\"}]"));
        when(fapi.models(1)).thenReturn(json.readTree("[{\"dbi\":10,\"d\":\"OCTAVIA\",\"fd\":\"SKODA OCTAVIA\"}]"));
        when(fapi.modifications(10)).thenReturn(json.readTree("""
                [{"dbi":101,"fd":"OCTAVIA 1.6 MPI","capacity":"1.6"},
                 {"dbi":102,"fd":"OCTAVIA 2.0 TDI","capacity":"2.0"}]
                """));

        var matches = new VehicleCatalogService(fapi).findModifications("Skoda Octavia 2008 " + displacement);

        assertEquals(List.of(101L), matches.stream().map(m -> m.id()).toList());
    }

    @ParameterizedTest
    @ValueSource(strings = {"2.4", "2,4"})
    void marketingNameDoesNotBypassDisplacement(String displacement) {
        when(fapi.brands()).thenReturn(json.readTree("[{\"dbi\":1,\"ds\":\"VOLVO\"}]"));
        when(fapi.models(1)).thenReturn(json.readTree("[{\"dbi\":10,\"d\":\"XC90\",\"fd\":\"VOLVO XC90\"}]"));
        when(fapi.modifications(10)).thenReturn(json.readTree("""
                [{"dbi":101,"fd":"XC90 D5 2.4","capacity":"2.4"},
                 {"dbi":102,"fd":"XC90 D5 2.0","capacity":"2.0"}]
                """));

        var matches = new VehicleCatalogService(fapi).findModifications("Вольво XC90 D5 " + displacement);

        assertEquals(List.of(101L), matches.stream().map(m -> m.id()).toList());
    }
}
