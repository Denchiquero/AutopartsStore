package ru.mirea.autopartsstore.catalog.service;

import org.junit.jupiter.api.Test;
import ru.mirea.autopartsstore.integration.fapi.client.FapiClient;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BarcodeLookupServiceTest {
    @Test
    void barcodeResolvesToManufacturerAndArticleNotBarcodeAsArticle() throws Exception {
        FapiClient fapi = mock(FapiClient.class);
        var json = new ObjectMapper();
        when(fapi.barcode("4019064140399")).thenReturn(json.readTree("""
            {"manufacturerList":{"mf":[{"i":10,"dbi":11632,"ds":"BOSCH","da":"BOSCH"}]},
             "productList":{"p":[{"i":1,"mfi":10,"n":"0 445 110 251","ns":"0445110251"}]}}
            """));
        var result = new BarcodeLookupService(fapi).lookup("4019064140399");
        assertEquals(1,result.size());
        assertEquals("BOSCH",result.getFirst().manufacturer());
        assertEquals(11632L,result.getFirst().fapiManufacturerId());
        assertEquals("0 445 110 251",result.getFirst().article());
    }

    @Test
    void rejectsWrongBarcodeLengthBeforePaidLookup() {
        FapiClient fapi = mock(FapiClient.class);
        assertThrows(IllegalArgumentException.class,
                () -> new BarcodeLookupService(fapi).lookup("1234"));
        verifyNoInteractions(fapi);
    }
}
