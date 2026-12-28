"""Bounded, durable SQLite FIFO buffer for scan events awaiting delivery to Core."""

from __future__ import annotations

import logging
import sqlite3
import threading
from dataclasses import dataclass
from datetime import UTC, datetime
from pathlib import Path

from app.models import ScanEventPayload

logger = logging.getLogger(__name__)


@dataclass(frozen=True)
class BufferedEvent:
    """Single queued event row retrieved from SQLite in FIFO order."""

    row_id: int
    event_id: str
    payload_json: str
    created_at: str


class EventBuffer:
    """Thread-safe SQLite write-ahead queue with strict FIFO replay and overflow bound."""

    def __init__(self, db_path: str, max_events: int = 10_000) -> None:
        if max_events < 1:
            raise ValueError("max_events must be >= 1")
        self._db_path = db_path
        self._max_events = max_events
        self._lock = threading.Lock()
        self._dropped_overflow = 0

        if db_path != ":memory:":
            parent = Path(db_path).parent
            if str(parent) not in ("", "."):
                parent.mkdir(parents=True, exist_ok=True)

        self._conn = sqlite3.connect(db_path, check_same_thread=False)
        self._init_schema()

    def _init_schema(self) -> None:
        with self._lock:
            self._conn.execute("PRAGMA journal_mode=WAL;")
            self._conn.execute(
                """
                CREATE TABLE IF NOT EXISTS pending_scan_events (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    event_id TEXT NOT NULL UNIQUE,
                    payload_json TEXT NOT NULL,
                    created_at TEXT NOT NULL
                )
                """
            )
            self._conn.commit()

    def enqueue(self, event: ScanEventPayload) -> bool:
        """Persist a scan event in FIFO order. Returns True if newly inserted."""
        payload_json = event.model_dump_json()
        created_at = datetime.now(UTC).isoformat().replace("+00:00", "Z")
        with self._lock:
            cursor = self._conn.execute(
                """
                INSERT OR IGNORE INTO pending_scan_events (event_id, payload_json, created_at)
                VALUES (?, ?, ?)
                """,
                (event.eventId, payload_json, created_at),
            )
            inserted = cursor.rowcount > 0
            if inserted:
                self._enforce_cap_locked()
            self._conn.commit()
            return inserted

    def _enforce_cap_locked(self) -> None:
        """Evict oldest queued events if the buffer exceeds max_events."""
        current = self._conn.execute("SELECT COUNT(*) FROM pending_scan_events").fetchone()[0]
        overflow = current - self._max_events
        if overflow > 0:
            self._conn.execute(
                """
                DELETE FROM pending_scan_events
                WHERE id IN (
                    SELECT id FROM pending_scan_events ORDER BY id ASC LIMIT ?
                )
                """,
                (overflow,),
            )
            self._dropped_overflow += overflow
            logger.warning(
                "EventBuffer exceeded max_events=%d; dropped %d oldest event(s)",
                self._max_events,
                overflow,
            )

    def peek_batch(self, limit: int = 20) -> list[BufferedEvent]:
        """Return up to `limit` oldest pending events in strict insertion order."""
        with self._lock:
            rows = self._conn.execute(
                """
                SELECT id, event_id, payload_json, created_at
                FROM pending_scan_events
                ORDER BY id ASC
                LIMIT ?
                """,
                (limit,),
            ).fetchall()
        return [
            BufferedEvent(row_id=row[0], event_id=row[1], payload_json=row[2], created_at=row[3])
            for row in rows
        ]

    def delete(self, event_id: str) -> None:
        """Remove a delivered or permanently rejected event by event_id."""
        with self._lock:
            self._conn.execute(
                "DELETE FROM pending_scan_events WHERE event_id = ?",
                (event_id,),
            )
            self._conn.commit()

    def count(self) -> int:
        with self._lock:
            return int(self._conn.execute("SELECT COUNT(*) FROM pending_scan_events").fetchone()[0])

    @property
    def dropped_overflow_count(self) -> int:
        with self._lock:
            return self._dropped_overflow

    def close(self) -> None:
        with self._lock:
            self._conn.close()
