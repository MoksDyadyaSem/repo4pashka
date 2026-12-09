package edu.rutmiit.enterprise.library.service;

import java.util.List;
import java.util.UUID;

// Контракт внутреннего сервиса не содержит признаков деградации каталога.
public record RecommendationPayload(UUID filmId, List<String> titles) {
    public RecommendationPayload {
        if (filmId == null || titles == null) { throw new IllegalArgumentException("Неполный ответ рекомендаций"); }
        titles = List.copyOf(titles);
    }
}
