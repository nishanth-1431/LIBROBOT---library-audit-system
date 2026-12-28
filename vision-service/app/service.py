"""Service coordinator connecting camera worker, barcode decoder, debouncer, and publisher."""

from __future__ import annotations

import logging
import threading

from app.buffer import EventBuffer
from app.camera.frame_source import FrameSource
from app.camera.usb_source import UsbCameraSource
from app.camera.worker import CameraWorker
from app.config import Settings
from app.decoders.barcode import BarcodeDecoder, PyZbarBarcodeDecoder, decode_image_bytes
from app.decoders.debounce import BarcodeDebouncer
from app.health import evaluate_health
from app.models import (
    CameraAction,
    CameraConfig,
    CameraControlRequest,
    CameraControlResponse,
    CameraState,
    DecodeResponse,
    HealthResponse,
)
from app.publisher import ScanEventPublisher, build_scan_event

logger = logging.getLogger(__name__)

_ACTION_TO_STATE = {
    CameraAction.START: CameraState.PLAYING,
    CameraAction.PAUSE: CameraState.PAUSED,
    CameraAction.STOP: CameraState.STOPPED,
}


class VisionService:
    """Owns background camera + decode + publish workers and exposes clean operations."""

    def __init__(
        self,
        settings: Settings,
        *,
        frame_source: FrameSource | None = None,
        decoder: BarcodeDecoder | None = None,
        buffer: EventBuffer | None = None,
        publisher: ScanEventPublisher | None = None,
        debouncer: BarcodeDebouncer | None = None,
    ) -> None:
        self.settings = settings
        initial_cam_config = CameraConfig(
            index=settings.camera_index,
            width=settings.camera_width,
            height=settings.camera_height,
        )
        self.camera = CameraWorker(
            source=frame_source or UsbCameraSource(),
            initial_config=initial_cam_config,
            read_interval_seconds=settings.camera_read_interval_seconds,
            reconnect_base_seconds=settings.camera_reconnect_base_seconds,
            reconnect_max_seconds=settings.camera_reconnect_max_seconds,
        )
        self.decoder: BarcodeDecoder = decoder or PyZbarBarcodeDecoder()
        self.debouncer = debouncer or BarcodeDebouncer(settings.debounce_seconds)
        self.buffer = buffer or EventBuffer(
            db_path=settings.buffer_db_path,
            max_events=settings.buffer_max_events,
        )
        self.publisher = publisher or ScanEventPublisher(
            buffer=self.buffer,
            core_url=settings.core_url,
            agent_api_key=settings.agent_api_key,
            timeout_seconds=settings.publisher_timeout_seconds,
            max_retries=settings.publisher_max_retries,
            backoff_base_seconds=settings.publisher_backoff_base_seconds,
            backoff_max_seconds=settings.publisher_backoff_max_seconds,
            poll_interval_seconds=settings.publisher_poll_interval_seconds,
            batch_size=settings.publisher_batch_size,
        )

        self._session_lock = threading.Lock()
        self._active_session_id: str | None = None
        self._decode_stop_event = threading.Event()
        self._decode_thread: threading.Thread | None = None
        self._started = False

    def start(self) -> None:
        """Start camera, barcode decode, and publisher background threads."""
        if self._started:
            return
        self._decode_stop_event.clear()
        self.publisher.start()
        self.camera.start_loop()
        self._decode_thread = threading.Thread(
            target=self._decode_loop,
            name="vision-decoder",
            daemon=True,
        )
        self._decode_thread.start()
        self._started = True
        logger.info("VisionService started (core_url=%s)", self.settings.core_url)

    def stop(self) -> None:
        """Gracefully stop background threads and release camera and buffer resources."""
        self._decode_stop_event.set()
        if self._decode_thread is not None:
            self._decode_thread.join(timeout=3.0)
            self._decode_thread = None
        self.camera.stop_loop(timeout=3.0)
        self.publisher.stop(timeout=3.0)
        self.buffer.close()
        self._started = False
        logger.info("VisionService stopped")

    def get_session_id(self) -> str | None:
        with self._session_lock:
            return self._active_session_id

    def set_session_id(self, session_id: str | None) -> str | None:
        """Bind or clear the active audit session ID and reset debounce window on change."""
        normalized = session_id.strip() if session_id else None
        if normalized == "":
            normalized = None
        with self._session_lock:
            changed = normalized != self._active_session_id
            self._active_session_id = normalized
        if changed:
            self.debouncer.reset()
            logger.info("Active audit session updated: session_id=%s", normalized)
        return normalized

    def control_camera(self, request: CameraControlRequest) -> CameraControlResponse:
        target_state = _ACTION_TO_STATE[request.action]
        state, config = self.camera.apply_control(
            target_state,
            index=request.index,
            width=request.width,
            height=request.height,
        )
        return CameraControlResponse(status="success", cameraState=state, camera=config)

    def decode_bytes(self, raw: bytes) -> DecodeResponse:
        frame = decode_image_bytes(raw)
        detections = self.decoder.decode_frame(frame)
        return DecodeResponse(barcodes=detections, ocr=None, colorHint=None)

    def health(self) -> HealthResponse:
        return evaluate_health(
            camera_state=self.camera.get_state(),
            camera_connected=self.camera.is_connected(),
            active_session_id=self.get_session_id(),
            publisher_stats=self.publisher.get_stats(),
        )

    def process_frame_once(self) -> int:
        """Decode the latest frame once, update overlay boxes, and enqueue debounced scans."""
        if self.camera.get_state() != CameraState.PLAYING:
            return 0
        frame = self.camera.get_latest_frame()
        if frame is None:
            return 0

        detections = self.decoder.decode_frame(frame)
        self.camera.set_latest_detections(detections)

        session_id = self.get_session_id()
        if not session_id or not detections:
            return 0

        enqueued = 0
        for det in detections:
            if self.debouncer.should_emit(det.value):
                event = build_scan_event(
                    session_id=session_id,
                    detection=det,
                    source=self.settings.camera_source_id,
                )
                if self.publisher.enqueue(event):
                    enqueued += 1
        return enqueued

    def _decode_loop(self) -> None:
        while not self._decode_stop_event.is_set():
            try:
                self.process_frame_once()
            except Exception:
                logger.exception("Error during barcode decode cycle")
            self._decode_stop_event.wait(self.settings.decode_interval_seconds)
