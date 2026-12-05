package ru.mirea.autopartsstore.vin.service;

import org.junit.jupiter.api.Test;
import ru.mirea.autopartsstore.integration.fapi.client.FapiClient;
import ru.mirea.autopartsstore.fitment.repository.VehicleApplicationRepository;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class VinServiceTest {
    private final FapiClient fapi = mock(FapiClient.class);
    private final VehicleApplicationRepository repository = mock(VehicleApplicationRepository.class);
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void demoVinDoesNotConsumeFapiCredits() {
        var response = new VinService(fapi, repository, true)
                .decodeWithVehicle("YV1CM713691510241");
        assertEquals("DEMO", response.source());
        assertEquals(109449L, response.fapiModificationId());
        assertTrue(response.message().contains("Демонстрационное"));
        verifyNoInteractions(fapi);
    }

    @Test
    void realVinUsesFapiWhenNotInDemoRegistry() throws Exception {
        String vin = "WVWZZZ1JZXW000001";
        when(fapi.vin(vin)).thenReturn(json.readTree("""
                {"confidence":"exact","dt_type_id":12345,"brand_name":"Volkswagen", "model_name":"Golf","model_year":1999}
                """));
        var response = new VinService(fapi, repository, true).decodeWithVehicle(vin);
        assertEquals("FAPI", response.source());
        assertEquals(12345L, response.fapiModificationId());
        assertEquals("Golf", response.model());
        verify(fapi).vin(vin);
    }

    @Test
    void partialVinDoesNotAssertPreciseFitment() throws Exception {
        String vin = "WVWZZZ1JZXW000001";
        when(fapi.vin(vin)).thenReturn(json.readTree("""
                {"confidence":"partial","dt_type_id":12345,"brand_name":"Volkswagen", "model_name":"Golf"}
                """));
        var response = new VinService(fapi, repository, true).decodeWithVehicle(vin);
        assertNull(response.fapiModificationId());
        assertEquals("FAPI", response.source());
    }

    @Test
    void paidServiceUnavailableReturnsExplicitStatus() {
        String vin = "WVWZZZ1JZXW000001";
        when(fapi.vin(vin)).thenThrow(new FapiClient.FapiException("HTTP 402"));
        var response = new VinService(fapi, repository, true).decodeWithVehicle(vin);
        assertEquals("UNAVAILABLE", response.source());
        assertTrue(response.message().contains("402"));
    }

    @Test
    void forbidsFictitiousVinAlphabet() {
        assertThrows(IllegalArgumentException.class,
                () -> new VinService(fapi, repository, true).decodeWithVehicle("VLVXC90O123456789"));
        verifyNoInteractions(fapi);
    }
}
