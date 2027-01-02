#!/usr/bin/env python3
"""
Harbor MCP client demo — an LLM agent calls the pricing engine's tools.

This is the other half of the MCP story. pricing-service exposes its pricing
engine as MCP tools (ADR-0051); this script is a client that lets a real model
*discover and call* those tools to answer a natural-language question.

Flow:
  1. Open an MCP session with Harbor over Streamable HTTP and run the handshake.
  2. tools/list -> get the typed tool schemas the server advertises.
  3. Hand those schemas to the model as OpenAI function-calling tools.
  4. The model decides which tool(s) to call; we execute each via MCP tools/call
     against the REAL pricing engine and feed the result back.
  5. The model composes a final answer from the real numbers.

No pricing logic lives here — the model reasons, the engine prices. The point is
that the agent's knowledge of "what it can do" comes entirely from MCP discovery,
not hard-coding.

Provider-agnostic: the LLM is reached over the **OpenAI Chat Completions standard**
(`{base_url}/chat/completions`, `Authorization: Bearer <api_key>`, `model`). Any
OpenAI-compatible provider works by changing three env vars — local Ollama, Ollama
Cloud, OpenAI, Groq, Together, vLLM, OpenRouter, etc. The vendor is just the base URL.

Dependencies: Python 3 standard library only (urllib, json). No pip.

Config — all via environment variables (loaded from a local .env if present, but a
real env var always wins, so deployment just sets env vars):
  MCP_URL        Harbor's MCP endpoint             (default http://localhost:8088/mcp)
  MCP_API_KEY    X-API-Key for the MCP gateway     (REQUIRED — no default; credential)
  LLM_BASE_URL   OpenAI-compatible base URL        (default http://localhost:11434/v1)
  LLM_API_KEY    bearer key for the LLM provider   (default "ollama"; real key elsewhere)
  LLM_MODEL      model name                        (default gpt-oss:120b-cloud)

  Examples (base_url / model):
    local Ollama    http://localhost:11434/v1   gpt-oss:120b-cloud   (key: anything; `ollama signin` for cloud models)
    Ollama Cloud    https://ollama.com/v1       gpt-oss:120b-cloud   (key: your Ollama Cloud key)
    OpenAI          https://api.openai.com/v1   gpt-4o               (key: your OpenAI key)
    Groq            https://api.groq.com/openai/v1  llama-3.3-70b-versatile

Setup:
  cp .env.example .env    # then edit; or set the same vars in the environment
Usage:
  python3 harbor_agent_demo.py ["your question about a mortgage"]
"""

import json
import os
import sys
import urllib.request

from harbor_mcp_http import DEFAULT_URL, McpHttpError, McpHttpSession


def _load_dotenv():
    """
    Load KEY=VALUE lines from a .env file next to this script into the environment,
    without overriding variables that are already set. This keeps config out of the
    code: locally, copy .env.example -> .env; on a deployment (e.g. Oracle Cloud),
    set real environment variables and skip the file entirely (real env wins).
    """
    path = os.path.join(os.path.dirname(os.path.abspath(__file__)), ".env")
    if not os.path.exists(path):
        return
    with open(path) as handle:
        for line in handle:
            line = line.strip()
            if not line or line.startswith("#") or "=" not in line:
                continue
            key, _, value = line.partition("=")
            # setdefault: a real environment variable always takes precedence.
            os.environ.setdefault(key.strip(), value.strip().strip('"').strip("'"))


_load_dotenv()

# MCP server (the pricing engine's agent boundary), reached through the edge.
MCP_URL = os.environ.get("MCP_URL", DEFAULT_URL)
MCP_KEY = os.environ.get("MCP_API_KEY")  # required; no default — it is a credential

# LLM provider, addressed via the OpenAI Chat Completions standard. Swap providers
# by changing these three — nothing else in the code is provider-specific.
LLM_BASE_URL = os.environ.get("LLM_BASE_URL", "http://localhost:11434/v1")
LLM_API_KEY = os.environ.get("LLM_API_KEY", "ollama")
LLM_MODEL = os.environ.get("LLM_MODEL", "gpt-oss:120b-cloud")

DEFAULT_PROMPT = (
    "I'm buying a $500,000 home with $100,000 down, and I'd take a conventional "
    "30-year loan. The property ZIP is 89101 and it's my primary residence. What "
    "rate and monthly payment might I get? Also, what loan programs do you offer?"
)


# Sent as the system message. A model left to itself will answer some questions from what it
# already knows about mortgages (real-world loan limits, typical rates), and those are not
# Harbor's figures. The server's own instructions, when it sends any, are added after this.
SYSTEM_PROMPT = (
    "You answer mortgage questions using the pricing tools you have been given. Every rate, "
    "payment, loan limit and eligibility rule in your answer must come from a tool result in "
    "this conversation. Do not use figures or rules from general knowledge. To find out "
    "whether a scenario qualifies or what it costs, call getRateQuote and report what it "
    "returns, including the reason when a product is not offered. If a tool returns an "
    "error, correct the request or tell the user what the tool said."
)


class McpClient:
    """
    A minimal MCP client over Streamable HTTP, the current MCP transport.

    Every request is one HTTP POST to /mcp and is answered on that same request, so
    there is no background stream to read and nothing to correlate. The transport
    itself lives in harbor_mcp_http.py.
    """

    def __init__(self, url, api_key):
        self.session = McpHttpSession(url, api_key, ca_file=os.environ.get("MCP_CA_FILE"))
        self._next_id = 1

    def request(self, method, params=None):
        rid = self._next_id
        self._next_id += 1
        message = {"jsonrpc": "2.0", "id": rid, "method": method, "params": params or {}}
        for answer in self.session.send(message):
            if answer.get("id") == rid:
                if "error" in answer:
                    raise RuntimeError(f"MCP: '{method}' failed: {answer['error'].get('message')}")
                return answer
        raise RuntimeError(f"MCP: no response for '{method}'")

    def notify(self, method, params=None):
        for _ in self.session.send({"jsonrpc": "2.0", "method": method, "params": params or {}}):
            pass

    def initialize(self):
        """Open the session. Returns the server's instructions for agents, or '' if it sent none."""
        result = self.request("initialize", {
            "protocolVersion": "2025-06-18",
            "capabilities": {},
            "clientInfo": {"name": "harbor-agent-demo", "version": "1.0"},
        }).get("result") or {}
        self.notify("notifications/initialized")
        return result.get("instructions") or ""

    def list_tools(self):
        return self.request("tools/list")["result"]["tools"]

    def call_tool(self, name, arguments):
        result = self.request("tools/call", {"name": name, "arguments": arguments})["result"]
        # MCP returns content parts; our tools return a single text part of JSON.
        if result.get("content"):
            return result["content"][0].get("text", json.dumps(result))
        return json.dumps(result)

    def close(self):
        self.session.close()


def mcp_tools_to_openai(tools):
    """
    Translate MCP tool descriptors into OpenAI function-calling tool specs. MCP's
    inputSchema is already JSON Schema, which is exactly what the OpenAI 'parameters'
    field expects — so this is a straight remap, no schema translation.
    """
    return [
        {
            "type": "function",
            "function": {
                "name": t["name"],
                "description": t.get("description", ""),
                "parameters": t.get("inputSchema") or {"type": "object", "properties": {}},
            },
        }
        for t in tools
    ]


def llm_chat(messages, tools):
    """One turn against any OpenAI-compatible Chat Completions endpoint."""
    payload = {"model": LLM_MODEL, "messages": messages, "tools": tools, "stream": False}
    req = urllib.request.Request(
        LLM_BASE_URL.rstrip("/") + "/chat/completions",
        data=json.dumps(payload).encode(),
        headers={
            "Content-Type": "application/json",
            "Authorization": f"Bearer {LLM_API_KEY}",
        },
    )
    response = json.loads(urllib.request.urlopen(req, timeout=180).read())
    return response["choices"][0]["message"]


def main():
    if not MCP_KEY:
        sys.exit(
            "MCP_API_KEY is not set.\n"
            "  Local: copy .env.example to .env and fill it in.\n"
            "  Deploy: set MCP_API_KEY (and MCP_URL, LLM_BASE_URL, LLM_API_KEY, "
            "LLM_MODEL) as environment variables.\n"
            "Create one under \"API keys\" in the borrower app after signing in. It is shown once."
        )

    prompt = " ".join(sys.argv[1:]).strip() or DEFAULT_PROMPT
    print(f"\n{'='*70}\nLLM: {LLM_MODEL} @ {LLM_BASE_URL}\nMCP: {MCP_URL}\n{'='*70}")
    print(f"\n[USER]\n{prompt}\n")

    mcp = McpClient(MCP_URL, MCP_KEY)
    server_instructions = mcp.initialize()
    tools = mcp.list_tools()
    print(f"[MCP] discovered tools: {[t['name'] for t in tools]}\n")

    openai_tools = mcp_tools_to_openai(tools)
    system = SYSTEM_PROMPT + (f"\n\nFrom the server: {server_instructions}" if server_instructions else "")
    messages = [{"role": "system", "content": system}, {"role": "user", "content": prompt}]

    for _turn in range(6):
        message = llm_chat(messages, openai_tools)
        messages.append(message)  # keep the assistant turn (incl. any tool_calls) in context

        tool_calls = message.get("tool_calls") or []
        if not tool_calls:
            print(f"[AGENT — final answer]\n{(message.get('content') or '').strip()}\n")
            mcp.close()
            return

        for call in tool_calls:
            fn = call["function"]
            name = fn["name"]
            # OpenAI sends tool arguments as a JSON string.
            args = fn.get("arguments") or "{}"
            if isinstance(args, str):
                args = json.loads(args)
            print(f"  --> agent calls  {name}({json.dumps(args)})")
            result = mcp.call_tool(name, args)
            print(f"  <-- engine returns  {result}\n")
            # OpenAI tool results must carry the tool_call_id they answer.
            messages.append({"role": "tool", "tool_call_id": call["id"], "content": result})

    mcp.close()
    print("[demo] hit the turn limit without a final answer")


if __name__ == "__main__":
    try:
        main()
    except McpHttpError as error:
        # A refused key, a revoked key, a rate limit or an unreachable server: say which.
        sys.exit(f"MCP: {error.explain()}")
