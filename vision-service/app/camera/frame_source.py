"""Abstract frame source interface so USB, browser upload, RTSP, and handheld cameras swap cleanly."""

from __future__ import annotations

from typing import Protocol

import numpy as np

from app.models import CameraConfig


class FrameSource(Protocol):
    """Contract implemented by any camera or frame provider."""

    def open(self, config: CameraConfig) -> bool:
        """Open the frame source with the requested configuration. Returns True on success."""
        ...

    def read(self) -> tuple[bool, np.ndarray | None]:
        """Read a single BGR frame. Returns (success, frame)."""
        ...

    def is_opened(self) -> bool:
        """Return True when the underlying source is currently open and readable."""
        ...

    def release(self) -> None:
        """Release underlying camera resources safely (idempotent)."""
        ...
