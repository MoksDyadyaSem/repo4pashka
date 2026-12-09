package edu.rutmiit.enterprise.library.api;

import edu.rutmiit.enterprise.library.domain.FilmStatus;

import java.util.UUID;

public record FilmResponse(
        UUID id,
        String title,
        String catalogCode,
        UUID directorId,
        String directorName,
        Integer releaseYear,
        FilmStatus status
) {
}
