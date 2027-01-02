package com.jaycodesx.mortgage.mcp.keys;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * Something that happened to a key (ADR-0059). The key is named by id. No part of a key is
 * ever stored here.
 */
@Entity
@Table(name = "agent_api_key_event")
public class AgentApiKeyEvent {

    public enum Type {
        /** The owner created the key. */
        CREATED,
        /** The owner revoked the key. */
        REVOKED,
        /** An agent opened an MCP session with the key. */
        SESSION_OPENED,
        /** The key was presented after it had been revoked. */
        REFUSED_REVOKED,
        /** The key was presented after it had expired. */
        REFUSED_EXPIRED,
        /** The key does not carry the scope the endpoint needs. */
        REFUSED_SCOPE,
        /** The key went over its rate limit. */
        RATE_LIMITED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, updatable = false)
    private Long keyId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 30)
    private Type eventType;

    /** Who did it, for the events a person causes. Null for the events a request causes. */
    @Column(updatable = false)
    private String actor;

    @Column(updatable = false)
    private String detail;

    @Column(nullable = false, updatable = false)
    private LocalDateTime occurredAt;

    protected AgentApiKeyEvent() {
        // JPA only
    }

    public AgentApiKeyEvent(Long keyId, Type eventType, String actor, String detail, LocalDateTime occurredAt) {
        this.keyId = keyId;
        this.eventType = eventType;
        this.actor = actor;
        this.detail = detail;
        this.occurredAt = occurredAt;
    }

    public Long getId() { return id; }
    public Long getKeyId() { return keyId; }
    public Type getEventType() { return eventType; }
    public String getActor() { return actor; }
    public String getDetail() { return detail; }
    public LocalDateTime getOccurredAt() { return occurredAt; }
}
