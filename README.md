# Harbor Loan Quotes

[![CI](https://github.com/JayCodesX/harbor-loan-quote/actions/workflows/ci.yml/badge.svg)](https://github.com/JayCodesX/harbor-loan-quote/actions/workflows/ci.yml)

Mortgage quote and lead-generation platform: a borrower-facing React app, a separate admin app, an Nginx edge, and three Spring Boot services. A borrower gets a rate estimate, signs up, refines it with their own details and becomes a lead. The estimate is not one number: it is one priced option for each loan product the borrower qualifies for, each from the investor that buys that loan, with plain pros and cons and one suggested option. An admin console shows the funnel and manages investors, products and rate sheets.

## Screenshots

Captured from the local stack on 2026-12-31.

| Borrower: quick quote | Borrower: loan options |
|---|---|
| ![Borrower home page with the quick quote form](./docs/screenshots/borrower-home.png) | ![Quote result with one option per investor side by side, each with pros and cons, and one marked suggested](./docs/screenshots/borrower-quote.png) |

| Admin: investors | Admin: product terms and version history |
|---|---|
| ![Admin investors screen listing the seven example investors with their types](./docs/screenshots/admin-investors.png) | ![Terms panel for one product with its version history, including a field the first version predates](./docs/screenshots/admin-product-versions.png) |

| Admin: pricing products and rate sheets | Admin: lender directory |
|---|---|
| ![Admin pricing screen listing products by investor](./docs/screenshots/admin-pricing.png) | ![Admin lender directory for a county](./docs/screenshots/admin-lenders.png) |

The investors, rates and terms in these screenshots are the example data described under [How A Quote Is Priced](#how-a-quote-is-priced). The names are for illustration only and every number is invented.

**API keys for AI agents.** A signed-in user creates a key for each agent, sees it once, and can revoke it. The list shows only each key's prefix.

![API keys screen listing one active and one revoked key by prefix](./docs/screenshots/api-keys.png)

**AI-agent tools (MCP), experimental.** A real session through the edge: a request with no API key is refused, a keyed agent discovers the three tools and gets a quote with one option per investor, and an invalid request comes back as a tool error that names every problem. [Connect an AI client](./docs/connect-an-ai-client.md) has the steps for Claude Code and Claude Desktop.

![MCP session: key check, tool discovery, a rate quote with its options, and a rejected invalid request](./docs/screenshots/mcp-session.png)

## Highlights

### Core (runs by default, covered by tests)
- **Three-service backend:** harbor-api owns loan quotes, auth, borrowers, leads, and admin in-process; pricing-service runs the pricing engine; notification-service delivers SSE updates. Each service owns its own schema, with no cross-service table access. The move from six services to three is written up in the [ADRs](./docs/adr).
- **RabbitMQ async messaging:** harbor-api and pricing-service publish to topic exchanges; notification-service consumes and pushes SSE. Built on a broker-agnostic transport abstraction ([ADR-0007](./docs/adr/phase-1-foundation/0007-messaging-transport-abstraction.md), [ADR-0050](./docs/adr/phase-2-pricing-engine/0050-message-broker-selection.md)).
- **Security:** self-issued JWTs for users, role checks for admin endpoints, and service-to-service JWTs validated on issuer, audience, scope and type. A quote is readable only by the session or user that owns it.
- **Tested:** JUnit unit tests and Testcontainers integration tests (real MySQL and Redpanda) across the three services, frontend unit tests, and a Playwright end-to-end suite. GitHub Actions runs the JUnit and frontend suites on every push and pull request.
- **Multi-investor pricing:** a quote returns one option per loan product the borrower qualifies for. Each option is priced from its own investor's active rate sheet, and records the rate sheet, terms version and markup version that produced it ([ADR-0057](./docs/adr/phase-2-pricing-engine/0057-multi-investor-quote-options.md), [ADR-0058](./docs/adr/phase-2-pricing-engine/0058-versioned-product-terms-and-markup.md)). See [How A Quote Is Priced](#how-a-quote-is-priced).
- **Decision-driven:** 59 [ADRs](./docs/adr) capture the design reasoning behind the system.

### Experimental (off by default, see [Status](#status-and-known-limits))
- **AI-agent tools (MCP):** pricing-service exposes its engine to LLM agents as typed **Model Context Protocol** tools via Spring AI ([ADR-0051](./docs/adr/phase-4-ai-integration/0051-expose-pricing-via-mcp.md)), behind API-key auth and per-key rate limiting ([ADR-0053](./docs/adr/phase-4-ai-integration/0053-secure-and-rate-limit-the-mcp-boundary.md)), over Streamable HTTP at `/mcp` on the edge ([ADR-0060](./docs/adr/phase-4-ai-integration/0060-streamable-http-through-the-edge.md)). A [client demo](./mcp-client-demo) drives it with any OpenAI-compatible model ([ADR-0054](./docs/adr/phase-4-ai-integration/0054-mcp-client-agent-demo.md)).
- **Event streaming (Kafka / Redpanda):** rate-sheet activations fan out to two independent consumer groups (audit and SSE push), alongside RabbitMQ for work queues ([ADR-0052](./docs/adr/phase-2-pricing-engine/0052-kafka-rate-change-event-stream.md)).
- **Tracing:** pricing-service and notification-service export OpenTelemetry traces to a local Grafana stack ([ADR-0030](./docs/adr/phase-3-scale-and-operations/0030-observability-strategy.md)).
- **OIDC sign-in (Keycloak)** and a **cloud deploy kit** for Oracle Cloud behind a Cloudflare Tunnel ([ADR-0055](./docs/adr/phase-3-scale-and-operations/0055-oracle-cloud-cloudflare-tunnel-deployment.md)).

## Status And Known Limits

Checked end to end on 2026-12-31 against a fresh clone.

**Works by default:** public quotes with duplicate-request detection, sign-up and login, role checks, signed-in quote refinement and lead capture, live quote updates and rate-sheet alerts over RabbitMQ, calculators, the lender and agent directory, and the admin console.

**Pricing, as it works now:**
- A quote returns one priced option per loan product the borrower qualifies for, with pros, cons and one suggested option. Products the borrower does not qualify for are listed with the reason.
- Each option is priced from the par row of its own investor's active rate sheet. Publishing a sheet for one investor changes that investor's options and no others.
- If an investor has no usable sheet, that option is priced from the product's base rate and says so.
- On a refined quote, each investor's loan-level price adjustments ([ADR-0020](./docs/adr/phase-2-pricing-engine/0020-llpa-modeling-approach.md)) are evaluated and added to that option's cash to close.
- Product terms and investor markup are versioned by effective time. A new version changes eligibility or cost from its effective time onward, and a quote priced earlier still names the version it was priced under.

**Works when switched on:**
- **MCP:** the three tools, the API-key check and the per-key rate limit, over Streamable HTTP. The edge serves it at `/mcp` (`http://localhost:8088/mcp` on your machine) and routes nothing else of pricing-service, which still publishes no port. Claude Code connects to that URL, and Claude Desktop reaches it through a small local bridge: see [Connect an AI client](./docs/connect-an-ai-client.md), which also says what was proven and how. A client that connects from the internet, such as a claude.ai custom connector, needs a deployed stack. The Cloudflare Tunnel example (`cloudflared/config.example.yml`) routes the single path `/mcp` to the edge for that. That deployed path was not exercised from claude.ai.
- **Kafka stream:** topic, both consumer groups, audit rows and browser alerts (`APP_KAFKA_ENABLED=true`).
- **Tracing:** traces from pricing-service and notification-service, including one that follows a rate-sheet activation through Kafka into the consumers. harbor-api is not instrumented yet, so no trace covers a borrower request from the edge.

**Not working or not connected yet:**
- **Pricing is simplified in known ways.** Options are compared within the program and term the borrower asked for, not across programs, because mortgage insurance is not modelled. Markup and price adjustments are added to cash to close with the rate held at par; the engine does not move along the rate ladder. APR is the rate plus a fixed spread and does not reflect points. On a refined quote the credit score is counted by both the generic rate rule and the investor's price adjustments. Debt-to-income is monthly debts over monthly income, without the new payment. There are no rate locks.
- **Loan-level price adjustments have no admin screen** and are not versioned the way product terms are. They come from seed data.
- **Keycloak sign-in** does not work as documented below. The realm name and users in this README do not match the imported realm file.
- **Dead-letter handling** is not wired. `DeadLetterQueuePublisher` exists but nothing calls it, and the `dlq-*.sh` scripts target the optional SQS profile only.
- **The web apps call four endpoints that do not exist yet:** `/auth/refresh`, `/auth/logout`, `/legal/policies` and `/admin/reports/export`.
- **The admin dashboard's "Operational highlights"** panel is placeholder text.
- **The cloud deploy kit and the SQS profile** are not covered by automated checks.
- **Not hardened for production.** There is no account lockout after failed sign-ins, passwords only need 8 characters, every service connects to MySQL as root, the containers run as root, and consent records and funnel metrics accept requests with no sign-in.

## Tech Stack
**Backend:** Java 17/21, Spring Boot, Spring AI (MCP), MyBatis · **Data:** MySQL, Redis · **Messaging:** RabbitMQ (work queues), with Kafka/Redpanda (event stream) as an option, via a broker-agnostic transport · **Observability:** OpenTelemetry, Grafana (Tempo/Loki/Prometheus) · **AI:** Model Context Protocol, any OpenAI-compatible LLM (Ollama, OpenAI, …) · **Auth:** JWT, API keys, OIDC/Keycloak (experimental) · **Frontend:** React, Vite · **Infra:** Docker Compose, Nginx, Cloudflare Tunnel, Oracle Cloud, Jenkins CI

> Note: this is a personal portfolio project demonstrating backend and distributed-systems **architecture and design reasoning**. After a one-time setup (local TLS certificates and a `.env` file, see [Local Run Modes](#local-run-modes)), the full stack runs with `docker compose up -d --build`. All credentials in the repo are clearly-labeled local-development placeholders.

Additional docs:
- [Architecture overview](./docs/architecture.md)
- [Operations runbook](./docs/ops-runbook.md)
- [Oracle Cloud deploy runbook](./docs/deploy/oracle-cloud-runbook.md)
- [MCP agent client demo](./mcp-client-demo)

## Runtime Overview
- `web`: borrower-facing React + Vite app served by Nginx
- `admin-web`: admin React + Vite app served by Nginx at `/admin/`
- `edge`: public Nginx reverse proxy on `8088` and `8443`
- `api` (harbor-api): public quote orchestration, calculators, metrics aggregation, notification publishing; also owns auth, borrowers, leads, and admin endpoints in-process
- `pricing-service`: synchronous HTTP pricing engine with a persisted pricing catalog; **exposes MCP tools for AI agents**; publishes rate-sheet activations to RabbitMQ and the Kafka event stream
- `notification-service`: quote snapshot delivery and SSE notifications; consumes rate-change events from RabbitMQ or Kafka
- `rabbitmq`: work-queue broker; management UI at `http://localhost:15672` (guest/guest)
- `redpanda`: Kafka-API event stream for rate-change fan-out (audit + SSE consumers)
- `otel-lgtm`: Grafana observability stack (Tempo/Loki/Prometheus, OTLP); Grafana UI at `http://localhost:3000`
- `mysql`: relational persistence
- `redis`: session state, dedupe state, cache support, metrics counters, notification snapshots
- `cloudflared` *(prod only)*: outbound Cloudflare Tunnel for the cloud deploy
- `localstack` *(optional, `integration` profile)*: local SQS emulation for the Phase-3 adapter path

## Architecture
```mermaid
flowchart LR
    B["Borrower App (web)"] --> E["Nginx Edge"]
    A["Admin App (admin-web)"] --> E
    AGENT["AI Agent (LLM)"] -->|"MCP: tools/list, tools/call\n(API key + rate limit)"| PRICING
    E --> API["harbor-api"]
    E --> NOTIFY["notification-service"]
    API --> REDIS["Redis"]
    API --> MYSQL["mortgage_quote_workflow"]
    API -->|"sync HTTP"| PRICING["pricing-service\n(+ MCP tools)"]
    API -->|"QUOTE_NOTIFICATION_SNAPSHOT"| MQ["RabbitMQ"]
    PRICING --> MYSQLP["mortgage_pricing"]
    PRICING --> REDIS
    PRICING -->|"RATE_SHEET_ACTIVATED"| MQ
    PRICING -->|"pricing.rate-sheet.activated"| KAFKA["Kafka / Redpanda"]
    KAFKA -->|"group: rate-change-audit"| PRICING
    KAFKA -->|"group: rate-change-sse"| NOTIFY
    MQ -->|"work queues"| NOTIFY
    NOTIFY --> REDIS
    NOTIFY --> E
    API -.->|OTLP| OTEL["Grafana / OTel"]
    PRICING -.->|OTLP| OTEL
    NOTIFY -.->|OTLP| OTEL
```

## What The System Does

1. Anonymous user requests a public mortgage quote.
2. `harbor-api` deduplicates repeated requests per session and persists quote state.
3. `harbor-api` calls `pricing-service` synchronously over HTTP. `pricing-service` finds every active product for the requested program and term, checks the borrower against each product's terms, prices each qualifying product from its own investor's rate sheet, and returns the options with one suggested.
4. `harbor-api` stores every option with the ids of the rate sheet, terms version and markup version that priced it, and fills the quote's top-level rate, payment and cash to close from the suggested option.
5. If an authenticated user refines the quote, `harbor-api` captures the lead in-process and records which option it was captured on: the one the borrower chose, or the suggested one.
6. `harbor-api` publishes a quote notification snapshot to the `quote.notification.events` RabbitMQ exchange (routing key `QUOTE_NOTIFICATION_SNAPSHOT`).
7. `notification-service` consumes from queue `quote.notification.snapshot`, stores the snapshot in Redis, and pushes an SSE update to the frontend.
8. When a rate sheet is activated, `pricing-service` publishes `RATE_SHEET_ACTIVATED` to RabbitMQ (the default notification flow). With `APP_KAFKA_ENABLED=true` it also publishes to the `pricing.rate-sheet.activated` **Kafka** topic, which fans out to independent consumer groups: `rate-change-audit` (durable, replayable audit log) and `rate-change-sse` (SSE broadcast). Cache eviction stays in-process at the write site.
9. `admin-web` reads aggregated metrics through `harbor-api`.
10. With MCP switched on, **AI agents** call `pricing-service` directly over MCP: they discover the typed tools (`getRateQuote`, `listLoanPrograms`, `getLoanProgramDetails`), call them through the API-key + rate-limited gateway, and get real quotes from the same engine, with no reimplementation and no made-up numbers.

## How A Quote Is Priced

**What an investor is.** An investor is whoever buys the loan from the lender that originated it. That includes Fannie Mae and Freddie Mac, and Ginnie Mae for FHA and VA loans. It also includes other lenders and large institutions that buy loans and then resell them to the agencies, build their own mortgage-backed securities, or keep the loans.

Example data. Investor names are for illustration only. All rates, prices and eligibility rules are invented and are not these companies' actual terms.

Harbor ships with seven example investors of five types:

| Investor | Type | Example products |
|---|---|---|
| Fannie Mae, Freddie Mac | Agency | Conventional 30 and 15 |
| Ginnie Mae | Government | FHA 30, VA 30 |
| Wells Fargo | Aggregator (resells to the agencies) | Conventional 30 and 15, FHA 30 |
| BB&T | Aggregator | Conventional 30, VA 30 |
| JPM | Institutional (creates its own securities) | Jumbo 30, Conventional 30 |
| Regional Bank | Portfolio (keeps its loans) | Jumbo 30 |

**Products and options.** A product is one investor buying one program at one term, so Fannie Mae Conventional 30 and Freddie Mac Conventional 30 are two products with their own eligibility rules. A quote returns one option for each product the borrower qualifies for. Rate sheets do not compete with each other: an option's rate comes from the par row of its own investor's active rate sheet, and never from another investor's sheet. Each option lists its pros and cons, built by fixed rules from its own figures, and the option with the lowest monthly payment is suggested (a tie goes to the lower cash to close).

**Markup.** An investor can add a markup to a product, in points on top of its own rate sheet price. It is a fixed rule for the product, applied the same way to every borrower, and it shows as its own line on the option.

**Versions.** A product's eligibility terms are never edited in place. Saving changed terms writes a new version with the time it takes effect, which can be in the future, and closes the version before it. Markup has its own version history, separate from the terms. Fields get added over time, so each terms version records which set of fields it was written with, and an older version is read with a documented default for any field added after it (for example, a version written before "maximum debt-to-income" existed is read as having no limit). Every quote option records the terms version, the markup version and the rate sheet that priced it, so a past quote can be explained exactly.

**Times.** Effective times are stored in UTC. The admin console takes them in your local time zone and converts them.

**Sample rate sheets.** [`scripts/rate-sheets/`](./scripts/rate-sheets) has one made-up sheet per example investor, each listing only the products that investor buys. Upload one on the admin Pricing screen to see that investor's options change. A fresh stack starts with a starter sheet per investor, so quotes price from rate sheets straight away. Starter sheets expire after 180 days. After that an option is priced from its product's base rate, and says so, until a sheet is published for its investor.

## Service Boundaries

### `api` (harbor-api)
Owns:
- public quote creation and retrieval
- quote refinement orchestration
- quote read model in `mortgage_quote_workflow`
- monthly payment and amortization calculators
- session-aware deduplication
- quote metrics and admin summary aggregation
- notification snapshot publishing
- service-to-service JWT issuance for workers and internal clients
- user registration, login, and access token issuance (auth)
- borrower creation, retrieval, existence checks, and borrower metrics
- lead creation from completed refined quotes and lead metrics

### `pricing-service`
Owns:
- synchronous quote pricing (called by harbor-api over HTTP per ADR-0003)
- pricing catalog persistence in `mortgage_pricing`
- investors, pricing products (investor + program + term), versioned product terms and markup, rate sheets, loan-level price adjustments and adjustment rules
- choosing the products a borrower qualifies for, pricing each from its own investor's rate sheet, and building the pros, cons and suggestion
- Redis pricing cache
- pricing metrics
- rate-sheet-activated event publishing to RabbitMQ **and Kafka**
- the **`rate-change-audit`** Kafka consumer (durable rate-change audit log)
- the **MCP server**: `@Tool`-annotated adapters over the pricing engine, an API-key + Bucket4j rate-limit gateway on `/mcp`

### `notification-service`
Owns:
- quote notification event consumption from RabbitMQ
- rate-sheet-activated consumption from RabbitMQ **or the `rate-change-sse` Kafka group** (config-selectable)
- latest quote snapshot cache in Redis
- quote snapshot fetch endpoint
- quote SSE endpoint used by the frontend

## Database Ownership
- `api` (harbor-api) → `mortgage_quote_workflow` (auth, borrower, lead, and quote tables all in one schema owned by harbor-api)
- `pricing-service` → `mortgage_pricing`
- `notification-service` → Redis only

Each service owns its own database schema, with no cross-service table access.

## Messaging Topology

> **Two brokers, each for its pattern** ([ADR-0050](./docs/adr/phase-2-pricing-engine/0050-message-broker-selection.md), [ADR-0052](./docs/adr/phase-2-pricing-engine/0052-kafka-rate-change-event-stream.md)): **RabbitMQ** for point-to-point work queues (via the broker-agnostic transport, [ADR-0007](./docs/adr/phase-1-foundation/0007-messaging-transport-abstraction.md)); **Kafka/Redpanda** for the rate-change *event stream* that needs multiple independent consumers with retention and replay. SQS/LocalStack is the optional Phase-3 adapter path (`integration` profile). Lead processing is in-process (ADR-0003), so there are no lead queues.

### Flow A: Quote notification (harbor-api → notification-service, RabbitMQ)

| Component | Name |
|---|---|
| Exchange | `quote.notification.events` (topic) |
| Routing key | `QUOTE_NOTIFICATION_SNAPSHOT` |
| Queue | `quote.notification.snapshot` |

### Flow B: Rate-sheet activation (pricing-service → RabbitMQ, existing)

| Component | Name |
|---|---|
| Exchange | `rate-sheet.events` (topic) |
| Routing key | `RATE_SHEET_ACTIVATED` |
| Queue | `rate-sheet.activated` |

### Flow C: Rate-change event stream (pricing-service → Kafka, [ADR-0052](./docs/adr/phase-2-pricing-engine/0052-kafka-rate-change-event-stream.md))

| Component | Name |
|---|---|
| Topic | `pricing.rate-sheet.activated` (keyed by `investorId`) |
| Consumer group | `rate-change-audit` (pricing-service) → durable `rate_change_audit` table, reads from earliest (replay) |
| Consumer group | `rate-change-sse` (notification-service) → SSE broadcast, reads from latest |

Audit consumers are idempotent (unique `rate_sheet_id`), so at-least-once redelivery and offset replay are safe. Cache invalidation is deliberately **not** a Kafka consumer: it stays synchronous at the write site because the cache is shared Redis.

### Message contract hardening
All asynchronous message payloads carry:
- `schemaVersion`
- `messageId`

Consumers:
- reject unsupported schema versions
- dedupe deliveries on `messageId`

Poison messages are not routed to a dead-letter queue yet (see [Status](#status-and-known-limits)).

### SQS / LocalStack (Phase-3 path)
The SQS adapter and LocalStack container exist behind the `integration` profile. The queues provisioned by `localstack/init/01-create-queues.sh` are the Phase-3 targets. Use the `dlq-*.sh` scripts against that path only.

## AI Agent Integration (MCP)

`pricing-service` exposes its pricing engine to AI agents over the **Model Context Protocol** using Spring AI ([ADR-0051](./docs/adr/phase-4-ai-integration/0051-expose-pricing-via-mcp.md)). Business capabilities are thin `@Tool` adapters over the existing `QuotePricingService`, so the agent contract is decoupled from internals; no pricing logic is reimplemented.

- **Tools:** `getRateQuote`, `listLoanPrograms`, `getLoanProgramDetails`
- **Transport:** Streamable HTTP, the current MCP transport, on one endpoint: `POST /mcp` for every message, `GET /mcp` for an optional listening stream, `DELETE /mcp` to end the session ([ADR-0060](./docs/adr/phase-4-ai-integration/0060-streamable-http-through-the-edge.md)). The older SSE transport (`/sse`, `/mcp/message`) is no longer served
- **Security ([ADR-0053](./docs/adr/phase-4-ai-integration/0053-secure-and-rate-limit-the-mcp-boundary.md), [ADR-0059](./docs/adr/phase-4-ai-integration/0059-user-api-keys-for-the-agent-boundary.md)):** a scoped filter on `/mcp` checks every request for an account holder's API key, then its scope, then a per-key Bucket4j rate limit, before the pricing engine is reached
- **API keys:** a signed-in user creates, lists and revokes their own keys under "API keys" in the borrower app. A key is shown once and stored as a SHA-256 hash. It carries scopes, an optional expiry and its own rate limit, and is accepted as `X-API-Key` or as `Authorization: Bearer`. Revoking works on the agent's next message. There is no shared key and no key in configuration. Created, revoked, refused and rate-limited events are recorded by key id
- **Results:** `getRateQuote` returns the same options the web app shows: one per product the scenario qualifies for, each with its investor, rate, payment, cash to close, markup, pros and cons, plus the suggested option and its reason. Products that were not offered come back with the reason. `listLoanPrograms` returns one entry per investor and term.
- **Input checks:** `getRateQuote` applies the same rules as the public quote API (positive price, down payment below the price, 5-digit ZIP, term of 1 to 40 years) and also requires an active loan program offered at the requested term. A bad call returns a tool error that lists every problem, so an agent never receives a quote for an invalid request.
- **Agent guidance:** when a session opens, the server tells the agent to take every rate, limit and eligibility answer from `getRateQuote` and never from general knowledge. The two catalog tools say they carry no eligibility limits. This matters: run with a real model, an earlier version answered a jumbo question from memory with a loan limit that is not this catalog's.
- **Agent and web agree:** an integration test prices seven scenarios through the web path and through a real MCP session and requires every figure, id, pro, con and refusal reason to match.
- **Config:** `HARBOR_MCP_ENABLED` (on unless set to `false`), `HARBOR_MCP_RPM` (default per-key limit)
- **Reach:** the nginx edge routes one path to pricing-service, `/mcp`, behind its own rate limit. Nothing else of pricing-service is routed (`/internal/**`, `/actuator/**`), and it publishes no port. Locally the edge answers `/mcp` on plain HTTP as well (`http://localhost:8088/mcp`), because MCP clients refuse the self-signed local certificate. The deployed configs serve it over HTTPS only.
- **Connecting a client:** [Connect an AI client](./docs/connect-an-ai-client.md) covers Claude Code (URL and header), Claude Desktop (through [`harbor_stdio_bridge.py`](./mcp-client-demo/harbor_stdio_bridge.py), for clients that can only start a local program) and custom connectors (deployed stack only).
- **Shutdown:** agents' sessions are closed before the web server waits for open requests, so a stop or deploy does not sit out the shutdown timeout while an agent is connected.

A **provider-agnostic client demo** ([`mcp-client-demo/`](./mcp-client-demo), [ADR-0054](./docs/adr/phase-4-ai-integration/0054-mcp-client-agent-demo.md)) lets any OpenAI-compatible model (Ollama, OpenAI, Groq, …) discover the tools and call them to answer a natural-language mortgage question:

```bash
cd mcp-client-demo && cp .env.example .env   # set MCP_API_KEY + LLM_* vars
python3 harbor_agent_demo.py "What rate could I get on a $500k home, $100k down, conventional 30-yr in 89101?"
```

## Observability

Distributed tracing via **OpenTelemetry → Grafana** ([ADR-0030](./docs/adr/phase-3-scale-and-operations/0030-observability-strategy.md)). pricing-service and notification-service emit vendor-neutral OTLP to a single `grafana/otel-lgtm` container (Tempo/Loki/Prometheus). Kafka trace context propagates over message headers, so with Kafka on, a rate-sheet activation is **one trace** from HTTP → JDBC → Kafka → the audit and SSE consumers across both services. harbor-api is not instrumented yet. Grafana UI at `http://localhost:3000`.

- **Config:** `OTLP_TRACING_ENDPOINT` (set to the `otel-lgtm` container in `docker-compose.yml`), `MANAGEMENT_TRACING_SAMPLING` (1.0 dev, lower in prod)

## Deployment

The full stack deploys to one **Oracle Cloud Always-Free ARM** instance behind an outbound **Cloudflare Tunnel**, with no inbound ports and TLS at Cloudflare ([ADR-0055](./docs/adr/phase-3-scale-and-operations/0055-oracle-cloud-cloudflare-tunnel-deployment.md)). A `docker-compose.prod.yml` override adds the tunnel + prod config; secrets come from `.env.prod`.

```bash
docker compose --env-file .env.prod -f docker-compose.yml -f docker-compose.prod.yml up -d --build \
  mysql redis rabbitmq redpanda otel-lgtm \
  pricing-service notification-service api web admin-web edge-tunnel cloudflared
```

See the [Oracle Cloud deploy runbook](./docs/deploy/oracle-cloud-runbook.md) for the step-by-step.

## Security Model

### User authentication
Two modes are supported for protected user-facing endpoints in `api`:
- `internal`: built-in auth (in harbor-api) issues HMAC-signed JWTs
- `oidc`: local Keycloak issues OIDC access tokens validated from a configured JWK set URI

Required OIDC settings:
- `APP_USER_TOKEN_PROVIDER=oidc`
- `APP_USER_TOKEN_ISSUER=http://keycloak:8080/realms/mortgage-loan-api`
- `APP_USER_TOKEN_AUDIENCE=mortgage-loan-api-web`
- `APP_USER_TOKEN_JWK_SET_URI=http://keycloak:8080/realms/mortgage-loan-api/protocol/openid-connect/certs`

### Who can reach what
- **A quote** can be read, and refined into a lead, only by its owner: the account it is attached to, or the browser session that created it while it has no account yet. Refining never moves a quote to another session or account. Anyone else gets the same answer as for a quote that does not exist.
- **Borrower records and saved loans** are staff data. Every `/borrowers` endpoint and `POST /loans`, `GET /loans/{id}` and `GET /loans/{id}/amortization` need an admin token. The two calculators stay public.
- **Admin endpoints** need the admin role.
- **API keys** belong to the account that created them. A signed-in user can list and revoke only their own, and the account is taken from their token, never from the request. Only an admin account can put the staff scope on a key.
- **The MCP tools** need one of those keys with the `pricing:read` scope on every request.

### Seeded accounts
The admin and user accounts used for local development are created only when `APP_SEED_ENABLED=true`, and `docker-compose.prod.yml` sets it to `false`. They have no built-in password. Earlier versions created them with one fixed password that is in this repository's history; on every start the api now checks for that password on those two accounts and, if it finds it, replaces it with a random one so it cannot be used.

### Service-to-service authentication
Internal services use service JWTs with issuer, audience, scope, and type validation.

Examples:
- `harbor-api` → `pricing-service` via job token (sync HTTP)
- `harbor-api` → `notification-service` via job token (RabbitMQ message header)

## Session Tracking And Deduplication
The borrower-facing frontend generates and persists a session ID and sends it on quote requests with `X-Session-Id`.

`api` uses Redis to:
- track active sessions
- detect in-flight duplicate quote requests
- return the existing `quoteId` when a duplicate request is already `QUEUED` or `PROCESSING`
- maintain fast quote status snapshots for the async flow

## Metrics And Admin Surface

### Borrower-facing app
The public app is borrower-first and intentionally hides internal platform views.
It focuses on:
- guided public quote request
- borrower quote refinement after sign-in
- my quotes history
- API keys for connecting an AI agent
- public calculators
- lender and agent match directory

### Admin app
The separate admin app at `/admin/` displays:
- borrower totals and credit-score distribution
- quote funnel and quote outcomes
- pricing product distribution
- lead status distribution
- system snapshot metrics
- lender and agent directory management

It also manages the pricing catalog:
- investors: add one, or change its name, type or active flag
- products: create one for an investor, program and term with its eligibility terms
- terms and markup: saving a change creates a new version with an effective time, and each product shows its version history
- rate sheets: publish a sheet for an investor chosen from the list; rows for products that investor does not buy are rejected

### Admin summary endpoint
- `GET /api/metrics/admin/summary`

Admin access requires an `ADMIN` role token.

This endpoint aggregates:
- quote metrics from `harbor-api`
- borrower metrics from `harbor-api`
- pricing catalog metrics from `pricing-service`
- lead metrics from `harbor-api`

## Local Run Modes

### First-time setup
A fresh clone needs two things that are deliberately not committed:

```bash
./scripts/generate-local-certs.sh   # self-signed TLS certificate for the local Nginx edge
cp .env.example .env                # then fill it in, following the comments at the top of the file
```

`.env` needs five random secrets and one RSA key pair; `.env.example` has the exact `openssl` commands. Without them pricing-service and notification-service stop at startup.

`.env` also decides whether the stack seeds demo data and two local accounts. Seeding is off unless `APP_SEED_ENABLED=true`, and the accounts have no built-in password: set `APP_SEED_ADMIN_PASSWORD` and `APP_SEED_USER_PASSWORD` to passwords of your own. If you leave one empty, a random password is generated and printed once in the api log when the account is created.

### Default stack (full 3-service RabbitMQ stack)
```bash
docker compose up -d --build
```

Brings up: `rabbitmq`, `mysql`, `redis`, `api`, `pricing-service`, `notification-service`, `admin-web`, `web`, `edge`.

To watch a message flow end to end, open the RabbitMQ management UI at **http://localhost:15672** (guest/guest) and observe queues `quote.notification.snapshot` and `rate-sheet.activated`.

### Optional LocalStack/SQS profile (Phase-3 path)
```bash
docker compose --env-file .env.integration --profile integration up -d --build
# or:
make up
```

Stop the stack:

```bash
docker compose --env-file .env.integration --profile integration down
# or:
make down
```

The [`.env.integration`](./.env.integration) file switches the transport to SQS so `api` publishes pricing jobs to LocalStack queues for demos and CI.

### Optional OIDC profile with Keycloak
> **Status:** not working as documented. The settings below name a realm (`mortgage-loan-api`) and users that are not in `keycloak/realm-import`, which imports a realm called `harbor-loan-quote`. Use the default built-in auth until this is reconciled.

```bash
APP_USER_TOKEN_PROVIDER=oidc \
APP_USER_TOKEN_ISSUER=http://keycloak:8080/realms/mortgage-loan-api \
APP_USER_TOKEN_AUDIENCE=mortgage-loan-api-web \
APP_USER_TOKEN_JWK_SET_URI=http://keycloak:8080/realms/mortgage-loan-api/protocol/openid-connect/certs \
docker compose --profile oidc up -d --build keycloak mysql redis rabbitmq api pricing-service notification-service web admin-web edge
```

Local Keycloak URLs:
- issuer: `http://localhost:18080/realms/mortgage-loan-api`
- admin console: `http://localhost:18080/admin`

Imported demo credentials:
- Keycloak console: `admin` / `admin`
- admin user: `admin@example.com` / `StrongPass123!`
- test user: `testuser` / `StrongPass123!`

### Stop everything
```bash
docker compose down
```

### Local URLs
- borrower app: `http://localhost:8088`
- borrower app (TLS): `https://localhost:8443`
- admin app (TLS): `https://localhost:8443/admin/`
- health: `https://localhost:8443/actuator/health`
- RabbitMQ management UI: `http://localhost:15672` (guest/guest)

The local certificate is self-signed, so the browser will warn the first time.

With seeding on, sign in to the admin app as `admin@jaycodesx.dev` and to the borrower app as `jay@jaycodesx.dev`, each with the password you set in `.env`.

## Testing

### Backend tests
```bash
mvn -Dmaven.repo.local=.m2 test
cd pricing-service && mvn test
cd notification-service && mvn test
```

### Frontend unit tests
```bash
cd web && npm run test:ci
cd admin-web && npm run test:ci
```

### Browser end-to-end tests
The Playwright suite lives in [e2e](./e2e).

Install once:
```bash
cd e2e
npm install
npx playwright install chromium
```

To run in an installed Chrome instead of the downloaded Chromium, set `E2E_BROWSER_CHANNEL=chrome`.

The suite changes pricing data as it runs: it publishes a Freddie Mac rate sheet and saves two terms versions for one BB&T product, then checks the borrower quote reflects each change. It restores the terms it changed, and the versions it wrote stay in the history.

The admin tests sign in as the seeded local admin. Its password is not in the repository, so set `E2E_ADMIN_PASSWORD` to the value you gave `APP_SEED_ADMIN_PASSWORD`. Set `E2E_ADMIN_EMAIL` and `E2E_BASE_URL` as well to point the suite at another environment.

The API key tests register new accounts as they run. One of them opens an MCP session through the edge with a key made in the browser, lists the tools, and checks that revoking the key shuts that session out. Another checks that no other path of pricing-service is behind the edge.

Run against the full integration stack:
```bash
docker compose --env-file .env.integration --profile integration up -d --build
cd e2e
npm run test
cd ..
docker compose --env-file .env.integration --profile integration down
```

### Local smoke check
Use the checked-in smoke runner after the stack is up:

```bash
./scripts/local-smoke.sh
```

Or:
```bash
make smoke
```

What it verifies:
- borrower quote flow
- borrower auth redirect before personalization
- admin login
- admin workspace access

### Make targets
```bash
make up
make smoke
make e2e
make down
```

Covered flows:
- borrower public quote request
- borrower auth redirect before personalization
- direct admin login
- admin workspace access

## CI
**GitHub Actions** ([`.github/workflows/ci.yml`](./.github/workflows/ci.yml)) runs on every push to `main` and on every pull request, and can also be started by hand. It runs:
- JUnit suites for all three Java services (harbor-api, pricing-service, notification-service)
- frontend unit tests (`test:ci`) for `web` and `admin-web`
- frontend production builds

The Playwright end-to-end suite needs the whole Docker stack, so it is not part of GitHub Actions. Run it locally with `make e2e`. A [Jenkinsfile](./Jenkinsfile) with an end-to-end stage is included for a Jenkins server.

## Frontend Apps

### Borrower app
Source:
- `web/`

Focus:
- public quote flow, with the loan options side by side
- refined quote flow, with the borrower's chosen option recorded on the lead
- my quotes history
- calculators
- lender and agent match directory
- login/register
- quote status updates through notification SSE or polling fallback

### Admin app
Source:
- `admin-web/`

Focus:
- operational visibility
- borrower, quote, lead, and pricing metrics
- lender and agent directory management
- investors, products, versioned terms and markup, and rate sheet publishing

## Java Namespace
All Java services use:

```text
com.jaycodesx.mortgage
```

The default scaffold namespace was removed.

## Directory Structure

### `api` (harbor-api)
```text
src/main/java/com/jaycodesx/mortgage
├─ MortgageApplication.java
├─ auth
│  ├─ controller
│  ├─ dto
│  ├─ model
│  ├─ repository
│  └─ service
├─ borrower
│  ├─ controller
│  ├─ dto
│  ├─ model
│  ├─ repository
│  └─ service
├─ infrastructure
│  ├─ admin
│  ├─ borrower
│  ├─ config
│  ├─ messaging
│  ├─ metrics
│  └─ security
├─ lead
│  ├─ dto
│  ├─ model
│  └─ repository
├─ pricing
│  └─ service
├─ quote
│  ├─ controller
│  ├─ dto
│  ├─ model
│  ├─ repository
│  └─ service
└─ shared
   ├─ controller
   ├─ dto
   ├─ model
   ├─ repository
   └─ service
```

### `pricing-service`
```text
pricing-service/src/main/java/com/jaycodesx/mortgage
├─ PricingServiceApplication.java
├─ mcp                        # MCP server: @Tool adapters + API-key/rate-limit gateway
│  ├─ MortgagePricingTools.java
│  ├─ McpToolConfig.java
│  ├─ McpGatewayFilter.java
│  └─ McpSecurityProperties.java
├─ infrastructure
│  ├─ config
│  ├─ messaging
│  │  └─ kafka             # rate-change event stream (topic config + properties)
│  ├─ metrics
│  └─ security
├─ pricing
│  ├─ controller           # admin endpoints: investors, products, versions, rate sheets
│  ├─ messaging            # RateChangeEventPublisher + RateChangeAuditListener
│  ├─ model                # Investor, PricingProduct, terms and markup versions, rate sheets
│  ├─ repository
│  ├─ service              # QuotePricingService, ParRateResolver, ProductEligibility, QuoteOptionAdvisor
│  └─ terms                # version rules and the registry of fields added over time
├─ quote
│  ├─ dto
│  ├─ model
│  ├─ repository
│  └─ service
└─ shared
   └─ service
```

### `notification-service`
```text
notification-service/src/main/java/com/jaycodesx/mortgage
├─ NotificationServiceApplication.java
├─ infrastructure
│  ├─ messaging
│  └─ security
├─ lead
│  └─ dto
├─ notification
│  ├─ controller
│  ├─ dto
│  └─ service
```

### `admin-web`
```text
admin-web
├─ src
├─ public
├─ Dockerfile
├─ nginx.conf
└─ package.json
```

### Agent & deploy tooling
```text
mcp-client-demo/          # provider-agnostic MCP agent client (stdlib Python)
├─ harbor_agent_demo.py
├─ .env.example
└─ README.md
cloudflared/              # Cloudflare Tunnel ingress (config.example.yml; real config gitignored)
docker-compose.prod.yml   # prod override: tunnel + MCP/Kafka/tracing env
nginx/default.tunnel.conf # TLS-free routing for the tunnel deploy
.env.prod.example         # production secrets template
```

## Primary API Endpoints

### Public quote and quote lifecycle
- `POST /api/loan-quotes/public`
- `GET /api/loan-quotes/{id}`
- `POST /api/loan-quotes/{id}/refine`
- `GET /api/loan-quotes/{id}/events`

### Free calculators
- `GET /api/loans/mortgage-payment/calculate`
- `GET /api/loans/amortization/calculate`

### Auth
- `POST /api/auth/register`
- `POST /api/auth/login`
- `POST /api/auth/refresh`

### Borrowers
- `POST /api/borrowers`
- `GET /api/borrowers/{id}`

### Notifications
- `GET /api/notifications/quotes/{id}`
- `GET /api/notifications/quotes/{id}/events`

### Borrower quote history
- `GET /api/borrower/quotes`

### API keys (signed-in user, own keys only)
- `GET /api/account/api-keys`
- `POST /api/account/api-keys`
- `DELETE /api/account/api-keys/{id}`

### Directory
- `GET /api/directory/locations`
- `GET /api/directory/agents`
- `GET /api/directory/lenders`

### Admin directory management
- `GET /admin/agents`
- `GET /admin/lenders`

### Admin pricing catalog
- `GET /api/admin/investors`, `POST /api/admin/investors`, `PUT /api/admin/investors/{id}`
- `GET /api/admin/products`, `POST /api/admin/products`, `PUT /api/admin/products/{id}`
- `GET /api/admin/products/{id}/terms-versions`, `POST /api/admin/products/{id}/terms-versions`
- `GET /api/admin/products/{id}/markup-versions`, `POST /api/admin/products/{id}/markup-versions`
- `POST /api/admin/rate-sheets`

### Metrics
- `GET /api/metrics/quotes`
- `GET /api/metrics/admin/summary`
- `POST /api/metrics/quotes/sessions/authenticated`

### MCP (agent-facing, through the edge, requires an account holder's API key)
- `POST /mcp`: every JSON-RPC message (`initialize`, `tools/list`, `tools/call`), answered on the same request
- `GET /mcp`: optional listening stream for a session
- `DELETE /mcp`: end the session

## Build And Test

### Backend tests
```bash
mvn -Dmaven.repo.local=.m2 test
```

Unit tests are pure Mockito; **integration tests use Testcontainers** (real Redpanda + MySQL) to exercise the Kafka producer → topic → audit consumer → DB chain, idempotency against the real unique constraint, and the cross-service SSE consumer's deserialization. On Docker Desktop, the surefire config pins the Docker Engine API version so Testcontainers can discover the daemon.

### Borrower app
```bash
cd ./web
npm install
npm run build
```

### Admin app
```bash
cd ./admin-web
npm install
npm run build
```

## Operations And Replay

The `dlq-*.sh` scripts operate against the LocalStack SQS path (Phase-3 / `integration` profile). For the default RabbitMQ stack, use the management UI at **http://localhost:15672** or service logs to inspect message flow.

Inspect SQS DLQs (LocalStack / Phase-3):
```bash
./scripts/dlq-inspect.sh quote-pricing-results-dlq
./scripts/dlq-inspect.sh quote-notification-events-dlq
```

Replay DLQ messages:
```bash
./scripts/dlq-replay.sh quote-pricing-results-dlq quote-pricing-results
./scripts/dlq-replay.sh quote-notification-events-dlq quote-notification-events
```

For a fuller operator workflow, see:
- [Operations runbook](./docs/ops-runbook.md)
