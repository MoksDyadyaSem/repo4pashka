package edu.rutmiit.enterprise.library.repository;

import edu.rutmiit.enterprise.library.domain.FilmEntity;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FilmRepository extends JpaRepository<FilmEntity, UUID> {
    boolean existsByCatalogCode(String catalogCode);

    @Override
    @EntityGraph(attributePaths = "director")
    List<FilmEntity> findAll();

    @Override
    @EntityGraph(attributePaths = "director")
    Optional<FilmEntity> findById(UUID id);
}

