# Connect an AI client to Harbor

Harbor's pricing engine can be used by an AI client such as Claude through the Model Context Protocol (MCP). The client discovers three read-only tools and calls them to answer a question:

| Tool | What it answers |
| --- | --- |
| `getRateQuote` | What a scenario costs with each investor, and why a product is not offered |
| `listLoanPrograms` | Which programs, terms and investors exist |
| `getLoanProgramDetails` | The same for one program |

Example data. Investor names are for illustration only. All rates, prices and eligibility rules are invented and are not these companies' actual terms.

## What you need

1. **The stack running.** `docker compose up -d --build` from the repository root. See the [README](../README.md#run-locally).
2. **An API key of your own.** Open the borrower app (`https://localhost:8443`), sign in, open **API keys**, create a key and copy it. It is shown once. Every request to the endpoint needs it.
3. **The endpoint.**

| Where | URL |
| --- | --- |
| Your machine | `http://localhost:8088/mcp` |
| A deployed stack | `https://<your-domain>/mcp` |

The transport is Streamable HTTP. Send the key as `X-API-Key: <key>` or as `Authorization: Bearer <key>`.

To check the endpoint and your key without any client:

```bash
curl -s -X POST http://localhost:8088/mcp \
  -H "X-API-Key: $HARBOR_KEY" \
  -H "Content-Type: application/json" \
  -H "Accept: application/json, text/event-stream" \
  -d '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"curl","version":"1"}}}'
```

An answer naming `harbor-pricing-mcp` means the key was accepted. `401` means it was not.

## Which clients can reach which address

This decides which section below applies to you.

| Client | Connects from | Reaches `localhost`? |
| --- | --- | --- |
| Claude Code | your machine | Yes |
| Claude Desktop, through its config file | your machine, by starting a local program | Yes, with the bridge below |
| Claude Desktop or claude.ai, as a custom connector | Anthropic's servers | No. It needs a public HTTPS address |

## Claude Code

Claude Code connects to the URL directly and sends the key as a header.

```bash
claude mcp add --transport http harbor http://localhost:8088/mcp --header "X-API-Key: <your key>"
```

Then ask a question in Claude Code, for example:

> Using the harbor tools, what would a conventional 30-year loan cost on a $525,000 home with $60,000 down, ZIP 89101, as a primary residence?

To keep the key out of a file that is shared with a team, put the server in a project `.mcp.json` and the key in your environment:

```json
{
  "mcpServers": {
    "harbor": {
      "type": "http",
      "url": "http://localhost:8088/mcp",
      "headers": { "X-API-Key": "${HARBOR_MCP_API_KEY}" }
    }
  }
}
```

Claude Code asks you to approve a server that comes from a project file the first time you open that project. If the variable is not set it says so (`Missing environment variables: HARBOR_MCP_API_KEY`).

To remove the server added with the command above: `claude mcp remove harbor`.

## Claude Desktop, through its config file

The config file of Claude Desktop does not take a URL. It starts a program on your machine and talks to it over standard input and output. [`mcp-client-demo/harbor_stdio_bridge.py`](../mcp-client-demo/harbor_stdio_bridge.py) is that program. It passes each message to the endpoint with your key and returns the answers, unchanged. It needs Python 3 and nothing else.

1. In Claude Desktop open **Settings**, then **Developer**, then **Edit Config**. This opens `claude_desktop_config.json`.
2. Add the `mcpServers` entry below. Use the full path to the bridge on your machine, and the full path to `python3` if Claude Desktop cannot find it (`which python3` prints it).

```json
{
  "mcpServers": {
    "harbor": {
      "command": "python3",
      "args": ["/full/path/to/harbor-loan-quote/mcp-client-demo/harbor_stdio_bridge.py"],
      "env": {
        "MCP_URL": "http://localhost:8088/mcp",
        "MCP_API_KEY": "<your key>"
      }
    }
  }
}
```

3. Quit Claude Desktop completely and open it again. The config file is read at startup.
4. In a new chat, ask the same question as above. Claude asks for permission the first time it uses a tool.

The key sits in that config file in plain text, which is how this file works for every server. Use a key made for this purpose, and revoke it on the API keys screen when you are done.

## Claude Desktop or claude.ai, as a custom connector

A custom connector is called from Anthropic's servers, so the address has to be public and served over HTTPS. A stack on your laptop does not qualify. With a deployed stack:

1. Add a custom connector with the URL `https://<your-domain>/mcp`.
2. In its request headers add `x-api-key` with your key.

No OAuth setup is needed. ADR-0059 records why an API key is used here.

## Other MCP clients

Any client that speaks Streamable HTTP and can send a request header works the same way as Claude Code. A client that only starts local programs can use the bridge the same way as Claude Desktop. The [client demo](../mcp-client-demo) does it with any OpenAI-compatible model.

## When something is refused

| You see | It means | Do this |
| --- | --- | --- |
| `401` | The key is missing, mistyped, expired or revoked | Create a key on the API keys screen and use that |
| `403` | The key does not have the `pricing:read` scope | Create an ordinary key |
| `404` on a message | The session ended, for example the service restarted | Reconnect. Most clients do this themselves |
| `429` | Too many requests for this key or address | Wait a minute |
| A connection error on `/sse` | The client is using the older SSE transport | Point it at `/mcp` and choose the HTTP transport |

Revoking a key on the API keys screen stops a connected client on its next message.

## What has been proven, and how

| Claim | Proof |
| --- | --- |
| A Streamable HTTP client gets the same quote as the web app | `McpQuoteMatchesWebQuoteIntegrationTest`, a real MCP client against a real database |
| Key checks, revoke on the next message, session end | `AgentApiKeyOverTheWireIntegrationTest` |
| The bridge works with a real stdio MCP client | `AgentApiKeyOverTheWireIntegrationTest` (the two bridge tests) |
| The edge serves `/mcp` and nothing else of pricing-service | `e2e/tests/api-keys.spec.js`, in a browser against the running stack |
| Claude Code connects and Claude calls the tools | Done by hand on 2027-01-01 with Claude Code 2.1.356 against a local stack. `claude mcp list` reported `harbor` as connected, and a Claude Code session running a Claude model called `getRateQuote` twice and `listLoanPrograms` once with no errors. Its figures matched the stack's, and the server recorded the session against the key. This is a manual check, not an automated test. The server was added with the `claude mcp add` command. The `.mcp.json` form was checked as far as Claude Code reading it and filling in the variable, not through its approval prompt |
| Claude Desktop starts the bridge from its config file | The bridge was run with the exact command and environment of the config entry above and answered. Asking a question inside Claude Desktop itself has not been done yet |
| A custom connector from claude.ai or Claude Desktop | Not proven. It needs a deployed stack with a public HTTPS address. The nginx and tunnel configs for that are checked for syntax and routing only |
