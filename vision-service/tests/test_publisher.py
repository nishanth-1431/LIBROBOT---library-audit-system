"""Tests for ScanEventPublisher retries, FIFO replay, auth header, and JSON schema contract."""

from __future__ import annotations

import json
from pathlib import Path

import httpx
import jsonschema

from app.buffer import EventBuffer
from app.models import BarcodeDetection
from app.publisher import ScanEventPublisher, build_scan_event

REPO_ROOT = Path(__file__).resolve().parents[2]
SCAN_EVENT_SCHEMA_PATH = REPO_ROOT / "docs" / "scan-event.schema.json"


def _det(barcode: str) -> BarcodeDetection:
    return BarcodeDetection(value=barcode, symbology="CODE128", confidence=None, bbox=(1, 2, 3, 4))


def test_payload_matches_shared_json_schema() -> None:
    schema = json.loads(SCAN_EVENT_SCHEMA_PATH.read_text(encoding="utf-8"))
    event = build_scan_event(
        session_id="550e8400-e29b-41d4-a716-446655440000",
        detection=_det("9780134685991"),
        source="camera-0",
    )
    payload = event.model_dump()
    jsonschema.validate(instance=payload, schema=schema)
    assert payload["ocr"] is None
    assert payload["colorHint"] is None


def test_buffers_when_core_down_and_replays_in_strict_order() -> None:
    core_up = False
    received: list[str] = []
    sleeps: list[float] = []

    def handler(request: httpx.Request) -> httpx.Response:
        assert request.url.path == "/api/v1/internal/scan-events"
        if not core_up:
            return httpx.Response(503, json={"detail": "down"})
        body = json.loads(request.content.decode("utf-8"))
        received.append(body["barcode"])
        return httpx.Response(202, json={"duplicateEvent": False})

    buf = EventBuffer(":memory:", max_events=10)
    client = httpx.Client(transport=httpx.MockTransport(handler))
    pub = ScanEventPublisher(
        buffer=buf,
        core_url="http://core.local:8080",
        max_retries=2,
        backoff_base_seconds=0.1,
        backoff_max_seconds=0.5,
        client=client,
        sleep_fn=sleeps.append,
    )
    try:
        pub.enqueue(build_scan_event(session_id="sess-1", detection=_det("FIRST"), source="cam-0"))
        pub.enqueue(build_scan_event(session_id="sess-1", detection=_det("SECOND"), source="cam-0"))

        # Core down: stops at FIRST to preserve order, both stay in buffer.
        assert pub.flush_once() == 0
        assert buf.count() == 2
        assert received == []
        assert sleeps == [0.1, 0.2]

        # Core recovers: both replay in exact FIFO order.
        core_up = True
        assert pub.flush_once() == 2
        assert buf.count() == 0
        assert received == ["FIRST", "SECOND"]
        assert pub.get_stats().sentEvents == 2
    finally:
        client.close()
        buf.close()


def test_permanent_409_drops_event_without_blocking_queue() -> None:
    received: list[str] = []

    def handler(request: httpx.Request) -> httpx.Response:
        body = json.loads(request.content.decode("utf-8"))
        if body["barcode"] == "CLOSED":
            return httpx.Response(409, json={"detail": "session closed"})
        received.append(body["barcode"])
        return httpx.Response(202, json={"duplicateEvent": False})

    buf = EventBuffer(":memory:", max_events=10)
    client = httpx.Client(transport=httpx.MockTransport(handler))
    pub = ScanEventPublisher(
        buffer=buf,
        core_url="http://core.local:8080",
        max_retries=2,
        client=client,
        sleep_fn=lambda _: None,
    )
    try:
        pub.enqueue(build_scan_event(session_id="s-old", detection=_det("CLOSED"), source="cam-0"))
        pub.enqueue(build_scan_event(session_id="s-new", detection=_det("VALID"), source="cam-0"))

        assert pub.flush_once() == 2
        assert buf.count() == 0
        assert received == ["VALID"]
        stats = pub.get_stats()
        assert stats.rejectedEvents == 1
        assert stats.sentEvents == 1
    finally:
        client.close()
        buf.close()


def test_sends_agent_key_header_only_when_configured() -> None:
    seen_headers: list[str | None] = []

    def handler(request: httpx.Request) -> httpx.Response:
        seen_headers.append(request.headers.get("X-Agent-Key"))
        return httpx.Response(202)

    client = httpx.Client(transport=httpx.MockTransport(handler))
    buf_no_key = EventBuffer(":memory:")
    pub_no_key = ScanEventPublisher(
        buffer=buf_no_key,
        core_url="http://core.local:8080",
        agent_api_key=None,
        client=client,
    )
    buf_with_key = EventBuffer(":memory:")
    pub_with_key = ScanEventPublisher(
        buffer=buf_with_key,
        core_url="http://core.local:8080",
        agent_api_key="agent-secret-token",
        client=client,
    )
    try:
        pub_no_key.enqueue(build_scan_event(session_id="s1", detection=_det("B1"), source="cam-0"))
        pub_no_key.flush_once()
        pub_with_key.enqueue(
            build_scan_event(session_id="s1", detection=_det("B2"), source="cam-0")
        )
        pub_with_key.flush_once()
        assert seen_headers == [None, "agent-secret-token"]
    finally:
        client.close()
        buf_no_key.close()
        buf_with_key.close()


def test_connect_error_keeps_event_buffered() -> None:
    def handler(_request: httpx.Request) -> httpx.Response:
        raise httpx.ConnectError("connection refused")

    buf = EventBuffer(":memory:")
    client = httpx.Client(transport=httpx.MockTransport(handler))
    pub = ScanEventPublisher(
        buffer=buf,
        core_url="http://core.local:8080",
        max_retries=1,
        client=client,
        sleep_fn=lambda _: None,
    )
    try:
        pub.enqueue(build_scan_event(session_id="s1", detection=_det("B1"), source="cam-0"))
        assert pub.flush_once() == 0
        assert buf.count() == 1
        assert pub.get_stats().failedAttempts == 2
        assert "ConnectError" in (pub.get_stats().lastError or "")
    finally:
        client.close()
        buf.close()
