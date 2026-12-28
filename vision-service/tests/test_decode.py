"""Tests for PyZbar barcode decoding against saved sample fixture images."""

from __future__ import annotations

from pathlib import Path

import cv2
import pytest

from app.decoders.barcode import (
    InvalidImageError,
    PyZbarBarcodeDecoder,
    decode_image_bytes,
    pyzbar_decode,
)

FIXTURES_DIR = Path(__file__).parent / "fixtures"


def test_decode_image_bytes_rejects_empty_and_corrupt_payload() -> None:
    with pytest.raises(InvalidImageError, match="empty"):
        decode_image_bytes(b"")

    with pytest.raises(InvalidImageError, match="valid readable image"):
        decode_image_bytes(b"not-an-image-at-all")


@pytest.mark.skipif(pyzbar_decode is None, reason="PyZbar / libzbar native library not installed")
def test_decodes_saved_code128_fixture_image() -> None:
    image_path = FIXTURES_DIR / "code128_9780134685991.png"
    assert image_path.exists(), f"Missing fixture image: {image_path}"

    frame = cv2.imread(str(image_path))
    assert frame is not None

    decoder = PyZbarBarcodeDecoder()
    detections = decoder.decode_frame(frame)
    assert len(detections) == 1
    assert detections[0].value == "9780134685991"
    assert detections[0].symbology == "CODE128"
    assert detections[0].confidence is None
    x, y, w, h = detections[0].bbox
    assert w > 0 and h > 0 and x >= 0 and y >= 0


@pytest.mark.skipif(pyzbar_decode is None, reason="PyZbar / libzbar native library not installed")
def test_blank_frame_returns_empty_list() -> None:
    import numpy as np

    blank = np.full((120, 300, 3), 255, dtype=np.uint8)
    decoder = PyZbarBarcodeDecoder()
    assert decoder.decode_frame(blank) == []
