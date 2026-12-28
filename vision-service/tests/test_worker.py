"""Tests for CameraWorker lifecycle, reconnect backoff, and overlay encoding."""

from __future__ import annotations

import numpy as np

from app.camera.worker import CameraWorker
from app.models import BarcodeDetection, CameraConfig, CameraState


class FakeFrameSource:
    def __init__(self, *, open_results: list[bool] | None = None, read_ok: bool = True) -> None:
        self.open_results = list(open_results) if open_results is not None else [True]
        self.read_ok = read_ok
        self.opened = False
        self.open_calls = 0
        self.release_calls = 0
        self.frame = np.zeros((120, 160, 3), dtype=np.uint8)

    def open(self, _config: CameraConfig) -> bool:
        self.open_calls += 1
        result = self.open_results.pop(0) if self.open_results else True
        self.opened = result
        return result

    def read(self) -> tuple[bool, np.ndarray | None]:
        if not self.opened or not self.read_ok:
            return False, None
        return True, self.frame.copy()

    def is_opened(self) -> bool:
        return self.opened

    def release(self) -> None:
        self.release_calls += 1
        self.opened = False


def test_start_reads_frame_and_encodes_annotated_jpeg() -> None:
    source = FakeFrameSource()
    worker = CameraWorker(
        source=source,
        initial_config=CameraConfig(index=0, width=640, height=480),
    )
    worker.apply_control(CameraState.PLAYING)

    worker.step_once()
    assert worker.is_connected() is True
    assert worker.get_latest_frame() is not None

    worker.set_latest_detections(
        [
            BarcodeDetection(value="1001", symbology="CODE128", bbox=(10, 20, 40, 20)),
            BarcodeDetection(value="1002", symbology="CODE128", bbox=(60, 20, 40, 20)),
        ]
    )
    jpeg = worker.get_annotated_jpeg()
    assert jpeg is not None
    assert jpeg.startswith(b"\xff\xd8")

    worker.apply_control(CameraState.STOPPED)
    assert worker.is_connected() is False
    assert worker.get_latest_frame() is None
    assert source.release_calls >= 1


def test_open_failure_uses_bounded_backoff_and_marks_disconnected() -> None:
    source = FakeFrameSource(open_results=[False, False, False, False, False])
    worker = CameraWorker(
        source=source,
        initial_config=CameraConfig(index=0, width=640, height=480),
        reconnect_base_seconds=0.5,
        reconnect_max_seconds=1.5,
    )
    worker.apply_control(CameraState.PLAYING)

    assert worker.step_once() == 0.5
    assert worker.is_connected() is False
    assert worker.step_once() == 1.0
    assert worker.step_once() == 1.5
    assert worker.step_once() == 1.5


def test_read_failure_releases_device_and_retries() -> None:
    source = FakeFrameSource(read_ok=False)
    worker = CameraWorker(
        source=source,
        initial_config=CameraConfig(index=0, width=640, height=480),
        reconnect_base_seconds=0.4,
        reconnect_max_seconds=2.0,
    )
    worker.apply_control(CameraState.PLAYING)

    delay = worker.step_once()
    assert delay == 0.4
    assert worker.is_connected() is False
    assert source.release_calls == 1


def test_config_change_releases_existing_camera() -> None:
    source = FakeFrameSource()
    worker = CameraWorker(
        source=source,
        initial_config=CameraConfig(index=0, width=640, height=480),
    )
    worker.apply_control(CameraState.PLAYING)
    worker.step_once()
    assert source.opened is True

    worker.apply_control(CameraState.PLAYING, index=1, width=1280, height=720)
    assert source.opened is False
    assert worker.get_config() == CameraConfig(index=1, width=1280, height=720)
