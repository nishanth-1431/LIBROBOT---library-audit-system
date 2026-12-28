"""Resilient HTTP publisher that delivers buffered scan events to Spring Boot Core in order."""

from __future__ import annotations

import logging
import threading
import time
import uuid
from collections.abc import Callable
from datetime import UTC, datetime

import httpx

from app.buffer import EventBuffer
from app.models import BarcodeDetection, PublisherStats, ScanEventPayload

logger = logging.getLogger(__name__)

_SCAN_EVENTS_PATH = "/api/v1/internal/scan-events"
_PERMANENT_CLIENT_ERRORS = {400, 404, 409, 422}


def build_scan_event(
    *,
    session_id: str,
    detection: BarcodeDetection,
    source: str,
) -> ScanEventPayload:
    """Construct a contract-compliant ScanEventPayload from a decoded barcode."""
    return ScanEventPayload(
        eventId=str(uuid.uuid4()),
        sessionId=session_id,
        barcode=detection.value,
        symbology=detection.symbology,
        confidence=detection.confidence,
        capturedAt=datetime.now(UTC).isoformat().replace("+00:00", "Z"),
        source=source,
        ocr=None,
        colorHint=None,
    )


class ScanEventPublisher:
    """Drains the durable EventBuffer to Core with timeout, retry, backoff, and FIFO ordering."""

    def __init__(
        self,
        *,
        buffer: EventBuffer,
        core_url: str,
        agent_api_key: str | None = None,
        timeout_seconds: float = 3.0,
        max_retries: int = 3,
        backoff_base_seconds: float = 0.5,
        backoff_max_seconds: float = 15.0,
        poll_interval_seconds: float = 0.5,
        batch_size: int = 20,
        client: httpx.Client | None = None,
        sleep_fn: Callable[[float], None] = time.sleep,
    ) -> None:
        self._buffer = buffer
        self._endpoint = core_url.rstrip("/") + _SCAN_EVENTS_PATH
        self._agent_api_key = agent_api_key.strip() if agent_api_key else None
        self._max_retries = max_retries
        self._backoff_base = backoff_base_seconds
        self._backoff_max = backoff_max_seconds
        self._poll_interval = poll_interval_seconds
        self._batch_size = batch_size
        self._sleep = sleep_fn

        self._owns_client = client is None
        self._client = client or httpx.Client(timeout=timeout_seconds)

        self._stats_lock = threading.Lock()
        self._sent_events = 0
        self._failed_attempts = 0
        self._rejected_events = 0
        self._last_error: str | None = None

        self._wake_event = threading.Event()
        self._stop_event = threading.Event()
        self._thread: threading.Thread | None = None

    def enqueue(self, event: ScanEventPayload) -> bool:
        """Store event in the write-ahead SQLite buffer and wake the publisher thread."""
        inserted = self._buffer.enqueue(event)
        if inserted:
            self._wake_event.set()
        return inserted

    def start(self) -> None:
        """Start background replay worker."""
        if self._thread is not None and self._thread.is_alive():
            return
        self._stop_event.clear()
        self._thread = threading.Thread(target=self._run, name="scan-publisher", daemon=True)
        self._thread.start()

    def stop(self, timeout: float = 3.0) -> None:
        """Stop background replay worker and close owned HTTP client."""
        self._stop_event.set()
        self._wake_event.set()
        if self._thread is not None:
            self._thread.join(timeout=timeout)
            self._thread = None
        if self._owns_client:
            self._client.close()

    def get_stats(self) -> PublisherStats:
        with self._stats_lock:
            return PublisherStats(
                bufferedEvents=self._buffer.count(),
                sentEvents=self._sent_events,
                failedAttempts=self._failed_attempts,
                droppedOverflowEvents=self._buffer.dropped_overflow_count,
                rejectedEvents=self._rejected_events,
                lastError=self._last_error,
            )

    def flush_once(self) -> int:
        """Attempt to deliver oldest queued events in order. Returns count acknowledged/removed."""
        batch = self._buffer.peek_batch(limit=self._batch_size)
        removed = 0
        for item in batch:
            if self._stop_event.is_set():
                break
            outcome = self._deliver_with_retries(item.event_id, item.payload_json)
            if outcome == "delivered":
                self._buffer.delete(item.event_id)
                removed += 1
                with self._stats_lock:
                    self._sent_events += 1
                    self._last_error = None
            elif outcome == "rejected":
                # Permanent client error (e.g. closed/unknown session): drop so FIFO queue flows.
                self._buffer.delete(item.event_id)
                removed += 1
                with self._stats_lock:
                    self._rejected_events += 1
            else:
                # Transient error: stop immediately to preserve strict in-order replay.
                break
        return removed

    def _deliver_with_retries(self, event_id: str, payload_json: str) -> str:
        headers = {"Content-Type": "application/json"}
        if self._agent_api_key:
            headers["X-Agent-Key"] = self._agent_api_key

        attempts = self._max_retries + 1
        for attempt in range(attempts):
            try:
                response = self._client.post(self._endpoint, content=payload_json, headers=headers)
            except httpx.HTTPError as exc:
                self._record_failure(f"{type(exc).__name__}: {exc}")
            else:
                if 200 <= response.status_code < 300:
                    return "delivered"
                if response.status_code in _PERMANENT_CLIENT_ERRORS:
                    logger.warning(
                        "Core permanently rejected event_id=%s with HTTP %d: %s",
                        event_id,
                        response.status_code,
                        response.text[:200],
                    )
                    self._record_error_only(f"HTTP {response.status_code}")
                    return "rejected"
                self._record_failure(f"HTTP {response.status_code}")

            if attempt < attempts - 1 and not self._stop_event.is_set():
                delay = min(self._backoff_max, self._backoff_base * (2**attempt))
                self._sleep(delay)

        return "retry_later"

    def _record_failure(self, message: str) -> None:
        with self._stats_lock:
            self._failed_attempts += 1
            self._last_error = message

    def _record_error_only(self, message: str) -> None:
        with self._stats_lock:
            self._last_error = message

    def _run(self) -> None:
        while not self._stop_event.is_set():
            try:
                if self._buffer.count() > 0:
                    removed = self.flush_once()
                    if removed > 0 and self._buffer.count() > 0:
                        continue
            except Exception:
                logger.exception("Unexpected error in publisher replay loop")
            self._wake_event.wait(timeout=self._poll_interval)
            self._wake_event.clear()
