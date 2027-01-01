package com.jaycodesx.mortgage.mcp.keys;

import com.jaycodesx.mortgage.mcp.keys.AgentApiKeyEvent.Type;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Issues, lists, revokes and checks the keys account holders use at the agent boundary
 * (ADR-0059).
 *
 * <p>A key is returned once, by {@link #issue}, and only its hash is kept. Nothing in this
 * class logs a key or writes any part of one to the event table.
 */
@Service
public class AgentApiKeyService {

    /** Allows the pricing tools. */
    public static final String SCOPE_PRICING_READ = "pricing:read";
    /** Reserved for staff tools. harbor-api only asks for it on behalf of an admin account. */
    public static final String SCOPE_STAFF_READ = "staff:read";
    public static final Set<String> KNOWN_SCOPES = Set.of(SCOPE_PRICING_READ, SCOPE_STAFF_READ);

    static final int MAX_ACTIVE_KEYS_PER_OWNER = 5;
    static final int MAX_NAME_LENGTH = 100;
    static final int MAX_REQUESTS_PER_MINUTE = 600;

    /** Repeated refusals and uses of one key are written at most this often. */
    private static final Duration WRITE_INTERVAL = Duration.ofMinutes(1);

    private final AgentApiKeyRepository keys;
    private final AgentApiKeyEventRepository events;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();
    private final ConcurrentHashMap<String, LocalDateTime> lastWrite = new ConcurrentHashMap<>();

    public AgentApiKeyService(AgentApiKeyRepository keys, AgentApiKeyEventRepository events, Clock clock) {
        this.keys = keys;
        this.events = events;
        this.clock = clock;
    }

    /** A newly created key. {@code key} is the only time the key itself is available. */
    public record IssuedKey(AgentApiKey record, String key) {
    }

    /** Who a presented key belongs to and what it may do. */
    public record Caller(Long keyId, String ownerSubject, Set<String> scopes, Integer requestsPerMinute) {
        public boolean hasScope(String scope) {
            return scopes.contains(scope);
        }
    }

    @Transactional
    public IssuedKey issue(String ownerSubject, String name, Set<String> scopes, Integer requestsPerMinute,
                           LocalDateTime expiresAt) {
        LocalDateTime now = now();
        String owner = ownerSubject == null ? "" : ownerSubject.trim();
        String label = name == null ? "" : name.trim();
        Set<String> wanted = scopes == null ? Set.of() : new LinkedHashSet<>(scopes);

        List<String> problems = new ArrayList<>();
        if (owner.isEmpty()) {
            problems.add("owner is required");
        }
        if (label.isEmpty() || label.length() > MAX_NAME_LENGTH) {
            problems.add("name is required and may be up to " + MAX_NAME_LENGTH + " characters");
        }
        if (wanted.isEmpty()) {
            problems.add("at least one scope is required");
        }
        wanted.stream().filter(scope -> !KNOWN_SCOPES.contains(scope)).sorted()
                .forEach(scope -> problems.add("unknown scope '" + scope + "'"));
        if (requestsPerMinute != null && (requestsPerMinute < 1 || requestsPerMinute > MAX_REQUESTS_PER_MINUTE)) {
            problems.add("requestsPerMinute must be between 1 and " + MAX_REQUESTS_PER_MINUTE);
        }
        if (expiresAt != null && !expiresAt.isAfter(now)) {
            problems.add("expiresAt must be in the future");
        }
        if (!problems.isEmpty()) {
            throw new IllegalArgumentException(String.join("; ", problems));
        }

        long active = keys.findByOwnerSubjectOrderByCreatedAtDescIdDesc(owner).stream()
                .filter(key -> "ACTIVE".equals(key.statusAt(now)))
                .count();
        if (active >= MAX_ACTIVE_KEYS_PER_OWNER) {
            throw new IllegalArgumentException("An account can have " + MAX_ACTIVE_KEYS_PER_OWNER
                    + " active keys. Revoke one before creating another.");
        }

        String prefix = ApiKeyFormat.newPrefix(random);
        while (keys.existsByKeyPrefix(prefix)) {
            prefix = ApiKeyFormat.newPrefix(random);
        }
        String key = ApiKeyFormat.newKey(prefix, random);
        AgentApiKey saved = keys.save(new AgentApiKey(prefix, ApiKeyFormat.hash(key), owner, label, wanted,
                requestsPerMinute, now, expiresAt));
        events.save(new AgentApiKeyEvent(saved.getId(), Type.CREATED, owner, null, now));
        return new IssuedKey(saved, key);
    }

    @Transactional(readOnly = true)
    public List<AgentApiKey> list(String ownerSubject) {
        return keys.findByOwnerSubjectOrderByCreatedAtDescIdDesc(ownerSubject == null ? "" : ownerSubject.trim());
    }

    /**
     * Revokes one of the owner's keys. A key that belongs to someone else is reported the same
     * way as one that does not exist.
     */
    @Transactional
    public AgentApiKey revoke(Long id, String ownerSubject) {
        String owner = ownerSubject == null ? "" : ownerSubject.trim();
        AgentApiKey key = keys.findByIdAndOwnerSubject(id, owner)
                .orElseThrow(() -> new IllegalArgumentException("API key not found"));
        if (!key.isRevoked()) {
            LocalDateTime now = now();
            key.revoke(now);
            keys.save(key);
            events.save(new AgentApiKeyEvent(key.getId(), Type.REVOKED, owner, null, now));
        }
        return key;
    }

    /**
     * Checks something presented as a key. Empty means refuse, whatever the reason: the caller
     * is told the same thing for a key that never existed, one that was revoked and one that
     * expired.
     */
    @Transactional
    public Optional<Caller> authenticate(String presented) {
        Optional<AgentApiKey> found = ApiKeyFormat.prefixOf(presented).flatMap(keys::findByKeyPrefix);
        if (found.isEmpty() || !ApiKeyFormat.matches(presented, found.get().getKeyHash())) {
            return Optional.empty();
        }
        AgentApiKey key = found.get();
        LocalDateTime now = now();
        if (key.isRevoked()) {
            recordOccasionally(key.getId(), Type.REFUSED_REVOKED, null, now);
            return Optional.empty();
        }
        if (key.isExpiredAt(now)) {
            recordOccasionally(key.getId(), Type.REFUSED_EXPIRED, null, now);
            return Optional.empty();
        }
        if (dueForWrite("used:" + key.getId(), now)) {
            key.markUsed(now);
            keys.save(key);
        }
        return Optional.of(new Caller(key.getId(), key.getOwnerSubject(), Set.copyOf(key.scopeSet()),
                key.getRequestsPerMinute()));
    }

    /** Records an event every time it happens. */
    @Transactional
    public void record(Long keyId, Type type, String detail) {
        events.save(new AgentApiKeyEvent(keyId, type, null, detail, now()));
    }

    /**
     * Records an event at most once a minute per key and type, so a caller repeating a refused
     * request cannot fill the table.
     */
    @Transactional
    public void recordOccasionally(Long keyId, Type type, String detail) {
        recordOccasionally(keyId, type, detail, now());
    }

    @Transactional(readOnly = true)
    public List<AgentApiKeyEvent> events(Long keyId) {
        return events.findByKeyIdOrderByOccurredAtAscIdAsc(keyId);
    }

    private void recordOccasionally(Long keyId, Type type, String detail, LocalDateTime now) {
        if (dueForWrite(type + ":" + keyId, now)) {
            events.save(new AgentApiKeyEvent(keyId, type, null, detail, now));
        }
    }

    private boolean dueForWrite(String what, LocalDateTime now) {
        boolean[] due = {false};
        lastWrite.compute(what, (key, last) -> {
            if (last == null || !now.isBefore(last.plus(WRITE_INTERVAL))) {
                due[0] = true;
                return now;
            }
            return last;
        });
        return due[0];
    }

    private LocalDateTime now() {
        return LocalDateTime.now(clock);
    }
}
