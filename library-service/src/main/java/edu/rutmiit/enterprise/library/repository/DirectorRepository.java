package edu.rutmiit.enterprise.library.repository;

import edu.rutmiit.enterprise.library.domain.DirectorEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface DirectorRepository extends JpaRepository<DirectorEntity, UUID> {
}

