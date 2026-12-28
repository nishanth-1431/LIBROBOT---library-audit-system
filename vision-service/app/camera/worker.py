"""Thread-safe camera capture worker with reconnect backoff and MJPEG overlay encoding."""

from __future__ import annotations

import logging
import threading

import cv2
import numpy as np

from app.camera.frame_source import FrameSource
from app.models import BarcodeDetection, CameraConfig, CameraState

logger = logging.getLogger(__name__)


def draw_detections(frame: np.ndarray, detections: list[BarcodeDetection]) -> np.ndarray:
    """Draw bounding boxes and labels (green for primary, yellow for others — legacy parity)."""
    annotated = frame.copy()
    for idx, det in enumerate(detections):
        x, y, w, h = det.bbox
        color = (0, 255, 0) if idx == 0 else (0, 255, 255)
        cv2.rectangle(annotated, (x, y), (x + w, y + h), color, 2)
        text_y = max(20, y - 10)
        cv2.putText(annotated, det.value, (x, text_y), cv2.FONT_HERSHEY_SIMPLEX, 0.8, color, 2)
    return annotated


def encode_jpeg(frame: np.ndarray) -> bytes | None:
    """Encode a BGR frame into JPEG bytes for MJPEG streaming."""
    ok, buffer = cv2.imencode(".jpg", frame)
    if not ok:
        return None
    return buffer.tobytes()


class CameraWorker:
    """Owns the camera lifecycle, capture loop, latest frame, and overlay detections."""

    def __init__(
        self,
        source: FrameSource,
        initial_config: CameraConfig,
        *,
        read_interval_seconds: float = 0.01,
        reconnect_base_seconds: float = 0.5,
        reconnect_max_seconds: float = 2.0,
    ) -> None:
        self._source = source
        self._config = initial_config
        self._read_interval = read_interval_seconds
        self._reconnect_base = reconnect_base_seconds
        self._reconnect_max = reconnect_max_seconds

        self._cam_lock = threading.Lock()
        self._frame_lock = threading.Lock()
        self._state_lock = threading.Lock()

        self._state: CameraState = CameraState.STOPPED
        self._connected: bool = False
        self._fail_count: int = 0
        self._latest_frame: np.ndarray | None = None
        self._latest_detections: list[BarcodeDetection] = []

        self._stop_event = threading.Event()
        self._thread: threading.Thread | None = None

    def start_loop(self) -> None:
        """Start the background capture thread if not already running."""
        with self._state_lock:
            if self._thread is not None and self._thread.is_alive():
                return
            self._stop_event.clear()
            self._thread = threading.Thread(target=self._run, name="camera-worker", daemon=True)
            self._thread.start()

    def stop_loop(self, timeout: float = 3.0) -> None:
        """Stop the background capture thread and release the camera cleanly."""
        self._stop_event.set()
        with self._state_lock:
            thread = self._thread
            self._thread = None
        if thread is not None:
            thread.join(timeout=timeout)
        self._release_camera()
        with self._frame_lock:
            self._latest_frame = None
            self._latest_detections = []

    def get_state(self) -> CameraState:
        with self._state_lock:
            return self._state

    def get_config(self) -> CameraConfig:
        with self._state_lock:
            return self._config.model_copy()

    def is_connected(self) -> bool:
        with self._state_lock:
            return self._connected

    def apply_control(
        self,
        state: CameraState,
        *,
        index: int | None = None,
        width: int | None = None,
        height: int | None = None,
    ) -> tuple[CameraState, CameraConfig]:
        """Update target camera state and optional capture dimensions atomically."""
        config_changed = False
        with self._state_lock:
            new_index = self._config.index if index is None else index
            new_width = self._config.width if width is None else width
            new_height = self._config.height if height is None else height
            new_config = CameraConfig(index=new_index, width=new_width, height=new_height)
            if new_config != self._config:
                self._config = new_config
                config_changed = True
            self._state = state
            current_state = self._state
            current_config = self._config.model_copy()

        if config_changed or state == CameraState.STOPPED:
            self._release_camera()
            if state == CameraState.STOPPED:
                with self._frame_lock:
                    self._latest_frame = None
                    self._latest_detections = []
                with self._state_lock:
                    self._fail_count = 0

        return current_state, current_config

    def get_latest_frame(self) -> np.ndarray | None:
        with self._frame_lock:
            return None if self._latest_frame is None else self._latest_frame.copy()

    def set_latest_detections(self, detections: list[BarcodeDetection]) -> None:
        with self._frame_lock:
            self._latest_detections = list(detections)

    def get_annotated_jpeg(self) -> bytes | None:
        """Return JPEG bytes for the latest frame with barcode bounding boxes drawn."""
        with self._frame_lock:
            if self._latest_frame is None:
                return None
            frame = self._latest_frame.copy()
            detections = list(self._latest_detections)
        annotated = draw_detections(frame, detections)
        return encode_jpeg(annotated)

    def step_once(self) -> float:
        """Execute one iteration of the capture state machine. Returns recommended wait seconds."""
        state = self.get_state()
        if state == CameraState.STOPPED:
            self._release_camera()
            with self._frame_lock:
                self._latest_frame = None
                self._latest_detections = []
            with self._state_lock:
                self._fail_count = 0
            return 0.25

        if state == CameraState.PAUSED:
            return 0.1

        config = self.get_config()
        with self._cam_lock:
            if not self._source.is_opened():
                opened = self._source.open(config)
                if not opened:
                    with self._state_lock:
                        self._connected = False
                        self._fail_count += 1
                        backoff = min(self._reconnect_max, self._reconnect_base * self._fail_count)
                    return backoff

            success, frame = self._source.read()

        if success and frame is not None:
            with self._state_lock:
                self._connected = True
                self._fail_count = 0
            with self._frame_lock:
                self._latest_frame = frame.copy()
            return self._read_interval

        # Read failed — release camera and retry with bounded backoff.
        logger.warning("Camera frame read failed; releasing device for reconnect")
        self._release_camera()
        with self._state_lock:
            self._fail_count += 1
            backoff = min(self._reconnect_max, self._reconnect_base * self._fail_count)
        return backoff

    def _run(self) -> None:
        while not self._stop_event.is_set():
            try:
                delay = self.step_once()
            except Exception:
                logger.exception("Unexpected error in camera worker loop")
                self._release_camera()
                delay = self._reconnect_base
            self._stop_event.wait(delay)

    def _release_camera(self) -> None:
        with self._cam_lock:
            try:
                self._source.release()
            except Exception:
                logger.exception("Error while releasing camera source")
        with self._state_lock:
            self._connected = False
