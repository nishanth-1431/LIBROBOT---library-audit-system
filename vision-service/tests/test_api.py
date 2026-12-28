"""FastAPI endpoint and end-to-end frame-to-publisher tests (no real camera or Core needed)."""

from __future__ import annotations

import json

import cv2
import httpx
import numpy as np
from fastapi.testclient import TestClient

from app.buffer import EventBuffer
from app.config import Settings
from app.decoders.debounce import BarcodeDebouncer
from app.main import create_app
from app.models import BarcodeDetection, CameraConfig
from app.publisher import ScanEventPublisher
from app.service import VisionService


class FakeFrameSource:
    def __init__(self, *, open_ok: bool = True) -> None:
        self.open_ok = open_ok
        self.opened = False
        self.frame = np.full((120, 160, 3), 240, dtype=np.uint8)

    def open(self, _config: CameraConfig) -> bool:
        self.opened = self.open_ok
        return self.open_ok

    def read(self) -> tuple[bool, np.ndarray | None]:
        if not self.opened:
            return False, None
        return True, self.frame.copy()

    def is_opened(self) -> bool:
        return self.opened

    def release(self) -> None:
        self.opened = False


class FakeDecoder:
    def __init__(self, detections: list[BarcodeDetection]) -> None:
        self._detections = detections

    def decode_frame(self, _frame: np.ndarray) -> list[BarcodeDetection]:
        return list(self._detections)


def _make_png_bytes() -> bytes:
    img = np.full((80, 160, 3), 255, dtype=np.uint8)
    ok, buf = cv2.imencode(".png", img)
    assert ok
    return buf.tobytes()


def _build_test_app(
    *,
    open_ok: bool = True,
    detections: list[BarcodeDetection] | None = None,
    core_status: int = 202,
    received_barcodes: list[str] | None = None,
) -> tuple[TestClient, VisionService, httpx.Client]:
    settings = Settings(
        buffer_db_path=":memory:",
        debounce_seconds=5.0,
        decode_max_upload_bytes=1024 * 64,
        decode_interval_seconds=0.5,
        publisher_poll_interval_seconds=0.5,
        publisher_max_retries=0,
    )
    buffer = EventBuffer(":memory:", max_events=20)

    def handler(request: httpx.Request) -> httpx.Response:
        if received_barcodes is not None and 200 <= core_status < 300:
            body = json.loads(request.content.decode("utf-8"))
            received_barcodes.append(body["barcode"])
        return httpx.Response(core_status)

    http_client = httpx.Client(transport=httpx.MockTransport(handler))
    publisher = ScanEventPublisher(
        buffer=buffer,
        core_url="http://core.local:8080",
        max_retries=0,
        client=http_client,
        sleep_fn=lambda _: None,
    )
    service = VisionService(
        settings,
        frame_source=FakeFrameSource(open_ok=open_ok),
        decoder=FakeDecoder(detections or []),
        buffer=buffer,
        publisher=publisher,
        debouncer=BarcodeDebouncer(window_seconds=5.0),
    )
    app = create_app(settings=settings, service=service)
    return TestClient(app), service, http_client


def test_health_reports_up_and_camera_disconnected() -> None:
    client, service, http_client = _build_test_app(open_ok=False)
    try:
        res = client.get("/health")
        assert res.status_code == 200
        assert res.json()["status"] == "UP"
        assert res.json()["cameraState"] == "STOPPED"

        ctrl = client.post("/camera/control", json={"action": "START"})
        assert ctrl.status_code == 200
        assert ctrl.json()["cameraState"] == "PLAYING"

        service.camera.step_once()
        res_after = client.get("/health")
        assert res_after.status_code == 200
        assert res_after.json()["status"] == "CAMERA_DISCONNECTED"
        assert res_after.json()["cameraConnected"] is False
    finally:
        service.buffer.close()
        http_client.close()


def test_session_control_and_camera_validation() -> None:
    client, service, http_client = _build_test_app()
    try:
        assert client.get("/session").json() == {"sessionId": None}
        assert client.post("/session", json={"sessionId": "  sess-123  "}).json() == {
            "sessionId": "sess-123"
        }
        assert client.get("/session").json() == {"sessionId": "sess-123"}
        assert client.post("/session", json={"sessionId": "   "}).json() == {"sessionId": None}

        bad_action = client.post("/camera/control", json={"action": "EXPLODE"})
        assert bad_action.status_code == 422

        updated = client.post(
            "/camera/control",
            json={"action": "PAUSE", "index": 1, "width": 1280, "height": 720},
        )
        assert updated.status_code == 200
        body = updated.json()
        assert body["cameraState"] == "PAUSED"
        assert body["camera"] == {"index": 1, "width": 1280, "height": 720}
    finally:
        service.buffer.close()
        http_client.close()


def test_decode_endpoint_valid_invalid_and_oversized() -> None:
    det = BarcodeDetection(value="9780134685991", symbology="CODE128", bbox=(1, 2, 30, 15))
    client, service, http_client = _build_test_app(detections=[det])
    try:
        ok_res = client.post(
            "/v1/decode",
            files={"file": ("sample.png", _make_png_bytes(), "image/png")},
        )
        assert ok_res.status_code == 200
        assert ok_res.json() == {
            "barcodes": [
                {
                    "value": "9780134685991",
                    "symbology": "CODE128",
                    "confidence": None,
                    "bbox": [1, 2, 30, 15],
                }
            ],
            "ocr": None,
            "colorHint": None,
        }

        corrupt = client.post(
            "/v1/decode",
            files={"file": ("bad.png", b"corrupt", "image/png")},
        )
        assert corrupt.status_code == 400

        empty = client.post(
            "/v1/decode",
            files={"file": ("empty.png", b"", "image/png")},
        )
        assert empty.status_code == 400

        huge = client.post(
            "/v1/decode",
            files={"file": ("big.png", b"x" * (1024 * 64 + 1), "image/png")},
        )
        assert huge.status_code == 413
    finally:
        service.buffer.close()
        http_client.close()


def test_frame_decode_debounces_and_delivers_to_core_and_reports_degraded() -> None:
    received: list[str] = []
    det = BarcodeDetection(value="BOOK-42", symbology="CODE128", bbox=(5, 5, 40, 20))
    client, service, http_client = _build_test_app(
        open_ok=True,
        detections=[det],
        core_status=202,
        received_barcodes=received,
    )
    try:
        service.set_session_id("sess-active")
        client.post("/camera/control", json={"action": "START"})
        service.camera.step_once()

        # First frame emits one event; immediate second frame is debounced.
        assert service.process_frame_once() == 1
        assert service.process_frame_once() == 0

        # While event sits buffered, health reports DEGRADED.
        assert client.get("/health").json()["status"] == "DEGRADED"
        assert client.get("/health").json()["publisher"]["bufferedEvents"] == 1

        # Flush delivers to mock Core and health returns to UP.
        assert service.publisher.flush_once() == 1
        assert received == ["BOOK-42"]
        assert client.get("/health").json()["status"] == "UP"
    finally:
        service.buffer.close()
        http_client.close()
