"""Tests for BarcodeDebouncer cooldown and session reset behavior."""

from __future__ import annotations

import pytest

from app.decoders.debounce import BarcodeDebouncer


class FakeClock:
    def __init__(self, start: float = 100.0) -> None:
        self.now = start

    def __call__(self) -> float:
        return self.now

    def advance(self, seconds: float) -> None:
        self.now += seconds


def test_suppresses_repeat_within_window_and_allows_after_expiry() -> None:
    clock = FakeClock()
    debouncer = BarcodeDebouncer(window_seconds=3.0, clock=clock)

    assert debouncer.should_emit("9780134685991") is True
    clock.advance(1.5)
    assert debouncer.should_emit("9780134685991") is False
    clock.advance(1.5)
    assert debouncer.should_emit("9780134685991") is True


def test_different_barcodes_are_tracked_independently() -> None:
    clock = FakeClock()
    debouncer = BarcodeDebouncer(window_seconds=5.0, clock=clock)

    assert debouncer.should_emit("BOOK-A") is True
    assert debouncer.should_emit("BOOK-B") is True
    assert debouncer.should_emit("BOOK-A") is False
    assert debouncer.should_emit("BOOK-B") is False


def test_reset_allows_immediate_rescan() -> None:
    clock = FakeClock()
    debouncer = BarcodeDebouncer(window_seconds=10.0, clock=clock)

    assert debouncer.should_emit("BOOK-1") is True
    assert debouncer.should_emit("BOOK-1") is False
    debouncer.reset()
    assert debouncer.should_emit("BOOK-1") is True


def test_zero_window_emits_every_time_and_negative_raises() -> None:
    clock = FakeClock()
    debouncer = BarcodeDebouncer(window_seconds=0.0, clock=clock)
    assert debouncer.should_emit("BOOK-1") is True
    assert debouncer.should_emit("BOOK-1") is True
    assert debouncer.should_emit("") is False

    with pytest.raises(ValueError):
        BarcodeDebouncer(window_seconds=-0.1)
