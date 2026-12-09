package edu.rutmiit.enterprise.library.api;

import java.util.List;
import java.util.UUID;

public record RecommendationResponse(UUID filmId, List<String> titles, boolean degraded, String reason) {
    public RecommendationResponse(UUID filmId, List<String> titles) {
        this(filmId, titles, false, null);
    }
}

