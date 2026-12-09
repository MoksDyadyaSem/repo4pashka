package edu.rutmiit.enterprise.library.api;

import edu.rutmiit.enterprise.library.service.IdempotentDirectorService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;
import java.util.UUID;

@RestController
public class IdempotentDirectorController {
    private final IdempotentDirectorService directors;

    public IdempotentDirectorController(IdempotentDirectorService directors) {
        this.directors = directors;
    }

    @PostMapping("/api/directors/idempotent")
    @PreAuthorize("hasRole('EDITOR')")
    public ResponseEntity<DirectorResponse> create(Principal principal,
            @RequestHeader("Idempotency-Key") String rawKey, @Valid @RequestBody CreateDirectorRequest request) {
        if (!rawKey.matches("(?i)^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Idempotency-Key должен быть полным UUID без кавычек");
        }
        var result = directors.create(principal.getName(), UUID.fromString(rawKey), request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .header("Idempotency-Replayed", Boolean.toString(result.replayed())).body(result.director());
    }
}
