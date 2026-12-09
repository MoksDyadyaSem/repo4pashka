package edu.rutmiit.enterprise.library.api;

import edu.rutmiit.enterprise.library.service.CatalogService;
import edu.rutmiit.enterprise.library.service.RecommendationClient;
import org.springframework.context.annotation.Profile;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@Profile("!session-auth")
@RequestMapping("/api/films")
public class RecommendationController {
    private final CatalogService catalog;
    private final RecommendationClient recommendations;

    public RecommendationController(CatalogService catalog, RecommendationClient recommendations) {
        this.catalog = catalog;
        this.recommendations = recommendations;
    }

    @GetMapping("/{id}/recommendation")
    @PreAuthorize("hasAnyRole('READER','EDITOR')")
    public RecommendationResponse recommendation(@PathVariable UUID id) {
        catalog.film(id);
        return recommendations.recommend(id);
    }
}

