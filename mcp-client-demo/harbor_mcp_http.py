"""
Harbor's MCP endpoint over Streamable HTTP, using only the Python standard library.

Streamable HTTP is the current MCP transport (ADR-0060). There is one endpoint, /mcp:

  POST    every message from the client. A request is answered on that same HTTP
          request, either as one JSON body or as a short event stream that ends when
          the answer has been sent. A notification gets 202 and no body.
  DELETE  the client ends its session.

The server names the session in the Mcp-Session-Id header of its answer to
"initialize". The client sends that header back on every later request, together with
the protocol version both sides agreed on.

Every request carries the account holder's API key. Nothing in this module prints or
logs the key.

Used by harbor_agent_demo.py (a model calling the tools) and harbor_stdio_bridge.py
(a bridge for clients that can only start a local program).
"""

import json
import ssl
import urllib.error
import urllib.request

DEFAULT_URL = "http://localhost:8088/mcp"
SESSION_HEADER = "Mcp-Session-Id"
VERSION_HEADER = "MCP-Protocol-Version"


class McpHttpError(Exception):
    """The endpoint refused a request or could not be reached."""

    def __init__(self, status, detail):
        self.status = status
        self.detail = detail
        super().__init__(f"HTTP {status}: {detail}" if status else detail)

    def explain(self):
        """One plain sentence for the person running the client."""
        if self.status == 401:
            return ("Harbor refused the API key. It is missing, mistyped, expired or revoked. "
                    "Create a key on the API keys screen of the borrower app.")
        if self.status == 403:
            return "This API key does not have the scope these tools need (pricing:read)."
        if self.status == 404:
            return "The session has ended on the server. Start the client again."
        if self.status == 429:
            return "Too many requests for this API key or address. Wait a moment and try again."
        if self.status is None:
            return f"Could not reach Harbor's MCP endpoint: {self.detail}"
        return f"Harbor's MCP endpoint answered HTTP {self.status}: {self.detail}"


class McpHttpSession:
    """One MCP session with the endpoint at `url`, authenticated with `api_key`."""

    def __init__(self, url, api_key, ca_file=None, timeout=60):
        self.url = url
        self._api_key = api_key
        self._timeout = timeout
        self._session_id = None
        self._protocol_version = None
        # A local stack serves HTTPS with a self-signed certificate. Pass its file to trust it.
        self._tls = ssl.create_default_context(cafile=ca_file) if ca_file else None

    def send(self, message):
        """
        Post one JSON-RPC message and yield each message the server answers with, as it
        arrives. A notification yields nothing. Raises McpHttpError when refused.
        """
        headers = {
            "X-API-Key": self._api_key,
            "Content-Type": "application/json",
            "Accept": "application/json, text/event-stream",
        }
        if self._session_id:
            headers[SESSION_HEADER] = self._session_id
        if self._protocol_version:
            headers[VERSION_HEADER] = self._protocol_version
        request = urllib.request.Request(
            self.url, data=json.dumps(message).encode("utf-8"), headers=headers, method="POST")

        with self._open(request) as response:
            session_id = response.headers.get(SESSION_HEADER)
            if session_id:
                self._session_id = session_id
            content_type = (response.headers.get("Content-Type") or "").lower()
            if response.status == 202 or not content_type:
                return
            answers = _read_event_stream(response) if "text/event-stream" in content_type \
                else _read_json_body(response)
            for answer in answers:
                self._remember_protocol_version(message, answer)
                yield answer

    def close(self):
        """Tell the server the session is over. Safe to call when no session was opened."""
        if not self._session_id:
            return
        headers = {"X-API-Key": self._api_key, SESSION_HEADER: self._session_id}
        request = urllib.request.Request(self.url, headers=headers, method="DELETE")
        try:
            with self._open(request):
                pass
        except McpHttpError:
            pass  # A key revoked mid-session cannot end its own session. Nothing more to do.
        self._session_id = None

    def _open(self, request):
        try:
            return urllib.request.urlopen(request, timeout=self._timeout, context=self._tls)
        except urllib.error.HTTPError as error:
            raise McpHttpError(error.code, error.reason or "request refused") from None
        except (urllib.error.URLError, OSError) as error:
            raise McpHttpError(None, str(getattr(error, "reason", error))) from None

    def _remember_protocol_version(self, sent, answer):
        if isinstance(sent, dict) and sent.get("method") == "initialize" and isinstance(answer, dict):
            version = (answer.get("result") or {}).get("protocolVersion")
            if version:
                self._protocol_version = version


def _read_json_body(response):
    body = response.read().decode("utf-8").strip()
    if not body:
        return
    parsed = json.loads(body)
    if isinstance(parsed, list):
        yield from parsed
    else:
        yield parsed


def _read_event_stream(response):
    """Yield the JSON payload of each server-sent event. Events without data are skipped."""
    data_lines = []
    for raw in response:
        line = raw.decode("utf-8").rstrip("\r\n")
        if line.startswith("data:"):
            data_lines.append(line[len("data:"):].lstrip(" "))
        elif line == "":
            payload = "\n".join(data_lines).strip()
            data_lines = []
            if payload:
                yield json.loads(payload)
    payload = "\n".join(data_lines).strip()
    if payload:
        yield json.loads(payload)
