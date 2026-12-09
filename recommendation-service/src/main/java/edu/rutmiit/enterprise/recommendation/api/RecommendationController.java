package edu.rutmiit.enterprise.recommendation.api;

import edu.rutmiit.enterprise.recommendation.service.DiagnosticMode;
import edu.rutmiit.enterprise.recommendation.service.RecommendationService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/internal")
public class RecommendationController {
    private final RecommendationService recommendations;
    private final DiagnosticMode diagnostics;

    public RecommendationController(RecommendationService recommendations, DiagnosticMode diagnostics) {
        this.recommendations = recommendations;
        this.diagnostics = diagnostics;
    }

    @GetMapping("/recommendations/{filmId}")
    @PreAuthorize("hasRole('SERVICE')")
    public RecommendationResponse recommendations(@PathVariable UUID filmId) {
        return recommendations.recommend(filmId);
    }

    @GetMapping("/admin/info")
    @PreAuthorize("hasRole('OPERATOR')")
    public Map<String, String> info() {
        return Map.of("service", "recommendation-service", "status", "ok");
    }

    @PutMapping("/admin/failure-mode")
    @PreAuthorize("hasRole('OPERATOR')")
    public DiagnosticMode.Setting changeMode(@RequestParam DiagnosticMode.Mode mode,
                                             @RequestParam(defaultValue = "90") int seconds) {
        return diagnostics.change(mode, seconds);
    }

    @GetMapping("/admin/failure-mode")
    @PreAuthorize("hasRole('OPERATOR')")
    public DiagnosticMode.Setting currentMode() {
        return diagnostics.current();
    }

    public record RecommendationResponse(UUID filmId, List<String> titles) {
    }
}
