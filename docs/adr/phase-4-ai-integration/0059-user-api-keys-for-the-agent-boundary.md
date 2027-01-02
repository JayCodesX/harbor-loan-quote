# ADR 0059: Each Account Holder Gets Their Own API Keys for the Agent Boundary

## Status
Accepted

## Date
2027-01-01

## Phase
4: AI Integration

---

## Context

ADR-0053 put an API key and a rate limit in front of the MCP endpoints. The keys were a list in configuration (`HARBOR_MCP_API_KEYS`), shared by whoever was given one. That was enough to show the boundary, and it has four problems once real people connect their own agents.

- A key says nothing about who is calling. Two people with the same key look the same.
- A key cannot be taken away from one person without changing it for everyone and restarting the service.
- A key never expires.
- The keys sit in configuration in plain text.

The tools planned next make this worse. A tool that reads an account holder's saved quotes has to know which account holder is asking, and a tool meant for staff has to know the caller is staff. A shared key can answer neither question.

Two things were checked before deciding.

**What the clients can send.** Claude Code can send a request header from the user's own machine. Claude's custom connectors (Claude Desktop and claude.ai) can send a fixed request header too, and accept `x-api-key` and `authorization` as header names. So a per-user key works for all three without an OAuth flow.

**What the MCP specification asks for.** Authorization is optional in the specification. When a server does implement it, the specification describes OAuth 2.1. It says nothing for or against API keys. OAuth is the better answer for a public, multi-tenant server, because the user never handles a long-lived secret. For this project it would add an authorization server and a consent flow to prove the same thing: the server knows who is calling and what they may do. That is recorded under Consequences as the next step, not built here.

---

## Decision

**Keys belong to an account and are created by its owner.** A signed-in user creates, lists and revokes their own keys from the account page. There is no shared key and no key in configuration.

**A key is shown once and stored as a hash.** A key looks like `hbr_<prefix>_<secret>`. The prefix is 8 characters and is stored in the clear so a key can be found and recognised in a list. The secret is 32 random bytes from a secure random source. Only the SHA-256 hash of the whole key is stored. The full key is returned once, when it is created, and cannot be read again.

SHA-256 without a work factor is the right hash here. Slow hashes such as bcrypt exist because passwords are short and guessable. A key with 256 bits of randomness cannot be guessed, so a fast hash loses nothing and keeps the check cheap on every request. The stored hash is compared in constant time.

**Keys live in pricing-service, and harbor-api manages them for the user.** pricing-service owns the agent boundary, so it owns the credentials for it: the `agent_api_key` table and the check on each request are both there, and the check needs no call to another service. harbor-api owns accounts and sign-in, so the account page talks to harbor-api. harbor-api confirms who the user is and relays create, list and revoke to pricing-service over the existing internal service-token channel, passing the owner's identity. A user can only ever list or revoke keys recorded under their own identity.

The alternative was to store keys in harbor-api next to the accounts. Then pricing-service would have to call harbor-api to check a key. Today harbor-api calls pricing-service and never the other way round, and that one-way dependency is worth keeping.

**A key carries scopes.** `pricing:read` allows the pricing tools. `staff:read` is reserved for staff tools and can only be put on a key by an account with the admin role; harbor-api decides that from the user's token, not from what the request asks for. The gateway refuses a key that lacks the scope the endpoint needs.

**A key can expire and can be revoked.** Expiry is optional and set at creation. Revoking takes effect on the next request: every MCP message carries the key and is checked, so an agent holding a revoked key stops working even if its event stream is still open.

**Each key has its own rate limit.** The limit is per key, with a default from configuration and an optional value stored on the key.

**What happens to a key is recorded.** `agent_api_key_event` keeps a row when a key is created, revoked, refused for being revoked or expired, refused for a missing scope, or rate limited, and when a session is opened with it. The row names the key by id. The key itself is never written to a table, a log line or a trace span. A request with an unknown key is counted and logged without any part of what was sent, since that text is the caller's.

**The key is accepted in either standard header.** `X-API-Key: <key>` or `Authorization: Bearer <key>`.

**The gateway is on by default.** It used to be off locally so the tools could be tried with no key. Now that a key takes a few clicks to create, the default is on everywhere.

---

## Consequences

- Finding 14 of the security review (static, shared keys with no expiry or rotation) is closed.
- `HARBOR_MCP_API_KEYS` is gone. A deployment creates its first key from the account page.
- Rotation is create a new key, switch the agent to it, revoke the old one. No restart.
- A tool can now ask who the caller is and what scopes the key has. The saved-quotes tool and the staff tools depend on that.
- A key limit per account (five active keys) keeps the table and the rate-limit map bounded.
- The rate-limit buckets are still held in memory per instance, as ADR-0053 notes.
- Individual tool calls are not in the audit table. They are recorded as trace spans when tracing reaches the MCP tools.
- A leaked key works until it is revoked or expires. The prefix in the list and the last-used time are there so an owner can spot one.

**Not done here:** OAuth 2.1 for the MCP endpoints, as the MCP specification describes (protected resource metadata, an authorization server, scoped tokens). It is the right next step if this server is ever offered to people outside a demo, because it removes the long-lived secret from the user's hands. The scopes defined here map directly onto OAuth scopes.
