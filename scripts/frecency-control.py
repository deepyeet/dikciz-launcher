#!/usr/bin/env python3

"""Call Dikciz through WebSocket, MCP or HTTP, and transfer phone files."""

from __future__ import annotations

import argparse
import base64
import binascii
import hashlib
import http.client
import json
import logging
import logging.handlers
import os
import secrets
import socket
import time
import struct
import sys
import uuid
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Iterator

MAXIMUM_LONG_RUNNING_TIMEOUT_MILLISECONDS = 300_000
LONG_RUNNING_COMMAND_TIMEOUTS = {
    "eventConsumerRead": ("waitMilliseconds", 0),
    "eventJournalRead": ("waitMilliseconds", 0),
    "shellSessionRead": ("waitMilliseconds", 0),
}
LONG_RUNNING_MCP_COMMANDS = {
    "frecency_event_consumer_read": "eventConsumerRead",
    "frecency_event_journal_read": "eventJournalRead",
    "frecency_shell_session_read": "shellSessionRead",
}
DEFAULT_HOST = "127.0.0.1"
DEFAULT_EVENT_IDLE_TIMEOUT_SECONDS = 0.0
DEFAULT_BEARER_TOKEN_ENV = "FRECENCY_REMOTE_BEARER_TOKEN"
LEGACY_BEARER_TOKEN_ENV = "DIKCIZ_REMOTE_BEARER_TOKEN"
DEFAULT_MCP_PORT = 19_002
DEFAULT_TIMEOUT_SECONDS = 10.0
DEFAULT_WEBSOCKET_PORT = 19_001
FRAME_FIN_BIT = 0x80
FRAME_MASK_BIT = 0x80
FRAME_OPCODE_CLOSE = 0x8
FRAME_OPCODE_MASK = 0x0F
FRAME_OPCODE_PING = 0x9
FRAME_OPCODE_PONG = 0xA
FRAME_OPCODE_TEXT = 0x1
HANDSHAKE_MAXIMUM_BYTES = 8_192
HANDSHAKE_TERMINATOR = b"\r\n\r\n"
HEADER_ACCEPT = "Accept"
HEADER_AUTHORIZATION = "Authorization"
HEADER_CONTENT_TYPE = "Content-Type"
HEADER_MCP_PROTOCOL_VERSION = "MCP-Protocol-Version"
HEADER_MCP_SESSION_ID = "MCP-Session-Id"
HEADER_ORIGIN = "Origin"
HTTP_METHOD_POST = "POST"
HTTP_METHOD_DELETE = "DELETE"
HTTP_STATUS_NO_CONTENT = 204
HTTP_STATUS_NOT_FOUND = 404
MCP_CLEANUP_TIMEOUT_SECONDS = 2.0
HTTP_STATUS_ACCEPTED = 202
HTTP_STATUS_OK = 200
JSON_RPC_VERSION = "2.0"
KEY_ARGUMENTS = "arguments"
KEY_CONTENT = "content"
KEY_DATA = "data"
KEY_ID = "id"
KEY_IS_ERROR = "isError"
KEY_METHOD = "method"
KEY_MIME_TYPE = "mimeType"
KEY_NAME = "name"
KEY_PARAMS = "params"
KEY_PNG_BASE64 = "pngBase64"
KEY_PROTOCOL_VERSION = "protocolVersion"
KEY_REQUEST_ID = "requestId"
KEY_RESULT = "result"
KEY_TYPE = "type"
MAXIMUM_FRAME_BYTES = 8 * 1024 * 1024
MAXIMUM_HTTP_RESPONSE_BYTES = 16 * 1024 * 1024
# A request is answered while the control plane keeps streaming events, so
# the wait is bounded by time rather than by how many unrelated events
# happen to arrive first.
RESPONSE_TIMEOUT_SECONDS = 30
DEFAULT_SHELL_TIMEOUT_MILLISECONDS = 30_000
MAXIMUM_SHELL_TIMEOUT_MILLISECONDS = 2_147_483_647
SHELL_RESPONSE_MARGIN_SECONDS = 10
MILLISECONDS_PER_SECOND = 1000
TYPE_SHELL = "shell"
TYPE_SHELL_STREAM = "shellStream"
TYPE_SHELL_STREAM_EVENT = "shellStreamEvent"
TOOL_SHELL_STREAM = "frecency_shell_stream"
KEY_STREAM_EVENT = "event"
KEY_STREAM_OUTPUT = "outputBase64"
KEY_STREAM_COMPLETE = "complete"
MAXIMUM_STREAM_EVENT_BYTES = 131_072
TOOL_SHELL = "frecency_shell"
KEY_TIMEOUT_MILLISECONDS = "timeoutMilliseconds"
HTTP_COMMAND_PATH = "/v1/automation"
FILE_CHUNK_BYTES = 65_536
TYPE_FILE_READ = "fileRead"
TYPE_FILE_WRITE = "fileWrite"
KEY_PATH = "path"
KEY_OFFSET = "offset"
KEY_LIMIT = "limit"
KEY_DATA_BASE64 = "dataBase64"
KEY_OVERWRITE = "overwrite"
KEY_EOF = "eof"
KEY_NEXT_OFFSET = "nextOffset"
KEY_BYTES_WRITTEN = "bytesWritten"
KEY_BYTES_READ = "bytesRead"
KEY_SHA256 = "sha256"
MCP_PATH = "/mcp"
MCP_PROTOCOL_VERSION = "2026-07-28"
METHOD_INITIALIZE = "initialize"
METHOD_INITIALIZED = "notifications/initialized"
METHOD_TOOLS_CALL = "tools/call"
METHOD_TOOLS_LIST = "tools/list"
METHOD_RESOURCES_LIST = "resources/list"
METHOD_RESOURCES_READ = "resources/read"
MIME_TYPE_EVENT_STREAM = "text/event-stream"
MIME_TYPE_JSON = "application/json"
MIME_TYPE_PNG = "image/png"
ORIGIN_LOCAL = "http://127.0.0.1"
PNG_SIGNATURE = b"\x89PNG\r\n\x1a\n"
PROTOCOL_VERSION = 1
RESERVED_WEBSOCKET_ARGUMENT_KEYS = frozenset((KEY_REQUEST_ID, KEY_TYPE))
TYPE_ERROR = "error"
TYPE_EVENT = "event"
TYPE_HELLO = "hello"
TYPE_RESULT = "result"
WEBSOCKET_ACCEPT_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
WEBSOCKET_PATH = "/v1/automation"
# C2 typed-code pairing. The client makes its own token secret
# and shows a short code; the owner types the code into the
# phone. The code is a fingerprint, not the secret, and there
# is no unauthenticated pairing endpoint: the first ordinary
# authenticated MCP login claims the grants chosen on the phone.
PAIR_ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
PAIR_PREFIX = "frecency-pair-v1\n"
PAIR_WAIT_SECONDS = 600.0
# Probe polling backs off: before the owner types the code
# every probe is refused, and each refusal can cost the
# phone an owner-password bcrypt verify, so a fixed
# two-second poll for ten minutes would burn hundreds of
# verifies. Doubling to a fifteen-second cap keeps the
# connected notice prompt once the code is typed while
# bounding the refused probes to a few dozen.
PAIR_POLL_SECONDS = 2.0
PAIR_POLL_MAX_SECONDS = 15.0
PAIR_PROBE_TIMEOUT_SECONDS = 5.0
TOOL_REMOTE_ACCESS_INFO = "frecency_remote_access_info"

EXIT_CLIENT_FAILURE = 1
EXIT_REMOTE_REJECTION = 2
EXIT_SUCCESS = 0

LOGGER = logging.getLogger(__name__)
DEFAULT_LOG_PATH = Path(__file__).resolve().parents[1] / ".android-lab" / "frecency-control.log"


class FrecencyControlError(RuntimeError):
    """The local Dikciz control plane could not complete a client request."""


class RemoteControlError(FrecencyControlError):
    """Dikciz returned a structured rejected or failed command response."""

    def __init__(self, response: dict[str, Any]) -> None:
        super().__init__("Dikciz rejected the control request")
        self.response = response


class JsonLogFormatter(logging.Formatter):
    """Render only fixed, non-secret client diagnostics as JSON Lines."""

    def format(self, record: logging.LogRecord) -> str:
        timestamp = datetime.fromtimestamp(record.created, timezone.utc).isoformat(
            timespec="milliseconds",
        )
        payload: dict[str, Any] = {
            "time": timestamp.replace("+00:00", "Z"),
            "level": record.levelname.lower(),
            "file": record.filename,
            "line": record.lineno,
            "func": record.funcName,
            "msg": record.getMessage(),
        }
        for field in ("operation", "error_type"):
            value = getattr(record, field, None)
            if value is not None:
                payload[field] = value
        return json.dumps(payload, separators=(",", ":"), ensure_ascii=False)


def configure_logging(log_path: Path) -> None:
    log_path.parent.mkdir(parents=True, exist_ok=True)
    formatter = JsonLogFormatter()
    stderr_handler = logging.StreamHandler(sys.stderr)
    file_handler = logging.handlers.RotatingFileHandler(
        log_path,
        maxBytes=1_048_576,
        backupCount=3,
        encoding="utf-8",
    )
    for handler in (stderr_handler, file_handler):
        handler.setFormatter(formatter)
    logging.basicConfig(level=logging.INFO, handlers=(stderr_handler, file_handler))


def parse_positive_timeout(value: str) -> float:
    try:
        timeout = float(value)
    except ValueError as exception:
        raise argparse.ArgumentTypeError("timeout must be a positive number") from exception
    if timeout <= 0:
        raise argparse.ArgumentTypeError("timeout must be a positive number")
    return timeout


def parse_nonnegative_timeout(value: str) -> float:
    try:
        timeout = float(value)
    except ValueError as exception:
        raise argparse.ArgumentTypeError("timeout must be a non-negative number") from exception
    if timeout < 0:
        raise argparse.ArgumentTypeError("timeout must be a non-negative number")
    return timeout


def parse_nonnegative_count(value: str) -> int:
    try:
        count = int(value)
    except ValueError as exception:
        raise argparse.ArgumentTypeError("count must be a non-negative integer") from exception
    if count < 0:
        raise argparse.ArgumentTypeError("count must be a non-negative integer")
    return count


def parse_port(value: str) -> int:
    try:
        port = int(value)
    except ValueError as exception:
        raise argparse.ArgumentTypeError("port must be an integer from 1 through 65535") from exception
    if not 1 <= port <= 65_535:
        raise argparse.ArgumentTypeError("port must be an integer from 1 through 65535")
    return port


def parse_json_object(value: str) -> dict[str, Any]:
    if value.startswith("@"):
        path = Path(value[1:])
        try:
            raw = path.read_bytes()
        except OSError as exception:
            raise FrecencyControlError("could not read JSON arguments file") from exception
    else:
        raw = value.encode("utf-8")
    if not raw or len(raw) > MAXIMUM_FRAME_BYTES:
        raise FrecencyControlError("JSON arguments exceed the supported size")
    try:
        decoded = raw.decode("utf-8")
        parsed = json.loads(decoded)
    except (UnicodeDecodeError, json.JSONDecodeError) as exception:
        raise FrecencyControlError("JSON arguments must be a UTF-8 object") from exception
    if not isinstance(parsed, dict):
        raise FrecencyControlError("JSON arguments must be an object")
    return parsed


def reject_websocket_envelope_arguments(command_arguments: dict[str, Any]) -> None:
    if RESERVED_WEBSOCKET_ARGUMENT_KEYS.isdisjoint(command_arguments):
        return
    raise FrecencyControlError("JSON arguments cannot override WebSocket envelope fields")


def emit_json(value: Any, pretty: bool) -> None:
    if pretty:
        sys.stdout.write(json.dumps(value, indent=2, ensure_ascii=False))
    else:
        sys.stdout.write(json.dumps(value, separators=(",", ":"), ensure_ascii=False))
    sys.stdout.write("\n")


def receive_exact(connection: socket.socket, size: int) -> bytes:
    chunks: list[bytes] = []
    remaining = size
    while remaining:
        chunk = connection.recv(remaining)
        if not chunk:
            raise FrecencyControlError("Frecency closed the WebSocket early")
        chunks.append(chunk)
        remaining -= len(chunk)
    return b"".join(chunks)


def remote_authorization(arguments: argparse.Namespace) -> str | None:
    pair_token = getattr(arguments, "pair_token", None)
    if pair_token is not None:
        return f"Bearer {pair_token}"
    token = os.environ.get(arguments.bearer_token_env)
    if token is None and arguments.bearer_token_env == DEFAULT_BEARER_TOKEN_ENV:
        token = os.environ.get(LEGACY_BEARER_TOKEN_ENV)
    if token is None:
        return None
    if not token or "\r" in token or "\n" in token:
        raise FrecencyControlError("remote bearer token environment value is invalid")
    return f"Bearer {token}"


def perform_websocket_handshake(
    connection: socket.socket,
    host: str,
    port: int,
    authorization: str | None,
) -> None:
    key = base64.b64encode(secrets.token_bytes(16)).decode("ascii")
    request_lines = [
        f"GET {WEBSOCKET_PATH} HTTP/1.1",
        f"Host: {host}:{port}",
        "Upgrade: websocket",
        "Connection: Upgrade",
        f"Sec-WebSocket-Key: {key}",
        "Sec-WebSocket-Version: 13",
    ]
    if authorization is not None:
        request_lines.append(f"{HEADER_AUTHORIZATION}: {authorization}")
    request = "\r\n".join((*request_lines, "", ""))
    connection.sendall(request.encode("ascii"))
    response = bytearray()
    while not response.endswith(HANDSHAKE_TERMINATOR):
        if len(response) >= HANDSHAKE_MAXIMUM_BYTES:
            raise FrecencyControlError("Dikciz WebSocket handshake is oversized")
        response.extend(receive_exact(connection, 1))
    try:
        lines = response.decode("ascii").split("\r\n")
    except UnicodeDecodeError as exception:
        raise FrecencyControlError("Dikciz WebSocket handshake is not ASCII") from exception
    if lines[0] != "HTTP/1.1 101 Switching Protocols":
        raise FrecencyControlError("Dikciz did not accept the WebSocket upgrade")
    headers = {
        name.strip().lower(): header_value.strip()
        for line in lines[1:]
        if line and ":" in line
        for name, header_value in (line.split(":", maxsplit=1),)
    }
    expected_accept = base64.b64encode(
        hashlib.sha1(f"{key}{WEBSOCKET_ACCEPT_GUID}".encode("ascii")).digest(),
    ).decode("ascii")
    if headers.get("sec-websocket-accept") != expected_accept:
        raise FrecencyControlError("Dikciz WebSocket returned an invalid accept key")


def send_websocket_frame(connection: socket.socket, opcode: int, payload: bytes) -> None:
    payload_size = len(payload)
    if payload_size > MAXIMUM_FRAME_BYTES:
        raise FrecencyControlError("WebSocket request exceeds the supported size")
    mask = secrets.token_bytes(4)
    header = bytearray((FRAME_FIN_BIT | opcode,))
    if payload_size <= 125:
        header.append(FRAME_MASK_BIT | payload_size)
    elif payload_size <= 65_535:
        header.extend((FRAME_MASK_BIT | 126,))
        header.extend(struct.pack("!H", payload_size))
    else:
        header.extend((FRAME_MASK_BIT | 127,))
        header.extend(struct.pack("!Q", payload_size))
    masked_payload = bytes(
        byte ^ mask[index % len(mask)] for index, byte in enumerate(payload)
    )
    connection.sendall(bytes(header) + mask + masked_payload)


def receive_websocket_frame(connection: socket.socket) -> tuple[int, bytes]:
    first_byte, second_byte = receive_exact(connection, 2)
    if first_byte & FRAME_FIN_BIT == 0 or second_byte & FRAME_MASK_BIT:
        raise FrecencyControlError("Dikciz sent an invalid WebSocket frame")
    payload_size = second_byte & 0x7F
    if payload_size == 126:
        payload_size = struct.unpack("!H", receive_exact(connection, 2))[0]
    elif payload_size == 127:
        payload_size = struct.unpack("!Q", receive_exact(connection, 8))[0]
    if payload_size > MAXIMUM_FRAME_BYTES:
        raise FrecencyControlError("Dikciz sent an oversized WebSocket frame")
    return first_byte & FRAME_OPCODE_MASK, receive_exact(connection, payload_size)


def receive_websocket_json(connection: socket.socket) -> dict[str, Any]:
    while True:
        opcode, payload = receive_websocket_frame(connection)
        if opcode == FRAME_OPCODE_PING:
            send_websocket_frame(connection, FRAME_OPCODE_PONG, payload)
            continue
        if opcode == FRAME_OPCODE_CLOSE:
            raise FrecencyControlError("Dikciz closed the WebSocket")
        if opcode != FRAME_OPCODE_TEXT:
            raise FrecencyControlError("Dikciz sent an unexpected WebSocket frame")
        try:
            response = json.loads(payload.decode("utf-8"))
        except (UnicodeDecodeError, json.JSONDecodeError) as exception:
            raise FrecencyControlError("Dikciz WebSocket response is not JSON") from exception
        if not isinstance(response, dict):
            raise FrecencyControlError("Dikciz WebSocket response is not an object")
        return response


def send_websocket_json(connection: socket.socket, message: dict[str, Any]) -> None:
    encoded = json.dumps(message, separators=(",", ":"), ensure_ascii=False).encode("utf-8")
    send_websocket_frame(connection, FRAME_OPCODE_TEXT, encoded)


def command_response_timeout(
    arguments: argparse.Namespace,
    command_type: str,
    fields: dict[str, Any],
) -> float:
    timeout = arguments.timeout_seconds
    hardware = LONG_RUNNING_COMMAND_TIMEOUTS.get(command_type)
    if hardware is not None:
        field, default = hardware
        milliseconds = fields.get(field, default)
        if type(milliseconds) is int and 0 <= milliseconds <= MAXIMUM_LONG_RUNNING_TIMEOUT_MILLISECONDS:
            return max(timeout, milliseconds / MILLISECONDS_PER_SECOND + SHELL_RESPONSE_MARGIN_SECONDS)
        return timeout
    if command_type != TYPE_SHELL:
        return timeout
    milliseconds = fields.get(KEY_TIMEOUT_MILLISECONDS, DEFAULT_SHELL_TIMEOUT_MILLISECONDS)
    if type(milliseconds) is not int or not 1 <= milliseconds <= MAXIMUM_SHELL_TIMEOUT_MILLISECONDS:
        return timeout
    return max(timeout, milliseconds / MILLISECONDS_PER_SECOND + SHELL_RESPONSE_MARGIN_SECONDS)


def receive_websocket_response(
    connection: socket.socket,
    request_id: str,
    timeout_seconds: float = RESPONSE_TIMEOUT_SECONDS,
) -> dict[str, Any]:
    deadline = time.monotonic() + timeout_seconds
    while time.monotonic() < deadline:
        connection.settimeout(max(deadline - time.monotonic(), 0.001))
        response = receive_websocket_json(connection)
        if response.get(KEY_TYPE) == TYPE_EVENT:
            continue
        if response.get(KEY_REQUEST_ID) != request_id:
            raise FrecencyControlError("Dikciz WebSocket response has an unexpected request ID")
        return response
    raise FrecencyControlError("Dikciz did not return a response in time")


def start_websocket_session(arguments: argparse.Namespace) -> socket.socket:
    try:
        connection = socket.create_connection(
            (arguments.host, arguments.port),
            timeout=arguments.timeout_seconds,
        )
        connection.settimeout(arguments.timeout_seconds)
    except OSError as exception:
        raise FrecencyControlError("could not connect to the Dikciz WebSocket") from exception
    try:
        perform_websocket_handshake(
            connection,
            arguments.host,
            arguments.port,
            remote_authorization(arguments),
        )
        request_id = str(uuid.uuid4())
        send_websocket_json(
            connection,
            {
                KEY_REQUEST_ID: request_id,
                KEY_TYPE: TYPE_HELLO,
                KEY_PROTOCOL_VERSION: PROTOCOL_VERSION,
            },
        )
        response = receive_websocket_response(connection, request_id)
        if response.get(KEY_TYPE) != TYPE_HELLO:
            raise RemoteControlError(response)
        return connection
    except (FrecencyControlError, OSError):
        connection.close()
        raise


def emit_stream_event(arguments: argparse.Namespace, envelope: dict[str, Any]) -> None:
    if not getattr(arguments, "stream_raw", False):
        emit_json(envelope, pretty=False)
        return
    event = envelope.get(KEY_RESULT, envelope.get(KEY_PARAMS, {}).get(KEY_DATA, {}))
    encoded = event.get(KEY_STREAM_OUTPUT)
    if encoded is None:
        return
    try:
        data = base64.b64decode(encoded, validate=True)
    except (TypeError, ValueError, binascii.Error) as exception:
        raise FrecencyControlError("invalid shell stream output encoding") from exception
    sys.stdout.buffer.write(data)
    sys.stdout.buffer.flush()


def sse_messages(response: http.client.HTTPResponse) -> Iterator[dict[str, Any]]:
    data_lines: list[str] = []
    data_size = 0
    while True:
        line = response.readline(MAXIMUM_STREAM_EVENT_BYTES + 1)
        if len(line) > MAXIMUM_STREAM_EVENT_BYTES:
            raise FrecencyControlError("oversized shell stream event")
        if not line:
            raise FrecencyControlError("shell stream closed without a completion event")
        try:
            text = line.decode("utf-8").rstrip("\r\n")
        except UnicodeDecodeError as exception:
            raise FrecencyControlError("invalid shell stream UTF-8") from exception
        if text.startswith("data:"):
            value = text[5:]
            if value.startswith(" "):
                value = value[1:]
            data_lines.append(value)
            data_size += len(line)
            if data_size > MAXIMUM_STREAM_EVENT_BYTES:
                raise FrecencyControlError("oversized shell stream event")
            continue
        if text or not data_lines:
            continue
        try:
            message = json.loads("\n".join(data_lines))
        except json.JSONDecodeError as exception:
            raise FrecencyControlError("invalid shell stream JSON") from exception
        if not isinstance(message, dict):
            raise FrecencyControlError("shell stream event is not an object")
        data_lines = []
        data_size = 0
        yield message


def call_websocket(arguments: argparse.Namespace) -> dict[str, Any]:
    command_arguments = parse_json_object(arguments.arguments)
    reject_websocket_envelope_arguments(command_arguments)
    with start_websocket_session(arguments) as connection:
        request_id = str(uuid.uuid4())
        message = {KEY_REQUEST_ID: request_id, KEY_TYPE: arguments.command_type}
        message.update(command_arguments)
        send_websocket_json(connection, message)
        response = receive_websocket_response(
            connection, request_id,
            command_response_timeout(arguments, arguments.command_type, command_arguments),
        )
        if arguments.command_type == TYPE_SHELL_STREAM and response.get(KEY_TYPE) == TYPE_RESULT:
            emit_stream_event(arguments, response)
            connection.settimeout(arguments.timeout_seconds)
            while True:
                event = receive_websocket_json(connection)
                if event.get(KEY_TYPE) == TYPE_EVENT:
                    continue
                if event.get(KEY_REQUEST_ID) != request_id or event.get(KEY_TYPE) != TYPE_SHELL_STREAM_EVENT:
                    raise FrecencyControlError("unexpected shell stream response")
                if event.get(KEY_RESULT, {}).get(KEY_STREAM_EVENT) == KEY_STREAM_COMPLETE:
                    response = {**event, KEY_TYPE: TYPE_RESULT}
                    break
                emit_stream_event(arguments, event)
    if response.get(KEY_TYPE) == TYPE_ERROR:
        raise RemoteControlError(response)
    if response.get(KEY_TYPE) != TYPE_RESULT:
        raise FrecencyControlError("Dikciz returned an invalid WebSocket command response")
    return response


def http_command(
    arguments: argparse.Namespace,
    command_type: str,
    fields: dict[str, Any],
) -> dict[str, Any]:
    reject_websocket_envelope_arguments(fields)
    request_id = str(uuid.uuid4())
    message = {KEY_REQUEST_ID: request_id, KEY_TYPE: command_type, **fields}
    headers = {HEADER_CONTENT_TYPE: MIME_TYPE_JSON}
    authorization = remote_authorization(arguments)
    if authorization is not None:
        headers[HEADER_AUTHORIZATION] = authorization
    connection = http.client.HTTPConnection(
        arguments.host,
        arguments.port,
        timeout=command_response_timeout(arguments, command_type, fields),
    )
    try:
        connection.request(HTTP_METHOD_POST, HTTP_COMMAND_PATH, body=encode_json(message), headers=headers)
        response = connection.getresponse()
        if response.status == HTTP_STATUS_OK and response.getheader(HEADER_CONTENT_TYPE, "").split(";", 1)[0] == MIME_TYPE_EVENT_STREAM:
            for event in sse_messages(response):
                if event.get(KEY_REQUEST_ID) != request_id:
                    raise FrecencyControlError("unexpected HTTP shell stream request ID")
                if event.get(KEY_RESULT, {}).get(KEY_STREAM_EVENT) == KEY_STREAM_COMPLETE:
                    return {**event, KEY_TYPE: TYPE_RESULT}
                emit_stream_event(arguments, event)
        raw_body = response.read(MAXIMUM_HTTP_RESPONSE_BYTES + 1)
    except (OSError, http.client.HTTPException) as exception:
        raise FrecencyControlError("could not complete the Dikciz HTTP command") from exception
    finally:
        connection.close()
    if len(raw_body) > MAXIMUM_HTTP_RESPONSE_BYTES:
        raise FrecencyControlError("Dikciz HTTP response exceeds the supported size")
    try:
        body = json.loads(raw_body.decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError) as exception:
        raise FrecencyControlError("Dikciz HTTP response is not JSON") from exception
    if not isinstance(body, dict):
        raise FrecencyControlError("Dikciz HTTP response is not an object")
    if response.status != HTTP_STATUS_OK or body.get(KEY_TYPE) == TYPE_ERROR:
        raise RemoteControlError(body)
    if (
        body.get(KEY_REQUEST_ID) != request_id
        or body.get(KEY_TYPE) != TYPE_RESULT
        or not isinstance(body.get(KEY_RESULT), dict)
    ):
        raise FrecencyControlError("Dikciz returned an invalid HTTP command response")
    return body


def call_http(arguments: argparse.Namespace) -> dict[str, Any]:
    return http_command(arguments, arguments.command_type, parse_json_object(arguments.arguments))


def upload_file(arguments: argparse.Namespace) -> dict[str, Any]:
    offset = 0
    checksum = hashlib.sha256()
    with arguments.local_path.open("rb") as source:
        while True:
            data = source.read(FILE_CHUNK_BYTES)
            if not data and offset:
                break
            response = http_command(
                arguments,
                TYPE_FILE_WRITE,
                {
                    KEY_PATH: arguments.remote_path,
                    KEY_DATA_BASE64: base64.b64encode(data).decode("ascii"),
                    KEY_OFFSET: offset,
                    KEY_OVERWRITE: arguments.overwrite if offset == 0 else False,
                },
            )[KEY_RESULT]
            if response.get(KEY_BYTES_WRITTEN) != len(data) or response.get(KEY_NEXT_OFFSET) != offset + len(data):
                raise FrecencyControlError("Dikciz did not acknowledge the complete upload chunk")
            checksum.update(data)
            offset += len(data)
            if not data:
                break
    LOGGER.info("Dikciz file upload completed", extra={"operation": arguments.operation})
    return {KEY_PATH: arguments.remote_path, "bytes": offset, KEY_SHA256: checksum.hexdigest()}


def download_file(arguments: argparse.Namespace) -> dict[str, Any]:
    offset = 0
    checksum = hashlib.sha256()
    mode = "wb" if arguments.overwrite else "xb"
    with arguments.local_path.open(mode) as destination:
        while True:
            response = http_command(
                arguments,
                TYPE_FILE_READ,
                {KEY_PATH: arguments.remote_path, KEY_OFFSET: offset, KEY_LIMIT: FILE_CHUNK_BYTES},
            )[KEY_RESULT]
            try:
                data = base64.b64decode(response[KEY_DATA_BASE64], validate=True)
            except (KeyError, TypeError, ValueError, binascii.Error) as exception:
                raise FrecencyControlError("Dikciz returned an invalid download chunk") from exception
            if (
                len(data) > FILE_CHUNK_BYTES
                or response.get(KEY_BYTES_READ) != len(data)
                or response.get(KEY_NEXT_OFFSET) != offset + len(data)
            ):
                raise FrecencyControlError("Dikciz returned inconsistent download metadata")
            destination.write(data)
            checksum.update(data)
            offset += len(data)
            if response.get(KEY_EOF) is True:
                break
            if not data or response.get(KEY_EOF) is not False:
                raise FrecencyControlError("Dikciz returned an invalid download continuation")
    LOGGER.info("Dikciz file download completed", extra={"operation": arguments.operation})
    return {KEY_PATH: str(arguments.local_path), "bytes": offset, KEY_SHA256: checksum.hexdigest()}


def watch_websocket_events(arguments: argparse.Namespace) -> int:
    emitted_count = 0
    with start_websocket_session(arguments) as connection:
        connection.settimeout(arguments.idle_timeout_seconds or None)
        while arguments.count == 0 or emitted_count < arguments.count:
            response = receive_websocket_json(connection)
            if response.get(KEY_TYPE) != TYPE_EVENT:
                continue
            emit_json(response, pretty=False)
            emitted_count += 1
    return 0


def encode_json(value: dict[str, Any]) -> bytes:
    encoded = json.dumps(value, separators=(",", ":"), ensure_ascii=False).encode("utf-8")
    if len(encoded) > MAXIMUM_FRAME_BYTES:
        raise FrecencyControlError("MCP request exceeds the supported size")
    return encoded


def mcp_headers(
    session_id: str | None = None,
    authorization: str | None = None,
) -> dict[str, str]:
    headers = {
        HEADER_ACCEPT: f"{MIME_TYPE_JSON}, {MIME_TYPE_EVENT_STREAM}",
        HEADER_CONTENT_TYPE: MIME_TYPE_JSON,
        HEADER_ORIGIN: ORIGIN_LOCAL,
    }
    if session_id is not None:
        headers[HEADER_MCP_PROTOCOL_VERSION] = MCP_PROTOCOL_VERSION
        headers[HEADER_MCP_SESSION_ID] = session_id
    if authorization is not None:
        headers[HEADER_AUTHORIZATION] = authorization
    return headers


def mcp_request(
    arguments: argparse.Namespace,
    message: dict[str, Any],
    headers: dict[str, str],
    expected_status: int,
) -> tuple[dict[str, str], dict[str, Any] | None]:
    parameters = message.get(KEY_PARAMS, {})
    tool = parameters.get(KEY_NAME)
    command_type = TYPE_SHELL if tool == TOOL_SHELL else LONG_RUNNING_MCP_COMMANDS.get(tool, "")
    fields = parameters.get(KEY_ARGUMENTS, {})
    connection = http.client.HTTPConnection(
        arguments.host,
        arguments.port,
        timeout=command_response_timeout(arguments, command_type, fields),
    )
    try:
        connection.request(
            HTTP_METHOD_POST,
            MCP_PATH,
            body=encode_json(message),
            headers=headers,
        )
        response = connection.getresponse()
        response_headers = {name.lower(): value for name, value in response.getheaders()}
        if response.status == expected_status and response.getheader(HEADER_CONTENT_TYPE, "").split(";", 1)[0] == MIME_TYPE_EVENT_STREAM:
            for event in sse_messages(response):
                if KEY_ID in event:
                    if event.get(KEY_ID) != message.get(KEY_ID):
                        raise FrecencyControlError("unexpected MCP shell stream request ID")
                    return response_headers, event
                emit_stream_event(arguments, event)
        raw_body = response.read(MAXIMUM_HTTP_RESPONSE_BYTES + 1)
    except (OSError, http.client.HTTPException) as exception:
        raise FrecencyControlError("could not complete the Dikciz MCP request") from exception
    finally:
        connection.close()
    if len(raw_body) > MAXIMUM_HTTP_RESPONSE_BYTES:
        raise FrecencyControlError("Dikciz MCP response exceeds the supported size")
    if response.status != expected_status:
        raise FrecencyControlError("Dikciz MCP returned an unexpected HTTP status")
    if not raw_body:
        return response_headers, None
    try:
        body = json.loads(raw_body.decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError) as exception:
        raise FrecencyControlError("Dikciz MCP response is not JSON") from exception
    if not isinstance(body, dict):
        raise FrecencyControlError("Dikciz MCP response is not an object")
    return response_headers, body


def require_mcp_result(response: dict[str, Any], request_id: int) -> dict[str, Any]:
    if response.get(KEY_ID) != request_id:
        raise FrecencyControlError("Dikciz MCP response has an unexpected request ID")
    if "error" in response:
        raise RemoteControlError(response)
    result = response.get(KEY_RESULT)
    if not isinstance(result, dict):
        raise FrecencyControlError("Dikciz MCP response has no result object")
    if result.get(KEY_IS_ERROR) is True:
        raise RemoteControlError(result)
    return result


def close_mcp_session(
    arguments: argparse.Namespace,
    session_id: str,
    authorization: str | None,
    restarting: bool = False,
) -> None:
    connection = http.client.HTTPConnection(
        arguments.host, arguments.port, timeout=MCP_CLEANUP_TIMEOUT_SECONDS,
    )
    try:
        connection.request(HTTP_METHOD_DELETE, MCP_PATH, headers=mcp_headers(session_id, authorization))
        response = connection.getresponse()
        response.read(HANDSHAKE_MAXIMUM_BYTES)
        if response.status not in (HTTP_STATUS_NO_CONTENT, HTTP_STATUS_NOT_FOUND):
            LOGGER.warning("Dikciz MCP session cleanup rejected", extra={"status_code": response.status})
    except (OSError, http.client.HTTPException) as exception:
        # Restart closes listeners and invalidates the session after acknowledgement.
        level = logging.DEBUG if restarting else logging.WARNING
        LOGGER.log(level, "Dikciz MCP session cleanup disconnected", extra={"error_type": type(exception).__name__})
    finally:
        connection.close()


def start_mcp_session(arguments: argparse.Namespace) -> str:
    authorization = remote_authorization(arguments)
    request_id = 1
    initialize = {
        KEY_ID: request_id,
        KEY_METHOD: METHOD_INITIALIZE,
        KEY_PARAMS: {
            "capabilities": {},
            "clientInfo": {KEY_NAME: "frecency-control", "version": "1"},
            KEY_PROTOCOL_VERSION: MCP_PROTOCOL_VERSION,
        },
        "jsonrpc": JSON_RPC_VERSION,
    }
    response_headers, response = mcp_request(
        arguments,
        initialize,
        mcp_headers(authorization=authorization),
        HTTP_STATUS_OK,
    )
    if response is None:
        raise FrecencyControlError("Dikciz MCP initialization returned no response")
    result = require_mcp_result(response, request_id)
    if result.get(KEY_PROTOCOL_VERSION) != MCP_PROTOCOL_VERSION:
        raise FrecencyControlError("Dikciz MCP did not negotiate the requested protocol")
    session_id = response_headers.get(HEADER_MCP_SESSION_ID.lower())
    if not session_id:
        raise FrecencyControlError("Dikciz MCP did not return a session ID")
    initialized = {
        KEY_METHOD: METHOD_INITIALIZED,
        KEY_PARAMS: {},
        "jsonrpc": JSON_RPC_VERSION,
    }
    try:
        _, initialized_response = mcp_request(
            arguments,
            initialized,
            mcp_headers(session_id, authorization),
            HTTP_STATUS_ACCEPTED,
        )
        if initialized_response is not None:
            raise FrecencyControlError("Dikciz MCP initialization returned an unexpected body")
    except FrecencyControlError:
        close_mcp_session(arguments, session_id, authorization)
        raise
    return session_id


def call_mcp(arguments: argparse.Namespace, method: str, params: dict[str, Any]) -> dict[str, Any]:
    session_id = start_mcp_session(arguments)
    authorization = remote_authorization(arguments)
    request_id = 2
    request_params = dict(params)
    request_params["_meta"] = {
        "io.modelcontextprotocol/clientCapabilities": {},
        "io.modelcontextprotocol/protocolVersion": MCP_PROTOCOL_VERSION,
    }
    if params.get(KEY_NAME) == TOOL_SHELL_STREAM:
        request_params["_meta"]["io.modelcontextprotocol/logLevel"] = "info"
    request = {
        KEY_ID: request_id,
        KEY_METHOD: method,
        KEY_PARAMS: request_params,
        "jsonrpc": JSON_RPC_VERSION,
    }
    try:
        _, response = mcp_request(
            arguments,
            request,
            mcp_headers(session_id, authorization),
            HTTP_STATUS_OK,
        )
        if response is None:
            raise FrecencyControlError("Dikciz MCP request returned no response")
        return require_mcp_result(response, request_id)
    finally:
        close_mcp_session(arguments, session_id, authorization, params.get(KEY_NAME) in {"frecency_restart", "frecency_launcher_handoff"})


def call_mcp_tool(arguments: argparse.Namespace) -> dict[str, Any]:
    tool_arguments = parse_json_object(arguments.arguments)
    return call_mcp(
        arguments,
        METHOD_TOOLS_CALL,
        {KEY_NAME: arguments.tool, KEY_ARGUMENTS: tool_arguments},
    )


def list_mcp_tools(arguments: argparse.Namespace) -> dict[str, Any]:
    return call_mcp(arguments, METHOD_TOOLS_LIST, {})


def png_base64_from_result(response: dict[str, Any]) -> str:
    result = response.get(KEY_RESULT)
    if not isinstance(result, dict):
        raise FrecencyControlError("Screenshot response has no result")
    png_base64 = result.get(KEY_PNG_BASE64)
    if not isinstance(png_base64, str):
        raise FrecencyControlError("Response has no PNG image")
    return png_base64


def png_base64_from_mcp(response: dict[str, Any]) -> str:
    content = response.get(KEY_CONTENT)
    if not isinstance(content, list):
        raise FrecencyControlError("MCP screenshot response has no image content")
    for item in content:
        if not isinstance(item, dict):
            continue
        if item.get(KEY_MIME_TYPE) != MIME_TYPE_PNG:
            continue
        png_base64 = item.get(KEY_DATA)
        if isinstance(png_base64, str):
            return png_base64
    raise FrecencyControlError("MCP response has no PNG image")


def write_png(png_base64: str, path: Path, overwrite: bool) -> None:
    try:
        image = base64.b64decode(png_base64, validate=True)
    except binascii.Error as exception:
        raise FrecencyControlError("Dikciz returned an invalid PNG encoding") from exception
    if not image.startswith(PNG_SIGNATURE):
        raise FrecencyControlError("Dikciz response is not a PNG image")
    path.parent.mkdir(parents=True, exist_ok=True)
    mode = "wb" if overwrite else "xb"
    try:
        with path.open(mode) as output:
            output.write(image)
    except FileExistsError as exception:
        raise FrecencyControlError("PNG output already exists. Pass --overwrite to replace it") from exception
    except OSError as exception:
        raise FrecencyControlError("could not write PNG output") from exception


def maybe_write_png(arguments: argparse.Namespace, response: dict[str, Any]) -> None:
    png_path = arguments.png_file
    if png_path is None:
        return
    if arguments.operation in ("websocket", "http"):
        png_base64 = png_base64_from_result(response)
    else:
        png_base64 = png_base64_from_mcp(response)
    write_png(png_base64, png_path, arguments.overwrite)


def pair_code_for_token(token: str) -> str:
    """Grouped pairing code for a client-made token.

    Shared with the phone and pinned by
    tests/fixtures/pairing-vectors.json: 20 Crockford base32
    characters, the first 19 carrying the first 95 bits of
    SHA-256("frecency-pair-v1\n" + token), the last the first
    5 bits of SHA-256 over those 19 characters.
    """
    digest = hashlib.sha256((PAIR_PREFIX + token).encode("utf-8")).digest()
    body = _pair_encode_bits(digest, 19)
    check = PAIR_ALPHABET[hashlib.sha256(body.encode("ascii")).digest()[0] >> 3]
    code = body + check
    return "-".join(code[index:index + 4] for index in range(0, 20, 4))


def _pair_encode_bits(data: bytes, characters: int) -> str:
    out: list[str] = []
    buffer = 0
    bits = 0
    index = 0
    while len(out) < characters:
        buffer = (buffer << 8) | data[index]
        index += 1
        bits += 8
        while bits >= 5 and len(out) < characters:
            bits -= 5
            out.append(PAIR_ALPHABET[(buffer >> bits) & 0x1F])
        buffer &= (1 << bits) - 1
    return "".join(out)


def normalize_pair_code(code: str) -> str | None:
    cleaned = "".join(
        character for character in code.upper()
        if character != "-" and not character.isspace()
    )
    if len(cleaned) != 20 or any(c not in PAIR_ALPHABET for c in cleaned):
        return None
    return cleaned


def pair_code_has_valid_check(code: str) -> bool:
    normalized = normalize_pair_code(code)
    if normalized is None:
        return False
    body = normalized[:19]
    check = PAIR_ALPHABET[hashlib.sha256(body.encode("ascii")).digest()[0] >> 3]
    return normalized[19] == check


def _new_pair_token() -> str:
    token_id = secrets.token_bytes(8).hex()
    secret = base64.urlsafe_b64encode(secrets.token_bytes(32)).decode("ascii").rstrip("=")
    return f"dkt1.{token_id}.{secret}"


def _probe_paired(arguments: argparse.Namespace, expected_id: str) -> bool:
    """One authenticated MCP probe; True only for our own id."""
    probe = argparse.Namespace(**vars(arguments))
    probe.timeout_seconds = min(
        float(getattr(arguments, "timeout_seconds", PAIR_PROBE_TIMEOUT_SECONDS)),
        PAIR_PROBE_TIMEOUT_SECONDS,
    )
    try:
        result = call_mcp(
            probe,
            METHOD_TOOLS_CALL,
            {KEY_NAME: TOOL_REMOTE_ACCESS_INFO, KEY_ARGUMENTS: {}},
        )
    except (FrecencyControlError, OSError):
        return False
    structured = result.get("structuredContent")
    if not isinstance(structured, dict):
        content = result.get(KEY_CONTENT)
        structured = {}
        if isinstance(content, list):
            for item in content:
                if isinstance(item, dict) and isinstance(item.get("text"), str):
                    try:
                        parsed = json.loads(item["text"])
                    except json.JSONDecodeError:
                        continue
                    if isinstance(parsed, dict):
                        structured = parsed
                        break
    return structured.get(KEY_ID) == expected_id


def pair_client(arguments: argparse.Namespace) -> int:
    """Create a token file, show its code, wait to connect.

    Refuses to overwrite an existing token file. The token is
    never printed or logged. If the client does not connect
    within ten minutes, whatever the cause, the file created
    here is deleted and the owner is told to run pair again.
    """
    token_file = Path(arguments.token_file).expanduser()
    if token_file.exists() or token_file.is_symlink():
        raise FrecencyControlError(
            "token file already exists; refusing to overwrite it",
        )
    token = _new_pair_token()
    expected_id = token.split(".")[1]
    token_file.parent.mkdir(parents=True, exist_ok=True)
    try:
        descriptor = os.open(
            token_file, os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o600,
        )
    except FileExistsError as exception:
        raise FrecencyControlError(
            "token file already exists; refusing to overwrite it",
        ) from exception
    # Capture the created file's identity from the descriptor
    # before writing anything: cleanup after a failed write
    # must still know which file is ours, and a path stat
    # after the write could name a replacement file a racer
    # swapped in, which cleanup would then delete.
    created_identity: tuple[int, int] | None = None
    descriptor_owned = True
    write_completed = False
    connected = False
    try:
        created_stat = os.fstat(descriptor)
        created_identity = (created_stat.st_dev, created_stat.st_ino)
        # Belt and braces if the umask left wider bits than
        # the 0600 requested at creation; fchmod acts on the
        # file we created, never on a swapped-in path.
        os.fchmod(descriptor, 0o600)
        descriptor_owned = False
        with os.fdopen(descriptor, "w", encoding="utf-8") as output:
            output.write(token + "\n")
            output.flush()
            os.fsync(output.fileno())
        write_completed = True
        sys.stdout.write(
            "Type this code on the phone: Settings, Remote access, "
            "Connect a client.\n"
            f"{pair_code_for_token(token)}\n"
            "Waiting for the phone to connect this client. "
            "The code is not a secret; the token file is.\n",
        )
        sys.stdout.flush()
        arguments.pair_token = token
        deadline = time.monotonic() + PAIR_WAIT_SECONDS
        poll_seconds = PAIR_POLL_SECONDS
        while True:
            if _probe_paired(arguments, expected_id):
                connected = True
                break
            remaining = deadline - time.monotonic()
            if remaining <= 0:
                break
            time.sleep(min(poll_seconds, remaining))
            poll_seconds = min(
                poll_seconds * 2, PAIR_POLL_MAX_SECONDS,
            )
    except KeyboardInterrupt:
        connected = False
    finally:
        arguments.pair_token = None
        if descriptor_owned:
            try:
                os.close(descriptor)
            except OSError:
                pass
        if not connected and created_identity is not None:
            try:
                stat = token_file.stat()
                if (stat.st_dev, stat.st_ino) == created_identity and (
                    # Inode numbers are reused: a replacement
                    # file can carry our identity. When the
                    # write completed, also require our exact
                    # contents before deleting. A failed write
                    # leaves a partial secret that must still
                    # be removed on identity alone.
                    not write_completed
                    or token_file.read_text(encoding="utf-8")
                    == token + "\n"
                ):
                    token_file.unlink()
            except OSError:
                pass
    if connected:
        sys.stdout.write(f"Connected, id ends {expected_id[-4:]}\n")
        return EXIT_SUCCESS
    sys.stdout.write("Not connected. Run pair again.\n")
    return EXIT_CLIENT_FAILURE



def add_connection_arguments(
    parser: argparse.ArgumentParser,
    default_port: int,
) -> None:
    parser.add_argument("--host", default=DEFAULT_HOST)
    parser.add_argument("--port", default=default_port, type=parse_port)
    parser.add_argument(
        "--timeout-seconds",
        default=DEFAULT_TIMEOUT_SECONDS,
        type=parse_positive_timeout,
    )
    parser.add_argument("--log-file", default=DEFAULT_LOG_PATH, type=Path)
    parser.add_argument(
        "--bearer-token-env",
        default=DEFAULT_BEARER_TOKEN_ENV,
        help="environment variable containing the phone-configured remote bearer password",
    )


def add_png_arguments(parser: argparse.ArgumentParser) -> None:
    parser.add_argument("--png-file", type=Path)
    parser.add_argument("--overwrite", action="store_true")


def parse_arguments() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description=__doc__)
    subparsers = parser.add_subparsers(dest="operation", required=True)

    websocket = subparsers.add_parser("websocket", help="send one WebSocket command")
    websocket.add_argument("command_type")
    websocket.add_argument("--arguments", default="{}")
    websocket.add_argument("--pretty", action="store_true")
    websocket.add_argument("--stream-raw", action="store_true", help="write streaming command output as bytes")
    add_png_arguments(websocket)
    add_connection_arguments(websocket, DEFAULT_WEBSOCKET_PORT)

    http = subparsers.add_parser("http", help="send one HTTP command without an MCP session")
    http.add_argument("command_type")
    http.add_argument("--arguments", default="{}")
    http.add_argument("--pretty", action="store_true")
    http.add_argument("--stream-raw", action="store_true", help="write streaming command output as bytes")
    add_png_arguments(http)
    add_connection_arguments(http, DEFAULT_MCP_PORT)

    for operation in ("upload", "download"):
        transfer = subparsers.add_parser(operation, help=operation + " a binary file through HTTP")
        if operation == "upload":
            transfer.add_argument("local_path", type=Path)
            transfer.add_argument("remote_path")
        else:
            transfer.add_argument("remote_path")
            transfer.add_argument("local_path", type=Path)
        transfer.add_argument("--overwrite", action="store_true")
        transfer.add_argument("--pretty", action="store_true")
        add_connection_arguments(transfer, DEFAULT_MCP_PORT)

    events = subparsers.add_parser("events", help="stream persistent WebSocket events as JSON Lines")
    events.add_argument("--count", default=0, type=parse_nonnegative_count)
    add_connection_arguments(events, DEFAULT_WEBSOCKET_PORT)
    events.add_argument(
        "--idle-timeout-seconds",
        default=DEFAULT_EVENT_IDLE_TIMEOUT_SECONDS,
        type=parse_nonnegative_timeout,
    )

    mcp = subparsers.add_parser("mcp", help="call one MCP tool")
    mcp.add_argument("tool")
    mcp.add_argument("--arguments", default="{}")
    mcp.add_argument("--pretty", action="store_true")
    mcp.add_argument("--stream-raw", action="store_true", help="write streaming command output as bytes")
    add_png_arguments(mcp)
    add_connection_arguments(mcp, DEFAULT_MCP_PORT)

    mcp_tools = subparsers.add_parser("mcp-tools", help="list MCP tools")
    mcp_tools.add_argument("--pretty", action="store_true")
    add_connection_arguments(mcp_tools, DEFAULT_MCP_PORT)

    resources = subparsers.add_parser("mcp-resources", help="list one page of MCP documentation resources")
    resources.add_argument("--cursor", help="nextCursor from the previous resource page")
    resources.add_argument("--pretty", action="store_true")
    add_connection_arguments(resources, DEFAULT_MCP_PORT)

    resource_read = subparsers.add_parser("mcp-read", help="read one MCP documentation section")
    resource_read.add_argument("uri")
    resource_read.add_argument("--pretty", action="store_true")
    add_connection_arguments(resource_read, DEFAULT_MCP_PORT)

    pair = subparsers.add_parser(
        "pair",
        help="create a token file and connect it by typing its code on the phone",
    )
    pair.add_argument(
        "--token-file", required=True, type=Path,
        help="new token file to create with mode 0600; never overwritten",
    )
    add_connection_arguments(pair, DEFAULT_MCP_PORT)

    arguments = parser.parse_args()
    if getattr(arguments, "stream_raw", False):
        is_stream = (
            arguments.operation in ("websocket", "http") and arguments.command_type == TYPE_SHELL_STREAM
        ) or (arguments.operation == "mcp" and arguments.tool == TOOL_SHELL_STREAM)
        if not is_stream:
            parser.error("--stream-raw requires shellStream or frecency_shell_stream")
    return arguments


def stream_exit_status(arguments: argparse.Namespace, response: dict[str, Any]) -> int:
    result = response.get("structuredContent", response.get(KEY_RESULT, {}))
    if result.get(KEY_STREAM_EVENT) != KEY_STREAM_COMPLETE:
        return EXIT_SUCCESS
    if result.get("state") not in ("exited", "cancelled"):
        return EXIT_REMOTE_REJECTION
    if result.get("state") == "cancelled":
        return EXIT_SUCCESS
    exit_code = result.get("exitCode")
    if arguments.stream_raw and type(exit_code) is int and exit_code != 0:
        return exit_code if 0 < exit_code < 256 else EXIT_CLIENT_FAILURE
    return EXIT_SUCCESS


def main() -> int:
    arguments = parse_arguments()
    try:
        configure_logging(arguments.log_file)
    except OSError:
        sys.stderr.write("frecency-control: could not configure diagnostics\n")
        return EXIT_CLIENT_FAILURE
    try:
        if arguments.operation == "websocket":
            response = call_websocket(arguments)
            maybe_write_png(arguments, response)
            if not arguments.stream_raw:
                emit_json(response, arguments.pretty)
            return stream_exit_status(arguments, response)
        if arguments.operation == "http":
            response = call_http(arguments)
            maybe_write_png(arguments, response)
            if not arguments.stream_raw:
                emit_json(response, arguments.pretty)
            return stream_exit_status(arguments, response)
        if arguments.operation == "upload":
            emit_json(upload_file(arguments), arguments.pretty)
            return EXIT_SUCCESS
        if arguments.operation == "download":
            emit_json(download_file(arguments), arguments.pretty)
            return EXIT_SUCCESS
        if arguments.operation == "events":
            return watch_websocket_events(arguments)
        if arguments.operation == "mcp":
            response = call_mcp_tool(arguments)
            maybe_write_png(arguments, response)
            if not arguments.stream_raw:
                emit_json(response, arguments.pretty)
            return stream_exit_status(arguments, response)
        if arguments.operation == "mcp-tools":
            emit_json(list_mcp_tools(arguments), arguments.pretty)
            return EXIT_SUCCESS
        if arguments.operation == "mcp-resources":
            params = {} if arguments.cursor is None else {"cursor": arguments.cursor}
            emit_json(call_mcp(arguments, METHOD_RESOURCES_LIST, params), arguments.pretty)
            return EXIT_SUCCESS
        if arguments.operation == "pair":
            return pair_client(arguments)
        if arguments.operation == "mcp-read":
            emit_json(call_mcp(arguments, METHOD_RESOURCES_READ, {"uri": arguments.uri}), arguments.pretty)
            return EXIT_SUCCESS
        raise FrecencyControlError("unknown Dikciz control operation")
    except KeyboardInterrupt:
        LOGGER.info("Dikciz stream cancelled by client", extra={"operation": arguments.operation})
        return 130
    except RemoteControlError as exception:
        LOGGER.error(
            "Dikciz rejected control request",
            extra={"operation": arguments.operation, "error_type": type(exception).__name__},
        )
        if not getattr(arguments, "stream_raw", False):
            emit_json({"error": str(exception), "response": exception.response}, pretty=False)
        return EXIT_REMOTE_REJECTION
    except (FrecencyControlError, OSError) as exception:
        LOGGER.error(
            "Dikciz control client failed",
            extra={"operation": arguments.operation, "error_type": type(exception).__name__},
        )
        sys.stderr.write(f"frecency-control: {exception}\n")
        return EXIT_CLIENT_FAILURE


if __name__ == "__main__":
    raise SystemExit(main())
