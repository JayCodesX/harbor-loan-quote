#!/usr/bin/env python3
"""
A bridge for MCP clients that can only start a local program.

Some clients, such as the config file of Claude Desktop, do not connect to a URL. They
start a program on your machine and talk to it over its standard input and output, one
JSON-RPC message per line. This program is that local half: it passes every message on
to Harbor's Streamable HTTP endpoint with your API key and writes the answers back.

  client  <-- stdin / stdout -->  this bridge  <-- HTTP + API key -->  Harbor /mcp

It adds nothing and changes nothing in the messages, so the client sees exactly the
tools, instructions and results the server sends.

Configuration, from environment variables only:
  MCP_URL      the endpoint              (default http://localhost:8088/mcp)
  MCP_API_KEY  your Harbor API key       (required; create one on the API keys screen)
  MCP_CA_FILE  a certificate to trust    (optional; for HTTPS with a local self-signed cert)

Standard output carries protocol messages only. Anything for a person goes to standard
error, where the client keeps it in its own log. The key is never written to either.

Dependencies: Python 3 standard library only.
"""

import json
import os
import sys

from harbor_mcp_http import DEFAULT_URL, McpHttpError, McpHttpSession


def log(text):
    print(f"[harbor-bridge] {text}", file=sys.stderr, flush=True)


def write(message):
    sys.stdout.write(json.dumps(message, separators=(",", ":")) + "\n")
    sys.stdout.flush()


def refusal(request_id, error):
    """A JSON-RPC error the client can show in place of the answer it asked for."""
    return {"jsonrpc": "2.0", "id": request_id, "error": {"code": -32000, "message": error.explain()}}


def main():
    url = os.environ.get("MCP_URL", DEFAULT_URL)
    api_key = os.environ.get("MCP_API_KEY")
    if not api_key:
        log("MCP_API_KEY is not set. Create a key on the API keys screen of the borrower app "
            "and put it in this program's environment.")
        return 2

    session = McpHttpSession(url, api_key, ca_file=os.environ.get("MCP_CA_FILE"))
    log(f"passing messages to {url}")

    # One message at a time, in the order the client sent them.
    for line in sys.stdin:
        line = line.strip()
        if not line:
            continue
        try:
            message = json.loads(line)
        except json.JSONDecodeError:
            write({"jsonrpc": "2.0", "id": None, "error": {"code": -32700, "message": "Parse error"}})
            continue
        try:
            for answer in session.send(message):
                write(answer)
        except McpHttpError as error:
            log(error.explain())
            # Only a request is owed an answer. A notification or a reply is not.
            if isinstance(message, dict) and "method" in message and message.get("id") is not None:
                write(refusal(message["id"], error))

    session.close()
    return 0


if __name__ == "__main__":
    sys.exit(main())
