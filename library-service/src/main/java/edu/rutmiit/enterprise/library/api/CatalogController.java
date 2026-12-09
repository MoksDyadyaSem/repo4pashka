package edu.rutmiit.enterprise.library.api;

import edu.rutmiit.enterprise.library.service.CatalogService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class CatalogController {
    private final CatalogService catalog;

    public CatalogController(CatalogService catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/directors")
    @PreAuthorize("hasAnyRole('READER','EDITOR')")
    List<DirectorResponse> directors() {
        return catalog.directors();
    }

    @PostMapping("/directors")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('EDITOR')")
    DirectorResponse createDirector(@Valid @RequestBody CreateDirectorRequest request) {
        return catalog.createDirector(request);
    }

    @GetMapping("/films")
    @PreAuthorize("hasAnyRole('READER','EDITOR')")
    List<FilmResponse> films() {
        return catalog.films();
    }

    @GetMapping("/films/{id}")
    @PreAuthorize("hasAnyRole('READER','EDITOR')")
    FilmResponse film(@PathVariable UUID id) {
        return catalog.film(id);
    }

    @PostMapping("/films")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasRole('EDITOR')")
    FilmResponse createFilm(@Valid @RequestBody CreateFilmRequest request) {
        return catalog.createFilm(request);
    }
}

