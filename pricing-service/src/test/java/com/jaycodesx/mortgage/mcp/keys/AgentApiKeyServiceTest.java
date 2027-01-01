package com.jaycodesx.mortgage.mcp.keys;

import com.jaycodesx.mortgage.mcp.keys.AgentApiKeyEvent.Type;
import com.jaycodesx.mortgage.mcp.keys.AgentApiKeyService.Caller;
import com.jaycodesx.mortgage.mcp.keys.AgentApiKeyService.IssuedKey;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.MySQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Per-account API keys against a real MySQL database and the real migration (ADR-0059).
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Testcontainers
@Import({AgentApiKeyService.class, AgentApiKeyServiceTest.TestBeans.class})
class AgentApiKeyServiceTest {

    private static final LocalDateTime START = LocalDateTime.of(2027, 1, 1, 9, 0);
    private static final String OWNER = "owner@example.com";
    private static final String SOMEONE_ELSE = "someone-else@example.com";
    private static final Set<String> PRICING = Set.of(AgentApiKeyService.SCOPE_PRICING_READ);

    @Container
    @ServiceConnection
    static MySQLContainer<?> mysql = new MySQLContainer<>("mysql:8.4");

    @TestConfiguration
    static class TestBeans {
        @Bean
        MovableClock clock() {
            return new MovableClock(START);
        }
    }

    /** A UTC clock the test can move, so expiry and the once-a-minute writes can be reached. */
    static class MovableClock extends Clock {
        private LocalDateTime now;

        MovableClock(LocalDateTime now) {
            this.now = now;
        }

        void set(LocalDateTime time) {
            this.now = time;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.toInstant(ZoneOffset.UTC);
        }
    }

    @Autowired
    AgentApiKeyService service;
    @Autowired
    AgentApiKeyRepository keys;
    @Autowired
    MovableClock clock;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    EntityManager entityManager;

    @BeforeEach
    void resetClock() {
        clock.set(START);
    }

    @Test
    void aNewKeyHasTheDocumentedShapeAndWorks() {
        IssuedKey issued = service.issue(OWNER, "My laptop", PRICING, null, null);

        assertThat(issued.key()).matches("hbr_[a-z0-9]{8}_[A-Za-z0-9_-]{43}");
        assertThat(issued.key()).startsWith("hbr_" + issued.record().getKeyPrefix() + "_");

        Optional<Caller> caller = service.authenticate(issued.key());

        assertThat(caller).isPresent();
        assertThat(caller.get().ownerSubject()).isEqualTo(OWNER);
        assertThat(caller.get().scopes()).containsExactly("pricing:read");
        assertThat(caller.get().keyId()).isEqualTo(issued.record().getId());
    }

    @Test
    void theKeyItselfIsNotStoredAnywhereOnlyItsHash() {
        IssuedKey issued = service.issue(OWNER, "My laptop", PRICING, null, null);
        entityManager.flush();
        String secret = issued.key().substring(issued.key().lastIndexOf('_', 12) + 1);

        List<Map<String, Object>> keyRows = jdbc.queryForList("SELECT * FROM agent_api_key");
        List<Map<String, Object>> eventRows = jdbc.queryForList("SELECT * FROM agent_api_key_event");

        assertThat(keyRows.toString() + eventRows.toString())
                .doesNotContain(issued.key())
                .doesNotContain(secret.substring(0, 20));
        assertThat(keyRows).singleElement().satisfies(row -> {
            assertThat(row.get("key_hash")).isEqualTo(ApiKeyFormat.hash(issued.key()));
            assertThat((String) row.get("key_hash")).hasSize(64);
        });
    }

    @Test
    void theRightPrefixWithTheWrongSecretIsRefused() {
        IssuedKey issued = service.issue(OWNER, "My laptop", PRICING, null, null);
        String forged = "hbr_" + issued.record().getKeyPrefix() + "_" + "A".repeat(43);

        assertThat(service.authenticate(forged)).isEmpty();
    }

    @Test
    void anythingNotShapedLikeAKeyIsRefused() {
        service.issue(OWNER, "My laptop", PRICING, null, null);

        for (String presented : new String[]{null, "", "test-key-123", "hbr_", "hbr_short_x",
                "hbr_UPPERCAS_" + "A".repeat(43), "x".repeat(5000)}) {
            assertThat(service.authenticate(presented)).as("presented: %s",
                    presented == null ? null : presented.substring(0, Math.min(20, presented.length()))).isEmpty();
        }
    }

    @Test
    void aRevokedKeyStopsWorkingAndBothFactsAreRecorded() {
        IssuedKey issued = service.issue(OWNER, "My laptop", PRICING, null, null);
        assertThat(service.authenticate(issued.key())).isPresent();

        AgentApiKey revoked = service.revoke(issued.record().getId(), OWNER);

        assertThat(revoked.statusAt(START)).isEqualTo("REVOKED");
        assertThat(service.authenticate(issued.key())).isEmpty();
        assertThat(service.events(issued.record().getId())).extracting(AgentApiKeyEvent::getEventType)
                .containsExactly(Type.CREATED, Type.REVOKED, Type.REFUSED_REVOKED);
        assertThat(service.events(issued.record().getId())).filteredOn(e -> e.getEventType() == Type.REVOKED)
                .singleElement().satisfies(event -> assertThat(event.getActor()).isEqualTo(OWNER));
    }

    @Test
    void nobodyCanRevokeAnotherAccountsKey() {
        IssuedKey issued = service.issue(OWNER, "My laptop", PRICING, null, null);

        assertThatThrownBy(() -> service.revoke(issued.record().getId(), SOMEONE_ELSE))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("API key not found");

        assertThat(service.authenticate(issued.key())).isPresent();
    }

    @Test
    void aKeyStopsWorkingWhenItExpires() {
        IssuedKey issued = service.issue(OWNER, "Short lived", PRICING, null, START.plusHours(1));
        assertThat(service.authenticate(issued.key())).isPresent();

        clock.set(START.plusHours(1));

        assertThat(service.authenticate(issued.key())).isEmpty();
        assertThat(issued.record().statusAt(START.plusHours(1))).isEqualTo("EXPIRED");
        assertThat(service.events(issued.record().getId())).extracting(AgentApiKeyEvent::getEventType)
                .containsExactly(Type.CREATED, Type.REFUSED_EXPIRED);
    }

    @Test
    void anOwnerSeesOnlyTheirOwnKeysNewestFirst() {
        service.issue(OWNER, "First", PRICING, null, null);
        clock.set(START.plusMinutes(5));
        service.issue(OWNER, "Second", PRICING, null, null);
        service.issue(SOMEONE_ELSE, "Theirs", PRICING, null, null);

        assertThat(service.list(OWNER)).extracting(AgentApiKey::getName).containsExactly("Second", "First");
        assertThat(service.list(SOMEONE_ELSE)).extracting(AgentApiKey::getName).containsExactly("Theirs");
        assertThat(service.list("nobody@example.com")).isEmpty();
    }

    @Test
    void anAccountIsLimitedToFiveActiveKeysAndRevokingFreesASlot() {
        IssuedKey first = service.issue(OWNER, "Key 1", PRICING, null, null);
        for (int i = 2; i <= 5; i++) {
            service.issue(OWNER, "Key " + i, PRICING, null, null);
        }

        assertThatThrownBy(() -> service.issue(OWNER, "Key 6", PRICING, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("5 active keys");

        service.revoke(first.record().getId(), OWNER);

        assertThat(service.issue(OWNER, "Key 6", PRICING, null, null).key()).startsWith("hbr_");
    }

    @Test
    void aBadRequestIsRefusedWithEveryProblemNamed() {
        assertThatThrownBy(() -> service.issue(" ", " ", Set.of("pricing:read", "admin:everything"), 0,
                START.minusMinutes(1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("owner is required")
                .hasMessageContaining("name is required")
                .hasMessageContaining("unknown scope 'admin:everything'")
                .hasMessageContaining("requestsPerMinute must be between 1 and 600")
                .hasMessageContaining("expiresAt must be in the future");

        assertThatThrownBy(() -> service.issue(OWNER, "No scopes", Set.of(), null, null))
                .hasMessageContaining("at least one scope is required");
        assertThat(keys.count()).isZero();
    }

    @Test
    void repeatedRefusalsOfOneKeyAreRecordedAtMostOnceAMinute() {
        IssuedKey issued = service.issue(OWNER, "My laptop", PRICING, null, null);
        service.revoke(issued.record().getId(), OWNER);

        for (int i = 0; i < 25; i++) {
            service.authenticate(issued.key());
        }
        assertThat(refusals(issued)).isEqualTo(1);

        clock.set(START.plusMinutes(1));
        service.authenticate(issued.key());
        service.authenticate(issued.key());

        assertThat(refusals(issued)).isEqualTo(2);
    }

    @Test
    void usingAKeyRecordsWhenItWasLastUsed() {
        IssuedKey issued = service.issue(OWNER, "My laptop", PRICING, null, null);
        assertThat(issued.record().getLastUsedAt()).isNull();

        clock.set(START.plusMinutes(10));
        service.authenticate(issued.key());

        assertThat(keys.findById(issued.record().getId()).orElseThrow().getLastUsedAt())
                .isEqualTo(START.plusMinutes(10));
    }

    private long refusals(IssuedKey issued) {
        return service.events(issued.record().getId()).stream()
                .filter(event -> event.getEventType() == Type.REFUSED_REVOKED)
                .count();
    }
}
