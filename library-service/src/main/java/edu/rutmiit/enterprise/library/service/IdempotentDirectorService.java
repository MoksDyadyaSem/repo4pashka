package edu.rutmiit.enterprise.library.service;

import edu.rutmiit.enterprise.library.api.ApiException;
import edu.rutmiit.enterprise.library.api.DirectorResponse;
import edu.rutmiit.enterprise.library.api.CreateDirectorRequest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;
import java.sql.SQLException;

@Service
public class IdempotentDirectorService {
    private static final String OPERATION = "create-director-v1";
    private final JdbcTemplate jdbc;
    private final CatalogService catalog;

    public IdempotentDirectorService(JdbcTemplate jdbc, CatalogService catalog) {
        this.jdbc = jdbc;
        this.catalog = catalog;
    }

    public record Result(DirectorResponse director, boolean replayed) {}
    private record Stored(String fingerprint, String state, UUID directorId, String name, boolean expired) {}

    @Transactional(isolation = Isolation.READ_COMMITTED, timeout = 3)
    public Result create(String principal, UUID key, CreateDirectorRequest request) {
        if (principal == null || principal.isBlank()) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "В токене отсутствует идентификатор пользователя");
        }
        // Ожидание конкурирующей транзакции ограничено и не превращается в зависший запрос.
        jdbc.execute("SET LOCAL lock_timeout = '1000ms'");
        jdbc.execute("SET LOCAL statement_timeout = '2000ms'");
        String name = request.name().trim();
        String fingerprint = fingerprint(name);
        int claimed;
        try {
            claimed = jdbc.update("""
                INSERT INTO director_idempotency(principal_id, operation, operation_key, request_fingerprint, state)
                VALUES (?, ?, ?, ?, 'IN_PROGRESS') ON CONFLICT DO NOTHING
                """, principal, OPERATION, key, fingerprint);
        } catch (DataAccessException failure) {
            // Классы-обёртки зависят от translator; PostgreSQL SQLSTATE устойчивее для этого случая.
            if (failure.getMostSpecificCause() instanceof SQLException sql && "55P03".equals(sql.getSQLState())) {
                throw new ApiException(HttpStatus.CONFLICT, "Конкурирующая команда ещё выполняется; повторите тот же ключ позже");
            }
            throw failure;
        }
        if (claimed == 0) {
            // Это отдельная команда: READ COMMITTED видит уже зафиксированную запись победителя.
            Stored stored = jdbc.queryForObject("""
                    SELECT request_fingerprint, state, director_id, response_name,
                           expires_at <= clock_timestamp() AS expired
                    FROM director_idempotency WHERE principal_id = ? AND operation = ? AND operation_key = ?
                    """, (row, index) -> new Stored(row.getString("request_fingerprint"), row.getString("state"),
                    row.getObject("director_id", UUID.class), row.getString("response_name"), row.getBoolean("expired")),
                    principal, OPERATION, key);
            if (stored == null) { throw new IllegalStateException("Запись ключа не найдена после конфликта"); }
            if (stored.expired()) {
                throw new ApiException(HttpStatus.GONE, "Срок ключа истёк; сначала согласуйте результат операции");
            }
            if (!stored.fingerprint().equals(fingerprint)) {
                throw new ApiException(HttpStatus.UNPROCESSABLE_CONTENT, "Ключ уже использован с другим именем режиссёра");
            }
            if (!stored.state().equals("COMPLETED")) {
                throw new ApiException(HttpStatus.CONFLICT, "Команда с этим ключом ещё выполняется");
            }
            return new Result(new DirectorResponse(stored.directorId(), stored.name()), true);
        }

        // Both writes must commit in the same PostgreSQL transaction.
        DirectorResponse director = catalog.createDirector(new CreateDirectorRequest(name));
        int completed = jdbc.update("""
                UPDATE director_idempotency SET state = 'COMPLETED', director_id = ?, response_name = ?
                WHERE principal_id = ? AND operation = ? AND operation_key = ?
                """, director.id(), director.name(), principal, OPERATION, key);
        if (completed != 1) { throw new IllegalStateException("Не удалось сохранить результат команды"); }
        return new Result(director, false);
    }

    static String fingerprint(String name) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(name.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("JDK обязан предоставлять SHA-256", impossible);
        }
    }
}
