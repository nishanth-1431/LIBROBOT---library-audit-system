"""Barcode decoding powered by OpenCV + PyZbar (ported from legacy/backend/app.py)."""

from __future__ import annotations

from typing import Protocol

import cv2
import numpy as np

from app.models import BarcodeDetection

try:
    from pyzbar.pyzbar import decode as pyzbar_decode

    _PYZBAR_IMPORT_ERROR: Exception | None = None
except Exception as exc:  # pragma: no cover - depends on native libzbar availability
    pyzbar_decode = None
    _PYZBAR_IMPORT_ERROR = exc


class InvalidImageError(ValueError):
    """Raised when uploaded bytes cannot be decoded as a valid image."""


class DecoderUnavailableError(RuntimeError):
    """Raised when PyZbar / native libzbar is unavailable at runtime."""


class BarcodeDecoder(Protocol):
    """Protocol for decoding barcodes from a BGR image array."""

    def decode_frame(self, frame: np.ndarray) -> list[BarcodeDetection]:
        """Return detected barcodes sorted right-to-left (legacy parity)."""
        ...


def decode_image_bytes(raw: bytes) -> np.ndarray:
    """Decode raw image bytes (PNG/JPEG/BMP/etc.) into an OpenCV BGR array."""
    if not raw:
        raise InvalidImageError("Uploaded image file is empty.")
    arr = np.frombuffer(raw, dtype=np.uint8)
    frame = cv2.imdecode(arr, cv2.IMREAD_COLOR)
    if frame is None:
        raise InvalidImageError("Uploaded file is not a valid readable image.")
    return frame


class PyZbarBarcodeDecoder:
    """Decodes 1D/2D barcodes from frames using grayscale PyZbar scanning."""

    def decode_frame(self, frame: np.ndarray) -> list[BarcodeDetection]:
        """Decode all barcodes in a BGR (or grayscale) numpy frame."""
        if pyzbar_decode is None:
            raise DecoderUnavailableError(
                f"PyZbar / libzbar is unavailable: {_PYZBAR_IMPORT_ERROR}"
            )
        if frame.ndim == 3:
            gray = cv2.cvtColor(frame, cv2.COLOR_BGR2GRAY)
        else:
            gray = frame

        decoded = pyzbar_decode(gray)
        # Match legacy sort order (legacy/backend/app.py:331).
        decoded = sorted(decoded, key=lambda obj: obj.rect.left, reverse=True)

        results: list[BarcodeDetection] = []
        for obj in decoded:
            value = obj.data.decode("utf-8", errors="replace").strip()
            if not value:
                continue
            symbology = str(obj.type).strip().upper() if getattr(obj, "type", None) else None
            rect = obj.rect
            bbox = (int(rect.left), int(rect.top), int(rect.width), int(rect.height))
            results.append(
                BarcodeDetection(
                    value=value[:64],
                    symbology=symbology[:32] if symbology else None,
                    # PyZbar does not expose calibrated probability confidence scores.
                    confidence=None,
                    bbox=bbox,
                )
            )
        return results
