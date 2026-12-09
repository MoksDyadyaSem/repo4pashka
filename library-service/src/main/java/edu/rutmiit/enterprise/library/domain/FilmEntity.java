package edu.rutmiit.enterprise.library.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.util.UUID;

@Entity
@Table(name = "films")
public class FilmEntity {
    @Id
    private UUID id;

    @Column(nullable = false, length = 300)
    private String title;

    @Column(name = "catalog_code", nullable = false, unique = true, length = 20)
    private String catalogCode;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "director_id", nullable = false)
    private DirectorEntity director;

    @Column(name = "release_year")
    private Integer releaseYear;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private FilmStatus status;

    @Version
    private long version;

    protected FilmEntity() {
    }

    public FilmEntity(UUID id, String title, String catalogCode, DirectorEntity director, Integer releaseYear) {
        this.id = id;
        this.title = title;
        this.catalogCode = catalogCode;
        this.director = director;
        this.releaseYear = releaseYear;
        this.status = FilmStatus.PUBLISHED;
    }

    public UUID getId() {
        return id;
    }

    public String getTitle() {
        return title;
    }

    public String getCatalogCode() {
        return catalogCode;
    }

    public DirectorEntity getDirector() {
        return director;
    }

    public Integer getReleaseYear() {
        return releaseYear;
    }

    public FilmStatus getStatus() {
        return status;
    }

    public long getVersion() {
        return version;
    }
}
