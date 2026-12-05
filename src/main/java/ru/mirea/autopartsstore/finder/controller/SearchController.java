package ru.mirea.autopartsstore.finder.controller;

import org.springframework.web.bind.annotation.*;
import ru.mirea.autopartsstore.finder.dto.*;
import ru.mirea.autopartsstore.finder.service.PartFinderService;

@RestController
@RequestMapping("/api/part-finder")
public class SearchController {
    private final PartFinderService service;
    public SearchController(PartFinderService service) { this.service = service; }

    @PostMapping("/search")
    public SearchResponse search(@RequestBody SearchRequest request) {
        return service.search(request);
    }

}
