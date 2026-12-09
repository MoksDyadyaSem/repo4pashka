package edu.rutmiit.enterprise.library.service;

import edu.rutmiit.enterprise.library.api.ApiException;
import edu.rutmiit.enterprise.library.api.DirectorResponse;
import edu.rutmiit.enterprise.library.api.FilmResponse;
import edu.rutmiit.enterprise.library.api.CreateDirectorRequest;
import edu.rutmiit.enterprise.library.api.CreateFilmRequest;
import edu.rutmiit.enterprise.library.domain.DirectorEntity;
import edu.rutmiit.enterprise.library.domain.FilmEntity;
import edu.rutmiit.enterprise.library.repository.DirectorRepository;
import edu.rutmiit.enterprise.library.repository.FilmRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class CatalogService {
    private final DirectorRepository directorRepository;
    private final FilmRepository filmRepository;
    private final FilmCreatedEvents events;

    public CatalogService(DirectorRepository directorRepository, FilmRepository filmRepository, FilmCreatedEvents events) {
        this.directorRepository = directorRepository;
        this.filmRepository = filmRepository;
        this.events = events;
    }

    @Transactional
    public DirectorResponse createDirector(CreateDirectorRequest request) {
        DirectorEntity director = directorRepository.save(
                new DirectorEntity(UUID.randomUUID(), request.name().trim())
        );
        return new DirectorResponse(director.getId(), director.getName());
    }

    @Transactional(readOnly = true)
    public List<DirectorResponse> directors() {
        return directorRepository.findAll().stream()
                .map(director -> new DirectorResponse(director.getId(), director.getName()))
                .toList();
    }

    @Transactional
    public FilmResponse createFilm(CreateFilmRequest request) {
        if (filmRepository.existsByCatalogCode(request.catalogCode())) {
            throw new ApiException(HttpStatus.CONFLICT, "Фильм с таким кодом каталога уже существует");
        }
        DirectorEntity director = directorRepository.findById(request.directorId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Режиссёр не найден"));
        FilmEntity film = filmRepository.save(new FilmEntity(
                UUID.randomUUID(),
                request.title().trim(),
                request.catalogCode(),
                director,
                request.releaseYear()
        ));
        events.append(film);
        return toResponse(film);
    }

    @Transactional(readOnly = true)
    public List<FilmResponse> films() {
        return filmRepository.findAll().stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public FilmResponse film(UUID id) {
        FilmEntity film = filmRepository.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Фильм не найден"));
        return toResponse(film);
    }

    private FilmResponse toResponse(FilmEntity film) {
        return new FilmResponse(
                film.getId(),
                film.getTitle(),
                film.getCatalogCode(),
                film.getDirector().getId(),
                film.getDirector().getName(),
                film.getReleaseYear(),
                film.getStatus()
        );
    }
}
