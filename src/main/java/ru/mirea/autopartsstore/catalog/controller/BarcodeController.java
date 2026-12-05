package ru.mirea.autopartsstore.catalog.controller;

import org.springframework.web.bind.annotation.*;
import ru.mirea.autopartsstore.catalog.service.BarcodeLookupService;
import java.util.List;

/** Only admins may resolve barcodes, preventing anonymous depletion of FAPI credits. */
@RestController
@RequestMapping("/api/admin/barcodes")
public class BarcodeController {
    private final BarcodeLookupService lookup;
    public BarcodeController(BarcodeLookupService lookup) { this.lookup = lookup; }

    @GetMapping("/resolve")
    public List<BarcodeLookupService.BarcodeProduct> resolve(@RequestParam String code) {
        return lookup.lookup(code);
    }
}
