# ADR 0060: The Agent Endpoint Moves to Streamable HTTP and Is Served Through the Edge

## Status
Accepted

## Date
2027-01-01

## Phase
4: AI Integration

---

## Context

ADR-0051 exposed the pricing engine to agents over the MCP transport of the time: two endpoints, `GET /sse` for a long-lived event stream and `POST /mcp/message` for the client's messages. Three things have changed since.

**The protocol moved on.** The MCP specification now names two standard transports, stdio and Streamable HTTP. The two-endpoint SSE transport is the older one it replaced. Claude Code's documentation recommends `http` and marks `sse` as deprecated. Spring AI marks its SSE server transport as deprecated from 2.0.

**Nothing outside the Docker network could reach the endpoint.** No compose file published pricing-service's port, and the nginx edge did not route to it. The README said so. To connect a real client a developer had to publish the port by hand, which also puts every other path of pricing-service (`/internal/**`, `/actuator/**`) on that port.

**Clients differ in how they connect.** This was checked against the clients' own documentation before deciding:

| Client | Connects from | What it needs |
| --- | --- | --- |
| Claude Code | the user's machine | a URL and a request header |
| Claude Desktop, config file | the user's machine | a local program to start, which it talks to over stdio |
| Claude Desktop and claude.ai, custom connector | Anthropic's servers | a public HTTPS URL and a request header |

So one endpoint on `localhost` serves the first kind only. The second needs a local program. The third cannot reach a laptop at all.

## Decision

### 1. One Streamable HTTP endpoint, `/mcp`

pricing-service moves from Spring AI 1.0.4 to 1.1.8 and sets `spring.ai.mcp.server.protocol=STREAMABLE`. The endpoint is `/mcp`:

- `POST /mcp` carries every message from the agent. A request is answered on that same HTTP request.
- `GET /mcp` is an optional listening stream for messages the server starts.
- `DELETE /mcp` ends the session.

The server names a session in the `Mcp-Session-Id` header of its answer to `initialize`, and the client sends it back on later requests.

`/sse` and `/mcp/message` are no longer served. Running both transports was considered and rejected: Spring AI serves one protocol per server, every client this project names supports Streamable HTTP, and a second door is a second thing to secure and test.

The stateless variant (`STATELESS`) was also considered. It keeps no session, which is simpler to scale, and these tools are plain request and response. It was not chosen because it gives up the listening stream and server-started messages, and the session costs little for one instance. It stays open as the choice if the service is ever run as several instances.

Spring AI 2.x was not taken. It needs Spring Boot 4, and that upgrade is its own piece of work across all three services.

### 2. The gateway guards the one endpoint, on every request

`McpGatewayFilter` (ADR-0053, ADR-0059) now guards `/mcp` and anything below it. Its checks are unchanged: the key, then the scope, then the per-key rate limit.

Every message, the listening stream and the session end are each their own HTTP request, and each one passes the gateway. Two consequences matter:

- **A revoked key stops on the next message**, even when its session is still open. This was true before and is tested again on the new transport.
- **Who is calling is always read from the key on the request, never from the session.** A session id is an unguessable value, and it is not a credential. A caller who learned someone else's session id would still need their own valid key, and would still be seen as themselves. The tools planned next (an account holder's own saved quotes) depend on this.

A session is recorded as opened when a `POST` arrives with no session id, which only the first request of a session does.

### 3. Only `/mcp` is routed through the edge

The nginx edge gains one exact-match location, `location = /mcp`, that proxies to pricing-service with buffering off and a long read timeout, behind its own rate limit zone (10 requests a second per address, burst 20). This sits in front of the per-key limit in the gateway.

Nothing else of pricing-service is routed. `/internal/**` and `/actuator/**` of pricing-service have no location at the edge, and pricing-service still publishes no port. The three edge configs (local, Let's Encrypt, Cloudflare Tunnel) all carry the same location.

Locally the edge also answers `/mcp` on its plain HTTP port (`http://localhost:8088/mcp`). The local HTTPS port uses a self-signed certificate that MCP clients refuse, and a client on the same machine gains nothing from TLS on loopback. The two deployed configs serve `/mcp` over HTTPS only.

The Cloudflare Tunnel example no longer points a hostname at pricing-service. Its `pricing.` hostname routes the single path `^/mcp$` to the edge, so a deployed stack has the same one door as a local one.

### 4. A small stdio bridge for clients that start a local program

`mcp-client-demo/harbor_stdio_bridge.py` reads JSON-RPC messages on standard input, posts each one to `/mcp` with the user's API key, and writes the answers to standard output. It changes nothing in the messages. It uses the Python standard library only, and shares its transport code (`harbor_mcp_http.py`) with the client demo.

A published bridge package from the wider community was the alternative. Writing about forty lines here was preferred to asking a user to download and run a third-party program that sees their API key.

### 5. Sessions are closed before the server waits to shut down

The web server's graceful shutdown waits for open requests, and an agent's listening stream never finishes by itself. With one agent connected, every stop sat out the full shutdown timeout. This was already true of the SSE transport. `McpSessionsCloseOnShutdown` closes the MCP sessions one lifecycle phase before the web server starts waiting.

## Consequences

**What is proven, and how**

- A real MCP client (the MCP Java SDK) opens a Streamable HTTP session, lists the tools and gets quotes that match the web path, in `McpQuoteMatchesWebQuoteIntegrationTest`.
- Key checks, revoke on the next message, session end and the retired SSE paths, over HTTP against a real database, in `AgentApiKeyOverTheWireIntegrationTest`.
- The bridge, driven by a real stdio MCP client, in the same test class.
- The edge route, and that nothing else of pricing-service is behind it, in the browser suite (`e2e/tests/api-keys.spec.js`), which now runs its MCP test against the edge with no extra setup.
- Connecting Claude Code and Claude Desktop is written up step by step in [Connect an AI client](../../connect-an-ai-client.md), which also says what was and was not proven there.

**What this does not do**

- It does not make a local stack reachable from claude.ai or from a Claude Desktop custom connector. Those connect from Anthropic's servers and need a public HTTPS address. A deployed stack has one at `/mcp`. That path is configured and tested at the nginx level here, and was not exercised from claude.ai.
- The per-key rate limit and the sessions are held in memory, which is correct for one instance. Several instances need a shared store for the limit and either sticky routing or the stateless protocol for sessions.
- OAuth is still not built. ADR-0059 records why an API key is enough here and when OAuth becomes the right answer.

**Cost**

- Spring AI 1.1.8 brings MCP Java SDK 0.18.3. The server code did not change: the tools are still `@Tool` methods. The tests moved to the SDK's Streamable HTTP client.
- An MCP client written for the old transport (a URL ending in `/sse`) no longer connects and has to be pointed at `/mcp`.
