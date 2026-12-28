"""Tests for durable bounded SQLite EventBuffer."""

from __future__ import annotations

import json
from pathlib import Path

import pytest

from app.buffer import EventBuffer
from app.models import ScanEventPayload


def _make_event(event_id: str, barcode: str) -> ScanEventPayload:
    return ScanEventPayload(
        eventId=event_id,
        sessionId="sess-1",
        barcode=barcode,
        symbology="CODE128",
        confidence=None,
        source="camera-0",
    )


def test_fifo_ordering_and_delete(tmp_path: Path) -> None:
    buf = EventBuffer(str(tmp_path / "events.db"), max_events=10)
    try:
        assert buf.enqueue(_make_event("e1", "B1")) is True
        assert buf.enqueue(_make_event("e2", "B2")) is True
        assert buf.enqueue(_make_event("e3", "B3")) is True
        assert buf.count() == 3

        batch = buf.peek_batch(limit=2)
        assert [row.event_id for row in batch] == ["e1", "e2"]
        assert json.loads(batch[0].payload_json)["barcode"] == "B1"

        buf.delete("e1")
        remaining = buf.peek_batch(limit=10)
        assert [row.event_id for row in remaining] == ["e2", "e3"]
    finally:
        buf.close()


def test_duplicate_event_id_is_ignored() -> None:
    buf = EventBuffer(":memory:", max_events=10)
    try:
        assert buf.enqueue(_make_event("dup-1", "B1")) is True
        assert buf.enqueue(_make_event("dup-1", "B1-changed")) is False
        assert buf.count() == 1
        assert json.loads(buf.peek_batch(1)[0].payload_json)["barcode"] == "B1"
    finally:
        buf.close()


def test_bounded_buffer_drops_oldest_events() -> None:
    buf = EventBuffer(":memory:", max_events=3)
    try:
        for i in range(5):
            buf.enqueue(_make_event(f"e{i}", f"B{i}"))
        assert buf.count() == 3
        assert buf.dropped_overflow_count == 2
        assert [row.event_id for row in buf.peek_batch(10)] == ["e2", "e3", "e4"]
    finally:
        buf.close()


def test_persists_across_reopen(tmp_path: Path) -> None:
    db_file = tmp_path / "nested" / "queue.db"
    first = EventBuffer(str(db_file), max_events=10)
    first.enqueue(_make_event("persist-1", "9780134685991"))
    first.close()

    second = EventBuffer(str(db_file), max_events=10)
    try:
        assert second.count() == 1
        rows = second.peek_batch(5)
        assert rows[0].event_id == "persist-1"
    finally:
        second.close()


def test_invalid_max_events_raises() -> None:
    with pytest.raises(ValueError):
        EventBuffer(":memory:", max_events=0)
