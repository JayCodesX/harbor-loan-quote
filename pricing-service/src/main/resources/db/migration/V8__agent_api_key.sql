-- V8: Per-account API keys for the agent boundary (ADR-0059)
--
-- A key belongs to one account holder and is created by them. Only its SHA-256 hash is stored:
-- the key itself is shown once, when it is created, and cannot be read back from here.
-- key_prefix is the short public part of the key. It is how a presented key is found, and what
-- the owner sees in their list.
--
-- A key is never deleted. Revoking sets revoked_at, so the event history keeps pointing at a
-- row that still exists.

CREATE TABLE agent_api_key (
    id                  BIGINT       NOT NULL AUTO_INCREMENT,
    key_prefix          VARCHAR(16)  NOT NULL,
    key_hash            VARCHAR(64)  NOT NULL,
    owner_subject       VARCHAR(255) NOT NULL,
    name                VARCHAR(100) NOT NULL,
    scopes              VARCHAR(255) NOT NULL,
    requests_per_minute INT          NULL,
    created_at          DATETIME(6)  NOT NULL,
    expires_at          DATETIME(6)  NULL,
    revoked_at          DATETIME(6)  NULL,
    last_used_at        DATETIME(6)  NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_agent_api_key_prefix (key_prefix),
    KEY ix_agent_api_key_owner (owner_subject)
) ENGINE = InnoDB;

-- What happened to a key: created, revoked, refused, rate limited, session opened.
-- The key is named by id only. No part of a key is ever written here.
CREATE TABLE agent_api_key_event (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    key_id      BIGINT       NOT NULL,
    event_type  VARCHAR(30)  NOT NULL,
    actor       VARCHAR(255) NULL,
    detail      VARCHAR(255) NULL,
    occurred_at DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    KEY ix_agent_api_key_event_key (key_id, occurred_at),
    CONSTRAINT fk_agent_api_key_event_key
        FOREIGN KEY (key_id) REFERENCES agent_api_key (id)
) ENGINE = InnoDB;
