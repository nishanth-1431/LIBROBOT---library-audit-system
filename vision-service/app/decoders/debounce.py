"""Thread-safe barcode debouncer to prevent flooding Core with duplicate frame reads."""

from __future__ import annotations

import threading
import time
from collections.abc import Callable


class BarcodeDebouncer:
    """Suppresses repeated detections of the same barcode within a configurable cooldown window."""

    def __init__(
        self,
        window_seconds: float,
        clock: Callable[[], float] = time.monotonic,
    ) -> None:
        if window_seconds < 0:
            raise ValueError("window_seconds must be >= 0")
        self._window_seconds = window_seconds
        self._clock = clock
        self._lock = threading.Lock()
        self._last_seen: dict[str, float] = {}

    def should_emit(self, barcode: str) -> bool:
        """Return True if this barcode should be emitted now, False if suppressed."""
        if not barcode:
            return False
        now = self._clock()
        with self._lock:
            self._prune(now)
            previous = self._last_seen.get(barcode)
            if previous is not None and (now - previous) < self._window_seconds:
                return False
            self._last_seen[barcode] = now
            return True

    def reset(self) -> None:
        """Clear all remembered barcodes (called when switching or clearing audit sessions)."""
        with self._lock:
            self._last_seen.clear()

    def _prune(self, now: float) -> None:
        """Drop expired entries so memory remains bounded over long audit runs."""
        if self._window_seconds <= 0:
            self._last_seen.clear()
            return
        cutoff = now - self._window_seconds
        expired = [code for code, seen_at in self._last_seen.items() if seen_at <= cutoff]
        for code in expired:
            del self._last_seen[code]
