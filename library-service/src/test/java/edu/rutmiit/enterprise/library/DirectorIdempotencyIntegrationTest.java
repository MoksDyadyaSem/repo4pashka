package edu.rutmiit.enterprise.library;

import edu.rutmiit.enterprise.library.api.ApiException;
import edu.rutmiit.enterprise.library.api.CreateDirectorRequest;
import edu.rutmiit.enterprise.library.service.IdempotentDirectorService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties = "management.server.port=0")
@ActiveProfiles("session-auth")
@Testcontainers(disabledWithoutDocker = true)
class DirectorIdempotencyIntegrationTest {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17.6-alpine");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired IdempotentDirectorService service;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;

    @Test
    void sameKeyReplaysSameSnapshotWithoutCreatingAnotherDirector() {
        UUID key = UUID.randomUUID();
        String name = "Replay " + key;
        var first = service.create("editor", key, new CreateDirectorRequest(name));
        var repeat = service.create("editor", key, new CreateDirectorRequest(" " + name + " "));
        assertThat(first.replayed()).isFalse();
        assertThat(repeat.replayed()).isTrue();
        assertThat(repeat.director()).isEqualTo(first.director());
        assertThat(countDirectors(name)).isEqualTo(1);
        jdbc.update("update directors set name = 'Renamed' where id = ?", first.director().id());
        assertThat(service.create("editor", key, new CreateDirectorRequest(name)).director()).isEqualTo(first.director());
    }

    @Test
    void changedPayloadIsRejectedWithoutAnotherEffect() {
        UUID key = UUID.randomUUID();
        service.create("editor", key, new CreateDirectorRequest("First " + key));
        assertThatThrownBy(() -> service.create("editor", key, new CreateDirectorRequest("Second " + key)))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT));
        assertThat(countDirectors("Second " + key)).isZero();
    }

    @Test
    void sameKeyFromDifferentPrincipalsDoesNotLeakAnotherResult() {
        UUID key = UUID.randomUUID();
        var first = service.create("editor-a", key, new CreateDirectorRequest("Scoped " + key));
        var second = service.create("editor-b", key, new CreateDirectorRequest("Scoped " + key));
        assertThat(second.replayed()).isFalse();
        assertThat(second.director().id()).isNotEqualTo(first.director().id());
    }

    @Test
    void expiredKeyIsNotSilentlyReused() {
        UUID key = UUID.randomUUID();
        String name = "Expired " + key;
        service.create("editor", key, new CreateDirectorRequest(name));
        jdbc.update("update director_idempotency set expires_at = clock_timestamp() - interval '1 second' where operation_key = ?", key);
        assertThatThrownBy(() -> service.create("editor", key, new CreateDirectorRequest(name)))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.GONE));
        assertThat(countDirectors(name)).isEqualTo(1);
    }

    @Test
    void outerRollbackRemovesBothEffectAndKey() {
        UUID key = UUID.randomUUID();
        String name = "Rollback " + key;
        assertThatThrownBy(() -> new TransactionTemplate(transactions).execute(status -> {
            service.create("editor", key, new CreateDirectorRequest(name));
            throw new IllegalStateException("Отказ до фиксации");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(countDirectors(name)).isZero();
        assertThat(countKeys(key)).isZero();
        assertThat(service.create("editor", key, new CreateDirectorRequest(name)).replayed()).isFalse();
    }

    @Test
    void databaseErrorDoesNotLeaveAClaimedKey() {
        UUID key = UUID.randomUUID();
        assertThatThrownBy(() -> service.create("editor", key, new CreateDirectorRequest("x".repeat(201))))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(countKeys(key)).isZero();
        assertThat(service.create("editor", key, new CreateDirectorRequest("Corrected " + key)).replayed()).isFalse();
    }

    @Test
    void differentKeysRepresentTwoIntentionsEvenWithTheSameName() {
        String name = "Two intentions " + UUID.randomUUID();
        var first = service.create("editor", UUID.randomUUID(), new CreateDirectorRequest(name));
        var second = service.create("editor", UUID.randomUUID(), new CreateDirectorRequest(name));
        assertThat(second.director().id()).isNotEqualTo(first.director().id());
        assertThat(countDirectors(name)).isEqualTo(2);
    }

    @Test
    void waitingForConcurrentOwnerIsBoundedAndDoesNotApplyAnotherEffect() throws Exception {
        UUID key = UUID.randomUUID();
        String name = "Lock owner " + key;
        var claimed = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var pool = Executors.newSingleThreadExecutor()) {
            var owner = pool.submit(() -> new TransactionTemplate(transactions).execute(status -> {
                var result = service.create("editor", key, new CreateDirectorRequest(name));
                claimed.countDown();
                try {
                    if (!release.await(8, TimeUnit.SECONDS)) { throw new IllegalStateException("Тест не освободил владельца"); }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(interrupted);
                }
                return result;
            }));
            try {
                assertThat(claimed.await(5, TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(() -> service.create("editor", key, new CreateDirectorRequest(name)))
                        .isInstanceOfSatisfying(ApiException.class,
                                error -> assertThat(error.getStatus()).isEqualTo(HttpStatus.CONFLICT));
            } finally {
                release.countDown();
            }
            assertThat(owner.get(5, TimeUnit.SECONDS).replayed()).isFalse();
            assertThat(countDirectors(name)).isEqualTo(1);
            assertThat(countKeys(key)).isEqualTo(1);
        }
    }

    @Test
    void concurrentDuplicatesCommitOneEffect() throws Exception {
        UUID key = UUID.randomUUID();
        String name = "Concurrent " + key;
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> { start.await(); return service.create("editor", key, new CreateDirectorRequest(name)); });
            var second = pool.submit(() -> { start.await(); return service.create("editor", key, new CreateDirectorRequest(name)); });
            start.countDown();
            var a = first.get(8, TimeUnit.SECONDS);
            var b = second.get(8, TimeUnit.SECONDS);
            assertThat(a.director()).isEqualTo(b.director());
            assertThat(a.replayed()).isNotEqualTo(b.replayed());
            assertThat(countDirectors(name)).isEqualTo(1);
            assertThat(countKeys(key)).isEqualTo(1);
        }
    }

    int countDirectors(String name) {
        return jdbc.queryForObject("select count(*) from directors where name = ?", Integer.class, name);
    }

    @Test
    void missingPrincipalIsRejectedBeforeAnyEffect() {
        String name="Missing subject " + UUID.randomUUID();
        for (String principal : new String[]{null, "", " "}) {
            assertThatThrownBy(() -> service.create(principal, UUID.randomUUID(), new CreateDirectorRequest(name)))
                    .isInstanceOfSatisfying(ApiException.class, failure ->
                            assertThat(failure.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED));
        }
        assertThat(countDirectors(name)).isZero();
    }

    int countKeys(UUID key) {
        return jdbc.queryForObject("select count(*) from director_idempotency where operation_key = ?", Integer.class, key);
    }
}
