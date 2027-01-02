# Harbor MCP Client Demo

An LLM agent that calls Harbor's pricing engine through the **Model Context
Protocol (MCP)**. pricing-service exposes its pricing logic as MCP tools
(ADR-0051, ADR-0053); this client lets a real model discover and call them to
answer a natural-language question — the agent reasons, the engine prices.

To connect Claude Code or Claude Desktop instead of this demo, see
[Connect an AI client](../docs/connect-an-ai-client.md).

| File | What it is |
|---|---|
| `harbor_agent_demo.py` | A model calling the tools, through any OpenAI-compatible provider |
| `harbor_stdio_bridge.py` | A bridge for clients that can only start a local program, such as the config file of Claude Desktop |
| `harbor_mcp_http.py` | The Streamable HTTP transport both of them use (ADR-0060) |

## What it demonstrates

```
  natural-language question
          │
          ▼
   Ollama model  ──(1) tools/list schemas──►  discovers what it can do
          │
          ├─(2) decides to call getRateQuote / listLoanPrograms
          ▼
   this client ──(3) MCP tools/call──►  pricing-service (REAL engine, JDBC, cache)
          │                                   │
          │◄──────── real numbers ────────────┘
          ▼
   Ollama model ──(4) final answer built from the engine's numbers
```

The model's knowledge of *what it can do* comes entirely from MCP discovery, not
from hard-coded endpoints. Add a tool to `MortgagePricingTools` and it shows up
here with no client change.

## Prerequisites

1. **The stack running** (`docker compose up -d --build` from the repository
   root). The edge serves the MCP endpoint at `MCP_URL`, by default
   `http://localhost:8088/mcp`. Nothing else has to be started or published.

   **An API key of your own.** Sign in to the borrower app, open "API keys",
   create a key and copy it. It is shown once. Put it in `MCP_API_KEY`.

2. **A tool-capable LLM behind an OpenAI-compatible endpoint.** Any provider works
   (see the table below); the default is local Ollama. Options:
   - **Ollama Cloud** (used here): `ollama signin`, then reference a `*-cloud`
     model, e.g. `gpt-oss:120b-cloud`. The local Ollama daemon proxies the cloud
     model on `localhost:11434` after sign-in.
   - **Local model**: `ollama pull llama3.1:8b` (or any tool-capable model) and
     set `LLM_MODEL=llama3.1:8b`.
   - **A hosted provider** (OpenAI, Groq, …): set `LLM_BASE_URL`, `LLM_API_KEY`,
     `LLM_MODEL` — no code change.

## Configuration (environment variables)

All config is env-driven. Locally, copy the template and edit it; on a deployment
(Oracle Cloud, a container, systemd) set the same names as real environment
variables — a real env var always overrides the file.

```bash
cp .env.example .env    # then edit .env  (.env is gitignored)
```

| Var | Default | Meaning |
|---|---|---|
| `MCP_URL` | `http://localhost:8088/mcp` | Harbor's MCP endpoint, through the edge (`https://<your-domain>/mcp` when deployed) |
| `MCP_CA_FILE` | none | a certificate file to trust, for HTTPS against a local stack (`nginx/certs/localhost.crt`) |
| `MCP_API_KEY` | **required** | Your own API key, created under "API keys" in the borrower app (ADR-0059). Sent as `X-API-Key`. No default: it is a credential. |
| `LLM_BASE_URL` | `http://localhost:11434/v1` | OpenAI-compatible base URL for the LLM provider |
| `LLM_API_KEY` | `ollama` | bearer key for the provider (any value for local Ollama; a real key elsewhere) |
| `LLM_MODEL` | `gpt-oss:120b-cloud` | model name (must support tool calling) |

### Provider-agnostic by design

The LLM is reached over the **OpenAI Chat Completions standard**
(`{LLM_BASE_URL}/chat/completions`, `Authorization: Bearer <LLM_API_KEY>`, `LLM_MODEL`).
Nothing in the code is tied to one vendor — swap providers with three env vars:

| Provider | `LLM_BASE_URL` | `LLM_MODEL` |
|---|---|---|
| Local Ollama | `http://localhost:11434/v1` | `gpt-oss:120b-cloud` |
| Ollama Cloud | `https://ollama.com/v1` | `gpt-oss:120b-cloud` |
| OpenAI | `https://api.openai.com/v1` | `gpt-4o` |
| Groq | `https://api.groq.com/openai/v1` | `llama-3.3-70b-versatile` |

For an Ollama `*-cloud` model, run `ollama signin` once so the local daemon can
reach it; then any value for `LLM_API_KEY` works locally.

## Run

```bash
python3 harbor_agent_demo.py
# or ask your own question:
python3 harbor_agent_demo.py "What would a $750k home with 20% down cost me on a 15-year FHA loan in 33101?"
```

If `MCP_API_KEY` isn't set (via `.env` or the environment), the client exits with a
message telling you how to set it — nothing insecure is baked in as a fallback.

## Notes

- Pure Python **standard library**, with no pip install. The Streamable HTTP
  transport is implemented directly in `harbor_mcp_http.py` (one POST per message,
  answered on the same request as JSON or a short event stream), which also
  documents the raw protocol.
- When the key is refused, revoked mid-run or rate limited, the client stops and
  says which in one sentence.
- The client sends a system message telling the model to take every rate, payment,
  limit and eligibility rule from a tool result, and adds the server's own
  instructions to it. A model can still wrap the engine's numbers in general advice
  of its own (for example suggesting a rate lock, which Harbor does not offer).
- Security: the MCP gateway requires the API key and rate-limits per key
  (ADR-0053), so this client is subject to the same boundary a third-party agent
  would be.
