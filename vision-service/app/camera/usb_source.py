"""USB webcam frame source backed by OpenCV VideoCapture (ported from legacy/backend/app.py)."""

from __future__ import annotations

import logging
import sys

import cv2
import numpy as np

from app.models import CameraConfig

logger = logging.getLogger(__name__)


class UsbCameraSource:
    """Reads BGR frames from a locally attached USB camera via OpenCV."""

    def __init__(self) -> None:
        self._capture: cv2.VideoCapture | None = None

    def open(self, config: CameraConfig) -> bool:
        """Open the configured camera index, trying DirectShow first on Windows."""
        self.release()
        backends = [cv2.CAP_DSHOW, cv2.CAP_ANY] if sys.platform.startswith("win") else [cv2.CAP_ANY]
        for backend in backends:
            cap = cv2.VideoCapture(config.index, backend)
            if cap.isOpened():
                cap.set(cv2.CAP_PROP_FRAME_WIDTH, config.width)
                cap.set(cv2.CAP_PROP_FRAME_HEIGHT, config.height)
                cap.set(cv2.CAP_PROP_BUFFERSIZE, 1)
                self._capture = cap
                logger.info(
                    "Camera opened: index=%d width=%d height=%d backend=%d",
                    config.index,
                    config.width,
                    config.height,
                    backend,
                )
                return True
            cap.release()

        logger.warning("Unable to open camera index=%d", config.index)
        return False

    def read(self) -> tuple[bool, np.ndarray | None]:
        """Read one frame from the open capture device."""
        if self._capture is None or not self._capture.isOpened():
            return False, None
        success, frame = self._capture.read()
        if not success or frame is None:
            return False, None
        return True, frame

    def is_opened(self) -> bool:
        """Return True if VideoCapture is initialized and open."""
        return self._capture is not None and self._capture.isOpened()

    def release(self) -> None:
        """Release the underlying VideoCapture safely."""
        if self._capture is not None:
            try:
                self._capture.release()
            finally:
                self._capture = None
